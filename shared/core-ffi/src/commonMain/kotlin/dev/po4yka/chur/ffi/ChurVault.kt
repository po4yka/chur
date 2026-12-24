package dev.po4yka.chur.ffi

import dev.po4yka.chur.core.model.ChurStatus

object ChurVault {
    fun handshake(): NativeHandshake =
        NativeHandshake(
            major = ChurNative.abiVersionMajor(),
            minor = ChurNative.abiVersionMinor(),
            capabilities = ChurNative.capabilities(),
            objectFormatMin = ChurNative.objectFormatMin(),
            objectFormatMax = ChurNative.objectFormatMax(),
            keySlotFormatMin = ChurNative.keySlotFormatMin(),
            keySlotFormatMax = ChurNative.keySlotFormatMax(),
            buildFlavor = ChurNative.buildFlavor(),
        )

    fun statusIsKnown(value: Int): Boolean = ChurNative.statusIsKnown(value)

    fun openRuntime(root: String): RuntimeHandle =
        handleOf("runtime open") { out ->
            ChurNative.runtimeOpen(root, out)
        }.let(::RuntimeHandle)

    fun closeRuntime(runtime: RuntimeHandle) {
        ChurFailure.check(ChurNative.runtimeClose(runtime.raw), "runtime close")
    }

    fun vaultPresent(runtime: RuntimeHandle): Boolean {
        val out = ByteArray(1)
        ChurFailure.check(ChurNative.vaultPresent(runtime.raw, out), "vault present")
        return out[0].toInt() == 1
    }

    fun beginCreation(
        runtime: RuntimeHandle,
        password: ByteArray,
    ): CreationHandle =
        handleOf("vault create") { out ->
            ChurNative.vaultCreateBegin(runtime.raw, password, 0, 0, 0, out)
        }.let(::CreationHandle)

    fun creationAddRecoverySlot(creation: CreationHandle): String =
        phraseOf("creation recovery slot") { buffer, written ->
            ChurNative.vaultCreationAddRecoverySlot(creation.raw, buffer, written)
        }

    fun activateCreation(creation: CreationHandle): SessionHandle =
        handleOf("vault activate") { out ->
            ChurNative.vaultCreationActivate(creation.raw, out)
        }.let(::SessionHandle)

    fun abandonCreation(creation: CreationHandle) {
        ChurFailure.check(ChurNative.vaultCreationAbandon(creation.raw), "vault abandon")
    }

    fun unlockWithPassword(
        runtime: RuntimeHandle,
        password: ByteArray,
    ): SessionHandle = handleOf("unlock") { out -> ChurNative.vaultUnlock(runtime.raw, FACTOR_PASSWORD, password, out) }.let(::SessionHandle)

    fun unlockWithRecovery(
        runtime: RuntimeHandle,
        phrase: ByteArray,
    ): SessionHandle =
        handleOf("recover") { out ->
            ChurNative.vaultUnlock(runtime.raw, FACTOR_RECOVERY, phrase, out)
        }.let(::SessionHandle)

    fun unlockWithDeviceSecret(
        runtime: RuntimeHandle,
        secret: ByteArray,
    ): SessionHandle =
        handleOf("device unlock") { out ->
            ChurNative.vaultUnlock(runtime.raw, FACTOR_DEVICE, secret, out)
        }.let(::SessionHandle)

    fun lock(
        session: SessionHandle,
        reason: LockReason,
    ) {
        ChurFailure.check(ChurNative.vaultLock(session.raw, reason.code), "lock")
    }

    fun closeSession(session: SessionHandle) {
        ChurFailure.check(ChurNative.sessionClose(session.raw), "session close")
    }

    fun sharingIdentity(session: SessionHandle): SharingIdentity =
        withChurBuffer(SHARING_IDENTITY_CAPACITY) { buffer ->
            val written = IntArray(1)
            ChurFailure.check(
                ChurNative.sharingIdentity(session.raw, buffer, written),
                "sharing identity",
            )
            decodeSharingIdentity(buffer.copyOut(written[0]), written[0])
        }

    fun sharingOverview(session: SessionHandle): SharingOverview =
        withChurBuffer(SHARING_OVERVIEW_CAPACITY) { buffer ->
            val written = IntArray(1)
            ChurFailure.check(ChurNative.sharingOverview(session.raw, buffer, written), "sharing overview")
            decodeSharingOverview(buffer.copyOut(written[0]), written[0])
        }

    fun inspectEnrollment(enrollment: ByteArray): SharingRecipient =
        withChurBuffer(SHARING_RECIPIENT_CAPACITY) { buffer ->
            val written = IntArray(1)
            ChurFailure.check(
                ChurNative.sharingInspectEnrollment(enrollment, buffer, written),
                "sharing enrollment inspection",
            )
            decodeSharingRecipient(buffer.copyOut(written[0]), written[0])
        }

    fun prepareShare(
        session: SessionHandle,
        collectionId: ByteArray,
        recipientEnrollment: ByteArray,
        permissions: SharingPermission,
        fingerprintVerified: Boolean,
    ): PreparedShare =
        withChurBuffer(PREPARED_SHARE_CAPACITY) { buffer ->
            val written = IntArray(1)
            ChurFailure.check(
                ChurNative.sharingPrepare(
                    session.raw,
                    collectionId,
                    recipientEnrollment,
                    permissions.code,
                    fingerprintVerified,
                    buffer,
                    written,
                ),
                "sharing prepare",
            )
            decodePreparedShare(buffer.copyOut(written[0]), written[0])
        }

    fun prepareShareForDevice(
        session: SessionHandle,
        collectionId: ByteArray,
        recipient: SharingIssuerEvidence,
        recipientDeviceId: ByteArray,
        permissions: SharingPermission,
        fingerprintVerified: Boolean,
    ): PreparedShare {
        val evidence = encodeSharingIssuerEvidence(recipient)
        return withChurBuffer(evidence.size) { evidenceBuffer ->
            evidenceBuffer.copyIn(evidence)
            withChurBuffer(PREPARED_SHARE_CAPACITY) { destination ->
                val written = IntArray(1)
                ChurFailure.check(
                    ChurNative.sharingPrepareDevice(
                        session.raw,
                        collectionId,
                        evidenceBuffer,
                        evidence.size,
                        recipientDeviceId,
                        permissions.code,
                        fingerprintVerified,
                        destination,
                        written,
                    ),
                    "sharing prepare device",
                )
                decodePreparedShare(destination.copyOut(written[0]), written[0])
            }
        }
    }

    fun acceptShare(
        session: SessionHandle,
        share: ShareAcceptance,
    ) = acceptSharePackage(session, encodeShareAcceptance(share))

    fun acceptSharePackage(
        session: SessionHandle,
        packageBytes: ByteArray,
    ) {
        withChurBuffer(packageBytes.size) { buffer ->
            buffer.copyIn(packageBytes)
            ChurFailure.check(
                ChurNative.sharingAccept(session.raw, buffer, packageBytes.size),
                "sharing accept",
            )
        }
    }

    fun sharedSourcePage(
        session: SessionHandle,
        collectionId: ByteArray,
        afterObjectId: ByteArray = ByteArray(16),
    ): List<SharedSourceObject> {
        require(collectionId.size == 16 && afterObjectId.size == 16) { "invalid source page ID" }
        return withChurBuffer(8 * 1024) { output ->
            val written = IntArray(1)
            ChurFailure.check(
                ChurNative.sharingPublication(session.raw, collectionId, afterObjectId, output, written),
                "sharing publication",
            )
            decodeSharedSourcePage(collectionId, output.copyOut(written[0]), written[0])
        }
    }

    fun sharedSourceAuthor(session: SessionHandle, source: SharedSourceObject): SharedSourceObject {
        require(source.collectionId.size == 16 && source.objectId.size == 16 && source.storeId.size == 16)
        require(source.length <= Long.MAX_VALUE.toULong() && source.fullSha256.size == 32)
        return withChurBuffer(1024 * 1024) { output ->
            val written = IntArray(1)
            ChurFailure.check(
                ChurNative.sharingAuthor(
                    session.raw, source.collectionId, source.objectId, source.storeId,
                    source.length.toLong(), source.fullSha256, output, written,
                ),
                "sharing author",
            )
            val authored = decodeSharedSourcePage(source.collectionId, output.copyOut(written[0]), written[0]).single()
            require(
                authored.objectId.contentEquals(source.objectId) &&
                    authored.storeId.contentEquals(source.storeId) &&
                    authored.length == source.length &&
                    authored.fullSha256.contentEquals(source.fullSha256) &&
                    authored.createOperation.isNotEmpty() && authored.commitOperation.isNotEmpty(),
            ) { "source object changed before operation publication" }
            authored
        }
    }

