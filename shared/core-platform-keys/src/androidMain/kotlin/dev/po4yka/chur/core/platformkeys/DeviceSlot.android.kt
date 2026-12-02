package dev.po4yka.chur.core.platformkeys

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.security.keystore.UserNotAuthenticatedException
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import dev.po4yka.chur.core.model.ChurStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.security.KeyStore
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * The Android Keystore slot prototype, `docs/security/KEY_SLOTS.md` section 4.
 *
 * The wrapping key is a non-exportable AES-256-GCM key the Keystore generates
 * and never releases. Rust supplies the canonical AAD and receives the wrapped
 * bytes; it is the only side that encodes a record.
 *
 * `KEY_SLOT_BODIES_V1.md` section 5 gives this family `wrap_suite_id` 0x0002,
 * because its AEAD runs here rather than in Rust.
 */
public actual class DeviceSlot public actual constructor(identifier: ByteArray) {
    private val legacyAlias = platformAlias(identifier)
    // Older Android versions cannot read the unlocked-device requirement from KeyInfo.
    private val alias = "$legacyAlias.unlocked"

    /**
     * Generates the Keystore key.
     *
     * The policy decides the authentication requirement. In `CONVENIENT` mode
     * biometry or the device credential opens the key, so the device unlock
     * code is a vault credential. In `STRICT` mode only a currently enrolled
     * biometric does, and the key is invalidated when the biometric set
     * changes.
     *
     * StrongBox is not requested. `ANDROID.md` §9.5 admits it only in a
     * user-selected maximum-security mode, and v1 has none: the two policies
     * here use the default secure hardware, which is the TEE on most devices.
     *
     * The key must live in secure hardware. A key the Keystore keeps in
     * software gives the slot nothing a password slot does not, so it is
     * deleted and the enrollment fails as an unavailable device factor.
     */
    public actual fun provision(policy: DeviceSlotPolicy) {
        if (isProvisioned()) {
            throw DeviceSlotException(
                ChurStatus.CONFLICT,
                "a Keystore key already exists for this slot identity",
            )
        }
        generate(policy)
        try {
            if (storedKey().second != policy) {
                throw DeviceSlotException(ChurStatus.PLATFORM_KEY_UNAVAILABLE, "the Keystore changed the slot policy")
            }
        } catch (cause: Exception) {
            deleteEntry(keyStore(), alias)
            throw DeviceSlotException(ChurStatus.PLATFORM_KEY_UNAVAILABLE, "the slot key failed its policy check", cause)
        }
    }

    private fun generate(policy: DeviceSlotPolicy) {
        val builder = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(KEY_BITS)
            // The cipher chooses the nonce, so one key never reuses one.
            .setRandomizedEncryptionRequired(true)
            .setUserAuthenticationRequired(true)
            // The key is unusable while the device is locked, so a validity
            // window cannot outlast the screen lock.
            .setUnlockedDeviceRequired(true)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val authenticators = when (policy) {
                DeviceSlotPolicy.CONVENIENT ->
                    KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL
                DeviceSlotPolicy.STRICT -> KeyProperties.AUTH_BIOMETRIC_STRONG
            }
            // Timeout zero means every use is authorized separately.
            builder.setUserAuthenticationParameters(0, authenticators)
        } else {
            // API 29 has no authenticator-type parameter. A negative duration
            // means per-use biometric authorization; a positive one is the only
            // way to admit the device credential. The setter is deprecated in
            // favour of the API 30 call above, which minSdk 29 cannot use.
            @Suppress("DEPRECATION")
            builder.setUserAuthenticationValidityDurationSeconds(
                when (policy) {
                    DeviceSlotPolicy.CONVENIENT -> LEGACY_CREDENTIAL_WINDOW_SECONDS
                    DeviceSlotPolicy.STRICT -> -1
                },
            )
        }
        if (policy == DeviceSlotPolicy.STRICT) {
            builder.setInvalidatedByBiometricEnrollment(true)
        }
        try {
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
            generator.init(builder.build())
            generator.generateKey()
        } catch (cause: Exception) {
            throw DeviceSlotException(
                ChurStatus.PLATFORM_KEY_UNAVAILABLE,
                "the Keystore refused to generate a slot key",
                cause,
            )
        }
    }

    public actual fun isProvisioned(): Boolean = keyStore().run { containsAlias(alias) || containsAlias(legacyAlias) }

    public actual fun destroy() {
        val store = keyStore()
        deleteEntry(store, alias)
        deleteEntry(store, legacyAlias)
    }

    private fun deleteEntry(store: KeyStore, alias: String) {
        if (store.containsAlias(alias)) {
            try {
                store.deleteEntry(alias)
            } catch (cause: Exception) {
                throw DeviceSlotException(
                    ChurStatus.PLATFORM_KEY_UNAVAILABLE,
                    "the Keystore refused to delete a slot key",
                    cause,
                )
            }
        }
    }

    /**
     * Wraps a root secret under the Keystore key.
     *
     * The user authorizes the operation first. [provision] builds the key with
     * `setUserAuthenticationRequired`, so the Keystore refuses the AEAD until a
     * `BiometricPrompt` has authorized it; without that step every call here
     * failed with `KEY_USER_NOT_AUTHENTICATED`, which is what made the whole
     * slot family unreachable on a device.
     *
     * @param root the 32-byte `VaultRootSecret`.
     * @param slotAad the canonical AAD Rust produced for this slot generation.
     * @return the GCM nonce the cipher chose and the 48 wrapped bytes.
     */
    public suspend fun wrap(
        activity: FragmentActivity,
        prompt: DeviceSlotPrompt,
        root: ByteArray,
        slotAad: ByteArray,
    ): KeystoreWrapped {
        require(root.size == ROOT_BYTES) { "a root secret is 32 bytes" }
        val (secret, policy) = storedKey()
        val cipher = authorized(activity, policy, prompt) {
            Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, secret) }
        }
        try {
            cipher.updateAAD(slotAad)
            val wrapped = cipher.doFinal(root)
            return KeystoreWrapped(gcmNonce = cipher.iv.copyOf(), wrappedRootSecret = wrapped)
        } catch (cause: Exception) {
            throw classify(cause, "the Keystore refused to wrap a root secret")
        }
    }

    /**
     * Unwraps a root secret, after the same authorization [wrap] requires.
     *
     * @throws DeviceSlotException with [ChurStatus.AUTHENTICATION_FAILED] when
     * the tag does not verify, which is the same external result a wrong
     * password produces.
     */
    public suspend fun unwrap(
        activity: FragmentActivity,
        prompt: DeviceSlotPrompt,
        wrapped: KeystoreWrapped,
        slotAad: ByteArray,
    ): ByteArray {
        // The setting can change after enrollment. The stored key, not today's
        // setting, decides which factor the prompt and cipher must use.
        val (secret, policy) = storedKey()
        val cipher = authorized(activity, policy, prompt) {
            Cipher.getInstance(TRANSFORMATION).apply {
                init(Cipher.DECRYPT_MODE, secret, GCMParameterSpec(TAG_BITS, wrapped.gcmNonce))
            }
        }
        try {
            cipher.updateAAD(slotAad)
            return cipher.doFinal(wrapped.wrappedRootSecret)
        } catch (cause: Exception) {
            throw classify(cause, "the Keystore refused to unwrap a root secret")
        }
    }

    /**
     * Runs the prompt and returns a cipher the Keystore will accept.
     *
     * Which half runs depends on how [generate] built the key, and the two are
     * not interchangeable. A key with `setUserAuthenticationParameters(0, …)`
     * authorizes one operation, so the cipher must travel into the prompt as a
     * `CryptoObject` and come back out of it. The API 29 `CONVENIENT` key is
     * the other kind: a validity window is the only way that level admits the
     * device credential, and a window key cannot carry a `CryptoObject` at all,
     * so the prompt runs first and the cipher is built inside the window it
     * opened.
     */
    private suspend fun authorized(
        activity: FragmentActivity,
        policy: DeviceSlotPolicy,
        prompt: DeviceSlotPrompt,
        init: () -> Cipher,
    ): Cipher {
        if (!authorizesPerUse(policy)) {
            authenticate(activity, policy, prompt, crypto = null)
            return initializing(init)
        }
        val crypto = BiometricPrompt.CryptoObject(initializing(init))
        return authenticate(activity, policy, prompt, crypto)?.cipher
            ?: throw DeviceSlotException(
                ChurStatus.PLATFORM_KEY_UNAVAILABLE,
                "the device authorization returned no cipher",
            )
    }

    /** Whether [generate] gave this policy a key that authorizes one use. */
    private fun authorizesPerUse(policy: DeviceSlotPolicy): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R || policy == DeviceSlotPolicy.STRICT

    private fun initializing(init: () -> Cipher): Cipher = try {
        init()
    } catch (cause: Exception) {
        throw classify(cause, "the Keystore refused to start a slot operation")
    }

    private fun storedKey(): Pair<SecretKey, DeviceSlotPolicy> = try {
        val store = keyStore()
        val name = if (store.containsAlias(alias)) alias else legacyAlias
        val secret = (store.getEntry(name, null) as? KeyStore.SecretKeyEntry)?.secretKey
            ?: throw DeviceSlotException(ChurStatus.PLATFORM_KEY_UNAVAILABLE, "no Keystore key exists for this slot")
        val info = SecretKeyFactory.getInstance(secret.algorithm, PROVIDER)
            .getKeySpec(secret, KeyInfo::class.java) as KeyInfo
        val hardware = isHardwareBacked(
            Build.VERSION.SDK_INT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) info.securityLevel else 0,
            @Suppress("DEPRECATION") info.isInsideSecureHardware,
        )
        val unlockedDeviceRequired = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA &&
            Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1
        ) info.isUnlockedDeviceRequired else null
        if (!permitsSlotKey(hardware, info.isUserAuthenticationRequired, unlockedDeviceRequired, name == alias)) {
            throw DeviceSlotException(ChurStatus.PLATFORM_KEY_INVALIDATED, "the stored key does not meet the slot policy")
        }
        secret to policyOfKey(
            Build.VERSION.SDK_INT,
            info.userAuthenticationValidityDurationSeconds,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) info.userAuthenticationType else 0,
        )
    } catch (cause: Exception) {
        throw classify(cause, "the Keystore refused to describe a slot key")
    }

    private fun keyStore(): KeyStore =
        try {
            KeyStore.getInstance(PROVIDER).apply { load(null) }
        } catch (cause: Exception) {
            throw DeviceSlotException(
                ChurStatus.PLATFORM_KEY_UNAVAILABLE,
                "the Android Keystore is not available",
                cause,
            )
        }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val KEY_BITS = 256
        const val TAG_BITS = 128
        const val ROOT_BYTES = 32

        // API 29 admits the device credential only through a positive window.
        // It is short on purpose: a longer one would keep the key usable after
        // the user walked away. The cipher starts as soon as the prompt
        // returns, so five seconds is ample, and `setUnlockedDeviceRequired`
        // closes the window when the screen locks.
        const val LEGACY_CREDENTIAL_WINDOW_SECONDS = 5
    }
}

