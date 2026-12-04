@file:OptIn(ExperimentalForeignApi::class)

package dev.po4yka.chur.ffi

import dev.po4yka.chur.native.ChurContentInfoV1
import dev.po4yka.chur.native.ChurCreateRequestV1
import dev.po4yka.chur.native.ChurImportRequestV2
import dev.po4yka.chur.native.ChurObjectRefV1
import dev.po4yka.chur.native.ChurProgressV1
import dev.po4yka.chur.native.ChurQueryV1
import dev.po4yka.chur.native.ChurRuntimeConfigV1
import dev.po4yka.chur.native.ChurScanRequestV1
import dev.po4yka.chur.native.ChurSyncReportV1
import dev.po4yka.chur.native.ChurUnlockRequestV1
import dev.po4yka.chur.native.chur_content_index_candidates
import dev.po4yka.chur.native.chur_content_index_put
import dev.po4yka.chur.native.chur_content_index_clear
import dev.po4yka.chur.native.chur_private_notes_query
import dev.po4yka.chur.native.chur_private_note_get
import dev.po4yka.chur.native.chur_private_note_save
import dev.po4yka.chur.native.chur_private_note_change
import dev.po4yka.chur.native.chur_private_note_export_begin
import dev.po4yka.chur.native.chur_private_note_attachments
import dev.po4yka.chur.native.chur_private_note_attachment_export_begin
import dev.po4yka.chur.native.chur_external_archive_begin
import dev.po4yka.chur.native.chur_selective_export_begin
import dev.po4yka.chur.native.chur_selective_import_begin
import dev.po4yka.chur.native.chur_abi_version_major
import dev.po4yka.chur.native.chur_abi_version_minor
import dev.po4yka.chur.native.chur_album_create
import dev.po4yka.chur.native.chur_album_rename
import dev.po4yka.chur.native.chur_album_delete
import dev.po4yka.chur.native.chur_album_move
import dev.po4yka.chur.native.chur_album_move_member
import dev.po4yka.chur.native.chur_album_list
import dev.po4yka.chur.native.chur_album_set_membership
import dev.po4yka.chur.native.chur_album_remove_objects
import dev.po4yka.chur.native.chur_album_place_objects
import dev.po4yka.chur.native.chur_favorites_set
import dev.po4yka.chur.native.chur_tag_apply_selection
import dev.po4yka.chur.native.chur_tag_rename
import dev.po4yka.chur.native.chur_tag_delete
import dev.po4yka.chur.native.chur_backup_create
import dev.po4yka.chur.native.chur_backup_restore
import dev.po4yka.chur.native.chur_build_flavor
import dev.po4yka.chur.native.chur_capabilities
import dev.po4yka.chur.native.chur_catalog_query
import dev.po4yka.chur.native.chur_derived_put
import dev.po4yka.chur.native.chur_derived_read
import dev.po4yka.chur.native.chur_export_begin
import dev.po4yka.chur.native.chur_handle_tVar
import dev.po4yka.chur.native.chur_import_begin
import dev.po4yka.chur.native.chur_integrity_scan_begin
import dev.po4yka.chur.native.chur_reencryption_begin
import dev.po4yka.chur.native.chur_reencryption_counts
import dev.po4yka.chur.native.chur_key_slot_format_max
import dev.po4yka.chur.native.chur_key_slot_format_min
import dev.po4yka.chur.native.chur_object_delete
import dev.po4yka.chur.native.chur_trash_set
import dev.po4yka.chur.native.chur_trash_empty
import dev.po4yka.chur.native.chur_trash_restore_all
import dev.po4yka.chur.native.chur_object_format_max
import dev.po4yka.chur.native.chur_object_format_min
import dev.po4yka.chur.native.chur_object_metadata
import dev.po4yka.chur.native.chur_object_reader_close
import dev.po4yka.chur.native.chur_object_reader_content_info
import dev.po4yka.chur.native.chur_object_reader_open
import dev.po4yka.chur.native.chur_object_reader_read_at
import dev.po4yka.chur.native.chur_object_reader_size
import dev.po4yka.chur.native.chur_object_reader_verify_complete
import dev.po4yka.chur.native.chur_object_set_favorite
import dev.po4yka.chur.native.chur_object_set_tag
import dev.po4yka.chur.native.chur_operation_cancel
import dev.po4yka.chur.native.chur_operation_close
import dev.po4yka.chur.native.chur_operation_poll
import dev.po4yka.chur.native.chur_runtime_close
import dev.po4yka.chur.native.chur_runtime_open
import dev.po4yka.chur.native.chur_session_close
import dev.po4yka.chur.native.chur_sharing_accept
import dev.po4yka.chur.native.chur_sharing_publication
import dev.po4yka.chur.native.chur_sharing_author
import dev.po4yka.chur.native.chur_sharing_receive
import dev.po4yka.chur.native.chur_sharing_download_append
import dev.po4yka.chur.native.chur_sharing_download_finish
import dev.po4yka.chur.native.chur_sharing_download_offset
import dev.po4yka.chur.native.chur_sharing_identity
import dev.po4yka.chur.native.chur_sharing_overview
import dev.po4yka.chur.native.chur_sharing_inspect_enrollment
import dev.po4yka.chur.native.chur_sharing_prepare
import dev.po4yka.chur.native.chur_sharing_prepare_device
import dev.po4yka.chur.native.chur_sharing_revoke
import dev.po4yka.chur.native.chur_status_is_known
import dev.po4yka.chur.native.chur_sync_fork_acknowledge
import dev.po4yka.chur.native.chur_sync_fork_state
import dev.po4yka.chur.native.chur_sync_process
import dev.po4yka.chur.native.chur_sync_stage
import dev.po4yka.chur.native.chur_tag_create
import dev.po4yka.chur.native.chur_tag_list
import dev.po4yka.chur.native.chur_vault_add_device_slot
import dev.po4yka.chur.native.chur_vault_add_recovery_slot
import dev.po4yka.chur.native.chur_vault_change_password
import dev.po4yka.chur.native.chur_vault_create_begin
import dev.po4yka.chur.native.chur_vault_creation_abandon
import dev.po4yka.chur.native.chur_vault_creation_activate
import dev.po4yka.chur.native.chur_vault_creation_add_recovery_slot
import dev.po4yka.chur.native.chur_vault_keystore_begin
import dev.po4yka.chur.native.chur_vault_keystore_commit
import dev.po4yka.chur.native.chur_vault_keystore_material
import dev.po4yka.chur.native.chur_vault_lock
import dev.po4yka.chur.native.chur_vault_platform_slot_identifier
import dev.po4yka.chur.native.chur_vault_present
import dev.po4yka.chur.native.chur_vault_recovery_begin
import dev.po4yka.chur.native.chur_vault_recovery_commit
import dev.po4yka.chur.native.chur_vault_remove_slot
import dev.po4yka.chur.native.chur_vault_slots
import dev.po4yka.chur.native.chur_vault_unlock
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.MemScope
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.ULongVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.plus
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value