    fun objectKeyRequest(session: SessionHandle, collectionId: ByteArray, objectId: ByteArray): ByteArray? {
        require(collectionId.size == 16 && objectId.size == 16)
        val result = objectKeyCall(session, collectionId + objectId, ChurNative::objectKeyRequest)
        require(result.isNotEmpty() && (result[0] == 0.toByte() || result[0] == 1.toByte()))
        if (result[0] == 0.toByte()) { require(result.size == 1); return null }
        require(result.size == 227)
        return result.copyOfRange(1, result.size)
    }


    fun objectKeyAccept(session: SessionHandle, packageBytes: ByteArray, grant: ByteArray) {
        require(packageBytes.size <= 16_776_000 && grant.size == 346)
        fun length(value: Int) = byteArrayOf((value ushr 24).toByte(), (value ushr 16).toByte(),
            (value ushr 8).toByte(), value.toByte())
        objectKeyCall(session, length(packageBytes.size) + packageBytes + length(grant.size) + grant,
            ChurNative::objectKeyAccept)
    }

    private fun objectKeyCall(
        session: SessionHandle, bytes: ByteArray,
        call: (Long, ChurBuffer, Int, ChurBuffer, IntArray) -> Int,
    ): ByteArray = withChurBuffer(bytes.size) { input ->
        input.copyIn(bytes)
        withChurBuffer(512) { output ->
            val written = IntArray(1)
            ChurFailure.check(call(session.raw, input, bytes.size, output, written), "object key delivery")
            output.copyOut(written[0])
        }
    }

    fun outboundCollectionOperations(session: SessionHandle, after: ULong): List<CollectionOutbound> {
        require(after <= Long.MAX_VALUE.toULong())
        return withChurBuffer(16 * 1024 * 1024) { output ->
            val written = IntArray(1)
            ChurFailure.check(ChurNative.sharingOutbound(session.raw, after.toLong(), output, written), "collection outbox")
            decodeCollectionOutbound(output.copyOut(written[0]), written[0])
        }
    }

    fun receiveSharedOperations(
        session: SessionHandle,
        packageBytes: ByteArray,
        operations: List<ByteArray>,
    ): SharedReceivePlan {
        val page = encodeSharedOperationPage(operations)
        return withChurBuffer(packageBytes.size) { bundle ->
            bundle.copyIn(packageBytes)
            withChurBuffer(page.size) { records ->
                records.copyIn(page)
                withChurBuffer(256 * 1024) { output ->
                    val written = IntArray(1)
                    ChurFailure.check(
                        ChurNative.sharingReceive(
                            session.raw, bundle, packageBytes.size, records, page.size,
                            output, written,
                        ),
                        "sharing receive",
                    )
                    decodeSharedReceivePlan(output.copyOut(written[0]), written[0])
                }
            }
        }
    }

    fun sharedDownloadOffset(session: SessionHandle, collectionId: ByteArray, objectId: ByteArray): ULong {
        require(collectionId.size == 16 && objectId.size == 16) { "invalid shared download ID" }
        requireCurrentAbi()
        val out = LongArray(1)
        ChurFailure.check(
            ChurNative.sharingDownloadOffset(session.raw, collectionId, objectId, out),
            "sharing download offset",
        )
        require(out[0] >= 0) { "shared download offset exceeds the ABI" }
        return out[0].toULong()
    }

    fun appendSharedDownload(
        session: SessionHandle,
        collectionId: ByteArray,
        objectId: ByteArray,
        offset: ULong,
        bytes: ByteArray,
    ) {
        require(collectionId.size == 16 && objectId.size == 16) { "invalid shared download ID" }
        require(offset <= Long.MAX_VALUE.toULong()) { "shared download offset exceeds the ABI" }
        require(bytes.size in 1..1024 * 1024) { "shared download range exceeds 1 MiB" }
        withChurBuffer(bytes.size) { buffer ->
            buffer.copyIn(bytes)
            ChurFailure.check(
                ChurNative.sharingDownloadAppend(
                    session.raw, collectionId, objectId, offset.toLong(), buffer, bytes.size,
                ),
                "sharing download append",
            )
        }
    }

    fun finishSharedDownload(
        session: SessionHandle,
        collectionId: ByteArray,
        objectId: ByteArray,
        nowMs: Long,
    ) {
        require(collectionId.size == 16 && objectId.size == 16) { "invalid shared download ID" }
        require(nowMs >= 0) { "shared download time is negative" }
        ChurFailure.check(
            ChurNative.sharingDownloadFinish(session.raw, collectionId, objectId, nowMs),
            "sharing download finish",
        )
    }

    fun revokeShare(
        session: SessionHandle,
        collectionId: ByteArray,
        recipientVaultId: ByteArray,
        recipientDeviceId: ByteArray,
        acceptedAtMs: Long,
    ): PreparedShareRevocation {
        require(acceptedAtMs >= 0) { "sharing revocation time is negative" }
        return withChurBuffer(SHARING_BUNDLE_CAPACITY) { buffer ->
            val written = IntArray(1)
            ChurFailure.check(
                ChurNative.sharingRevoke(
                    session.raw,
                    collectionId,
                    recipientVaultId,
                    recipientDeviceId,
                    acceptedAtMs,
                    buffer,
                    written,
                ),
                "sharing revoke",
            )
            decodePreparedShareRevocation(buffer.copyOut(written[0]), written[0])
        }
    }

    fun ownSyncCollections(session: SessionHandle): List<ByteArray> =
        decodeOwnSyncCollections(pairingCall(session, byteArrayOf(), ChurNative::ownSyncCollections, 65_536))

    fun ownSyncOperations(session: SessionHandle, after: ULong): List<OwnSyncOperation> {
        require(after <= Long.MAX_VALUE.toULong())
        return decodeOwnSyncOperations(pairingCall(session, encodeDevicePairingTime(after.toLong()), ChurNative::ownSyncOperations))
    }

    fun ownSyncPlan(session: SessionHandle, collectionId: ByteArray): SharedReceivePlan {
        require(collectionId.size == 16)
        val bytes = pairingCall(session, collectionId, ChurNative::ownSyncPlan, 65_536)
        return decodeSharedReceivePlan(bytes, bytes.size)
    }

    fun ownSyncAuthor(session: SessionHandle, source: SharedSourceObject): SharedSourceObject {
        require(source.collectionId.size == 16 && source.objectId.size == 16 && source.storeId.size == 16 && source.fullSha256.size == 32)
        require(source.length <= Long.MAX_VALUE.toULong())
        val input = source.collectionId + source.objectId + source.storeId + encodeDevicePairingTime(source.length.toLong()) + source.fullSha256
        val bytes = pairingCall(session, input, ChurNative::ownSyncAuthor)
        return decodeSharedSourcePage(source.collectionId, bytes, bytes.size).single()
    }

    fun peerCall(session: SessionHandle, input: ByteArray): ByteArray =
        pairingCall(session, input, ChurNative::peerCall, when (input.firstOrNull()?.toInt()) {
            1 -> 34
            5 -> 4 * 1024 * 1024 + 1
            8 -> 512 * 1024
            9 -> 16
            10 -> 8_192
            11 -> 346
            12 -> 1024 * 1024
            15 -> 1 + 32 * 24
            16 -> 2
            17 -> 1 + 64 * 73
            else -> 1
        })

    fun prepareDevicePairing(session: SessionHandle): DevicePairingRequest =
        decodeDevicePairingRequest(pairingCall(session, byteArrayOf(), ChurNative::devicePairingPrepare, 512))

    fun inspectDevicePairing(session: SessionHandle, request: ByteArray): DevicePairingPreview =
        decodeDevicePairingPreview(pairingCall(session, request, ChurNative::devicePairingInspect, 128))

    fun approveDevicePairing(session: SessionHandle, request: ByteArray, nowMs: Long): PreparedDevicePairing {
        val encoded = encodeDevicePairingApproval(request, nowMs)
        return try {
            val response = pairingCall(session, encoded, ChurNative::devicePairingApprove)
            try { decodePreparedDevicePairing(response) } finally { response.fill(0) }
        } finally { encoded.fill(0) }
    }

