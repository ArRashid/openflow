package com.openflow.app

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import com.openflow.asr.TinyAsrEngine
import com.openflow.data.ModelManager
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/** The catalog, the installed models, and the one download that may be running. */
class PackRepository(private val context: Context) {

    val models = ModelManager()
    val dir = File(context.noBackupFilesDir, "models")

    val catalog: ModelManager.Catalog = runBlocking {
        models.parseCatalog(context.assets.open("catalog.json").bufferedReader().use { it.readText() }).getOrThrow()
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val main = Handler(Looper.getMainLooper())
    private val imported = context.getSharedPreferences("importedPacks", Context.MODE_PRIVATE)
    private var download: Job? = null

    /** Progress line of the running download, or the last failure. Read on the main thread. */
    var status: String = ""
        private set
    val downloading: Boolean get() = download?.isActive == true

    /** The pack being downloaded ([LID] for language detection); null for a download by address. */
    var downloadingId: String? = null
        private set

    /** Share of the current file that has arrived, or null while unknown. */
    var fraction: Float? = null
        private set

    /** Set by the packs screen while it is visible. */
    var onChange: (() -> Unit)? = null

    init {
        // Earlier builds installed into filesDir.
        val old = File(context.filesDir, "models")
        if (old.isDirectory && !dir.exists()) old.renameTo(dir)
        models.sweepTemps(dir)
    }

    private val vadReady: Boolean get() = models.vadFile(dir).length() > 0

    val lidReady: Boolean get() = models.lidFile(dir).length() > 0

    fun isTuned(language: String): Boolean = language in TUNED

    /** Downloads the shared tinylid detection model once (Phase 5.1). */
    fun downloadLid() {
        val lid = catalog.lid ?: return
        download?.cancel()
        begin(LID)
        download = scope.launch {
            val result = models.downloadLid(lid, dir)
            status = if (result is ModelManager.DownloadResult.Success) {
                context.getString(R.string.packs_lid_installed)
            } else {
                context.getString(R.string.packs_download_failed, (result as? ModelManager.DownloadResult.Failed)?.reason ?: "")
            }
            download = null
            downloadingId = null
            onChange?.invoke()
        }
        onChange?.invoke()
    }

    private fun begin(id: String?) {
        downloadingId = id
        fraction = null
        status = context.getString(R.string.packs_starting)
    }

    fun installed(): List<String> = models.installedPacks(dir)

    fun languagesOf(packId: String): List<String> =
        catalog.packs.firstOrNull { it.id == packId }?.languages
            ?: imported.getString(packId, null)?.split(',')?.filter { it.isNotBlank() }
            ?: emptyList()

    /** Usable languages, the two tuned ones first. */
    fun languages(): List<String> {
        if (!vadReady) return emptyList()
        return installed().flatMap { languagesOf(it) }.distinct()
            .sortedBy { TUNED.indexOf(it).let { i -> if (i < 0) TUNED.size else i } }
    }

    fun packFor(language: String): String? =
        if (!vadReady) null else installed().firstOrNull { language in languagesOf(it) }

    /** Catalog packs in catalog order, each containing [language] — for per-language download. */
    fun packForLanguage(language: String): ModelManager.Pack? =
        catalog.packs.firstOrNull { language in it.languages }

    /** Every language in the catalog, in catalog order, deduplicated. */
    fun catalogLanguages(): List<String> =
        catalog.packs.flatMap { it.languages }.distinct()

    /** Blocking. */
    fun load(packId: String): TinyAsrEngine {
        val engine = TinyAsrEngine()
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
        engine.load(models.modelFile(dir, packId).path, models.vadFile(dir).path, threads).onFailure {
            engine.close()
            throw it
        }
        return engine
    }

    fun download(pack: ModelManager.Pack) {
        if (downloading) return
        begin(pack.id)
        download = scope.launch {
            var lastShown = -1L
            val result = models.downloadPack(pack, dir) { file, done, total ->
                if (done / PROGRESS_STEP != lastShown) {
                    lastShown = done / PROGRESS_STEP
                    showProgress(file, done, total)
                }
            }
            status = when (result) {
                is ModelManager.DownloadResult.Success -> ""
                is ModelManager.DownloadResult.Failed ->
                    context.getString(R.string.packs_failed, result.reason)
            }
            download = null
            downloadingId = null
            onChange?.invoke()
        }
        onChange?.invoke()
    }

    /**
     * Downloads a voice file from an https [url], with the same progress and cancel as a pack.
     * [onDone] gets [ModelManager.ImportResult.Unknown] for a file outside the catalog unless
     * [allowUnknown]. It is not called when the download is cancelled.
     */
    fun downloadUrl(url: String, allowUnknown: Boolean, onDone: (ModelManager.ImportResult) -> Unit) {
        if (downloading) return
        if (!url.startsWith("https://")) { // P8
            onDone(ModelManager.ImportResult.Rejected(context.getString(R.string.packs_url_invalid)))
            return
        }
        begin(null)
        download = scope.launch {
            var lastShown = -1L
            val downloaded = models.downloadUrl(url, dir, catalog, allowUnknown) { file, done, total ->
                if (done / PROGRESS_STEP != lastShown) {
                    lastShown = done / PROGRESS_STEP
                    // The server may not send a length.
                    showProgress(file, done, total.coerceAtLeast(done))
                }
            }
            val result = if (downloaded is ModelManager.ImportResult.Installed) {
                withContext(Dispatchers.IO) { register(downloaded.file) }
            } else {
                downloaded
            }
            status = ""
            download = null
            onDone(result)
        }
        onChange?.invoke()
    }

    private fun showProgress(file: String, done: Long, total: Long) {
        val text = context.getString(R.string.packs_progress, file, done / 1_000_000.0, total / 1_000_000.0)
        main.post {
            if (downloading) {
                status = text
                fraction = if (total > done) done.toFloat() / total else null
                onChange?.invoke()
            }
        }
    }

    fun cancelDownload() {
        download?.cancel()
        download = null
        downloadingId = null
        status = ""
        onChange?.invoke()
    }

    fun delete(packId: String): Result<Unit> = models.deletePack(dir, packId).onSuccess {
        imported.edit().remove(packId).apply()
    }

    suspend fun import(uri: Uri, allowUnknown: Boolean): ModelManager.ImportResult = withContext(Dispatchers.IO) {
        val name = context.contentResolver
            .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
            ?: uri.lastPathSegment.orEmpty()
        val stream = context.contentResolver.openInputStream(uri)
            ?: return@withContext ModelManager.ImportResult.Rejected(context.getString(R.string.packs_unreadable))
        val result = stream.use { models.importFile(it, name, dir, catalog, allowUnknown) }
        if (result is ModelManager.ImportResult.Installed) register(result.file) else result
    }

    /** An imported model outside the catalog must load once so we know its languages. */
    private fun register(file: File): ModelManager.ImportResult {
        val packId = file.name.removeSuffix(".tzf")
        if (!file.name.endsWith(".tzf") || catalog.packs.any { it.id == packId }) {
            return ModelManager.ImportResult.Installed(file)
        }
        if (!vadReady) {
            file.delete()
            return ModelManager.ImportResult.Rejected(context.getString(R.string.packs_need_vad))
        }
        return try {
            load(packId).use { engine ->
                imported.edit().putString(packId, engine.languages().joinToString(",")).apply()
            }
            ModelManager.ImportResult.Installed(file)
        } catch (e: Exception) {
            file.delete()
            ModelManager.ImportResult.Rejected(e.message.orEmpty())
        }
    }

    companion object {
        const val LID = "lid"
        private val TUNED = listOf("en", "hi")
        private const val PROGRESS_STEP = 512 * 1024L
    }
}
