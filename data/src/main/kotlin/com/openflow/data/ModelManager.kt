package com.openflow.data

import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import org.json.JSONArray
import org.json.JSONObject

/**
 * Manages model packs: downloads from pinned Hugging Face revision, validates SHA-256 hashes,
 * installs atomically, and enforces delete-in-use guards. Lives in :data module to own storage logic (R1/R8).
 */
class ModelManager(
    private val freeSpace: (File) -> Long = { it.usableSpace },
) {
    
    data class Revision(val hash: String)

    sealed interface PackType {
        data object ASR : PackType
        data object VAD : PackType
    }

    data class PackFile(
        val url: String,
        val sizeBytes: Long,
        val sha256: String
    )

    data class Pack(
        val id: String,
        val languages: List<String>,
        val asrFile: PackFile,
        val vadFile: PackFile
    )

    data class Catalog(val revision: Revision, val packs: List<Pack>, val lid: PackFile? = null)

    sealed interface DownloadResult {
        data class Success(val installedPath: File) : DownloadResult
        
        data class Failed(
            val reason: String,
            val errorType: ErrorType = ErrorType.UNKNOWN
        ) : DownloadResult

        enum class ErrorType {
            HASH_MISMATCH, NETWORK_ERROR, STORAGE_FULL, UNZIP_ERROR, DELETE_IN_USE, UNKNOWN
        }
    }

    data class StorageCheck(
        val availableBytes: Long,
        val requiredBytes: Long,
        val sufficient: Boolean
    )

    private val activePacks = mutableSetOf<String>()
    private var catalogCache: Catalog? = null
    
    fun calculateSha256(data: ByteArray): String = sha256Hex(MessageDigest.getInstance("SHA-256").digest(data))

    private fun sha256Hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    suspend fun parseCatalog(jsonStr: String): Result<Catalog> = withContext(Dispatchers.IO) {
        try {
            val json = JSONObject(jsonStr)
            
            val revisionHash = json.getString("revision")
            val packsArray = json.getJSONArray("packs")
            
            val packs = (0 until packsArray.length()).map { i ->
                parsePack(packsArray.getJSONObject(i))
            }
            
            val lid = if (json.has("lid")) parsePackFile(json.getJSONObject("lid")) else null
            catalogCache = Catalog(Revision(revisionHash), packs, lid)
            Result.success(catalogCache!!)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun parsePack(obj: JSONObject): Pack {
        val id = obj.getString("id")
        val languagesJson = obj.getJSONArray("languages")
        val languages = (0 until languagesJson.length()).map { j -> languagesJson.getString(j) }
        
        return Pack(
            id = id,
            languages = languages,
            asrFile = parsePackFile(obj.getJSONObject("asr")),
            vadFile = parsePackFile(obj.getJSONObject("vad"))
        )
    }

    private fun parsePackFile(obj: JSONObject): PackFile {
        return PackFile(
            url = obj.getString("url"),
            sizeBytes = obj.getLong("sizeBytes"),
            sha256 = obj.getString("sha256")
        )
    }

    // ------------------------------------------------------------------
    // Downloader (Step 1.2): stream from the pinned revision, verify SHA-256,
    // decompress when gzipped, then rename atomically into place.
    // ------------------------------------------------------------------

    private class DownloadFailure(
        val errorType: DownloadResult.ErrorType,
        message: String
    ) : Exception(message)

    /**
     * Downloads and installs every file of [pack] into [targetDir]. Files already present are
     * kept; each remaining file is streamed to a temporary file, SHA-256 checked against the
     * catalog, decompressed when gzipped, then renamed into place. Any failure leaves no partial
     * files behind. [onProgress] reports per-file byte counts and runs on the IO dispatcher.
     */
    suspend fun downloadPack(
        pack: Pack,
        targetDir: File,
        onProgress: (label: String, doneBytes: Long, totalBytes: Long) -> Unit = { _, _, _ -> }
    ): DownloadResult = withContext(Dispatchers.IO) {
        try {
            if (!targetDir.exists() && !targetDir.mkdirs()) {
                throw DownloadFailure(DownloadResult.ErrorType.STORAGE_FULL, "cannot create directory $targetDir")
            }
            val asrPath = installPackFile(pack.asrFile, targetDir, onProgress)
            installPackFile(pack.vadFile, targetDir, onProgress)
            DownloadResult.Success(asrPath)
        } catch (failure: DownloadFailure) {
            DownloadResult.Failed(failure.message ?: "download failed", failure.errorType)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            DownloadResult.Failed(error.message ?: "download failed", DownloadResult.ErrorType.UNKNOWN)
        }
    }

    private suspend fun installPackFile(
        file: PackFile,
        targetDir: File,
        onProgress: (String, Long, Long) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val fileName = file.url.substringAfterLast('/').ifBlank {
            throw DownloadFailure(DownloadResult.ErrorType.NETWORK_ERROR, "catalog url has no file name")
        }
        val finalName = if (fileName.endsWith(".gz")) fileName.dropLast(3) else fileName
        val finalFile = File(targetDir, finalName)

        // Idempotent installs: an existing file is trusted as-is. Re-hashing a 30+ MB model on
        // every launch costs more than it saves; removal goes through tryDeletePack.
        if (finalFile.exists() && finalFile.length() > 0) return@withContext finalFile

        // The archive and the unpacked model exist side by side; packs unpack to under 2x.
        val storage = checkStorageAvailable(targetDir, file.sizeBytes * 3)
        if (!storage.sufficient) {
            throw DownloadFailure(
                DownloadResult.ErrorType.STORAGE_FULL,
                "not enough storage: need ${storage.requiredBytes / 1_000_000} MB, " +
                    "${storage.availableBytes / 1_000_000} MB free"
            )
        }

        val archiveTmp = File(targetDir, "$finalName.download")
        val unpackedTmp = File(targetDir, "$finalName.unpacked")
        try {
            downloadToTemp(file, archiveTmp, onProgress)
            if (fileName.endsWith(".gz")) {
                gunzipTo(archiveTmp, unpackedTmp)
                Files.move(unpackedTmp.toPath(), finalFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
            } else {
                Files.move(archiveTmp.toPath(), finalFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            finalFile
        } finally {
            archiveTmp.delete()
            unpackedTmp.delete()
        }
    }

    private suspend fun downloadToTemp(file: PackFile, target: File, onProgress: (String, Long, Long) -> Unit) {
        val connection = URL(file.url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        try {
            val status = connection.responseCode
            if (status != HttpURLConnection.HTTP_OK) {
                throw DownloadFailure(DownloadResult.ErrorType.NETWORK_ERROR, "HTTP $status for ${file.url}")
            }

            var downloaded = 0L
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(8192)
            target.outputStream().use { out ->
                connection.inputStream.use { input ->
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        digest.update(buffer, 0, read)
                        out.write(buffer, 0, read)
                        downloaded += read
                        onProgress(file.url.substringAfterLast('/'), downloaded, file.sizeBytes)
                    }
                }
            }
            if (downloaded != file.sizeBytes) {
                throw DownloadFailure(
                    DownloadResult.ErrorType.NETWORK_ERROR,
                    "expected ${file.sizeBytes} bytes for '${file.url}', got $downloaded"
                )
            }
            val actualHash = sha256Hex(digest.digest())
            if (actualHash != file.sha256.trim().lowercase()) {
                throw DownloadFailure(
                    DownloadResult.ErrorType.HASH_MISMATCH,
                    "'${file.url}' hash mismatch: expected ${file.sha256}, got $actualHash"
                )
            }
        } catch (failure: DownloadFailure) {
            throw failure
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            throw DownloadFailure(DownloadResult.ErrorType.NETWORK_ERROR, "network error: ${error.message}")
        } finally {
            connection.disconnect()
        }
    }

    private fun gunzipTo(archive: File, target: File) {
        try {
            archive.inputStream().use { input ->
                GZIPInputStream(input).use { gzip ->
                    target.outputStream().use { out -> gzip.copyTo(out) }
                }
            }
        } catch (error: Exception) {
            throw DownloadFailure(
                DownloadResult.ErrorType.UNZIP_ERROR,
                "cannot decompress ${archive.name}: ${error.message}"
            )
        }
    }

    suspend fun checkStorageAvailable(dir: File, requiredBytes: Long): StorageCheck = withContext(Dispatchers.IO) {
        val freeBytes = freeSpace(dir)
        StorageCheck(freeBytes, requiredBytes, freeBytes >= requiredBytes)
    }

    // ------------------------------------------------------------------
    // Installed files
    // ------------------------------------------------------------------

    /** Removes temp files left by a process killed mid-download or mid-unzip. Call at start-up. */
    fun sweepTemps(dir: File) {
        dir.listFiles()
            ?.filter { f -> TEMP_SUFFIXES.any { f.name.endsWith(it) } }
            ?.forEach { it.delete() }
    }

    fun vadFile(dir: File): File = File(dir, VAD_NAME)

    fun lidFile(dir: File): File = File(dir, LID_NAME)

    /** Downloads the shared tinylid detection model once, like the VAD. */
    suspend fun downloadLid(lid: PackFile, targetDir: File): DownloadResult = withContext(Dispatchers.IO) {
        try {
            if (!targetDir.exists() && !targetDir.mkdirs()) {
                throw DownloadFailure(DownloadResult.ErrorType.STORAGE_FULL, "cannot create directory $targetDir")
            }
            DownloadResult.Success(installPackFile(lid, targetDir) { _, _, _ -> })
        } catch (failure: DownloadFailure) {
            DownloadResult.Failed(failure.message ?: "download failed", failure.errorType)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            DownloadResult.Failed(error.message ?: "download failed", DownloadResult.ErrorType.UNKNOWN)
        }
    }

    fun modelFile(dir: File, packId: String): File = File(dir, "$packId.tzf")

    /** Ids of every recogniser on disk, downloaded or imported. */
    fun installedPacks(dir: File): List<String> =
        dir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".tzf") && it.length() > 0 }
            ?.map { it.name.removeSuffix(".tzf") }
            ?.sorted()
            .orEmpty()

    /** Deletes one recogniser; the shared speech detector goes with the last one. */
    fun deletePack(dir: File, packId: String): Result<Unit> {
        if (isPackActive(packId)) {
            return Result.failure(IllegalStateException("Cannot delete '$packId': session is active"))
        }
        val file = modelFile(dir, packId)
        if (file.exists() && !file.delete()) {
            return Result.failure(IllegalStateException("Could not delete '$packId'"))
        }
        if (installedPacks(dir).isEmpty()) vadFile(dir).delete()
        return Result.success(Unit)
    }

    // ------------------------------------------------------------------
    // File import (P9): a file whose hash is in the catalog installs directly; anything else
    // only after the user confirms a warning.
    // ------------------------------------------------------------------

    sealed interface ImportResult {
        data class Installed(val file: File) : ImportResult

        /** Not in the catalog. Nothing was installed; retry with `allowUnknown` to accept it. */
        data object Unknown : ImportResult

        data class Rejected(val reason: String) : ImportResult
    }

    suspend fun importFile(
        input: InputStream,
        displayName: String,
        dir: File,
        catalog: Catalog,
        allowUnknown: Boolean = false,
    ): ImportResult = withContext(Dispatchers.IO) {
        if (!dir.exists() && !dir.mkdirs()) return@withContext ImportResult.Rejected("cannot create $dir")
        val staged = File(dir, "import.download")
        val unpacked = File(dir, "import.unpacked")
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            staged.outputStream().use { out ->
                val buffer = ByteArray(8192)
                var total = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > MAX_IMPORT_BYTES) return@withContext ImportResult.Rejected("file is too large")
                    digest.update(buffer, 0, read)
                    out.write(buffer, 0, read)
                }
            }
            installStaged(sha256Hex(digest.digest()), displayName, staged, unpacked, dir, catalog, allowUnknown)
        } catch (e: java.io.IOException) {
            ImportResult.Rejected("could not copy the file: ${e.message}")
        } finally {
            staged.delete()
            unpacked.delete()
        }
    }

    /**
     * Installs a staged file whose SHA-256 is [hash]. A hash in the catalog installs under the
     * published name; anything else needs `allowUnknown` (P9) and may never replace a verified
     * model. Shared by file import and direct URL download.
     */
    private fun installStaged(
        hash: String,
        displayName: String,
        staged: File,
        unpacked: File,
        dir: File,
        catalog: Catalog,
        allowUnknown: Boolean,
    ): ImportResult {
        val files = catalog.packs.flatMap { listOf(it.asrFile, it.vadFile) }
        val known = files.firstOrNull { it.sha256.equals(hash, ignoreCase = true) }

        val name = known?.url?.substringAfterLast('/') ?: displayName.substringAfterLast('/')
        val finalName = name.removeSuffix(".gz")
        if (known == null) {
            if (!finalName.endsWith(".tzf") || !SAFE_NAME.matches(finalName)) {
                return ImportResult.Rejected("not a model file (.tzf or .tzf.gz)")
            }
            // Never let an unverified file replace a verified model.
            val catalogNames = files.map { it.url.substringAfterLast('/').removeSuffix(".gz") }
            if (finalName in catalogNames) {
                return ImportResult.Rejected("does not match the published $finalName")
            }
            if (!allowUnknown) return ImportResult.Unknown
        }

        val source = if (name.endsWith(".gz")) {
            try {
                gunzipTo(staged, unpacked)
            } catch (e: DownloadFailure) {
                return ImportResult.Rejected("cannot decompress the file")
            }
            unpacked
        } else {
            staged
        }
        val target = File(dir, finalName)
        Files.move(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        return ImportResult.Installed(target)
    }

    /**
     * Downloads any voice file directly from [url] (for example a Hugging Face resolve link),
     * streaming it to a temp file while hashing it. A hash in the catalog installs under the
     * published name; anything else follows the P9 warning flow via [allowUnknown]. Size and
     * hash are only enforced when the catalog knows the file — a URL the catalog does not know
     * cannot be checked against anything.
     */
    suspend fun downloadUrl(
        url: String,
        dir: File,
        catalog: Catalog,
        allowUnknown: Boolean = false,
        onProgress: (label: String, doneBytes: Long, totalBytes: Long) -> Unit = { _, _, _ -> },
    ): ImportResult = withContext(Dispatchers.IO) {
        if (!dir.exists() && !dir.mkdirs()) return@withContext ImportResult.Rejected("cannot create $dir")
        val name = url.substringAfterLast('/')
        if (!name.endsWith(".tzf") && !name.endsWith(".tzf.gz")) {
            return@withContext ImportResult.Rejected("not a model file (.tzf or .tzf.gz)")
        }
        val staged = File(dir, "url.download")
        val unpacked = File(dir, "url.unpacked")
        try {
            val hash = streamUrlToTemp(url, staged, onProgress)
            installStaged(hash, name, staged, unpacked, dir, catalog, allowUnknown)
        } catch (failure: DownloadFailure) {
            ImportResult.Rejected(failure.message ?: "download failed")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            ImportResult.Rejected(error.message ?: "download failed")
        } finally {
            staged.delete()
            unpacked.delete()
        }
    }

    /** Streams [url] to [target], returning its SHA-256 hex. No size/hash expectation. */
    private suspend fun streamUrlToTemp(
        url: String,
        target: File,
        onProgress: (String, Long, Long) -> Unit,
    ): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        var hash: String? = null
        try {
            val status = connection.responseCode
            if (status != HttpURLConnection.HTTP_OK) {
                throw DownloadFailure(DownloadResult.ErrorType.NETWORK_ERROR, "HTTP $status for $url")
            }
            val total = connection.contentLengthLong
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(8192)
            var downloaded = 0L
            target.outputStream().use { out ->
                connection.inputStream.use { input ->
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (downloaded + read > MAX_IMPORT_BYTES) {
                            throw DownloadFailure(DownloadResult.ErrorType.STORAGE_FULL, "file is too large")
                        }
                        digest.update(buffer, 0, read)
                        out.write(buffer, 0, read)
                        downloaded += read
                        onProgress(url.substringAfterLast('/'), downloaded, total)
                    }
                }
            }
            hash = sha256Hex(digest.digest())
        } catch (failure: DownloadFailure) {
            throw failure
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            throw DownloadFailure(DownloadResult.ErrorType.NETWORK_ERROR, "network error: ${error.message}")
        } finally {
            connection.disconnect()
        }
        return hash ?: throw DownloadFailure(DownloadResult.ErrorType.NETWORK_ERROR, "network error: no hash computed")
    }

    suspend fun tryDeletePack(packId: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (isPackActive(packId)) {
            return@withContext Result.failure(IllegalStateException("Cannot delete '$packId': session is active"))
        }
        // Cleanup logic would go here in production
        Result.success(Unit)
    }

    fun startSession(packId: String) { activePacks.add(packId) }
    
    fun endSession() { activePacks.clear() }
    
    fun isPackActive(packId: String): Boolean = activePacks.contains(packId)

    private companion object {
        const val LID_NAME = "tinylid.bin"
        const val VAD_NAME = "silero_vad.onnx"
        const val MAX_IMPORT_BYTES = 200L * 1024 * 1024
        val TEMP_SUFFIXES = listOf(".download", ".unpacked")
        val SAFE_NAME = Regex("[A-Za-z0-9._-]+")
    }
}