    fun startDevicePairing(session: SessionHandle, approval: ByteArray): DevicePairingCredentials {
        val response = pairingCall(session, approval, ChurNative::devicePairingStart, 8_192)
        return try { decodeDevicePairingCredentials(response) } finally { response.fill(0) }
    }

    fun finishDevicePairing(session: SessionHandle, nowMs: Long): ByteArray =
        decodeFinishedDevicePairing(pairingCall(session, encodeDevicePairingTime(nowMs), ChurNative::devicePairingFinish, 18))

    fun pairedDevices(session: SessionHandle): List<PairedDevice> =
        decodePairedDevices(pairingCall(session, byteArrayOf(), ChurNative::devicePairingOverview, 1024 * 1024))

    fun prepareDeviceRevocation(session: SessionHandle, deviceId: ByteArray, nowMs: Long): PreparedDeviceRevocation {
        require(deviceId.size == 16)
        return decodePreparedDeviceRevocation(pairingCall(session, deviceId + encodeDevicePairingTime(nowMs), ChurNative::devicePairingRevoke, 65_536))
    }

    fun currentDeviceCheckpoint(session: SessionHandle, nowMs: Long): ByteArray =
        pairingCall(session, encodeDevicePairingTime(nowMs), ChurNative::devicePairingCheckpoint, 65_536)

    private fun pairingCall(
        session: SessionHandle,
        input: ByteArray,
        call: (Long, ChurBuffer, Int, ChurBuffer, IntArray) -> Int,
        outputCapacity: Int = 16 * 1024 * 1024 + 8_192,
    ): ByteArray {
        require(input.size <= 16 * 1024 * 1024) { "device pairing input is too large" }
        return withChurBuffer(maxOf(1, input.size)) { source ->
            source.copyIn(input)
            withChurBuffer(outputCapacity) { destination ->
                val written = IntArray(1)
                ChurFailure.check(call(session.raw, source, input.size, destination, written), "device pairing")
                destination.copyOut(written[0])
            }
        }
    }

    fun stageSync(
        runtime: RuntimeHandle,
        vaultId: ByteArray,
        kind: SyncRecordKind,
        stagedAtMs: Long,
        record: ByteArray,
    ) {
        withChurBuffer(record.size) { buffer ->
            buffer.copyIn(record)
            ChurFailure.check(
                ChurNative.syncStage(runtime.raw, vaultId, kind.code, stagedAtMs, buffer, record.size),
                "sync stage",
            )
        }
    }

    fun syncHeads(session: SessionHandle): List<SyncDeviceHead> = withChurBuffer(6 + 32 * 24) { buffer ->
        val written = IntArray(1)
        ChurFailure.check(ChurNative.syncHeads(session.raw, buffer, written), "sync heads")
        decodeSyncHeads(buffer.copyOut(written[0]), written[0])
    }

    fun processSync(
        session: SessionHandle,
        nowMs: Long,
    ): SyncProcessReport {
        val counts = LongArray(4)
        val status = IntArray(1)
        ChurFailure.check(ChurNative.syncProcess(session.raw, nowMs, counts, status), "sync process")
        return SyncProcessReport(counts[0], counts[1], counts[2], counts[3], status[0])
    }

    fun syncForkState(session: SessionHandle): SyncForkState {
        val counts = LongArray(2)
        ChurFailure.check(ChurNative.syncForkState(session.raw, counts), "sync fork state")
        return SyncForkState(detected = counts[0], acknowledged = counts[1])
    }

    fun acknowledgeSyncForks(session: SessionHandle) {
        ChurFailure.check(ChurNative.syncForkAcknowledge(session.raw), "sync fork acknowledge")
    }

    fun addRecoverySlot(session: SessionHandle): String =
        phraseOf("add recovery slot") { buffer, written ->
            ChurNative.vaultAddRecoverySlot(session.raw, buffer, written)
        }

    fun beginRecoverySlot(session: SessionHandle): String =
        phraseOf("recovery begin") { buffer, written ->
            ChurNative.vaultRecoveryBegin(session.raw, buffer, written)
        }

    fun commitRecoverySlot(session: SessionHandle) {
        ChurFailure.check(ChurNative.vaultRecoveryCommit(session.raw), "recovery commit")
    }

    fun addDeviceSlot(
        session: SessionHandle,
        keychainItemId: ByteArray,
    ): ByteArray =
        secretOf("add device slot") { out ->
            ChurNative.vaultAddDeviceSlot(session.raw, keychainItemId, out)
        }

    fun beginKeystoreSlot(session: SessionHandle): KeystoreEnrollment =
        withChurBuffer(KEYSTORE_ENROLLMENT_CAPACITY) { buffer ->
            val written = IntArray(1)
            ChurFailure.check(
                ChurNative.vaultKeystoreBegin(session.raw, buffer, written),
                "keystore begin",
            )
            val record = buffer.copyOut(written[0])
            try {
                decodeKeystoreEnrollment(record, written[0])
            } finally {
                record.fill(0)
            }
        }

    fun commitKeystoreSlot(
        session: SessionHandle,
        gcmNonce: ByteArray,
        wrappedRootSecret: ByteArray,
    ) {
        ChurFailure.check(
            ChurNative.vaultKeystoreCommit(session.raw, gcmNonce, wrappedRootSecret),
            "keystore commit",
        )
    }

    fun keystoreMaterial(runtime: RuntimeHandle): List<KeystoreMaterial> =
        withChurBuffer(KEYSTORE_MATERIAL_CAPACITY) { buffer ->
            val written = IntArray(1)
            ChurFailure.check(
                ChurNative.vaultKeystoreMaterial(runtime.raw, buffer, written),
                "keystore material",
            )
            decodeKeystoreMaterial(buffer.copyOut(written[0]), written[0])
        }

    fun unlockWithKeystoreRoot(
        runtime: RuntimeHandle,
        rootSecret: ByteArray,
    ): SessionHandle =
        handleOf("keystore unlock") { out ->
            ChurNative.vaultUnlock(runtime.raw, FACTOR_KEYSTORE, rootSecret, out)
        }.let(::SessionHandle)

    fun removeSlot(
        session: SessionHandle,
        slotId: ByteArray,
    ) {
        ChurFailure.check(ChurNative.vaultRemoveSlot(session.raw, slotId), "remove slot")
    }

    fun changePassword(
        session: SessionHandle,
        password: ByteArray,
    ) {
        ChurFailure.check(ChurNative.vaultChangePassword(session.raw, password), "change password")
    }

    fun slots(session: SessionHandle): List<SlotSummary> =
        withChurBuffer(SLOT_LIST_CAPACITY) { buffer ->
            val written = IntArray(1)
            ChurFailure.check(ChurNative.vaultSlots(session.raw, buffer, written), "slots")
            decodeSlotList(buffer.copyOut(written[0]), written[0])
        }

    fun platformSlotIdentifier(session: SessionHandle, slotId: ByteArray): ByteArray {
        require(slotId.size == 16) { "invalid slot ID" }
        requireCurrentAbi()
        return withChurBuffer(64) { buffer ->
            val written = IntArray(1)
            ChurFailure.check(
                ChurNative.vaultPlatformSlotIdentifier(session.raw, slotId, buffer, written),
                "platform slot identifier",
            )
            require(written[0] in 16..64) { "invalid platform slot identifier length" }
            buffer.copyOut(written[0])
        }
    }

    fun playbackPosition(session: SessionHandle, objectId: ByteArray): Long {
        require(objectId.size == ID_LENGTH)
        requirePlaybackPositionAbi()
        val output = LongArray(1)
        ChurFailure.check(ChurNative.playbackPosition(session.raw, objectId, output), "read playback position")
        return output[0]
    }

    fun savePlaybackPosition(session: SessionHandle, objectId: ByteArray, positionMs: Long, durationMs: Long) {
        require(objectId.size == ID_LENGTH && positionMs >= 0 && durationMs in 1..14_400_000L && positionMs <= durationMs)
        requirePlaybackPositionAbi()
        ChurFailure.check(ChurNative.savePlaybackPosition(session.raw, objectId, positionMs, durationMs), "save playback position")
    }

    private fun requirePlaybackPositionAbi() {
        if (ChurNative.abiVersionMajor() != 7 || ChurNative.abiVersionMinor() < 2) {
            throw ChurFailure(ChurStatus.ABI_INCOMPATIBLE, "encrypted playback positions require ABI 7.2")
        }
    }

