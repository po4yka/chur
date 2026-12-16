package dev.po4yka.chur.app

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal class SessionCoordinator {
    enum class Entry { UNLOCK, PHRASE }

    class Request(val entry: Entry)
    private var active: Request? = null
    private val unlockingState = MutableStateFlow(false)
    val unlocking = unlockingState.asStateFlow()
    var epoch = 0L
        private set
    var closing = false
        private set
    private var cleanup = 0L

    fun begin(entry: Entry): Request? {
        if (active != null) return null
        unlockingState.value = entry == Entry.UNLOCK
        return Request(entry).also { active = it }
    }

    fun current(request: Request) = request === active

    fun finish(request: Request) {
        if (current(request)) {
            active = null
            unlockingState.value = false
        }
    }

    fun invalidate() {
        epoch++
        active?.let(::finish)
    }

    fun replaceSession() {
        epoch++
    }

    fun conceal() {
        invalidate()
        closing = true
    }

    fun beginCleanup(): Long {
        closing = true
        return ++cleanup
    }

    fun finishCleanup(expectedEpoch: Long, token: Long = cleanup): Boolean {
        if (epoch != expectedEpoch || cleanup != token) return false
        closing = false
        return true
    }
}
