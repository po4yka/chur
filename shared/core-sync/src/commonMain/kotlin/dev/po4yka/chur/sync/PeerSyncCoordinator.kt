package dev.po4yka.chur.sync

import dev.po4yka.chur.core.model.ChurStatus
import dev.po4yka.chur.ffi.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.Json
import kotlin.concurrent.Volatile

public enum class PeerSyncPhase { APPROVAL_VERIFIED, PREPARING, WAITING, SYNCING, SYNCED, PARTIAL, STOPPED }

public data class PeerSyncStatus(
    val busy: Boolean = false,
    val canApprove: Boolean = false,
    val invitation: String? = null,
    val phase: PeerSyncPhase? = null,
    val failure: ChurStatus? = null,
    val pendingChanges: Long = 0,
    val missingOriginals: Long = 0,
    internal val generation: Long? = null,
) {
    override fun toString(): String = "PeerSyncStatus(busy=$busy, canApprove=$canApprove, invitation=${if (invitation == null) "absent" else "redacted"}, failure=$failure)"
}

public class PeerSyncCoordinator(private val clock: () -> Long = { 0L }) {
    private val runMutex = Mutex()
    private val _status = MutableStateFlow(PeerSyncStatus())
    public val status: StateFlow<PeerSyncStatus> = _status.asStateFlow()
    private var boundary: SyncVaultBoundary? = null
    private val activeGeneration: Long?
        get() = _status.value.generation?.takeIf { it == boundary?.sessionGeneration }
    private suspend fun beginSession(): Long {
        val generation = boundary?.sessionGeneration ?: locked()
        val running = currentCoroutineContext()[PeerRun]
        if (running != null && (running.generation != generation || activeGeneration != generation))
            throw CancellationException("peer session ended")
        _status.update { if (it.generation == generation) it else PeerSyncStatus(generation = generation) }
        return generation
    }
    private class PendingPairing(val generation: Long, val credentials: DevicePairingCredentials)
    @Volatile private var pairing: PendingPairing? = null
    private val pendingPairing: DevicePairingCredentials?
        get() = pairing?.takeIf { it.generation == activeGeneration }?.credentials
    public fun bind(boundary: SyncVaultBoundary?) { endSession(); this.boundary = boundary }
    public fun endSession() { pairing = null; _status.value = PeerSyncStatus() }
    public suspend fun refresh(): Boolean {
        val vault = boundary ?: return false
        val generation = beginSession()
        val encoded = vault.peerCall(byteArrayOf(10))
        val pending = when (encoded.firstOrNull()?.toInt()) {
            0 -> { require(encoded.size == 1); null }
            1 -> decodeDevicePairingCredentials(encoded.copyOfRange(1, encoded.size))
            else -> throw ChurFailure(ChurStatus.NON_CANONICAL_ENCODING, "invalid pending peer evidence")
        }
        if (generation != activeGeneration) throw CancellationException("peer session ended")
        pairing = pending?.let { PendingPairing(generation, it) }
        val canApprove = try { pending == null && vault.identity() != null && vault.pairedDevices() != null } catch (failure: ChurFailure) {
            if (failure.status != ChurStatus.RECOVERY_REQUIRED) throw failure
            false
        }
        publish(generation) { it.copy(canApprove = canApprove) }
        return canApprove
    }
    public suspend fun prepareDevicePairing(): DevicePairingRequest = boundary?.prepareDevicePairing() ?: locked()
    public suspend fun inspectDevicePairing(request: ByteArray): DevicePairingPreview = boundary?.inspectDevicePairing(request) ?: locked()
    public suspend fun approveDevicePairing(request: ByteArray, fingerprint: String): ByteArray {
        val preview = inspectDevicePairing(request)
        if (preview.fingerprint != fingerprint) throw ChurFailure(ChurStatus.AUTHENTICATION_FAILED, "compare device fingerprints")
        return (boundary?.approveDevicePairing(request, clock()) ?: locked()).approval
    }
    public suspend fun acceptPairingApproval(approval: ByteArray) {
        val generation = beginSession()
        val credentials = boundary?.startDevicePairing(approval) ?: locked()
        if (generation != activeGeneration) throw CancellationException("pairing session ended")
        pairing = PendingPairing(generation, credentials)
        publish(generation) { it.copy(phase = PeerSyncPhase.APPROVAL_VERIFIED) }
    }
    public suspend fun pairedDevices(): List<PairedDevice> = boundary?.pairedDevices() ?: locked()
    public suspend fun revokePairedDevice(device: ByteArray, fingerprint: String) {
        val peer = pairedDevices().singleOrNull { it.deviceId.contentEquals(device) && it.fingerprint == fingerprint }
            ?: throw ChurFailure(ChurStatus.AUTHENTICATION_FAILED, "device fingerprint changed")
        require(!peer.current)
        boundary?.prepareDeviceRevocation(device, clock()) ?: locked()
    }
    public suspend fun listen(address: String) = runPeer {
        val octets = address.split('.')
        require(octets.size == 4 && octets.all { part -> part.toIntOrNull()?.let { it in 0..255 && it.toString() == part } == true } && address != "0.0.0.0") { "enter this device's IPv4 address" }
        require(refresh()) { "finish pairing before offering a connection" }
        val preparation = prepareMedia()
        val encoded = io(byteArrayOf(1) + record(address.encodeToByteArray()))
        val response = PeerBytes(encoded)
        val port = response.number(2)
        val secret = response.take(32)
        response.end()
        try { publishCurrent { it.copy(invitation = "$address:$port#${secret.hex()}", phase = PeerSyncPhase.WAITING) } }
        finally { secret.fill(0); encoded.fill(0) }
        awaitReady()
        hello()
        publishCurrent { it.copy(invitation = null, phase = PeerSyncPhase.SYNCING) }
        val remote = serve("turn")
        val local = pull().plusPending(preparation)
        request(local.copy(kind = "complete"))
        local.plusPending(remote)
    }
    public suspend fun connect(
        invitation: String,
        openConnection: suspend (suspend () -> Unit) -> Unit = { it() },
    ) = runPeer {
        refresh()
        val parts = invitation.trim().split('#')
        require(parts.size == 2 && parts[1].length == 64) { "invalid peer invitation" }
        val endpoint = parts[0].split(':')
        require(endpoint.size == 2)
        val port = endpoint[1].toInt()
        require(port in 1..65535)
        val secret = parts[1].unhex()
        val request = byteArrayOf(2) + record(endpoint[0].encodeToByteArray()) + number(port.toULong(), 2) + secret
        try { openConnection { io(request) } } finally { secret.fill(0); request.fill(0) }
        awaitReady()
        hello()
        publishCurrent { it.copy(phase = PeerSyncPhase.SYNCING) }
        val local = pull().plusPending(prepareMedia())
        send(local.copy(kind = "turn"))
        val remote = serve("complete")
        send(PeerMessage("complete"))
        local.plusPending(remote)
    }
    private fun PeerMessage.plusPending(other: PeerMessage): PeerMessage {
        require(other.pendingChanges in 0..Long.MAX_VALUE - pendingChanges)
        require(other.missingOriginals in 0..Long.MAX_VALUE - missingOriginals)
        return copy(pendingChanges = pendingChanges + other.pendingChanges, missingOriginals = missingOriginals + other.missingOriginals)
    }
    private suspend fun runPeer(block: suspend () -> PeerMessage) {
        if (!runMutex.tryLock()) throw ChurFailure(ChurStatus.CONFLICT, "a peer connection is already active")
        try {
            runLocked(block)
        } finally {
            runMutex.unlock()
        }
    }
    private suspend fun runLocked(block: suspend () -> PeerMessage) {
        val generation = beginSession()
        publish(generation) { it.copy(busy = true, failure = null, invitation = null, phase = PeerSyncPhase.PREPARING, pendingChanges = 0, missingOriginals = 0) }
        try {
            val result = withContext(PeerRun(generation)) { block() }
            val forks = boundary?.forkState()
            publish(generation) {
                if (forks != null && forks.detected > 0) it.copy(phase = null, failure = ChurStatus.SYNC_CHAIN_FORK)
                else if (result.pendingChanges != 0L || result.missingOriginals != 0L)
                    it.copy(phase = PeerSyncPhase.PARTIAL, pendingChanges = result.pendingChanges, missingOriginals = result.missingOriginals)
                else it.copy(phase = PeerSyncPhase.SYNCED)
            }
        } catch (cancelled: CancellationException) {
            publish(generation) { it.copy(phase = PeerSyncPhase.STOPPED) }
            throw cancelled
        }
        catch (failure: ChurFailure) {
            publish(generation) { it.copy(failure = failure.status, phase = null) }
            throw failure
        } catch (invalid: IllegalArgumentException) {
            publish(generation) { it.copy(failure = ChurStatus.INVALID_INPUT, phase = null) }
            throw ChurFailure(ChurStatus.INVALID_INPUT, "invalid peer invitation or peer record")
        } finally {
            if (generation == activeGeneration) {
                try {
                    withContext(NonCancellable + PeerRun(generation)) { io(byteArrayOf(6)) }
                } finally {
                    publish(generation) { it.copy(busy = false, invitation = null) }
                }
            }
        }
    }
    private fun publish(generation: Long, transform: (PeerSyncStatus) -> PeerSyncStatus) {
        _status.update { if (it.generation == generation && boundary?.sessionGeneration == generation) transform(it) else it }
    }
    private suspend fun publishCurrent(transform: (PeerSyncStatus) -> PeerSyncStatus) {
        publish(currentCoroutineContext()[PeerRun]?.generation ?: activeGeneration ?: return, transform)
    }
    private class PeerRun(val generation: Long) : AbstractCoroutineContextElement(Key) {
        companion object Key : CoroutineContext.Key<PeerRun>
    }
    private suspend fun io(bytes: ByteArray): ByteArray {
        val context = currentCoroutineContext()
        context.ensureActive()
        val generation = context[PeerRun]?.generation
        if (generation != null && generation != activeGeneration) throw CancellationException("peer session ended")
        val result = boundary?.peerCall(bytes) ?: locked()
        if (generation != null && generation != activeGeneration) throw CancellationException("peer session ended")
        return result
    }
    private suspend fun awaitReady() { while (!io(byteArrayOf(3)).contentEquals(byteArrayOf(1))) delay(20) }
    private suspend fun send(message: PeerMessage) {
        val bytes = Json.encodeToString(PeerMessage.serializer(), message).encodeToByteArray()
        require(bytes.size <= 4 * 1024 * 1024)
        try { io(byteArrayOf(4) + record(bytes)) } finally { bytes.fill(0) }
        while (!io(byteArrayOf(7)).contentEquals(byteArrayOf(1))) delay(20)
    }
    private suspend fun receive(): PeerMessage {
        while (!io(byteArrayOf(14)).contentEquals(byteArrayOf(1))) delay(20)
        val bytes = io(byteArrayOf(5))
        try {
            require(bytes.firstOrNull() == 1.toByte()) { "expected a complete peer frame" }
            return Json.decodeFromString(PeerMessage.serializer(), bytes.decodeToString(1, bytes.size))
        } finally { bytes.fill(0) }
    }
    private suspend fun request(message: PeerMessage, allowMissing: Boolean = false): PeerMessage {
        send(message)
        val response = receive()
        require(response.kind == message.kind)
        response.failure?.let { code ->
            if (!(allowMissing && code == ChurStatus.NOT_FOUND.value))
                throw ChurFailure(ChurStatus.fromValue(code), "peer could not supply the requested data")
        }
        return response
    }
    private suspend fun hello() {
        val remote = io(byteArrayOf(9))
        require(remote.size == 16) { "peer device is not authenticated" }
    }
    private suspend fun prepareMedia(): PeerMessage {
        val vault = boundary ?: locked()
        vault.ownSyncOperations(0uL) ?: locked()
        var missing = 0L
        for (collection in vault.ownSyncCollections() ?: locked()) {
            var after = ByteArray(16)
            while (true) {
                val page = PeerBytes(io(byteArrayOf(17) + collection + after))
                val count = page.number(1).toInt()
                require(count <= 64)
                repeat(count) {
                    val id = page.take(16)
                    require(id.hex() > after.hex())
                    after = id
                    when (page.number(1)) {
                        0uL -> missing++
                        1uL -> {
                            val source = SharedSourceObject(collection, id, page.take(16), page.number(8), page.take(32), byteArrayOf(), byteArrayOf())
                            try {
                                vault.ownSyncAuthor(source) ?: locked()
                            } catch (failure: ChurFailure) {
                                if (failure.status != ChurStatus.NOT_FOUND) throw failure
                                missing++
                            }
                        }
                        else -> throw IllegalArgumentException("invalid source availability")
                    }
                }
                page.end()
                if (count == 0) break
            }
        }
        return PeerMessage("result", missingOriginals = missing)
    }
    private suspend fun serve(stopKind: String): PeerMessage {
        val vault = boundary ?: locked()
        var checkpoint: ByteArray? = null
        while (true) {
            val request = receive()
            require(request.failure == null)
            if (request.kind == stopKind) return request
            val response = try {
                when (request.kind) {
                    "heads" -> {
                        checkpoint = vault.currentDeviceCheckpoint(clock()) ?: locked()
                        PeerMessage("heads", heads = (vault.acceptedHeads() ?: locked()).map { PeerHead(it.deviceId, it.after.toString()) })
                    }
                    "retired" -> {
                        require(request.id.isEmpty() || request.id.size == 16)
                        PeerMessage("retired", heads = retiredHeads(request.id, verify = false))
                    }
                    "history" -> {
                        require(request.id.size == 16)
                        val page = PeerBytes(io(byteArrayOf(8) + request.id + number(request.offset.toULong(), 8) + request.bytes))
                        val count = page.number(4).toInt()
                        require(count in 0..256)
                        var last = request.offset
                        val records = List(count) { last = page.number(8).toString(); page.record() }
                        PeerMessage("history", records = records, offset = last).also { page.end() }
                    }
                    "checkpoint" -> PeerMessage("checkpoint", bytes = checkpoint ?: throw ChurFailure(ChurStatus.INVALID_INPUT, "request peer heads first"))
                    "key" -> PeerMessage("key", bytes = io(byteArrayOf(11) + request.bytes))
                    "range" -> {
                        require(request.id.size == 16)
                        val range = io(byteArrayOf(12) + request.id + number(request.offset.toULong(), 8) + number(256uL * 1024uL, 4))
                        PeerMessage("range", bytes = range)
                    }
                    else -> throw ChurFailure(ChurStatus.INVALID_INPUT, "unexpected peer request")
                }
            } catch (failure: ChurFailure) {
                PeerMessage(request.kind, failure = failure.status.value)
            } catch (_: IllegalArgumentException) {
                PeerMessage(request.kind, failure = ChurStatus.INVALID_INPUT.value)
            }
            send(response)
        }
    }
    private fun checkedHeads(heads: List<PeerHead>): List<PeerHead> {
        require(heads.size <= 32 && heads.all { it.device.size == 16 && it.sequence.toULong() <= Long.MAX_VALUE.toULong() })
        require(heads.zipWithNext().all { (left, right) -> left.device.hex() < right.device.hex() })
        return heads
    }