    fun query(
        session: SessionHandle,
        query: ObjectQuery,
    ): ObjectPage {
        val limit = if (query.limit == 0) DEFAULT_PAGE_LIMIT else query.limit
        val capacity = PAGE_HEADER_LENGTH + PROJECTION_LENGTH * limit
        return withChurBuffer(capacity) { buffer ->
            val written = IntArray(1)
            ChurFailure.check(
                ChurNative.catalogQuery(
                    session.raw,
                    query.scope.code,
                    query.sort.code,
                    query.kinds,
                    query.limit,
                    query.scopeId ?: ByteArray(ID_LENGTH),
                    query.cursor,
                    query.terms?.encodeToByteArray(),
                    buffer,
                    written,
                ),
                "catalog query",
            )
            decodeObjectPage(buffer.copyOut(written[0]), written[0])
        }
    }

    fun detail(
        session: SessionHandle,
        objectId: ByteArray,
    ): ObjectDetail =
        withChurBuffer(DETAIL_CAPACITY) { buffer ->
            val written = IntArray(1)
            ChurFailure.check(
                ChurNative.objectMetadata(session.raw, objectId, buffer, written),
                "object metadata",
            )
            decodeObjectDetail(buffer.copyOut(written[0]), written[0])
        }

    fun setFavorite(
        session: SessionHandle,
        objectId: ByteArray,
        favorite: Boolean,
    ) {
        ChurFailure.check(
            ChurNative.objectSetFavorite(session.raw, objectId, favorite),
            "set favourite",
        )
    }

    fun setFavorites(session: SessionHandle, objectIds: List<ByteArray>, favorite: Boolean) {
        ChurFailure.check(ChurNative.favoritesSet(session.raw, packSelection(objectIds), favorite),
            "set favourites")
    }

    fun deleteObject(
        session: SessionHandle,
        objectId: ByteArray,
    ) {
        deleteObjects(session, listOf(objectId))
    }

    fun deleteObjects(session: SessionHandle, objectIds: List<ByteArray>) {
        ChurFailure.check(ChurNative.trashSet(session.raw, packSelection(objectIds), false), "move to trash")
    }

    fun restoreObjects(session: SessionHandle, objectIds: List<ByteArray>) {
        ChurFailure.check(ChurNative.trashSet(session.raw, packSelection(objectIds), true), "restore from trash")
    }

    fun permanentlyDeleteObject(session: SessionHandle, objectId: ByteArray) {
        ChurFailure.check(ChurNative.objectDelete(session.raw, objectId), "delete permanently")
    }

    fun deleteDamagedFiles(session: SessionHandle) {
        ChurFailure.check(ChurNative.corruptEmpty(session.raw), "delete damaged files")
    }

    fun emptyTrash(session: SessionHandle) {
        ChurFailure.check(ChurNative.trashEmpty(session.raw), "empty trash")
    }

    fun restoreTrash(session: SessionHandle) {
        ChurFailure.check(ChurNative.trashRestoreAll(session.raw), "restore trash")
    }

    fun createAlbum(
        session: SessionHandle,
        name: String,
        requestedId: ByteArray? = null,
    ): ByteArray {
        require(requestedId == null || requestedId.size == ID_LENGTH)
        val out = ByteArray(ID_LENGTH)
        ChurFailure.check(ChurNative.albumCreate(session.raw, name, requestedId, out), "create album")
        return out
    }

    fun renameAlbum(session: SessionHandle, albumId: ByteArray, name: String) {
        ChurFailure.check(ChurNative.albumRename(session.raw, albumId, name), "rename album")
    }

    fun deleteAlbum(session: SessionHandle, albumId: ByteArray) {
        ChurFailure.check(ChurNative.albumDelete(session.raw, albumId), "delete album")
    }

    fun moveAlbum(session: SessionHandle, albumId: ByteArray, parentId: ByteArray?, beforeId: ByteArray?) {
        ChurFailure.check(
            ChurNative.albumMove(session.raw, albumId, parentId ?: ByteArray(ID_LENGTH), beforeId ?: ByteArray(ID_LENGTH)),
            "move album",
        )
    }

    fun moveAlbumMember(session: SessionHandle, albumId: ByteArray, objectId: ByteArray, beforeId: ByteArray?) {
        ChurFailure.check(
            ChurNative.albumMoveMember(session.raw, albumId, objectId, beforeId ?: ByteArray(ID_LENGTH)),
            "reorder album",
        )
    }

    fun setAlbumMembership(
        session: SessionHandle,
        albumId: ByteArray,
        objectId: ByteArray,
        member: Boolean,
    ) {
        ChurFailure.check(
            ChurNative.albumSetMembership(session.raw, albumId, objectId, member),
            "album membership",
        )
    }

    fun removeAlbumObjects(session: SessionHandle, albumId: ByteArray, objectIds: List<ByteArray>) {
        require(albumId.size == ID_LENGTH)
        require(objectIds.isNotEmpty() && objectIds.size <= 100_000)
        require(objectIds.all { it.size == ID_LENGTH })
        val packed = ByteArray(objectIds.size * ID_LENGTH)
        objectIds.forEachIndexed { index, id -> id.copyInto(packed, index * ID_LENGTH) }
        ChurFailure.check(ChurNative.albumRemoveObjects(session.raw, albumId, packed), "remove album objects")
    }

    fun placeAlbumObjects(
        session: SessionHandle,
        targetId: ByteArray?,
        newName: String,
        parentId: ByteArray?,
        sourceId: ByteArray?,
        objectIds: List<ByteArray>,
        moveMembers: Boolean,
    ): ByteArray {
        require(objectIds.isNotEmpty() && objectIds.size <= 100_000)
        require(objectIds.all { it.size == ID_LENGTH })
        val packed = ByteArray(objectIds.size * ID_LENGTH)
        objectIds.forEachIndexed { index, id -> id.copyInto(packed, index * ID_LENGTH) }
        val output = ByteArray(ID_LENGTH)
        ChurFailure.check(
            ChurNative.albumPlaceObjects(
                session.raw, targetId ?: ByteArray(ID_LENGTH), newName,
                parentId ?: ByteArray(ID_LENGTH), sourceId ?: ByteArray(ID_LENGTH),
                packed, moveMembers, output,
            ),
            "place album objects",
        )
        return output
    }

    fun albums(session: SessionHandle): List<AlbumSummary> {
        var capacity = ALBUM_LIST_CAPACITY
        while (true) {
            val result = withChurBuffer(capacity) { buffer ->
                val written = IntArray(1)
                val status = ChurNative.albumList(session.raw, buffer, written)
                if (status == 0) return@withChurBuffer decodeAlbumList(buffer.copyOut(written[0]), written[0])
                if (status == ChurStatus.RESOURCE_LIMIT_EXCEEDED.value && written[0] > capacity) {
                    capacity = written[0]
                    return@withChurBuffer null
                }
                ChurFailure.check(status, "album list")
                null
            }
            if (result != null) return result
        }
    }

    fun beginExternalArchive(
        runtime: RuntimeHandle,
        files: List<ExternalArchiveFile>,
        password: ByteArray,
        destinationFd: Int,
        maxOutputBytes: Long = Long.MAX_VALUE,
    ): OperationHandle {
        requireCurrentAbi()
        require(destinationFd >= 0) { "invalid archive destination" }
        val request = encodeExternalArchiveRequest(files, password, maxOutputBytes)
        return try {
            handleOf("external archive") { out ->
                ChurNative.externalArchiveBegin(runtime.raw, request, files.map { it.descriptor }.toIntArray(), destinationFd, out)
            }.let(::OperationHandle)
        } finally { request.fill(0) }
    }

    fun beginSelectiveExport(session: SessionHandle, objectIds: List<ByteArray>, albumIds: List<ByteArray>, notes: List<PrivateNoteSelection>, password: ByteArray, destinationFd: Int, maxOutputBytes: Long = Long.MAX_VALUE): OperationHandle {
        require(password.size in 1..1024 && objectIds.size <= 1000 && albumIds.size <= 1000 && notes.size <= 1000)
        require(objectIds.all { it.size == 16 } && albumIds.all { it.size == 16 } && notes.all { it.noteId.size == 16 && it.revision > 0 })
        val w = PrivateNoteWriter(1 + 4 + password.size + 12 + objectIds.size * 16 + albumIds.size * 16 + notes.size * 24 + 8)
        w.byte(1); w.sized(password)
        w.count(objectIds.size); objectIds.forEach { w.raw(it) }
        w.count(albumIds.size); albumIds.forEach { w.raw(it) }
        w.count(notes.size); notes.forEach { w.raw(it.noteId); w.number(it.revision) }
        require(maxOutputBytes > 0); w.number(maxOutputBytes)
        val out = LongArray(1)
        try { ChurFailure.check(ChurNative.selectiveExportBegin(session.raw, w.bytes, destinationFd, out), "encrypted export") }
        finally { w.bytes.fill(0) }
        return OperationHandle(out[0])
    }

