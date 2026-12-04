package dev.po4yka.chur.ffi

import java.nio.ByteBuffer

internal object ChurJni {
    external fun playbackPositionGet(session: Long, objectId: ByteArray, outPosition: LongArray): Int
    external fun playbackPositionPut(session: Long, objectId: ByteArray, positionMs: Long, durationMs: Long): Int
    init {
        System.loadLibrary("chur_jni")
    }

    external fun jpegXlOpen(source: ByteBuffer, length: Int, outHandle: LongArray, outInfo: IntArray): Int

    external fun jpegXlOpenFd(descriptor: Int, outHandle: LongArray, outInfo: IntArray): Int

    external fun jpegXlRender(handle: Long, index: Int, maxEdge: Int, destination: ByteBuffer, outDuration: IntArray): Int

    external fun jpegXlClose(handle: Long): Int

    external fun abiVersionMajor(): Int

    external fun abiVersionMinor(): Int

    external fun capabilities(): Long

    external fun objectFormatMin(): Int

    external fun objectFormatMax(): Int

    external fun keySlotFormatMin(): Int

    external fun keySlotFormatMax(): Int

    external fun buildFlavor(): Int

    external fun statusIsKnown(value: Int): Boolean

    external fun runtimeOpen(
        root: String,
        outRuntime: LongArray,
    ): Int

    external fun runtimeClose(runtime: Long): Int

    external fun vaultPresent(
        runtime: Long,
        outPresent: ByteArray,
    ): Int

    external fun vaultCreateBegin(
        runtime: Long,
        password: ByteArray,
        memoryKib: Int,
        iterations: Int,
        parallelism: Int,
        outCreation: LongArray,
    ): Int

    external fun vaultCreationAddRecoverySlot(
        creation: Long,
        destination: ByteBuffer,
        outWritten: IntArray,
    ): Int

    external fun vaultCreationActivate(
        creation: Long,
        outSession: LongArray,
    ): Int

    external fun vaultCreationAbandon(creation: Long): Int

    external fun vaultUnlock(
        runtime: Long,
        factor: Int,
        secret: ByteArray,
        outSession: LongArray,
    ): Int

    external fun vaultLock(
        session: Long,
        reason: Int,
    ): Int

    external fun sessionClose(session: Long): Int

    external fun sharingIdentity(
        session: Long,
        destination: ByteBuffer,
        outWritten: IntArray,
    ): Int

    external fun sharingOverview(
        session: Long,
        destination: ByteBuffer,
        outWritten: IntArray,
    ): Int

    external fun sharingInspectEnrollment(
        enrollment: ByteArray,
        destination: ByteBuffer,
        outWritten: IntArray,
    ): Int

    external fun sharingPrepare(
        session: Long,
        collectionId: ByteArray,
        recipientEnrollment: ByteArray,
        permissions: Int,
        fingerprintVerified: Boolean,
        destination: ByteBuffer,
        outWritten: IntArray,
    ): Int

    external fun sharingPrepareDevice(
        session: Long,
        collectionId: ByteArray,
        recipientEvidence: ByteBuffer,
        recipientEvidenceLength: Int,
        recipientDeviceId: ByteArray,
        permissions: Int,
        fingerprintVerified: Boolean,
        destination: ByteBuffer,
        outWritten: IntArray,
    ): Int

    external fun sharingAccept(
        session: Long,
        bundle: ByteBuffer,
        length: Int,
    ): Int

    external fun sharingPublication(
        session: Long,
        collectionId: ByteArray,
        afterObjectId: ByteArray,
        destination: ByteBuffer,
        outWritten: IntArray,
    ): Int

    external fun sharingAuthor(
        session: Long,
        collectionId: ByteArray,
        objectId: ByteArray,
        storeId: ByteArray,
        expectedLength: Long,
        expectedSha256: ByteArray,
        destination: ByteBuffer,
        outWritten: IntArray,
    ): Int

    external fun sharingObjectRead(
        session: Long,
        objectId: ByteArray,
        offset: Long,
        maxBytes: Int,
        destination: ByteBuffer,
        outWritten: IntArray,
        rangeSha256: ByteArray,
    ): Int

