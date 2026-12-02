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

/**
 * The Android Keystore half of the device slot, `KEY_SLOTS.md` §4.
 *
 * The alias is Rust's opaque bytes, so this class holds no slot identity of its
 * own: it constructs a [DeviceSlot] from what the descriptor stored and lets
 * the Keystore decide whether the key exists.
 *
 * `wrap` provisions the key first. A slot whose key already exists is a slot
 * being enrolled twice, and §4 makes that a refusal rather than a silent
 * replacement: replacing the key would leave the stored ciphertext unopenable.
 *
 * Both operations authorize with the user before the Keystore will run them,
 * which is what the key of §4 is built to require. `BiometricPrompt` needs a
 * `FragmentActivity`, and this reads the attached one rather than holding it:
 * `docs/interop/FFI_CONTRACT.md` §8.1 says "there is no per-scene vault
 * state", so the session outlives the window and the platform recreates the
 * window under it. A held activity would hand the prompt a destroyed one.
 *
 * `docs/ERROR_MODEL.md` requires the platform layer to normalize before a
 * feature sees it, so a [DeviceSlotException] is converted here rather than
 * left to travel as itself. A slot exception carries a [ChurStatus] already,
 * and that status is what the feature receives.
 */
class AndroidDeviceUnlock(
    private val host: () -> FragmentActivity?,
    /**
     * The per-vault policy of `KEY_SLOTS.md` §1, read at every call.
     *
     * §1 shows the choice at device-slot creation, so reading it per call
     * is what carries a settings change into the next enrollment without a
     * restart. An unlock follows the stored key instead, which is why a
     * change re-enrolls the slot rather than only writing the setting.
     */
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
            // Cancellation also leaves an uncommitted slot key behind.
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
            // A tag that does not verify is not an error here: the caller
            // walks every enrolled slot. It does not tell identities apart,
            // because each slot has its own key, alias and AAD, so a slot of
            // any identity verifies. That is why `DECOY_VAULT.md` §10 lets
            // only one identity hold a device slot, and Rust refuses a second.
            if (cause.status == ChurStatus.AUTHENTICATION_FAILED) null else throw cause
        }
    }

    /**
     * The slot's own prompt with no key behind it, under the policy the caller
     * says is in force rather than the setting [policy] reads, and with its
     * own subtitle: this prompt opens no vault.
     */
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

    /** Only the API 29 device credential is a full-screen activity. */
    override fun ownerCheckTakesScreen(strict: Boolean): Boolean = promptTakesScreen(ownerPolicy(strict))

    private fun ownerPolicy(strict: Boolean) =
        if (strict) DeviceSlotPolicy.STRICT else DeviceSlotPolicy.CONVENIENT

    /**
     * The window `BiometricPrompt` needs, or a refusal when none is attached.
     *
     * Nothing can ask a person to authorize a key while no window is on
     * screen. `PLATFORM_KEY_UNAVAILABLE` is the closest registered status:
     * `docs/ERROR_MODEL.md` defines it for a factor that is absent, unenrolled
     * or locked out rather than for a missing window, and it carries the retry
     * a caller needs once a window is attached again.
     */
    private fun activity(): FragmentActivity =
        host() ?: throw ChurFailure(ChurStatus.PLATFORM_KEY_UNAVAILABLE, "the device slot")

    /** The words the prompt shows, from the host's own resources. */
    private fun prompt(activity: FragmentActivity) = DeviceSlotPrompt(
        title = activity.getString(R.string.device_slot_title),
        subtitle = activity.getString(R.string.device_slot_subtitle),
        cancel = activity.getString(R.string.device_slot_cancel),
    )

    /**
     * Turns a platform refusal into the boundary failure a feature handles.
     *
     * A slot exception carries its own status. An `IllegalArgumentException` is
     * the other thing this layer produces: `DeviceSlot` rejects an identifier
     * outside the 16 to 64 bytes `KEY_SLOT_BODIES_V1.md` allows before it
     * reaches the Keystore. Both are normalized here, because
     * `docs/ERROR_MODEL.md` gives that job to the platform layer rather than to
     * the guard above it, which can only answer `INTERNAL_FAILURE`.
     */
    private inline fun <T> normalized(body: () -> T): T = try {
        body()
    } catch (cause: DeviceSlotException) {
        throw ChurFailure(cause.status, "the device slot")
    } catch (cause: IllegalArgumentException) {
        throw ChurFailure(ChurStatus.INVALID_INPUT, "the device slot")
    }
}