    fun beginSelectiveImport(session: SessionHandle, sourceFd: Int, password: ByteArray): OperationHandle {
        require(password.size in 1..1024)
        val w = PrivateNoteWriter(1 + 4 + password.size)
        w.byte(1); w.sized(password)
        val out = LongArray(1)
        try { ChurFailure.check(ChurNative.selectiveImportBegin(session.raw, w.bytes, sourceFd, out), "encrypted archive import") }
        finally { w.bytes.fill(0) }
        return OperationHandle(out[0])
    }

    fun putContentIndex(session: SessionHandle, candidate: ContentIndexCandidate, text: ByteArray, partial: Boolean) {
        require(candidate.objectId.size == ID_LENGTH && candidate.primaryStreamId.size == ID_LENGTH)
        if (text.size > CONTENT_INDEX_TEXT_MAX_BYTES) throw ChurFailure(ChurStatus.RESOURCE_LIMIT_EXCEEDED, "content index text exceeds its bound")
        val writer = PrivateNoteWriter(42 + text.size)
        writer.byte(1); writer.raw(candidate.objectId); writer.raw(candidate.primaryStreamId)
        writer.byte(if (partial) 2 else 1); writer.count(1); writer.sized(text)
        contentIndexControl(session, writer.bytes, ChurNative::contentIndexPut).fill(0)
    }

    fun contentIndexCandidates(session: SessionHandle, afterId: ByteArray? = null, rebuild: Boolean = false, limit: Int = 25): List<ContentIndexCandidate> {
        require((afterId == null || afterId.size == ID_LENGTH) && limit in 1..100)
        val writer = PrivateNoteWriter(22)
        writer.byte(1); writer.byte(if (rebuild) 1 else 0); writer.raw(afterId ?: ByteArray(ID_LENGTH)); writer.count(limit)
        val bytes = contentIndexControl(session, writer.bytes, ChurNative::contentIndexCandidates)
        return try { decodeContentIndexCandidates(bytes) } finally { bytes.fill(0) }
    }

    fun clearContentIndex(session: SessionHandle) {
        contentIndexControl(session, byteArrayOf(1), ChurNative::contentIndexClear).fill(0)
    }

    private fun contentIndexControl(session: SessionHandle, request: ByteArray, call: (Long, ByteArray, ChurBuffer, IntArray) -> Int): ByteArray =
        try { requireCurrentAbi(); withChurBuffer(1_048_576) { buffer ->
            val written = IntArray(1)
            ChurFailure.check(call(session.raw, request, buffer, written), "content index")
            buffer.copyOut(written[0])
        } } finally { request.fill(0) }

    private fun noteControl(session: SessionHandle, request: ByteArray, call: (Long, ByteArray, ChurBuffer, IntArray) -> Int): ByteArray =
        try { requireCurrentAbi(); withChurBuffer(1_048_576) { buffer ->
            val written = IntArray(1)
            ChurFailure.check(call(session.raw, request, buffer, written), "private note")
            buffer.copyOut(written[0])
        } } finally { request.fill(0) }

    fun privateNotes(session: SessionHandle, terms: String = "", trashed: Boolean = false, limit: Int = 50, cursor: ByteArray? = null): PrivateNotePage {
        val text = terms.encodeToByteArray()
        try {
            require(text.size <= 256 && limit in 1..100 && (cursor == null || cursor.size == 65))
            val writer = PrivateNoteWriter(1 + 8 + 4 + text.size + 4 + (cursor?.size ?: 0))
            writer.byte(if (trashed) 1 else 0); writer.number(limit.toLong()); writer.sized(text); writer.sized(cursor ?: byteArrayOf())
            val bytes = noteControl(session, writer.bytes, ChurNative::privateNotesQuery)
            return try { decodePrivateNotePage(bytes) } finally { bytes.fill(0) }
        } finally { text.fill(0) }
    }

    fun privateNote(session: SessionHandle, id: ByteArray): PrivateNote {
        require(id.size == 16)
        val bytes = noteControl(session, id.copyOf(), ChurNative::privateNoteGet)
        return try { decodePrivateNote(bytes) } finally { bytes.fill(0) }
    }

    fun savePrivateNote(session: SessionHandle, id: ByteArray? = null, expectedRevision: Long = 0, title: String, body: String, pinned: Boolean = false, format: PrivateNoteFormat = PrivateNoteFormat.PLAIN_TEXT): PrivateNote {
        val titleBytes = title.encodeToByteArray(); val bodyBytes = body.encodeToByteArray()
        try {
            require(id == null || id.size == 16)
            if (titleBytes.size > 256 || bodyBytes.size > 262144) throw ChurFailure(ChurStatus.RESOURCE_LIMIT_EXCEEDED, "private note text exceeds its bound")
            require(expectedRevision >= 0)
            val writer = PrivateNoteWriter(16 + 8 + 2 + 4 + titleBytes.size + 4 + bodyBytes.size)
            writer.raw(id ?: ByteArray(16)); writer.number(expectedRevision); writer.byte(if (pinned) 1 else 0); writer.byte(format.ordinal); writer.sized(titleBytes); writer.sized(bodyBytes)
            val bytes = noteControl(session, writer.bytes, ChurNative::privateNoteSave)
            return try { decodePrivateNote(bytes) } finally { bytes.fill(0) }
        } finally { titleBytes.fill(0); bodyBytes.fill(0) }
    }

    fun changePrivateNote(session: SessionHandle, id: ByteArray, expectedRevision: Long, action: PrivateNoteAction): PrivateNote? {
        require(id.size == 16 && expectedRevision > 0)
        val writer = PrivateNoteWriter(25)
        writer.raw(id); writer.number(expectedRevision); writer.byte(action.ordinal + 1)
        val bytes = noteControl(session, writer.bytes, ChurNative::privateNoteChange)
        return try { if (bytes.isEmpty()) null else decodePrivateNote(bytes) } finally { bytes.fill(0) }
    }


    private fun attachmentControl(
        session: SessionHandle,
        request: ByteArray,
        capacity: Int = 1_048_576,
    ): ByteArray = try {
        requireCurrentAbi()
        withChurBuffer(capacity) { buffer ->
            val written = IntArray(1)
            ChurFailure.check(
                ChurNative.privateNoteAttachments(session.raw, request, buffer, written),
                "private note attachment",
            )
            buffer.copyOut(written[0])
        }
    } finally {
        request.fill(0)
    }

    fun privateNoteAttachments(session: SessionHandle, id: ByteArray): List<PrivateNoteAttachment> {
        require(id.size == 16)
        val request = PrivateNoteWriter(17).apply { byte(1); raw(id) }.bytes
        val bytes = attachmentControl(session, request)
        return try {
            val reader = PrivateNoteReader(bytes)
            val count = reader.count()
            require(count in 0..32)
            List(count) {
                PrivateNoteAttachment(reader.raw(16), reader.text(240), reader.text(128), reader.number())
                    .also { require(it.size in 0..8_388_608) }
            }.also { reader.end() }
        } finally {
            bytes.fill(0)
        }
    }

    fun privateNoteOrganization(session: SessionHandle, id: ByteArray): PrivateNoteOrganization {
        require(id.size == 16)
        val bytes = attachmentControl(session, PrivateNoteWriter(17).apply { byte(6); raw(id) }.bytes)
        return try { PrivateNoteReader(bytes).let { r -> r.organization().also { r.end() } } } finally { bytes.fill(0) }
    }

    fun organizePrivateNote(session: SessionHandle, id: ByteArray, revision: Long, organization: PrivateNoteOrganization): PrivateNote {
        require(id.size == 16 && revision > 0)
        val labels = (listOf(organization.folder) + organization.tags).map { it.encodeToByteArray() }
        try {
            require(organization.tags.size <= 16 && labels.all { it.size <= 64 })
            val writer = PrivateNoteWriter(25 + 4 + labels[0].size + 4 + labels.drop(1).sumOf { 4 + it.size })
            writer.byte(7); writer.raw(id); writer.number(revision); writer.sized(labels[0]); writer.count(organization.tags.size)
            labels.drop(1).forEach(writer::sized)
            val bytes = attachmentControl(session, writer.bytes)
            return try { decodePrivateNote(bytes) } finally { bytes.fill(0) }
        } finally { labels.forEach { it.fill(0) } }
    }

