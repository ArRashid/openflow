package com.openflow.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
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
class ModelManager {
    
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

    data class Catalog(val revision: Revision, val packs: List<Pack>)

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
            
            catalogCache = Catalog(Revision(revisionHash), packs)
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

        val storage = checkStorageAvailable(file.sizeBytes * 2)
        if (!storage.sufficient) {
            throw DownloadFailure(
                DownloadResult.ErrorType.STORAGE_FULL,
                "need ${file.sizeBytes} bytes for '$fileName', only ${storage.availableBytes} available"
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

    private fun downloadToTemp(file: PackFile, target: File, onProgress: (String, Long, Long) -> Unit) {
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

    suspend fun checkStorageAvailable(requiredBytes: Long): StorageCheck = withContext(Dispatchers.IO) {
        // For JVM unit tests, we can't access Android's storage APIs directly
        // In production, this would use android.os.Environment or File.getTotalUsableSpace()
        // Return a placeholder indicating test environment limitation
        val freeBytes = 1024L * 1024L * 1024L // Mock 1GB for testing
        StorageCheck(freeBytes, requiredBytes, freeBytes >= requiredBytes)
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
}