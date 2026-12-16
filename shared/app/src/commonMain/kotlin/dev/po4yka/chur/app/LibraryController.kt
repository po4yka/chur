package dev.po4yka.chur.app

import androidx.compose.runtime.mutableStateListOf
import dev.po4yka.chur.core.model.ChurStatus
import dev.po4yka.chur.ffi.ChurFailure
import dev.po4yka.chur.ffi.ObjectPage
import dev.po4yka.chur.ffi.ObjectProjection
import dev.po4yka.chur.ffi.ObjectQuery
import dev.po4yka.chur.ffi.QueryScope
import dev.po4yka.chur.ffi.toHex
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal class LibraryController(private val read: suspend (ObjectQuery) -> ObjectPage) {
    private val rows = mutableStateListOf<ObjectProjection>()
    private val current = MutableStateFlow(ObjectPage(emptyList(), 0, 0, null))
    val page = current.asStateFlow()
    var query = ObjectQuery()
        private set
    var revision = 0L
        private set
    private var loading: Long? = null

    fun reset(next: ObjectQuery = ObjectQuery()): Long {
        query = next
        replace(ObjectPage(emptyList(), 0, 0, null))
        return revision
    }

    fun replace(result: ObjectPage) {
        revision++
        exhausted = false
        rows.clear()
        rows.addAll(result.objects)
        current.value = result.copy(objects = rows.toList())
    }

    suspend fun next() {
        val version = revision
        if (exhausted || loading == version) return
        val previous = current.value
        val cursor = previous.nextCursor ?: return
        loading = version
        try {
            val next = read(query.copy(cursor = cursor))
            if (revision != version) return
            if (next.catalogGeneration != previous.catalogGeneration) {
                refresh(previous.objects.size + next.objects.size)
            } else if (next.objects.isNotEmpty()) {
                rows.addAll(next.objects)
                revision++
                current.value = next.copy(objects = rows.toList())
            } else {
                exhausted = true
            }
        } finally {
            if (exhausted || loading == version) loading = null
        }
    }

    private var exhausted = false

    suspend fun favoritesChanged(ids: List<ByteArray>, favorite: Boolean, valid: () -> Boolean) {
        val snapshot = current.value
        if (query.scope != QueryScope.TIMELINE || snapshot.objects.isEmpty()) return refresh(valid = valid)
        val version = revision
        val head = read(query.copy(limit = 1))
        if (revision != version || !valid()) return
        if (head.catalogGeneration != snapshot.catalogGeneration + 1 || head.totalCount != snapshot.totalCount) {
            return refresh(valid = valid)
        }
        val selected = ids.mapTo(mutableSetOf()) { it.toHex() }
        snapshot.objects.forEachIndexed { index, row ->
            if (row.id in selected && row.favorite != favorite) {
                rows.removeAt(index)
                rows.add(index, row.copy(favorite = favorite))
            }
        }
        revision++
        current.value = snapshot.copy(objects = rows.toList(), catalogGeneration = head.catalogGeneration)
    }

    suspend fun refresh(target: Int = current.value.objects.size, valid: () -> Boolean = { true }) {
        val version = ++revision
        val selection = query
        if (selection.scope == QueryScope.SEARCH && selection.terms.isNullOrBlank()) return
        repeat(2) {
            val result = snapshot(selection, target)
            if (revision != version || !valid()) return
            if (result != null) {
                replace(result)
                return
            }
        }
        throw ChurFailure(ChurStatus.CONFLICT, "the library changed during refresh")
    }

    private suspend fun snapshot(selection: ObjectQuery, target: Int): ObjectPage? {
        val limit = if (target > (selection.limit.takeIf { it > 0 } ?: 200)) target.coerceAtMost(500) else selection.limit
        var result = read(selection.copy(limit = limit))
        if (result.objects.size >= target || result.nextCursor == null) return result
        val collected = result.objects.toMutableList()
        while (collected.size < target) {
            val cursor = result.nextCursor ?: break
            val remaining = (target - collected.size).coerceAtMost(500)
            val next = read(selection.copy(cursor = cursor, limit = remaining))
            if (next.catalogGeneration != result.catalogGeneration) return null
            if (next.objects.isEmpty()) break
            collected.addAll(next.objects)
            result = next
        }
        return result.copy(objects = collected)
    }
}
