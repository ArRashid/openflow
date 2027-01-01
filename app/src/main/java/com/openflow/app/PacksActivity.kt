package com.openflow.app

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import com.openflow.data.ModelManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Download, import and delete language packs — one language at a time. */
class PacksActivity : ScreenActivity() {

    override val screenTitle: Int = R.string.packs

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var note: String? = null
    private var address = ""

    override fun onResume() {
        super.onResume()
        app.packs.onChange = { redraw() }
    }

    override fun onPause() {
        app.packs.onChange = null
        super.onPause()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun build() {
        val repo = app.packs
        val ready = repo.languages()

        text(getString(R.string.packs_intro))
        if (repo.downloading) button(R.string.cancel) { repo.cancelDownload() }
        if (repo.status.isNotBlank()) text(repo.status)
        note?.let { text(it); note = null }

        // Language detection model (tinylid), downloaded once and shared (Phase 5.1).
        if (!repo.lidReady && repo.catalog.lid != null) {
            text(getString(R.string.packs_lid))
            button(
                getString(R.string.packs_download, repo.catalog.lid!!.sizeBytes / 1_000_000),
                enabled = !repo.downloading,
            ) { repo.downloadLid() }
        }
        if (repo.lidReady) text(getString(R.string.packs_lid_installed))

        // One row per language, in catalog order. Downloading a language downloads only the
        // voice file that contains it, so a user who wants one language never gets a bundle.
        for (language in repo.catalogLanguages()) {
            if (language in ready) {
                text(displayName(language) + ": " + getString(R.string.packs_installed))
                repo.packFor(language)?.let { packId ->
                    button(getString(R.string.delete_named, displayName(language))) { confirmDelete(packId) }
                }
            } else {
                val pack = repo.packForLanguage(language)
                if (pack != null) {
                    text(displayName(language) + if (repo.isTuned(language)) "" else getString(R.string.packs_untuned))
                    button(
                        getString(R.string.packs_download, (pack.asrFile.sizeBytes + pack.vadFile.sizeBytes) / 1_000_000),
                        enabled = !repo.downloading,
                    ) { repo.download(pack) }
                }
            }
        }
        // Languages installed from a file outside the catalog.
        for (id in repo.installed()) {
            if (repo.catalog.packs.none { it.id == id }) {
                val langs = repo.languagesOf(id).map { displayName(it) }.joinToString(", ")
                val label = if (langs.isBlank()) id else langs
                text(label + ": " + getString(R.string.packs_installed))
                button(getString(R.string.delete_named, label)) { confirmDelete(id) }
            }
        }

        heading(getString(R.string.packs_url_title))
        text(getString(R.string.packs_url_help))
        val urlField = field(R.string.packs_url_hint, address)
        button(R.string.packs_download_url, enabled = !repo.downloading) {
            address = urlField.text.toString().trim()
            downloadFrom(address, allowUnknown = false)
        }

        heading(getString(R.string.packs_import_title))
        text(getString(R.string.packs_import_help))
        button(R.string.packs_import) {
            startActivityForResult(
                Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .setType("*/*")
                    .addCategory(Intent.CATEGORY_OPENABLE),
                PICK,
            )
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode != PICK || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        importFrom(uri, allowUnknown = false)
    }

    private fun importFrom(uri: Uri, allowUnknown: Boolean) {
        note = getString(R.string.packs_importing)
        redraw()
        scope.launch {
            val result = runCatching { app.packs.import(uri, allowUnknown) }
                .getOrElse { ModelManager.ImportResult.Rejected(it.message.orEmpty()) }
            show(result) { importFrom(uri, allowUnknown = true) }
        }
    }

    private fun downloadFrom(url: String, allowUnknown: Boolean) {
        app.packs.downloadUrl(url, allowUnknown) { result ->
            show(result) { downloadFrom(url, allowUnknown = true) }
        }
    }

    private fun show(result: ModelManager.ImportResult, accept: () -> Unit) {
        // The download can finish after the user has left this screen.
        if (isFinishing || isDestroyed) return
        note = when (result) {
            is ModelManager.ImportResult.Installed -> getString(R.string.packs_imported, result.file.name)
            is ModelManager.ImportResult.Rejected -> getString(R.string.packs_failed, result.reason)
            ModelManager.ImportResult.Unknown -> null
        }
        redraw()
        if (result == ModelManager.ImportResult.Unknown) warnUnknown(accept)
    }

    private fun confirmDelete(packId: String) {
        AlertDialog.Builder(this)
            .setMessage(getString(R.string.packs_delete_confirm_named, packId))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.delete) { _, _ ->
                app.releaseIfIdle()
                val result = app.packs.delete(packId)
                note = if (result.isSuccess) getString(R.string.delete_named, packId)
                else getString(R.string.packs_failed, result.exceptionOrNull()?.message ?: "")
                redraw()
            }
            .show()
    }

    /** P9: a file we cannot verify installs only after an explicit warning. */
    private fun warnUnknown(accept: () -> Unit) {
        AlertDialog.Builder(this)
            .setTitle(R.string.packs_unknown_title)
            .setMessage(R.string.packs_unknown_message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.packs_unknown_accept) { _, _ -> accept() }
            .show()
    }

    private fun displayName(code: String): String =
        java.util.Locale.forLanguageTag(code).getDisplayLanguage(java.util.Locale.ENGLISH)

    companion object {
        const val PICK = 1
    }
}
