package dev.po4yka.chur.vault

import dev.po4yka.chur.ffi.OperationHandle
import dev.po4yka.chur.ffi.ReaderHandle
import dev.po4yka.chur.ffi.RuntimeHandle
import dev.po4yka.chur.ffi.CreationHandle
import dev.po4yka.chur.ffi.SessionHandle
import dev.po4yka.chur.core.model.ChurStatus
import dev.po4yka.chur.core.platformkeys.DeviceSlot
import dev.po4yka.chur.core.platformkeys.DeviceSlotException
import dev.po4yka.chur.ffi.PrivateNote
import dev.po4yka.chur.ffi.PrivateNoteAttachment
import dev.po4yka.chur.ffi.PrivateNoteAttachmentData
import dev.po4yka.chur.ffi.PrivateNoteFormat
import dev.po4yka.chur.ffi.PrivateNoteSelection
import dev.po4yka.chur.ffi.PrivateNotePage
import dev.po4yka.chur.ffi.PrivateNoteAction
import dev.po4yka.chur.ffi.AlbumSummary
import dev.po4yka.chur.ffi.ChurBuffer
import dev.po4yka.chur.ffi.ChurFailure
import dev.po4yka.chur.ffi.ChurVault
import dev.po4yka.chur.ffi.ContentInfo
import dev.po4yka.chur.ffi.ContentIndexCandidate
import dev.po4yka.chur.ffi.ExternalArchiveFile
import dev.po4yka.chur.ffi.ImportRequest
import dev.po4yka.chur.ffi.KeystoreMaterial
import dev.po4yka.chur.ffi.LockReason
import dev.po4yka.chur.ffi.ObjectDetail
import dev.po4yka.chur.ffi.ObjectPage
import dev.po4yka.chur.ffi.ObjectQuery
import dev.po4yka.chur.ffi.OperationProgress
import dev.po4yka.chur.ffi.SharingIdentity
import dev.po4yka.chur.ffi.SharingOverview
import dev.po4yka.chur.ffi.SharingPermission
import dev.po4yka.chur.ffi.SharingRecipient
import dev.po4yka.chur.ffi.SharedReceivePlan
import dev.po4yka.chur.ffi.SharedSourceObject
import dev.po4yka.chur.ffi.PreparedShare
import dev.po4yka.chur.ffi.PreparedShareRevocation
import dev.po4yka.chur.ffi.SlotSummary
import dev.po4yka.chur.ffi.StreamKind
import dev.po4yka.chur.ffi.TagSummary
import dev.po4yka.chur.ffi.SyncForkState
import dev.po4yka.chur.ffi.SyncProcessReport
import dev.po4yka.chur.ffi.SyncRecordKind
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class VaultRepository(
    private val rootPath: String,
    private val clock: () -> Long,
    private var policy: LockPolicy = LockPolicy(),
    private val destroyPlatformSlot: (ByteArray) -> Unit = { DeviceSlot(it).destroy() },
) {
    private val mutex = Mutex()
    private val _state = MutableStateFlow<VaultState>(VaultState.Starting)
    private var runtime = RuntimeHandle.None
    private var session = SessionHandle.None
    private val panicGeneration = MutableStateFlow<Long?>(null)
    private var generation = 0L
    private var lastUsedMs = 0L

    private var creation = CreationHandle.None

    private var recoveryStaged = false

    private var phraseShownAtMs = 0L

    val state: StateFlow<VaultState> = _state.asStateFlow()

    suspend fun start(): VaultState = mutex.withLock {
        if (runtime == RuntimeHandle.None) {
            runtime = ChurVault.openRuntime(rootPath)
        }
        val next = when {
            session != SessionHandle.None || creation != CreationHandle.None -> _state.value
            ChurVault.vaultPresent(runtime) -> VaultState.Locked()
            else -> VaultState.NoVault
        }
        _state.value = next
        next
    }

    suspend fun create(password: ByteArray, offerRecovery: Boolean): String? =
        mutex.withLock {
            requireRuntime()
            closeForReplacement()
            abandonCreation()
            _state.value = VaultState.Creating
            var pending = CreationHandle.None
            try {
                pending = ChurVault.beginCreation(runtime, password)
                val secret = if (offerRecovery) ChurVault.creationAddRecoverySlot(pending) else null
                if (secret == null) {
                    activate(pending)
                } else {
                    creation = pending
                    phraseShownAtMs = clock()
                }
                pending = CreationHandle.None
                secret
            } catch (failure: ChurFailure) {
                if (pending != CreationHandle.None) {
                    runCatching { ChurVault.abandonCreation(pending) }
                }
                _state.value = closedState(failure.status)
                throw failure
            }
        }

    suspend fun confirmRecoveryPhrase(): Boolean = mutex.withLock {
        when {
            creation != CreationHandle.None -> {
                val pending = creation
                creation = CreationHandle.None
                try {
                    activate(pending)
                } catch (failure: ChurFailure) {
                    runCatching { ChurVault.abandonCreation(pending) }
                    _state.value = closedState(failure.status)
                    throw failure
                }
                true
            }
            recoveryStaged && session != SessionHandle.None -> {
                recoveryStaged = false
                ChurVault.commitRecoverySlot(session)
                touch()
                true
            }
            else -> false
        }
    }

    suspend fun unlock(password: ByteArray) = mutex.withLock {
        requireRuntime()
        openSession { ChurVault.unlockWithPassword(runtime, password) }
    }

    suspend fun unlockWithRecovery(phrase: ByteArray) = mutex.withLock {
        requireRuntime()
        openSession { ChurVault.unlockWithRecovery(runtime, phrase) }
    }

    suspend fun unlockWithDeviceSecret(secret: ByteArray) = mutex.withLock {
        requireRuntime()
        openSession { ChurVault.unlockWithDeviceSecret(runtime, secret) }
    }

    fun requestPanicLock() {
        panicGeneration.value = (_state.value as? VaultState.Unlocked)?.generation
    }

    suspend fun lock(reason: LockReason) = mutex.withLock { lockSession(reason) }

    private fun lockSession(reason: LockReason) {
        val failure = endSession(reason)
        if (abandonCreation()) {
            _state.value = closedState(failure)
            return
        }
        if (_state.value !is VaultState.NoVault) {
            _state.value = VaultState.Locked(failure)
        }
    }

    suspend fun lockIfIdle(
        beforeClose: (suspend () -> Unit)? = null,
        beforeLock: suspend () -> Unit = {},
    ): Boolean {
        if (beforeClose != null) {
            val decided = mutex.withLock { if (idleDue()) generation else null } ?: return false
            beforeLock()
            val interrupted = try {
                beforeClose()
                null
            } catch (failure: Throwable) {
                failure
            }
            withContext(NonCancellable) {
                mutex.withLock {
                    if (generation == decided && (session != SessionHandle.None || creation != CreationHandle.None)) lockSession(LockReason.TIMEOUT)
                }
            }
            interrupted?.let { throw it }
            return true
        }
        mutex.lock()
        try {
            return idleDue() && lockIdle(beforeLock)
        } finally {
            mutex.unlock()
        }
    }

    private fun idleDue(): Boolean {
        val decision = if (creation != CreationHandle.None || recoveryStaged) {
            idleDecision(LockPolicy(LockPolicy.RECOVERY_PHRASE_TIMEOUT_MS), phraseShownAtMs, clock())
        } else {
            idleDecision(policy, lastUsedMs, clock())
        }
        return (session != SessionHandle.None || creation != CreationHandle.None) && decision == LockDecision.LOCK
    }

    private suspend fun lockIdle(beforeLock: suspend () -> Unit): Boolean {
        if (session == SessionHandle.None && creation == CreationHandle.None) return false
        beforeLock()
        lockSession(LockReason.TIMEOUT)
        return true
    }

    suspend fun setIdleTimeout(idleTimeoutMs: Long) = mutex.withLock {
        policy = policy.copy(idleTimeoutMs = idleTimeoutMs)
        if (session != SessionHandle.None) touch()
    }

    suspend fun onBackground() {
        if (policy.lockOnBackground) {
            lock(LockReason.BACKGROUND)
        }
    }

    suspend fun shutdown() = mutex.withLock {
        if (runtime != RuntimeHandle.None) {
            lockSession(LockReason.USER)
            ChurVault.closeRuntime(runtime)
            runtime = RuntimeHandle.None
            session = SessionHandle.None
        }
        _state.value = VaultState.Starting
    }

    suspend fun page(query: ObjectQuery): ObjectPage = withSession { ChurVault.query(it, query) }

    suspend fun detail(objectId: ByteArray): ObjectDetail =
        withSession { ChurVault.detail(it, objectId) }

    suspend fun setFavorite(objectId: ByteArray, favorite: Boolean) =
        withSession { ChurVault.setFavorite(it, objectId, favorite) }

    suspend fun setFavorites(objectIds: List<ByteArray>, favorite: Boolean) =
        withSession { ChurVault.setFavorites(it, objectIds, favorite) }

    suspend fun delete(objectId: ByteArray) = withSession { ChurVault.deleteObject(it, objectId) }

    suspend fun deleteAll(objectIds: List<ByteArray>) =
        withSession { ChurVault.deleteObjects(it, objectIds) }

    suspend fun restoreAll(objectIds: List<ByteArray>) =
        withSession { ChurVault.restoreObjects(it, objectIds) }

    suspend fun permanentlyDelete(objectId: ByteArray) =
        withSession { ChurVault.permanentlyDeleteObject(it, objectId) }

    suspend fun deleteDamagedFiles() = withSession { ChurVault.deleteDamagedFiles(it) }

    suspend fun emptyTrash() = withSession { ChurVault.emptyTrash(it) }

    suspend fun restoreTrash() = withSession { ChurVault.restoreTrash(it) }

    suspend fun beginSelectiveExport(generation: Long, objectIds: List<ByteArray>, albumIds: List<ByteArray>, notes: List<PrivateNoteSelection>, password: ByteArray, destinationFd: Int, maxOutputBytes: Long = Long.MAX_VALUE): OperationHandle = withSession(generation) { ChurVault.beginSelectiveExport(it, objectIds, albumIds, notes, password, destinationFd, maxOutputBytes) }
    suspend fun beginSelectiveImport(generation: Long, sourceFd: Int, password: ByteArray): OperationHandle = withSession(generation) { ChurVault.beginSelectiveImport(it, sourceFd, password) }

    suspend fun privateNotes(generation: Long, terms: String = "", trashed: Boolean = false, limit: Int = 50, cursor: ByteArray? = null): PrivateNotePage = withSession(generation) { ChurVault.privateNotes(it, terms, trashed, limit, cursor) }
    suspend fun privateNoteDraft(generation: Long) = withSession(generation) { ChurVault.privateNoteDraft(it) }
    suspend fun writePrivateNoteDraft(generation: Long, draft: dev.po4yka.chur.ffi.PrivateNoteDraft?) =
        withSession(generation) { ChurVault.writePrivateNoteDraft(it, draft) }
    suspend fun privateNote(generation: Long, id: ByteArray): PrivateNote = withSession(generation) { ChurVault.privateNote(it, id) }
    suspend fun savePrivateNote(generation: Long, id: ByteArray? = null, expectedRevision: Long = 0, title: String, body: String, pinned: Boolean = false, format: PrivateNoteFormat = PrivateNoteFormat.PLAIN_TEXT, proceed: () -> Boolean = { true }, preserveDraft: Boolean = false): PrivateNote = withSession(generation) {
        if (!proceed()) throw ChurFailure(ChurStatus.VAULT_LOCKED, "the lock no longer waits for this save")
        if (preserveDraft) {
            ChurVault.writePrivateNoteDraft(it, dev.po4yka.chur.ffi.PrivateNoteDraft(id, expectedRevision, title, body, pinned, format))
            if (!proceed()) throw ChurFailure(ChurStatus.VAULT_LOCKED, "the lock no longer waits for this save")
        }
        val saved = ChurVault.savePrivateNote(it, id, expectedRevision, title, body, pinned, format)
        if (preserveDraft) ChurVault.writePrivateNoteDraft(it, null)
        saved
    }
    suspend fun changePrivateNote(generation: Long, id: ByteArray, expectedRevision: Long, action: PrivateNoteAction): PrivateNote? = withSession(generation) { ChurVault.changePrivateNote(it, id, expectedRevision, action) }

    suspend fun trashPrivateNoteFromEditor(generation: Long, id: ByteArray, expectedRevision: Long): PrivateNote? =
        withSession(generation) { session ->
            val draft = ChurVault.privateNoteDraft(session)?.takeIf {
                it.noteId?.contentEquals(id) == true && it.revision == expectedRevision
            }
            if (draft != null) ChurVault.writePrivateNoteDraft(session, null)
            try {
                ChurVault.changePrivateNote(session, id, expectedRevision, PrivateNoteAction.TRASH)
            } catch (failure: ChurFailure) {
                if (draft != null) ChurVault.writePrivateNoteDraft(session, draft)
                throw failure
            }
        }

    suspend fun beginPrivateNoteExport(generation: Long, id: ByteArray, expectedRevision: Long, destinationFd: Int): OperationHandle = withSession(generation) { ChurVault.beginPrivateNoteExport(it, id, expectedRevision, destinationFd) }
    suspend fun privateNoteAttachments(generation: Long, id: ByteArray): List<PrivateNoteAttachment> = withSession(generation) { ChurVault.privateNoteAttachments(it,id) }
    suspend fun readPrivateNoteAttachment(generation: Long, id: ByteArray, attachmentId: ByteArray): ByteArray = withSession(generation) { ChurVault.readPrivateNoteAttachment(it,id,attachmentId) }
    suspend fun putPrivateNoteAttachment(generation: Long, id: ByteArray, expectedRevision: Long, attachment: PrivateNoteAttachmentData): PrivateNote = withSession(generation) { ChurVault.putPrivateNoteAttachment(it,id,expectedRevision,attachment) }
    suspend fun removePrivateNoteAttachment(generation: Long, id: ByteArray, expectedRevision: Long, attachmentId: ByteArray): PrivateNote = withSession(generation) { ChurVault.removePrivateNoteAttachment(it,id,expectedRevision,attachmentId) }
    suspend fun importPrivateNotePackage(generation: Long, title: String, body: String, format: PrivateNoteFormat, attachments: List<PrivateNoteAttachmentData>): PrivateNote = withSession(generation) { ChurVault.importPrivateNotePackage(it,title,body,format,attachments) }
    suspend fun beginPrivateNoteAttachmentExport(
        generation: Long,
        id: ByteArray,
        expectedRevision: Long,
        attachmentId: ByteArray,
        destinationFd: Int,
    ): OperationHandle = withSession(generation) {
        ChurVault.beginPrivateNoteAttachmentExport(it, id, expectedRevision, attachmentId, destinationFd)
    }
    suspend fun privateNoteActivity(generation: Long) { withSession(generation) { touch() } }

    suspend fun privateNoteOrganization(generation: Long, id: ByteArray): dev.po4yka.chur.ffi.PrivateNoteOrganization =
        withSession(generation) { ChurVault.privateNoteOrganization(it, id) }
    suspend fun organizePrivateNote(generation: Long, id: ByteArray, revision: Long, organization: dev.po4yka.chur.ffi.PrivateNoteOrganization): PrivateNote =
        withSession(generation) { ChurVault.organizePrivateNote(it, id, revision, organization) }
    suspend fun privateNoteHistory(generation: Long, id: ByteArray): List<dev.po4yka.chur.ffi.PrivateNoteRevision> =
        withSession(generation) { ChurVault.privateNoteHistory(it, id) }
    suspend fun privateNoteRevision(generation: Long, id: ByteArray, revision: Long): dev.po4yka.chur.ffi.PrivateNoteRevisionDetail =
        withSession(generation) { ChurVault.privateNoteRevision(it, id, revision) }
    suspend fun restorePrivateNoteRevision(generation: Long, id: ByteArray, expectedRevision: Long, historicalRevision: Long): PrivateNote =
        withSession(generation) { ChurVault.restorePrivateNoteRevision(it, id, expectedRevision, historicalRevision) }
    suspend fun privateNoteWorkspace(generation: Long, terms: String, trashed: Boolean, limit: Int, cursor: ByteArray?, folder: String, tag: String): dev.po4yka.chur.ffi.PrivateNoteWorkspacePage =
        withSession(generation) { ChurVault.privateNoteWorkspace(it, terms, trashed, limit, cursor, folder, tag) }

    suspend fun contentIndexCandidates(generation: Long, afterId: ByteArray? = null, rebuild: Boolean = false, limit: Int = 25): List<ContentIndexCandidate> =
        withSession(generation) { ChurVault.contentIndexCandidates(it, afterId, rebuild, limit) }

    suspend fun putContentIndex(generation: Long, candidate: ContentIndexCandidate, text: ByteArray, partial: Boolean) =
        withSession(generation) { ChurVault.putContentIndex(it, candidate, text, partial) }

    suspend fun clearContentIndex(generation: Long) =
        withSession(generation) { ChurVault.clearContentIndex(it) }

    suspend fun leaseContentIndexReader(generation: Long, objectId: ByteArray): ReaderHandle =
        withSession(generation) { ChurVault.openReader(it, objectId, StreamKind.ORIGINAL) }

    suspend fun albums(): List<AlbumSummary> = withSession { ChurVault.albums(it) }

    suspend fun createAlbum(name: String, requestedId: ByteArray? = null): ByteArray =
        withSession { ChurVault.createAlbum(it, name, requestedId) }

    suspend fun renameAlbum(albumId: ByteArray, name: String) =
        withSession { ChurVault.renameAlbum(it, albumId, name) }

    suspend fun deleteAlbum(albumId: ByteArray) =
        withSession { ChurVault.deleteAlbum(it, albumId) }

    suspend fun moveAlbum(albumId: ByteArray, parentId: ByteArray?, beforeId: ByteArray?) =
        withSession { ChurVault.moveAlbum(it, albumId, parentId, beforeId) }

    suspend fun moveAlbumMember(albumId: ByteArray, objectId: ByteArray, beforeId: ByteArray?) =
        withSession { ChurVault.moveAlbumMember(it, albumId, objectId, beforeId) }

    suspend fun setAlbumMembership(albumId: ByteArray, objectId: ByteArray, member: Boolean) =
        withSession { ChurVault.setAlbumMembership(it, albumId, objectId, member) }

    suspend fun removeAlbumObjects(
        albumId: ByteArray,
        objectIds: List<ByteArray>,
        expectedGeneration: Long? = null,
    ) = withSession(expectedGeneration) { ChurVault.removeAlbumObjects(it, albumId, objectIds) }

    suspend fun placeAlbumObjects(
        targetId: ByteArray?,
        newName: String,
        parentId: ByteArray?,
        sourceId: ByteArray?,
        objectIds: List<ByteArray>,
        moveMembers: Boolean,
        expectedGeneration: Long? = null,
    ): ByteArray = withSession(expectedGeneration) {
        ChurVault.placeAlbumObjects(it, targetId, newName, parentId, sourceId, objectIds, moveMembers)
    }

    suspend fun createTag(name: String): ByteArray = withSession { ChurVault.createTag(it, name) }

    suspend fun tags(): List<TagSummary> = withSession { ChurVault.tags(it) }

    suspend fun setObjectTag(tagId: ByteArray, objectId: ByteArray, tagged: Boolean) =
        withSession { ChurVault.setObjectTag(it, tagId, objectId, tagged) }

    suspend fun applyTagSelection(tagId: ByteArray?, newName: String,
                                  objectIds: List<ByteArray>, tagged: Boolean): ByteArray =
        withSession { ChurVault.applyTagSelection(it, tagId, newName, objectIds, tagged) }

    suspend fun renameTag(tagId: ByteArray, name: String) =
        withSession { ChurVault.renameTag(it, tagId, name) }

    suspend fun deleteTag(tagId: ByteArray) = withSession { ChurVault.deleteTag(it, tagId) }

    suspend fun slots(): List<SlotSummary> = withSession { ChurVault.slots(it) }

    suspend fun beginRecoverySlot(): String = withSession { current ->
        ChurVault.beginRecoverySlot(current).also {
            recoveryStaged = true
            phraseShownAtMs = clock()
        }
    }

    suspend fun addDeviceSlot(keychainItemId: ByteArray): ByteArray =
        withSession { ChurVault.addDeviceSlot(it, keychainItemId) }

    suspend fun enrollAppleSlot(
        keychainItemId: ByteArray,
        store: (ByteArray) -> Unit,
    ) = withSession { session ->
        val before = ChurVault.slots(session).map { it.id }.toSet()
        val secret = ChurVault.addDeviceSlot(session, keychainItemId)
        try {
            store(secret)
        } catch (failure: Throwable) {
            ChurVault.slots(session)
                .firstOrNull { it.slotType == 3 && it.id !in before }
                ?.let { slot ->
                    try {
                        val itemToDelete = if (
                            failure is ChurFailure && failure.status == ChurStatus.CONFLICT
                        ) null else keychainItemId
                        removeSlotInSession(session, slot.slotId, itemToDelete)
                    } catch (cleanup: Throwable) {
                        cleanup.addSuppressed(failure)
                        throw cleanup
                    }
                }
            throw failure
        } finally {
            secret.fill(0)
        }
    }

    suspend fun enrollKeystoreSlot(
        wrap: suspend (
            alias: ByteArray,
            aad: ByteArray,
            rootSecret: ByteArray,
        ) -> Pair<ByteArray, ByteArray>,
    ) = withSession { session ->
        val enrollment = ChurVault.beginKeystoreSlot(session)
        var platformWrapped = false
        try {
            val (nonce, wrappedRoot) = wrap(enrollment.alias, enrollment.aad, enrollment.rootSecret)
            platformWrapped = true
            ChurVault.commitKeystoreSlot(session, nonce, wrappedRoot)
        } catch (failure: Throwable) {
            if (platformWrapped) {
                try {
                    val committed = ChurVault.slots(session)
                        .filter { it.slotType == 2 }
                        .any { ChurVault.platformSlotIdentifier(session, it.slotId)
                            .contentEquals(enrollment.alias) }
                    if (!committed) deletePlatformSlot(enrollment.alias)
                } catch (cleanup: Throwable) {
                    cleanup.addSuppressed(failure)
                    throw cleanup
                }
            }
            throw failure
        } finally {
            enrollment.rootSecret.fill(0)
        }
    }

    suspend fun keystoreMaterial(): List<KeystoreMaterial> = mutex.withLock {
        requireRuntime()
        ChurVault.keystoreMaterial(runtime)
    }

    suspend fun unlockWithKeystoreRoot(rootSecret: ByteArray) = mutex.withLock {
        requireRuntime()
        try {
            openSession { ChurVault.unlockWithKeystoreRoot(runtime, rootSecret) }
        } finally {
            rootSecret.fill(0)
        }
    }

    suspend fun removeSlot(slotId: ByteArray) = withSession { session ->
        val family = ChurVault.slots(session)
            .firstOrNull { it.slotId.contentEquals(slotId) }
            ?.slotType
        val identifier = if (family == 2 || family == 3) {
            ChurVault.platformSlotIdentifier(session, slotId)
        } else {
            null
        }
        removeSlotInSession(session, slotId, identifier)
    }

    private fun removeSlotInSession(session: SessionHandle, slotId: ByteArray, identifier: ByteArray?) {
        var removalFailure: Throwable? = null
        try {
            ChurVault.removeSlot(session, slotId)
        } catch (failure: Throwable) {
            removalFailure = failure
        }
        val stillPresent = ChurVault.slots(session).any { it.slotId.contentEquals(slotId) }
        if (!stillPresent && identifier != null) {
            try {
                deletePlatformSlot(identifier)
            } catch (cleanup: Throwable) {
                removalFailure?.let(cleanup::addSuppressed)
                throw cleanup
            }
        }
        removalFailure?.let { throw it }
        check(!stillPresent) { "the vault did not remove the slot" }
    }

    private fun deletePlatformSlot(identifier: ByteArray) {
        try {
            destroyPlatformSlot(identifier)
        } catch (failure: DeviceSlotException) {
            throw ChurFailure(failure.status, "platform slot cleanup")
        }
    }

    suspend fun changePassword(password: ByteArray) =
        withSession { ChurVault.changePassword(it, password) }

    suspend fun putDerived(
        objectId: ByteArray,
        kind: StreamKind,
        width: Int,
        height: Int,
        bytes: ByteArray,
        expectedGeneration: Long? = null,
    ) = withSession(expectedGeneration) { ChurVault.putDerived(it, objectId, kind, width, height, bytes) }

    suspend fun readDerived(objectId: ByteArray, kind: StreamKind, expectedGeneration: Long? = null): ByteArray =
        withSession(expectedGeneration) { ChurVault.readDerived(it, objectId, kind) }

    suspend fun playbackPosition(objectId: ByteArray, expectedGeneration: Long): Long =
        withSession(expectedGeneration) { ChurVault.playbackPosition(it, objectId) }

    suspend fun savePlaybackPosition(objectId: ByteArray, positionMs: Long, durationMs: Long, expectedGeneration: Long) =
        withSession(expectedGeneration) { ChurVault.savePlaybackPosition(it, objectId, positionMs, durationMs) }

    suspend fun readRange(objectId: ByteArray, offset: Long, length: Int): ByteArray =
        withSession { current ->
            val reader = ChurVault.openReader(current, objectId, StreamKind.ORIGINAL)
            try {
                ChurVault.readRange(reader, offset, length)
            } finally {
                runCatching { ChurVault.closeReader(reader) }
            }
        }

    suspend fun leaseReader(objectId: ByteArray, kind: StreamKind = StreamKind.ORIGINAL, expectedGeneration: Long? = null): ReaderHandle =
        withSession(expectedGeneration) { current -> ChurVault.openReader(current, objectId, kind) }

    fun readerContentInfo(reader: ReaderHandle): ContentInfo = ChurVault.readerContentInfo(reader)

    fun readLeased(reader: ReaderHandle, offset: Long, length: Int): ByteArray =
        ChurVault.readRange(reader, offset, length)

    fun readLeasedInto(reader: ReaderHandle, destination: ChurBuffer, sourceOffset: Long = 0) =
        ChurVault.readInto(reader, destination, sourceOffset)

    fun releaseReader(reader: ReaderHandle) {
        runCatching { ChurVault.closeReader(reader) }
    }

    suspend fun beginImport(sourceFd: Int, request: ImportRequest, expectedGeneration: Long? = null): OperationHandle =
        withSession(expectedGeneration) { ChurVault.beginImport(it, sourceFd, request) }

    suspend fun beginExport(objectId: ByteArray, destinationFd: Int): OperationHandle =
        withSession { ChurVault.beginExport(it, objectId, destinationFd) }

    suspend fun beginReencryption(): OperationHandle = withSession { ChurVault.beginReencryption(it) }

    suspend fun reencryptionCounts(): dev.po4yka.chur.ffi.ReencryptionCounts =
        withSession { ChurVault.reencryptionCounts(it) }

    suspend fun beginIntegrityScan(objectId: ByteArray?): OperationHandle =
        withSession { ChurVault.beginIntegrityScan(it, objectId) }

    suspend fun beginBackup(destinationFd: Int): OperationHandle =
        withSession { ChurVault.beginBackup(it, destinationFd) }

    suspend fun beginRestore(sourceFd: Int, password: ByteArray): OperationHandle = mutex.withLock {
        requireRuntime()
        ChurVault.beginRestore(runtime, sourceFd, password)
    }

    suspend fun beginExternalArchive(
        files: List<ExternalArchiveFile>,
        password: ByteArray,
        destinationFd: Int,
        maxOutputBytes: Long = Long.MAX_VALUE,
    ): OperationHandle = mutex.withLock {
        requireRuntime()
        ChurVault.beginExternalArchive(runtime, files, password, destinationFd, maxOutputBytes)
    }

    fun poll(operation: OperationHandle, noteActivity: Boolean = true): OperationProgress {
        val progress = ChurVault.poll(operation)
        if (noteActivity && !progress.terminal && mutex.tryLock()) {
            try {
                if (session != SessionHandle.None) touch()
            } finally {
                mutex.unlock()
            }
        }
        return progress
    }

    suspend fun noteActivity() = withVisit {
        if (session != SessionHandle.None) touch()
    }

    fun cancel(operation: OperationHandle) = ChurVault.cancel(operation)

    fun closeOperation(operation: OperationHandle) = ChurVault.closeOperation(operation)

    suspend fun stageSyncRecord(
        vaultId: ByteArray,
        kind: SyncRecordKind,
        stagedAtMs: Long,
        record: ByteArray,
    ) = withVisit {
        requireRuntime()
        ChurVault.stageSync(runtime, vaultId, kind, stagedAtMs, record)
    }

    suspend fun processSync(): SyncProcessReport? = withVisit {
        if (session == SessionHandle.None) null else ChurVault.processSync(session, clock())
    }

    suspend fun syncHeads(): List<dev.po4yka.chur.ffi.SyncDeviceHead>? = withVisit {
        if (session == SessionHandle.None) null else ChurVault.syncHeads(session)
    }

    suspend fun ownSyncCollections(): List<ByteArray>? = withVisit {
        if (session == SessionHandle.None) null else ChurVault.ownSyncCollections(session)
    }

    suspend fun ownSyncOperations(after: ULong): List<dev.po4yka.chur.ffi.OwnSyncOperation>? = withVisit {
        if (session == SessionHandle.None) null else ChurVault.ownSyncOperations(session, after)
    }

    suspend fun ownSyncPlan(collectionId: ByteArray): SharedReceivePlan? = withVisit {
        if (session == SessionHandle.None) null else ChurVault.ownSyncPlan(session, collectionId)
    }

    suspend fun ownSyncAuthor(source: SharedSourceObject): SharedSourceObject? = withVisit {
        if (session == SessionHandle.None) null else ChurVault.ownSyncAuthor(session, source)
    }

    suspend fun peerCall(input: ByteArray): ByteArray {
        val handle = withSession { it }
        val output = ChurVault.peerCall(handle, input)
        try {
            return withSession {
                if (it != handle) throw ChurFailure(ChurStatus.VAULT_LOCKED, "peer session ended")
                output
            }
        } catch (failure: Throwable) {
            output.fill(0)
            throw failure
        }
    }

    suspend fun prepareDevicePairing(): dev.po4yka.chur.ffi.DevicePairingRequest? = withVisit {
        if (session == SessionHandle.None) null else ChurVault.prepareDevicePairing(session)
    }

    suspend fun inspectDevicePairing(request: ByteArray): dev.po4yka.chur.ffi.DevicePairingPreview? = withVisit {
        if (session == SessionHandle.None) null else ChurVault.inspectDevicePairing(session, request)
    }

    suspend fun approveDevicePairing(request: ByteArray, nowMs: Long): dev.po4yka.chur.ffi.PreparedDevicePairing? = withVisit {
        if (session == SessionHandle.None) null else ChurVault.approveDevicePairing(session, request, nowMs)
    }

    suspend fun startDevicePairing(approval: ByteArray): dev.po4yka.chur.ffi.DevicePairingCredentials? = withVisit {
        if (session == SessionHandle.None) null else ChurVault.startDevicePairing(session, approval)
    }

    suspend fun finishDevicePairing(nowMs: Long): ByteArray? = withVisit {
        if (session == SessionHandle.None) null else ChurVault.finishDevicePairing(session, nowMs)
    }

    suspend fun currentDeviceCheckpoint(nowMs: Long): ByteArray? = withVisit {
        if (session == SessionHandle.None) null else ChurVault.currentDeviceCheckpoint(session, nowMs)
    }


    suspend fun pairedDevices(): List<dev.po4yka.chur.ffi.PairedDevice>? = withVisit {
        if (session == SessionHandle.None) null else ChurVault.pairedDevices(session)
    }

    suspend fun prepareDeviceRevocation(deviceId: ByteArray, nowMs: Long): dev.po4yka.chur.ffi.PreparedDeviceRevocation? = withVisit {
        if (session == SessionHandle.None) null else ChurVault.prepareDeviceRevocation(session, deviceId, nowMs)
    }


    suspend fun syncForkState(): SyncForkState? = withVisit {
        if (session == SessionHandle.None) null else ChurVault.syncForkState(session)
    }

    suspend fun acknowledgeSyncForks(): Boolean = withVisit {
        if (session == SessionHandle.None) {
            false
        } else {
            ChurVault.acknowledgeSyncForks(session)
            true
        }
    }

    suspend fun syncIdentity(): SharingIdentity? = withVisit {
        if (session == SessionHandle.None) null else ChurVault.sharingIdentity(session)
    }

    suspend fun sharingOverview(): SharingOverview = withVisit {
        require(session != SessionHandle.None) { "the vault is locked" }
        ChurVault.sharingOverview(session)
    }

    suspend fun inspectEnrollment(enrollment: ByteArray): SharingRecipient =
        ChurVault.inspectEnrollment(enrollment)

    suspend fun prepareShare(
        collectionId: ByteArray,
        enrollment: ByteArray,
        permission: SharingPermission,
    ): PreparedShare = withVisit {
        require(session != SessionHandle.None) { "the vault is locked" }
        ChurVault.prepareShare(session, collectionId, enrollment, permission, true)
    }

    suspend fun revokeShare(
        collectionId: ByteArray,
        recipientVaultId: ByteArray,
        recipientDeviceId: ByteArray,
    ): PreparedShareRevocation = withVisit {
        require(session != SessionHandle.None) { "the vault is locked" }
        ChurVault.revokeShare(session, collectionId, recipientVaultId, recipientDeviceId, clock())
    }

    suspend fun acceptSharePackage(packageBytes: ByteArray): Boolean = withVisit {
        if (session == SessionHandle.None) false else {
            ChurVault.acceptSharePackage(session, packageBytes)
            true
        }
    }

    suspend fun objectKeyRequest(collectionId: ByteArray, objectId: ByteArray): ByteArray? = withVisit {
        require(session != SessionHandle.None) { "the vault is locked" }
        ChurVault.objectKeyRequest(session, collectionId, objectId)
    }

    suspend fun objectKeyAccept(packageBytes: ByteArray, grant: ByteArray): Boolean = withVisit {
        if (session == SessionHandle.None) false else {
            ChurVault.objectKeyAccept(session, packageBytes, grant)
            true
        }
    }

    suspend fun outboundCollectionOperations(after: ULong): List<dev.po4yka.chur.ffi.CollectionOutbound>? = withVisit {
        if (session == SessionHandle.None) null else ChurVault.outboundCollectionOperations(session, after)
    }

    suspend fun receiveSharedOperations(
        packageBytes: ByteArray,
        operations: List<ByteArray>,
    ): SharedReceivePlan? = withVisit {
        if (session == SessionHandle.None) null else ChurVault.receiveSharedOperations(session, packageBytes, operations)
    }

    suspend fun sourceCollectionId(): ByteArray? = withVisit {
        if (session == SessionHandle.None) null else ChurVault.sharingOverview(session)
            .takeIf { it.members.isNotEmpty() }?.collectionId
    }

    suspend fun sourcePage(collectionId: ByteArray, afterObjectId: ByteArray): List<SharedSourceObject>? = withVisit {
        if (session == SessionHandle.None) null else ChurVault.sharedSourcePage(session, collectionId, afterObjectId)
    }

    suspend fun sourceAuthor(source: SharedSourceObject): SharedSourceObject? = withVisit {
        if (session == SessionHandle.None) null else ChurVault.sharedSourceAuthor(session, source)
    }

    suspend fun sharedDownloadOffset(collectionId: ByteArray, objectId: ByteArray): ULong? = withVisit {
        if (session == SessionHandle.None) null else ChurVault.sharedDownloadOffset(session, collectionId, objectId)
    }

    suspend fun appendSharedDownload(
        collectionId: ByteArray,
        objectId: ByteArray,
        offset: ULong,
        bytes: ByteArray,
    ): Boolean = withVisit {
        if (session == SessionHandle.None) false else {
            ChurVault.appendSharedDownload(session, collectionId, objectId, offset, bytes)
            true
        }
    }

    suspend fun finishSharedDownload(
        collectionId: ByteArray,
        objectId: ByteArray,
        nowMs: Long,
    ): Boolean = withVisit {
        if (session == SessionHandle.None) false else {
            ChurVault.finishSharedDownload(session, collectionId, objectId, nowMs)
            true
        }
    }

    private fun requireRuntime() {
        if (runtime == RuntimeHandle.None) {
            throw ChurFailure(ChurStatus.INTERNAL_FAILURE, "the runtime is not open")
        }
    }

    private inline fun openSession(open: () -> SessionHandle) {
        closeForReplacement()
        abandonCreation()
        try {
            session = open()
            generation += 1
            touch()
            _state.value = VaultState.Unlocked(generation)
        } catch (failure: ChurFailure) {
            _state.value = VaultState.Locked(failure.status)
            throw failure
        }
    }

    private fun touch() {
        lastUsedMs = clock()
    }

    private fun activate(pending: CreationHandle) {
        closeForReplacement()
        session = ChurVault.activateCreation(pending)
        generation += 1
        touch()
        _state.value = VaultState.Unlocked(generation)
    }

    private fun closeForReplacement() {
        val failure = endSession(LockReason.USER) ?: return
        _state.value = VaultState.Locked(failure)
        throw ChurFailure(failure, "the previous session did not close cleanly")
    }

    private fun endSession(reason: LockReason): ChurStatus? {
        var failure: ChurStatus? = null
        fun finish(action: () -> Unit) {
            try {
                action()
            } catch (error: ChurFailure) {
                if (failure == null) failure = error.status
            }
        }
        if (session != SessionHandle.None) {
            val initialReason = if (panicGeneration.value == generation) LockReason.PANIC else reason
            finish { ChurVault.lock(session, initialReason) }
            if (initialReason != LockReason.PANIC && panicGeneration.value == generation) {
                finish { ChurVault.lock(session, LockReason.PANIC) }
            }
            panicGeneration.compareAndSet(generation, null)
            finish { ChurVault.closeSession(session) }
            session = SessionHandle.None
        }
        recoveryStaged = false
        return failure
    }

    private fun abandonCreation(): Boolean {
        if (creation == CreationHandle.None) return false
        runCatching { ChurVault.abandonCreation(creation) }
        creation = CreationHandle.None
        return true
    }

    private fun closedState(failure: ChurStatus? = null): VaultState {
        val present = runCatching { ChurVault.vaultPresent(runtime) }.getOrDefault(true)
        return if (present) VaultState.Locked(failure) else VaultState.NoVault
    }

    private class Visit(val owner: VaultRepository, val generation: Long?) : AbstractCoroutineContextElement(Visit) {
        companion object Key : CoroutineContext.Key<Visit>
    }

    fun sessionContext(): CoroutineContext = Visit(this, currentGeneration())

    private fun currentGeneration() = (_state.value as? VaultState.Unlocked)?.generation

    private suspend inline fun <T> withVisit(body: () -> T): T {
        val visit = currentCoroutineContext()[Visit]
        val expected = if (visit == null) currentGeneration() else visit.generation
        return mutex.withLock {
            if ((visit != null && visit.owner !== this) || currentGeneration() != expected) {
                throw ChurFailure(ChurStatus.VAULT_LOCKED, "the authorized session ended")
            }
            body()
        }
    }

    private suspend inline fun <T> withSession(expectedGeneration: Long? = null, body: (SessionHandle) -> T): T = withVisit {
        if (session == SessionHandle.None || currentGeneration() == null || (expectedGeneration != null && generation != expectedGeneration)) {
            throw ChurFailure(ChurStatus.VAULT_LOCKED, "no session is open")
        }
        body(session)
    }
}
