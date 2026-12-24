package org.linuxdo.android.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.linuxdo.android.Config

@Serializable
data class AccountSession(
    val userId: Long,
    val username: String,
    val name: String? = null,
    val avatarTemplate: String? = null,
    val animatedAvatar: String? = null,
    val trustLevel: Int? = null,
    val token: String,
    val forumSession: String? = null,
    val lastActiveAt: Long = System.currentTimeMillis(),
    /** 非活跃账号最近一次隔离会话保活成功时刻；不等同于用户实际活跃时间。 */
    val lastKeepAliveAt: Long = 0L,
    /** 最近一次保活尝试时刻，用于限制失效账号在前台反复探测。 */
    val lastKeepAliveAttemptAt: Long = 0L,
) {
    /** _forum_session 可缺省，_t 和合法用户 ID 是本地热挂载的必要条件。 */
    val hasUsableCredentials: Boolean
        get() = userId > 0L && token.isNotBlank()
}

@Serializable
private data class StoredAccounts(
    val activeUserId: Long = 0L,
    val accounts: List<AccountSession> = emptyList(),
)

class AccountManager(context: Context) {
    private val preferences: SharedPreferences = encryptedPreferences(context)
    private val json = Json { ignoreUnknownKeys = true }
    @Volatile
    private var memoryCache: StoredAccounts? = null
    private var storageFailure: EncryptedStorageUnavailableException? = null

    data class AccountSnapshot(
        val accounts: List<AccountSession>,
        val activeUserId: Long,
        val storageAvailable: Boolean = true,
        val error: String? = null,
    )

    @Synchronized
    fun snapshot(): AccountSnapshot {
        val current = try {
            read()
        } catch (error: EncryptedStorageUnavailableException) {
            val previous = memoryCache
            return AccountSnapshot(
                accounts = previous?.accounts.orEmpty().sortedByDescending { it.lastActiveAt },
                activeUserId = previous?.activeUserId ?: 0L,
                storageAvailable = false,
                error = error.message,
            )
        }
        return AccountSnapshot(
            accounts = current.accounts.sortedByDescending { it.lastActiveAt },
            activeUserId = current.activeUserId,
        )
    }

    @Synchronized
    fun accounts(): List<AccountSession> = read().accounts.sortedByDescending { it.lastActiveAt }

    @Synchronized
    fun activeUserId(): Long = read().activeUserId

    @Synchronized
    fun account(userId: Long): AccountSession? = read().accounts.firstOrNull { it.userId == userId }

    @Synchronized
    fun canAddAccount(): Boolean = read().accounts.size < MAX_ACCOUNTS

    @Synchronized
    fun remember(
        userId: Long,
        username: String,
        cookies: Map<String, String>,
        user: DiscourseUser? = null,
    ): AccountSession? {
        val token = cookies[Config.SESSION_COOKIE]?.takeIf(String::isNotBlank) ?: return null
        if (userId <= 0L || username.isBlank()) return null
        val current = read()
        val existing = current.accounts.firstOrNull { it.userId == userId }
        if (existing == null && current.accounts.size >= MAX_ACCOUNTS) {
            return null
        }
        val animated = user?.animatedAvatar?.takeIf(::isAnimatedAvatarPath)
            ?: AvatarCache.get(username)?.takeIf(::isAnimatedAvatarPath)
            ?: existing?.animatedAvatar?.takeIf(::isAnimatedAvatarPath)
        val account = AccountSession(
            userId = userId,
            username = username,
            name = user?.name ?: existing?.name,
            avatarTemplate = user?.avatarTemplate ?: existing?.avatarTemplate,
            animatedAvatar = animated,
            trustLevel = user?.trustLevel ?: existing?.trustLevel,
            token = token,
            forumSession = cookies[FORUM_SESSION_COOKIE] ?: existing?.forumSession,
            lastActiveAt = System.currentTimeMillis(),
            lastKeepAliveAt = existing?.lastKeepAliveAt ?: 0L,
            lastKeepAliveAttemptAt = existing?.lastKeepAliveAttemptAt ?: 0L,
        )
        write(current.copy(activeUserId = userId, accounts = (current.accounts.filterNot { it.userId == userId } + account)))
        return account
    }

    /** 日常轮换和撤销同步到活动槽位，不能把槽位里更旧的令牌重新灌回主站。 */
    @Synchronized
    fun updateActiveSessionCookies(userId: Long, cookies: Map<String, String>) {
        if (userId <= 0L) return
        val current = read()
        if (current.activeUserId != userId) return
        val account = current.accounts.firstOrNull { it.userId == userId } ?: return
        val token = cookies[Config.SESSION_COOKIE].orEmpty()
        val forumSession = cookies[FORUM_SESSION_COOKIE]?.takeIf { token.isNotBlank() && it.isNotBlank() }
        if (account.token == token && account.forumSession == forumSession) return
        val updated = account.copy(token = token, forumSession = forumSession)
        write(current.copy(accounts = current.accounts.map { if (it.userId == userId) updated else it }))
    }

    @Synchronized
    fun setActive(userId: Long) {
        val current = read()
        val account = current.accounts.firstOrNull { it.userId == userId } ?: return
        write(current.copy(
            activeUserId = userId,
            accounts = current.accounts.filterNot { it.userId == userId } + account.copy(lastActiveAt = System.currentTimeMillis()),
        ))
    }

