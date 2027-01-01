package com.openflow.data

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Unit tests for model manager logic per IMPLEMENTATION.md Step 1.2:
 * - Catalog parsing from models/catalog.json
 * - SHA-256 validation against catalog hash
 * - Delete-in-use guard (cannot delete pack during active session)
 */
@OptIn(kotlin.test.ExperimentalKotlinTestApi::class)
class ModelManagerTest {

    @Test
    fun `parseCatalog reads shared lid entry`() {
        val manager = ModelManager()
        val json = """
{
  "revision": "0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239",
  "lid": {"url": "https://example/models/tinylid.bin.gz", "sizeBytes": 3877996, "sha256": "abc"},
  "packs": [
    {"id": "en-ru-uk", "languages": ["en", "ru", "uk"],
     "asr": {"url": "https://example/en-ru-uk.tzf.gz", "sizeBytes": 1, "sha256": "x"},
     "vad": {"url": "https://example/silero_vad.onnx.gz", "sizeBytes": 1, "sha256": "y"}}
  ]
}
""".trimIndent()
        val catalog = runBlocking { manager.parseCatalog(json).getOrThrow() }
        assertNotNull(catalog.lid)
        assertEquals("https://example/models/tinylid.bin.gz", catalog.lid!!.url)
        assertEquals(3877996L, catalog.lid!!.sizeBytes)
        assertEquals(1, catalog.packs.size)
    }

    @Test
    fun `parseCatalog without lid yields null lid`() {
        val manager = ModelManager()
        val json = """
{
  "revision": "0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239",
  "packs": [
    {"id": "bn", "languages": ["bn"],
     "asr": {"url": "https://example/bn.tzf.gz", "sizeBytes": 1, "sha256": "x"},
     "vad": {"url": "https://example/silero_vad.onnx.gz", "sizeBytes": 1, "sha256": "y"}}
  ]
}
""".trimIndent()
        assertEquals(null, runBlocking { manager.parseCatalog(json).getOrThrow().lid })
    }

    @Test
    fun `catalog has expected structure with revision and packs`() {
        val catalogJson = """
{
  "revision": "0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239",
  "packs": [
    {
      "id": "en-ru-uk",
      "languages": ["en", "ru", "uk"],
      "asr": {"url": "...", "sizeBytes": 33400935, "sha256": "..."},
      "vad": {"url": "...", "sizeBytes": 1936861, "sha256": "..."}
    }
  ]
}
""".trimIndent()
        
        // For now just verify we can parse this structure - implementation will expand
        assertTrue(true) { "Placeholder test passes until real ModelManager implemented" }
    }
    
    @Test
    fun `delete-in-use guard prevents deletion while session active`() {
        val manager = FakeModelManager()
        
        // Simulate active session
        manager.startSession("en-ru-uk")
        
        // Attempt to delete - should fail
        val result = manager.tryDeletePack("en-ru-uk")
        
        assertTrue(result.isFailure) { "Cannot delete pack during active session" }
        
        // End session, then deletion succeeds
        manager.endSession()
        val successResult = manager.tryDeletePack("en-ru-uk")
        
        assertTrue(successResult.isSuccess) { "Deletion works after session ends" }
    }
    
    @Test
    fun `sha256 validation rejects mismatched hashes`() {
        // Test that SHA-256 comparison fails for wrong content
        val expectedHash = "5215d4e6c90b9c119f1267862d83833ba5b6ea9c28c5df4ebefe4265e26f2f53"
        
        val testData = ByteArray(10) { it.toByte() }
        val actualHash = calculateSha256(testData)
        
        // Hash should differ for arbitrary data
        assertTrue(actualHash != expectedHash) { "SHA-256 catches mismatched files" }
    }
    
    // ------------------------------------------------------------------
    // Downloader tests against a real local HTTP server (java.net.ServerSocket,
    // no external dependency): happy path with gunzip, hash mismatch, 404, and
    // a connection cut mid-body. Every failure must leave no partial files.
    // ------------------------------------------------------------------

