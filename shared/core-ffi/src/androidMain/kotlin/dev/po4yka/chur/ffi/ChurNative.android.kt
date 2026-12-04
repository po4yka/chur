package dev.po4yka.chur.ffi

internal actual object ChurNative {
    actual fun abiVersionMajor(): Int = ChurJni.abiVersionMajor()

    actual fun abiVersionMinor(): Int = ChurJni.abiVersionMinor()

    actual fun capabilities(): Long = ChurJni.capabilities()

    actual fun objectFormatMin(): Int = ChurJni.objectFormatMin()

    actual fun objectFormatMax(): Int = ChurJni.objectFormatMax()

    actual fun keySlotFormatMin(): Int = ChurJni.keySlotFormatMin()

    actual fun keySlotFormatMax(): Int = ChurJni.keySlotFormatMax()

    actual fun buildFlavor(): Int = ChurJni.buildFlavor()

    actual fun statusIsKnown(value: Int): Boolean = ChurJni.statusIsKnown(value)

    actual fun runtimeOpen(
        root: String,
        outRuntime: LongArray,
    ): Int = ChurJni.runtimeOpen(root, outRuntime)

    actual fun runtimeClose(runtime: Long): Int = ChurJni.runtimeClose(runtime)

    actual fun vaultPresent(
        runtime: Long,
        outPresent: ByteArray,
    ): Int = ChurJni.vaultPresent(runtime, outPresent)

    actual fun vaultCreateBegin(
        runtime: Long,
        password: ByteArray,
        memoryKib: Int,
        iterations: Int,
        parallelism: Int,
        outCreation: LongArray,
    ): Int = ChurJni.vaultCreateBegin(runtime, password, memoryKib, iterations, parallelism, outCreation)

    actual fun vaultCreationAddRecoverySlot(
        creation: Long,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int = ChurJni.vaultCreationAddRecoverySlot(creation, destination.buffer, outWritten)

    actual fun vaultCreationActivate(
        creation: Long,
        outSession: LongArray,
    ): Int = ChurJni.vaultCreationActivate(creation, outSession)

    actual fun vaultCreationAbandon(creation: Long): Int = ChurJni.vaultCreationAbandon(creation)

    actual fun vaultUnlock(
        runtime: Long,
        factor: Int,
        secret: ByteArray,
        outSession: LongArray,
    ): Int = ChurJni.vaultUnlock(runtime, factor, secret, outSession)

    actual fun vaultLock(
        session: Long,
        reason: Int,
    ): Int = ChurJni.vaultLock(session, reason)

    actual fun sessionClose(session: Long): Int = ChurJni.sessionClose(session)

    actual fun sharingIdentity(
        session: Long,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int = ChurJni.sharingIdentity(session, destination.buffer, outWritten)

    actual fun sharingOverview(
        session: Long,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int = ChurJni.sharingOverview(session, destination.buffer, outWritten)

    actual fun sharingInspectEnrollment(
        enrollment: ByteArray,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int = ChurJni.sharingInspectEnrollment(enrollment, destination.buffer, outWritten)

    actual fun sharingPrepare(
        session: Long,
        collectionId: ByteArray,
        recipientEnrollment: ByteArray,
        permissions: Int,
        fingerprintVerified: Boolean,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int =
        ChurJni.sharingPrepare(session, collectionId, recipientEnrollment, permissions, fingerprintVerified, destination.buffer, outWritten)

    actual fun sharingPrepareDevice(
        session: Long,
        collectionId: ByteArray,
        recipientEvidence: ChurBuffer,
        recipientEvidenceLength: Int,
        recipientDeviceId: ByteArray,
        permissions: Int,
        fingerprintVerified: Boolean,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int =
        ChurJni.sharingPrepareDevice(
            session,
            collectionId,
            recipientEvidence.buffer,
            recipientEvidenceLength,
            recipientDeviceId,
            permissions,
            fingerprintVerified,
            destination.buffer,
            outWritten,
        )

    actual fun sharingAccept(
        session: Long,
        bundle: ChurBuffer,
        length: Int,
    ): Int = ChurJni.sharingAccept(session, bundle.buffer, length)

    actual fun sharingPublication(
        session: Long,
        collectionId: ByteArray,
        afterObjectId: ByteArray,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int = ChurJni.sharingPublication(session, collectionId, afterObjectId, destination.buffer, outWritten)

    actual fun sharingAuthor(
        session: Long,
        collectionId: ByteArray,
        objectId: ByteArray,
        storeId: ByteArray,
        expectedLength: Long,
        expectedSha256: ByteArray,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int = ChurJni.sharingAuthor(
        session, collectionId, objectId, storeId, expectedLength, expectedSha256,
        destination.buffer, outWritten,
    )

    actual fun objectKeyRequest(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int =
        ChurJni.objectKeyRequest(session, input.buffer, length, destination.buffer, outWritten)

    actual fun objectKeyAccept(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int =
        ChurJni.objectKeyAccept(session, input.buffer, length, destination.buffer, outWritten)

    actual fun sharingOutbound(session: Long, afterCursor: Long, destination: ChurBuffer, outWritten: IntArray): Int =
        ChurJni.sharingOutbound(session, afterCursor, destination.buffer, outWritten)

    actual fun sharingReceive(
        session: Long,
        bundle: ChurBuffer,
        bundleLength: Int,
        operations: ChurBuffer,
        operationsLength: Int,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int = ChurJni.sharingReceive(
        session, bundle.buffer, bundleLength, operations.buffer, operationsLength,
        destination.buffer, outWritten,
    )

    actual fun sharingDownloadOffset(
        session: Long,
        collectionId: ByteArray,
        objectId: ByteArray,
        outOffset: LongArray,
    ): Int = ChurJni.sharingDownloadOffset(session, collectionId, objectId, outOffset)

    actual fun sharingDownloadAppend(
        session: Long,
        collectionId: ByteArray,
        objectId: ByteArray,
        offset: Long,
        bytes: ChurBuffer,
        length: Int,
    ): Int = ChurJni.sharingDownloadAppend(
        session, collectionId, objectId, offset, bytes.buffer, length,
    )

    actual fun sharingDownloadFinish(
        session: Long,
        collectionId: ByteArray,
        objectId: ByteArray,
        nowMs: Long,
    ): Int = ChurJni.sharingDownloadFinish(session, collectionId, objectId, nowMs)

    actual fun sharingRevoke(
        session: Long,
        collectionId: ByteArray,
        recipientVaultId: ByteArray,
        recipientDeviceId: ByteArray,
        acceptedAtMs: Long,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int = ChurJni.sharingRevoke(session, collectionId, recipientVaultId, recipientDeviceId, acceptedAtMs, destination.buffer, outWritten)

    actual fun syncStage(
        runtime: Long,
        vaultId: ByteArray,
        kind: Int,
        stagedAtMs: Long,
        record: ChurBuffer,
        length: Int,
    ): Int = ChurJni.syncStage(runtime, vaultId, kind, stagedAtMs, record.buffer, length)

    actual fun syncProcess(
        session: Long,
        nowMs: Long,
        outCounts: LongArray,
        outStatus: IntArray,
    ): Int = ChurJni.syncProcess(session, nowMs, outCounts, outStatus)

    actual fun devicePairingPrepare(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int =
        ChurJni.devicePairingPrepare(session, input.buffer, length, destination.buffer, outWritten)

    actual fun devicePairingInspect(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int =
        ChurJni.devicePairingInspect(session, input.buffer, length, destination.buffer, outWritten)

    actual fun devicePairingApprove(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int =
        ChurJni.devicePairingApprove(session, input.buffer, length, destination.buffer, outWritten)

    actual fun devicePairingStart(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int =
        ChurJni.devicePairingStart(session, input.buffer, length, destination.buffer, outWritten)

    actual fun devicePairingFinish(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int =
        ChurJni.devicePairingFinish(session, input.buffer, length, destination.buffer, outWritten)

    actual fun devicePairingCheckpoint(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int =
        ChurJni.devicePairingCheckpoint(session, input.buffer, length, destination.buffer, outWritten)

    actual fun devicePairingOverview(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int =
        ChurJni.devicePairingOverview(session, input.buffer, length, destination.buffer, outWritten)

    actual fun devicePairingRevoke(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int =
        ChurJni.devicePairingRevoke(session, input.buffer, length, destination.buffer, outWritten)

    actual fun ownSyncCollections(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int =
        ChurJni.ownSyncCollections(session, input.buffer, length, destination.buffer, outWritten)

    actual fun peerCall(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int =
        ChurJni.peerCall(session, input.buffer, length, destination.buffer, outWritten)

    actual fun ownSyncOperations(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int =
        ChurJni.ownSyncOperations(session, input.buffer, length, destination.buffer, outWritten)

    actual fun ownSyncPlan(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int =
        ChurJni.ownSyncPlan(session, input.buffer, length, destination.buffer, outWritten)

    actual fun ownSyncAuthor(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int =
        ChurJni.ownSyncAuthor(session, input.buffer, length, destination.buffer, outWritten)

    actual fun syncHeads(session: Long, destination: ChurBuffer, outWritten: IntArray): Int =
        ChurJni.syncHeads(session, destination.buffer, outWritten)

    actual fun syncForkState(
        session: Long,
        outCounts: LongArray,
    ): Int = ChurJni.syncForkState(session, outCounts)

    actual fun syncForkAcknowledge(session: Long): Int = ChurJni.syncForkAcknowledge(session)

    actual fun catalogQuery(
        session: Long,
        scope: Int,
        sort: Int,
        kinds: Int,
        limit: Int,
        scopeId: ByteArray,
        cursor: ByteArray?,
        terms: ByteArray?,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int = ChurJni.catalogQuery(session, scope, sort, kinds, limit, scopeId, cursor, terms, destination.buffer, outWritten)

    actual fun importBegin(
        session: Long,
        sourceFd: Int,
        seekable: Boolean,
        mediaClass: Int,
        width: Int,
        height: Int,
        durationMs: Long,
        knownLength: Long,
        captureTimeMs: Long,
        contentType: String,
        originalFilename: String?,
        requestedObjectId: ByteArray?,
        outImport: LongArray,
    ): Int =
        ChurJni.importBegin(
            session,
            sourceFd,
            seekable,
            mediaClass,
            width,
            height,
            durationMs,
            knownLength,
            captureTimeMs,
            contentType,
            originalFilename,
            requestedObjectId,
            outImport,
        )

    actual fun exportBegin(
        session: Long,
        objectId: ByteArray,
        destinationFd: Int,
        outExport: LongArray,
    ): Int = ChurJni.exportBegin(session, objectId, destinationFd, outExport)

    actual fun backupCreate(
        session: Long,
        destinationFd: Int,
        outOperation: LongArray,
    ): Int = ChurJni.backupCreate(session, destinationFd, outOperation)

    actual fun backupRestore(
        runtime: Long,
        sourceFd: Int,
        password: ByteArray,
        outOperation: LongArray,
    ): Int = ChurJni.backupRestore(runtime, sourceFd, password, outOperation)

    actual fun integrityScanBegin(
        session: Long,
        objectId: ByteArray?,
        outScan: LongArray,
    ): Int = ChurJni.integrityScanBegin(session, objectId, outScan)

    actual fun reencryptionBegin(
        session: Long,
        outOperation: LongArray,
    ): Int = ChurJni.reencryptionBegin(session, outOperation)

    actual fun reencryptionCounts(
        session: Long,
        outCounts: LongArray,
    ): Int = ChurJni.reencryptionCounts(session, outCounts)

    actual fun operationPoll(
        operation: Long,
        outCounts: LongArray,
        outStates: IntArray,
        outObjectId: ByteArray,
    ): Int = ChurJni.operationPoll(operation, outCounts, outStates, outObjectId)

    actual fun operationCancel(operation: Long): Int = ChurJni.operationCancel(operation)

    actual fun operationClose(operation: Long): Int = ChurJni.operationClose(operation)

    actual fun playbackPosition(session: Long, objectId: ByteArray, outPosition: LongArray): Int =
        ChurJni.playbackPositionGet(session, objectId, outPosition)

    actual fun savePlaybackPosition(session: Long, objectId: ByteArray, positionMs: Long, durationMs: Long): Int =
        ChurJni.playbackPositionPut(session, objectId, positionMs, durationMs)

    actual fun objectReaderOpen(
        session: Long,
        objectId: ByteArray,
        streamKind: Int,
        outReader: LongArray,
    ): Int = ChurJni.objectReaderOpen(session, objectId, streamKind, outReader)

    actual fun objectReaderSize(
        reader: Long,
        outSize: LongArray,
    ): Int = ChurJni.objectReaderSize(reader, outSize)

    actual fun objectReaderContentInfo(
        reader: Long,
        outNumbers: LongArray,
        outContentType: ByteArray,
    ): Int = ChurJni.objectReaderContentInfo(reader, outNumbers, outContentType)

    actual fun objectReaderReadAt(
        reader: Long,
        offset: Long,
        destination: ChurBuffer,
        destinationOffset: Int,
        outWritten: IntArray,
    ): Int {
        val window = destination.buffer.duplicate().apply { position(destinationOffset) }.slice()
        return ChurJni.objectReaderReadAt(reader, offset, window, outWritten)
    }

    actual fun objectReaderVerifyComplete(
        reader: Long,
        outState: IntArray,
    ): Int = ChurJni.objectReaderVerifyComplete(reader, outState)

    actual fun objectReaderClose(reader: Long): Int = ChurJni.objectReaderClose(reader)

    actual fun vaultAddRecoverySlot(
        session: Long,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int = ChurJni.vaultAddRecoverySlot(session, destination.buffer, outWritten)

    actual fun vaultRecoveryBegin(
        session: Long,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int = ChurJni.vaultRecoveryBegin(session, destination.buffer, outWritten)

    actual fun vaultRecoveryCommit(session: Long): Int = ChurJni.vaultRecoveryCommit(session)

    actual fun vaultAddDeviceSlot(
        session: Long,
        itemId: ByteArray,
        outSecret: ByteArray,
    ): Int = ChurJni.vaultAddDeviceSlot(session, itemId, outSecret)

    actual fun vaultRemoveSlot(
        session: Long,
        slotId: ByteArray,
    ): Int = ChurJni.vaultRemoveSlot(session, slotId)

    actual fun vaultChangePassword(
        session: Long,
        password: ByteArray,
    ): Int = ChurJni.vaultChangePassword(session, password)

    actual fun vaultSlots(
        session: Long,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int = ChurJni.vaultSlots(session, destination.buffer, outWritten)

    actual fun vaultPlatformSlotIdentifier(
        session: Long,
        slotId: ByteArray,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int = ChurJni.vaultPlatformSlotIdentifier(session, slotId, destination.buffer, outWritten)

    actual fun vaultKeystoreBegin(
        session: Long,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int = ChurJni.vaultKeystoreBegin(session, destination.buffer, outWritten)

    actual fun vaultKeystoreCommit(
        session: Long,
        gcmNonce: ByteArray,
        wrappedRootSecret: ByteArray,
    ): Int = ChurJni.vaultKeystoreCommit(session, gcmNonce, wrappedRootSecret)

    actual fun vaultKeystoreMaterial(
        runtime: Long,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int = ChurJni.vaultKeystoreMaterial(runtime, destination.buffer, outWritten)

    actual fun objectSetFavorite(
        session: Long,
        objectId: ByteArray,
        favorite: Boolean,
    ): Int = ChurJni.objectSetFavorite(session, objectId, favorite)

    actual fun favoritesSet(session: Long, objectIds: ByteArray, favorite: Boolean): Int =
        ChurJni.favoritesSet(session, objectIds, favorite)

    actual fun objectDelete(
        session: Long,
        objectId: ByteArray,
    ): Int = ChurJni.objectDelete(session, objectId)

    actual fun trashSet(session: Long, objectIds: ByteArray, restore: Boolean): Int =
        ChurJni.trashSet(session, objectIds, restore)

    actual fun corruptEmpty(session: Long): Int = ChurJni.corruptEmpty(session)

    actual fun trashEmpty(session: Long): Int = ChurJni.trashEmpty(session)

    actual fun trashRestoreAll(session: Long): Int = ChurJni.trashRestoreAll(session)

    actual fun objectMetadata(
        session: Long,
        objectId: ByteArray,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int = ChurJni.objectMetadata(session, objectId, destination.buffer, outWritten)

    actual fun albumCreate(
        session: Long,
        name: String,
        requestedId: ByteArray?,
        outAlbumId: ByteArray,
    ): Int = ChurJni.albumCreate(session, name, requestedId, outAlbumId)

    actual fun albumRename(session: Long, albumId: ByteArray, name: String): Int =
        ChurJni.albumRename(session, albumId, name)

    actual fun albumDelete(session: Long, albumId: ByteArray): Int =
        ChurJni.albumDelete(session, albumId)

    actual fun albumMove(session: Long, albumId: ByteArray, parentId: ByteArray, beforeId: ByteArray): Int =
        ChurJni.albumMove(session, albumId, parentId, beforeId)

    actual fun albumMoveMember(session: Long, albumId: ByteArray, objectId: ByteArray, beforeId: ByteArray): Int =
        ChurJni.albumMoveMember(session, albumId, objectId, beforeId)

    actual fun albumSetMembership(
        session: Long,
        albumId: ByteArray,
        objectId: ByteArray,
        member: Boolean,
    ): Int = ChurJni.albumSetMembership(session, albumId, objectId, member)

    actual fun albumRemoveObjects(session: Long, albumId: ByteArray, objectIds: ByteArray): Int =
        ChurJni.albumRemoveObjects(session, albumId, objectIds)

    actual fun albumPlaceObjects(
        session: Long,
        targetId: ByteArray,
        name: String,
        parentId: ByteArray,
        sourceId: ByteArray,
        objectIds: ByteArray,
        moveMembers: Boolean,
        outAlbumId: ByteArray,
    ): Int = ChurJni.albumPlaceObjects(
        session, targetId, name, parentId, sourceId, objectIds, moveMembers, outAlbumId,
    )

    actual fun albumList(
        session: Long,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int = ChurJni.albumList(session, destination.buffer, outWritten)

    actual fun tagCreate(
        session: Long,
        name: String,
        outTagId: ByteArray,
    ): Int = ChurJni.tagCreate(session, name, outTagId)

    actual fun tagList(
        session: Long,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int = ChurJni.tagList(session, destination.buffer, outWritten)

    actual fun objectSetTag(
        session: Long,
        tagId: ByteArray,
        objectId: ByteArray,
        tagged: Boolean,
    ): Int = ChurJni.objectSetTag(session, tagId, objectId, tagged)

    actual fun tagApplySelection(session: Long, tagId: ByteArray, name: String,
                                 objectIds: ByteArray, tagged: Boolean, outTagId: ByteArray): Int =
        ChurJni.tagApplySelection(session, tagId, name, objectIds, tagged, outTagId)

    actual fun tagRename(session: Long, tagId: ByteArray, name: String): Int =
        ChurJni.tagRename(session, tagId, name)

    actual fun tagDelete(session: Long, tagId: ByteArray): Int = ChurJni.tagDelete(session, tagId)

    actual fun derivedPut(
        session: Long,
        objectId: ByteArray,
        kind: Int,
        width: Int,
        height: Int,
        source: ChurBuffer,
        length: Int,
    ): Int = ChurJni.derivedPut(session, objectId, kind, width, height, source.buffer, length)

    actual fun derivedRead(
        session: Long,
        objectId: ByteArray,
        kind: Int,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int = ChurJni.derivedRead(session, objectId, kind, destination.buffer, outWritten)
    actual fun contentIndexCandidates(session: Long, request: ByteArray, destination: ChurBuffer, outWritten: IntArray): Int = ChurJni.contentIndexCandidates(session, request, destination.buffer, outWritten)
    actual fun contentIndexPut(session: Long, request: ByteArray, destination: ChurBuffer, outWritten: IntArray): Int = ChurJni.contentIndexPut(session, request, destination.buffer, outWritten)
    actual fun contentIndexClear(session: Long, request: ByteArray, destination: ChurBuffer, outWritten: IntArray): Int = ChurJni.contentIndexClear(session, request, destination.buffer, outWritten)
    actual fun privateNotesQuery(session: Long, request: ByteArray, destination: ChurBuffer, outWritten: IntArray): Int = ChurJni.privateNotesQuery(session, request, destination.buffer, outWritten)
    actual fun privateNoteGet(session: Long, request: ByteArray, destination: ChurBuffer, outWritten: IntArray): Int = ChurJni.privateNoteGet(session, request, destination.buffer, outWritten)
    actual fun privateNoteAttachments(session: Long, request: ByteArray, destination: ChurBuffer, outWritten: IntArray): Int = ChurJni.privateNoteAttachments(session, request, destination.buffer, outWritten)
    actual fun privateNoteSave(session: Long, request: ByteArray, destination: ChurBuffer, outWritten: IntArray): Int = ChurJni.privateNoteSave(session, request, destination.buffer, outWritten)
    actual fun privateNoteChange(session: Long, request: ByteArray, destination: ChurBuffer, outWritten: IntArray): Int = ChurJni.privateNoteChange(session, request, destination.buffer, outWritten)
    actual fun privateNoteExportBegin(session: Long, noteId: ByteArray, expectedRevision: Long, destinationFd: Int, outOperation: LongArray): Int = ChurJni.privateNoteExportBegin(session, noteId, expectedRevision, destinationFd, outOperation)
    actual fun privateNoteAttachmentExportBegin(session: Long, noteId: ByteArray, expectedRevision: Long, attachmentId: ByteArray, destinationFd: Int, outOperation: LongArray): Int = ChurJni.privateNoteAttachmentExportBegin(session, noteId, expectedRevision, attachmentId, destinationFd, outOperation)

    actual fun externalArchiveBegin(runtime: Long, request: ByteArray, sourceFds: IntArray, destinationFd: Int, outOperation: LongArray): Int = ChurJni.externalArchiveBegin(runtime, request, sourceFds, destinationFd, outOperation)
    actual fun selectiveExportBegin(session: Long, request: ByteArray, descriptor: Int, outOperation: LongArray): Int = ChurJni.selectiveExportBegin(session, request, descriptor, outOperation)
    actual fun selectiveImportBegin(session: Long, request: ByteArray, descriptor: Int, outOperation: LongArray): Int = ChurJni.selectiveImportBegin(session, request, descriptor, outOperation)

}
