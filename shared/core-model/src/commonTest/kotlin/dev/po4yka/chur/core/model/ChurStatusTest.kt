package dev.po4yka.chur.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ChurStatusTest {
    @Test
    fun the_registry_holds_the_documented_codes() {
        assertEquals(34, ChurStatus.entries.size)
        assertEquals(0, ChurStatus.OK)
    }

    @Test
    fun values_are_unique_positive_and_ascending() {
        var previous = 0
        for (status in ChurStatus.entries) {
            assertTrue(status.value > previous, "${status.name} breaks ascending order")
            previous = status.value
        }
        assertEquals(ChurStatus.entries.size, ChurStatus.entries.map { it.value }.toSet().size)
    }

    @Test
    fun the_permanently_unallocated_low_block_is_empty() {
        for (value in 1..99) {
            assertFalse(ChurStatus.isAllocated(value), "$value is allocated")
        }
        assertFalse(ChurStatus.isAllocated(ChurStatus.OK))
    }

    @Test
    fun the_reserved_blocks_are_empty() {
        for (value in 700..899) {
            assertFalse(ChurStatus.isAllocated(value), "$value is allocated")
        }
        assertFalse(ChurStatus.isAllocated(1000))
        assertFalse(ChurStatus.isAllocated(Int.MAX_VALUE))
    }

    @Test
    fun an_unknown_value_fails_closed() {
        for (value in listOf(-1, Int.MIN_VALUE, ChurStatus.OK, 42, 700, 1000, Int.MAX_VALUE)) {
            assertEquals(ChurStatus.INTERNAL_FAILURE, ChurStatus.fromValue(value))
        }
    }

    @Test
    fun every_status_round_trips_through_its_native_value() {
        for (status in ChurStatus.entries) {
            assertEquals(status, ChurStatus.fromValue(status.value))
            assertTrue(ChurStatus.isAllocated(status.value))
        }
    }

    @Test
    fun the_authentication_family_shares_one_external_result() {
        assertEquals(100, ChurStatus.AUTHENTICATION_FAILED.value)
        assertEquals(Retry.YES, ChurStatus.AUTHENTICATION_FAILED.retry)
        assertFalse(
            ChurStatus.entries.any { it != ChurStatus.AUTHENTICATION_FAILED && it.name.contains("PASSWORD") },
        )
    }

    @Test
    fun a_key_derivation_memory_failure_is_a_device_state_not_a_credential_result() {
        assertEquals(107, ChurStatus.KDF_MEMORY_UNAVAILABLE.value)
        assertEquals(Retry.YES, ChurStatus.KDF_MEMORY_UNAVAILABLE.retry)
    }

    @Test
    fun the_unlock_delay_is_a_retryable_state_that_names_no_identity() {
        assertEquals(108, ChurStatus.UNLOCK_DELAYED.value)
        assertEquals(Retry.YES, ChurStatus.UNLOCK_DELAYED.retry)
        assertEquals(ChurStatus.UNLOCK_DELAYED, ChurStatus.fromValue(108))
    }

    @Test
    fun the_two_sync_verdicts_are_never_retryable() {
        assertEquals(Retry.NO, ChurStatus.SYNC_CHAIN_FORK.retry)
        assertEquals(Retry.NO, ChurStatus.SYNC_HEAD_ROLLBACK.retry)
    }
}
