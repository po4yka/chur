package dev.po4yka.chur.app

import kotlin.concurrent.Volatile

class DeviceSlotPolicySetting(
    private val reader: () -> Boolean,
    private val writer: (Boolean) -> Unit,
) {
    @Volatile
    private var enrolling: Boolean? = null

    fun read(): Boolean = enrolling ?: reader()

    fun write(value: Boolean) {
        writer(value)
    }

    suspend fun <T> enrollingUnder(value: Boolean, body: suspend () -> T): T {
        enrolling = value
        try {
            return body()
        } finally {
            enrolling = null
        }
    }

    companion object {
        fun unset(): DeviceSlotPolicySetting = DeviceSlotPolicySetting({ false }, {})
    }
}
