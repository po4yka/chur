package dev.po4yka.chur.ffi

internal expect object ChurNative {
    fun abiVersionMajor(): Int

    fun abiVersionMinor(): Int

    fun capabilities(): Long

    fun objectFormatMin(): Int

    fun objectFormatMax(): Int

    fun keySlotFormatMin(): Int

    fun keySlotFormatMax(): Int

    fun buildFlavor(): Int

    fun statusIsKnown(value: Int): Boolean

    fun runtimeOpen(
        root: String,
        outRuntime: LongArray,
    ): Int

    fun runtimeClose(runtime: Long): Int

    fun vaultPresent(
        runtime: Long,
        outPresent: ByteArray,
    ): Int

    fun vaultCreateBegin(
        runtime: Long,
        password: ByteArray,
        memoryKib: Int,
        iterations: Int,
        parallelism: Int,
        outCreation: LongArray,
    ): Int

    fun vaultCreationAddRecoverySlot(
        creation: Long,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int

    fun vaultCreationActivate(
        creation: Long,
        outSession: LongArray,
    ): Int

    fun vaultCreationAbandon(creation: Long): Int

    fun vaultUnlock(
        runtime: Long,
        factor: Int,
        secret: ByteArray,
        outSession: LongArray,
    ): Int

    fun vaultLock(
        session: Long,
        reason: Int,
    ): Int

    fun sessionClose(session: Long): Int

    fun sharingIdentity(
        session: Long,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int

    fun sharingOverview(
        session: Long,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int

    fun sharingInspectEnrollment(
        enrollment: ByteArray,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int

    fun sharingPrepare(
        session: Long,
        collectionId: ByteArray,
        recipientEnrollment: ByteArray,
        permissions: Int,
        fingerprintVerified: Boolean,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int

    fun sharingPrepareDevice(
        session: Long,
        collectionId: ByteArray,
        recipientEvidence: ChurBuffer,
        recipientEvidenceLength: Int,
        recipientDeviceId: ByteArray,
        permissions: Int,
        fingerprintVerified: Boolean,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int

    fun sharingAccept(
        session: Long,
        bundle: ChurBuffer,
        length: Int,
    ): Int

    fun sharingPublication(
        session: Long,
        collectionId: ByteArray,
        afterObjectId: ByteArray,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int

    fun sharingAuthor(
        session: Long,
        collectionId: ByteArray,
        objectId: ByteArray,
        storeId: ByteArray,
        expectedLength: Long,
        expectedSha256: ByteArray,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int

    fun objectKeyRequest(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int

    fun objectKeyAccept(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int

    fun sharingOutbound(session: Long, afterCursor: Long, destination: ChurBuffer, outWritten: IntArray): Int

    fun sharingReceive(
        session: Long,
        bundle: ChurBuffer,
        bundleLength: Int,
        operations: ChurBuffer,
        operationsLength: Int,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int

    fun sharingDownloadOffset(
        session: Long,
        collectionId: ByteArray,
        objectId: ByteArray,
        outOffset: LongArray,
    ): Int

    fun sharingDownloadAppend(
        session: Long,
        collectionId: ByteArray,
        objectId: ByteArray,
        offset: Long,
        bytes: ChurBuffer,
        length: Int,
    ): Int

    fun sharingDownloadFinish(
        session: Long,
        collectionId: ByteArray,
        objectId: ByteArray,
        nowMs: Long,
    ): Int

    fun sharingRevoke(
        session: Long,
        collectionId: ByteArray,
        recipientVaultId: ByteArray,
        recipientDeviceId: ByteArray,
        acceptedAtMs: Long,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int

    fun syncStage(
        runtime: Long,
        vaultId: ByteArray,
        kind: Int,
        stagedAtMs: Long,
        record: ChurBuffer,
        length: Int,
    ): Int

    fun syncProcess(
        session: Long,
        nowMs: Long,
        outCounts: LongArray,
        outStatus: IntArray,
    ): Int

    fun devicePairingPrepare(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int

    fun devicePairingInspect(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int

    fun devicePairingApprove(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int

    fun devicePairingStart(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int

    fun devicePairingFinish(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int

    fun devicePairingCheckpoint(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int

    fun devicePairingOverview(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int

    fun devicePairingRevoke(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int

    fun ownSyncCollections(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int

    fun peerCall(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int

    fun ownSyncOperations(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int

    fun ownSyncPlan(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int

    fun ownSyncAuthor(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int

    fun syncHeads(session: Long, destination: ChurBuffer, outWritten: IntArray): Int

    fun syncForkState(
        session: Long,
        outCounts: LongArray,
    ): Int

    fun syncForkAcknowledge(session: Long): Int

    fun catalogQuery(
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
    ): Int

    fun importBegin(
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
    ): Int

    fun exportBegin(
        session: Long,
        objectId: ByteArray,
        destinationFd: Int,
        outExport: LongArray,
    ): Int

    fun backupCreate(
        session: Long,
        destinationFd: Int,
        outOperation: LongArray,
    ): Int

    fun backupRestore(
        runtime: Long,
        sourceFd: Int,
        password: ByteArray,
        outOperation: LongArray,
    ): Int

    fun integrityScanBegin(
        session: Long,
        objectId: ByteArray?,
        outScan: LongArray,
    ): Int

    fun reencryptionBegin(
        session: Long,
        outOperation: LongArray,
    ): Int

    fun reencryptionCounts(
        session: Long,
        outCounts: LongArray,
    ): Int

    fun operationPoll(
        operation: Long,
        outCounts: LongArray,
        outStates: IntArray,
        outObjectId: ByteArray,
    ): Int

    fun operationCancel(operation: Long): Int

    fun operationClose(operation: Long): Int

    fun objectReaderOpen(
        session: Long,
        objectId: ByteArray,
        streamKind: Int,
        outReader: LongArray,
    ): Int

    fun playbackPosition(session: Long, objectId: ByteArray, outPosition: LongArray): Int
    fun savePlaybackPosition(session: Long, objectId: ByteArray, positionMs: Long, durationMs: Long): Int

    fun objectReaderSize(
        reader: Long,
        outSize: LongArray,
    ): Int

    fun objectReaderContentInfo(
        reader: Long,
        outNumbers: LongArray,
        outContentType: ByteArray,
    ): Int

    fun objectReaderReadAt(
        reader: Long,
        offset: Long,
        destination: ChurBuffer,
        destinationOffset: Int,
        outWritten: IntArray,
    ): Int

    fun objectReaderVerifyComplete(
        reader: Long,
        outState: IntArray,
    ): Int

    fun objectReaderClose(reader: Long): Int

    fun vaultAddRecoverySlot(
        session: Long,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int

    fun vaultRecoveryBegin(
        session: Long,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int

    fun vaultRecoveryCommit(session: Long): Int

    fun vaultAddDeviceSlot(
        session: Long,
        itemId: ByteArray,
        outSecret: ByteArray,
    ): Int

    fun vaultRemoveSlot(
        session: Long,
        slotId: ByteArray,
    ): Int

    fun vaultChangePassword(
        session: Long,
        password: ByteArray,
    ): Int

    fun vaultSlots(
        session: Long,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int

    fun vaultPlatformSlotIdentifier(
        session: Long,
        slotId: ByteArray,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int

    fun vaultKeystoreBegin(
        session: Long,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int

    fun vaultKeystoreCommit(
        session: Long,
        gcmNonce: ByteArray,
        wrappedRootSecret: ByteArray,
    ): Int

    fun vaultKeystoreMaterial(
        runtime: Long,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int

    fun objectSetFavorite(
        session: Long,
        objectId: ByteArray,
        favorite: Boolean,
    ): Int

    fun favoritesSet(session: Long, objectIds: ByteArray, favorite: Boolean): Int

    fun objectDelete(
        session: Long,
        objectId: ByteArray,
    ): Int

    fun trashSet(session: Long, objectIds: ByteArray, restore: Boolean): Int

    fun corruptEmpty(session: Long): Int

    fun trashEmpty(session: Long): Int

    fun trashRestoreAll(session: Long): Int

    fun objectMetadata(
        session: Long,
        objectId: ByteArray,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int

    fun albumCreate(
        session: Long,
        name: String,
        requestedId: ByteArray?,
        outAlbumId: ByteArray,
    ): Int

    fun albumRename(session: Long, albumId: ByteArray, name: String): Int
    fun albumDelete(session: Long, albumId: ByteArray): Int
    fun albumMove(session: Long, albumId: ByteArray, parentId: ByteArray, beforeId: ByteArray): Int
    fun albumMoveMember(session: Long, albumId: ByteArray, objectId: ByteArray, beforeId: ByteArray): Int

    fun albumSetMembership(
        session: Long,
        albumId: ByteArray,
        objectId: ByteArray,
        member: Boolean,
    ): Int

    fun albumRemoveObjects(session: Long, albumId: ByteArray, objectIds: ByteArray): Int

    fun albumPlaceObjects(
        session: Long,
        targetId: ByteArray,
        name: String,
        parentId: ByteArray,
        sourceId: ByteArray,
        objectIds: ByteArray,
        moveMembers: Boolean,
        outAlbumId: ByteArray,
    ): Int

    fun albumList(
        session: Long,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int

    fun tagCreate(
        session: Long,
        name: String,
        outTagId: ByteArray,
    ): Int

    fun tagList(session: Long, destination: ChurBuffer, outWritten: IntArray): Int

    fun objectSetTag(
        session: Long,
        tagId: ByteArray,
        objectId: ByteArray,
        tagged: Boolean,
    ): Int

    fun tagApplySelection(session: Long, tagId: ByteArray, name: String,
                          objectIds: ByteArray, tagged: Boolean, outTagId: ByteArray): Int

    fun tagRename(session: Long, tagId: ByteArray, name: String): Int

    fun tagDelete(session: Long, tagId: ByteArray): Int

    fun derivedPut(
        session: Long,
        objectId: ByteArray,
        kind: Int,
        width: Int,
        height: Int,
        source: ChurBuffer,
        length: Int,
    ): Int

    fun derivedRead(
        session: Long,
        objectId: ByteArray,
        kind: Int,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int
    fun contentIndexCandidates(session: Long, request: ByteArray, destination: ChurBuffer, outWritten: IntArray): Int
    fun contentIndexPut(session: Long, request: ByteArray, destination: ChurBuffer, outWritten: IntArray): Int
    fun contentIndexClear(session: Long, request: ByteArray, destination: ChurBuffer, outWritten: IntArray): Int
    fun privateNotesQuery(session: Long, request: ByteArray, destination: ChurBuffer, outWritten: IntArray): Int
    fun privateNoteGet(session: Long, request: ByteArray, destination: ChurBuffer, outWritten: IntArray): Int
    fun privateNoteAttachments(session: Long, request: ByteArray, destination: ChurBuffer, outWritten: IntArray): Int
    fun privateNoteSave(session: Long, request: ByteArray, destination: ChurBuffer, outWritten: IntArray): Int
    fun privateNoteChange(session: Long, request: ByteArray, destination: ChurBuffer, outWritten: IntArray): Int
    fun privateNoteExportBegin(session: Long, noteId: ByteArray, expectedRevision: Long, destinationFd: Int, outOperation: LongArray): Int
    fun privateNoteAttachmentExportBegin(session: Long, noteId: ByteArray, expectedRevision: Long, attachmentId: ByteArray, destinationFd: Int, outOperation: LongArray): Int

    fun externalArchiveBegin(runtime: Long, request: ByteArray, sourceFds: IntArray, destinationFd: Int, outOperation: LongArray): Int
    fun selectiveExportBegin(session: Long, request: ByteArray, descriptor: Int, outOperation: LongArray): Int
    fun selectiveImportBegin(session: Long, request: ByteArray, descriptor: Int, outOperation: LongArray): Int

}