/** Shows the prompt and suspends until the platform decides. */
private suspend fun authenticate(
    activity: FragmentActivity,
    policy: DeviceSlotPolicy,
    prompt: DeviceSlotPrompt,
    crypto: BiometricPrompt.CryptoObject?,
): BiometricPrompt.CryptoObject? {
    // The library validates the authenticator combination in `build` and
    // answers an unsupported one with `IllegalArgumentException`. Raw, that
    // walks past the `DeviceSlotException` catch of the host, and that is
    // the catch which destroys the key an abandoned enrolment left behind:
    // the slot would then answer `CONFLICT` for good.
    val info = try {
        promptInfo(policy, prompt)
    } catch (cause: Exception) {
        throw classify(cause, "the device refused the authorization prompt")
    }
    return withContext(Dispatchers.Main) {
    // `BiometricPrompt.authenticate` commits a fragment, so it starts
    // nothing once the host has saved its state: androidx logs a line and
    // returns, with no callback and no exception. The continuation below
    // would then never resume, and nothing would ever resume it - there is
    // no timeout, and the scope that waits belongs to the process rather
    // than to the window. A caller left there holds every lock it took, so
    // the idle lock of `DESIGN.md` §14 never fires again and the vault
    // stays open. The test runs on the main thread with the call, so
    // nothing can save the state between them.
    if (activity.supportFragmentManager.isStateSaved) {
        throw DeviceSlotException(
            ChurStatus.PLATFORM_KEY_UNAVAILABLE,
            "the window cannot show an authorization prompt",
        )
    }
    suspendCancellableCoroutine { continuation ->
        val dialog = BiometricPrompt(
            activity,
            ContextCompat.getMainExecutor(activity),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(
                    result: BiometricPrompt.AuthenticationResult,
                ) {
                    if (continuation.isActive) continuation.resume(result.cryptoObject)
                }

                override fun onAuthenticationError(code: Int, message: CharSequence) {
                    // The message is the platform's and may name the user's
                    // enrolled factor, so it is dropped: `ERROR_MODEL.md`
                    // keeps a private value out of a failure, and the code
                    // carries everything a caller may branch on.
                    if (continuation.isActive) {
                        continuation.resumeWithException(
                            DeviceSlotException(
                                statusOf(code),
                                "the device authorization did not complete",
                            ),
                        )
                    }
                }

                // One mismatch does not end the prompt: the platform keeps
                // it up and the user tries again, and only an error above
                // is terminal.
                override fun onAuthenticationFailed() = Unit
            },
        )
        continuation.invokeOnCancellation { dialog.cancelAuthentication() }
        if (crypto == null) dialog.authenticate(info) else dialog.authenticate(info, crypto)
    }
    }
}