    external fun objectKeyRequest(session: Long, input: ByteBuffer, length: Int, destination: ByteBuffer, outWritten: IntArray): Int

    external fun objectKeyIssue(session: Long, input: ByteBuffer, length: Int, destination: ByteBuffer, outWritten: IntArray): Int

    external fun objectKeyAccept(session: Long, input: ByteBuffer, length: Int, destination: ByteBuffer, outWritten: IntArray): Int

    external fun sharingOutbound(session: Long, afterCursor: Long, destination: ByteBuffer, outWritten: IntArray): Int

    external fun sharingReceive(
        session: Long,
        bundle: ByteBuffer,
        bundleLength: Int,
        operations: ByteBuffer,
        operationsLength: Int,
        destination: ByteBuffer,
        outWritten: IntArray,
    ): Int

    external fun sharingDownloadOffset(
        session: Long,
        collectionId: ByteArray,
        objectId: ByteArray,
        outOffset: LongArray,
    ): Int

    external fun sharingDownloadAppend(
        session: Long,
        collectionId: ByteArray,
        objectId: ByteArray,
        offset: Long,
        bytes: ByteBuffer,
        length: Int,
    ): Int

    external fun sharingDownloadFinish(
        session: Long,
        collectionId: ByteArray,
        objectId: ByteArray,
        nowMs: Long,
    ): Int

    external fun sharingRevoke(
        session: Long,
        collectionId: ByteArray,
        recipientVaultId: ByteArray,
        recipientDeviceId: ByteArray,
        acceptedAtMs: Long,
        destination: ByteBuffer,
        outWritten: IntArray,
    ): Int

    external fun syncStage(
        runtime: Long,
        vaultId: ByteArray,
        kind: Int,
        stagedAtMs: Long,
        record: ByteBuffer,
        length: Int,
    ): Int

    external fun syncProcess(
        session: Long,
        nowMs: Long,
        outCounts: LongArray,
        outStatus: IntArray,
    ): Int

    external fun devicePairingPrepare(session: Long, input: ByteBuffer, length: Int, destination: ByteBuffer, outWritten: IntArray): Int

    external fun devicePairingInspect(session: Long, input: ByteBuffer, length: Int, destination: ByteBuffer, outWritten: IntArray): Int

    external fun devicePairingApprove(session: Long, input: ByteBuffer, length: Int, destination: ByteBuffer, outWritten: IntArray): Int

    external fun devicePairingStart(session: Long, input: ByteBuffer, length: Int, destination: ByteBuffer, outWritten: IntArray): Int

    external fun devicePairingFinish(session: Long, input: ByteBuffer, length: Int, destination: ByteBuffer, outWritten: IntArray): Int

    external fun devicePairingCheckpoint(session: Long, input: ByteBuffer, length: Int, destination: ByteBuffer, outWritten: IntArray): Int

    external fun devicePairingOverview(session: Long, input: ByteBuffer, length: Int, destination: ByteBuffer, outWritten: IntArray): Int

    external fun devicePairingRevoke(session: Long, input: ByteBuffer, length: Int, destination: ByteBuffer, outWritten: IntArray): Int

    external fun ownSyncCollections(session: Long, input: ByteBuffer, length: Int, destination: ByteBuffer, outWritten: IntArray): Int

    external fun peerCall(session: Long, input: ByteBuffer, length: Int, destination: ByteBuffer, outWritten: IntArray): Int

    external fun ownSyncOperations(session: Long, input: ByteBuffer, length: Int, destination: ByteBuffer, outWritten: IntArray): Int

    external fun ownSyncPlan(session: Long, input: ByteBuffer, length: Int, destination: ByteBuffer, outWritten: IntArray): Int

    external fun ownSyncAuthor(session: Long, input: ByteBuffer, length: Int, destination: ByteBuffer, outWritten: IntArray): Int

    external fun syncHeads(session: Long, destination: java.nio.ByteBuffer, outWritten: IntArray): Int

    external fun syncForkState(
        session: Long,
        outCounts: LongArray,
    ): Int

    external fun syncForkAcknowledge(session: Long): Int