    private suspend fun localHeads(heads: List<PeerHead>): List<ULong?> {
        val input = ByteArray(3 + heads.size * 16)
        input[0] = 15
        input[1] = 1
        input[2] = heads.size.toByte()
        heads.forEachIndexed { i, head -> head.device.copyInto(input, 3 + 16 * i) }
        val page = PeerBytes(io(input))
        return List(heads.size) {
            val enrolled = page.number(1)
            require(enrolled <= 1uL)
            page.number(8).takeIf { enrolled == 1uL }
        }.also { page.end() }
    }

    private suspend fun retiredHeads(after: ByteArray, verify: Boolean): List<PeerHead> {
        val page = PeerBytes(io(byteArrayOf(15, if (verify) 2 else 0) + after))
        val count = page.number(1).toInt()
        require(count <= 32)
        return List(count) { PeerHead(page.take(16), page.number(8).toString()) }.also { page.end() }
    }

    private suspend fun retiredPages(read: suspend (ByteArray) -> List<PeerHead>, visit: suspend (List<PeerHead>) -> Unit) {
        var after = byteArrayOf()
        while (true) {
            val page = checkedHeads(read(after))
            require(page.isEmpty() || page.first().device.hex() > after.hex())
            if (page.isNotEmpty()) visit(page)
            if (page.size < 32) return
            after = page.last().device
        }
    }

