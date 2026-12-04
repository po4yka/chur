package dev.po4yka.chur.core.platformkeys

import dev.po4yka.chur.core.model.ChurStatus

public enum class DeviceSlotPolicy {
    CONVENIENT,

    STRICT,
}

public class DeviceSlotException(
    public val status: ChurStatus,
    public val detail: String,
    cause: Throwable? = null,
) : Exception("$status: $detail", cause)

public expect class DeviceSlot
constructor(identifier: ByteArray) {
    public fun provision(policy: DeviceSlotPolicy)

    public fun isProvisioned(): Boolean

    public fun destroy()
}

internal fun platformAlias(identifier: ByteArray): String {
    require(identifier.size in 16..64) {
        "a slot identifier is 16 to 64 bytes"
    }
    return buildString {
        append("dev.po4yka.chur.slot.")
        identifier.forEach { byte ->
            val value = byte.toInt() and 0xff
            append(HEX[value ushr 4])
            append(HEX[value and 0x0f])
        }
    }
}

private const val HEX = "0123456789abcdef"
