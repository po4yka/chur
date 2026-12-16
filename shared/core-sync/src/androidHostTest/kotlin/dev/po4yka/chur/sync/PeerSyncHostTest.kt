package dev.po4yka.chur.sync

import dev.po4yka.chur.core.model.ChurStatus
import dev.po4yka.chur.ffi.*
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlin.test.*

class PeerSyncHostTest {
    @Test
    fun failed_peer_cleanup_releases_the_run_for_the_next_connection(): Unit = runBlocking {
        val directory = Files.createTempDirectory("chur-peer-cleanup-").toFile()
        val source = NativeBoundary(directory)
        try {
            source.session = ChurVault.activateCreation(ChurVault.beginCreation(source.runtime, PASSWORD.encodeToByteArray()))
            val sync = PeerSyncCoordinator { NOW }
            sync.bind(object : SyncVaultBoundary by source {
                override suspend fun peerCall(input: ByteArray): ByteArray {
                    val result = source.peerCall(input)
                    if (input.singleOrNull() == 6.toByte()) error("provider close failed")
                    return result
                }
            })
            assertFailsWith<IllegalStateException> { sync.listen("invalid") }
            assertFalse(sync.status.value.busy)
            sync.bind(source)
            val listener = launch(Dispatchers.IO) { sync.listen("127.0.0.1") }
            withTimeout(10_000) { sync.status.first { it.invitation != null } }
            listener.cancelAndJoin()
            assertFalse(sync.status.value.busy)
        } finally { source.close(); directory.deleteRecursively() }
    }

