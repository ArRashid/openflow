package com.openflow.app

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.openflow.data.ModelManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File

/**
 * Phase 0.1 scaffold placeholder: app name, an honest model-pack status block read from
 * disk (catalog revision, installed packs with sizes), and working actions (refresh,
 * dictation harness, real pack downloads). Step 1.4 onboarding replaces this screen.
 * Coroutines are used only to keep the download UI responsive; parsing stays synchronous.
 */
class MainActivity : Activity() {

    companion object {
        /** Debug-push location used by the emulator harnesses. */
        private val DEBUG_MODELS_DIR = File("/data/local/tmp/openflow")
        /** Production candidate location inside app-private storage. */
        private const val PROD_MODELS_REL = "models"
    }

    private lateinit var statusText: TextView
    private lateinit var downloadButton: Button
    private val modelManager = ModelManager()
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onDestroy() {
        appScope.cancel()
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 64, 48, 48)
        }

        root.addView(TextView(this).apply {
            text = getString(R.string.app_name)
            textSize = 28f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 40)
        })

        statusText = TextView(this).apply {
            textSize = 15f
            setTextIsSelectable(true)
        }
        root.addView(statusText)

        root.addView(actionButton("Refresh") { statusText.text = buildStatus() })
        root.addView(actionButton("Dictation test") { launchDictationTest() })

        downloadButton = actionButton("Download packs") { startPackDownloads() }
        root.addView(downloadButton)

        setContentView(ScrollView(this).apply { addView(root) })

        statusText.text = buildStatus()
    }

    private fun actionButton(label: String, onClick: () -> Unit): Button = Button(this).apply {
        text = label
        isAllCaps = false
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).also { it.topMargin = 24 }
        setOnClickListener { onClick() }
    }

    /** Launches the debug dictation harness; release builds get an honest toast instead. */
    private fun launchDictationTest() {
        val intent = Intent().setComponent(
            ComponentName(packageName, "com.openflow.app.DictationCheckActivity")
        )
        try {
            startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(this, "Dictation test is not available in this build", Toast.LENGTH_SHORT).show()
        }
    }

    /** Reads catalog + installed files; never throws — reports what it sees. */
    private fun buildStatus(): String {
        val sb = StringBuilder("Model packs (Step 1.2)\n\n")

        val catalogSource = loadCatalogText()
        if (catalogSource == null) {
            return sb.toString() + "Catalog not found.\nExpected in app assets or at:\n" +
                DEBUG_MODELS_DIR.path + "/catalog.json\nor " + filesDir.path + "/" + PROD_MODELS_REL + "/catalog.json"
        }

        val json = try {
            JSONObject(catalogSource)
        } catch (e: Exception) {
            return sb.toString() + "Catalog unreadable: ${e.javaClass.simpleName}"
        }

        sb.append("Catalog: found\n")
        val revision = json.optString("revision", "")
        if (revision.isNotEmpty()) sb.append("revision ").append(revision.take(8)).append("…\n")
        sb.append('\n')

        val packs = try {
            json.getJSONArray("packs")
        } catch (e: Exception) {
            return sb.toString()
        }

        for (i in 0 until packs.length()) {
            val pack = try {
                packs.getJSONObject(i)
            } catch (e: Exception) {
                continue
            }
            val id = pack.optString("id", "?")
            val langs = try {
                val arr = pack.getJSONArray("languages")
                (0 until arr.length()).joinToString(" ") { arr.getString(it) }
            } catch (e: Exception) { "?" }

            val asrFile = findInstalled(id, exts = listOf(".tzf", ".tzf.gz"))
            sb.append("• ").append(id).append(" [").append(langs).append("]\n")
            if (asrFile != null) {
                sb.append("    installed: ").append(formatSize(asrFile.length())).append('\n')
            } else {
                val expected = try { pack.getJSONObject("asr").getLong("sizeBytes") } catch (e: Exception) { 0L }
                sb.append("    not installed")
                    .append(if (expected > 0) " (" + formatSize(expected) + " gz)" else "")
                    .append('\n')
            }
        }

        return sb.toString()
    }

    /**
     * Downloads every catalog pack that is not installed yet, one after another, showing
     * per-file progress. Disables the button for the duration; never crashes the screen —
     * failures surface as a toast plus the honest status block.
     */
    private fun startPackDownloads() {
        if (!downloadButton.isEnabled) return
        downloadButton.isEnabled = false
        statusText.text = "Checking catalog…"

        val catalogText = loadCatalogText()
        if (catalogText == null) {
            Toast.makeText(this, "Catalog unavailable", Toast.LENGTH_SHORT).show()
            finishDownloadAttempt()
            return
        }

        appScope.launch {
            val catalogResult = modelManager.parseCatalog(catalogText)
            if (catalogResult.isFailure) {
                Toast.makeText(this@MainActivity, "Catalog unreadable: ${catalogResult.exceptionOrNull()?.message}", Toast.LENGTH_LONG).show()
                finishDownloadAttempt()
                return@launch
            }
            val catalog = catalogResult.getOrThrow()

            val missing = catalog.packs.filter { findInstalled(it.id, listOf(".tzf", ".tzf.gz")) == null }
            if (missing.isEmpty()) {
                Toast.makeText(this@MainActivity, "All packs already installed", Toast.LENGTH_SHORT).show()
                statusText.text = buildStatus()
                finishDownloadAttempt()
                return@launch
            }

            val targetDir = File(filesDir, PROD_MODELS_REL)
            var lastFailure: String? = null
            for (pack in missing) {
                if (isFinishing || isDestroyed) return@launch
                statusText.text = "Downloading ${pack.id}…"
                var lastReported = -1L
                val result = modelManager.downloadPack(
                    pack,
                    targetDir,
                    onProgress = { label, done, total ->
                        val progressMb = done / (256 * 1024)
                        if (progressMb != lastReported) {
                            lastReported = progressMb
                            statusText.post {
                                if (!isFinishing && !isDestroyed) {
                                    statusText.text = "Downloading ${pack.id} — $label ${formatSize(done)} / ${formatSize(total)}"
                                }
                            }
                        }
                    }
                )
                when (result) {
                    is ModelManager.DownloadResult.Success -> Unit
                    is ModelManager.DownloadResult.Failed -> lastFailure = result.reason
                }
            }

            statusText.text = buildStatus()
            if (lastFailure != null) {
                Toast.makeText(this@MainActivity, "Download failed: $lastFailure", Toast.LENGTH_LONG).show()
            }
            finishDownloadAttempt()
        }
    }

    /** Re-enables the Download packs button; called on every exit path of [startPackDownloads]. */
    private fun finishDownloadAttempt() {
        if (!isFinishing && !isDestroyed) downloadButton.isEnabled = true
    }

    private fun firstExisting(vararg files: File): File? = files.firstOrNull { it.isFile }

    /** Disk catalog first (harness push or production install), then the copy bundled in the APK. */
    private fun loadCatalogText(): String? {
        val onDisk = firstExisting(
            File(DEBUG_MODELS_DIR, "catalog.json"),
            File(filesDir, "$PROD_MODELS_REL/catalog.json"),
        )
        if (onDisk != null) {
            runCatching { onDisk.readText() }.getOrNull()?.let { return it }
        }
        return runCatching {
            assets.open("catalog.json").bufferedReader().use { it.readText() }
        }.getOrNull()
    }

    /** Locates the uncompressed (harness) or gzipped (production candidate) ASR file for a pack. */
    private fun findInstalled(packId: String, exts: List<String>): File? {
        val candidates = mutableListOf<File>()
        for (ext in exts) {
            candidates += File(DEBUG_MODELS_DIR, packId + ext)
            candidates += File(filesDir, "$PROD_MODELS_REL/$packId$ext")
        }
        return firstExisting(*candidates.toTypedArray())
    }

    private fun formatSize(bytes: Long): String =
        if (bytes >= 1_000_000) String.format("%.1f MB", bytes / 1_000_000.0)
        else String.format("%.1f kB", bytes / 1_000.0)
}