    fun privateNoteDraft(session: SessionHandle): PrivateNoteDraft? {
        val bytes = attachmentControl(session, byteArrayOf(13), 16 + 8 + 2 + 8 + 256 + 262144)
        return try {
            if (bytes.isEmpty()) null else PrivateNoteReader(bytes).let { reader ->
                val id = reader.raw(16).takeUnless { it.all { byte -> byte == 0.toByte() } }
                val revision = reader.number()
                val pin = reader.byte()
                val format = PrivateNoteFormat.entries[reader.byte()]
                require(revision >= 0 && (id == null) == (revision == 0L) && pin in 0..1)
                PrivateNoteDraft(id, revision, reader.text(256), reader.text(262144), pin == 1, format)
                    .also { reader.end() }
            }
        } finally { bytes.fill(0) }
    }

    fun writePrivateNoteDraft(session: SessionHandle, draft: PrivateNoteDraft?) {
        if (draft == null) {
            attachmentControl(session, byteArrayOf(15), 1).fill(0)
            return
        }
        val title = draft.title.encodeToByteArray()
        val body = draft.body.encodeToByteArray()
        try {
            require(title.size <= 256 && body.size <= 262144 && (draft.noteId == null || draft.noteId.size == 16))
            val writer = PrivateNoteWriter(1 + 16 + 8 + 2 + 8 + title.size + body.size)
            writer.byte(14)
            writer.raw(draft.noteId ?: ByteArray(16))
            writer.number(draft.revision)
            writer.byte(if (draft.pinned) 1 else 0)
            writer.byte(draft.format.ordinal)
            writer.sized(title)
            writer.sized(body)
            attachmentControl(session, writer.bytes, 1).fill(0)
        } finally { title.fill(0); body.fill(0) }
    }

    fun privateNoteHistory(session: SessionHandle, id: ByteArray): List<PrivateNoteRevision> {
        require(id.size == 16)
        val bytes = attachmentControl(session, PrivateNoteWriter(17).apply { byte(8); raw(id) }.bytes)
        return try {
            val r = PrivateNoteReader(bytes); val count = r.count(); require(count in 0..20)
            List(count) {
                val revision = r.number(); val updated = r.number(); val title = r.text(256)
                val format = r.byte(); val attachments = r.count()
                require(revision > 0 && updated >= 0 && format in 0..1 && attachments in 0..32)
                PrivateNoteRevision(revision, updated, title, PrivateNoteFormat.entries[format], attachments)
            }.also { r.end() }
        } finally { bytes.fill(0) }
    }

    fun privateNoteRevision(session: SessionHandle, id: ByteArray, revision: Long): PrivateNoteRevisionDetail {
        require(id.size == 16 && revision > 0)
        val bytes = attachmentControl(session, PrivateNoteWriter(25).apply { byte(11); raw(id); number(revision) }.bytes)
        return try { PrivateNoteReader(bytes).let { r ->
            PrivateNoteRevisionDetail(r.note(), r.organization(), r.attachments()).also { r.end() }
        } } finally { bytes.fill(0) }
    }

    fun restorePrivateNoteRevision(session: SessionHandle, id: ByteArray, expectedRevision: Long, historicalRevision: Long): PrivateNote {
        require(id.size == 16 && expectedRevision > 0 && historicalRevision > 0)
        val bytes = attachmentControl(session, PrivateNoteWriter(33).apply {
            byte(9); raw(id); number(expectedRevision); number(historicalRevision)
        }.bytes)
        return try { decodePrivateNote(bytes) } finally { bytes.fill(0) }
    }

    fun privateNoteWorkspace(session: SessionHandle, terms: String, trashed: Boolean, limit: Int, cursor: ByteArray?,
        folder: String, tag: String): PrivateNoteWorkspacePage {
        val labels = listOf(terms, folder, tag).map { it.encodeToByteArray() }
        try {
            require(labels[0].size <= 256 && labels.drop(1).all { it.size <= 64 } && limit in 1..100 && (cursor == null || cursor.size == 65))
            val writer = PrivateNoteWriter(2 + 8 + labels.sumOf { 4 + it.size } + 4 + (cursor?.size ?: 0))
            writer.byte(12); writer.byte(if (trashed) 1 else 0); writer.number(limit.toLong())
            writer.sized(labels[0]); writer.sized(cursor ?: byteArrayOf()); writer.sized(labels[1]); writer.sized(labels[2])
            val bytes = attachmentControl(session, writer.bytes)
            return try { PrivateNoteReader(bytes).let { r ->
                val page = r.page()
                PrivateNoteWorkspacePage(page, page.notes.associate { it.id to r.organization() }).also { r.end() }
            } } finally { bytes.fill(0) }
        } finally { labels.forEach { it.fill(0) } }
    }

    fun readPrivateNoteAttachment(session: SessionHandle, id: ByteArray, attachmentId: ByteArray): ByteArray {
        require(id.size == 16 && attachmentId.size == 16)
        val request = PrivateNoteWriter(33).apply { byte(3); raw(id); raw(attachmentId) }.bytes
        return attachmentControl(session, request, 8_388_608)
    }

    private fun attachmentSize(attachment: PrivateNoteAttachmentData): Int {
        require(attachment.attachmentId.size == 16 && attachment.attachmentId.any { it != 0.toByte() })
        require(attachment.data.size <= 8_388_608)
        val name = attachment.name.encodeToByteArray()
        val mime = attachment.mimeType.encodeToByteArray()
        return try {
            require(name.size in 1..240 && mime.size <= 128)
            16 + 4 + name.size + 4 + mime.size + 4 + attachment.data.size
        } finally {
            name.fill(0)
            mime.fill(0)
        }
    }

    private fun PrivateNoteWriter.attachment(attachment: PrivateNoteAttachmentData) {
        raw(attachment.attachmentId)
        val name = attachment.name.encodeToByteArray()
        val mime = attachment.mimeType.encodeToByteArray()
        try {
            sized(name)
            sized(mime)
            sized(attachment.data)
        } finally {
            name.fill(0)
            mime.fill(0)
        }
    }

    fun putPrivateNoteAttachment(
        session: SessionHandle,
        id: ByteArray,
        expectedRevision: Long,
        attachment: PrivateNoteAttachmentData,
    ): PrivateNote {
        require(id.size == 16 && expectedRevision > 0)
        val writer = PrivateNoteWriter(25 + attachmentSize(attachment))
        writer.byte(2)
        writer.raw(id)
        writer.number(expectedRevision)
        writer.attachment(attachment)
        val bytes = attachmentControl(session, writer.bytes)
        return try { decodePrivateNote(bytes) } finally { bytes.fill(0) }
    }

    fun removePrivateNoteAttachment(
        session: SessionHandle,
        id: ByteArray,
        expectedRevision: Long,
        attachmentId: ByteArray,
    ): PrivateNote {
        require(id.size == 16 && attachmentId.size == 16 && expectedRevision > 0)
        val writer = PrivateNoteWriter(41)
        writer.byte(4)
        writer.raw(id)
        writer.number(expectedRevision)
        writer.raw(attachmentId)
        val bytes = attachmentControl(session, writer.bytes)
        return try { decodePrivateNote(bytes) } finally { bytes.fill(0) }
    }

    fun importPrivateNotePackage(
        session: SessionHandle,
        title: String,
        body: String,
        format: PrivateNoteFormat,
        attachments: List<PrivateNoteAttachmentData>,
    ): PrivateNote {
        val titleBytes = title.encodeToByteArray()
        val bodyBytes = body.encodeToByteArray()
        try {
            require(titleBytes.size <= 256 && bodyBytes.size <= 262144 && attachments.size <= 32)
            require(attachments.sumOf { it.data.size.toLong() } <= 16_777_216)
            val sizes = attachments.map(::attachmentSize)
            val writer = PrivateNoteWriter(2 + 4 + titleBytes.size + 4 + bodyBytes.size + 4 + sizes.sum())
            writer.byte(5)
            writer.byte(format.ordinal)
            writer.sized(titleBytes)
            writer.sized(bodyBytes)
            writer.count(attachments.size)
            attachments.forEach { writer.attachment(it) }
            val bytes = attachmentControl(session, writer.bytes)
            return try { decodePrivateNote(bytes) } finally { bytes.fill(0) }
        } finally {
            titleBytes.fill(0)
            bodyBytes.fill(0)
        }
    }

