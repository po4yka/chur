package dev.po4yka.chur.app

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SessionCoordinatorTest {
    @Test
    fun stale_entry_and_cleanup_cannot_finish_their_replacements() {
        val session = SessionCoordinator()
        val first = assertNotNull(session.begin(SessionCoordinator.Entry.PHRASE))
        assertNull(session.begin(SessionCoordinator.Entry.UNLOCK))
        session.conceal()
        val initial = session.beginCleanup()
        val latest = session.beginCleanup()
        val second = assertNotNull(session.begin(SessionCoordinator.Entry.UNLOCK))
        session.finish(first)
        assertTrue(session.unlocking.value)
        assertFalse(session.finishCleanup(session.epoch, initial))
        assertTrue(session.closing)
        assertTrue(session.finishCleanup(session.epoch, latest))
        assertFalse(session.closing)
        session.finish(second)
        assertFalse(session.unlocking.value)
    }
}