    @Test
    fun paired_devices_transfer_originals_and_album_edits_in_both_directions_and_reconnect() = runBlocking {
        val directory = Files.createTempDirectory("chur-peer-sync-").toFile()
        val source = NativeBoundary(File(directory, "source"))
        val target = NativeBoundary(File(directory, "target"))
        try {
            source.session = ChurVault.activateCreation(ChurVault.beginCreation(source.runtime, PASSWORD.encodeToByteArray()))
            ChurVault.sharingIdentity(source.session)
            val backup = File(directory, "vault.backup")
            RandomAccessFile(backup, "rw").use { terminal(ChurVault.beginBackup(source.session, descriptor(it))) }
            RandomAccessFile(backup, "r").use { terminal(ChurVault.beginRestore(target.runtime, descriptor(it), PASSWORD.encodeToByteArray())) }
            target.session = ChurVault.unlockWithPassword(target.runtime, PASSWORD.encodeToByteArray())
            val left = PeerSyncCoordinator { NOW }.apply { bind(source) }
            val right = PeerSyncCoordinator { NOW }.apply { bind(target) }
            val request = right.prepareDevicePairing()
            val preview = left.inspectDevicePairing(request.request)
            assertFailsWith<ChurFailure> { left.approveDevicePairing(request.request, "wrong fingerprint") }
            right.acceptPairingApproval(left.approveDevicePairing(request.request, preview.fingerprint))
            right.endSession()
            ChurVault.closeSession(target.session)
            target.session = ChurVault.unlockWithPassword(target.runtime, PASSWORD.encodeToByteArray())
            assertFalse(right.refresh())
            val original = ByteArray(800_000) { (it % 251).toByte() }
            val first = import(source.session, directory, original)
            val album = ChurVault.createAlbum(source.session, "From first device")
            ChurVault.setAlbumMembership(source.session, album, first, true)
            connect(left, right)
            assertContentEquals(original, export(target.session, directory, first))
            assertEquals("From first device", ChurVault.albums(target.session).single().name)
            assertFalse(ChurVault.sharingIdentity(source.session).deviceId.contentEquals(ChurVault.sharingIdentity(target.session).deviceId))
            val secondBytes = ByteArray(20_000) { (it % 233).toByte() }
            val second = import(target.session, directory, secondBytes)
            ChurVault.renameAlbum(target.session, album, "From second device")
            connect(left, right)
            assertContentEquals(secondBytes, export(source.session, directory, second))
            assertEquals("From second device", ChurVault.albums(source.session).single().name)
            connect(left, right)
            assertEquals(2, ChurVault.query(source.session, ObjectQuery()).objects.size)
            assertEquals(2, ChurVault.query(target.session, ObjectQuery()).objects.size)
            val absent = (1..2).associate { index ->
                val bytes = ByteArray(1200 + index) { index.toByte() }
                import(source.session, directory, bytes).hex() to bytes
            }
            val files = ChurVault.sharedSourcePage(source.session, ChurVault.ownSyncCollections(source.session).single(), ByteArray(16))
                .filter { it.objectId.hex() in absent }
                .map { entry ->
                    val name = entry.storeId.hex()
                    source.root.walkTopDown().single { it.isFile && it.name == name.drop(2) && it.parentFile?.name == name.take(2) }
                }
            assertEquals(2, files.size)
            val offline = File(directory, "offline-before-listen")
            val extraBytes = "still reaches the connector".encodeToByteArray()
            val extra = import(source.session, directory, extraBytes)
            Files.move(files.first().toPath(), offline.toPath())
            val reverseBytes = "still reaches the other device".encodeToByteArray()
            val reverse = import(target.session, directory, reverseBytes)
            coroutineScope {
                val listening = async(Dispatchers.IO) { left.listen("127.0.0.1") }
                val invitation = withTimeout(10_000) { left.status.first { it.invitation != null }.invitation!! }
                val held = files.drop(1).mapIndexed { index, file ->
                    File(directory, "offline-$index").also { Files.move(file.toPath(), it.toPath()) }
                }
                try {
                    withTimeout(60_000) {
                        withContext(Dispatchers.IO) { right.connect(invitation) }
                        listening.await()
                    }
                    for (peer in listOf(left, right)) {
                        assertEquals(PeerSyncPhase.PARTIAL, peer.status.value.phase)
                        assertEquals(2L, peer.status.value.missingOriginals)
                        assertEquals(0L, peer.status.value.pendingChanges)
                    }
                    assertContentEquals(reverseBytes, export(source.session, directory, reverse))
                    assertContentEquals(extraBytes, export(target.session, directory, extra))
                } finally {
                    Files.move(offline.toPath(), files.first().toPath())
                    for ((stored, original) in held.zip(files.drop(1))) Files.move(stored.toPath(), original.toPath())
                }
            }
            connect(left, right)
            for ((id, bytes) in absent) assertContentEquals(bytes, export(target.session, directory, id.unhex()))
            val collection = ChurVault.ownSyncCollections(source.session).single()
            val store = ChurVault.sharedSourcePage(source.session, collection, ByteArray(16))
                .single { it.objectId.contentEquals(first) }.storeId.hex()
            val replica = source.root.walkTopDown().single {
                it.isFile && it.name == store.drop(2) && it.parentFile?.name == store.take(2)
            }
            RandomAccessFile(replica, "rw").use {
                val offset = it.length() / 2
                it.seek(offset)
                val byte = it.readUnsignedByte()
                it.seek(offset)
                it.write(byte xor 1)
            }
            terminal(ChurVault.beginIntegrityScan(source.session, null), ChurStatus.OBJECT_CORRUPT.value)
            connect(left, right, PeerSyncPhase.PARTIAL)
            for (peer in listOf(left, right)) assertEquals(1L, peer.status.value.missingOriginals)
            ChurVault.deleteDamagedFiles(source.session)
            assertFalse(replica.exists())
            connect(left, right)
            assertContentEquals(original, export(target.session, directory, first))
            assertContentEquals(original, export(source.session, directory, first))
            val revoked = left.pairedDevices().single { !it.current }
            left.revokePairedDevice(revoked.deviceId, revoked.fingerprint)
            supervisorScope {
                val listening = async(Dispatchers.IO) { runCatching { left.listen("127.0.0.1") } }
                val invitation = withTimeout(10_000) { left.status.first { it.invitation != null }.invitation!! }
                assertFailsWith<Exception> { withContext(Dispatchers.IO) { right.connect(invitation) } }
                assertTrue(listening.await().isFailure)
            }
        } finally {
            source.close(); target.close(); directory.deleteRecursively()
        }
    }
    @Test
    fun locking_a_listening_session_erases_its_invitation_and_closes_its_device_socket(): Unit = runBlocking {
        val directory = Files.createTempDirectory("chur-peer-lock-").toFile()
        val source = NativeBoundary(directory)
        try {
            source.session = ChurVault.activateCreation(ChurVault.beginCreation(source.runtime, PASSWORD.encodeToByteArray()))
            val sync = PeerSyncCoordinator { NOW }.apply { bind(source) }
            supervisorScope {
                val run = async(Dispatchers.IO) { runCatching { sync.listen("127.0.0.1") } }
                val invitation = withTimeout(10_000) { sync.status.first { it.invitation != null }.invitation!! }
                sync.endSession()
                ChurVault.lock(source.session, LockReason.PANIC)
                assertTrue(withTimeout(5_000) { run.await() }.isFailure)
                assertNull(sync.status.value.invitation)
                assertFalse(sync.status.value.busy)
                assertFalse(sync.status.value.canApprove)
                val port = invitation.substringBefore('#').substringAfter(':').toInt()
                assertFailsWith<java.io.IOException> { java.net.Socket("127.0.0.1", port).close() }
                assertFailsWith<ChurFailure> { ChurVault.peerCall(source.session, byteArrayOf(3)) }
            }
        } finally { source.close(); directory.deleteRecursively() }
    }

