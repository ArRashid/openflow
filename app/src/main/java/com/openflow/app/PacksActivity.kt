package com.openflow.app

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import com.openflow.data.ModelManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Download, import and delete language packs — one language at a time. */
class PacksActivity : ScreenActivity() {

    override val screenTitle: Int = R.string.packs

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var note: String? = null

    override fun onResume() {
        super.onResume()
        app.packs.onChange = { redraw() }
    }

    override fun build() {
        val repo = app.packs
        val ready = repo.languages()

        text(getString(R.string.packs_intro))
        if (repo.downloading) button(R.string.cancel) { repo.cancelDownload() }
        if (repo.status.isNotBlank()) text(repo.status)
        note?.let { text(it); note = null }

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
                    text(displayName(language))
                    button(
                        getString(R.string.packs_download, (pack.asrFile.sizeBytes + pack.vadFile.sizeBytes) / 1_000_000),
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
        val urlField = field(R.string.packs_url_hint)
        button(R.string.packs_download_url) {
            val value = urlField.text.toString().trim()
            if (!value.startsWith("http://") && !value.startsWith("https://")) {
                note = getString(R.string.packs_url_invalid)
                redraw()
            } else {
                scope.launch {
                    when (val result = repo.downloadUrl(value, allowUnknown = false)) {
                        is ModelManager.ImportResult.Installed ->
                            note = getString(R.string.packs_imported, result.file.name)
                        is ModelManager.ImportResult.Rejected ->
                            note = getString(R.string.packs_failed, result.reason)
                        ModelManager.ImportResult.Unknown -> warnUnknown(value)
                    }
                    redraw()
                }
            }
        }

        heading(getString(R.string.packs_import_title))
        text(getString(R.string.packs_import_help))
        button(R.string.packs_import) {
            startActivity(
                Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .setType("*/*")
                    .addCategory(Intent.CATEGORY_OPENABLE)
                    .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, false),
            )
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode != PICK || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        scope.launch {
            note = getString(R.string.packs_importing)
            redraw()
            when (val result = app.packs.import(uri, allowUnknown = false)) {
                is ModelManager.ImportResult.Installed ->
                    note = getString(R.string.packs_imported, result.file.name)
                is ModelManager.ImportResult.Rejected ->
                    note = getString(R.string.packs_failed, result.reason)
                ModelManager.ImportResult.Unknown -> warnUnknown(uri.toString())
            }
            redraw()
        }
    }

    private fun confirmDelete(packId: String) {
        AlertDialog.Builder(this)
            .setMessage(getString(R.string.packs_delete_confirm_named, packId))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.delete) { _, _ ->
                val result = app.packs.delete(packId)
                note = if (result.isSuccess) getString(R.string.delete_named, packId)
                else getString(R.string.packs_failed, result.exceptionOrNull()?.message ?: "")
                redraw()
            }
            .show()
    }

    private fun warnUnknown(source: String) {
        AlertDialog.Builder(this)
            .setTitle(R.string.packs_unknown_title)
            .setMessage(R.string.packs_unknown_message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.packs_unknown_accept) { _, _ ->
                scope.launch {
                    val result = if (source.startsWith("http")) {
                        app.packs.downloadUrl(source, allowUnknown = true)
                    } else {
                        app.packs.import(Uri.parse(source), allowUnknown = true)
                    }
                    note = when (result) {
                        is ModelManager.ImportResult.Installed ->
                            getString(R.string.packs_imported, result.file.name)
                        is ModelManager.ImportResult.Rejected ->
                            getString(R.string.packs_failed, result.reason)
                        ModelManager.ImportResult.Unknown -> getString(R.string.packs_unknown_title)
                    }
                    redraw()
                }
            }
            .show()
    }

    private fun displayName(code: String): String =
        java.util.Locale.forLanguageTag(code).getDisplayLanguage(java.util.Locale.ENGLISH)

    companion object {
        const val PICK = 1
    }
}
