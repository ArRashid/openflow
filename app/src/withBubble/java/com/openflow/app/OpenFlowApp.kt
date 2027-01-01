package com.openflow.app

import android.app.Application
import android.content.Intent
import android.os.Handler
import android.os.Looper
import com.openflow.asr.DetectionPolicy
import com.openflow.asr.TinylidDetector
import com.openflow.asr.TinyAsrEngine
import com.openflow.asr.TinyAsrSpeechEngine
import com.openflow.data.KeyVault
import com.openflow.data.Settings
import com.openflow.data.UserStore
import com.openflow.dictation.Polisher
import com.openflow.dictation.SpeechEngine
import com.openflow.dictation.TextPipeline
import com.openflow.bubble.BubbleHost
import com.openflow.ime.ImeHost
import com.openflow.llm.OpenAiPolisher
import com.openflow.llm.Prompt
import com.openflow.text.CleanupOptions
import com.openflow.text.Replacement
import com.openflow.text.TextCleaner
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** Creates the shared objects once (R8) and owns the loaded model. */
class OpenFlowApp : Application(), ImeHost, BubbleHost {

    lateinit var settings: Settings
        private set
    lateinit var userStore: UserStore
        private set
    lateinit var vault: KeyVault
        private set
    lateinit var packs: PackRepository
        private set

    private val main = Handler(Looper.getMainLooper())
    private val engineLock = ReentrantLock()
    private var engine: TinyAsrSpeechEngine? = null
    private var enginePack: String? = null
    private var engineUsers = 0
    private val idleRelease = Runnable { releaseIfIdle() }
    private var detector: TinylidDetector? = null

    override fun onCreate() {
        super.onCreate()
        settings = Settings(this)
        userStore = UserStore(this)
        vault = KeyVault(this)
        packs = PackRepository(this)
    }

    // --- engine ---

    override fun acquireEngine(language: String): Result<SpeechEngine> = runCatching {
        val packId = checkNotNull(packs.packFor(language)) { getString(R.string.error_no_pack) }
        engineLock.withLock {
            main.removeCallbacks(idleRelease)
            if (engine == null || enginePack != packId) {
                check(engineUsers == 0) { getString(R.string.error_engine_busy) }
                closeEngine()
                engine = TinyAsrSpeechEngine(packs.load(packId))
                enginePack = packId
            }
            engineUsers++
            packs.models.startSession(packId)
            engine!!
        }
    }

    override fun releaseEngine() {
        engineLock.withLock {
            if (engineUsers > 0) engineUsers--
            if (engineUsers == 0) {
                packs.models.endSession()
                main.postDelayed(idleRelease, IDLE_RELEASE_MILLIS)
            }
        }
    }

    /** Frees the model when nothing is dictating. Never blocks: a load in progress wins. */
    fun releaseIfIdle() {
        if (!engineLock.tryLock()) return
        try {
            if (engineUsers == 0) closeEngine()
        } finally {
            engineLock.unlock()
        }
    }

    /**
     * Phase 5.1: detect among installed languages over 16 kHz mono PCM.
     * Returns the user's default language when detection is unavailable, the
     * audio is silent, or confidence is low — never throws into dictation flow.
     */
    override fun detectionEnabled(): Boolean =
        settings.detectLanguage && packs.lidReady && packs.languages().size > 1

    override fun detectLanguage(pcm: FloatArray): String {
        val candidates = packs.languages()
        if (!settings.detectLanguage || !packs.lidReady || candidates.isEmpty()) return settings.language
        return runCatching {
            if (detector == null) {
                val d = TinylidDetector()
                d.load(packs.models.lidFile(packs.dir).path, packs.models.vadFile(packs.dir).path)
                    .onFailure { d.close(); return settings.language }
                detector = d
            }
            val found = detector!!.detect(pcm, candidates).getOrNull()
            DetectionPolicy.choose(found, candidates, settings.language)
        }.getOrElse { settings.language }
    }

    private fun closeEngine() {
        engine?.close()
        engine = null
        enginePack = null
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_BACKGROUND) releaseIfIdle()
    }

    // --- keyboard ---

    override fun audioSource(deliver: (FloatArray) -> Unit, onError: (String) -> Unit) =
        debugAudioSource(this, deliver) ?: super<ImeHost>.audioSource(deliver, onError)

    override fun availableLanguages(): List<String> = packs.languages()

    override var selectedLanguage: String
        get() = settings.language
        set(value) {
            settings.language = value
        }

    override fun textPipeline(language: String): TextPipeline {
        val options = CleanupOptions(
            language = language,
            spokenCommands = settings.spokenCommands,
            removeFillers = settings.removeFillers,
            dictionary = if (settings.useDictionary) replacements(UserStore.Table.words) else emptyList(),
            snippets = if (settings.useSnippets) replacements(UserStore.Table.snippets) else emptyList(),
        )
        val cleaner = TextCleaner(options)
        return object : TextPipeline {
            override fun clean(rawText: String) = runCatching { cleaner.clean(rawText) }
        }
    }

    private fun replacements(table: UserStore.Table) =
        userStore.entries(table).map { Replacement(it.key, it.value) }

    /** True when the user has set up a provider and agreed to this exact address (P5). */
    fun polishReady(): Boolean =
        settings.polishEnabled && settings.polishModel.isNotBlank() &&
            settings.polishConsentUrl == settings.polishUrl &&
            OpenAiPolisher.isSecure(settings.polishUrl)

    override fun polisher(): Polisher? = if (polishReady()) newPolisher() else null

    fun newPolisher(timeoutMillis: Long = TimeUnit.SECONDS.toMillis(4)): OpenAiPolisher = OpenAiPolisher(
        baseUrl = settings.polishUrl,
        apiKey = vault.load(),
        model = settings.polishModel,
        tone = Prompt.Tone.entries.firstOrNull { it.name.equals(settings.polishTone, true) } ?: Prompt.Tone.LIGHT,
        timeoutMillis = timeoutMillis,
    )

    override fun recordHistory(text: String) {
        if (settings.historyEnabled) userStore.addHistory(text, System.currentTimeMillis())
    }

    override fun openApp() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private companion object {
        const val IDLE_RELEASE_MILLIS = 2 * 60 * 1000L
    }
}
