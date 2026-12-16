package dev.po4yka.chur.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.concurrent.Volatile
import kotlin.coroutines.CoroutineContext

internal const val LOCK_DRAFT_SAVE_BOUND_MS = 2_000L

internal class LockDrafts(
    private val boundMs: Long = LOCK_DRAFT_SAVE_BOUND_MS,
    saveContext: CoroutineContext = Dispatchers.Default,
) {
    fun interface Save {
        suspend fun run(proceed: () -> Boolean)
    }

    fun interface Source {
        fun captureForLock(): Save?
    }

    private class Round {
        @Volatile
        var open = true
        val stop = CompletableDeferred<Unit>()

        fun end() {
            open = false
            stop.complete(Unit)
        }
    }

    @Volatile
    private var panicEpoch = 0L
    private val sources = mutableListOf<Source>()
    private val rounds = mutableListOf<Round>()
    private val saveScope = CoroutineScope(SupervisorJob() + saveContext)

    var lost: Int = 0
        private set

    val active: Boolean get() = sources.isNotEmpty()

    fun register(source: Source): () -> Unit {
        sources += source
        return { sources -= source }
    }

    fun capture(): List<Save> {
        val epoch = panicEpoch
        return sources.mapNotNull { source ->
            val save = source.captureForLock() ?: return@mapNotNull null
            Save { proceed ->
                if (epoch != panicEpoch) throw CancellationException("panic cancelled the pending save")
                save.run { epoch == panicEpoch && proceed() }
            }
        }
    }

    fun abort() {
        panicEpoch++
        rounds.toList().forEach { it.end() }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun save(saves: List<Save>): Boolean {
        if (saves.isEmpty()) return true
        val round = Round()
        rounds += round
        try {
            val saved = saves.map { save ->
                saveScope.async {
                    try {
                        save.run { round.open }
                        true
                    } catch (_: Throwable) {
                        false
                    }
                }
            }
            val all = saveScope.async { saved.awaitAll() }
            withTimeoutOrNull(boundMs) {
                select {
                    all.onAwait {}
                    round.stop.onAwait {}
                }
            }
            round.end()
            all.cancel()
            val missed = saved.count { !it.isCompleted || it.isCancelled || !it.getCompleted() }
            lost += missed
            return missed == 0
        } finally {
            round.end()
            rounds -= round
        }
    }
}
