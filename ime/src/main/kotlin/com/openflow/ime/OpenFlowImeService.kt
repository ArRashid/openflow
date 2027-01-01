package com.openflow.ime

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.res.Configuration
import android.content.pm.PackageManager
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsetsController
import android.view.inputmethod.EditorInfo
import com.openflow.dictation.DictationController
import com.openflow.ui.R as UiR
import com.openflow.dictation.DictationState
import com.openflow.dictation.Polisher
import com.openflow.dictation.SinkResult
import com.openflow.dictation.SpeechPreview
import com.openflow.dictation.TextPipeline
import com.openflow.dictation.TextSink
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * The voice keyboard. Fields are only touched on the main thread; model loading and
 * [DictationController.stop] run on a single worker.
 */
class OpenFlowImeService : InputMethodService() {

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private var panel: KeyboardPanel? = null

    private var controller: DictationController? = null
    private var engineHeld = false
    private var loading = false

    /** Bumped whenever a different field gains focus; dictation only ever inserts into its own. */
    @Volatile
    private var fieldId = 0

    private var message: String? = null
    private var preview: SpeechPreview? = null
    private var state: DictationState = DictationState.Idle

    /** The last insertion, for undo and "use raw text". */
    private class Insertion(val fieldId: Int, val text: String, val raw: String)

    private var lastInsertion: Insertion? = null

    private val host: ImeHost get() = application as ImeHost

    // --- lifecycle ---

    override fun onCreateInputView(): View {
        val view = KeyboardPanel(ContextThemeWrapper(this, UiR.style.Theme_OpenFlow), actions)
        panel = view
        render()
        return view.root
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        if (!restarting) {
            fieldId++
            lastInsertion = null
            message = null
            // Never keep the microphone open for a field the user has left.
            if (state is DictationState.Listening) cancelDictation()
        }
        render()
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        // A new input view otherwise misses the navigation bar inset until its next layout.
        panel?.root?.post { panel?.root?.requestApplyInsets() }
        matchNavigationBar()
        render()
    }

