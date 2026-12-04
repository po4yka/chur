package dev.po4yka.chur.core.platformkeys

import dev.po4yka.chur.core.model.ChurStatus
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFDictionarySetValue
import platform.CoreFoundation.CFMutableDictionaryRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFRetain
import platform.CoreFoundation.CFTypeRefVar
import platform.CoreFoundation.kCFAllocatorDefault
import platform.CoreFoundation.kCFBooleanTrue
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSData
import platform.Foundation.NSArray
import platform.Foundation.NSDictionary
import platform.Foundation.create
import platform.LocalAuthentication.LAContext
import platform.Security.SecAccessControlCreateWithFlags
import platform.Security.SecItemAdd
import platform.Security.SecItemCopyMatching
import platform.Security.SecItemDelete
import platform.Security.SecRandomCopyBytes
import platform.Security.errSecItemNotFound
import platform.Security.errSecDuplicateItem
import platform.Security.errSecSuccess
import platform.Security.errSecUserCanceled
import platform.Security.kSecAccessControlBiometryCurrentSet
import platform.Security.kSecAccessControlUserPresence
import platform.Security.kSecAttrAccessControl
import platform.Security.kSecAttrAccessibleWhenUnlockedThisDeviceOnly
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrService
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.Security.kSecMatchLimit
import platform.Security.kSecMatchLimitOne
import platform.Security.kSecMatchLimitAll
import platform.Security.kSecRandomDefault
import platform.Security.kSecReturnAttributes
import platform.Security.kSecReturnData
import platform.Security.kSecUseAuthenticationContext
import platform.Security.kSecValueData
import platform.posix.memcpy

@OptIn(ExperimentalForeignApi::class)
public actual class DeviceSlot public actual constructor(
    identifier: ByteArray,
) {
    private val account: String = platformAlias(identifier)

    public actual fun provision(policy: DeviceSlotPolicy) {
        val secret = randomBytes(SECRET_BYTES)
        try {
            storeSecret(policy, secret)
        } finally {
            secret.fill(0)
        }
    }

    public fun storeSecret(policy: DeviceSlotPolicy, secret: ByteArray) {
        require(secret.size == SECRET_BYTES)
        if (isProvisioned()) {
            throw DeviceSlotException(
                ChurStatus.CONFLICT,
                "a Keychain item already exists for this slot identity",
            )
        }
        val flags = when (policy) {
            DeviceSlotPolicy.CONVENIENT -> kSecAccessControlUserPresence
            DeviceSlotPolicy.STRICT -> kSecAccessControlBiometryCurrentSet
        }
        memScoped {
            val error = alloc<CFTypeRefVar>()
            val access = SecAccessControlCreateWithFlags(
                kCFAllocatorDefault,
                kSecAttrAccessibleWhenUnlockedThisDeviceOnly,
                flags,
                error.ptr.reinterpret(),
            ) ?: run {
                error.value?.let { CFRelease(it) }
                throw DeviceSlotException(
                    ChurStatus.PLATFORM_KEY_UNAVAILABLE,
                    "the device offers no factor for the requested policy",
                )
            }
            try {
                withKeychainQuery(
                    { query -> CFDictionarySetValue(query, kSecAttrAccessControl, access) },
                ) { query ->
                    val data = CFBridgingRetain(secret.toNSData())
                    try {
                        CFDictionarySetValue(query, kSecValueData, data)
                        val status = SecItemAdd(query, null)
                        if (status != errSecSuccess) {
                            throw DeviceSlotException(
                                if (status == errSecDuplicateItem) ChurStatus.CONFLICT
                                else ChurStatus.PLATFORM_KEY_UNAVAILABLE,
                                "the Keychain refused to store a slot secret",
                            )
                        }
                    } finally {
                        CFRelease(data)
                    }
                }
            } finally {
                CFRelease(access)
            }
        }
    }

    public actual fun isProvisioned(): Boolean {
        val status =
            withKeychainQuery({ }) { query ->
                memScoped {
                    val result = alloc<CFTypeRefVar>()
                    val code = SecItemCopyMatching(query, result.ptr)
                    result.value?.let { CFRelease(it) }
                    code
                }
            }
        return status == errSecSuccess
    }

    public actual fun destroy() {
        val status = withKeychainQuery({ }) { query -> SecItemDelete(query) }
        if (status != errSecSuccess && status != errSecItemNotFound) {
            throw DeviceSlotException(
                ChurStatus.PLATFORM_KEY_UNAVAILABLE,
                "the Keychain refused to delete a slot secret",
            )
        }
    }

    public fun releaseSecret(context: LAContext? = null): ByteArray {
        val retainedContext = context?.let { CFBridgingRetain(it) }
        val bytes = try {
            withKeychainQuery(
                { query ->
                    CFDictionarySetValue(query, kSecReturnData, kCFBooleanTrue)
                    CFDictionarySetValue(query, kSecMatchLimit, kSecMatchLimitOne)
                    if (retainedContext != null) {
                        CFDictionarySetValue(query, kSecUseAuthenticationContext, retainedContext)
                    }
                },
            ) { query ->
                memScoped {
                    val result = alloc<CFTypeRefVar>()
                    val status = SecItemCopyMatching(query, result.ptr)
                    when (status) {
                        errSecSuccess -> {
                            val data =
                                CFBridgingRelease(result.value) as? NSData
                                    ?: throw DeviceSlotException(
                                        ChurStatus.PLATFORM_KEY_UNAVAILABLE,
                                        "the Keychain returned no slot secret",
                                    )
                            data.toByteArray()
                        }

                        errSecItemNotFound -> {
                            throw DeviceSlotException(
                                ChurStatus.PLATFORM_KEY_INVALIDATED,
                                "the Keychain no longer holds this slot secret",
                            )
                        }

                        errSecUserCanceled -> {
                            throw DeviceSlotException(
                                ChurStatus.CANCELLED,
                                "the user cancelled Keychain authorization",
                            )
                        }

                        else -> {
                            throw DeviceSlotException(
                                ChurStatus.PLATFORM_KEY_UNAVAILABLE,
                                "the Keychain refused to release a slot secret",
                            )
                        }
                    }
                }
            }
        } finally {
            retainedContext?.let { CFRelease(it) }
        }
        if (bytes.size != SECRET_BYTES) {
            bytes.fill(0)
            throw DeviceSlotException(
                ChurStatus.PLATFORM_KEY_INVALIDATED,
                "the stored slot secret is not 32 bytes",
            )
        }
        return bytes
    }

    private inline fun <T> withKeychainQuery(
        configure: (CFMutableDictionaryRef) -> Unit,
        body: (CFMutableDictionaryRef) -> T,
    ): T {
        val query =
            CFDictionaryCreateMutable(kCFAllocatorDefault, 0, null, null)
                ?: throw DeviceSlotException(
                    ChurStatus.INTERNAL_FAILURE,
                    "could not allocate a Keychain query",
                )
        val service = CFBridgingRetain(SERVICE)
        val account = CFBridgingRetain(account)
        try {
            CFDictionarySetValue(query, kSecClass, kSecClassGenericPassword)
            CFDictionarySetValue(query, kSecAttrService, service)
            CFDictionarySetValue(query, kSecAttrAccount, account)
            configure(query)
            return body(query)
        } finally {
            CFRelease(account)
            CFRelease(service)
            CFRelease(query)
        }
    }

    private companion object {
        const val SECRET_BYTES = 32
    }
}