    @Test
    fun offline_device_receives_the_accepted_history_of_a_revoked_author_from_an_active_peer() = runBlocking {
        val directory = Files.createTempDirectory("chur-peer-cutoff-").toFile()
        val relay = NativeBoundary(File(directory, "relay"))
        val author = NativeBoundary(File(directory, "author"))
        val offline = NativeBoundary(File(directory, "offline"))
        try {
            relay.session = ChurVault.activateCreation(ChurVault.beginCreation(relay.runtime, PASSWORD.encodeToByteArray()))
            ChurVault.sharingIdentity(relay.session)
            val left = PeerSyncCoordinator { NOW }.apply { bind(relay) }
            suspend fun exchange(peer: PeerSyncCoordinator, step: String) {
                try {
                    connect(left, peer)
                } catch (failure: Exception) {
                    throw AssertionError(step, failure)
                }
            }
            suspend fun enroll(device: NativeBoundary): PeerSyncCoordinator {
                val backup = File(directory, "pair.backup")
                RandomAccessFile(backup, "rw").use {
                    it.setLength(0)
                    terminal(ChurVault.beginBackup(relay.session, descriptor(it)))
                }
                RandomAccessFile(backup, "r").use {
                    terminal(ChurVault.beginRestore(device.runtime, descriptor(it), PASSWORD.encodeToByteArray()))
                }
                device.session = ChurVault.unlockWithPassword(device.runtime, PASSWORD.encodeToByteArray())
                val peer = PeerSyncCoordinator { NOW }.apply { bind(device) }
                val request = peer.prepareDevicePairing().request
                peer.acceptPairingApproval(left.approveDevicePairing(request, left.inspectDevicePairing(request).fingerprint))
                exchange(peer, "initial pairing of ${device.root.name}")
                return peer
            }
            val writer = enroll(author)
            val reader = enroll(offline)
            val relayAlbum = ChurVault.createAlbum(relay.session, "After enrollment")
            val album = ChurVault.createAlbum(author.session, "Before revocation")
            exchange(writer, "accept the author’s history on the relay")
            assertTrue(author.deferredPeerPage, "leave the signed suffix at the source until its observed device enrolls")
            assertEquals("After enrollment", ChurVault.albums(author.session).single { it.albumId.contentEquals(relayAlbum) }.name)
            assertEquals("Before revocation", ChurVault.albums(relay.session).single { it.albumId.contentEquals(album) }.name)
            assertTrue(ChurVault.albums(offline.session).isEmpty())
            val authorId = ChurVault.sharingIdentity(author.session).deviceId
            val member = left.pairedDevices().single { it.deviceId.contentEquals(authorId) }
            left.revokePairedDevice(member.deviceId, member.fingerprint)
            exchange(reader, "fetch the retired author’s history while reconnecting")
            val received = ChurVault.albums(offline.session).single { it.albumId.contentEquals(album) }
            assertContentEquals(album, received.albumId)
            assertEquals("Before revocation", received.name)
            exchange(reader, "reconnect after the retired prefix was accepted")
            assertEquals(2, ChurVault.albums(offline.session).size)
        } finally {
            offline.close()
            author.close()
            relay.close()
            directory.deleteRecursively()
        }
    }