internal actual object ChurNative {
    actual fun abiVersionMajor(): Int = chur_abi_version_major().toInt()

    actual fun abiVersionMinor(): Int = chur_abi_version_minor().toInt()

    actual fun capabilities(): Long = chur_capabilities().toLong()

    actual fun objectFormatMin(): Int = chur_object_format_min().toInt()

    actual fun objectFormatMax(): Int = chur_object_format_max().toInt()

    actual fun keySlotFormatMin(): Int = chur_key_slot_format_min().toInt()

    actual fun keySlotFormatMax(): Int = chur_key_slot_format_max().toInt()

    actual fun buildFlavor(): Int = chur_build_flavor().toInt()

    actual fun statusIsKnown(value: Int): Boolean = chur_status_is_known(value)

    actual fun runtimeOpen(
        root: String,
        outRuntime: LongArray,
    ): Int =
        memScoped {
            val bytes = root.encodeToByteArray()
            bytes.pinnedPointer { pointer ->
                val config = alloc<ChurRuntimeConfigV1>()
                config.root_path = pointer
                config.root_path_length = bytes.size.toUInt()
                handleCall(outRuntime) { out -> chur_runtime_open(config.ptr, out) }
            }
        }

    actual fun runtimeClose(runtime: Long): Int = chur_runtime_close(runtime.toULong())

    actual fun syncStage(
        runtime: Long,
        vaultId: ByteArray,
        kind: Int,
        stagedAtMs: Long,
        record: ChurBuffer,
        length: Int,
    ): Int =
        vaultId.pinnedPointer { vaultPointer ->
            chur_sync_stage(
                runtime.toULong(),
                vaultPointer,
                kind.toUByte(),
                stagedAtMs.toULong(),
                record.pointer,
                length.toUInt(),
            )
        }

    actual fun syncProcess(
        session: Long,
        nowMs: Long,
        outCounts: LongArray,
        outStatus: IntArray,
    ): Int =
        memScoped {
            val report = alloc<ChurSyncReportV1>()
            val status = chur_sync_process(session.toULong(), nowMs.toULong(), report.ptr)
            if (status == 0) {
                outCounts[0] = report.applied.toLong()
                outCounts[1] = report.duplicates.toLong()
                outCounts[2] = report.pending.toLong()
                outCounts[3] = report.rejected.toLong()
                outStatus[0] = report.first_rejection
            }
            status
        }

    actual fun devicePairingPrepare(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int = memScoped {
        writtenCall(outWritten) { written ->
            dev.po4yka.chur.native.chur_device_pairing_prepare(session.toULong(), input.pointer, length.toUInt(), destination.pointer, destination.size.toULong(), written)
        }
    }

    actual fun devicePairingInspect(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int = memScoped {
        writtenCall(outWritten) { written ->
            dev.po4yka.chur.native.chur_device_pairing_inspect(session.toULong(), input.pointer, length.toUInt(), destination.pointer, destination.size.toULong(), written)
        }
    }

    actual fun devicePairingApprove(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int = memScoped {
        writtenCall(outWritten) { written ->
            dev.po4yka.chur.native.chur_device_pairing_approve(session.toULong(), input.pointer, length.toUInt(), destination.pointer, destination.size.toULong(), written)
        }
    }

    actual fun devicePairingStart(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int = memScoped {
        writtenCall(outWritten) { written ->
            dev.po4yka.chur.native.chur_device_pairing_start(session.toULong(), input.pointer, length.toUInt(), destination.pointer, destination.size.toULong(), written)
        }
    }

    actual fun devicePairingFinish(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int = memScoped {
        writtenCall(outWritten) { written ->
            dev.po4yka.chur.native.chur_device_pairing_finish(session.toULong(), input.pointer, length.toUInt(), destination.pointer, destination.size.toULong(), written)
        }
    }

    actual fun devicePairingCheckpoint(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int = memScoped {
        writtenCall(outWritten) { written ->
            dev.po4yka.chur.native.chur_device_pairing_checkpoint(session.toULong(), input.pointer, length.toUInt(), destination.pointer, destination.size.toULong(), written)
        }
    }

    actual fun devicePairingOverview(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int = memScoped {
        writtenCall(outWritten) { written ->
            dev.po4yka.chur.native.chur_device_pairing_overview(session.toULong(), input.pointer, length.toUInt(), destination.pointer, destination.size.toULong(), written)
        }
    }

    actual fun devicePairingRevoke(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int = memScoped {
        writtenCall(outWritten) { written ->
            dev.po4yka.chur.native.chur_device_pairing_revoke(session.toULong(), input.pointer, length.toUInt(), destination.pointer, destination.size.toULong(), written)
        }
    }

    actual fun ownSyncCollections(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int = memScoped {
        writtenCall(outWritten) { written ->
            dev.po4yka.chur.native.chur_own_sync_collections(session.toULong(), input.pointer, length.toUInt(), destination.pointer, destination.size.toULong(), written)
        }
    }

    actual fun peerCall(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int = memScoped {
        writtenCall(outWritten) { written ->
            dev.po4yka.chur.native.chur_peer_call(session.toULong(), input.pointer, length.toUInt(), destination.pointer, destination.size.toULong(), written)
        }
    }

    actual fun ownSyncOperations(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int = memScoped {
        writtenCall(outWritten) { written ->
            dev.po4yka.chur.native.chur_own_sync_operations(session.toULong(), input.pointer, length.toUInt(), destination.pointer, destination.size.toULong(), written)
        }
    }

    actual fun ownSyncPlan(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int = memScoped {
        writtenCall(outWritten) { written ->
            dev.po4yka.chur.native.chur_own_sync_plan(session.toULong(), input.pointer, length.toUInt(), destination.pointer, destination.size.toULong(), written)
        }
    }

    actual fun ownSyncAuthor(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int = memScoped {
        writtenCall(outWritten) { written ->
            dev.po4yka.chur.native.chur_own_sync_author(session.toULong(), input.pointer, length.toUInt(), destination.pointer, destination.size.toULong(), written)
        }
    }

    actual fun syncHeads(session: Long, destination: ChurBuffer, outWritten: IntArray): Int = memScoped {
        writtenCall(outWritten) { written ->
            dev.po4yka.chur.native.chur_sync_heads(session.toULong(), destination.pointer, destination.size.toULong(), written)
        }
    }

    actual fun syncForkState(
        session: Long,
        outCounts: LongArray,
    ): Int =
        memScoped {
            val detected = alloc<ULongVar>()
            val acknowledged = alloc<ULongVar>()
            val status = chur_sync_fork_state(session.toULong(), detected.ptr, acknowledged.ptr)
            if (status == 0) {
                outCounts[0] = detected.value.toLong()
                outCounts[1] = acknowledged.value.toLong()
            }
            status
        }

    actual fun syncForkAcknowledge(session: Long): Int = chur_sync_fork_acknowledge(session.toULong())

    actual fun vaultPresent(
        runtime: Long,
        outPresent: ByteArray,
    ): Int =
        memScoped {
            val present = alloc<UByteVar>()
            val status = chur_vault_present(runtime.toULong(), present.ptr)
            if (status == 0) outPresent[0] = present.value.toByte()
            status
        }

    actual fun vaultCreateBegin(
        runtime: Long,
        password: ByteArray,
        memoryKib: Int,
        iterations: Int,
        parallelism: Int,
        outCreation: LongArray,
    ): Int =
        memScoped {
            password.pinnedPointer { pointer ->
                val request = alloc<ChurCreateRequestV1>()
                request.password = pointer
                request.password_length = password.size.toUInt()
                request.memory_kib = memoryKib.toUInt()
                request.iterations = iterations.toUInt()
                request.parallelism = parallelism.toUInt()
                handleCall(outCreation) { out ->
                    chur_vault_create_begin(runtime.toULong(), request.ptr, out)
                }
            }
        }

    actual fun vaultCreationAddRecoverySlot(
        creation: Long,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int =
        memScoped {
            writtenCall(outWritten) { written ->
                chur_vault_creation_add_recovery_slot(
                    creation.toULong(),
                    destination.pointer,
                    destination.size.toULong(),
                    written,
                )
            }
        }

    actual fun vaultCreationActivate(
        creation: Long,
        outSession: LongArray,
    ): Int =
        memScoped {
            handleCall(outSession) { out -> chur_vault_creation_activate(creation.toULong(), out) }
        }

    actual fun vaultCreationAbandon(creation: Long): Int = chur_vault_creation_abandon(creation.toULong())

    actual fun vaultUnlock(
        runtime: Long,
        factor: Int,
        secret: ByteArray,
        outSession: LongArray,
    ): Int =
        memScoped {
            secret.pinnedPointer { pointer ->
                val request = alloc<ChurUnlockRequestV1>()
                request.factor = factor.toUByte()
                request.secret = pointer
                request.secret_length = secret.size.toUInt()
                handleCall(outSession) { out -> chur_vault_unlock(runtime.toULong(), request.ptr, out) }
            }
        }

    actual fun vaultLock(
        session: Long,
        reason: Int,
    ): Int = chur_vault_lock(session.toULong(), reason.toUInt())

    actual fun sessionClose(session: Long): Int = chur_session_close(session.toULong())

    actual fun sharingIdentity(
        session: Long,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int =
        memScoped {
            writtenCall(outWritten) { written ->
                chur_sharing_identity(
                    session.toULong(),
                    destination.pointer,
                    destination.size.toULong(),
                    written,
                )
            }
        }

    actual fun sharingOverview(
        session: Long,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int = memScoped {
        writtenCall(outWritten) { written ->
            chur_sharing_overview(session.toULong(), destination.pointer, destination.size.toULong(), written)
        }
    }

    actual fun sharingInspectEnrollment(
        enrollment: ByteArray,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int = memScoped {
        enrollment.pinnedPointer { input ->
            writtenCall(outWritten) { written ->
                chur_sharing_inspect_enrollment(input, enrollment.size.toUInt(),
                    destination.pointer, destination.size.toULong(), written)
            }
        }
    }

    actual fun sharingPrepare(
        session: Long,
        collectionId: ByteArray,
        recipientEnrollment: ByteArray,
        permissions: Int,
        fingerprintVerified: Boolean,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int =
        memScoped {
            collectionId.pinnedPointer { collection ->
                recipientEnrollment.pinnedPointer { enrollment ->
                    writtenCall(outWritten) { written ->
                        chur_sharing_prepare(
                            session.toULong(),
                            collection,
                            enrollment,
                            recipientEnrollment.size.toUInt(),
                            permissions.toUByte(),
                            if (fingerprintVerified) 1u.toUByte() else 0u.toUByte(),
                            destination.pointer,
                            destination.size.toULong(),
                            written,
                        )
                    }
                }
            }
        }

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
        memScoped {
            collectionId.pinnedPointer { collection ->
                recipientDeviceId.pinnedPointer { recipientDevice ->
                    writtenCall(outWritten) { written ->
                        chur_sharing_prepare_device(
                            session.toULong(),
                            collection,
                            recipientEvidence.pointer,
                            recipientEvidenceLength.toUInt(),
                            recipientDevice,
                            permissions.toUByte(),
                            if (fingerprintVerified) 1u.toUByte() else 0u.toUByte(),
                            destination.pointer,
                            destination.size.toULong(),
                            written,
                        )
                    }
                }
            }
        }

    actual fun sharingAccept(
        session: Long,
        bundle: ChurBuffer,
        length: Int,
    ): Int = chur_sharing_accept(session.toULong(), bundle.pointer, length.toUInt())

    actual fun sharingPublication(
        session: Long,
        collectionId: ByteArray,
        afterObjectId: ByteArray,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int = collectionId.pinnedPointer { collection ->
        afterObjectId.pinnedPointer { after ->
            memScoped {
                writtenCall(outWritten) { written ->
                    chur_sharing_publication(
                        session.toULong(), collection, after,
                        destination.pointer, destination.size.toULong(), written,
                    )
                }
            }
        }
    }

    actual fun sharingAuthor(
        session: Long,
        collectionId: ByteArray,
        objectId: ByteArray,
        storeId: ByteArray,
        expectedLength: Long,
        expectedSha256: ByteArray,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int = collectionId.pinnedPointer { collection ->
        objectId.pinnedPointer { objectPointer ->
            storeId.pinnedPointer { storePointer ->
                expectedSha256.pinnedPointer { sha ->
                    memScoped {
                        writtenCall(outWritten) { written ->
                            chur_sharing_author(
                                session.toULong(), collection, objectPointer, storePointer,
                                expectedLength.toULong(), sha,
                                destination.pointer, destination.size.toULong(), written,
                            )
                        }
                    }
                }
            }
        }
    }

    actual fun objectKeyRequest(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int = memScoped {
        writtenCall(outWritten) { written ->
            dev.po4yka.chur.native.chur_object_key_request(session.toULong(), input.pointer, length.toUInt(),
                destination.pointer, destination.size.toULong(), written)
        }
    }

    actual fun objectKeyAccept(session: Long, input: ChurBuffer, length: Int, destination: ChurBuffer, outWritten: IntArray): Int = memScoped {
        writtenCall(outWritten) { written ->
            dev.po4yka.chur.native.chur_object_key_accept(session.toULong(), input.pointer, length.toUInt(),
                destination.pointer, destination.size.toULong(), written)
        }
    }

    actual fun sharingOutbound(session: Long, afterCursor: Long, destination: ChurBuffer, outWritten: IntArray): Int = memScoped {
        writtenCall(outWritten) { written ->
            dev.po4yka.chur.native.chur_sharing_outbound(session.toULong(), afterCursor.toULong(),
                destination.pointer, destination.size.toULong(), written)
        }
    }

    actual fun sharingReceive(
        session: Long,
        bundle: ChurBuffer,
        bundleLength: Int,
        operations: ChurBuffer,
        operationsLength: Int,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int = memScoped {
        writtenCall(outWritten) { written ->
            chur_sharing_receive(
                session.toULong(), bundle.pointer, bundleLength.toUInt(),
                operations.pointer, operationsLength.toUInt(),
                destination.pointer, destination.size.toULong(), written,
            )
        }
    }

    actual fun sharingDownloadOffset(
        session: Long,
        collectionId: ByteArray,
        objectId: ByteArray,
        outOffset: LongArray,
    ): Int = collectionId.pinnedPointer { collection ->
        objectId.pinnedPointer { objectPointer ->
            memScoped {
                val offset = alloc<ULongVar>()
                val status = chur_sharing_download_offset(session.toULong(), collection, objectPointer, offset.ptr)
                if (status == 0) outOffset[0] = offset.value.toLong()
                status
            }
        }
    }

    actual fun sharingDownloadAppend(
        session: Long,
        collectionId: ByteArray,
        objectId: ByteArray,
        offset: Long,
        bytes: ChurBuffer,
        length: Int,
    ): Int = collectionId.pinnedPointer { collection ->
        objectId.pinnedPointer { objectPointer ->
            chur_sharing_download_append(
                session.toULong(), collection, objectPointer, offset.toULong(),
                bytes.pointer, length.toUInt(),
            )
        }
    }

    actual fun sharingDownloadFinish(
        session: Long,
        collectionId: ByteArray,
        objectId: ByteArray,
        nowMs: Long,
    ): Int = collectionId.pinnedPointer { collection ->
        objectId.pinnedPointer { objectPointer ->
            chur_sharing_download_finish(
                session.toULong(), collection, objectPointer, nowMs.toULong(),
            )
        }
    }

    actual fun sharingRevoke(
        session: Long,
        collectionId: ByteArray,
        recipientVaultId: ByteArray,
        recipientDeviceId: ByteArray,
        acceptedAtMs: Long,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int =
        memScoped {
            collectionId.pinnedPointer { collection ->
                recipientVaultId.pinnedPointer { recipientVault ->
                    recipientDeviceId.pinnedPointer { recipientDevice ->
                        writtenCall(outWritten) { written ->
                            chur_sharing_revoke(
                                session.toULong(),
                                collection,
                                recipientVault,
                                recipientDevice,
                                acceptedAtMs.toULong(),
                                destination.pointer,
                                destination.size.toULong(),
                                written,
                            )
                        }
                    }
                }
            }
        }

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
    ): Int =
        memScoped {
            val termBytes = terms ?: ByteArray(0)
            termBytes.pinnedPointer { termPointer ->
                val query = alloc<ChurQueryV1>()
                query.scope = scope.toUByte()
                query.sort = sort.toUByte()
                query.kinds = kinds.toUShort()
                query.limit = limit.toUInt()
                query.scope_id.fill(scopeId)
                query.cursor_present = if (cursor != null) 1u else 0u
                query.cursor.fill(cursor ?: ByteArray(CURSOR_LENGTH))
                query.terms = termPointer
                query.terms_length = termBytes.size.toUInt()
                writtenCall(outWritten) { written ->
                    chur_catalog_query(
                        session.toULong(),
                        query.ptr,
                        destination.pointer,
                        destination.size.toULong(),
                        written,
                    )
                }
            }
        }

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
        memScoped {
            val typeBytes = contentType.encodeToByteArray()
            val nameBytes = originalFilename?.encodeToByteArray()
            typeBytes.pinnedPointer { typePointer ->
                (nameBytes ?: ByteArray(0)).pinnedPointer { namePointer ->
                    (requestedObjectId ?: ByteArray(0)).pinnedPointer { identityPointer ->
                        val request = alloc<ChurImportRequestV2>()
                        request.requested_object_id = if (requestedObjectId == null) null else identityPointer
                        request.reserved = 0u
                        repeat(7) { request.reserved_two[it] = 0u }
                        request.seekable = if (seekable) 1u else 0u
                        request.known_length_present = if (knownLength >= 0) 1u else 0u
                        request.media_class = mediaClass.toUByte()
                        request.width = width.toUInt()
                        request.height = height.toUInt()
                        request.duration_ms = maxOf(durationMs, 0L).toULong()
                        request.known_length = maxOf(knownLength, 0L).toULong()
                        request.capture_time_ms = maxOf(captureTimeMs, 0L).toULong()
                        request.capture_time_present = if (captureTimeMs >= 0) 1u else 0u
                        request.content_type = typePointer
                        request.content_type_length = typeBytes.size.toUInt()
                        request.original_filename = if (nameBytes == null) null else namePointer
                        request.original_filename_length = (nameBytes?.size ?: 0).toUInt()
                        handleCall(outImport) { out ->
                            chur_import_begin(session.toULong(), sourceFd, request.ptr, out)
                        }
                    }
                }
            }
        }

    actual fun exportBegin(
        session: Long,
        objectId: ByteArray,
        destinationFd: Int,
        outExport: LongArray,
    ): Int =
        memScoped {
            val reference = objectReference(objectId)
            handleCall(outExport) { out ->
                chur_export_begin(session.toULong(), reference.ptr, destinationFd, out)
            }
        }

    actual fun backupCreate(
        session: Long,
        destinationFd: Int,
        outOperation: LongArray,
    ): Int =
        memScoped {
            handleCall(outOperation) { out ->
                chur_backup_create(session.toULong(), destinationFd, out)
            }
        }

    actual fun backupRestore(
        runtime: Long,
        sourceFd: Int,
        password: ByteArray,
        outOperation: LongArray,
    ): Int =
        memScoped {
            password.pinnedPointer { pointer ->
                handleCall(outOperation) { out ->
                    chur_backup_restore(
                        runtime.toULong(),
                        sourceFd,
                        pointer,
                        password.size.toUInt(),
                        out,
                    )
                }
            }
        }

    actual fun integrityScanBegin(
        session: Long,
        objectId: ByteArray?,
        outScan: LongArray,
    ): Int =
        memScoped {
            val request = alloc<ChurScanRequestV1>()
            request.single_object = if (objectId != null) 1u else 0u
            request.object_id.fill(objectId ?: ByteArray(ID_LENGTH))
            handleCall(outScan) { out ->
                chur_integrity_scan_begin(session.toULong(), request.ptr, out)
            }
        }

    actual fun reencryptionBegin(
        session: Long,
        outOperation: LongArray,
    ): Int =
        memScoped {
            handleCall(outOperation) { out ->
                chur_reencryption_begin(session.toULong(), out)
            }
        }

    actual fun reencryptionCounts(
        session: Long,
        outCounts: LongArray,
    ): Int =
        memScoped {
            val pending = alloc<ULongVar>()
            val failed = alloc<ULongVar>()
            val status = chur_reencryption_counts(session.toULong(), pending.ptr, failed.ptr)
            if (status == 0) {
                outCounts[0] = pending.value.toLong()
                outCounts[1] = failed.value.toLong()
            }
            status
        }

    actual fun operationPoll(
        operation: Long,
        outCounts: LongArray,
        outStates: IntArray,
        outObjectId: ByteArray,
    ): Int =
        memScoped {
            val progress = alloc<ChurProgressV1>()
            val status = chur_operation_poll(operation.toULong(), progress.ptr)
            if (status == 0) {
                outCounts[0] = progress.processed.toLong()
                outCounts[1] = progress.total.toLong()
                outStates[0] = progress.kind.toInt()
                outStates[1] = progress.stage.toInt()
                outStates[2] = progress.terminal.toInt()
                outStates[3] = progress.status
                for (index in outObjectId.indices) {
                    outObjectId[index] = progress.object_id[index].toByte()
                }
            }
            status
        }

    actual fun operationCancel(operation: Long): Int = chur_operation_cancel(operation.toULong())

    actual fun operationClose(operation: Long): Int = chur_operation_close(operation.toULong())

    actual fun playbackPosition(session: Long, objectId: ByteArray, outPosition: LongArray): Int = memScoped {
        val reference = objectReference(objectId)
        val position = alloc<ULongVar>()
        val status = dev.po4yka.chur.native.chur_playback_position_get(session.toULong(), reference.ptr, position.ptr)
        if (status == 0) outPosition[0] = position.value.toLong()
        status
    }

    actual fun savePlaybackPosition(session: Long, objectId: ByteArray, positionMs: Long, durationMs: Long): Int = memScoped {
        val reference = objectReference(objectId)
        dev.po4yka.chur.native.chur_playback_position_put(session.toULong(), reference.ptr, positionMs.toULong(), durationMs.toULong())
    }

    actual fun objectReaderOpen(
        session: Long,
        objectId: ByteArray,
        streamKind: Int,
        outReader: LongArray,
    ): Int =
        memScoped {
            val reference = objectReference(objectId)
            handleCall(outReader) { out ->
                chur_object_reader_open(session.toULong(), reference.ptr, streamKind.toUInt(), out)
            }
        }

    actual fun objectReaderSize(
        reader: Long,
        outSize: LongArray,
    ): Int =
        memScoped {
            val size = alloc<ULongVar>()
            val status = chur_object_reader_size(reader.toULong(), size.ptr)
            if (status == 0) outSize[0] = size.value.toLong()
            status
        }

    actual fun objectReaderContentInfo(
        reader: Long,
        outNumbers: LongArray,
        outContentType: ByteArray,
    ): Int =
        memScoped {
            val info = alloc<ChurContentInfoV1>()
            val status = chur_object_reader_content_info(reader.toULong(), info.ptr)
            if (status == 0) {
                outNumbers[0] = info.plaintext_size.toLong()
                outNumbers[1] = info.media_kind.toLong()
                outNumbers[2] = info.byte_range_supported.toLong()
                outNumbers[3] = info.complete.toLong()
                for (index in outContentType.indices) {
                    outContentType[index] =
                        if (index < CONTENT_TYPE_LENGTH) info.content_type[index].toByte() else 0
                }
            }
            status
        }

    actual fun objectReaderReadAt(
        reader: Long,
        offset: Long,
        destination: ChurBuffer,
        destinationOffset: Int,
        outWritten: IntArray,
    ): Int =
        memScoped {
            writtenCall(outWritten) { written ->
                chur_object_reader_read_at(
                    reader.toULong(),
                    offset.toULong(),
                    destination.pointer + destinationOffset,
                    (destination.size - destinationOffset).toULong(),
                    written,
                )
            }
        }

    actual fun objectReaderVerifyComplete(
        reader: Long,
        outState: IntArray,
    ): Int =
        memScoped {
            val state = alloc<UIntVar>()
            val status = chur_object_reader_verify_complete(reader.toULong(), state.ptr)
            if (status == 0) outState[0] = state.value.toInt()
            status
        }

    actual fun objectReaderClose(reader: Long): Int = chur_object_reader_close(reader.toULong())

    actual fun vaultAddRecoverySlot(
        session: Long,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int =
        memScoped {
            writtenCall(outWritten) { written ->
                chur_vault_add_recovery_slot(
                    session.toULong(),
                    destination.pointer,
                    destination.size.toULong(),
                    written,
                )
            }
        }

    actual fun vaultRecoveryBegin(
        session: Long,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int =
        memScoped {
            writtenCall(outWritten) { written ->
                chur_vault_recovery_begin(
                    session.toULong(),
                    destination.pointer,
                    destination.size.toULong(),
                    written,
                )
            }
        }

    actual fun vaultRecoveryCommit(session: Long): Int =
        chur_vault_recovery_commit(session.toULong())

    actual fun vaultAddDeviceSlot(
        session: Long,
        itemId: ByteArray,
        outSecret: ByteArray,
    ): Int =
        itemId.pinnedPointer { item ->
            secretCall(outSecret) { pointer ->
                chur_vault_add_device_slot(session.toULong(), item, pointer)
            }
        }

    actual fun vaultRemoveSlot(
        session: Long,
        slotId: ByteArray,
    ): Int = slotId.pinnedPointer { pointer -> chur_vault_remove_slot(session.toULong(), pointer) }

    actual fun vaultChangePassword(
        session: Long,
        password: ByteArray,
    ): Int =
        memScoped {
            password.pinnedPointer { pointer ->
                val request = alloc<ChurUnlockRequestV1>()
                request.factor = 1u
                request.secret = pointer
                request.secret_length = password.size.toUInt()
                chur_vault_change_password(session.toULong(), request.ptr)
            }
        }

    actual fun vaultSlots(
        session: Long,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int =
        memScoped {
            writtenCall(outWritten) { written ->
                chur_vault_slots(
                    session.toULong(),
                    destination.pointer,
                    destination.size.toULong(),
                    written,
                )
            }
        }

    actual fun vaultPlatformSlotIdentifier(
        session: Long,
        slotId: ByteArray,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int =
        memScoped {
            slotId.pinnedPointer { pointer ->
                writtenCall(outWritten) { written ->
                    chur_vault_platform_slot_identifier(
                        session.toULong(),
                        pointer,
                        destination.pointer,
                        destination.size.toULong(),
                        written,
                    )
                }
            }
        }

    actual fun vaultKeystoreBegin(
        session: Long,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int =
        memScoped {
            writtenCall(outWritten) { written ->
                chur_vault_keystore_begin(
                    session.toULong(),
                    destination.pointer,
                    destination.size.toULong(),
                    written,
                )
            }
        }

    actual fun vaultKeystoreCommit(
        session: Long,
        gcmNonce: ByteArray,
        wrappedRootSecret: ByteArray,
    ): Int =
        gcmNonce.pinnedPointer { nonce ->
            wrappedRootSecret.pinnedPointer { wrapped ->
                chur_vault_keystore_commit(session.toULong(), nonce, wrapped)
            }
        }

    actual fun vaultKeystoreMaterial(
        runtime: Long,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int =
        memScoped {
            writtenCall(outWritten) { written ->
                chur_vault_keystore_material(
                    runtime.toULong(),
                    destination.pointer,
                    destination.size.toULong(),
                    written,
                )
            }
        }

    actual fun objectSetFavorite(
        session: Long,
        objectId: ByteArray,
        favorite: Boolean,
    ): Int =
        memScoped {
            val reference = objectReference(objectId)
            chur_object_set_favorite(
                session.toULong(),
                reference.ptr,
                if (favorite) 1u else 0u,
            )
        }

    actual fun favoritesSet(session: Long, objectIds: ByteArray, favorite: Boolean): Int =
        objectIds.pinnedPointer { ids ->
            chur_favorites_set(session.toULong(), ids, (objectIds.size / ID_LENGTH).toUInt(),
                if (favorite) 1u else 0u)
        }

    actual fun objectDelete(
        session: Long,
        objectId: ByteArray,
    ): Int =
        memScoped {
            val reference = objectReference(objectId)
            chur_object_delete(session.toULong(), reference.ptr)
        }

    actual fun trashSet(session: Long, objectIds: ByteArray, restore: Boolean): Int =
        objectIds.pinnedPointer { ids ->
            chur_trash_set(session.toULong(), ids, (objectIds.size / ID_LENGTH).toUInt(),
                if (restore) 1u else 0u)
        }

    actual fun corruptEmpty(session: Long): Int = dev.po4yka.chur.native.chur_corrupt_empty(session.toULong())

    actual fun trashEmpty(session: Long): Int = chur_trash_empty(session.toULong())

    actual fun trashRestoreAll(session: Long): Int = chur_trash_restore_all(session.toULong())

    actual fun objectMetadata(
        session: Long,
        objectId: ByteArray,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int =
        memScoped {
            val reference = objectReference(objectId)
            writtenCall(outWritten) { written ->
                chur_object_metadata(
                    session.toULong(),
                    reference.ptr,
                    destination.pointer,
                    destination.size.toULong(),
                    written,
                )
            }
        }

    actual fun albumCreate(
        session: Long,
        name: String,
        requestedId: ByteArray?,
        outAlbumId: ByteArray,
    ): Int {
        val bytes = name.encodeToByteArray()
        return bytes.pinnedPointer { pointer ->
            (requestedId ?: ByteArray(0)).pinnedPointer { identity ->
                identifierCall(outAlbumId) { out ->
                    chur_album_create(session.toULong(), pointer, bytes.size.toUInt(),
                        if (requestedId == null) null else identity, out)
                }
            }
        }
    }

    actual fun albumRename(session: Long, albumId: ByteArray, name: String): Int {
        val bytes = name.encodeToByteArray()
        return albumId.pinnedPointer { album ->
            bytes.pinnedPointer { text ->
                chur_album_rename(session.toULong(), album, text, bytes.size.toUInt())
            }
        }
    }

    actual fun albumDelete(session: Long, albumId: ByteArray): Int =
        albumId.pinnedPointer { album -> chur_album_delete(session.toULong(), album) }

    actual fun albumMove(session: Long, albumId: ByteArray, parentId: ByteArray, beforeId: ByteArray): Int =
        albumId.pinnedPointer { album ->
            parentId.pinnedPointer { parent ->
                beforeId.pinnedPointer { before ->
                    chur_album_move(session.toULong(), album, parent, before)
                }
            }
        }

    actual fun albumMoveMember(session: Long, albumId: ByteArray, objectId: ByteArray, beforeId: ByteArray): Int =
        albumId.pinnedPointer { album ->
            objectId.pinnedPointer { item ->
                beforeId.pinnedPointer { before ->
                    chur_album_move_member(session.toULong(), album, item, before)
                }
            }
        }

    actual fun albumSetMembership(
        session: Long,
        albumId: ByteArray,
        objectId: ByteArray,
        member: Boolean,
    ): Int =
        memScoped {
            val reference = objectReference(objectId)
            albumId.pinnedPointer { album ->
                chur_album_set_membership(
                    session.toULong(),
                    album,
                    reference.ptr,
                    if (member) 1u else 0u,
                )
            }
        }

    actual fun albumRemoveObjects(session: Long, albumId: ByteArray, objectIds: ByteArray): Int =
        albumId.pinnedPointer { album ->
            objectIds.pinnedPointer { objects ->
                chur_album_remove_objects(session.toULong(), album, objects, (objectIds.size / ID_LENGTH).toUInt())
            }
        }

    actual fun albumPlaceObjects(
        session: Long,
        targetId: ByteArray,
        name: String,
        parentId: ByteArray,
        sourceId: ByteArray,
        objectIds: ByteArray,
        moveMembers: Boolean,
        outAlbumId: ByteArray,
    ): Int {
        val nameBytes = name.encodeToByteArray()
        return targetId.pinnedPointer { target ->
            nameBytes.pinnedPointer { label ->
                parentId.pinnedPointer { parent ->
                    sourceId.pinnedPointer { source ->
                        objectIds.pinnedPointer { objects ->
                            identifierCall(outAlbumId) { out ->
                                chur_album_place_objects(
                                    session.toULong(), target, label, nameBytes.size.toUInt(),
                                    parent, source, objects, (objectIds.size / ID_LENGTH).toUInt(),
                                    if (moveMembers) 1u else 0u, out,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    actual fun albumList(
        session: Long,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int =
        memScoped {
            writtenCall(outWritten) { written ->
                chur_album_list(
                    session.toULong(),
                    destination.pointer,
                    destination.size.toULong(),
                    written,
                )
            }
        }

    actual fun tagCreate(
        session: Long,
        name: String,
        outTagId: ByteArray,
    ): Int {
        val bytes = name.encodeToByteArray()
        return bytes.pinnedPointer { pointer ->
            identifierCall(outTagId) { out ->
                chur_tag_create(session.toULong(), pointer, bytes.size.toUInt(), out)
            }
        }
    }

    actual fun tagList(
        session: Long,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int =
        memScoped {
            writtenCall(outWritten) { written ->
                chur_tag_list(
                    session.toULong(),
                    destination.pointer,
                    destination.size.toULong(),
                    written,
                )
            }
        }

    actual fun objectSetTag(
        session: Long,
        tagId: ByteArray,
        objectId: ByteArray,
        tagged: Boolean,
    ): Int =
        memScoped {
            val reference = objectReference(objectId)
            tagId.pinnedPointer { tag ->
                chur_object_set_tag(session.toULong(), tag, reference.ptr, if (tagged) 1u else 0u)
            }
        }

    actual fun tagApplySelection(session: Long, tagId: ByteArray, name: String,
                                 objectIds: ByteArray, tagged: Boolean, outTagId: ByteArray): Int {
        val nameBytes = name.encodeToByteArray()
        return tagId.pinnedPointer { tag ->
            nameBytes.pinnedPointer { label ->
                objectIds.pinnedPointer { ids ->
                    identifierCall(outTagId) { out ->
                        chur_tag_apply_selection(session.toULong(), tag, label,
                            nameBytes.size.toUInt(), ids, (objectIds.size / ID_LENGTH).toUInt(),
                            if (tagged) 1u else 0u, out)
                    }
                }
            }
        }
    }

    actual fun tagRename(session: Long, tagId: ByteArray, name: String): Int {
        val nameBytes = name.encodeToByteArray()
        return tagId.pinnedPointer { tag ->
            nameBytes.pinnedPointer { label ->
                chur_tag_rename(session.toULong(), tag, label, nameBytes.size.toUInt())
            }
        }
    }

    actual fun tagDelete(session: Long, tagId: ByteArray): Int =
        tagId.pinnedPointer { tag -> chur_tag_delete(session.toULong(), tag) }

    actual fun derivedPut(
        session: Long,
        objectId: ByteArray,
        kind: Int,
        width: Int,
        height: Int,
        source: ChurBuffer,
        length: Int,
    ): Int =
        memScoped {
            val reference = objectReference(objectId)
            chur_derived_put(
                session.toULong(),
                reference.ptr,
                kind.toUInt(),
                width.toUInt(),
                height.toUInt(),
                source.pointer,
                length.toUInt(),
            )
        }

    actual fun derivedRead(
        session: Long,
        objectId: ByteArray,
        kind: Int,
        destination: ChurBuffer,
        outWritten: IntArray,
    ): Int =
        memScoped {
            val reference = objectReference(objectId)
            writtenCall(outWritten) { written ->
                chur_derived_read(
                    session.toULong(),
                    reference.ptr,
                    kind.toUInt(),
                    destination.pointer,
                    destination.size.toULong(),
                    written,
                )
            }
        }

    private const val CONTENT_TYPE_LENGTH = 64

    private inline fun <T> ByteArray.pinnedPointer(body: (CPointer<UByteVar>?) -> T): T =
        if (isEmpty()) {
            body(null)
        } else {
            usePinned { pinned -> body(pinned.addressOf(0).reinterpret()) }
        }

    private fun CPointer<UByteVar>.fill(bytes: ByteArray) {
        for (index in bytes.indices) {
            this[index] = bytes[index].toUByte()
        }
    }

    private fun MemScope.objectReference(objectId: ByteArray): ChurObjectRefV1 {
        val reference = alloc<ChurObjectRefV1>()
        reference.object_id.fill(objectId)
        return reference
    }

    private inline fun MemScope.handleCall(
        out: LongArray,
        body: (CPointer<chur_handle_tVar>) -> Int,
    ): Int {
        val handle = alloc<chur_handle_tVar>()
        val status = body(handle.ptr)
        if (status == 0) out[0] = handle.value.toLong()
        return status
    }

    private inline fun MemScope.writtenCall(
        out: IntArray,
        body: (CPointer<ULongVar>) -> Int,
    ): Int {
        val written = alloc<ULongVar>()
        val status = body(written.ptr)
        out[0] = written.value.toInt()
        return status
    }

    private inline fun secretCall(
        out: ByteArray,
        body: (CPointer<UByteVar>) -> Int,
    ): Int =
        memScoped {
            val secret = allocArray<UByteVar>(SECRET_LENGTH)
            val status = body(secret)
            if (status == 0) {
                for (index in 0 until SECRET_LENGTH) {
                    out[index] = secret[index].toByte()
                }
            }
            for (index in 0 until SECRET_LENGTH) {
                secret[index] = 0u
            }
            status
        }

    private inline fun identifierCall(
        out: ByteArray,
        body: (CPointer<UByteVar>) -> Int,
    ): Int =
        memScoped {
            val value = allocArray<UByteVar>(ID_LENGTH)
            val status = body(value)
            if (status == 0) {
                for (index in 0 until ID_LENGTH) {
                    out[index] = value[index].toByte()
                }
            }
            status
        }
    actual fun contentIndexCandidates(session: Long, request: ByteArray, destination: ChurBuffer, outWritten: IntArray): Int = memScoped {
        val written = alloc<ULongVar>()
        val status = request.usePinned { pin -> chur_content_index_candidates(session.toULong(), pin.addressOf(0).reinterpret(), request.size.toULong(), destination.pointer, destination.size.toULong(), written.ptr) }
        if (status == 0) outWritten[0] = written.value.toInt()
        status
    }
    actual fun contentIndexPut(session: Long, request: ByteArray, destination: ChurBuffer, outWritten: IntArray): Int = memScoped {
        val written = alloc<ULongVar>()
        val status = request.usePinned { pin -> chur_content_index_put(session.toULong(), pin.addressOf(0).reinterpret(), request.size.toULong(), destination.pointer, destination.size.toULong(), written.ptr) }
        if (status == 0) outWritten[0] = written.value.toInt()
        status
    }
    actual fun contentIndexClear(session: Long, request: ByteArray, destination: ChurBuffer, outWritten: IntArray): Int = memScoped {
        val written = alloc<ULongVar>()
        val status = request.usePinned { pin -> chur_content_index_clear(session.toULong(), pin.addressOf(0).reinterpret(), request.size.toULong(), destination.pointer, destination.size.toULong(), written.ptr) }
        if (status == 0) outWritten[0] = written.value.toInt()
        status
    }

    actual fun privateNotesQuery(session: Long, request: ByteArray, destination: ChurBuffer, outWritten: IntArray): Int = memScoped {
        val written = alloc<ULongVar>()
        val status = request.usePinned { pin -> chur_private_notes_query(session.toULong(), pin.addressOf(0).reinterpret(), request.size.toULong(), destination.pointer, destination.size.toULong(), written.ptr) }
        if (status == 0) outWritten[0] = written.value.toInt()
        status
    }
    actual fun privateNoteAttachments(session: Long, request: ByteArray, destination: ChurBuffer, outWritten: IntArray): Int = memScoped {
        val written = alloc<ULongVar>()
        val status = request.usePinned { pin -> chur_private_note_attachments(session.toULong(), pin.addressOf(0).reinterpret(), request.size.toULong(), destination.pointer, destination.size.toULong(), written.ptr) }
        if (status == 0) outWritten[0] = written.value.toInt()
        status
    }
    actual fun privateNoteGet(session: Long, request: ByteArray, destination: ChurBuffer, outWritten: IntArray): Int = memScoped {
        val written = alloc<ULongVar>()
        val status = request.usePinned { pin -> chur_private_note_get(session.toULong(), pin.addressOf(0).reinterpret(), request.size.toULong(), destination.pointer, destination.size.toULong(), written.ptr) }
        if (status == 0) outWritten[0] = written.value.toInt()
        status
    }
    actual fun privateNoteSave(session: Long, request: ByteArray, destination: ChurBuffer, outWritten: IntArray): Int = memScoped {
        val written = alloc<ULongVar>()
        val status = request.usePinned { pin -> chur_private_note_save(session.toULong(), pin.addressOf(0).reinterpret(), request.size.toULong(), destination.pointer, destination.size.toULong(), written.ptr) }
        if (status == 0) outWritten[0] = written.value.toInt()
        status
    }
    actual fun privateNoteChange(session: Long, request: ByteArray, destination: ChurBuffer, outWritten: IntArray): Int = memScoped {
        val written = alloc<ULongVar>()
        val status = request.usePinned { pin -> chur_private_note_change(session.toULong(), pin.addressOf(0).reinterpret(), request.size.toULong(), destination.pointer, destination.size.toULong(), written.ptr) }
        if (status == 0) outWritten[0] = written.value.toInt()
        status
    }
    actual fun privateNoteExportBegin(session: Long, noteId: ByteArray, expectedRevision: Long, destinationFd: Int, outOperation: LongArray): Int = memScoped {
        require(noteId.size == 16)
        val operation = alloc<chur_handle_tVar>()
        val status = noteId.usePinned { pin -> chur_private_note_export_begin(session.toULong(), pin.addressOf(0).reinterpret(), expectedRevision.toULong(), destinationFd, operation.ptr) }
        if (status == 0) outOperation[0] = operation.value.toLong()
        status
    }

    actual fun privateNoteAttachmentExportBegin(session: Long, noteId: ByteArray, expectedRevision: Long, attachmentId: ByteArray, destinationFd: Int, outOperation: LongArray): Int = memScoped {
        require(noteId.size == 16 && attachmentId.size == 16)
        val operation = alloc<chur_handle_tVar>()
        val status = noteId.usePinned { note ->
            attachmentId.usePinned { attachment ->
                chur_private_note_attachment_export_begin(session.toULong(), note.addressOf(0).reinterpret(), attachment.addressOf(0).reinterpret(), expectedRevision.toULong(), destinationFd, operation.ptr)
            }
        }
        if (status == 0) outOperation[0] = operation.value.toLong()
        status
    }

    actual fun externalArchiveBegin(runtime: Long, request: ByteArray, sourceFds: IntArray, destinationFd: Int, outOperation: LongArray): Int = memScoped {
        require(request.isNotEmpty() && sourceFds.isNotEmpty())
        val operation = alloc<chur_handle_tVar>()
        val status = request.usePinned { requestPin ->
            sourceFds.usePinned { sourcePin ->
                chur_external_archive_begin(runtime.toULong(), requestPin.addressOf(0).reinterpret(), request.size.toUInt(),
                    sourcePin.addressOf(0), sourceFds.size.toUInt(), destinationFd, operation.ptr)
            }
        }
        if (status == 0) outOperation[0] = operation.value.toLong()
        status
    }
    actual fun selectiveExportBegin(session: Long, request: ByteArray, descriptor: Int, outOperation: LongArray): Int = memScoped {
        val operation = alloc<chur_handle_tVar>()
        val status = request.usePinned { pin -> chur_selective_export_begin(session.toULong(), pin.addressOf(0).reinterpret(), request.size.toUInt(), descriptor, operation.ptr) }
        if (status == 0) outOperation[0] = operation.value.toLong()
        status
    }
    actual fun selectiveImportBegin(session: Long, request: ByteArray, descriptor: Int, outOperation: LongArray): Int = memScoped {
        val operation = alloc<chur_handle_tVar>()
        val status = request.usePinned { pin -> chur_selective_import_begin(session.toULong(), pin.addressOf(0).reinterpret(), request.size.toUInt(), descriptor, operation.ptr) }
        if (status == 0) outOperation[0] = operation.value.toLong()
        status
    }

}