private fun promptInfo(
    policy: DeviceSlotPolicy,
    prompt: DeviceSlotPrompt,
): BiometricPrompt.PromptInfo {
    val builder = BiometricPrompt.PromptInfo.Builder()
        .setTitle(prompt.title)
        .setSubtitle(prompt.subtitle)
    builder.setAllowedAuthenticators(allowedAuthenticators(policy, Build.VERSION.SDK_INT))
    if (policy == DeviceSlotPolicy.STRICT) {
        // A prompt that admits no device credential must carry its own way
        // out, and the platform rejects one that sets neither.
        builder.setNegativeButtonText(prompt.cancel)
    }
    return builder.build()
}

/** The stable code behind a `BiometricPrompt` error. */
private fun statusOf(code: Int): ChurStatus = when (code) {
    BiometricPrompt.ERROR_NEGATIVE_BUTTON,
    BiometricPrompt.ERROR_USER_CANCELED,
    BiometricPrompt.ERROR_CANCELED,
    -> ChurStatus.CANCELLED
    // The factor is spent for now, which is a refusal rather than an
    // absence: the slot still exists and a later attempt can open it.
    BiometricPrompt.ERROR_LOCKOUT,
    BiometricPrompt.ERROR_LOCKOUT_PERMANENT,
    -> ChurStatus.AUTHENTICATION_FAILED
    else -> ChurStatus.PLATFORM_KEY_UNAVAILABLE
}

