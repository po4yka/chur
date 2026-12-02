package dev.po4yka.chur.app

import dev.po4yka.chur.ffi.PrivateNoteSummary
import dev.po4yka.chur.ffi.PrivateNoteFormat

/** Events from the pure private-notes screen. Storage remains in the session controller. */
interface PrivateNotesActions {
    fun activity() {}
    fun refresh()
    fun search(terms: String)
    fun filter(folder: String, tag: String) {}
    fun showFilters(visible: Boolean) {}
    fun organize(folder: String, tags: List<String>) {}
    fun showHistory() {}
    fun previewRevision(revision: Long) {}
    fun restoreRevision() {}
    fun closeHistory() {}
    fun showTrash(trash: Boolean)
    fun nextPage()
    fun previousPage()
    fun create()
    fun open(note: PrivateNoteSummary)
    fun title(value: String)
    fun currentBody(): String?
    fun body(value: String)
    fun pinned(value: Boolean)
    fun format(value: PrivateNoteFormat)
    fun importMarkdown(title: String, body: String)
    fun importPackage(bytes: ByteArray) { bytes.fill(0) }
    fun addAttachment(name: String, bytes: ByteArray) { bytes.fill(0) }
    fun removeAttachment(id: String) {}
    fun exportAttachment(id: String) {}
    suspend fun readAttachment(id: String): ByteArray = error("attachment is unavailable")
    fun back()
    fun dismissConfirmation()
    fun discardAndBack()
    fun save()
    fun saveAndBack()
    fun saveAndExport()
    fun export()
    fun requestTrash()
    fun requestPurge()
    fun trash()
    fun restore()
    fun purge()
    fun pin(note: PrivateNoteSummary)
    fun toggleSelection(note: PrivateNoteSummary) {}
    fun selectPage() {}
    fun clearSelection() {}
    fun exportEncryptedSelection() {}
    fun exportEncrypted() {}
}