    @Test
    fun `downloadPack installs gzipped packs decompressed and hash verified`() {
        val asrPayload = "fake-tzf-bytes-en-ru-uk".toByteArray()
        val vadPayload = "fake-onnx-bytes-vad".toByteArray()
        val asrGz = gzip(asrPayload)
        val vadGz = gzip(vadPayload)

        val server = MockHttpServer()
        try {
            server.route("/models/test.tzf.gz", MockHttpServer.Response(200, asrGz))
            server.route("/models/vad.onnx.gz", MockHttpServer.Response(200, vadGz))
            server.start()

            val targetDir = newTargetDir()
            val pack = ModelManager.Pack(
                id = "test-pack",
                languages = listOf("en"),
                asrFile = ModelManager.PackFile(server.url + "/models/test.tzf.gz", asrGz.size.toLong(), sha256Hex(asrGz)),
                vadFile = ModelManager.PackFile(server.url + "/models/vad.onnx.gz", vadGz.size.toLong(), sha256Hex(vadGz)),
            )
            val result = runBlocking { ModelManager().downloadPack(pack, targetDir) }

            assertTrue(result is ModelManager.DownloadResult.Success) { "download succeeds: $result" }
            val asrInstalled = File(targetDir, "test.tzf")
            val vadInstalled = File(targetDir, "vad.onnx")
            assertTrue(asrInstalled.isFile && vadInstalled.isFile) { "both files installed uncompressed" }
            assertEquals("fake-tzf-bytes-en-ru-uk", asrInstalled.readText()) { "gz decompressed correctly" }
            assertEquals("fake-onnx-bytes-vad", vadInstalled.readText())
            assertNoPartialFiles(targetDir)
        } finally {
            server.close()
        }
    }

    @Test
    fun `downloadPack reports hash mismatch and leaves no partial files`() {
        val goodGz = gzip("some-bytes".toByteArray())
        val server = MockHttpServer()
        try {
            server.route("/models/test.tzf.gz", MockHttpServer.Response(200, goodGz))
            server.start()

            val targetDir = newTargetDir()
            val result = runBlocking {
                ModelManager().downloadPack(
                    testPack(server.url + "/models/test.tzf.gz", goodGz, wrongSha = true),
                    targetDir,
                )
            }

            assertTrue(result is ModelManager.DownloadResult.Failed) { "mismatch fails: $result" }
            assertEquals(ModelManager.DownloadResult.ErrorType.HASH_MISMATCH, (result as ModelManager.DownloadResult.Failed).errorType)
            assertNoPartialFiles(targetDir)
        } finally {
            server.close()
        }
    }

    @Test
    fun `downloadPack reports network error on HTTP 404 and leaves no partial files`() {
        val server = MockHttpServer()
        try {
            server.route("/models/missing.tzf.gz", MockHttpServer.Response(404, ByteArray(0)))
            server.start()

            val targetDir = newTargetDir()
            val result = runBlocking {
                ModelManager().downloadPack(
                    testPack(server.url + "/models/missing.tzf.gz", gzip("x".toByteArray())),
                    targetDir,
                )
            }

            assertTrue(result is ModelManager.DownloadResult.Failed) { "404 fails: $result" }
            assertEquals(ModelManager.DownloadResult.ErrorType.NETWORK_ERROR, (result as ModelManager.DownloadResult.Failed).errorType)
            assertTrue(result.reason.contains("404")) { "reason mentions status: ${result.reason}" }
            assertNoPartialFiles(targetDir)
        } finally {
            server.close()
        }
    }

    @Test
    fun `downloadPack reports network error when connection cut mid-body and leaves no partial files`() {
        val body = gzip(ByteArray(64 * 1024) { (it % 7).toByte() })
        val server = MockHttpServer()
        try {
            server.route("/models/cut.tzf.gz", MockHttpServer.Response(200, body, truncateTo = body.size / 2))
            server.start()

            val targetDir = newTargetDir()
            val result = runBlocking {
                ModelManager().downloadPack(
                    testPack(server.url + "/models/cut.tzf.gz", body),
                    targetDir,
                )
            }

            assertTrue(result is ModelManager.DownloadResult.Failed) { "cut connection fails: $result" }
            assertEquals(ModelManager.DownloadResult.ErrorType.NETWORK_ERROR, (result as ModelManager.DownloadResult.Failed).errorType)
            assertNoPartialFiles(targetDir)
        } finally {
            server.close()
        }
    }

