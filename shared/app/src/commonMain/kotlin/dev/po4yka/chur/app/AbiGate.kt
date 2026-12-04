package dev.po4yka.chur.app

import dev.po4yka.chur.core.model.ChurStatus

public data class NativeHandshake(
    val abiVersionMajor: UInt,
    val abiVersionMinor: UInt,
    val capabilities: ULong,
    val objectFormatMin: UInt,
    val objectFormatMax: UInt,
    val keySlotFormatMin: UInt,
    val keySlotFormatMax: UInt,
    val buildFlavor: UInt,
)

public sealed interface GateResult {
    public data class Compatible(
        val capabilities: ULong,
    ) : GateResult

    public data class Incompatible(
        val status: ChurStatus,
        val reason: Reason,
    ) : GateResult

    public enum class Reason {
        MAJOR_VERSION,

        MINOR_VERSION,

        EMPTY_FORMAT_RANGE,

        BUILD_FLAVOR,
    }
}

public const val EXPECTED_ABI_MAJOR: UInt = 7u

public const val REQUIRED_ABI_MINOR: UInt = 4u

public const val FLAVOR_RELEASE: UInt = 1u

public const val FLAVOR_DEBUG_ASSERTIONS: UInt = 2u

public const val FLAVOR_TEST_HOOKS: UInt = 4u

public fun gate(handshake: NativeHandshake, releaseApplication: Boolean): GateResult {
    if (handshake.abiVersionMajor != EXPECTED_ABI_MAJOR) {
        return refuse(GateResult.Reason.MAJOR_VERSION)
    }
    if (handshake.abiVersionMinor < REQUIRED_ABI_MINOR) {
        return refuse(GateResult.Reason.MINOR_VERSION)
    }
    if (handshake.objectFormatMin > handshake.objectFormatMax ||
        handshake.keySlotFormatMin > handshake.keySlotFormatMax
    ) {
        return refuse(GateResult.Reason.EMPTY_FORMAT_RANGE)
    }
    val release = handshake.buildFlavor and FLAVOR_RELEASE != 0u
    val debug = handshake.buildFlavor and FLAVOR_DEBUG_ASSERTIONS != 0u
    val testHooks = handshake.buildFlavor and FLAVOR_TEST_HOOKS != 0u
    if (release == debug) {
        return refuse(GateResult.Reason.BUILD_FLAVOR)
    }
    if (releaseApplication && (debug || testHooks)) {
        return refuse(GateResult.Reason.BUILD_FLAVOR)
    }
    return GateResult.Compatible(handshake.capabilities and V1_CAPABILITY_MASK)
}

private fun refuse(reason: GateResult.Reason): GateResult =
    GateResult.Incompatible(ChurStatus.ABI_INCOMPATIBLE, reason)

private const val V1_CAPABILITY_MASK: ULong = 0xffu