    /** Dark icons on the light keyboard, light icons on the dark one. */
    private fun matchNavigationBar() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val night = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
        val light = WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.window?.insetsController?.setSystemBarsAppearance(if (night) 0 else light, light)
    }

    override fun onFinishInput() {
        super.onFinishInput()
        fieldId++
        lastInsertion = null
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        // Keyboard hidden, screen locked or rotated: close the mic. Text already being
        // processed carries on and is held if its field is gone.
        if (loading) loading = false
        if (state is DictationState.Listening || state is DictationState.Preparing) cancelDictation()
        super.onFinishInputView(finishingInput)
    }

    /** The microphone is the point of this keyboard, so show it beside a physical keyboard too. */
    override fun onEvaluateInputViewShown(): Boolean {
        super.onEvaluateInputViewShown()
        return true
    }

    /** The full-screen extract editor would hide the app the user is dictating into. */
    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onDestroy() {
        controller?.close()
        controller = null
        releaseEngine()
        worker.shutdown()
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    // --- dictation ---

    private fun micTapped() {
        when (state) {
            is DictationState.Listening -> stopDictation()
            is DictationState.Idle -> if (!loading) startDictation()
            is DictationState.Failed -> {
                controller?.dismiss()
                startDictation()
            }
            else -> Unit
        }
    }

    private fun startDictation() {
        val info = currentInputEditorInfo ?: return
        if (FieldRules.isPassword(info.inputType)) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            host.openApp()
            return
        }
        val language = currentLanguage() ?: run {
            host.openApp()
            return
        }
        val noLearning = FieldRules.isNoLearning(info.imeOptions)
        val target = fieldId
        loading = true
        message = null
        lastInsertion = null
        preview = null
        render()

        worker.execute {
            // Detection needs speech before the engine is chosen: buffer ~1 s of
            // opening audio, detect, then load the detected language and replay
            // the buffered frames into the session.
            var initialFrames: List<FloatArray> = emptyList()
            var chosen = language
            if (host.detectionEnabled()) {
                val (detected, frames) = detectFromOpeningFrames(language)
                chosen = detected
                initialFrames = frames
            }
            val engine = host.acquireEngine(chosen)
            val pipeline = if (engine.isSuccess) host.textPipeline(chosen) else null
            val polisher = if (engine.isSuccess && !noLearning) host.polisher() else null
            main.post {
                val wanted = loading && target == fieldId
                loading = false
                engine.fold(
                    onSuccess = {
                        engineHeld = true
                        if (wanted) {
                            begin(Session(it, pipeline!!, polisher, chosen, target, noLearning), initialFrames)
                        } else {
                            releaseEngine()
                        }
                    },
                    onFailure = { message = getString(R.string.ime_load_failed, it.message ?: "") },
                )
                render()
            }
        }
    }

    /**
     * Collects up to [DETECT_SAMPLES] samples (1 s at 16 kHz) from a throwaway
     * source, then detects. Returns the fallback language and no frames when the
     * source cannot open, so dictation still starts normally.
     */
    private fun detectFromOpeningFrames(fallback: String): Pair<String, List<FloatArray>> {
        val frames = mutableListOf<FloatArray>()
        val lock = Any()
        var samples = 0
        var failed = false
        val source = host.audioSource(
            deliver = { frame -> synchronized(lock) { frames.add(frame); samples += frame.size } },
            onError = { synchronized(lock) { failed = true } },
        )
        if (source.start().isFailure) return fallback to emptyList()
        val deadline = System.currentTimeMillis() + DETECT_WINDOW_MS
        while (System.currentTimeMillis() < deadline) {
            if (synchronized(lock) { failed || samples >= DETECT_SAMPLES }) break
            try { Thread.sleep(50) } catch (e: InterruptedException) { break }
        }
        source.close()
        if (synchronized(lock) { samples == 0 }) return fallback to emptyList()
        val pcm = FloatArray(synchronized(lock) { samples })
        var pos = 0
        for (frame in frames) { frame.copyInto(pcm, pos); pos += frame.size }
        return host.detectLanguage(pcm) to frames
    }

    private class Session(
        val engine: com.openflow.dictation.SpeechEngine,
        val pipeline: TextPipeline,
        val polisher: Polisher?,
        val language: String,
        val target: Int,
        val noLearning: Boolean,
    )

    private fun begin(session: Session, initialFrames: List<FloatArray> = emptyList()) {
        lateinit var active: DictationController
        var raw = ""
        val source = host.audioSource(
            deliver = { active.onFrame(it) },
            onError = { active.onSourceError(it) },
        )
        // Remember the rule-cleaned text so "use raw text" can restore it after polishing.
        val pipeline = object : TextPipeline {
            override fun clean(rawText: String) = session.pipeline.clean(rawText).also {
                raw = it.getOrDefault(rawText)
            }
        }
        val sink = object : TextSink {
            override fun insert(text: String, targetFieldId: Int): SinkResult =
                insertOnMain(text, raw, targetFieldId, session.noLearning)
        }
        active = DictationController(
            engine = session.engine,
            frameSource = source,
            pipeline = pipeline,
            polisher = session.polisher,
            sink = sink,
            onStateChange = { next -> main.post { stateChanged(active, next) } },
            onPreview = { next ->
                main.post {
                    if (controller === active) {
                        preview = next
                        render()
                    }
                }
            },
        )
        controller = active
        active.start(session.target, session.language)
        // Opening frames buffered for detection are fed into the session, in order.
        for (frame in initialFrames) active.onFrame(frame)
    }

    private fun stateChanged(source: DictationController, next: DictationState) {
        if (controller !== source) return
        state = next
        if (next is DictationState.Failed) message = getString(R.string.ime_failed, next.reason)
        if (next is DictationState.Idle || next is DictationState.Failed || next is DictationState.Held) {
            preview = null
            releaseEngine()
        }
        render()
    }

    private fun stopDictation() {
        val active = controller ?: return
        worker.execute { active.stop() }
    }

    private fun cancelDictation() {
        loading = false
        val active = controller ?: return
        // cancel() joins audio threads briefly and never runs the engine, so it is safe here.
        active.cancel()
        state = active.currentState
        preview = null
        releaseEngine()
        render()
    }

    private fun releaseEngine() {
        if (engineHeld) {
            engineHeld = false
            host.releaseEngine()
        }
    }

    // --- insertion ---

    private fun insertOnMain(text: String, raw: String, target: Int, noLearning: Boolean): SinkResult {
        var result: SinkResult = SinkResult.Held(text)
        val done = CountDownLatch(1)
        val task = Runnable {
            result = insert(text, raw, target, noLearning)
            done.countDown()
        }
        main.post(task)
        if (!done.await(2, TimeUnit.SECONDS)) {
            // Withdraw it so it cannot insert after we have reported the text as held.
            main.removeCallbacks(task)
        }
        return result
    }

    /** R5/R6: one commit, and only into the field where dictation began. */
    private fun insert(text: String, raw: String, target: Int, noLearning: Boolean): SinkResult {
        val connection = currentInputConnection
        val info = currentInputEditorInfo
        if (target != fieldId || connection == null || info == null || !isInputViewShown ||
            FieldRules.isPassword(info.inputType)
        ) {
            return SinkResult.Held(text)
        }
        val before = connection.getTextBeforeCursor(1, 0)?.lastOrNull()
        val spaced = FieldRules.spaced(text, before)
        if (!connection.commitText(spaced, 1)) return SinkResult.Held(text)
        lastInsertion = Insertion(target, spaced, FieldRules.spaced(raw, before))
        if (!noLearning) worker.execute { host.recordHistory(text) }
        return SinkResult.Inserted()
    }

    /** Removes the last dictation only if it is still right before the cursor. */
    private fun removeLastInsertion(): Insertion? {
        val last = lastInsertion ?: return null
        val connection = currentInputConnection ?: return null
        val before = connection.getTextBeforeCursor(last.text.length, 0)?.toString()
        if (last.fieldId != fieldId || before != last.text) {
            message = getString(R.string.ime_undo_refused)
            lastInsertion = null
            return null
        }
        connection.deleteSurroundingText(last.text.length, 0)
        lastInsertion = null
        return last
    }

    // --- keys ---

    private val actions = object : KeyboardPanel.Actions {
        override fun mic() = micTapped()

        override fun cancel() {
            cancelDictation()
        }

        override fun language() {
            val languages = host.availableLanguages()
            if (languages.size < 2 || state !is DictationState.Idle) return
            val next = (languages.indexOf(currentLanguage()) + 1) % languages.size
            host.selectedLanguage = languages[next]
            render()
        }

        override fun undo() {
            removeLastInsertion()
            render()
        }

        override fun useRaw() {
            val removed = removeLastInsertion()
            if (removed != null) currentInputConnection?.commitText(removed.raw, 1)
            render()
        }

        override fun backspace() = sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)

        override fun space() {
            currentInputConnection?.commitText(" ", 1)
        }

        override fun enter() {
            val options = currentInputEditorInfo?.imeOptions ?: 0
            val action = options and EditorInfo.IME_MASK_ACTION
            if (options and EditorInfo.IME_FLAG_NO_ENTER_ACTION == 0 &&
                action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED
            ) {
                currentInputConnection?.performEditorAction(action)
            } else {
                sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
            }
        }

        override fun switchKeyboard() {
            if (!switchToPreviousInputMethod()) {
                getSystemService(android.view.inputmethod.InputMethodManager::class.java).showInputMethodPicker()
            }
        }

        override fun settings() = host.openApp()

        override fun copyHeld() {
            val held = state as? DictationState.Held ?: return
            getSystemService(ClipboardManager::class.java)
                .setPrimaryClip(ClipData.newPlainText(getString(R.string.ime_name), held.text))
            discardHeld()
        }

        override fun discardHeld() {
            controller?.dismiss()
            state = DictationState.Idle
            render()
        }
    }

    private companion object {
        /** 1 s at 16 kHz mono — enough for tinylid, short enough not to delay dictation. */
        const val DETECT_SAMPLES = 16_000
        const val DETECT_WINDOW_MS = 1_200L
    }

    private fun currentLanguage(): String? {
        val languages = host.availableLanguages()
        return host.selectedLanguage.takeIf { it in languages } ?: languages.firstOrNull()
    }

    // --- rendering ---

    private fun render() {
        val view = panel ?: return
        val info = currentInputEditorInfo
        val password = info != null && FieldRules.isPassword(info.inputType)
        val languages = host.availableLanguages()
        val current = state
        val status = when {
            current is DictationState.Held -> getString(R.string.ime_held)
            loading || current is DictationState.Preparing -> getString(R.string.ime_loading)
            current is DictationState.Listening -> getString(R.string.ime_listening)
            current is DictationState.Finalizing -> getString(R.string.ime_finishing)
            current is DictationState.Processing || current is DictationState.Inserting ->
                getString(R.string.ime_processing)
            password -> getString(R.string.ime_password)
            message != null -> message!!
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED ->
                getString(R.string.ime_need_mic)
            languages.isEmpty() -> getString(R.string.ime_need_pack)
            else -> getString(R.string.ime_ready)
        }
        view.render(
            KeyboardPanel.Model(
                status = status,
                preview = when (current) {
                    is DictationState.Held -> current.text
                    is DictationState.Processing -> current.rawText
                    else -> preview?.let { p -> (p.committed + p.open + p.tail).joinToString(" ") }.orEmpty()
                },
                language = currentLanguage()?.uppercase() ?: "—",
                listening = current is DictationState.Listening,
                busy = loading || current is DictationState.Preparing ||
                    current is DictationState.Finalizing || current is DictationState.Processing ||
                    current is DictationState.Inserting,
                micEnabled = !password,
                held = current is DictationState.Held,
                canUndo = lastInsertion != null,
                canUseRaw = lastInsertion?.let { it.raw != it.text } == true,
            ),
        )
    }
}
