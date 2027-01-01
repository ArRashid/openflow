package com.openflow.app

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import com.openflow.data.ModelManager
import com.openflow.ui.ButtonStyle
import com.openflow.ui.dp
import com.openflow.ui.R as UiR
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
    private var advanced = false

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

        text(getString(R.string.packs_intro)).setPadding(dp(4), dp(4), dp(4), 0)
        note?.let { message -> card { text(message, UiR.color.of_text) }; note = null }
        // A download by address has no row of its own, so it is shown here.
        if (repo.downloading && repo.downloadingId == null) card { running() }
        if (!repo.downloading && repo.status.isNotBlank()) card { text(repo.status, UiR.color.of_text) }

        // Language detection model (tinylid), downloaded once and shared (Phase 5.1).
        val lid = repo.catalog.lid
        if (repo.lidReady || lid != null) {
            card {
                if (repo.lidReady) {
                    row(getString(R.string.packs_lid), getString(R.string.packs_installed))
                } else if (lid != null) {
                    val size = lid.sizeBytes / 1_000_000
                    row(
                        getString(R.string.packs_lid),
                        getString(R.string.packs_size, size),
                        downloadButton(getString(R.string.packs_lid), size) { repo.downloadLid() },
                    )
                    if (repo.downloadingId == PackRepository.LID) running()
                }
            }
        }

        val catalogIds = repo.catalog.packs.map { it.id }
        // Languages installed from a file outside the catalog.
        val extra = repo.installed().filter { it !in catalogIds }
        val (installed, available) = repo.catalogLanguages().partition { it in ready }

        if (installed.isNotEmpty() || extra.isNotEmpty()) {
            heading(getString(R.string.packs_installed))
            card(top = 8) {
                for (language in installed) {
                    val packId = repo.packFor(language) ?: continue
                    row(displayName(language), trailing = deleteButton(displayName(language), packId))
                }
                for (id in extra) {
                    val langs = repo.languagesOf(id).map { displayName(it) }.joinToString(", ")
                    val label = if (langs.isBlank()) id else langs
                    row(label, trailing = deleteButton(label, id))
                }
            }
        }

        // One row per language, in catalog order. Downloading a language downloads only the
        // voice file that contains it, so a user who wants one language never gets a bundle.
        heading(getString(R.string.packs_available))
        card(top = 8) {
            for (language in available) {
                val pack = repo.packForLanguage(language) ?: continue
                val name = displayName(language)
                val size = (pack.asrFile.sizeBytes + pack.vadFile.sizeBytes) / 1_000_000
                val sizeText = getString(R.string.packs_size, size)
                row(
                    name,
                    if (repo.isTuned(language)) sizeText else getString(R.string.packs_untuned, sizeText),
                    downloadButton(name, size) { repo.download(pack) },
                )
                if (repo.downloadingId == pack.id) running()
            }
        }

        card(top = 24) {
            row(
                getString(R.string.packs_advanced),
                getString(if (advanced) R.string.packs_advanced_hide else R.string.packs_advanced_show),
            ) {
                advanced = !advanced
                redraw()
            }
        }
        if (advanced) advancedSection()
    }

    private fun advancedSection() {
        val repo = app.packs
        heading(getString(R.string.packs_url_title))
        card(top = 8) {
            text(getString(R.string.packs_url_help))
            val urlField = field(R.string.packs_url_hint, address)
            // Progress redraws the screen, so keep what is being typed.
            urlField.addTextChangedListener(AfterTextChanged { address = it })
            button(R.string.packs_download_url, enabled = !repo.downloading) {
                address = urlField.text.toString().trim()
                downloadFrom(address, allowUnknown = false)
            }
        }

        heading(getString(R.string.packs_import_title))
        card(top = 8) {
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
    }

    /** Progress of the running download, with a way to stop it. */
    private fun running() {
        progress(app.packs.fraction)
        text(app.packs.status)
        button(R.string.cancel, style = ButtonStyle.Plain) { app.packs.cancelDownload() }
    }

    private fun downloadButton(name: String, size: Long, onClick: () -> Unit) = iconButton(
        UiR.drawable.of_ic_download,
        getString(R.string.packs_download_named, name, size),
        enabled = !app.packs.downloading,
        onClick = onClick,
    )

    private fun deleteButton(name: String, packId: String) = iconButton(
        UiR.drawable.of_ic_delete,
        getString(R.string.delete_named, name),
        style = ButtonStyle.Danger,
    ) { confirmDelete(packId) }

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
