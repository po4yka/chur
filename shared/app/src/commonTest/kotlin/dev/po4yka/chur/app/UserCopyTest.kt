package dev.po4yka.chur.app

import dev.po4yka.chur.core.model.ChurStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class UserCopyTest {
    private val codeName = Regex("[A-Z]{2,}_[A-Z_]+")

    @Test
    fun every_status_reads_as_a_sentence_and_never_as_its_code() {
        for (status in ChurStatus.entries) {
            val copy = userCopy(status)
            assertTrue(copy.isNotBlank(), "$status has no copy")
            assertFalse(codeName.containsMatchIn(copy), "$status reads as a code: $copy")
            assertTrue(ChurStatus.entries.none { it.name in copy }, "$status names a code: $copy")
        }
    }

    @Test
    fun an_unknown_code_reads_as_an_internal_failure() {
        assertEquals(userCopy(ChurStatus.INTERNAL_FAILURE), userCopy(ChurStatus.fromValue(12_345)))
        assertEquals(userCopy(ChurStatus.INTERNAL_FAILURE), userCopy(ChurStatus.fromValue(-1)))
    }

    @Test
    fun every_credential_failure_reads_the_same() {
        val credential = listOf(
            ChurStatus.AUTHENTICATION_FAILED,
            ChurStatus.PLATFORM_KEY_UNAVAILABLE,
            ChurStatus.PLATFORM_KEY_INVALIDATED,
            ChurStatus.RECOVERY_REQUIRED,
        )
        assertEquals(
            setOf("Unable to unlock. Try again or use recovery."),
            credential.map(::userCopy).toSet(),
        )
    }

    @Test
    fun a_refused_recovery_phrase_says_whether_its_words_are_wrong() {
        val words = recoveryCopy(ChurStatus.INVALID_INPUT)
        val opened = recoveryCopy(ChurStatus.AUTHENTICATION_FAILED)
        assertNotEquals(words, opened)
        assertEquals(
            setOf(opened),
            listOf(
                ChurStatus.PLATFORM_KEY_UNAVAILABLE,
                ChurStatus.PLATFORM_KEY_INVALIDATED,
                ChurStatus.RECOVERY_REQUIRED,
            ).map(::recoveryCopy).toSet(),
        )
        assertFalse("recovery" in opened.lowercase(), "sends the user back to recovery: $opened")
        assertEquals(userCopy(ChurStatus.KDF_MEMORY_UNAVAILABLE), recoveryCopy(ChurStatus.KDF_MEMORY_UNAVAILABLE))
    }

    @Test
    fun peer_authentication_failure_names_the_device_and_not_the_local_password() {
        for (status in listOf(ChurStatus.AUTHENTICATION_FAILED, ChurStatus.PERMISSION_DENIED)) {
            val text = peerCopy(status).lowercase()
            assertTrue("device" in text && "fingerprint" in text)
            assertFalse("password" in text || "bootstrap" in text)
        }
        assertTrue("direct network" in peerCopy(ChurStatus.NETWORK_FAILURE))
    }

}
