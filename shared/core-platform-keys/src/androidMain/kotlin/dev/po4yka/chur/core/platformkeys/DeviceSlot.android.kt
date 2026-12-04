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

public actual class DeviceSlot public actual constructor(identifier: ByteArray) {
    private val legacyAlias = platformAlias(identifier)
    private val alias = "$legacyAlias.unlocked"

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
            .setRandomizedEncryptionRequired(true)
            .setUserAuthenticationRequired(true)
            .setUnlockedDeviceRequired(true)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val authenticators = when (policy) {
                DeviceSlotPolicy.CONVENIENT ->
                    KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL
                DeviceSlotPolicy.STRICT -> KeyProperties.AUTH_BIOMETRIC_STRONG
            }
            builder.setUserAuthenticationParameters(0, authenticators)
        } else {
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

    public suspend fun unwrap(
        activity: FragmentActivity,
        prompt: DeviceSlotPrompt,
        wrapped: KeystoreWrapped,
        slotAad: ByteArray,
    ): ByteArray {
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

        const val LEGACY_CREDENTIAL_WINDOW_SECONDS = 5
    }
}

private suspend fun authenticate(
    activity: FragmentActivity,
    policy: DeviceSlotPolicy,
    prompt: DeviceSlotPrompt,
    crypto: BiometricPrompt.CryptoObject?,
): BiometricPrompt.CryptoObject? {
    val info = try {
        promptInfo(policy, prompt)
    } catch (cause: Exception) {
        throw classify(cause, "the device refused the authorization prompt")
    }
    return withContext(Dispatchers.Main) {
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
                    if (continuation.isActive) {
                        continuation.resumeWithException(
                            DeviceSlotException(
                                statusOf(code),
                                "the device authorization did not complete",
                            ),
                        )
                    }
                }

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
        builder.setNegativeButtonText(prompt.cancel)
    }
    return builder.build()
}

private fun statusOf(code: Int): ChurStatus = when (code) {
    BiometricPrompt.ERROR_NEGATIVE_BUTTON,
    BiometricPrompt.ERROR_USER_CANCELED,
    BiometricPrompt.ERROR_CANCELED,
    -> ChurStatus.CANCELLED
    BiometricPrompt.ERROR_LOCKOUT,
    BiometricPrompt.ERROR_LOCKOUT_PERMANENT,
    -> ChurStatus.AUTHENTICATION_FAILED
    else -> ChurStatus.PLATFORM_KEY_UNAVAILABLE
}

private fun classify(cause: Exception, detail: String): DeviceSlotException =
    when (cause) {
        is DeviceSlotException -> cause
        is KeyPermanentlyInvalidatedException ->
            DeviceSlotException(ChurStatus.PLATFORM_KEY_INVALIDATED, detail, cause)
        is UserNotAuthenticatedException ->
            DeviceSlotException(ChurStatus.PLATFORM_KEY_UNAVAILABLE, detail, cause)
        is AEADBadTagException ->
            DeviceSlotException(ChurStatus.AUTHENTICATION_FAILED, detail, cause)
        else -> DeviceSlotException(ChurStatus.PLATFORM_KEY_UNAVAILABLE, detail, cause)
    }

public fun ownerFactorEnrolled(context: Context, policy: DeviceSlotPolicy): Boolean =
    when (BiometricManager.from(context).canAuthenticate(allowedAuthenticators(policy, Build.VERSION.SDK_INT))) {
        BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED,
        BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE,
        -> false
        else -> true
    }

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

public class DeviceSlotPrompt(
    public val title: String,
    public val subtitle: String,
    public val cancel: String,
)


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

public fun promptTakesScreen(policy: DeviceSlotPolicy, sdkInt: Int = Build.VERSION.SDK_INT): Boolean =
    policy == DeviceSlotPolicy.CONVENIENT && sdkInt < Build.VERSION_CODES.R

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

internal fun permitsSlotKey(
    hardwareBacked: Boolean,
    authenticationRequired: Boolean,
    unlockedDeviceRequired: Boolean?,
    currentAlias: Boolean,
): Boolean = hardwareBacked && authenticationRequired && (unlockedDeviceRequired ?: currentAlias)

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

public class KeystoreWrapped(
    public val gcmNonce: ByteArray,
    public val wrappedRootSecret: ByteArray,
) {
    override fun toString(): String = "KeystoreWrapped(<redacted>)"
}