@OptIn(ExperimentalForeignApi::class)
public fun appleDeviceSlotIds(): List<ByteArray> {
    val query = CFDictionaryCreateMutable(kCFAllocatorDefault, 0, null, null)
        ?: throw DeviceSlotException(ChurStatus.INTERNAL_FAILURE, "could not allocate a Keychain query")
    val service = CFBridgingRetain(SERVICE)
    val context = CFBridgingRetain(LAContext().apply { interactionNotAllowed = true })
    try {
        CFDictionarySetValue(query, kSecClass, kSecClassGenericPassword)
        CFDictionarySetValue(query, kSecAttrService, service)
        CFDictionarySetValue(query, kSecReturnAttributes, kCFBooleanTrue)
        CFDictionarySetValue(query, kSecMatchLimit, kSecMatchLimitAll)
        CFDictionarySetValue(query, kSecUseAuthenticationContext, context)
        return memScoped {
            val result = alloc<CFTypeRefVar>()
            when (val status = SecItemCopyMatching(query, result.ptr)) {
                errSecItemNotFound -> emptyList()
                errSecSuccess -> {
                    val accounts = CFBridgingRelease(result.value) as? NSArray
                        ?: throw DeviceSlotException(ChurStatus.PLATFORM_KEY_UNAVAILABLE, "the Keychain returned no slot accounts")
                    val accountKey = CFBridgingRelease(CFRetain(kSecAttrAccount)) as String
                    (0 until accounts.count.toInt()).mapNotNull account@{ index ->
                        val attributes = accounts.objectAtIndex(index.toULong()) as? NSDictionary
                        val account = attributes?.objectForKey(accountKey) as? String
                        if (account == null || !account.startsWith(ACCOUNT_PREFIX) ||
                            account.length != ACCOUNT_PREFIX.length + 32
                        ) return@account null
                        val id = ByteArray(16)
                        for (byteIndex in id.indices) {
                            val value = account.substring(
                                ACCOUNT_PREFIX.length + byteIndex * 2,
                                ACCOUNT_PREFIX.length + byteIndex * 2 + 2,
                            ).toIntOrNull(16) ?: return@account null
                            id[byteIndex] = value.toByte()
                        }
                        id
                    }
                }
                else -> throw DeviceSlotException(ChurStatus.PLATFORM_KEY_UNAVAILABLE, "the Keychain refused to list slot accounts")
            }
        }
    } finally {
        CFRelease(context)
        CFRelease(service)
        CFRelease(query)
    }
}

public fun newAppleSlotIdentifier(): ByteArray = randomBytes(16)

@OptIn(ExperimentalForeignApi::class)
private fun randomBytes(count: Int): ByteArray {
    val out = ByteArray(count)
    val status = out.usePinned { pinned ->
        SecRandomCopyBytes(kSecRandomDefault, count.toULong(), pinned.addressOf(0))
    }
    if (status != errSecSuccess) {
        throw DeviceSlotException(
            ChurStatus.INTERNAL_FAILURE,
            "the operating-system CSPRNG failed and there is no fallback",
        )
    }
    return out
}

private const val SERVICE = "dev.po4yka.chur"
private const val ACCOUNT_PREFIX = "dev.po4yka.chur.slot."

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private fun ByteArray.toNSData(): NSData =
    usePinned { pinned ->
        NSData.create(bytes = pinned.addressOf(0), length = size.toULong())
    }

@OptIn(ExperimentalForeignApi::class)
private fun NSData.toByteArray(): ByteArray {
    val out = ByteArray(length.toInt())
    if (out.isNotEmpty()) {
        out.usePinned { pinned ->
            memcpy(pinned.addressOf(0), bytes, length)
        }
    }
    return out
}
