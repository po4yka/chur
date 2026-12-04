package dev.po4yka.chur.ffi

import dev.po4yka.chur.core.model.ChurStatus
import dev.po4yka.chur.core.model.Retry

class ChurFailure(val status: ChurStatus, val where: String) : Exception("${status.name}: $where") {
    val retryable: Boolean get() = status.retry == Retry.YES

    companion object {
        fun check(code: Int, where: String) {
            if (code == 0) return
            throw ChurFailure(ChurStatus.fromValue(code), where)
        }
    }
}