    private suspend fun connect(
        left: PeerSyncCoordinator,
        right: PeerSyncCoordinator,
        expected: PeerSyncPhase = PeerSyncPhase.SYNCED,
    ) = coroutineScope {
        withTimeout(60_000) {
            val listening = async(Dispatchers.IO) { left.listen("127.0.0.1") }
            val invitation = left.status.first { it.invitation != null }.invitation!!
            withContext(Dispatchers.IO) { right.connect(invitation) }
            listening.await()
            assertEquals(expected, left.status.value.phase)
            assertEquals(left.status.value.phase, right.status.value.phase)
            assertNull(left.status.value.invitation)
        }
    }
    private fun import(session: SessionHandle, directory: File, bytes: ByteArray): ByteArray {
        val before = ChurVault.query(session, ObjectQuery()).objects.map { it.objectId.toList() }.toSet()
        val file = File(directory, "input.bin").apply { writeBytes(bytes) }
        RandomAccessFile(file, "r").use { terminal(ChurVault.beginImport(session, descriptor(it), ImportRequest(
            contentType = "application/octet-stream", seekable = true, mediaClass = 4,
            knownLength = bytes.size.toLong(), originalFilename = "input.bin",
        ))) }
        return ChurVault.query(session, ObjectQuery()).objects.single { it.objectId.toList() !in before }.objectId
    }
    private fun export(session: SessionHandle, directory: File, id: ByteArray): ByteArray {
        val file = File(directory, "output.bin")
        RandomAccessFile(file, "rw").use { it.setLength(0); terminal(ChurVault.beginExport(session, id, descriptor(it))) }
        return file.readBytes()
    }
    private class NativeBoundary(val root: File) : SyncVaultBoundary, AutoCloseable {
        var runtime = ChurVault.openRuntime(root.apply { mkdirs() }.absolutePath)
        private var generation = 0L
        var session = SessionHandle.None
            set(value) {
                field = value
                generation++
            }
        override val sessionGeneration: Long? get() = generation.takeUnless { session === SessionHandle.None }
        var deferredPeerPage = false
        override suspend fun peerCall(input: ByteArray): ByteArray {
            val output = ChurVault.peerCall(session, input)
            if (input[0] == 16.toByte()) {
                val records = java.nio.ByteBuffer.wrap(input).apply { position(1 + 16 + 8 + 8 + 4) }
                val staged = java.nio.ByteBuffer.wrap(output).short.toInt()
                repeat(staged) {
                    val length = records.int
                    records.position(records.position() + length)
                }
                if (records.hasRemaining()) deferredPeerPage = true
            }
            return output
        }
        override suspend fun identity(): SharingIdentity? = try { ChurVault.sharingIdentity(session) } catch (failure: ChurFailure) {
            if (failure.status == ChurStatus.RECOVERY_REQUIRED) null else throw failure
        }
        override suspend fun acceptedHeads() = ChurVault.syncHeads(session).map { DeviceCursor(it.deviceId, it.sequence) }
        override suspend fun stage(vaultId: ByteArray, kind: SyncRecordKind, stagedAtMs: Long, record: ByteArray) =
            ChurVault.stageSync(runtime, vaultId, kind, stagedAtMs, record)
        override suspend fun process() = ChurVault.processSync(session, 1_700_000_000_000L)
        override suspend fun forkState() = ChurVault.syncForkState(session)
        override suspend fun ownSyncCollections() = ChurVault.ownSyncCollections(session)
        override suspend fun ownSyncOperations(after: ULong) = ChurVault.ownSyncOperations(session, after)
        override suspend fun ownSyncPlan(collectionId: ByteArray) = ChurVault.ownSyncPlan(session, collectionId)
        override suspend fun ownSyncAuthor(source: SharedSourceObject) = ChurVault.ownSyncAuthor(session, source)
        override suspend fun prepareDevicePairing() = ChurVault.prepareDevicePairing(session)
        override suspend fun inspectDevicePairing(request: ByteArray) = ChurVault.inspectDevicePairing(session, request)
        override suspend fun approveDevicePairing(request: ByteArray, nowMs: Long) =
            ChurVault.approveDevicePairing(session, request, nowMs)
        override suspend fun startDevicePairing(approval: ByteArray) = ChurVault.startDevicePairing(session, approval)
        override suspend fun finishDevicePairing(nowMs: Long) = ChurVault.finishDevicePairing(session, nowMs)
        override suspend fun currentDeviceCheckpoint(nowMs: Long) = ChurVault.currentDeviceCheckpoint(session, nowMs)
        override suspend fun pairedDevices() = ChurVault.pairedDevices(session)
        override suspend fun prepareDeviceRevocation(deviceId: ByteArray, nowMs: Long) = ChurVault.prepareDeviceRevocation(session, deviceId, nowMs)
        override suspend fun objectKeyRequest(collectionId: ByteArray, objectId: ByteArray) = ChurVault.objectKeyRequest(session, collectionId, objectId)
        override suspend fun objectKeyAccept(packageBytes: ByteArray, grant: ByteArray): Boolean { ChurVault.objectKeyAccept(session, packageBytes, grant); return true }
        override suspend fun sharedDownloadOffset(collectionId: ByteArray, objectId: ByteArray) = ChurVault.sharedDownloadOffset(session, collectionId, objectId)
        override suspend fun appendSharedDownload(collectionId: ByteArray, objectId: ByteArray, offset: ULong, bytes: ByteArray): Boolean {
            ChurVault.appendSharedDownload(session, collectionId, objectId, offset, bytes); return true
        }
        override suspend fun finishSharedDownload(collectionId: ByteArray, objectId: ByteArray, nowMs: Long): Boolean {
            ChurVault.finishSharedDownload(session, collectionId, objectId, nowMs); return true
        }
        override fun close() {
            if (session != SessionHandle.None) ChurVault.closeSession(session)
            ChurVault.closeRuntime(runtime)
        }
    }


    companion object {
        const val PASSWORD = "correct horse battery staple peer"
        const val NOW = 1_700_000_000_000L
        private fun descriptor(file: RandomAccessFile): Int = file.fd.javaClass.getDeclaredField("fd").apply { isAccessible = true }.getInt(file.fd)
        private fun terminal(operation: OperationHandle, expected: Int = 0) {
            val deadline = System.nanoTime() + 30_000_000_000L
            try {
                while (true) {
                    check(System.nanoTime() < deadline)
                    val progress = ChurVault.poll(operation)
                    if (progress.terminal) { assertEquals(expected, progress.status); return }
                    Thread.yield()
                }
            } finally { ChurVault.closeOperation(operation) }
        }
    }
}