    /**
     * 仅更新非活跃账号的保活结果。不会改动当前活动槽位，也不会把保活视为用户活跃操作。
     */
    @Synchronized
    fun recordKeepAlive(
        userId: Long,
        token: String? = null,
        forumSession: String? = null,
        timestamp: Long = System.currentTimeMillis(),
    ): AccountSession? {
        val current = read()
        val account = current.accounts.firstOrNull { it.userId == userId } ?: return null
        val updated = account.copy(
            token = token?.takeIf(String::isNotBlank) ?: account.token,
            forumSession = forumSession?.takeIf(String::isNotBlank) ?: account.forumSession,
            lastKeepAliveAt = timestamp,
            lastKeepAliveAttemptAt = timestamp,
        )
        write(current.copy(accounts = current.accounts.filterNot { it.userId == userId } + updated))
        return updated
    }

    @Synchronized
    fun recordKeepAliveAttempt(userId: Long, timestamp: Long = System.currentTimeMillis()) {
        val current = read()
        val account = current.accounts.firstOrNull { it.userId == userId } ?: return
        write(current.copy(
            accounts = current.accounts.filterNot { it.userId == userId } +
                account.copy(lastKeepAliveAttemptAt = timestamp),
        ))
    }

    @Synchronized
    fun remove(userId: Long) {
        val current = read()
        val nextAccounts = current.accounts.filterNot { it.userId == userId }
        val nextActive = if (current.activeUserId == userId) {
            nextAccounts.firstOrNull()?.userId ?: 0L
        } else {
            current.activeUserId
        }
        write(current.copy(activeUserId = nextActive, accounts = nextAccounts), listOf(userId))
    }

    @Synchronized
    fun clear() {
        val current = read()
        write(StoredAccounts(), current.accounts.map { it.userId })
    }

    @Synchronized
    fun nativeMailCredentials(userId: Long): NativeMailCredentials? {
        require(userId > 0L)
        return preferences.getString("$KEY_NATIVE_MAIL$userId", null)?.let {
            json.decodeFromString<NativeMailCredentials>(it)
        }
    }

    @Synchronized
    fun saveNativeMailCredentials(userId: Long, credentials: NativeMailCredentials) {
        require(userId > 0L)
        if (!preferences.edit().putString("$KEY_NATIVE_MAIL$userId", json.encodeToString(credentials)).commit()) {
            throw EncryptedStorageUnavailableException()
        }
    }

    @Synchronized
    fun forgetNativeMailCredentials(userId: Long) {
        require(userId > 0L)
        if (!preferences.edit().remove("$KEY_NATIVE_MAIL$userId").commit()) throw EncryptedStorageUnavailableException()
    }

    @Synchronized
    fun updateAnimatedAvatar(username: String, animatedAvatar: String) {
        if (username.isBlank() || animatedAvatar.isBlank() || !isAnimatedAvatarPath(animatedAvatar)) return
        AvatarCache.record(username, animatedAvatar)
        val current = read()
        var changed = false
        val cleanName = username.trim().removePrefix("@")
        val nextAccounts = current.accounts.map { account ->
            if (account.username.equals(cleanName, ignoreCase = true)) {
                if (account.animatedAvatar != animatedAvatar) {
                    changed = true
                    account.copy(animatedAvatar = animatedAvatar)
                } else account
            } else account
        }
        if (changed) {
            write(current.copy(accounts = nextAccounts))
        }
    }

    @Synchronized
    fun updateTrustLevel(
        trustLevel: Int,
        userId: Long? = null,
        username: String? = null,
    ): Boolean {
        if (trustLevel !in 0..4) return false
        val validUserId = userId?.takeIf { it > 0L }
        val cleanName = username?.trim()?.removePrefix("@")?.takeIf { it.isNotBlank() }
        if (validUserId == null && cleanName == null) return false
        val current = read()
        var changed = false
        val nextAccounts = current.accounts.map { account ->
            val matches = if (validUserId != null) {
                account.userId == validUserId
            } else {
                account.username.equals(cleanName, ignoreCase = true)
            }
            if (matches && account.trustLevel != trustLevel) {
                changed = true
                account.copy(trustLevel = trustLevel)
            } else {
                account
            }
        }
        if (changed) {
            write(current.copy(accounts = nextAccounts))
        }
        return changed
    }

    private fun read(): StoredAccounts {
        if (storageFailure == null) memoryCache?.let { return it }
        try {
            val raw = preferences.getString(KEY_ACCOUNTS, null)
            val loaded = if (raw == null) StoredAccounts() else json.decodeFromString<StoredAccounts>(raw)
            loaded.accounts.forEach { account ->
                if (!account.animatedAvatar.isNullOrBlank() && isAnimatedAvatarPath(account.animatedAvatar)) {
                    AvatarCache.record(account.username, account.animatedAvatar)
                }
            }
            memoryCache = loaded
            storageFailure = null
            return loaded
        } catch (error: Exception) {
            val failure = error as? EncryptedStorageUnavailableException ?: EncryptedStorageUnavailableException(error)
            storageFailure = failure
            throw failure
        }
    }

    private fun write(value: StoredAccounts, removedMailAccounts: List<Long> = emptyList()) {
        try {
            val editor = preferences.edit().putString(KEY_ACCOUNTS, json.encodeToString(value))
            removedMailAccounts.forEach { editor.remove("$KEY_NATIVE_MAIL$it") }
            if (!editor.commit()) {
                throw EncryptedStorageUnavailableException()
            }
            memoryCache = value
            storageFailure = null
        } catch (error: Exception) {
            val failure = error as? EncryptedStorageUnavailableException ?: EncryptedStorageUnavailableException(error)
            storageFailure = failure
            throw failure
        }
    }

    companion object {
        const val MAX_ACCOUNTS = 3
        private const val PREFS_NAME = "account_sessions_secure"
        private const val KEY_ACCOUNTS = "accounts"
        private const val KEY_NATIVE_MAIL = "native_mail_"
        private const val FORUM_SESSION_COOKIE = "_forum_session"

        fun encryptedPreferences(context: Context): SharedPreferences =
            SafeEncryptedPrefs.open(context, PREFS_NAME)
    }
}
