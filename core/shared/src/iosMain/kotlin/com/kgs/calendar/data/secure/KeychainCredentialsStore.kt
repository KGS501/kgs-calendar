package com.kgs.calendar.data.secure

import com.kgs.calendar.data.remote.DavOrigins
import com.kgs.calendar.json.JSONObject
import com.kgs.calendar.platform.KgsLock
import com.kgs.calendar.platform.toByteArray
import com.kgs.calendar.platform.toNSData
import com.kgs.calendar.platform.withLock
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.CoreFoundation.CFDictionaryAddValue
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFDictionaryRef
import platform.CoreFoundation.CFMutableDictionaryRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFTypeRef
import platform.CoreFoundation.CFTypeRefVar
import platform.CoreFoundation.kCFBooleanTrue
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSData
import platform.Security.SecItemAdd
import platform.Security.SecItemCopyMatching
import platform.Security.SecItemDelete
import platform.Security.errSecSuccess
import platform.Security.kSecAttrAccessible
import platform.Security.kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrService
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.Security.kSecMatchLimit
import platform.Security.kSecMatchLimitOne
import platform.Security.kSecReturnData
import platform.Security.kSecValueData

/**
 * App passwords in the iOS Keychain, one generic-password item per account. Readable after the
 * first unlock, so background refresh can sync.
 */
class KeychainCredentialsStore(
    private val service: String = "com.kgs501.kgscalendar.credentials",
) : CredentialsStore {
    private val knownAccountsKey = "__accounts__"
    private val lock = KgsLock()

    override fun save(credentials: StoredCredentials) = save(CredentialsStore.PRIMARY_ID, credentials)

    override fun save(accountId: String, credentials: StoredCredentials) = lock.withLock {
        val json = JSONObject()
            .put("server", credentials.serverUrl)
            .put("username", credentials.username)
            .put("appPassword", credentials.appPassword)
            .put("approvedOrigins", credentials.origins.approved.joinToString(" "))
            .put("davOrigin", credentials.origins.davOrigin.orEmpty())
            .toString()
        write(accountId, json.encodeToByteArray())
        val accounts = knownAccounts() + accountId
        write(knownAccountsKey, accounts.joinToString("\n").encodeToByteArray())
    }

    override fun get(accountId: String): StoredCredentials? = lock.withLock {
        val json = read(accountId)?.decodeToString() ?: return@withLock null
        runCatching {
            val o = JSONObject(json)
            StoredCredentials(
                o.getString("server"),
                o.getString("username"),
                o.getString("appPassword"),
                DavOrigins(
                    approved = o.optString("approvedOrigins").split(' ').filter { it.isNotBlank() }.toSet(),
                    davOrigin = o.optString("davOrigin").takeIf { it.isNotBlank() },
                ),
            )
        }.getOrNull()
    }

    override fun clear() = lock.withLock {
        withQuery(account = null) {
            SecItemDelete(dict as CFDictionaryRef)
        }
        Unit
    }

    override fun clear(accountId: String) = lock.withLock {
        delete(accountId)
        val remaining = knownAccounts() - accountId
        if (remaining.isEmpty()) {
            delete(knownAccountsKey)
        } else {
            write(knownAccountsKey, remaining.joinToString("\n").encodeToByteArray())
        }
    }

    private fun knownAccounts(): Set<String> =
        read(knownAccountsKey)?.decodeToString()?.split('\n')?.filter { it.isNotBlank() }?.toSet().orEmpty()

    private fun <T> withQuery(
        account: String? = null,
        block: QueryBuilder.() -> T,
    ): T {
        val builder = QueryBuilder()
        return try {
            builder.addRaw(kSecClass, kSecClassGenericPassword)
            builder.addObject(kSecAttrService, service)
            if (account != null) builder.addObject(kSecAttrAccount, account)
            builder.block()
        } finally {
            builder.release()
        }
    }

    private class QueryBuilder {
        val dict: CFMutableDictionaryRef = checkNotNull(CFDictionaryCreateMutable(null, 0, null, null)) {
            "Failed to allocate Keychain query dictionary"
        }
        private val retained = mutableListOf<CFTypeRef>()

        fun addRaw(key: CFTypeRef?, value: CFTypeRef?) {
            CFDictionaryAddValue(dict, key, value)
        }

        fun addObject(key: CFTypeRef?, value: Any) {
            val ref = checkNotNull(CFBridgingRetain(value)) { "Failed to bridge Keychain value" }
            retained += ref
            CFDictionaryAddValue(dict, key, ref)
        }

        fun release() {
            CFRelease(dict)
            for (ref in retained) {
                CFRelease(ref)
            }
            retained.clear()
        }
    }

    private fun write(account: String, bytes: ByteArray) {
        delete(account)
        withQuery(account) {
            addObject(kSecValueData, bytes.toNSData())
            addRaw(kSecAttrAccessible, kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly)
            val status = SecItemAdd(dict as CFDictionaryRef, null)
            check(status == errSecSuccess) { "Keychain write failed ($status)" }
        }
    }

    @OptIn(BetaInteropApi::class)
    private fun read(account: String): ByteArray? = withQuery(account) {
        addRaw(kSecReturnData, kCFBooleanTrue)
        addRaw(kSecMatchLimit, kSecMatchLimitOne)
        memScoped {
            val result = alloc<CFTypeRefVar>()
            val status = SecItemCopyMatching(dict as CFDictionaryRef, result.ptr)
            if (status != errSecSuccess) return@memScoped null
            val data = CFBridgingRelease(result.value) as? NSData ?: return@memScoped null
            data.toByteArray()
        }
    }

    private fun delete(account: String) {
        withQuery(account) {
            SecItemDelete(dict as CFDictionaryRef)
        }
    }
}
