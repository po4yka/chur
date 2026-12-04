package dev.po4yka.chur.android

import androidx.fragment.app.FragmentActivity
import dev.po4yka.chur.app.DeviceUnlock
import dev.po4yka.chur.app.OwnerCheck
import dev.po4yka.chur.core.model.ChurStatus
import dev.po4yka.chur.core.platformkeys.DeviceSlot
import dev.po4yka.chur.core.platformkeys.DeviceSlotException
import dev.po4yka.chur.core.platformkeys.DeviceSlotPolicy
import dev.po4yka.chur.core.platformkeys.DeviceSlotPrompt
import dev.po4yka.chur.ffi.ChurFailure
import dev.po4yka.chur.core.platformkeys.KeystoreWrapped
import dev.po4yka.chur.core.platformkeys.confirmDeviceOwner
import dev.po4yka.chur.core.platformkeys.ownerFactorEnrolled
import dev.po4yka.chur.core.platformkeys.promptTakesScreen

class AndroidDeviceUnlock(
    private val host: () -> FragmentActivity?,
    private val policy: () -> DeviceSlotPolicy = { DeviceSlotPolicy.CONVENIENT },
) : DeviceUnlock {
    override val available: Boolean = true

    override suspend fun wrap(
        alias: ByteArray,
        aad: ByteArray,
        rootSecret: ByteArray,
    ): Pair<ByteArray, ByteArray> = normalized {
        val activity = activity()
        val slot = DeviceSlot(alias)
        val slotPolicy = policy()
        slot.provision(slotPolicy)
        var wrapped = false
        try {
            val result = slot.wrap(activity, prompt(activity), rootSecret, aad)
            wrapped = true
            result.gcmNonce to result.wrappedRootSecret
        } finally {
            if (!wrapped) slot.destroy()
        }
    }

    override suspend fun unwrap(
        alias: ByteArray,
        aad: ByteArray,
        gcmNonce: ByteArray,
        wrappedRootSecret: ByteArray,
    ): ByteArray? = normalized {
        val activity = activity()
        val slot = DeviceSlot(alias)
        if (!slot.isProvisioned()) return@normalized null
        try {
            slot.unwrap(
                activity,
                prompt(activity),
                KeystoreWrapped(gcmNonce, wrappedRootSecret),
                aad,
            )
        } catch (cause: DeviceSlotException) {
            if (cause.status == ChurStatus.AUTHENTICATION_FAILED) null else throw cause
        }
    }

    override suspend fun confirmOwner(strict: Boolean): OwnerCheck = normalized {
        val activity = activity()
        val ownerPolicy = ownerPolicy(strict)
        when {
            !ownerFactorEnrolled(activity, ownerPolicy) -> OwnerCheck.NOT_SET_UP
            confirmDeviceOwner(
                activity,
                ownerPolicy,
                DeviceSlotPrompt(
                    title = activity.getString(R.string.device_slot_title),
                    subtitle = activity.getString(R.string.owner_check_subtitle),
                    cancel = activity.getString(R.string.device_slot_cancel),
                ),
            ) -> OwnerCheck.CONFIRMED
            else -> OwnerCheck.CANCELLED
        }
    }

    override fun ownerCheckTakesScreen(strict: Boolean): Boolean = promptTakesScreen(ownerPolicy(strict))

    private fun ownerPolicy(strict: Boolean) =
        if (strict) DeviceSlotPolicy.STRICT else DeviceSlotPolicy.CONVENIENT

    private fun activity(): FragmentActivity =
        host() ?: throw ChurFailure(ChurStatus.PLATFORM_KEY_UNAVAILABLE, "the device slot")

    private fun prompt(activity: FragmentActivity) = DeviceSlotPrompt(
        title = activity.getString(R.string.device_slot_title),
        subtitle = activity.getString(R.string.device_slot_subtitle),
        cancel = activity.getString(R.string.device_slot_cancel),
    )

    private inline fun <T> normalized(body: () -> T): T = try {
        body()
    } catch (cause: DeviceSlotException) {
        throw ChurFailure(cause.status, "the device slot")
    } catch (cause: IllegalArgumentException) {
        throw ChurFailure(ChurStatus.INVALID_INPUT, "the device slot")
    }
}