    external fun catalogQuery(
        session: Long,
        scope: Int,
        sort: Int,
        kinds: Int,
        limit: Int,
        scopeId: ByteArray,
        cursor: ByteArray?,
        terms: ByteArray?,
        destination: ByteBuffer,
        outWritten: IntArray,
    ): Int

    external fun importBegin(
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

    external fun exportBegin(
        session: Long,
        objectId: ByteArray,
        destinationFd: Int,
        outExport: LongArray,
    ): Int

    external fun backupCreate(
        session: Long,
        destinationFd: Int,
        outOperation: LongArray,
    ): Int

    external fun backupRestore(
        runtime: Long,
        sourceFd: Int,
        password: ByteArray,
        outOperation: LongArray,
    ): Int

    external fun integrityScanBegin(
        session: Long,
        objectId: ByteArray?,
        outScan: LongArray,
    ): Int

    external fun reencryptionBegin(
        session: Long,
        outOperation: LongArray,
    ): Int

    external fun reencryptionCounts(
        session: Long,
        outCounts: LongArray,
    ): Int

    external fun operationPoll(
        operation: Long,
        outCounts: LongArray,
        outStates: IntArray,
        outObjectId: ByteArray,
    ): Int

    external fun operationCancel(operation: Long): Int

    external fun operationClose(operation: Long): Int

    external fun objectReaderOpen(
        session: Long,
        objectId: ByteArray,
        streamKind: Int,
        outReader: LongArray,
    ): Int

    external fun objectReaderSize(
        reader: Long,
        outSize: LongArray,
    ): Int

    external fun objectReaderContentInfo(
        reader: Long,
        outNumbers: LongArray,
        outContentType: ByteArray,
    ): Int

    external fun objectReaderReadAt(
        reader: Long,
        offset: Long,
        destination: ByteBuffer,
        outWritten: IntArray,
    ): Int

    external fun objectReaderVerifyComplete(
        reader: Long,
        outState: IntArray,
    ): Int

    external fun objectReaderClose(reader: Long): Int

    external fun vaultAddRecoverySlot(
        session: Long,
        destination: ByteBuffer,
        outWritten: IntArray,
    ): Int

    external fun vaultRecoveryBegin(
        session: Long,
        destination: ByteBuffer,
        outWritten: IntArray,
    ): Int

    external fun vaultRecoveryCommit(session: Long): Int

    external fun vaultAddDeviceSlot(
        session: Long,
        itemId: ByteArray,
        outSecret: ByteArray,
    ): Int

    external fun vaultRemoveSlot(
        session: Long,
        slotId: ByteArray,
    ): Int

    external fun vaultChangePassword(
        session: Long,
        password: ByteArray,
    ): Int

    external fun vaultSlots(
        session: Long,
        destination: ByteBuffer,
        outWritten: IntArray,
    ): Int

    external fun vaultPlatformSlotIdentifier(
        session: Long,
        slotId: ByteArray,
        destination: ByteBuffer,
        outWritten: IntArray,
    ): Int

    external fun vaultKeystoreBegin(
        session: Long,
        destination: ByteBuffer,
        outWritten: IntArray,
    ): Int

    external fun vaultKeystoreCommit(
        session: Long,
        gcmNonce: ByteArray,
        wrappedRootSecret: ByteArray,
    ): Int

    external fun vaultKeystoreMaterial(
        runtime: Long,
        destination: ByteBuffer,
        outWritten: IntArray,
    ): Int

    external fun objectSetFavorite(
        session: Long,
        objectId: ByteArray,
        favorite: Boolean,
    ): Int

    external fun favoritesSet(session: Long, objectIds: ByteArray, favorite: Boolean): Int

    external fun objectDelete(
        session: Long,
        objectId: ByteArray,
    ): Int

    external fun trashSet(session: Long, objectIds: ByteArray, restore: Boolean): Int

    external fun corruptEmpty(session: Long): Int

    external fun trashEmpty(session: Long): Int

    external fun trashRestoreAll(session: Long): Int

    external fun objectMetadata(
        session: Long,
        objectId: ByteArray,
        destination: ByteBuffer,
        outWritten: IntArray,
    ): Int

    external fun albumCreate(
        session: Long,
        name: String,
        requestedId: ByteArray?,
        outAlbumId: ByteArray,
    ): Int

    external fun albumRename(session: Long, albumId: ByteArray, name: String): Int
    external fun albumDelete(session: Long, albumId: ByteArray): Int
    external fun albumMove(session: Long, albumId: ByteArray, parentId: ByteArray, beforeId: ByteArray): Int
    external fun albumMoveMember(session: Long, albumId: ByteArray, objectId: ByteArray, beforeId: ByteArray): Int

    external fun albumSetMembership(
        session: Long,
        albumId: ByteArray,
        objectId: ByteArray,
        member: Boolean,
    ): Int

    external fun albumRemoveObjects(session: Long, albumId: ByteArray, objectIds: ByteArray): Int

    external fun albumPlaceObjects(
        session: Long,
        targetId: ByteArray,
        name: String,
        parentId: ByteArray,
        sourceId: ByteArray,
        objectIds: ByteArray,
        moveMembers: Boolean,
        outAlbumId: ByteArray,
    ): Int

    external fun albumList(
        session: Long,
        destination: ByteBuffer,
        outWritten: IntArray,
    ): Int

    external fun tagCreate(
        session: Long,
        name: String,
        outTagId: ByteArray,
    ): Int

    external fun tagList(session: Long, destination: ByteBuffer, outWritten: IntArray): Int

    external fun objectSetTag(
        session: Long,
        tagId: ByteArray,
        objectId: ByteArray,
        tagged: Boolean,
    ): Int

    external fun tagApplySelection(session: Long, tagId: ByteArray, name: String,
                                   objectIds: ByteArray, tagged: Boolean, outTagId: ByteArray): Int

    external fun tagRename(session: Long, tagId: ByteArray, name: String): Int

    external fun tagDelete(session: Long, tagId: ByteArray): Int

    external fun derivedPut(
        session: Long,
        objectId: ByteArray,
        kind: Int,
        width: Int,
        height: Int,
        source: ByteBuffer,
        length: Int,
    ): Int

    external fun derivedRead(
        session: Long,
        objectId: ByteArray,
        kind: Int,
        destination: ByteBuffer,
        outWritten: IntArray,
    ): Int
    external fun contentIndexCandidates(session: Long, request: ByteArray, destination: java.nio.ByteBuffer, outWritten: IntArray): Int
    external fun contentIndexPut(session: Long, request: ByteArray, destination: java.nio.ByteBuffer, outWritten: IntArray): Int
    external fun contentIndexClear(session: Long, request: ByteArray, destination: java.nio.ByteBuffer, outWritten: IntArray): Int
    external fun privateNotesQuery(session: Long, request: ByteArray, destination: java.nio.ByteBuffer, outWritten: IntArray): Int
    external fun privateNoteGet(session: Long, request: ByteArray, destination: java.nio.ByteBuffer, outWritten: IntArray): Int
    external fun privateNoteAttachments(session: Long, request: ByteArray, destination: java.nio.ByteBuffer, outWritten: IntArray): Int
    external fun privateNoteSave(session: Long, request: ByteArray, destination: java.nio.ByteBuffer, outWritten: IntArray): Int
    external fun privateNoteChange(session: Long, request: ByteArray, destination: java.nio.ByteBuffer, outWritten: IntArray): Int
    external fun privateNoteExportBegin(session: Long, noteId: ByteArray, expectedRevision: Long, destinationFd: Int, outOperation: LongArray): Int
    external fun privateNoteAttachmentExportBegin(session: Long, noteId: ByteArray, expectedRevision: Long, attachmentId: ByteArray, destinationFd: Int, outOperation: LongArray): Int

    external fun externalArchiveBegin(runtime: Long, request: ByteArray, sourceFds: IntArray, destinationFd: Int, outOperation: LongArray): Int
    external fun selectiveExportBegin(session: Long, request: ByteArray, descriptor: Int, outOperation: LongArray): Int
    external fun selectiveImportBegin(session: Long, request: ByteArray, descriptor: Int, outOperation: LongArray): Int

}