    private fun requireCurrentAbi() {
        if (ChurNative.abiVersionMajor() != 7) {
            throw ChurFailure(ChurStatus.ABI_INCOMPATIBLE, "native ABI 7 is required")
        }
    }

    fun beginPrivateNoteExport(session: SessionHandle, id: ByteArray, expectedRevision: Long, destinationFd: Int): OperationHandle {
        requireCurrentAbi()
        require(id.size == 16 && expectedRevision > 0)
        val out = LongArray(1)
        ChurFailure.check(ChurNative.privateNoteExportBegin(session.raw, id, expectedRevision, destinationFd, out), "export private note")
        return OperationHandle(out[0])
    }

    fun beginPrivateNoteAttachmentExport(
        session: SessionHandle,
        id: ByteArray,
        expectedRevision: Long,
        attachmentId: ByteArray,
        destinationFd: Int,
    ): OperationHandle {
        requireCurrentAbi()
        require(id.size == 16 && attachmentId.size == 16 && expectedRevision > 0)
        val out = LongArray(1)
        ChurFailure.check(
            ChurNative.privateNoteAttachmentExportBegin(session.raw, id, expectedRevision, attachmentId, destinationFd, out),
            "export private note attachment",
        )
        return OperationHandle(out[0])
    }

    fun createTag(
        session: SessionHandle,
        name: String,
    ): ByteArray {
        val out = ByteArray(ID_LENGTH)
        ChurFailure.check(ChurNative.tagCreate(session.raw, name, out), "create tag")
        return out
    }

    fun tags(session: SessionHandle): List<TagSummary> {
        var capacity = TAG_LIST_CAPACITY
        while (true) {
            val result = withChurBuffer(capacity) { buffer ->
                val written = IntArray(1)
                val status = ChurNative.tagList(session.raw, buffer, written)
                if (status == 0) return@withChurBuffer decodeTagList(buffer.copyOut(written[0]), written[0])
                if (status == ChurStatus.RESOURCE_LIMIT_EXCEEDED.value && written[0] > capacity) {
                    capacity = written[0]
                    return@withChurBuffer null
                }
                ChurFailure.check(status, "tag list")
                null
            }
            if (result != null) return result
        }
    }

    fun setObjectTag(
        session: SessionHandle,
        tagId: ByteArray,
        objectId: ByteArray,
        tagged: Boolean,
    ) {
        ChurFailure.check(ChurNative.objectSetTag(session.raw, tagId, objectId, tagged), "set tag")
    }

    fun applyTagSelection(session: SessionHandle, tagId: ByteArray?, newName: String,
                          objectIds: List<ByteArray>, tagged: Boolean): ByteArray {
        val output = ByteArray(ID_LENGTH)
        ChurFailure.check(ChurNative.tagApplySelection(session.raw, tagId ?: ByteArray(ID_LENGTH),
            newName, packSelection(objectIds), tagged, output), "apply tag selection")
        return output
    }

    fun renameTag(session: SessionHandle, tagId: ByteArray, name: String) {
        ChurFailure.check(ChurNative.tagRename(session.raw, tagId, name), "rename tag")
    }

    fun deleteTag(session: SessionHandle, tagId: ByteArray) {
        ChurFailure.check(ChurNative.tagDelete(session.raw, tagId), "delete tag")
    }

    private fun packSelection(objectIds: List<ByteArray>): ByteArray {
        require(objectIds.isNotEmpty() && objectIds.size <= 1_000_000)
        require(objectIds.all { it.size == ID_LENGTH })
        return ByteArray(objectIds.size * ID_LENGTH).also { packed ->
            objectIds.forEachIndexed { index, id -> id.copyInto(packed, index * ID_LENGTH) }
        }
    }

    fun putDerived(
        session: SessionHandle,
        objectId: ByteArray,
        kind: StreamKind,
        width: Int,
        height: Int,
        bytes: ByteArray,
    ) {
        withChurBuffer(bytes.size) { buffer ->
            buffer.copyIn(bytes)
            ChurFailure.check(
                ChurNative.derivedPut(
                    session.raw,
                    objectId,
                    kind.code,
                    width,
                    height,
                    buffer,
                    bytes.size,
                ),
                "put derived asset",
            )
        }
    }

    fun readDerived(
        session: SessionHandle,
        objectId: ByteArray,
        kind: StreamKind,
    ): ByteArray =
        withChurBuffer(DERIVED_CAPACITY) { buffer ->
            val written = IntArray(1)
            ChurFailure.check(
                ChurNative.derivedRead(session.raw, objectId, kind.code, buffer, written),
                "read derived asset",
            )
            buffer.copyOut(written[0])
        }

    fun openReader(
        session: SessionHandle,
        objectId: ByteArray,
        kind: StreamKind,
    ): ReaderHandle =
        handleOf("open reader") { out ->
            ChurNative.objectReaderOpen(session.raw, objectId, kind.code, out)
        }.let(::ReaderHandle)

    fun readerSize(reader: ReaderHandle): Long {
        val out = LongArray(1)
        ChurFailure.check(ChurNative.objectReaderSize(reader.raw, out), "reader size")
        return out[0]
    }

    fun readerContentInfo(reader: ReaderHandle): ContentInfo {
        val numbers = LongArray(4)
        val contentType = ByteArray(64)
        ChurFailure.check(
            ChurNative.objectReaderContentInfo(reader.raw, numbers, contentType),
            "content info",
        )
        val terminator = contentType.indexOfFirst { it.toInt() == 0 }
        val length = if (terminator < 0) contentType.size else terminator
        return ContentInfo(
            plaintextSize = numbers[0],
            mediaKind = numbers[1].toInt(),
            byteRangeSupported = numbers[2] == 1L,
            complete = numbers[3] == 1L,
            contentType = contentType.decodeToString(0, length),
        )
    }

    fun readRange(
        reader: ReaderHandle,
        offset: Long,
        length: Int,
    ): ByteArray {
        val out = ByteArray(length)
        try {
            fillRange(reader, offset, length, out)
        } catch (failure: Throwable) {
            out.fill(0)
            throw failure
        }
        return out
    }

    private fun fillRange(
        reader: ReaderHandle,
        offset: Long,
        length: Int,
        out: ByteArray,
    ) {
        withChurBuffer(length) { buffer ->
            val written = IntArray(1)
            var at = 0
            while (at < length) {
                ChurFailure.check(
                    ChurNative.objectReaderReadAt(reader.raw, offset + at, buffer, 0, written),
                    "read at",
                )
                if (written[0] == 0) break
                val take = minOf(written[0], length - at)
                val chunk = buffer.copyOut(take)
                try {
                    chunk.copyInto(out, at)
                } finally {
                    chunk.fill(0)
                }
                at += take
            }
            if (at < length) {
                throw ChurFailure(ChurStatus.OBJECT_INCOMPLETE, "the range ended early")
            }
        }
    }

    fun readInto(
        reader: ReaderHandle,
        destination: ChurBuffer,
        sourceOffset: Long = 0,
    ) {
        require(sourceOffset >= 0 && sourceOffset <= Long.MAX_VALUE - destination.capacityBytes)
        val length = destination.capacityBytes
        val written = IntArray(1)
        var at = 0
        while (at < length) {
            ChurFailure.check(
                ChurNative.objectReaderReadAt(reader.raw, sourceOffset + at, destination, at, written),
                "read at",
            )
            if (written[0] == 0) break
            at += written[0]
        }
        if (at < length) {
            throw ChurFailure(ChurStatus.OBJECT_INCOMPLETE, "the range ended early")
        }
    }

    fun verifyComplete(reader: ReaderHandle): Int {
        val out = IntArray(1)
        ChurFailure.check(ChurNative.objectReaderVerifyComplete(reader.raw, out), "verify")
        return out[0]
    }

    fun closeReader(reader: ReaderHandle) {
        ChurFailure.check(ChurNative.objectReaderClose(reader.raw), "reader close")
    }

    fun beginImport(
        session: SessionHandle,
        sourceFd: Int,
        request: ImportRequest,
    ): OperationHandle {
        require(request.requestedObjectId == null || request.requestedObjectId.size == ID_LENGTH)
        return handleOf("import begin") { out ->
            ChurNative.importBegin(
                session.raw,
                sourceFd,
                request.seekable,
                request.mediaClass,
                request.width,
                request.height,
                request.durationMs,
                request.knownLength ?: -1L,
                request.captureTimeMs ?: -1L,
                request.contentType,
                request.originalFilename,
                request.requestedObjectId,
                out,
            )
        }.let(::OperationHandle)
    }