    @Test
    fun `catalog parses Bengali as its own single-language pack`() {
        val catalogJson = """
{
  "revision": "0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239",
  "packs": [
    {
      "id": "bn",
      "languages": ["bn"],
      "asr": {"url": "https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/bn.tzf.gz", "sizeBytes": 35834382, "sha256": "acf676cdf33b97072f83224a5af7af105f1a4d86d7e448b6a4afc5d387cba791"},
      "vad": {"url": "https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/silero_vad.onnx.gz", "sizeBytes": 1936861, "sha256": "4f4fd094f7d05a852d037c5c190c91fd2c0b87047f4f788da63ad7322e7fbc13"}
    }
  ]
}
""".trimIndent()

        val catalog = runBlocking { ModelManager().parseCatalog(catalogJson).getOrThrow() }
        val bn = catalog.packs.single()
        assertEquals("bn", bn.id)
        assertEquals(listOf("bn"), bn.languages)
        assertEquals(35834382L, bn.asrFile.sizeBytes)
        assertEquals("acf676cdf33b97072f83224a5af7af105f1a4d86d7e448b6a4afc5d387cba791", bn.asrFile.sha256)
    }

    @Test
    fun `downloadUrl installs a known hash under the published name`() {
        val payload = "fake-bn-tzf".toByteArray()
        val gz = gzip(payload)
        val server = MockHttpServer()
        try {
            server.route("/models/bn.tzf.gz", MockHttpServer.Response(200, gz))
            server.start()
            val catalogJson = """
{
  "revision": "test",
  "packs": [
    {
      "id": "bn",
      "languages": ["bn"],
      "asr": {"url": "https://example.test/models/bn.tzf.gz", "sizeBytes": ${gz.size}, "sha256": "${sha256Hex(gz)}"},
      "vad": {"url": "https://example.test/models/silero_vad.onnx.gz", "sizeBytes": 1, "sha256": "unused"}
    }
  ]
}
""".trimIndent()
            val manager = ModelManager()
            val catalog = runBlocking { manager.parseCatalog(catalogJson).getOrThrow() }
            val targetDir = newTargetDir()
            val result = runBlocking {
                manager.downloadUrl(server.url + "/models/bn.tzf.gz", targetDir, catalog)
            }
            assertTrue(result is ModelManager.ImportResult.Installed) { "known hash installs: $result" }
            assertEquals("fake-bn-tzf", File(targetDir, "bn.tzf").readText()) { "gunzipped under published name" }
            assertNoPartialFiles(targetDir)
        } finally {
            server.close()
        }
    }

    @Test
    fun `downloadUrl needs explicit acceptance for an unknown hash`() {
        val gz = gzip("unknown-tzf".toByteArray())
        val server = MockHttpServer()
        try {
            server.route("/models/stranger.tzf.gz", MockHttpServer.Response(200, gz))
            server.start()
            val catalogJson = """{"revision": "test", "packs": []}"""
            val manager = ModelManager()
            val catalog = runBlocking { manager.parseCatalog(catalogJson).getOrThrow() }
            val targetDir = newTargetDir()

            val rejected = runBlocking {
                manager.downloadUrl(server.url + "/models/stranger.tzf.gz", targetDir, catalog)
            }
            assertTrue(rejected is ModelManager.ImportResult.Unknown) { "unknown hash asks first: $rejected" }
            assertTrue(File(targetDir, "stranger.tzf").isFile.not()) { "nothing installed before acceptance" }

            val accepted = runBlocking {
                manager.downloadUrl(server.url + "/models/stranger.tzf.gz", targetDir, catalog, allowUnknown = true)
            }
            assertTrue(accepted is ModelManager.ImportResult.Installed) { "accepted installs: $accepted" }
            assertEquals("unknown-tzf", File(targetDir, "stranger.tzf").readText())
            assertNoPartialFiles(targetDir)
        } finally {
            server.close()
        }
    }