    private class HistoryPass {
        var advanced = false
        var waiting = false
    }

    private suspend fun fetchHistory(vault: SyncVaultBoundary, heads: List<PeerHead>, pass: HistoryPass) {
        val local = localHeads(heads)
        for ((i, head) in heads.withIndex()) {
            val accepted = local[i]
            if (accepted == null) {
                pass.waiting = true
                continue
            }
            var after: ULong = accepted
            val target = head.sequence.toULong()
            while (after < target) {
                val response = request(PeerMessage("history", bytes = number(target, 8), id = head.device, offset = after.toString()))
                val page = response.records
                require(page.isNotEmpty() && page.size <= 256) { "peer omitted signed history" }
                val encoded = ByteArray(page.sumOf { 4 + it.size })
                var offset = 0
                for (operation in page) {
                    number(operation.size.toULong(), 4).copyInto(encoded, offset)
                    offset += 4
                    operation.copyInto(encoded, offset)
                    offset += operation.size
                }
                val next = response.offset.toULong()
                require(next > after && next <= target && next - after == page.size.toULong())
                val now = clock()
                require(now >= 0)
                val result = PeerBytes(io(byteArrayOf(16) + head.device + number(after, 8) + number(now.toULong(), 8) + record(encoded)))
                val staged = result.number(2)
                result.end()
                require(staged <= next - after)
                if (staged == 0uL) {
                    pass.waiting = true
                    break
                }
                val report = vault.process() ?: locked()
                checkReport(report)
                if (report.applied > 0) pass.advanced = true
                after += staged
            }
        }
        if (!pass.waiting && heads.isNotEmpty()) {
            val durable = localHeads(heads)
            pass.waiting = heads.indices.any { i -> durable[i] == null || durable[i]!! < heads[i].sequence.toULong() }
        }
    }