private fun classify(cause: Exception, detail: String): DeviceSlotException =
    when (cause) {
        is DeviceSlotException -> cause
        // The user removed or replaced the factor. Recovery is a portable
        // slot, never a silent vault deletion.
        is KeyPermanentlyInvalidatedException ->
            DeviceSlotException(ChurStatus.PLATFORM_KEY_INVALIDATED, detail, cause)
        // The prompt has not run, or its authorization expired.
        is UserNotAuthenticatedException ->
            DeviceSlotException(ChurStatus.PLATFORM_KEY_UNAVAILABLE, detail, cause)
        // A wrong key, a changed AAD, and damaged ciphertext are one result.
        is AEADBadTagException ->
            DeviceSlotException(ChurStatus.AUTHENTICATION_FAILED, detail, cause)
        else -> DeviceSlotException(ChurStatus.PLATFORM_KEY_UNAVAILABLE, detail, cause)
    }

/**
 * Whether the device holds a factor [policy] admits, which the owner check
 * of `DESIGN.md` §17.1 step 2 needs before it can ask.
 *
 * `canAuthenticate` answers for the combination the prompt itself uses.
 * "None enrolled" is a device with no screen lock under `CONVENIENT`, or with
 * no strong biometric enrolled under `STRICT`; "no hardware" is `STRICT` on a
 * device without a strong sensor. Any other answer, a sensor that is busy for
 * now included, leaves the outcome to the prompt.
 */
