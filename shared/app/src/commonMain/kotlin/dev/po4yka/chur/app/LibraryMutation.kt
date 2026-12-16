package dev.po4yka.chur.app

import dev.po4yka.chur.core.model.ChurStatus
import dev.po4yka.chur.ffi.ChurFailure
import kotlinx.coroutines.CancellationException

internal class LibraryMutation {
    var stale = false
        private set

    suspend fun refresh(block: suspend () -> Unit) {
        try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            stale = true
        }
    }
}

internal data class DeletionProgress(val confirmed: Int, val failed: ChurStatus?, val unattempted: Int)

internal suspend fun deleteBatch(ids: List<ByteArray>, delete: suspend (ByteArray) -> Unit): DeletionProgress {
    ids.forEachIndexed { index, id ->
        try {
            delete(id)
        } catch (failure: ChurFailure) {
            return DeletionProgress(index, failure.status, ids.size - index - 1)
        }
    }
    return DeletionProgress(ids.size, null, 0)
}