    fun beginExport(
        session: SessionHandle,
        objectId: ByteArray,
        destinationFd: Int,
    ): OperationHandle =
        handleOf("export begin") { out ->
            ChurNative.exportBegin(session.raw, objectId, destinationFd, out)
        }.let(::OperationHandle)

    fun beginBackup(
        session: SessionHandle,
        destinationFd: Int,
    ): OperationHandle =
        handleOf("backup create") { out ->
            ChurNative.backupCreate(session.raw, destinationFd, out)
        }.let(::OperationHandle)

    fun beginRestore(
        runtime: RuntimeHandle,
        sourceFd: Int,
        password: ByteArray,
    ): OperationHandle =
        handleOf("backup restore") { out ->
            ChurNative.backupRestore(runtime.raw, sourceFd, password, out)
        }.let(::OperationHandle)

    fun beginIntegrityScan(
        session: SessionHandle,
        objectId: ByteArray?,
    ): OperationHandle =
        handleOf("scan begin") { out ->
            ChurNative.integrityScanBegin(session.raw, objectId, out)
        }.let(::OperationHandle)

    fun beginReencryption(session: SessionHandle): OperationHandle =
        handleOf("reencryption begin") { out ->
            ChurNative.reencryptionBegin(session.raw, out)
        }.let(::OperationHandle)

    fun reencryptionCounts(session: SessionHandle): ReencryptionCounts {
        val counts = LongArray(2)
        ChurFailure.check(ChurNative.reencryptionCounts(session.raw, counts), "reencryption counts")
        return ReencryptionCounts(pending = counts[0], failed = counts[1])
    }

    fun poll(operation: OperationHandle): OperationProgress {
        val counts = LongArray(2)
        val states = IntArray(4)
        val objectId = ByteArray(16)
        ChurFailure.check(ChurNative.operationPoll(operation.raw, counts, states, objectId), "poll")
        return OperationProgress(
            processed = counts[0],
            total = counts[1],
            kind = states[0],
            stage = states[1],
            terminal = states[2] == 1,
            status = states[3],
            objectId = objectId,
        )
    }

    fun cancel(operation: OperationHandle) {
        ChurFailure.check(ChurNative.operationCancel(operation.raw), "cancel")
    }

    fun closeOperation(operation: OperationHandle) {
        ChurFailure.check(ChurNative.operationClose(operation.raw), "operation close")
    }

    private inline fun handleOf(
        where: String,
        body: (LongArray) -> Int,
    ): Long {
        val out = LongArray(1)
        ChurFailure.check(body(out), where)
        return out[0]
    }

    private inline fun phraseOf(
        where: String,
        body: (ChurBuffer, IntArray) -> Int,
    ): String =
        withChurBuffer(RECOVERY_PHRASE_MAX) { buffer ->
            val written = IntArray(1)
            ChurFailure.check(body(buffer, written), where)
            buffer.copyOut(written[0]).decodeToString()
        }

    private inline fun secretOf(
        where: String,
        body: (ByteArray) -> Int,
    ): ByteArray {
        val out = ByteArray(SECRET_LENGTH)
        val code = body(out)
        if (code != 0) {
            out.fill(0)
            ChurFailure.check(code, where)
        }
        return out
    }

    private const val FACTOR_PASSWORD = 1

    private const val FACTOR_RECOVERY = 2

    private const val FACTOR_DEVICE = 3

    private const val FACTOR_KEYSTORE = 4

    private const val KEYSTORE_ENROLLMENT_CAPACITY = 4 + 64 + 4 + 160 + 32

    private const val KEYSTORE_MATERIAL_CAPACITY = 4 + 2 * (4 + 64 + 4 + 160 + 12 + 48)

    private const val SHARING_IDENTITY_CAPACITY = 4 * 1024

    private const val SHARING_OVERVIEW_CAPACITY = 512 * 1024

    private const val SHARING_RECIPIENT_CAPACITY = 128

    private const val PREPARED_SHARE_CAPACITY = 16 * 1024

    private const val SHARING_BUNDLE_CAPACITY = 16 * 1024 * 1024

    private const val DEFAULT_PAGE_LIMIT = 200

    private const val SLOT_LIST_CAPACITY = 4 + 16 * 25

    private const val ALBUM_LIST_CAPACITY = 64 * 1024

    private const val TAG_LIST_CAPACITY = 64 * 1024

    private const val DETAIL_CAPACITY = 96 * 1024

    private const val DERIVED_CAPACITY = 8 * 1024 * 1024
}

enum class SyncRecordKind(
    internal val code: Int,
) {
    OPERATION(1),
    CHECKPOINT(2),
    OPERATION_PAGE(3),
}

data class SyncProcessReport(
    val applied: Long,
    val duplicates: Long,
    val pending: Long,
    val rejected: Long,
    val firstRejection: Int,
)

data class SyncForkState(
    val detected: Long,
    val acknowledged: Long,
)

data class NativeHandshake(
    val major: Int,
    val minor: Int,
    val capabilities: Long,
    val objectFormatMin: Int,
    val objectFormatMax: Int,
    val keySlotFormatMin: Int,
    val keySlotFormatMax: Int,
    val buildFlavor: Int,
)

data class ContentInfo(
    val plaintextSize: Long,
    val contentType: String,
    val mediaKind: Int,
    val byteRangeSupported: Boolean,
    val complete: Boolean,
)

data class OperationProgress(
    val processed: Long,
    val total: Long,
    val kind: Int,
    val stage: Int,
    val terminal: Boolean,
    val status: Int,
    val objectId: ByteArray = ByteArray(16),
) {
    fun importedObjectId(): ByteArray? = objectId.takeIf { id -> id.any { byte -> byte != 0.toByte() } }

    override fun equals(other: Any?): Boolean =
        other is OperationProgress &&
            processed == other.processed &&
            total == other.total &&
            kind == other.kind &&
            stage == other.stage &&
            terminal == other.terminal &&
            status == other.status &&
            objectId.contentEquals(other.objectId)

    override fun hashCode(): Int =
        processed.hashCode() * 31 + total.hashCode() * 31 + kind * 31 + stage * 31 +
            terminal.hashCode() * 31 + status * 31 + objectId.contentHashCode()
}

enum class LockReason(
    val code: Int,
) {
    USER(1),

    TIMEOUT(2),

    BACKGROUND(3),

    PANIC(4),
}

enum class QueryScope(
    val code: Int,
) {
    TIMELINE(1),

    ALBUM(2),

    FAVORITES(3),

    TAG(4),

    SEARCH(5),

    QUARANTINE(6),
    TRASH(7),
}

enum class QuerySort(
    val code: Int,
) {
    CAPTURE_DESC(1),

    CAPTURE_ASC(2),

    IMPORT_DESC(3),
    ALBUM_MANUAL(4),
}

enum class StreamKind(
    val code: Int,
) {
    ORIGINAL(1),

    THUMBNAIL(2),

    GRID_PREVIEW(3),

    SCREEN_PREVIEW(4),

    VIDEO_POSTER(5),

    AUDIO_WAVEFORM(6),

    COMPATIBLE_VIDEO(10),

    VIDEO_STORYBOARD(11),
}

data class ObjectQuery(
    val scope: QueryScope = QueryScope.TIMELINE,
    val sort: QuerySort = QuerySort.CAPTURE_DESC,
    val kinds: Int = 0,
    val limit: Int = 0,
    val scopeId: ByteArray? = null,
    val terms: String? = null,
    val cursor: ByteArray? = null,
) {
    override fun equals(other: Any?): Boolean =
        other is ObjectQuery && scope == other.scope && sort == other.sort &&
            kinds == other.kinds && limit == other.limit && terms == other.terms

    override fun hashCode(): Int = scope.hashCode() * 31 + (terms?.hashCode() ?: 0)
}

data class ImportRequest(
    val contentType: String,
    val seekable: Boolean,
    val mediaClass: Int,
    val width: Int = 0,
    val height: Int = 0,
    val durationMs: Long = 0,
    val knownLength: Long? = null,
    val captureTimeMs: Long? = null,
    val originalFilename: String? = null,
    val requestedObjectId: ByteArray? = null,
)

data class ReencryptionCounts(
    val pending: Long,
    val failed: Long,
)