public fun ownerFactorEnrolled(context: Context, policy: DeviceSlotPolicy): Boolean =
    when (BiometricManager.from(context).canAuthenticate(allowedAuthenticators(policy, Build.VERSION.SDK_INT))) {
        BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED,
        BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE,
        -> false
        else -> true
    }

/**
 * Asks the device owner to authenticate, with no key behind the prompt: the
 * device authentication of `DESIGN.md` §17.1 step 2.
 *
 * It is the prompt a slot key is authorized with, so [policy] decides the
 * factor the same way: `STRICT` admits a strong biometric alone, and the
 * device unlock code, which `THREAT_MODEL.md` A2 assumes an adversary knows,
 * opens nothing there either.
 *
 * @return `true` when the owner authenticated, `false` when they cancelled.
 * @throws DeviceSlotException for any other end of the prompt.
 */
public suspend fun confirmDeviceOwner(
    activity: FragmentActivity,
    policy: DeviceSlotPolicy,
    prompt: DeviceSlotPrompt,
): Boolean = try {
    authenticate(activity, policy, prompt, crypto = null)
    true
} catch (cause: DeviceSlotException) {
    if (cause.status == ChurStatus.CANCELLED) false else throw cause
}

/**
 * The words the device authorization shows.
 *
 * The host supplies them because the host is what has resources: a string
 * frozen in this module could not be translated and would put the vault's own
 * vocabulary in a module that `docs/ARCHITECTURE.md` §9 keeps free of it.
 */
public class DeviceSlotPrompt(
    /** The prompt's title. */
    public val title: String,
    /** One line under it, saying what the authorization opens. */
    public val subtitle: String,
    /**
     * The way out.
     *
     * Shown only under [DeviceSlotPolicy.STRICT]: that policy admits no device
     * credential, and a prompt offering neither is one the platform rejects.
     */
    public val cancel: String,
)


/**
 * The authenticators the prompt of `KEY_SLOTS.md` §4 admits.
 *
 * androidx.biometric 1.1.0 validates the combination inside
 * `PromptInfo.Builder.build`: `AuthenticatorUtils.isSupportedCombination`
 * admits `BIOMETRIC_STRONG or DEVICE_CREDENTIAL` only below API 28 or above
 * API 29, and answers every other level with `IllegalArgumentException`.
 * minSdk is 29, and ADR-0017 makes API 29 the supported floor, so that
 * combination threw before the prompt was ever shown and left `wrap` and
 * `unwrap` unreachable on the floor device. `BIOMETRIC_WEAK or
 * DEVICE_CREDENTIAL` is the combination the library accepts at every level,
 * and it is the one it maps onto the framework `setDeviceCredentialAllowed`
 * of API 29.
 *
 * `BIOMETRIC_WEAK` is a floor rather than a demand, so the Class 3 sensor of
 * an ordinary API-29 device still opens the window key [DeviceSlot] builds
 * there. A device whose only biometric is Class 2 authorizes the prompt and
 * then fails the AEAD with `UserNotAuthenticatedException`, because a
 * validity window admits no token a weak factor issued; that answers
 * `PLATFORM_KEY_UNAVAILABLE`, and the device credential still opens the slot.
 *
 * `STRICT` takes the strong class alone at every level, which the library
 * accepts unconditionally.
 */
