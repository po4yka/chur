package dev.po4yka.chur.app

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class PeerInvitationDraftTest {
    @Test
    fun reading_a_retry_does_not_extend_the_lifetime_of_an_invitation() = runTest {
        val draft = PeerInvitationDraft(this)
        draft.edit("first")
        advanceTimeBy(60_000)
        draft.edit("second")
        advanceTimeBy(119_999)
        assertEquals("second", draft.current())
        advanceTimeBy(1)
        runCurrent()
        assertNull(draft.current())
        assertEquals("", draft.value.value.text)
        draft.edit("cancelled")
        draft.clear()
        assertNull(draft.current())
    }
}