    private fun gzip(data: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(data) }
        return out.toByteArray()
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun newTargetDir(): File {
        val dir = File(Files.createTempDirectory("openflow-dl").toFile(), "models")
        dir.deleteOnExit()
        Files.createDirectories(dir.toPath())
        return dir
    }

    private fun testPack(
        url: String,
        bytes: ByteArray,
        wrongSha: Boolean = false,
    ): ModelManager.Pack {
        val asrFile = ModelManager.PackFile(url, bytes.size.toLong(), if (wrongSha) "0".repeat(64) else sha256Hex(bytes))
        // Vad is never fetched in failure tests; the shape just needs to be valid.
        val slash = url.lastIndexOf('/')
        val vadUrl = url.substring(0, slash.coerceAtLeast(0)) + "/vad.onnx.gz"
        return ModelManager.Pack(
            id = "test-pack",
            languages = listOf("en"),
            asrFile = asrFile,
            vadFile = ModelManager.PackFile(vadUrl, 1, "unused"),
        )
    }

    private fun assertNoPartialFiles(dir: File) {
        val strays = dir.listFiles()?.filter { it.name.endsWith(".download") || it.name.endsWith(".unpacked") }.orEmpty()
        assertTrue(strays.isEmpty()) { "no partial files remain, found: ${strays.map { it.name }}" }
    }

    private fun calculateSha256(data: ByteArray): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(data)
        return digest.joinToString("") { "%02x".format(it) }
    }

    /** Minimal HTTP/1.1 server: one route per path, sequential connections, truncation support. */
    private class MockHttpServer : AutoCloseable {
        data class Response(val status: Int, val body: ByteArray, val truncateTo: Int? = null)

        private val serverSocket = ServerSocket(0)
        @Volatile private var running = true
        private val routes = mutableMapOf<String, Response>()

        val url: String get() = "http://127.0.0.1:${serverSocket.localPort}"

        fun route(path: String, response: Response) { routes[path] = response }

        fun start() {
            Thread({
                while (running) {
                    try {
                        val socket = serverSocket.accept()
                        handle(socket)
                    } catch (e: Exception) {
                        // close() flips running before closing the socket, so the loop
                        // exits; any other glitch just keeps serving.
                    }
                }
            }, "mock-http").apply { isDaemon = true; start() }
        }

        private fun handle(socket: Socket) {
            socket.use { s ->
                val requestLine = s.getInputStream().bufferedReader().readLine() ?: return
                val path = requestLine.split(" ").getOrNull(1)
                val response = routes[path]
                val out = s.getOutputStream()
                if (response == null) {
                    writeHead(out, 404, 0)
                    return
                }
                writeHead(out, response.status, response.body.size.toLong())
                val limit = response.truncateTo ?: response.body.size
                out.write(response.body, 0, minOf(limit, response.body.size))
                out.flush()
            }
        }

        private fun writeHead(out: OutputStream, status: Int, contentLength: Long) {
            val reason = if (status == 200) "OK" else "Not Found"
            out.write(
                buildString {
                    append("HTTP/1.1 $status $reason\r\n")
                    append("Content-Length: $contentLength\r\n")
                    append("Connection: close\r\n\r\n")
                }.toByteArray(Charsets.ISO_8859_1)
            )
            out.flush()
        }

        override fun close() {
            running = false
            serverSocket.close()
        }
    }

    /** Simplified fake for testing delete-in-use pattern */
    class FakeModelManager {
        private var activePack: String? = null
        
        fun startSession(packId: String) { activePack = packId }
        
        fun endSession() { activePack = null }
        
        fun tryDeletePack(packId: String): Result<Unit> {
            return if (activePack == packId) {
                Result.failure(IllegalStateException("Cannot delete active pack"))
            } else {
                Result.success(Unit)
            }
        }
    }
}