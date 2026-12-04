package dev.po4yka.chur.app

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composition
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.snapshots.Snapshot
import dev.po4yka.chur.app.notes.OpenNote
import dev.po4yka.chur.app.notes.rememberNoteDraft
import dev.po4yka.chur.notes.Note
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NoteDraftTest {
    @Test
    fun only_leaving_removes_a_blank_note_and_only_one_the_editor_created() = runTest {
        val created = Editor(this, OpenNote(Note(id = "new", title = "", body = "", updatedMs = 1L), isNew = true))
        created.type("milk")
        advanceUntilIdle()
        created.type("")
        advanceUntilIdle()

        assertEquals(listOf("milk", ""), created.saved.map { it.body })
        assertEquals(emptyList(), created.removed, "a pause with the fields empty is not leaving")
        created.leave()
        assertEquals(listOf("new"), created.removed)

        val emptied = Editor(this, OpenNote(Note(id = "kept", title = "", body = "", updatedMs = 1L), isNew = false))
        advanceUntilIdle()
        emptied.leave()

        assertEquals(emptyList(), emptied.removed, "opening a stored note must not remove it")
    }

    @Test
    fun leaving_writes_the_draft_the_autosave_has_not() = runTest {
        val editor = Editor(this, OpenNote(Note(id = "n", title = "", body = "", updatedMs = 1L), isNew = true))
        editor.type("milk")

        editor.leave()
        advanceUntilIdle()

        assertEquals(listOf("milk"), editor.saved.map { it.body })
    }

    @Test
    fun a_restore_without_the_draft_closes_and_writes_nothing() = runTest {
        val placeholder = Note(id = "kept", title = "", body = "", updatedMs = 1L)
        val editor = Editor(this, OpenNote(placeholder, isNew = false, restored = true))

        assertNull(editor.draft.value, "the editor closes")
        advanceUntilIdle()
        editor.leave()

        assertEquals(emptyList(), editor.saved, "the placeholder must not blank the stored note")
        assertEquals(emptyList(), editor.removed)
    }

    @Test
    fun discarding_clears_the_draft_without_a_disposal_save_or_delete() = runTest {
        val editor = Editor(this, OpenNote(Note("kept", "Title", "saved", 1), isNew = false))
        editor.type("unsaved source")
        editor.draft.value = null
        editor.leave()
        advanceUntilIdle()
        assertEquals(emptyList(), editor.saved)
        assertEquals(emptyList(), editor.removed)
    }

    @Test
    fun leaving_a_new_blank_note_with_an_attachment_does_not_delete_it() = runTest {
        var hasAttachments = false
        val editor = Editor(this, OpenNote(Note("files-only", "", "", 1), isNew = true),
            hasAttachments = { hasAttachments })
        hasAttachments = true
        editor.leave()
        assertEquals(emptyList(), editor.removed)
        assertEquals(listOf("files-only"), editor.saved.map { it.id })
    }

    private class Editor(private val test: TestScope, open: OpenNote, hasAttachments: () -> Boolean = { false }) {
        val saved = mutableListOf<Note>()
        val removed = mutableListOf<String>()
        lateinit var draft: MutableState<Pair<String, String>?>
        private val clock = BroadcastFrameClock()
        private val recomposer = Recomposer(test.coroutineContext + clock)
        private val composition = Composition(NoNodes(), recomposer)

        init {
            test.launch(clock) { recomposer.runRecomposeAndApplyChanges() }
            composition.setContent {
                draft = rememberNoteDraft(open, onSave = { saved += it }, onRemove = { removed += it }, hasAttachments = hasAttachments)
            }
            test.runCurrent()
        }

        fun type(body: String) {
            draft.value = "" to body
            Snapshot.sendApplyNotifications()
            test.runCurrent()
            clock.sendFrame(0L)
            test.runCurrent()
        }

        fun leave() {
            composition.dispose()
            recomposer.cancel()
            test.runCurrent()
        }
    }

    private class NoNodes : AbstractApplier<Unit>(Unit) {
        override fun insertTopDown(index: Int, instance: Unit) = Unit

        override fun insertBottomUp(index: Int, instance: Unit) = Unit

        override fun remove(index: Int, count: Int) = Unit

        override fun move(from: Int, to: Int, count: Int) = Unit

        override fun onClear() = Unit
    }
}
