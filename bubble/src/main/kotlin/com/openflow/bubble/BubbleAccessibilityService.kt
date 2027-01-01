package com.openflow.bubble

import android.Manifest
import android.annotation.TargetApi
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.InputMethod
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.openflow.dictation.DictationController
import com.openflow.ui.R as UiR
import com.openflow.dictation.DictationState
import com.openflow.dictation.Polisher
import com.openflow.dictation.SpeechPreview
import com.openflow.dictation.TextPipeline
import java.util.concurrent.Executors

/**
 * The floating bubble. It reads only what is needed to find the focused editable
 * field (A3), acts only after a tap on the bubble (A4), and is fully usable with
 * the service off (A5). Dictation runs through the shared DictationController (R4).
 */
class BubbleAccessibilityService : AccessibilityService() {

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val windowManager get() = getSystemService(WindowManager::class.java)

    private var overlay: BubbleOverlayView? = null
    private var overlayParams: WindowManager.LayoutParams? = null

    private var controller: DictationController? = null
    private var engineHeld = false
    private var loading = false

    @Volatile
    private var fieldId = 0
    private var state: DictationState = DictationState.Idle
    private var preview: SpeechPreview? = null
    private var message: String? = null

    // Last focused-field snapshot, read by the sink on the worker thread.
    @Volatile
    private var target: BubbleTarget? = null
    @Volatile
    private var inputType: Int = 0
    @Volatile
    private var imeOptions: Int = 0
    @Volatile
    private var focusedNode: AccessibilityNodeInfo? = null

    private val host: BubbleHost get() = application as BubbleHost

    override fun onServiceConnected() {
        // FLAG_INPUT_METHOD_EDITOR is inlined, so this is safe on older devices.
        val info = AccessibilityServiceInfo().apply {
            eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
                AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED or
                AccessibilityEvent.TYPE_VIEW_FOCUSED
            feedbackType = AccessibilityServiceInfo.FEEDBACK_VISUAL
            flags = if (Build.VERSION.SDK_INT >= 33) AccessibilityServiceInfo.FLAG_INPUT_METHOD_EDITOR else 0
        }
        setServiceInfo(info)
    }