internal fun allowedAuthenticators(policy: DeviceSlotPolicy, sdkInt: Int): Int = when (policy) {
    DeviceSlotPolicy.STRICT -> BiometricManager.Authenticators.BIOMETRIC_STRONG
    DeviceSlotPolicy.CONVENIENT -> if (sdkInt >= Build.VERSION_CODES.R) {
        BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
    } else {
        BiometricManager.Authenticators.BIOMETRIC_WEAK or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
    }
}

/**
 * Whether the prompt that [allowedAuthenticators] gives [policy] can hand
 * over to a full-screen credential activity, which stops the host activity
 * as leaving the application does.
 *
 * From API 30, SystemUI shows the device credential inside the prompt, so no
 * prompt stops the activity. On API 29 the credential of a `CONVENIENT`
 * prompt is a full-screen activity: the platform's biometric service opens
 * its own confirm-credential activity for the device credential, whether the
 * user picks it from the prompt or no biometric is enrolled.
 * `STRICT` admits no credential, so its prompt stays a SystemUI dialog.
 */
public fun promptTakesScreen(policy: DeviceSlotPolicy, sdkInt: Int = Build.VERSION.SDK_INT): Boolean =
    policy == DeviceSlotPolicy.CONVENIENT && sdkInt < Build.VERSION_CODES.R

/**
 * Whether a generated key lives in secure hardware.
 *
 * From API 31 `KeyInfo.getSecurityLevel` answers directly: the TEE, StrongBox
 * and an unknown secure level pass, and software fails. An unknown level, and
 * every earlier API level, falls back to `isInsideSecureHardware`.
 */
internal fun isHardwareBacked(sdkInt: Int, securityLevel: Int, insideSecureHardware: Boolean): Boolean {
    if (sdkInt < Build.VERSION_CODES.S) return insideSecureHardware
    return when (securityLevel) {
        KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT,
        KeyProperties.SECURITY_LEVEL_STRONGBOX,
        KeyProperties.SECURITY_LEVEL_UNKNOWN_SECURE,
        -> true
        KeyProperties.SECURITY_LEVEL_SOFTWARE -> false
        else -> insideSecureHardware
    }
}

/** Before API 36.1 only the new alias proves that Chur requested an unlocked device at generation. */
internal fun permitsSlotKey(
    hardwareBacked: Boolean,
    authenticationRequired: Boolean,
    unlockedDeviceRequired: Boolean?,
    currentAlias: Boolean,
): Boolean = hardwareBacked && authenticationRequired && (unlockedDeviceRequired ?: currentAlias)

/** A key keeps its enrollment policy even when the setting changes later. */
internal fun policyOfKey(sdkInt: Int, validitySeconds: Int, authenticationType: Int): DeviceSlotPolicy =
    if (sdkInt >= Build.VERSION_CODES.R) {
        if (authenticationType and KeyProperties.AUTH_DEVICE_CREDENTIAL != 0) {
            DeviceSlotPolicy.CONVENIENT
        } else {
            DeviceSlotPolicy.STRICT
        }
    } else if (validitySeconds > 0) {
        DeviceSlotPolicy.CONVENIENT
    } else {
        DeviceSlotPolicy.STRICT
    }

/**
 * What an Android slot body carries, `KEY_SLOT_BODIES_V1.md` section 5.
 *
 * This type does not encode that record. Rust does.
 */
public class KeystoreWrapped(
    /** The 96-bit GCM nonce the cipher chose. */
    public val gcmNonce: ByteArray,
    /** The 32-byte root plus its 16-byte tag. */
    public val wrappedRootSecret: ByteArray,
) {
    /** Prints no bytes: a wrapped root is not a diagnostic value. */
    override fun toString(): String = "KeystoreWrapped(<redacted>)"
}
