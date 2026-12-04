package dev.po4yka.chur.ffi

data class PrivateNoteSelection(val noteId: ByteArray, val revision: Long) {
    override fun toString(): String = "PrivateNoteSelection(<redacted>)"
}
