package dev.po4yka.chur.app

import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class PeerInvitationInput(val text: String = "") {
    override fun toString(): String = "PeerInvitationInput(redacted)"
}

internal class PeerInvitationDraft(private val scope: CoroutineScope) {
    private val text = MutableStateFlow(PeerInvitationInput())
    val value = text.asStateFlow()
    private var expiry: Job? = null
    private var deadline = TimeSource.Monotonic.markNow()

    fun edit(input: String) {
        clear()
        if (input.isEmpty()) return
        text.value = PeerInvitationInput(input)
        deadline = TimeSource.Monotonic.markNow() + 120.seconds
        expiry = scope.launch { delay(120.seconds); clear() }
    }

    fun remainingMillis(): Long = -deadline.elapsedNow().inWholeMilliseconds

    fun current(): String? {
        if (remainingMillis() <= 0) clear()
        return text.value.text.takeIf { it.isNotBlank() }
    }

    fun clear() {
        expiry?.cancel()
        expiry = null
        text.value = PeerInvitationInput()
    }
}
