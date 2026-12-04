package dev.po4yka.chur.notes

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

@Serializable
enum class NoteFormat { PLAIN_TEXT, MARKDOWN }

@Serializable(with = NoteSerializer::class)
data class Note(
    val id: String,
    val title: String,
    val body: String,
    val updatedMs: Long,
    val pinned: Boolean = false,
    val format: NoteFormat = NoteFormat.MARKDOWN,
    val attachments: List<NoteAttachment> = emptyList(),
    val folder: String? = null,
    val tags: List<String> = emptyList(),
    val trashedAtMs: Long? = null,
    val revision: Long = 0,
    val recoveryEpoch: Long = 0,
) {
    val displayTitle: String
        get() = title.ifBlank { body.lineSequence().firstOrNull()?.take(60)?.ifBlank { null } ?: "" }

    val preview: String
        get() {
            val lines = body.lineSequence().filter { it.isNotBlank() }.toList()
            val skipFirst = title.isBlank() && lines.isNotEmpty()
            return lines.drop(if (skipFirst) 1 else 0).firstOrNull()?.take(120).orEmpty()
        }
}

internal object NoteSerializer : KSerializer<Note> {
    override val descriptor: SerialDescriptor = StoredNote.serializer().descriptor

    override fun serialize(encoder: Encoder, value: Note) {
        encoder.encodeSerializableValue(
            StoredNote.serializer(),
            StoredNote(value.id, value.title, value.body, value.updatedMs, value.pinned, value.format, value.attachments, value.folder, value.tags, value.trashedAtMs, value.revision, value.recoveryEpoch),
        )
    }

    override fun deserialize(decoder: Decoder): Note {
        val stored = decoder.decodeSerializableValue(StoredNote.serializer())
        return Note(stored.id, stored.title, stored.body, stored.updatedMs, stored.pinned, stored.format, stored.attachments, stored.folder, stored.tags, stored.trashedAtMs, stored.revision, stored.recoveryEpoch)
    }
}

@Serializable
private data class StoredNote(
    val id: String,
    val title: String,
    val body: String,
    val updatedMs: Long,
    val pinned: Boolean = false,
    val format: NoteFormat = NoteFormat.PLAIN_TEXT,
    val attachments: List<NoteAttachment> = emptyList(),
    val folder: String? = null,
    val tags: List<String> = emptyList(),
    val trashedAtMs: Long? = null,
    val revision: Long = 0,
    val recoveryEpoch: Long = 0,
)

interface NoteStore {
    suspend fun all(): List<Note>

    suspend fun put(note: Note): Note

    suspend fun trash(): List<Note>
    suspend fun restore(id: String, updatedMs: Long): Note
    suspend fun purge(id: String)
    suspend fun updateOrganization(id: String, folder: String?, tags: List<String>): Note
    suspend fun history(id: String): List<NoteRevision>
    suspend fun restoreRevision(noteId: String, revisionId: String): Note

    suspend fun remove(id: String)

    suspend fun addAttachment(noteId: String, name: String, data: ByteArray): NoteAttachment

    suspend fun readAttachment(noteId: String, attachmentId: String): ByteArray

    suspend fun removeAttachment(noteId: String, attachmentId: String)

    suspend fun exportPackage(noteId: String): ByteArray

    suspend fun importPackage(data: ByteArray, noteId: String, updatedMs: Long): Note

    suspend fun disclosureAcknowledged(): Boolean

    suspend fun acknowledgeDisclosure()
}

object Notes {
    fun ordered(notes: List<Note>): List<Note> =
        notes.sortedWith(
            compareByDescending<Note> { it.pinned }
                .thenByDescending { it.updatedMs }
                .thenBy { it.id },
        )

    fun search(notes: List<Note>, terms: String): List<Note> {
        val needle = terms.trim()
        if (needle.isEmpty()) return ordered(notes)
        return ordered(
            notes.filter { note ->
                note.title.contains(needle, ignoreCase = true) ||
                    note.body.contains(needle, ignoreCase = true) ||
                    note.folder?.contains(needle, ignoreCase = true) == true ||
                    note.tags.any { it.contains(needle, ignoreCase = true) }
            },
        )
    }
}
