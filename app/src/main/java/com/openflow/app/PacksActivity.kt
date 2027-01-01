package com.openflow.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import com.openflow.data.ModelManager
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Download, import and delete language packs. */
class PacksActivity : ScreenActivity() {

    override val screenTitle = R.string.packs
    private val scope: CoroutineScope = MainScope()
    private var note = ""

    override fun onResume() {
        app.packs.onChange = { redraw() }
        super.onResume()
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
        text(getString(R.string.packs_intro))
        if (repo.status.isNotEmpty()) text(repo.status)
        if (note.isNotEmpty()) text(note)
        if (repo.downloading) button(R.string.cancel) { repo.cancelDownload() }

        val installed = repo.installed()
        val ready = repo.languages()
        val known = repo.catalog.packs.map { it.id }

        for (id in (known + installed).distinct()) {
            val pack = repo.catalog.packs.firstOrNull { it.id == id }
            heading(repo.languagesOf(id).joinToString(", ") { displayName(it) }.ifEmpty { id })
            val complete = id in installed && ready.containsAll(repo.languagesOf(id))
            if (complete) {
                text(getString(R.string.packs_installed))
                button(R.string.delete) { confirmDelete(id) }
            } else if (pack != null) {
                val size = (pack.asrFile.sizeBytes + pack.vadFile.sizeBytes) / 1_000_000
                button(getString(R.string.packs_download, size), enabled = !repo.downloading) {
                    note = ""
                    repo.download(pack)
                }
            } else {
                button(R.string.delete) { confirmDelete(id) }
            }
        }

        heading(getString(R.string.packs_import_title))
        text(getString(R.string.packs_import_help))
        button(R.string.packs_import) {
            val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
            startActivityForResult(pick, PICK)
        }
    }

    private fun displayName(code: String) = Locale.forLanguageTag(code).displayLanguage.ifEmpty { code }

    private fun confirmDelete(id: String) {
        AlertDialog.Builder(this)
            .setMessage(R.string.packs_delete_confirm)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.delete) { _, _ ->
                app.releaseIfIdle()
                note = app.packs.delete(id).exceptionOrNull()?.message.orEmpty()
                redraw()
            }
            .show()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val uri = data?.data
        if (requestCode == PICK && resultCode == Activity.RESULT_OK && uri != null) import(uri, false)
    }

    private fun import(uri: Uri, allowUnknown: Boolean) {
        note = getString(R.string.packs_importing)
        redraw()
        scope.launch(Dispatchers.Main) {
            val result = runCatching { app.packs.import(uri, allowUnknown) }
                .getOrElse { ModelManager.ImportResult.Rejected(it.message.orEmpty()) }
            note = when (result) {
                is ModelManager.ImportResult.Installed -> getString(R.string.packs_imported, result.file.name)
                is ModelManager.ImportResult.Rejected -> getString(R.string.packs_failed, result.reason)
                ModelManager.ImportResult.Unknown -> ""
            }
            redraw()
            if (result == ModelManager.ImportResult.Unknown) warnUnknown(uri)
        }
    }

    /** P9: a file we cannot verify installs only after an explicit warning. */
    private fun warnUnknown(uri: Uri) {
        AlertDialog.Builder(this)
            .setTitle(R.string.packs_unknown_title)
            .setMessage(R.string.packs_unknown_message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.packs_unknown_accept) { _, _ -> import(uri, true) }
            .show()
    }

    private companion object {
        const val PICK = 1
    }
}