    /** API 33+: the InputMethod connection used by AccessibilityTextSink. */
    @TargetApi(Build.VERSION_CODES.TIRAMISU)
    override fun onCreateInputMethod(): InputMethod = InputMethod(this)

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType and (
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED or
            AccessibilityEvent.TYPE_VIEW_FOCUSED
        ) == 0) return
        refreshSnapshot()
    }

    override fun onInterrupt() {
        // No spoken feedback to interrupt; dictation is not affected.
    }

    override fun onDestroy() {
        hideOverlay()
        cancelDictation()
        worker.shutdown()
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    // --- focused-field snapshot ---

    private fun refreshSnapshot() {
        val root = try { rootInActiveWindow } catch (e: Exception) { null }
        val focused = root?.let { findFocused(it) }
        val newTarget = root?.let { BubbleTarget(it.packageName?.toString() ?: "", it.windowId) }
        if (focused != null && (newTarget != target || inputType != nodeInputType(focused))) {
            fieldId++
        }
        focusedNode?.recycle()
        focusedNode = focused
        target = newTarget
        inputType = focused?.let { nodeInputType(it) } ?: 0
        imeOptions = currentImeOptions()
        if (state is DictationState.Listening) {
            // Focus left during dictation: the sink will Hold, never type elsewhere.
            render()
            return
        }
        updateOverlay()
    }

    private fun findFocused(root: AccessibilityNodeInfo): AccessibilityNodeInfo? =
        if (Build.VERSION.SDK_INT >= 29) {
            root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: root.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)
        } else {
            root.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)
        }

    private fun nodeInputType(node: AccessibilityNodeInfo): Int =
        if (Build.VERSION.SDK_INT >= 29) node.inputType else 0

    private fun currentImeOptions(): Int =
        if (Build.VERSION.SDK_INT >= 33) inputMethod?.currentInputEditorInfo?.imeOptions ?: 0 else 0

    private fun currentInputConnection() =
        if (Build.VERSION.SDK_INT >= 33) inputMethod?.currentInputConnection else null

    // --- overlay ---

    private fun updateOverlay() {
        val show = BubbleRules.shouldShow(
            armed = BubblePrefs.armed(this),
            focusedEditable = focusedNode?.isEditable == true,
            password = BubbleRules.isPassword(inputType),
        )
        if (show) showOverlay() else hideOverlay()
    }

    private fun showOverlay() {
        if (overlay != null) {
            render()
            return
        }
        val themed = ContextThemeWrapper(this, UiR.style.Theme_OpenFlow)
        val view = BubbleOverlayView(themed, onTap = { onBubbleTap() }, onDrag = { dx, dy -> moveOverlay(dx, dy) })
        view.setOnLongClickListener { copyHeld(); true }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            // Never take focus: the text field would lose it, which hides the bubble again.
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).also {
            it.gravity = android.view.Gravity.TOP or android.view.Gravity.END
            it.x = BubblePrefs.overlayX(this@BubbleAccessibilityService)
            it.y = BubblePrefs.overlayY(this@BubbleAccessibilityService)
        }
        overlayParams = params
        overlay = view
        try {
            windowManager.addView(view, params)
        } catch (e: Exception) {
            overlay = null
            overlayParams = null
        }
        render()
    }

    private fun hideOverlay() {
        val view = overlay ?: return
        try {
            windowManager.removeView(view)
        } catch (e: Exception) {
            // Overlay already gone; hiding is idempotent.
        }
        overlay = null
        overlayParams = null
    }

    private fun moveOverlay(dx: Int, dy: Int) {
        val params = overlayParams ?: return
        // x counts from the right edge, because the bubble is anchored there.
        params.x -= dx
        params.y += dy
        try {
            windowManager.updateViewLayout(overlay!!, params)
        } catch (e: Exception) {
            // Layout update raced with a hide; the next show re-reads position.
        }
        BubblePrefs.setOverlayPosition(this, params.x, params.y)
    }

    // --- dictation ---

    private fun onBubbleTap() {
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
        val captured = target ?: return
        if (!BubblePrefs.armed(this)) return
        if (BubbleRules.isPassword(inputType)) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            host.openApp()
            return
        }
        val language = currentLanguage() ?: run {
            host.openApp()
            return
        }
        val noLearning = BubbleRules.isNoLearning(imeOptions)
        val targetId = fieldId
        loading = true
        message = null
        preview = null
        render()

        worker.execute {
            val engine = host.acquireEngine(language)
            val pipeline = if (engine.isSuccess) host.textPipeline(language) else null
            val polisher = if (engine.isSuccess && !noLearning) host.polisher() else null
            main.post {
                val wanted = loading && targetId == fieldId
                loading = false
                engine.fold(
                    onSuccess = {
                        engineHeld = true
                        if (wanted) begin(Session(it, pipeline!!, polisher, language, targetId, noLearning, captured))
                        else releaseEngine()
                    },
                    onFailure = { message = getString(R.string.bubble_load_failed, it.message ?: "") },
                )
                render()
            }
        }
    }

    private class Session(
        val engine: com.openflow.dictation.SpeechEngine,
        val pipeline: TextPipeline,
        val polisher: Polisher?,
        val language: String,
        val targetId: Int,
        val noLearning: Boolean,
        val target: BubbleTarget,
    )

    private fun begin(session: Session) {
        lateinit var active: DictationController
        val source = host.audioSource(
            deliver = { active.onFrame(it) },
            onError = { active.onSourceError(it) },
        )
        val rawSink = AccessibilityTextSink(
            target = session.target,
            currentTarget = { target },
            inputType = { inputType },
            inputConnection = { currentInputConnection() },
            focusedNode = { focusedNode },
        )
        // Record history only when inserted and the field allows learning (P4).
        val sink = object : com.openflow.dictation.TextSink {
            override fun insert(text: String, targetFieldId: Int) =
                rawSink.insert(text, targetFieldId).also {
                    if (it is com.openflow.dictation.SinkResult.Inserted && !session.noLearning) {
                        host.recordHistory(text)
                    }
                }
        }
        active = DictationController(
            engine = session.engine,
            frameSource = source,
            pipeline = session.pipeline,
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
        active.start(session.targetId, session.language)
    }

    private fun stateChanged(source: DictationController, next: DictationState) {
        if (controller !== source) return
        state = next
        if (next is DictationState.Failed) message = getString(R.string.bubble_failed, next.reason)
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
        active.cancel()
        state = active.currentState
        preview = null
        releaseEngine()
    }

    private fun releaseEngine() {
        if (engineHeld) {
            engineHeld = false
            host.releaseEngine()
        }
    }

    private fun copyHeld() {
        val held = state as? DictationState.Held ?: return
        getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText(getString(R.string.bubble_name), held.text))
        controller?.dismiss()
        state = DictationState.Idle
        render()
    }

    private fun currentLanguage(): String? {
        val languages = host.availableLanguages()
        return host.selectedLanguage.takeIf { it in languages } ?: languages.firstOrNull()
    }

    private fun render() {
        val view = overlay ?: return
        view.render(state, preview, message)
    }
}