    private suspend fun pull(): PeerMessage {
        val vault = boundary ?: locked()
        val vaultId = pendingPairing?.vaultId ?: vault.identity()?.vaultId ?: locked()
        val active = checkedHeads(request(PeerMessage("heads")).heads)
        do {
            val pass = HistoryPass()
            fetchHistory(vault, active, pass)
            retiredPages({ request(PeerMessage("retired", id = it)).heads }) { fetchHistory(vault, it, pass) }
            retiredPages({ retiredHeads(it, verify = false) }) { fetchHistory(vault, it, pass) }
            if (pass.waiting && !pass.advanced) {
                throw ChurFailure(ChurStatus.RECOVERY_REQUIRED, "signed peer history has missing enrollment or dependencies")
            }
        } while (pass.waiting)
        retiredPages({ retiredHeads(it, verify = true) }) {}
        val checkpoint = request(PeerMessage("checkpoint")).bytes
        io(byteArrayOf(13) + record(checkpoint))
        vault.stage(vaultId, SyncRecordKind.CHECKPOINT, clock(), checkpoint)
        val checkpointReport = vault.process() ?: locked()
        checkReport(checkpointReport)
        if (pendingPairing != null) {
            vault.finishDevicePairing(clock()) ?: locked()
            pairing = null
            refresh()
        }
        var missing = 0L
        for (collection in vault.ownSyncCollections() ?: locked()) {
            var firstMissing: ByteArray? = null
            collect@ while (true) {
                val plan = vault.ownSyncPlan(collection) ?: locked()
                if (plan.downloads.isEmpty()) break
                var missingHead: ByteArray? = null
                var missingTail: ByteArray? = null
                for ((index, objectPlan) in plan.downloads.withIndex()) {
                    if (firstMissing?.contentEquals(objectPlan.objectId) == true) break@collect
                    if (!download(vault, collection, objectPlan)) {
                        if (index == 0) missingHead = objectPlan.objectId
                        else if (missingTail == null) missingTail = objectPlan.objectId
                        missing++
                    }
                }
                if (firstMissing == null) firstMissing = missingTail ?: missingHead
            }
        }
        return PeerMessage("result", pendingChanges = checkpointReport.pending, missingOriginals = missing)
    }

