package com.openflow.data

import java.io.File
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class ModelFilesTest {

    @TempDir
    lateinit var dir: File

    private val manager = ModelManager()

    private fun gzip(data: ByteArray): ByteArray =
        java.io.ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(data) } }.toByteArray()

    private fun sha(data: ByteArray) =
        MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }

    private val archive = gzip("model".toByteArray())

    private fun pack() = ModelManager.Pack(
        "en",
        listOf("en"),
        ModelManager.PackFile("https://example.invalid/en.tzf.gz", archive.size.toLong(), sha(archive)),
        ModelManager.PackFile("https://example.invalid/silero_vad.onnx.gz", 1, "0"),
    )

    private fun catalog() = ModelManager.Catalog(ModelManager.Revision("r"), listOf(pack()))

    @Test
    fun lowStorageFailsBeforeAnyDownload() = runBlocking {
        val result = ModelManager(freeSpace = { 1 }).downloadPack(pack(), dir)
        assertEquals(ModelManager.DownloadResult.ErrorType.STORAGE_FULL, (result as ModelManager.DownloadResult.Failed).errorType)
        assertTrue(dir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun sweepRemovesOnlyTemps() {
        listOf("en.tzf.download", "en.tzf.unpacked", "en.tzf").forEach { File(dir, it).writeText("x") }
        manager.sweepTemps(dir)
        assertEquals(listOf("en.tzf"), dir.list()!!.toList())
    }

    @Test
    fun knownArchiveImportsUnderItsCatalogName() = runBlocking {
        val result = manager.importFile(archive.inputStream(), "renamed.bin", dir, catalog())
        assertTrue(result is ModelManager.ImportResult.Installed)
        assertEquals("model", File(dir, "en.tzf").readText())
        assertEquals(listOf("en"), manager.installedPacks(dir))
    }

    @Test
    fun unknownModelNeedsConfirmation() = runBlocking {
        val first = manager.importFile("abc".byteInputStream(), "mine.tzf", dir, catalog())
        assertEquals(ModelManager.ImportResult.Unknown, first)
        assertTrue(manager.installedPacks(dir).isEmpty())
        val second = manager.importFile("abc".byteInputStream(), "mine.tzf", dir, catalog(), allowUnknown = true)
        assertTrue(second is ModelManager.ImportResult.Installed)
        assertEquals(listOf("mine"), manager.installedPacks(dir))
    }

    @Test
    fun unverifiedFileCannotReplaceACatalogModelOrBeAnotherType() = runBlocking {
        for (name in listOf("en.tzf", "notes.txt")) {
            val result = manager.importFile("abc".byteInputStream(), name, dir, catalog(), allowUnknown = true)
            assertTrue(result is ModelManager.ImportResult.Rejected, name)
        }
        assertTrue(dir.list()!!.isEmpty())
    }

    @Test
    fun deleteRespectsUseAndDropsDetectorWithLastPack() {
        File(dir, "en.tzf").writeText("x")
        File(dir, "silero_vad.onnx").writeText("x")
        manager.startSession("en")
        assertTrue(manager.deletePack(dir, "en").isFailure)
        manager.endSession()
        assertTrue(manager.deletePack(dir, "en").isSuccess)
        assertFalse(File(dir, "silero_vad.onnx").exists())
    }
}