    private suspend fun download(vault: SyncVaultBoundary, collection: ByteArray, objectPlan: SharedDownload): Boolean {
        val keyRequest = vault.objectKeyRequest(collection, objectPlan.objectId)
        if (keyRequest != null) {
            val grant = request(PeerMessage("key", bytes = keyRequest), allowMissing = true)
            if (grant.failure != null) return false
            if (!vault.objectKeyAccept(byteArrayOf(), grant.bytes)) locked()
        }
        var offset = vault.sharedDownloadOffset(collection, objectPlan.objectId) ?: locked()
        require(offset <= objectPlan.length)
        while (offset < objectPlan.length) {
            val response = request(PeerMessage("range", id = objectPlan.objectId, offset = offset.toString()), allowMissing = true)
            if (response.failure != null) return false
            val range = response.bytes
            require(range.isNotEmpty() && range.size <= 256 * 1024 && range.size.toULong() <= objectPlan.length - offset)
            if (!vault.appendSharedDownload(collection, objectPlan.objectId, offset, range)) locked()
            offset += range.size.toULong()
        }
        if (!vault.finishSharedDownload(collection, objectPlan.objectId, clock())) locked()
        return true
    }

    private fun checkReport(report: SyncProcessReport) {
        if (report.rejected > 0) throw ChurFailure(ChurStatus.fromValue(report.firstRejection), "signed peer history was rejected")
    }
}
