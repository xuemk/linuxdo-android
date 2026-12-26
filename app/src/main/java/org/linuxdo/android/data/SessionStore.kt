package org.linuxdo.android.data

import android.content.Context
import android.content.SharedPreferences
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.webkit.CookieManager
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import okhttp3.Cookie
import org.json.JSONObject
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import androidx.webkit.CookieManagerCompat
import androidx.webkit.WebViewFeature
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.linuxdo.android.Config

class EncryptedStorageUnavailableException(cause: Throwable? = null) :
    IllegalStateException("安全存储暂时不可用，原有数据已保留，请稍后重试", cause)

internal object SafeEncryptedPrefs {
    private const val TAG = "SafeEncryptedPrefs"
    private const val RETRY_INTERVAL_MILLIS = 1_000L
    private val cache = mutableMapOf<String, SharedPreferences>()

    @Synchronized
    fun open(context: Context, prefsName: String): SharedPreferences = cache.getOrPut(prefsName) {
        RecoverablePreferences(context.applicationContext ?: context, prefsName)
    }

    private class RecoverablePreferences(
        private val context: Context,
        private val prefsName: String,
    ) : SharedPreferences {
        private var delegate: SharedPreferences? = null
        private var lastFailure: EncryptedStorageUnavailableException? = null
        private var retryAtMillis = 0L
        private var unconfirmedWrite: Map<String, *>? = null
        private val listeners = mutableSetOf<SharedPreferences.OnSharedPreferenceChangeListener>()
        private val changeListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            val snapshot = synchronized(this) { listeners.toList() }
            snapshot.forEach { it.onSharedPreferenceChanged(this, key) }
        }

        @Synchronized
        private fun <T> access(action: (SharedPreferences) -> T): T {
            lastFailure?.let { if (SystemClock.elapsedRealtime() < retryAtMillis) throw it }
            try {
                val current = delegate ?: build().also {
                    // 完整验证已有值后才允许写入，读取失败不能被当成空库覆盖。
                    it.all
                    it.registerOnSharedPreferenceChangeListener(changeListener)
                    delegate = it
                }
                unconfirmedWrite?.let { snapshot ->
                    val editor = current.edit().clear()
                    snapshot.forEach { (key, value) ->
                        when (value) {
                            null -> Unit
                            is String -> editor.putString(key, value)
                            is Boolean -> editor.putBoolean(key, value)
                            is Int -> editor.putInt(key, value)
                            is Long -> editor.putLong(key, value)
                            is Float -> editor.putFloat(key, value)
                            is Set<*> -> {
                                check(value.all { it is String }) { "加密存储集合类型无效" }
                                editor.putStringSet(key, value.filterIsInstance<String>().toSet())
                            }
                            else -> error("加密存储值类型无效")
                        }
                    }
                    if (!editor.commit()) throw EncryptedStorageUnavailableException()
                    unconfirmedWrite = null
                }
                val result = action(current)
                if (lastFailure != null) {
                    org.linuxdo.android.net.NetDiagnostics.log("加密存储已恢复($prefsName)，继续使用原有数据")
                }
                lastFailure = null
                return result
            } catch (error: Exception) {
                delegate?.unregisterOnSharedPreferenceChangeListener(changeListener)
                delegate = null
                val failure = error as? EncryptedStorageUnavailableException
                    ?: EncryptedStorageUnavailableException(error)
                lastFailure = failure
                retryAtMillis = SystemClock.elapsedRealtime() + RETRY_INTERVAL_MILLIS
                Log.e(TAG, "加密存储访问失败($prefsName)，保留原文件并等待重试", error)
                org.linuxdo.android.net.NetDiagnostics.log(
                    "加密存储暂不可用($prefsName): ${error.javaClass.simpleName}，未删除或覆盖原数据",
                )
                throw failure
            }
        }

        private fun build(): SharedPreferences = EncryptedSharedPreferences.create(
            context,
            prefsName,
            MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )

        override fun getAll(): MutableMap<String, *> = access { HashMap(it.all) }
        override fun getString(key: String?, defValue: String?): String? = access { it.getString(key, defValue) }
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            access { it.getStringSet(key, defValues)?.toMutableSet() }
        override fun getInt(key: String?, defValue: Int): Int = access { it.getInt(key, defValue) }
        override fun getLong(key: String?, defValue: Long): Long = access { it.getLong(key, defValue) }
        override fun getFloat(key: String?, defValue: Float): Float = access { it.getFloat(key, defValue) }
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = access { it.getBoolean(key, defValue) }
        override fun contains(key: String?): Boolean = access { it.contains(key) }

        override fun edit(): SharedPreferences.Editor {
            access { Unit }
            return object : SharedPreferences.Editor {
                private val updates = mutableListOf<(SharedPreferences.Editor) -> Unit>()
                override fun putString(key: String?, value: String?): SharedPreferences.Editor = apply {
                    updates += { it.putString(key, value) }
                }
                override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor = apply {
                    val copy = values?.toSet()
                    updates += { it.putStringSet(key, copy) }
                }
                override fun putInt(key: String?, value: Int): SharedPreferences.Editor = apply { updates += { it.putInt(key, value) } }
                override fun putLong(key: String?, value: Long): SharedPreferences.Editor = apply { updates += { it.putLong(key, value) } }
                override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = apply { updates += { it.putFloat(key, value) } }
                override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = apply { updates += { it.putBoolean(key, value) } }
                override fun remove(key: String?): SharedPreferences.Editor = apply { updates += { it.remove(key) } }
                override fun clear(): SharedPreferences.Editor = apply { updates += { it.clear() } }
                override fun commit(): Boolean = access { preferences ->
                    val editor = preferences.edit()
                    updates.forEach { it(editor) }
                    if (!editor.commit()) {
                        // commit 失败时 Android 内存已经更新；确认重写前不能把这些值当作已落盘数据。
                        unconfirmedWrite = preferences.all.mapValues { (_, value) ->
                            if (value is Set<*>) value.toSet() else value
                        }
                        throw EncryptedStorageUnavailableException()
                    }
                    true
                }
                override fun apply() {
                    access { preferences ->
                        val editor = preferences.edit()
                        updates.forEach { it(editor) }
                        editor.apply()
                    }
                }
            }
        }

        @Synchronized
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {
            if (listener != null) listeners.add(listener)
        }

        @Synchronized
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {
            if (listener != null) listeners.remove(listener)
        }
    }
}

internal object NoExcerptModeMigration {
    private const val KEY_APPLIED = "feed_no_excerpt_default_v1"

    @Synchronized
    fun applyTo(preferences: SharedPreferences) {
        if (preferences.getBoolean(KEY_APPLIED, false)) return
        preferences.edit()
            .putString(SessionStore.KEY_FEED_DISPLAY_MODE, "no_excerpt")
            .remove(SessionStore.KEY_FEED_GRAPHIC_MODE)
            .putBoolean(KEY_APPLIED, true)
            .apply()
    }
}

/**
 * 会话 Cookie 的加密持久化,同时负责与 WebView CookieManager 双向同步。
 *
 * 约定:WebView 的 CookieManager 是"现场真相";只要它非空就以它为准并回写加密存储,
 * 只有它为空(例如 WebView 数据被清)时才用加密存储恢复。
 * 涉及 CookieManager 的方法请在主线程调用。
 */
class SessionStore(context: Context) : org.linuxdo.android.net.DohConfigProvider {
    private val prefs: SharedPreferences = createPrefs(context)
    /** 当前活跃账号的备份凭据回退提供者（由容器注入，在加密库或 WebView 意外丢失 _t 时兜底恢复）。 */
    var accountCookieFallback: ((expectedUserId: Long) -> Map<String, String>?)? = null
    var onAccountCookiesChanged: ((userId: Long, cookies: Map<String, String>) -> Unit)? = null
    /** 2xx/3xx 等非强登出响应携带 _t 过期/删除指令时，暂缓直接抹除并回调上层触发单飞 /session/current 二次核验。 */
    var onDeferredSessionDeletion: ((generation: Long, sentTokenHash: String, source: String, path: String) -> Unit)? = null
    @Volatile var cookieVersion: Long = 0L
        private set
    @Volatile var sessionGeneration: Long = 1L
        private set
    @Volatile var sessionChanging: Boolean = false
        private set
    @Volatile var verificationRequired: Boolean = false
        private set
    private val cookieMutationGate = Mutex()
    private val rateLimitPersistenceLock = Any()
    private val challengedClearanceLock = Any()
    private val challengedClearances = LinkedHashSet<String>()
    private val challengedClearanceFps = LinkedHashSet<String>()
    private var challengedClearancePauseUntil = 0L
    private val clearanceGenerationCounter = java.util.concurrent.atomic.AtomicLong(1L)
    private val clearanceGenByFp = LinkedHashMap<String, Long>()
    @Volatile private var activeClearanceValue: String? = null
    @Volatile private var activeClearanceFp: String = "-"
    @Volatile private var activeClearanceExpiresAtMs: Long = 0L
    /** 在位票是否已在当前网络下得到证实（主站 2xx 或刚过盾换入）；切网/切代理/换 DoH 后失效。 */
    private var activeClearanceVerifiedInCurrentNetwork = false
    private var clearanceNetworkEpoch = 0L
    @Volatile private var freshClearanceGraceUntilElapsed = 0L
    @Volatile private var sameGenHard403Hits = 0
    @Volatile private var firstSameGenHard403AtElapsed = 0L
    @Volatile private var cachedPublicTurnstileSitekey: String? = null
    /** 永久作废凭据的 SHA-256（按加入顺序），首次访问时从磁盘懒加载；只受 [challengedClearanceLock] 保护。 */
    private var revokedClearanceHashes: MutableList<String>? = null
    private val clearanceRecoveryLock = Any()
    private val clearanceRecoveryIds = mutableSetOf<Long>()
    private var nextClearanceRecoveryId = 0L

    fun requireVerification() { verificationRequired = true }
    fun completeVerification() { verificationRequired = false }

    fun beginClearanceRecovery(): Long = synchronized(clearanceRecoveryLock) {
        (++nextClearanceRecoveryId).also { clearanceRecoveryIds.add(it) }
    }

    fun endClearanceRecovery(id: Long) {
        synchronized(clearanceRecoveryLock) { clearanceRecoveryIds.remove(id) }
    }

    fun isClearanceRecoveryInProgress(): Boolean = synchronized(clearanceRecoveryLock) {
        verificationRequired || clearanceRecoveryIds.isNotEmpty()
    }

    private fun rememberClearanceGenLocked(fp: String, gen: Long) {
        if (fp == "-") return
        clearanceGenByFp.remove(fp)
        clearanceGenByFp[fp] = gen
        while (clearanceGenByFp.size > MAX_REVOKED_CLEARANCES) {
            val eldest = clearanceGenByFp.entries.firstOrNull()?.key ?: break
            clearanceGenByFp.remove(eldest)
        }
    }

    /** 当前在位主站 cf_clearance 代际号，随每次真正换票单调递增。 */
    fun currentClearanceGeneration(): Long = clearanceGenerationCounter.get()

    /** 为即将发出的请求绑定所携带 cf_clearance 的代际号，用于屏蔽旧代际在途 403 残影误杀新票。 */
    fun bindOutgoingClearanceGeneration(sentClearance: String?): Long {
        val clean = sentClearance?.trim().orEmpty()
        if (clean.isEmpty()) return 0L
        val fp = org.linuxdo.android.net.NetDiagnostics.fingerprint(clean)
        return synchronized(challengedClearanceLock) {
            if (clean == activeClearanceValue || (fp != "-" && fp == activeClearanceFp)) {
                return@synchronized clearanceGenerationCounter.get()
            }
            if (fp != "-") {
                clearanceGenByFp[fp]?.let { return@synchronized it }
            }
            if (activeClearanceValue == null && !isClearanceChallengedLocked(clean, fp)) {
                activeClearanceValue = clean
                activeClearanceFp = fp
                val gen = clearanceGenerationCounter.get()
                rememberClearanceGenLocked(fp, gen)
                return@synchronized gen
            }
            0L
        }
    }

    /** 新凭据落盘/同步完成后晋升代际，清空旧软状态并开启 8 秒同代际边缘同步短缓冲窗（切网即清）。 */
    fun onClearanceRotated(
        newClearance: String?,
        source: String,
        expiresAtMs: Long = 0L,
    ): Long {
        val clean = newClearance?.trim().orEmpty()
        if (clean.isEmpty()) return clearanceGenerationCounter.get()
        val fp = org.linuxdo.android.net.NetDiagnostics.fingerprint(clean)
        val sanitizedExpiry = expiresAtMs.coerceAtLeast(0L)
        var rotated = false
        val resultGen = synchronized(challengedClearanceLock) {
            activeClearanceVerifiedInCurrentNetwork = true
            if (clean != activeClearanceValue) {
                rotated = true
                activeClearanceValue = clean
                activeClearanceFp = fp
                activeClearanceExpiresAtMs = sanitizedExpiry
                val nextGen = clearanceGenerationCounter.incrementAndGet()
                rememberClearanceGenLocked(fp, nextGen)
                challengedClearances.remove(clean)
                if (fp != "-") challengedClearanceFps.remove(fp)
                challengedClearancePauseUntil = 0L
                sameGenHard403Hits = 0
                firstSameGenHard403AtElapsed = 0L
                freshClearanceGraceUntilElapsed = SystemClock.elapsedRealtime() + FRESH_CLEARANCE_EDGE_GRACE_MS
                nextGen
            } else {
                if (sanitizedExpiry > activeClearanceExpiresAtMs) {
                    activeClearanceExpiresAtMs = sanitizedExpiry
                }
                clearanceGenerationCounter.get()
            }
        }
        if (rotated) {
            recordClearanceIssued(clean)
            touchPublicTurnstileSitekey("凭据换新:$source")
            TopicRepository.clearGetRevalidateCooldown("凭据换新:$source")
        }
        return resultGen
    }

    /** 当前请求命中的是否仍处于同代际新票 8s 边缘同步短缓冲窗内（且连续撞击未超过 1 次）。 */
    fun isInFreshClearanceEdgeGrace(sentFp: String, usedGeneration: Long = -1L): Boolean =
        synchronized(challengedClearanceLock) {
            val now = SystemClock.elapsedRealtime()
            if (now >= freshClearanceGraceUntilElapsed || sameGenHard403Hits > 1) return@synchronized false
            if (sentFp.isNotBlank() && sentFp != "-" && isClearanceChallengedLocked(sentFp, sentFp)) return@synchronized false
            val currentGen = clearanceGenerationCounter.get()
            (usedGeneration > 0L && usedGeneration == currentGen) ||
                (sentFp != "-" && sentFp == activeClearanceFp)
        }

    /** 收到当前代际 2xx 健康响应后重置同代际连续硬 403 计数，避免早先偶发边缘波动累及后续。 */
    fun noteHealthyClearanceResponse(usedGeneration: Long, sentNetworkEpoch: Long) {
        if (usedGeneration <= 0L) return
        synchronized(challengedClearanceLock) {
            if (usedGeneration != clearanceGenerationCounter.get()) return
            val active = activeClearanceValue
            if (active.isNullOrBlank() || isClearanceChallengedLocked(active, activeClearanceFp)) return
            // 切网前发出、切网后才返回的 2xx 不能证明该票在新网络下有效
            if (sentNetworkEpoch == clearanceNetworkEpoch) activeClearanceVerifiedInCurrentNetwork = true
            sameGenHard403Hits = 0
            firstSameGenHard403AtElapsed = 0L
        }
    }

    /** 冷启动后重新采纳同一张票时保留原签发时间。 */
    private fun recordClearanceIssued(clearance: String) {
        val hash = authTokenHash(clearance)
        if (plainPrefs.getString(KEY_CLEARANCE_ISSUED_HASH, null) == hash) return
        plainPrefs.edit()
            .putString(KEY_CLEARANCE_ISSUED_HASH, hash)
            .putLong(KEY_CLEARANCE_ISSUED_AT, System.currentTimeMillis())
            .apply()
    }

    /** 在位 cf_clearance 的票龄；无票返回 null，签发时间未知返回 Long.MAX_VALUE。 */
    fun activeClearanceAgeMs(): Long? {
        val clearance = syncFromWebView()[Config.CF_CLEARANCE_COOKIE]?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (plainPrefs.getString(KEY_CLEARANCE_ISSUED_HASH, null) != authTokenHash(clearance)) return Long.MAX_VALUE
        val age = System.currentTimeMillis() - plainPrefs.getLong(KEY_CLEARANCE_ISSUED_AT, 0L)
        return if (age >= 0L) age else Long.MAX_VALUE
    }

    fun currentClearanceNetworkEpoch(): Long = synchronized(challengedClearanceLock) { clearanceNetworkEpoch }

    /** 出口或解析链路已变化：解除在位票粘性，等待当前网络重新证实；不影响票据本身与作废记录。 */
    fun markClearanceNetworkChanged() {
        synchronized(challengedClearanceLock) {
            clearanceNetworkEpoch++
            activeClearanceVerifiedInCurrentNetwork = false
        }
    }

    private fun resetActiveClearanceLocked() {
        activeClearanceValue = null
        activeClearanceFp = "-"
        activeClearanceExpiresAtMs = 0L
        activeClearanceVerifiedInCurrentNetwork = false
    }

    private fun isClearanceChallengedLocked(trimmed: String, fp: String): Boolean {
        val hash = authTokenHash(trimmed)
        return trimmed in challengedClearances ||
            (fp != "-" && fp in challengedClearanceFps) ||
            revokedClearanceHashesLocked().any { revoked -> revoked == hash || (fp != "-" && revoked.startsWith(fp)) }
    }

    /**
     * 登记本会话内已被 Cloudflare 硬挑战（403/503 challenge）判废的 cf_clearance 值或指纹。
     * 结合票据代际比对与切网即清的 8s 同代际缓冲窗，绝不让过期请求残影误杀新签出的在位凭据。
     */
    fun noteClearanceChallenged(
        valueOrFp: String?,
        host: String = Config.HOST,
        source: String = "主站请求",
        usedGeneration: Long = -1L,
        cfVerified: Boolean = true,
        bypassFreshGrace: Boolean = false,
    ) {
        if (!host.equals(Config.HOST, ignoreCase = true) || !cfVerified) return
        val trimmed = valueOrFp?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed == "-") return
        val isFingerprint = trimmed.length == 6 && trimmed.all { it in '0'..'9' || it in 'a'..'f' }
        val fp = if (isFingerprint) trimmed else org.linuxdo.android.net.NetDiagnostics.fingerprint(trimmed)
        val hash = if (isFingerprint) null else authTokenHash(trimmed)
        val safeSource = source.substringBefore('?').substringBefore('#')
            .replace('\r', ' ').replace('\n', ' ').take(160)
        var staleGuardLog: String? = null
        var freshGraceLog: String? = null
        val firstChallenge = synchronized(challengedClearanceLock) {
            val currentGen = clearanceGenerationCounter.get()
            val currentFp = activeClearanceFp
            val resolvedGen = if (usedGeneration > 0L) {
                usedGeneration
            } else if (fp != "-") {
                clearanceGenByFp[fp] ?: -1L
            } else {
                -1L
            }
            val isStaleGeneration = (resolvedGen in 1L until currentGen) ||
                (!bypassFreshGrace && currentFp != "-" && fp != "-" && fp != currentFp)
            if (isStaleGeneration) {
                if (fp != "-" && fp != currentFp) {
                    if (!isFingerprint && !challengedClearances.contains(trimmed)) {
                        if (challengedClearances.size >= MAX_CHALLENGED_CLEARANCES) {
                            val it = challengedClearances.iterator()
                            if (it.hasNext()) { it.next(); it.remove() }
                        }
                        challengedClearances.add(trimmed)
                    }
                    if (!challengedClearanceFps.contains(fp)) {
                        if (challengedClearanceFps.size >= MAX_CHALLENGED_CLEARANCES) {
                            val it = challengedClearanceFps.iterator()
                            if (it.hasNext()) { it.next(); it.remove() }
                        }
                        challengedClearanceFps.add(fp)
                    }
                }
                staleGuardLog = "[票据护栏] 忽略旧代际 403 残影，保护在位凭据: sentFp=$fp usedGen=$resolvedGen currentFp=$currentFp currentGen=$currentGen source=$safeSource"
                return@synchronized false
            }

            val now = SystemClock.elapsedRealtime()
            if (bypassFreshGrace && (fp == currentFp || currentFp == "-")) {
                sameGenHard403Hits = 2
                freshClearanceGraceUntilElapsed = 0L
            } else if (!bypassFreshGrace && now < freshClearanceGraceUntilElapsed) {
                if (sameGenHard403Hits == 0) {
                    sameGenHard403Hits = 1
                    firstSameGenHard403AtElapsed = now
                    freshGraceLog = "[票据护栏] 新票同代际 8s 保护窗内首次硬 403 缓冲(不立即作废): fp=$fp gen=$currentGen source=$safeSource"
                    return@synchronized false
                }
                val sinceFirstHitMs = (now - firstSameGenHard403AtElapsed).coerceAtLeast(0L)
                if (sameGenHard403Hits == 1 && sinceFirstHitMs < SAME_GEN_CONCURRENT_BURST_WINDOW_MS) {
                    freshGraceLog = "[票据护栏] 新票同代际 ${SAME_GEN_CONCURRENT_BURST_WINDOW_MS}ms 并发齐射 403 合并缓冲(sinceFirst=${sinceFirstHitMs}ms): fp=$fp gen=$currentGen source=$safeSource"
                    return@synchronized false
                }
                sameGenHard403Hits = 2
                freshClearanceGraceUntilElapsed = 0L
            }

            val alreadyRevoked = revokedClearanceHashesLocked().any { revoked ->
                if (hash != null) revoked == hash else (fp != "-" && revoked.startsWith(fp))
            }
            val first = !alreadyRevoked && fp != "-" && !challengedClearanceFps.contains(fp)
            if (!isFingerprint) {
                if (!challengedClearances.contains(trimmed)) {
                    if (challengedClearances.size >= MAX_CHALLENGED_CLEARANCES) {
                        val it = challengedClearances.iterator()
                        if (it.hasNext()) {
                            it.next()
                            it.remove()
                        }
                    }
                    challengedClearances.add(trimmed)
                }
            }
            if (fp != "-" && !challengedClearanceFps.contains(fp)) {
                if (!alreadyRevoked) {
                    challengedClearancePauseUntil = SystemClock.elapsedRealtime() + CHALLENGED_CLEARANCE_PAUSE_MS
                }
                if (challengedClearanceFps.size >= MAX_CHALLENGED_CLEARANCES) {
                    val it = challengedClearanceFps.iterator()
                    if (it.hasNext()) {
                        it.next()
                        it.remove()
                    }
                }
                challengedClearanceFps.add(fp)
            }
            first
        }
        staleGuardLog?.let {
            org.linuxdo.android.net.NetDiagnostics.logThrottled("cf-stale-gen-$fp", message = it)
        }
        freshGraceLog?.let {
            org.linuxdo.android.net.NetDiagnostics.log(it)
        }
        if (firstChallenge) {
            org.linuxdo.android.net.NetDiagnostics.log(
                "主站 cf_clearance 首次判废: fp=$fp host=${Config.HOST} source=$safeSource",
            )
        }
    }

    /** 判断某枚 cf_clearance（原始值或 6 位指纹）是否在本会话内已被挑战判死，或已被永久作废。 */
    fun isClearanceChallenged(valueOrFp: String?): Boolean {
        val trimmed = valueOrFp?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed == "-") return false
        val isFingerprint = trimmed.length == 6 && trimmed.all { it in '0'..'9' || it in 'a'..'f' }
        val fp = if (isFingerprint) trimmed else org.linuxdo.android.net.NetDiagnostics.fingerprint(trimmed)
        val hash = if (isFingerprint) null else authTokenHash(trimmed)
        return synchronized(challengedClearanceLock) {
            (!isFingerprint && trimmed in challengedClearances) || (fp != "-" && fp in challengedClearanceFps) ||
                revokedClearanceHashesLocked().any { revoked -> if (hash != null) revoked == hash else revoked.startsWith(fp) }
        }
    }

    /**
     * 永久作废换新后仍删不掉的旧 cf_clearance（典型：有效期到 2027 年、CookieManager 清不掉的历史副本）。
     * 与 [noteClearanceChallenged] 不同，这里只落盘 SHA-256，切网、进程被杀、取消验证都不会清掉，
     * 避免 [clearChallengedClearances] 之后死值复活抢走换值重放与静默补签。只收删除失败的确定信号，不按有效期推断。
     */
    fun revokeClearancePermanently(value: String?, source: String) {
        val trimmed = value?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed == "-") return
        noteClearanceChallenged(trimmed, source = source, bypassFreshGrace = true)
        val hash = authTokenHash(trimmed)
        val added = synchronized(challengedClearanceLock) {
            val hashes = revokedClearanceHashesLocked()
            if (hash in hashes) return@synchronized false
            hashes.add(hash)
            while (hashes.size > MAX_REVOKED_CLEARANCES) hashes.removeAt(0)
            plainPrefs.edit().putString(KEY_REVOKED_CLEARANCES, hashes.joinToString(",")).apply()
            true
        }
        if (added) {
            val safeSource = source.replace('\r', ' ').replace('\n', ' ').take(160)
            org.linuxdo.android.net.NetDiagnostics.log(
                "主站 cf_clearance 永久作废: fp=${hash.take(6)} source=$safeSource",
            )
        }
    }

    private fun revokedClearanceHashesLocked(): MutableList<String> =
        revokedClearanceHashes ?: plainPrefs.getString(KEY_REVOKED_CLEARANCES, null).orEmpty()
            .split(',')
            .map { it.trim() }
            .filter { it.length == 64 }
            .distinct()
            .toMutableList()
            .also { revokedClearanceHashes = it }

    private val _publicTurnstileSitekeySummary by lazy {
        MutableStateFlow(computePublicTurnstileSitekeySummary())
    }
    val publicTurnstileSitekeySummaryFlow: StateFlow<String>
        get() = _publicTurnstileSitekeySummary.asStateFlow()

    /**
     * 缓存站点公开嵌入的 Turnstile sitekey（仅接受非挑战源站页面提取到的唯一合规 key），
     * 供离屏/前台挑战页在加载时发起 `interaction-only` Preclearance 预签，降低切网后手动点选频率。
     */
    fun savePublicTurnstileSitekey(sitekey: String?, source: String): Boolean {
        val clean = sitekey?.trim().orEmpty()
        if (!PUBLIC_TURNSTILE_SITEKEY_REGEX.matches(clean)) return false
        val nowMs = System.currentTimeMillis()
        val changed = synchronized(publicTurnstileLock) {
            val rejectedAt = rejectedTurnstileSitekeys[clean]
            if (rejectedAt != null && nowMs - rejectedAt in 0L until REJECTED_TURNSTILE_SITEKEY_COOLDOWN_MS) {
                return false
            }
            rejectedTurnstileSitekeys.remove(clean)
            val prev = cachedPublicTurnstileSitekey ?: plainPrefs.getString(KEY_PUBLIC_TURNSTILE_SITEKEY, null)
            cachedPublicTurnstileSitekey = clean
            plainPrefs.edit()
                .putString(KEY_PUBLIC_TURNSTILE_SITEKEY, clean)
                .putLong(KEY_PUBLIC_TURNSTILE_SITEKEY_AT, nowMs)
                .apply()
            prev != clean
        }
        publicTurnstileSitekeySummary()
        if (changed) {
            org.linuxdo.android.net.NetDiagnostics.log(
                "[Turnstile配置] 已缓存公开 sitekey (${clean.take(10)}…, 来源=$source)",
            )
        }
        return true
    }

    /** 预签获发 token 或成功换票后静默续期 sitekey 时间戳，避免刚证实有效的 sitekey 被满 24h 误废。 */
    fun touchPublicTurnstileSitekey(source: String) {
        synchronized(publicTurnstileLock) {
            val clean = (cachedPublicTurnstileSitekey ?: plainPrefs.getString(KEY_PUBLIC_TURNSTILE_SITEKEY, null))
                ?.trim().orEmpty()
            if (!PUBLIC_TURNSTILE_SITEKEY_REGEX.matches(clean)) return
            cachedPublicTurnstileSitekey = clean
            plainPrefs.edit()
                .putString(KEY_PUBLIC_TURNSTILE_SITEKEY, clean)
                .putLong(KEY_PUBLIC_TURNSTILE_SITEKEY_AT, System.currentTimeMillis())
                .apply()
        }
        publicTurnstileSitekeySummary()
    }

    /** 读取站点公开 Turnstile sitekey：进程内常驻不中途截断，磁盘兜底上限 14 天，仅明确配置错清空。 */
    fun getPublicTurnstileSitekey(nowMs: Long = System.currentTimeMillis()): String? =
        synchronized(publicTurnstileLock) {
            val mem = cachedPublicTurnstileSitekey?.trim().orEmpty()
            if (PUBLIC_TURNSTILE_SITEKEY_REGEX.matches(mem)) return@synchronized mem
            val clean = plainPrefs.getString(KEY_PUBLIC_TURNSTILE_SITEKEY, null)?.trim().orEmpty()
            val savedAt = plainPrefs.getLong(KEY_PUBLIC_TURNSTILE_SITEKEY_AT, 0L)
            if (!PUBLIC_TURNSTILE_SITEKEY_REGEX.matches(clean) ||
                nowMs - savedAt !in 0L until PUBLIC_TURNSTILE_SITEKEY_MAX_TTL_MS
            ) {
                return@synchronized builtinTurnstileSitekeyOrNull()
            }
            cachedPublicTurnstileSitekey = clean
            clean
        }

    private fun builtinTurnstileSitekeyOrNull(): String? = builtinTurnstileSitekey?.takeIf {
        plainPrefs.getString(KEY_REJECTED_BUILTIN_SITEKEY, null) != it
    }

    private fun computePublicTurnstileSitekeySummary(nowMs: Long = System.currentTimeMillis()): String {
        val (clean, savedAt) = synchronized(publicTurnstileLock) {
            val mem = cachedPublicTurnstileSitekey?.trim().orEmpty()
            val diskSavedAt = plainPrefs.getLong(KEY_PUBLIC_TURNSTILE_SITEKEY_AT, 0L)
            if (PUBLIC_TURNSTILE_SITEKEY_REGEX.matches(mem)) {
                mem to diskSavedAt
            } else {
                val disk = plainPrefs.getString(KEY_PUBLIC_TURNSTILE_SITEKEY, null)?.trim().orEmpty()
                if (PUBLIC_TURNSTILE_SITEKEY_REGEX.matches(disk) &&
                    nowMs - diskSavedAt in 0L until PUBLIC_TURNSTILE_SITEKEY_MAX_TTL_MS
                ) {
                    cachedPublicTurnstileSitekey = disk
                    disk to diskSavedAt
                } else {
                    "" to 0L
                }
            }
        }
        if (clean.isEmpty()) {
            return builtinTurnstileSitekeyOrNull()?.let { "内置 (${it.take(10)}…)" } ?: "未获取"
        }
        val prefix = "${clean.take(10)}…"
        return if (savedAt > 0L) {
            val timeText = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.US)
                .format(java.util.Date(savedAt))
            "已缓存 ($prefix, 更新于 $timeText)"
        } else {
            "已缓存 ($prefix)"
        }
    }

    /** 返回当前公开 Turnstile sitekey 的脱敏状态摘要，并同步更新可观察状态流。 */
    fun publicTurnstileSitekeySummary(nowMs: Long = System.currentTimeMillis()): String {
        val summary = computePublicTurnstileSitekeySummary(nowMs)
        _publicTurnstileSitekeySummary.value = summary
        return summary
    }

    /** 是否已超过 24 小时软有效期或缺失（供低频后台隔离回捞判定）。 */
    fun needsPublicTurnstileSitekeyRefresh(nowMs: Long = System.currentTimeMillis()): Boolean =
        synchronized(publicTurnstileLock) {
            val clean = (cachedPublicTurnstileSitekey ?: plainPrefs.getString(KEY_PUBLIC_TURNSTILE_SITEKEY, null))
                ?.trim().orEmpty()
            if (!PUBLIC_TURNSTILE_SITEKEY_REGEX.matches(clean)) return@synchronized true
            val savedAt = plainPrefs.getLong(KEY_PUBLIC_TURNSTILE_SITEKEY_AT, 0L)
            nowMs - savedAt !in 0L until PUBLIC_TURNSTILE_SITEKEY_TTL_MS
        }

    /** 仅在明确 sitekey/域名配置错误码时清空缓存，严禁因弱网/超时类错误（300010/600010等）洗白有效 sitekey。 */
    fun invalidatePublicTurnstileSitekeyIfConfigError(rawError: String?, source: String): Boolean {
        val cleanErr = rawError?.trim().orEmpty()
        if (cleanErr.isEmpty()) return false
        val matched = TURNSTILE_FATAL_CONFIG_ERROR_REGEX.find(cleanErr)?.value ?: return false
        synchronized(publicTurnstileLock) {
            val rejected = getPublicTurnstileSitekey()
            val builtin = builtinTurnstileSitekey
            if (!rejected.isNullOrEmpty()) {
                rejectedTurnstileSitekeys[rejected] = System.currentTimeMillis()
            }
            cachedPublicTurnstileSitekey = null
            plainPrefs.edit()
                .apply {
                    if (!builtin.isNullOrEmpty() && rejected == builtin) {
                        putString(KEY_REJECTED_BUILTIN_SITEKEY, rejected)
                    }
                }
                .remove(KEY_PUBLIC_TURNSTILE_SITEKEY)
                .remove(KEY_PUBLIC_TURNSTILE_SITEKEY_AT)
                .apply()
        }
        publicTurnstileSitekeySummary()
        org.linuxdo.android.net.NetDiagnostics.log(
            "[Turnstile配置] 命中明确配置错误($matched, 来源=$source)，已清空缓存 sitekey 待重采",
        )
        return true
    }

    /** 验证前在主线程记录全部旧值，包含重复 Cookie 与已判废值，不能使用已过滤的有效值作为基线。 */
    fun cfClearancesForVerification(): Set<String> {
        val manager = CookieManager.getInstance()
        val values = listOf(manager.getCookie(Config.BASE_URL), manager.getCookie("${Config.BASE_URL}/"))
            .flatMap { it.orEmpty().split(';') }
            .map { it.trim() }
            .filter { it.substringBefore('=').trim().equals(Config.CF_CLEARANCE_COOKIE, ignoreCase = true) }
            .map { it.substringAfter('=', "").trim() }
            .filter { it.isNotBlank() }
            .toMutableSet()
        storedCookies()[Config.CF_CLEARANCE_COOKIE]?.takeIf { it.isNotBlank() }?.let(values::add)
        synchronized(challengedClearanceLock) { values.addAll(challengedClearances) }
        return values
    }

    /** 只清本会话/当前网络的判废记录及切网前短保护窗；[revokeClearancePermanently] 的永久作废名单不受影响。 */
    fun clearChallengedClearances() {
        synchronized(challengedClearanceLock) {
            challengedClearances.clear()
            challengedClearanceFps.clear()
            challengedClearancePauseUntil = 0L
            freshClearanceGraceUntilElapsed = 0L
            sameGenHard403Hits = 0
            firstSameGenHard403AtElapsed = 0L
            markClearanceNetworkChanged()
        }
    }

    /**
     * 新凭据刚被挑战且尚无替代值时，后台探测短暂让行。
     * 同一旧值重复报错不续期；即使后续请求不再需要 clearance，也不会永久停掉探测。
     */
    fun shouldPauseBackgroundForChallengedClearance(): Boolean {
        val isPausing = synchronized(challengedClearanceLock) {
            SystemClock.elapsedRealtime() < challengedClearancePauseUntil
        }
        if (!isPausing) return false
        val manager = runCatching { CookieManager.getInstance() }.getOrNull() ?: return true
        val activeClearances = listOf(manager.getCookie(Config.BASE_URL), manager.getCookie("${Config.BASE_URL}/"))
            .flatMap { it.orEmpty().split(';') }
            .map { it.trim() }
            .filter { it.substringBefore('=').trim().equals(Config.CF_CLEARANCE_COOKIE, ignoreCase = true) }
            .map { it.substringAfter('=', "").trim() }
            .filter { it.isNotBlank() && !isClearanceChallenged(it) }
        return activeClearances.isEmpty()
    }

    /** 获取当前经选优后的权威 cf_clearance 指纹（无有效值时返回 "-"）。 */
    fun currentCfClearanceFp(): String {
        val clearance = syncFromWebView()[Config.CF_CLEARANCE_COOKIE]?.takeIf { it.isNotBlank() }
        return org.linuxdo.android.net.NetDiagnostics.fingerprint(clearance)
    }

    fun advanceSessionGeneration(): Long {
        clearChallengedClearances()
        return synchronized(clearanceRecoveryLock) {
            clearanceRecoveryIds.clear()
            verificationRequired = false
            ++sessionGeneration
        }
    }

    private fun readStoredCookies(): Map<String, String> {
        val raw = prefs.getString(KEY_COOKIES, null) ?: return emptyMap()
        return try {
            val json = JSONObject(raw)
            json.keys().asSequence().associateWith { json.getString(it) }
        } catch (error: Exception) {
            throw EncryptedStorageUnavailableException(error)
        }
    }

    fun storedCookies(): Map<String, String> {
        val cookies = readStoredCookies()
        return if (isRejectedAuthToken(cookies[Config.SESSION_COOKIE], prefs.getLong(KEY_COOKIE_OWNER, currentUserId()))) {
            cookies - Config.SESSION_COOKIE - FORUM_SESSION_COOKIE
        } else cookies
    }

    fun refreshAccountCookieBackup() {
        val userId = currentUserId()
        if (userId <= 0L || prefs.getLong(KEY_COOKIE_OWNER, userId) != userId) return
        val cookies = storedCookies()
        if (!cookies[Config.SESSION_COOKIE].isNullOrBlank()) onAccountCookiesChanged?.invoke(userId, cookies)
    }

    private fun isRejectedAuthToken(token: String?, userId: Long = currentUserId()): Boolean =
        !token.isNullOrBlank() && plainPrefs.getStringSet("rejected_auth_$userId", emptySet()).orEmpty().contains(authTokenHash(token))

    fun noteRejectedAuthToken(hash: String?, userId: Long, generation: Long) {
        if (hash.isNullOrBlank() || userId <= 0L || generation != sessionGeneration || userId != currentUserId()) return
        val key = "rejected_auth_$userId"
        val rejected = plainPrefs.getStringSet(key, emptySet()).orEmpty().toMutableSet()
        if (rejected.add(hash) && !plainPrefs.edit().putStringSet(key, rejected).commit()) {
            throw EncryptedStorageUnavailableException()
        }
    }

    fun savedAtMillis(): Long = prefs.getLong(KEY_SAVED_AT, 0L)

    fun userAgentOrNull(): String? = prefs.getString(KEY_USER_AGENT, null)

    fun saveUserAgent(userAgent: String) {
        prefs.edit().putString(KEY_USER_AGENT, userAgent).apply()
    }

    /**
     * 以 WebView 现场 Cookie 为准同步到加密存储,返回当前有效的 Cookie。
     *
     * **合并,不是整份替换。** WebView 里缺某个 Cookie 不等于服务端撤销了它 ——
     * Cloudflare 会给匿名请求也种上 __cf_bm/cf_clearance,所以"WebView 非空"完全可能是
     * "只剩 CF 的 Cookie、_t 已经丢了"(系统清理 WebView 存储、进程被杀、过挑战都可能)。
     * 整份覆盖会把存储里完好的 _t 抹掉,而那是最后一份备份,抹掉就真掉登录且不可恢复。
     * 真正的撤销走 applyResponseCookies 的过期分支,或 clear()/clearSessionCookie()。
     *
     * **重要修复**：cf_clearance 等 CF Cookie 不再持久化保存。
     * 它们与网络环境/TLS 指纹强绑定，VPN 开关、DoH 节点切换、进程重启后环境变化，
     * 旧 clearance 失效会导致 403 循环。让它们保持 WebView 的临时状态，
     * 失效时由 Cloudflare 重新验证，而不是反复使用一枚已废弃的凭据。
     */
    fun syncFromWebView(): Map<String, String> {
        // 从持久化存储中排除 CF Cookie（不可跨环境复用）及子站专属会话 Cookie
        val stored = storedCookies().filterKeys {
            !it.equals(Config.CF_CLEARANCE_COOKIE, ignoreCase = true) &&
                !it.startsWith("__cf") && !it.startsWith("_cf") &&
                !isSubsiteOnlyCookie(it)
        }
        if (sessionChanging || isSessionRecoveryPending()) return stored
        val manager = CookieManager.getInstance()
        val rawHeader = manager.getCookie(Config.BASE_URL).orEmpty()
        val web = parseCookieHeader(rawHeader).toMutableMap()
        // 旧版可能留下同名 Domain/host-only 副本。优先读浏览器的结构化属性，
        // 无法确认时保留已有凭据，不按扁平 Cookie 头的偶然顺序覆盖它。
        val structured = runCatching { if (WebViewFeature.isFeatureSupported(WebViewFeature.GET_COOKIE_INFO)) {
            CookieManagerCompat.getCookieInfo(manager, Config.BASE_URL)
                .mapNotNull { Cookie.parse(Config.BASE_URL.toHttpUrl(), it) }
        } else emptyList() }.getOrDefault(emptyList())
        for (name in listOf(Config.SESSION_COOKIE, FORUM_SESSION_COOKIE)) {
            val candidates = structured.filter { it.name == name && it.hostOnly && it.path == "/" }
                .map { it.value }.distinct()
            val rawValues = rawHeader.split(';')
                .map { it.trim() }.filter { it.substringBefore('=') == name }
                .map { it.substringAfter('=') }.distinct()
            when {
                candidates.size == 1 -> web[name] = candidates.single()
                rawValues.size > 1 && stored[name] in rawValues -> web[name] = stored.getValue(name)
                rawValues.size > 1 -> web.remove(name)
            }
        }
        if (isRejectedAuthToken(web[Config.SESSION_COOKIE])) {
            web.remove(Config.SESSION_COOKIE)
            web.remove(FORUM_SESSION_COOKIE)
        }
        // 对齐 Fluxdo BoundarySync + CfClearanceAuthority：
        // 当存在多个同名 cf_clearance 变体（如 .linux.do / linux.do / CHIPS Partitioned）时，
        // 排除已过期和本会话已被撞死的变体，按 expiresAt 最晚 + hostOnly + path 长度选出唯一权威值，
        // 杜绝 parseCookieHeader 按扁平字符串末尾顺序盲目用旧值/死值覆盖新值。
        val now = System.currentTimeMillis()
        val clearanceName = Config.CF_CLEARANCE_COOKIE
        val structuredClearances = structured.filter {
            it.name.equals(clearanceName, ignoreCase = true) && it.value.isNotBlank()
        }
        val rawClearances = rawHeader.split(';')
            .map { it.trim() }
            .filter { it.substringBefore('=').trim().equals(clearanceName, ignoreCase = true) }
            .map { it.substringAfter('=').trim() }
            .filter { it.isNotBlank() }
            .distinct()
        val active = synchronized(challengedClearanceLock) { activeClearanceValue }
            ?.takeIf { it.isNotBlank() && !isClearanceChallenged(it) }
        if (structuredClearances.isNotEmpty()) {
            val bestClearance = structuredClearances
                .filter { it.expiresAt > now && !isClearanceChallenged(it.value) }
                .sortedWith(
                    // 在位健康值优先于其他历史变体，防止换入短效 Turnstile 票据后被残留长效旧票压过；
                    // 其次选正常有效期内（<=7天）的新凭据，防止超长效僵尸副本在重启后压过正常凭据
                    compareByDescending<Cookie> { active != null && it.value == active }
                        .thenByDescending { (it.expiresAt - now) <= MAX_REASONABLE_CF_CLEARANCE_TTL_MS }
                        .thenByDescending { it.expiresAt }
                        .thenByDescending { it.hostOnly }
                        .thenByDescending { it.path.length }
                )
                .firstOrNull()
            if (bestClearance != null) {
                web[clearanceName] = bestClearance.value
                if ((bestClearance.expiresAt - now) in 1L..MAX_REASONABLE_CF_CLEARANCE_TTL_MS) {
                    synchronized(challengedClearanceLock) {
                        if (activeClearanceValue == null || activeClearanceValue == bestClearance.value) {
                            if (activeClearanceValue == null) {
                                activeClearanceValue = bestClearance.value
                                activeClearanceFp = org.linuxdo.android.net.NetDiagnostics.fingerprint(bestClearance.value)
                            }
                            if (activeClearanceExpiresAtMs <= 0L || activeClearanceValue == bestClearance.value) {
                                activeClearanceExpiresAtMs = maxOf(activeClearanceExpiresAtMs, bestClearance.expiresAt)
                            }
                        }
                    }
                }
            } else {
                web.remove(clearanceName)
            }
        } else if (rawClearances.isNotEmpty()) {
            val bestRaw = if (active != null && active in rawClearances) {
                active
            } else {
                rawClearances.lastOrNull { !isClearanceChallenged(it) }
            }
            if (bestRaw != null) {
                web[clearanceName] = bestRaw
            } else {
                web.remove(clearanceName)
            }
        }
        if (web.isEmpty()) return stored
        // 关键修复：过滤掉 CF Cookie 与子站专属会话 Cookie，不保存到持久化存储也不回传主站
        val businessCookies = web.filterKeys {
            !it.equals(Config.CF_CLEARANCE_COOKIE, ignoreCase = true) &&
                !it.startsWith("__cf") && !it.startsWith("_cf") &&
                !isSubsiteOnlyCookie(it)
        }
        val merged = stored + businessCookies
        if (merged != stored) save(merged)
        // 返回主站完整 Cookie（包含 CF Cookie），绝不携带子站 Cookie
        return (stored + web).filterKeys { !isSubsiteOnlyCookie(it) }
    }

    /**
     * 子站 / 公开静态 / 隔离探测请求统一 Cookie 清洗与唯一权威 cf_clearance 优选：
     * 1) 剔除非当前子站专属会话 Cookie（并按需剥离登录态 _t / _forum_session / _rt）与所有原始 cf_clearance 项；
     * 2) 优先通过 CookieManagerCompat.getCookieInfo（必要时回退 BASE_URL）选出唯一健康未判废的 cf_clearance，
     *    无结构化信息时从 rawHeader 回退优选 activeClearanceValue 或最后一枚健康值，避免僵尸多副本残影回流。
     */
    fun sanitizeNonMainSiteCookies(
        targetUrl: String,
        host: String,
        rawHeader: String,
        stripAuthCookies: Boolean = false,
    ): String {
        val clearanceName = Config.CF_CLEARANCE_COOKIE
        val sanitized = parseCookieHeader(rawHeader).filterKeys { name ->
            if (name.equals(clearanceName, ignoreCase = true)) return@filterKeys false
            val ownerHost = SUBSITE_AUTH_COOKIE_HOSTS.entries
                .firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
            if (ownerHost != null && !ownerHost.equals(host, ignoreCase = true)) return@filterKeys false
            if (stripAuthCookies && (
                    name.equals(Config.SESSION_COOKIE, ignoreCase = true) ||
                        name.equals(FORUM_SESSION_COOKIE, ignoreCase = true) ||
                        name.equals("_rt", ignoreCase = true)
                    )
            ) {
                return@filterKeys false
            }
            true
        }.toMutableMap()

        val now = System.currentTimeMillis()
        val structuredClearances = runCatching {
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.GET_COOKIE_INFO)) {
                return@runCatching emptyList()
            }
            val manager = CookieManager.getInstance()
            val targetHttpUrl = runCatching { targetUrl.toHttpUrl() }.getOrNull() ?: Config.BASE_URL.toHttpUrl()
            val targetInfos = CookieManagerCompat.getCookieInfo(manager, targetUrl)
                .mapNotNull { Cookie.parse(targetHttpUrl, it) }
                .filter { it.name.equals(clearanceName, ignoreCase = true) && it.value.isNotBlank() }
            if (targetInfos.isNotEmpty()) {
                targetInfos
            } else if (!targetUrl.equals(Config.BASE_URL, ignoreCase = true)) {
                val baseHttpUrl = Config.BASE_URL.toHttpUrl()
                CookieManagerCompat.getCookieInfo(manager, Config.BASE_URL)
                    .mapNotNull { Cookie.parse(baseHttpUrl, it) }
                    .filter {
                        it.name.equals(clearanceName, ignoreCase = true) &&
                            it.value.isNotBlank() &&
                            (!it.hostOnly || host.equals(Config.HOST, ignoreCase = true))
                    }
            } else {
                emptyList()
            }
        }.getOrDefault(emptyList())

        val active = synchronized(challengedClearanceLock) { activeClearanceValue }
            ?.takeIf { it.isNotBlank() && !isClearanceChallenged(it) }
        val selectedClearance = if (structuredClearances.isNotEmpty()) {
            structuredClearances
                .filter { it.expiresAt > now && !isClearanceChallenged(it.value) }
                .sortedWith(
                    compareByDescending<Cookie> { active != null && it.value == active }
                        .thenByDescending { (it.expiresAt - now) <= MAX_REASONABLE_CF_CLEARANCE_TTL_MS }
                        .thenByDescending { it.expiresAt }
                        .thenByDescending { it.hostOnly }
                        .thenByDescending { it.path.length }
                )
                .firstOrNull()
                ?.value
        } else {
            val rawClearances = rawHeader.split(';')
                .map { it.trim() }
                .filter { it.substringBefore('=').trim().equals(clearanceName, ignoreCase = true) }
                .map { it.substringAfter('=').trim() }
                .filter { it.isNotBlank() && !isClearanceChallenged(it) }
                .distinct()
            if (active != null && active in rawClearances) {
                active
            } else {
                rawClearances.lastOrNull()
            }
        }

        if (!selectedClearance.isNullOrBlank()) {
            sanitized[clearanceName] = selectedClearance
        }
        return toCookieHeader(sanitized)
    }

    /** 获取当前权威主站 cf_clearance 的合理过期时间（毫秒时间戳）；无法确认或已过期返回 0L。 */
    fun currentCfClearanceExpiryMs(nowMs: Long = System.currentTimeMillis()): Long {
        val current = syncFromWebView()[Config.CF_CLEARANCE_COOKIE]?.takeIf { it.isNotBlank() } ?: return 0L
        if (isClearanceChallenged(current)) return 0L
        val structuredExpiry = runCatching {
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.GET_COOKIE_INFO)) return@runCatching 0L
            val manager = CookieManager.getInstance()
            val baseHttpUrl = Config.BASE_URL.toHttpUrl()
            CookieManagerCompat.getCookieInfo(manager, Config.BASE_URL)
                .mapNotNull { Cookie.parse(baseHttpUrl, it) }
                .filter {
                    it.name.equals(Config.CF_CLEARANCE_COOKIE, ignoreCase = true) &&
                        it.value == current &&
                        it.persistent &&
                        (it.expiresAt - nowMs) in 1L..MAX_REASONABLE_CF_CLEARANCE_TTL_MS
                }
                .maxOfOrNull { it.expiresAt }
                ?: 0L
        }.getOrDefault(0L)
        if (structuredExpiry > nowMs) return structuredExpiry
        return synchronized(challengedClearanceLock) {
            if (activeClearanceValue == current &&
                activeClearanceExpiresAtMs > nowMs &&
                (activeClearanceExpiresAtMs - nowMs) <= MAX_REASONABLE_CF_CLEARANCE_TTL_MS
            ) {
                activeClearanceExpiresAtMs
            } else {
                0L
            }
        }
    }

    /** 在位主站 cf_clearance 健康且距离自然过期尚余 5 分钟以上时锁定粘性，禁止非验证来源异值反向覆盖。 */
    fun isActiveClearanceSticky(nowMs: Long = System.currentTimeMillis()): Boolean {
        val current = syncFromWebView()[Config.CF_CLEARANCE_COOKIE]?.takeIf { it.isNotBlank() } ?: return false
        if (isClearanceChallenged(current)) return false
        val verifiedInCurrentNetwork = synchronized(challengedClearanceLock) {
            activeClearanceVerifiedInCurrentNetwork && activeClearanceValue == current
        }
        if (!verifiedInCurrentNetwork) return false
        val expiryMs = currentCfClearanceExpiryMs(nowMs)
        if (expiryMs <= 0L) return isSessionOnlyClearance(current)
        return expiryMs > nowMs + STICKY_CLEARANCE_ROTATION_WINDOW_MS &&
            (expiryMs - nowMs) <= MAX_REASONABLE_CF_CLEARANCE_TTL_MS
    }

    /** 票据仅以会话 Cookie 存在且从未得知过期时间；区别于超长效持久化 Cookie 和已知过期的票。 */
    private fun isSessionOnlyClearance(value: String): Boolean {
        val expiryKnown = synchronized(challengedClearanceLock) {
            activeClearanceValue == value && activeClearanceExpiresAtMs > 0L
        }
        if (expiryKnown || !WebViewFeature.isFeatureSupported(WebViewFeature.GET_COOKIE_INFO)) return false
        val baseHttpUrl = Config.BASE_URL.toHttpUrl()
        val matches = runCatching {
            CookieManagerCompat.getCookieInfo(CookieManager.getInstance(), Config.BASE_URL)
                .mapNotNull { Cookie.parse(baseHttpUrl, it) }
                .filter { it.name.equals(Config.CF_CLEARANCE_COOKIE, ignoreCase = true) && it.value == value }
        }.getOrDefault(emptyList())
        return matches.isNotEmpty() && matches.none { it.persistent }
    }

    /**
     * 探测当前 WebView/Cookie 存储中是否持有有效的 Cloudflare 盾凭据（cf_clearance 或以 cf_ / __cf 开头）。
     */
    fun hasCfClearance(): Boolean {
        val manager = runCatching { CookieManager.getInstance() }.getOrNull() ?: return false
        val raw = manager.getCookie(Config.BASE_URL).orEmpty()
        val parsed = parseCookieHeader(raw)
        return parsed.keys.any { key ->
            key.equals(Config.CF_CLEARANCE_COOKIE, ignoreCase = true) ||
            key.startsWith("cf_", ignoreCase = true) ||
            key.startsWith("__cf", ignoreCase = true)
        }
    }

    /** 只在服务端确认当前账号后迁移旧 Domain 副本，不能在未确认时猜测有效 token。 */
    suspend fun normalizeVerifiedAuthCookies(generation: Long) = cookieMutationGate.withLock {
        if (sessionChanging || generation != sessionGeneration || plainPrefs.getBoolean("auth_cookie_host_only_v2", false)) return@withLock
        val manager = CookieManager.getInstance()
        val cookies = syncFromWebView()
        for (name in listOf(Config.SESSION_COOKIE, FORUM_SESSION_COOKIE)) {
            val value = cookies[name]?.takeIf { it.isNotBlank() } ?: continue
            for (domain in listOf(Config.HOST, ".${Config.HOST}")) {
                setWebCookie(manager, "$name=; Max-Age=0; Domain=$domain; Path=/; Secure; HttpOnly")
            }
            if (generation != sessionGeneration || sessionChanging) return@withLock
            check(setWebCookie(manager, "$name=$value; Path=/; Secure; HttpOnly; SameSite=Lax"))
            check(parseCookieHeader(manager.getCookie(Config.BASE_URL))[name] == value)
        }
        manager.flush()
        plainPrefs.edit().putBoolean("auth_cookie_host_only_v2", true).apply()
    }

    /**
     * 把加密存储里有、而 WebView 里缺的 Cookie 补回 WebView。
     *
     * 不能只在 WebView 完全为空时才恢复:CF 的 Cookie 会让 WebView 看起来"非空",
     * 而真正要紧的 _t 可能已经没了。只补缺失项,WebView 里已有的不动 —— 那些更新。
     *
     * [exclude] 用于排除本次不该回灌的 Cookie。登录链路要排除会话凭据:
     * 一枚失效的旧 _t 被灌回去,会让 Discourse 在已有会话状态下处理 /session.json。
     */
    fun restoreMissingToWebView(exclude: Set<String> = emptySet()) {
        if (sessionChanging) return
        val manager = CookieManager.getInstance()
        manager.setAcceptCookie(true)
        var stored = storedCookies()
        if (!stored.containsKey(Config.SESSION_COOKIE) && Config.SESSION_COOKIE !in exclude) {
            val userId = currentUserId()
            val fallback = if (userId > 0L) accountCookieFallback?.invoke(userId).orEmpty() else emptyMap()
            val fallbackToken = fallback[Config.SESSION_COOKIE]?.takeIf { it.isNotBlank() && !isRejectedAuthToken(it, userId) }
            if (fallbackToken != null) {
                val recovered = stored.toMutableMap().apply {
                    put(Config.SESSION_COOKIE, fallbackToken)
                    fallback[FORUM_SESSION_COOKIE]?.takeIf { it.isNotBlank() }?.let { put(FORUM_SESSION_COOKIE, it) }
                }
                save(recovered, durable = true)
                stored = recovered
                org.linuxdo.android.net.NetDiagnostics.log("会话自愈: 从账号槽位恢复丢失的登录凭据 _t (uid=$userId)")
            }
        }
        if (stored.isEmpty()) return
        val web = parseCookieHeader(manager.getCookie(Config.BASE_URL))
        val missing = stored.filterKeys { key ->
            key !in web && key !in exclude &&
                !key.equals(Config.CF_CLEARANCE_COOKIE, ignoreCase = true) &&
                !key.startsWith("__cf") && !key.startsWith("_cf") &&
                !isSubsiteOnlyCookie(key)
        }
        if (missing.isEmpty()) return
        missing.forEach { (name, value) ->
            // Discourse 会话 Cookie (_t / _forum_session) 必须严格保持 host-only，绝不附加 Domain 属性，
            // 否则会造成 Domain Cookie 与 Host-only Cookie 分叉并存，导致服务端静默删除会话掉登录。
            val header = if (name == Config.SESSION_COOKIE || name == FORUM_SESSION_COOKIE) {
                "$name=$value; Path=/; Secure; HttpOnly"
            } else {
                "$name=$value; Path=/; Secure"
            }
            manager.setCookie(Config.BASE_URL, header)
        }
        manager.flush()
    }

    /** 只恢复同一会话中尚未发送且未被撤销的凭据；调用方还须复核源站账号后才可重放写操作。 */
    suspend fun tryHealMissingSessionInWebView(
        expectedUserId: Long,
        expectedGeneration: Long,
        sentTokenHash: String?,
    ): Boolean = cookieMutationGate.withLock {
        fun checkSession() {
            if (sessionChanging || expectedGeneration != sessionGeneration || expectedUserId != currentUserId()) {
                throw CancellationException("账号已切换，已取消凭据恢复")
            }
        }
        checkSession()
        if (expectedUserId <= 0L || sentTokenHash == null) return@withLock false
        noteRejectedAuthToken(sentTokenHash, expectedUserId, expectedGeneration)
        val manager = runCatching { CookieManager.getInstance() }.getOrNull() ?: return@withLock false
        val current = syncFromWebView()
        val source = if (!current[Config.SESSION_COOKIE].isNullOrBlank()) current
            else accountCookieFallback?.invoke(expectedUserId).orEmpty()
        val token = source[Config.SESSION_COOKIE]?.takeIf {
            it.isNotBlank() && authTokenHash(it) != sentTokenHash && !isRejectedAuthToken(it, expectedUserId)
        } ?: return@withLock false
        for (name in listOf(Config.SESSION_COOKIE, FORUM_SESSION_COOKIE)) {
            for (domain in listOf("", "; Domain=${Config.HOST}", "; Domain=.${Config.HOST}")) {
                checkSession()
                check(setWebCookie(manager, "$name=; Max-Age=0; Path=/$domain; Secure; HttpOnly"))
            }
            checkSession()
            val value = if (name == Config.SESSION_COOKIE) token else source[name]
            if (!value.isNullOrBlank()) {
                check(setWebCookie(manager, "$name=$value; Path=/; Secure; HttpOnly; SameSite=Lax"))
            }
        }
        checkSession()
        manager.flush()
        if (parseCookieHeader(manager.getCookie(Config.BASE_URL))[Config.SESSION_COOKIE] != token) return@withLock false
        val restored = (storedCookies() - FORUM_SESSION_COOKIE).toMutableMap()
        restored[Config.SESSION_COOKIE] = token
        source[FORUM_SESSION_COOKIE]?.let { restored[FORUM_SESSION_COOKIE] = it }
        save(restored, durable = true)
        true
    }

    /**
     * 只丢掉会话凭据,保留 CF 等其他 Cookie。
     *
     * 服务端明确判定未登录时才调用。合并式同步会一直保着 _t,不主动清掉的话每次启动都会
     * 拿这个已经失效的 token 白跑一次 /session/current,还可能被重新塞回 WebView。
     */
    fun clearSessionCookie(reason: String = "未注明") {
        val uid = currentUserId()
        val beforeKeys = storedCookies().keys.sorted()
        org.linuxdo.android.net.NetDiagnostics.log(
            "[会话状态] 清除登录凭据 _t: reason=$reason, uid=$uid, gen=$sessionGeneration, cookieKeys=$beforeKeys",
        )
        saveCsrfToken(uid, null)
        noteRejectedAuthToken(authTokenHash(storedCookies()[Config.SESSION_COOKIE]), uid, sessionGeneration)
        advanceSessionGeneration()
        save(storedCookies() - Config.SESSION_COOKIE - FORUM_SESSION_COOKIE, durable = true)
        val manager = CookieManager.getInstance()
        val deletionHeaders = listOf(
            "${Config.SESSION_COOKIE}=; Max-Age=0; Path=/; Secure; HttpOnly",
            "${Config.SESSION_COOKIE}=; Max-Age=0; Domain=${Config.HOST}; Path=/; Secure; HttpOnly",
            "${Config.SESSION_COOKIE}=; Max-Age=0; Domain=.${Config.HOST}; Path=/; Secure; HttpOnly",
            "${Config.SESSION_COOKIE}=; Max-Age=0; Path=/",
            "${Config.SESSION_COOKIE}=; Max-Age=0; Domain=${Config.HOST}; Path=/",
        )
        deletionHeaders.forEach { manager.setCookie(Config.BASE_URL, it) }
        manager.flush()
    }

    /**
     * 403 诊断用的 Cookie 清单（主线程调用）：列出主站与 credit 子站上 CF 与会话 Cookie 的
     * 作用域属性和值指纹，用来确认是否存在根域/子域/分区副本并存。值只记指纹。
     */
    fun cookieInventory(): String {
        val manager = runCatching { CookieManager.getInstance() }.getOrNull() ?: return "CookieManager 不可用"
        val interesting = { name: String ->
            name == Config.SESSION_COOKIE || name == FORUM_SESSION_COOKIE ||
                name.startsWith("cf_", ignoreCase = true) || name.startsWith("__cf", ignoreCase = true) ||
                name.startsWith("_cf", ignoreCase = true)
        }
        val structuredSupported = runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.GET_COOKIE_INFO) }.getOrDefault(false)
        val stored = storedCookies()
        return listOf(Config.BASE_URL, "https://credit.linux.do").joinToString(" || ") { url ->
            val entries = if (structuredSupported) {
                runCatching { CookieManagerCompat.getCookieInfo(manager, url) }.getOrDefault(emptyList())
                    .mapNotNull { raw ->
                        val name = raw.substringBefore('=').trim()
                        if (!interesting(name)) return@mapNotNull null
                        val value = raw.substringAfter('=').substringBefore(';')
                        val attrs = raw.split(';').drop(1).map { it.trim() }
                            .filter { attr ->
                                val key = attr.substringBefore('=').lowercase()
                                key in setOf("domain", "path", "samesite", "secure", "httponly", "partitioned", "expires", "max-age")
                            }
                            .joinToString(";")
                        "$name#${org.linuxdo.android.net.NetDiagnostics.fingerprint(value)}{${attrs.ifBlank { "host-only" }}}"
                    }
            } else {
                manager.getCookie(url).orEmpty().split(';').map { it.trim() }
                    .filter { interesting(it.substringBefore('=')) }
                    .map { "${it.substringBefore('=')}#${org.linuxdo.android.net.NetDiagnostics.fingerprint(it.substringAfter('='))}" }
            }
            "${url.removePrefix("https://")}: ${entries.joinToString(", ").ifBlank { "无" }}"
        } + " || 结构化=${structuredSupported} 存储_t=${org.linuxdo.android.net.NetDiagnostics.fingerprint(stored[Config.SESSION_COOKIE])}" +
            " 存储_forum_session=${org.linuxdo.android.net.NetDiagnostics.fingerprint(stored[FORUM_SESSION_COOKIE])}"
    }

    /**
     * 针对 BAD CSRF 的轻度校准：
     * 仅清理引起会话与 CSRF Token 失步的 _forum_session Cookie，
     * 绝不触动 cf_clearance 和 _t，避免破坏 TLS 盾与登录凭据。
     */
    fun calibrateForumSessionForBadCsrf(): Boolean = synchronized(this) {
        val manager = runCatching { CookieManager.getInstance() }.getOrNull() ?: return false
        val rawHeader = manager.getCookie(Config.BASE_URL).orEmpty()
        val cookies = parseCookieHeader(rawHeader)
        if (!cookies.containsKey(FORUM_SESSION_COOKIE)) return true

        saveCsrfToken(currentUserId(), null)
        save(storedCookies() - FORUM_SESSION_COOKIE)
        val domains = listOf(null, Config.HOST, ".${Config.HOST}")
        val attributes = listOf(
            "",
            "; Secure",
            "; Secure; HttpOnly",
            "; Secure; HttpOnly; SameSite=Lax",
        )
        domains.forEach { domain ->
            val domainPart = domain?.let { "; Domain=$it" }.orEmpty()
            attributes.forEach { attribute ->
                manager.setCookie(
                    Config.BASE_URL,
                    "$FORUM_SESSION_COOKIE=; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/$domainPart$attribute",
                )
            }
        }
        manager.flush()
        return true
    }

    /**
     * 保 _t 洗 Cookie（深度自愈清洗）：
     * 彻底清除由子域跳转、CF Turnstile 或会话失步引入的污染 Cookie（cf_clearance、_forum_session、__cf*），
     * 同时纯净保留用户的登录核心凭证 _t，避免重新输入密码登录。
     *
     * 包含加锁保护、递增请求代次、彻底清空分区 Cookie、种回 host-only _t 并做读回验证。
     */
    fun purgeTransientCookiesPreservingLogin(): Boolean = synchronized(this) {
        advanceSessionGeneration()
        val manager = runCatching { CookieManager.getInstance() }.getOrNull() ?: return false
        val rawHeader = manager.getCookie(Config.BASE_URL).orEmpty()
        val currentCookies = parseCookieHeader(rawHeader)
        val token = currentCookies[Config.SESSION_COOKIE]
            ?: storedCookies()[Config.SESSION_COOKIE]
            ?: return false

        // 1. 从持久化存储中只保留核心业务凭证（_t）
        saveCsrfToken(currentUserId(), null)
        val cleanStored = storedCookies().filterKeys { key ->
            key == Config.SESSION_COOKIE || (!key.startsWith("_cf", ignoreCase = true) && !key.startsWith("__cf", ignoreCase = true) && key != FORUM_SESSION_COOKIE && !key.equals(Config.CF_CLEARANCE_COOKIE, ignoreCase = true))
        }
        save(cleanStored)

        // 2. 彻底清空所有子站和根域 (.linux.do) 残留的全部污染 Cookie
        manager.removeAllCookies(null)
        manager.flush()
        synchronized(challengedClearanceLock) { resetActiveClearanceLocked() }

        // 3. 仅把核心凭证 _t 纯净重新种回主站 Host
        manager.setCookie(Config.BASE_URL, "${Config.SESSION_COOKIE}=$token; Path=/; Secure; HttpOnly; SameSite=Lax")
        manager.flush()

        // 4. 读回验证 (Read-back verification)
        val readBack = parseCookieHeader(manager.getCookie(Config.BASE_URL))
        if (readBack[Config.SESSION_COOKIE] == token) {
            return true
        }
        // 紧急兜底再次重种
        manager.setCookie(Config.BASE_URL, "${Config.SESSION_COOKIE}=$token; Path=/; Secure; HttpOnly")
        manager.flush()
        return parseCookieHeader(manager.getCookie(Config.BASE_URL))[Config.SESSION_COOKIE] == token
    }

    suspend fun replaceBusinessCookies(token: String?, forumSession: String?, userId: Long? = null) {
        check(Looper.myLooper() == Looper.getMainLooper()) { "CookieManager updates must run on the main thread" }
        val cookies = syncFromWebView().toMutableMap()
        advanceSessionGeneration()
        sessionChanging = true
        try {
            cookieMutationGate.withLock {
                if (!plainPrefs.edit().putBoolean(KEY_SESSION_SWITCH_PENDING, true).commit()) {
                    throw EncryptedStorageUnavailableException()
                }
                withTimeout(5_000L) {
                    val manager = CookieManager.getInstance()
                    cookies.keys.removeAll(clearSubsiteAuthCookies(manager))
                    val replacements = mapOf(
                        Config.SESSION_COOKIE to token?.takeIf(String::isNotBlank),
                        FORUM_SESSION_COOKIE to forumSession?.takeIf(String::isNotBlank),
                    )
                    for ((name, value) in replacements) {
                        for (domain in listOf("", "; Domain=${Config.HOST}", "; Domain=.${Config.HOST}")) {
                            setWebCookie(manager, "$name=; Max-Age=0; Path=/$domain; Secure; HttpOnly")
                        }
                        cookies.remove(name)
                        if (value != null) {
                            check(setWebCookie(manager, "$name=$value; Path=/; Secure; HttpOnly; SameSite=Lax")) {
                                "无法恢复账号凭据"
                            }
                            cookies[name] = value
                        }
                        check(parseCookieHeader(manager.getCookie(Config.BASE_URL))[name] == value) {
                            "账号凭据写入未确认，请重试"
                        }
                    }
                    manager.flush()
                    save(cookies, durable = true, ownerUserId = userId ?: currentUserId())
                    if (token.isNullOrBlank()) {
                        saveCsrfToken(userId ?: currentUserId(), null)
                    }
                    if (userId != null) {
                        if (userId > 0L) saveCurrentUserId(userId) else clearCurrentUserId()
                    }
                    if (!plainPrefs.edit().remove(KEY_SESSION_SWITCH_PENDING).commit()) {
                        throw EncryptedStorageUnavailableException()
                    }
                }
            }
        } catch (error: kotlinx.coroutines.TimeoutCancellationException) {
            throw IllegalStateException("账号凭据写入超时，请重试", error)
        } finally {
            sessionChanging = false
        }
    }

    private suspend fun clearSubsiteAuthCookies(manager: CookieManager): Set<String> {
        val sites = SUBSITE_AUTH_COOKIE_HOSTS
        val deletions = linkedSetOf<Pair<String, String>>()
        val readbackUrls = linkedSetOf<String>()
        val structuredSupported = WebViewFeature.isFeatureSupported(WebViewFeature.GET_COOKIE_INFO)
        for ((name, host) in sites) {
            val origins = listOf(Config.BASE_URL, "https://$host")
            val requestUrl = if (host == "connect.linux.do") "https://$host/oauth2/authorize"
                else "https://$host/api/v1/oauth/user-info"
            val urls = origins + requestUrl
            readbackUrls.addAll(urls)
            for (origin in origins) {
                val domains = if (origin == Config.BASE_URL) listOf(null, Config.HOST, ".${Config.HOST}")
                    else listOf(null, Config.HOST, ".${Config.HOST}", host, ".$host")
                for (domain in domains) {
                    val domainPart = domain?.let { "; Domain=$it" }.orEmpty()
                    deletions.add(origin to "$name=; Max-Age=0; Path=/$domainPart; Secure; HttpOnly")
                }
            }
            if (structuredSupported) {
                for (url in urls) {
                    for (raw in CookieManagerCompat.getCookieInfo(manager, url)) {
                        val cookie = Cookie.parse(url.toHttpUrl(), raw) ?: continue
                        if (cookie.name != name) continue
                        val domainPart = if (cookie.hostOnly) "" else "; Domain=${cookie.domain}"
                        val partitioned = raw.split(';').any { it.trim().equals("Partitioned", ignoreCase = true) }
                        val partitionPart = if (partitioned) "; SameSite=None; Partitioned" else ""
                        deletions.add(url to "$name=; Max-Age=0; Path=${cookie.path}$domainPart; Secure; HttpOnly$partitionPart")
                    }
                }
            }
        }
        for ((url, header) in deletions) {
            check(setWebCookie(manager, header, url)) { "旧账号子站会话清理失败，请重试" }
        }
        manager.flush()
        for (url in readbackUrls) {
            val remaining = parseCookieHeader(manager.getCookie(url)).keys.intersect(sites.keys)
            check(remaining.isEmpty()) { "旧账号子站会话仍未清除，请重试" }
        }
        return sites.keys
    }

    suspend fun clearBusinessCookies() = replaceBusinessCookies(token = null, forumSession = null)

    /** 重登发现真实账号与旧缓存账号不一致时，仅清理旧账号的子站独立会话 Cookie，不触碰刚写入的主站 _t。 */
    suspend fun clearSubsiteCookiesOnAccountMismatch() = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
        cookieMutationGate.withLock {
            val manager = CookieManager.getInstance()
            val clearedKeys = clearSubsiteAuthCookies(manager)
            val current = storedCookies()
            if (current.keys.any { it in clearedKeys }) {
                save(current - clearedKeys)
            }
        }
    }

    fun isSessionRecoveryPending(): Boolean = plainPrefs.getBoolean(KEY_SESSION_SWITCH_PENDING, false) ||
        prefs.getLong(KEY_COOKIE_OWNER, currentUserId()) != currentUserId()

    fun requireSessionRecovery() {
        if (!plainPrefs.edit().putBoolean(KEY_SESSION_SWITCH_PENDING, true).commit()) throw EncryptedStorageUnavailableException()
    }

    /** 进程在换号中途结束时，以同一笔加密提交里的 Cookie 和账号 ID 恢复，不采纳半写入的 WebView。 */
    suspend fun recoverInterruptedAccountSwitch(): Boolean {
        if (!isSessionRecoveryPending()) return false
        val cookies = storedCookies()
        val owner = prefs.getLong(KEY_COOKIE_OWNER, currentUserId())
        replaceBusinessCookies(cookies[Config.SESSION_COOKIE], cookies[FORUM_SESSION_COOKIE], owner)
        return true
    }
    /** 判断当前是否已登录社区凭据。 */
    fun hasSession(): Boolean = try {
        !isSessionRecoveryPending() && !storedCookies()[Config.SESSION_COOKIE].isNullOrBlank()
    } catch (_: EncryptedStorageUnavailableException) {
        false
    }

    /**
     * 清除一个指定 Cookie，供 CF 重新验证前淘汰可能失效的 clearance 使用。
     * 返回清除后 WebView 里是否已经不存在该 Cookie。
     *
     * Chromium 删除 Cookie 的判定要求属性匹配上原件,只写 Path/Domain/Secure 覆盖不到
     * cf_clearance 这种 `SameSite=None; Secure` 的 Cookie —— 更不用说 CF 可能额外下发的
     * Partitioned(CHIPS) 副本,它存在独立的分区 jar 里,删除头必须同带 Secure+Partitioned
     * 才能命中。漏掉这些属性时删除会静默失败,旧 clearance 继续留在 WebView 里,
     * CF 随后直接放行回源(不出盾),于是整条重新验证流程拿着一枚已被判废的凭据空转。
     */
    fun clearCookie(name: String): Boolean {
        save(storedCookies() - name)
        if (name.equals(Config.CF_CLEARANCE_COOKIE, ignoreCase = true)) {
            synchronized(challengedClearanceLock) { resetActiveClearanceLocked() }
        }
        val manager = CookieManager.getInstance()
        val expiry = "Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT"
        // 1. 结构化逐条删除：按 WebView 里每个同名副本的真实 Domain/Path/Secure/HttpOnly/SameSite/Partitioned 精确覆盖，
        //    这是唯一能可靠清掉历史长效残留（如 2027 年过期、带 HttpOnly 的旧副本）的方式。
        val structured = runCatching {
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.GET_COOKIE_INFO)) return@runCatching emptyList()
            val baseUrl = Config.BASE_URL.toHttpUrl()
            CookieManagerCompat.getCookieInfo(manager, Config.BASE_URL).flatMap { raw ->
                val cookie = Cookie.parse(baseUrl, raw)?.takeIf { it.name == name } ?: return@flatMap emptyList()
                val flags = raw.split(';').map { it.trim().lowercase() }
                val domainVariants = if (cookie.hostOnly) listOf(null) else listOf(cookie.domain, ".${cookie.domain.trimStart('.')}")
                val sameSiteRaw = flags.firstOrNull { it.startsWith("samesite=") }?.substringAfter('=')
                val sameSiteVariants = if (sameSiteRaw == null) listOf(null) else listOf(
                    sameSiteRaw,
                    sameSiteRaw.replaceFirstChar { it.uppercase() },
                ).distinct()
                domainVariants.flatMap { dom ->
                    sameSiteVariants.map { sameSite ->
                        buildString {
                            append("$name=; $expiry; Path=${cookie.path}")
                            if (dom != null) append("; Domain=$dom")
                            if (cookie.secure) append("; Secure")
                            if (cookie.httpOnly) append("; HttpOnly")
                            if (sameSite != null) append("; SameSite=$sameSite")
                            if ("partitioned" in flags) append("; Partitioned")
                        }
                    }
                }
            }
        }.getOrDefault(emptyList())
        structured.distinct().forEach { manager.setCookie(Config.BASE_URL, it) }
        // 2. 兜底穷举：不支持 GET_COOKIE_INFO 的 WebView 上，覆盖 host-only / linux.do / .linux.do 三种域
        //    与常见属性组合（含 HttpOnly 变体）。
        val domains = listOf(null, Config.HOST, ".${Config.HOST}")
        val attributes = listOf(
            "",
            "; Secure",
            "; Secure; HttpOnly",
            "; Secure; SameSite=None",
            "; Secure; HttpOnly; SameSite=None",
            "; Secure; SameSite=Lax",
            "; Secure; HttpOnly; SameSite=Lax",
            "; Secure; SameSite=None; Partitioned",
            "; Secure; HttpOnly; SameSite=None; Partitioned",
        )
        domains.forEach { domain ->
            val domainPart = domain?.let { "; Domain=$it" }.orEmpty()
            attributes.forEach { attribute ->
                manager.setCookie(Config.BASE_URL, "$name=; $expiry; Path=/$domainPart$attribute")
            }
        }
        manager.flush()
        val diagnostics = org.linuxdo.android.net.NetDiagnostics
        val remainingRaw = manager.getCookie(Config.BASE_URL).orEmpty()
        val remaining = diagnostics.cookieFingerprints(remainingRaw, name)
        if (remaining.isNotEmpty()) {
            if (name.equals(Config.CF_CLEARANCE_COOKIE, ignoreCase = true)) {
                remainingRaw.split(';')
                    .map { it.trim() }
                    .filter { it.substringBefore('=') == name }
                    .map { it.substringAfter('=') }
                    .filter { it.isNotBlank() }
                    .distinct()
                    .forEach { value -> revokeClearancePermanently(value, source = "clearCookie残留淘汰") }
            }
            diagnostics.log("Cookie $name 清除后仍残留 ${remaining.size} 份(fp=${remaining.joinToString(",")})，已拉黑残留指纹(结构化指令 ${structured.size} 条)")
        }
        return remaining.isEmpty()
    }

    private data class DeferredSessionDeletion(
        val generation: Long,
        val sentTokenHash: String,
        val source: String,
        val path: String,
    )

    /** 应用 OkHttp 或认证浏览器响应里的 Set-Cookie,同时写入加密存储与 WebView,保证两边一致。 */
    suspend fun applyResponseCookies(
        cookies: List<Cookie>,
        requestUrl: String = Config.BASE_URL,
        expectedCookieVersion: Long? = null,
        requestGeneration: Long? = null,
        sentCookies: Map<String, String> = emptyMap(),
        authoritativeAuth: Boolean = false,
        authorityStillValid: (() -> Boolean)? = null,
        authBrowserSnapshot: Boolean = false,
        source: String = "HTTP",
        deferAuthTokenDeletion: Boolean = false,
        ignoreAuthTokenDeletion: Boolean = false,
    ) {
        var deferredDeletion: DeferredSessionDeletion? = null
        cookieMutationGate.withLock {
            fun checkAuthority() {
                if (authorityStillValid != null && (!authorityStillValid() || sessionChanging ||
                        (requestGeneration != null && requestGeneration != sessionGeneration))) {
                    throw CancellationException("登录或会话已变更，忽略旧凭据")
                }
            }
            checkAuthority()
            if (cookies.isEmpty() || sessionChanging) return@withLock
            if (requestGeneration != null && requestGeneration != sessionGeneration) return@withLock
            if (expectedCookieVersion != null && expectedCookieVersion != cookieVersion) return@withLock
            val manager = CookieManager.getInstance()
            val merged = syncFromWebView().toMutableMap()
            val now = System.currentTimeMillis()
            val cookiesToApply = if (authoritativeAuth) {
                check(authorityStillValid != null) { "登录凭据缺少提交校验" }
                val authNames = setOf(Config.SESSION_COOKIE, FORUM_SESSION_COOKIE)
                val chosen = authNames.mapNotNull { name ->
                    val candidates = cookies.filter {
                        it.name == name && it.domain == Config.HOST && it.path == "/" &&
                            it.expiresAt > now && it.value.isNotBlank()
                    }
                    check(candidates.map { it.value }.distinct().size <= 1) { "登录凭据存在冲突，请重新登录" }
                    candidates.firstOrNull { it.hostOnly } ?: candidates.firstOrNull()
                }
                check(chosen.any { it.name == Config.SESSION_COOKIE }) { "登录未取得有效凭据，请重试" }
                cookies.filterNot { it.name in authNames } + chosen
            } else cookies
            cookiesToApply.forEach { cookie ->
                checkAuthority()
                if ((requestGeneration != null && requestGeneration != sessionGeneration) || sessionChanging) return@withLock
                val targetUrl = requestUrl
                val targetHttpUrl = requestUrl.toHttpUrl()
                val auth = cookie.name == Config.SESSION_COOKIE || cookie.name == FORUM_SESSION_COOKIE
                val mainAuth = auth && targetHttpUrl.host == Config.HOST && cookie.domain == Config.HOST
                // A 的旧 token 被撤销，不表示同账号刚轮换得到的 B 也被撤销；但认证浏览器明确完成登录同步时必须覆盖落盘。
                if (mainAuth && !authoritativeAuth && sentCookies[cookie.name] != merged[cookie.name]) {
                    if (cookie.name == Config.SESSION_COOKIE) {
                        org.linuxdo.android.net.NetDiagnostics.log(
                            "会话Cookie忽略迟到响应: source=$source path=${targetHttpUrl.encodedPath}" +
                                " sent=${org.linuxdo.android.net.NetDiagnostics.fingerprint(sentCookies[cookie.name])}" +
                                " current=${org.linuxdo.android.net.NetDiagnostics.fingerprint(merged[cookie.name])}",
                        )
                    }
                    return@forEach
                }
                if (mainAuth && cookie.name == Config.SESSION_COOKIE && cookie.expiresAt >= now && isRejectedAuthToken(cookie.value)) {
                    if (authoritativeAuth) error("登录凭据已失效，请重新登录")
                    return@forEach
                }
                val previousToken = if (mainAuth && cookie.name == Config.SESSION_COOKIE) merged[cookie.name] else null
                val expired = cookie.expiresAt <= now || (mainAuth && cookie.name == Config.SESSION_COOKIE && cookie.value.isBlank())
                if (mainAuth && cookie.name == Config.SESSION_COOKIE && expired &&
                    !previousToken.isNullOrBlank() && sentCookies[cookie.name] == previousToken
                ) {
                    if (ignoreAuthTokenDeletion) {
                        return@forEach
                    }
                    if (deferAuthTokenDeletion) {
                        val encodedPath = targetHttpUrl.encodedPath
                        org.linuxdo.android.net.NetDiagnostics.log(
                            "[会话状态] 暂缓执行服务端响应删除 _t: source=$source, path=$encodedPath, uid=${currentUserId()}, " +
                                "gen=$sessionGeneration, fp=${org.linuxdo.android.net.NetDiagnostics.fingerprint(previousToken)}，转入 /session/current 二次核验",
                        )
                        deferredDeletion = DeferredSessionDeletion(
                            generation = sessionGeneration,
                            sentTokenHash = authTokenHash(previousToken),
                            source = source,
                            path = encodedPath,
                        )
                        return@forEach
                    }
                }
                if (mainAuth) {
                    listOf("; Domain=${Config.HOST}", "; Domain=.${Config.HOST}").forEach { domain ->
                        checkAuthority()
                        setWebCookie(manager, "${cookie.name}=; Max-Age=0; Path=/$domain; Secure; HttpOnly")
                        checkAuthority()
                    }
                }
                if ((requestGeneration != null && requestGeneration != sessionGeneration) || sessionChanging) return@withLock
                if (expired) {
                    if (mainAuth && cookie.name == Config.SESSION_COOKIE) {
                        noteRejectedAuthToken(authTokenHash(sentCookies[cookie.name]), currentUserId(), sessionGeneration)
                        org.linuxdo.android.net.NetDiagnostics.log(
                            "[会话状态] 服务端响应撤销/过期 _t Cookie: source=$source, path=${targetHttpUrl.encodedPath}, uid=${currentUserId()}, gen=$sessionGeneration",
                        )
                    } else if (targetHttpUrl.host == Config.HOST && cookie.name == Config.SESSION_COOKIE) {
                        org.linuxdo.android.net.NetDiagnostics.log(
                            "[会话状态] 响应移除 _t Cookie(domain=${cookie.domain}, source=$source, uid=${currentUserId()}, gen=$sessionGeneration)",
                        )
                    }
                    if (targetHttpUrl.host == Config.HOST) merged.remove(cookie.name)
                    val domain = if (mainAuth || cookie.hostOnly) "" else "; Domain=${cookie.domain}"
                    setWebCookie(manager, "${cookie.name}=; Max-Age=0; Path=${cookie.path}$domain; Secure", targetUrl)
                } else {
                    // 防止已被挑战判废的 cf_clearance 借响应 Set-Cookie 回写覆盖刚签发的新值
                    if (targetHttpUrl.host == Config.HOST && cookie.name.equals(Config.CF_CLEARANCE_COOKIE, ignoreCase = true) && isClearanceChallenged(cookie.value)) {
                        return@forEach
                    }
                    if (targetHttpUrl.host == Config.HOST &&
                        cookie.matches(Config.BASE_URL.toHttpUrl()) &&
                        !isSubsiteOnlyCookie(cookie.name)
                    ) {
                        merged[cookie.name] = cookie.value
                    }
                    val normalized = if (mainAuth) cookie.toString().replace(Regex("; domain=[^;]+", RegexOption.IGNORE_CASE), "") else cookie.toString()
                    val accepted = setWebCookie(manager, normalized, targetUrl)
                    if (authoritativeAuth && mainAuth) check(accepted) { "登录凭据保存失败，请重试" }
                }
                if (mainAuth && cookie.name == Config.SESSION_COOKIE && (expired || previousToken != cookie.value)) {
                    org.linuxdo.android.net.NetDiagnostics.log(
                        "会话Cookie${if (expired) "服务端撤销" else "更新"}: source=$source" +
                            " path=${targetHttpUrl.encodedPath} generation=$sessionGeneration" +
                            " old=${org.linuxdo.android.net.NetDiagnostics.fingerprint(previousToken)}" +
                            " new=${org.linuxdo.android.net.NetDiagnostics.fingerprint(if (expired) null else cookie.value)}",
                    )
                }
                checkAuthority()
            }
            manager.flush()
            checkAuthority()
            if (!sessionChanging && (requestGeneration == null || requestGeneration == sessionGeneration)) {
                if (authoritativeAuth) {
                    check(parseCookieHeader(manager.getCookie(Config.BASE_URL))[Config.SESSION_COOKIE] == merged[Config.SESSION_COOKIE]) {
                        "登录凭据读回不一致，请重试"
                    }
                }
                // 新登录的身份由后续 /session/current 或登录种子确认，同步归零 currentUserId，
                // 避免 KEY_COOKIE_OWNER=0 与残留旧 uid 失配导致 boot() 误判为「中断切号」并误清子站 Cookie。
                val newLoginToken = authBrowserSnapshot && merged[Config.SESSION_COOKIE] != sentCookies[Config.SESSION_COOKIE]
                if (authoritativeAuth || newLoginToken) {
                    if (!plainPrefs.edit().putLong(KEY_CURRENT_USER_ID, 0L).commit()) {
                        throw EncryptedStorageUnavailableException()
                    }
                }
                save(merged, durable = authoritativeAuth || newLoginToken, ownerUserId = if (authoritativeAuth || newLoginToken) 0L else currentUserId())
            }
        }
        deferredDeletion?.let { pending ->
            onDeferredSessionDeletion?.invoke(pending.generation, pending.sentTokenHash, pending.source, pending.path)
        }
    }

    fun hasSessionCookie(): Boolean = syncFromWebView().containsKey(Config.SESSION_COOKIE)

    fun clear() {
        val uid = currentUserId()
        saveCsrfToken(uid, null)
        advanceSessionGeneration()
        synchronized(challengedClearanceLock) { resetActiveClearanceLocked() }
        clearTopicNotificationLevels()
        clearCurrentUserId()
        plainPrefs.edit().remove(KEY_LAST_SEEN_NOTIFICATION_ID).apply()
        prefs.edit().remove(KEY_COOKIES).remove(KEY_SAVED_AT).apply()
        val manager = CookieManager.getInstance()
        manager.removeAllCookies(null)
        manager.flush()
    }

    private fun save(cookies: Map<String, String>, durable: Boolean = false, ownerUserId: Long = currentUserId()) {
        val previous = readStoredCookies()
        val persisted = cookies.filterKeys { key ->
            !key.equals(Config.CF_CLEARANCE_COOKIE, ignoreCase = true) &&
                !key.startsWith("__cf", ignoreCase = true) &&
                !key.startsWith("_cf", ignoreCase = true) &&
                !isSubsiteOnlyCookie(key)
        }
        val editor = prefs.edit()
            .putString(KEY_COOKIES, JSONObject(persisted as Map<*, *>).toString())
            .putLong(KEY_SAVED_AT, System.currentTimeMillis())
            .putLong(KEY_COOKIE_OWNER, ownerUserId)
        val accountCookiesChanged = previous[Config.SESSION_COOKIE] != persisted[Config.SESSION_COOKIE] ||
            previous[FORUM_SESSION_COOKIE] != persisted[FORUM_SESSION_COOKIE]
        if (durable || accountCookiesChanged) {
            if (!editor.commit()) throw EncryptedStorageUnavailableException()
        } else editor.apply()
        cookieVersion++
        if (accountCookiesChanged && ownerUserId > 0L && ownerUserId == currentUserId()) {
            onAccountCookiesChanged?.invoke(ownerUserId, persisted)
        }
    }

    private fun <T> readDisplayPreference(default: T, read: () -> T): T = try {
        read()
    } catch (_: EncryptedStorageUnavailableException) {
        default
    }

    private fun saveDisplayPreference(key: String, write: () -> Unit) {
        try {
            write()
        } catch (_: EncryptedStorageUnavailableException) {
            org.linuxdo.android.net.NetDiagnostics.log("偏好设置尚未保存($key)：安全存储暂不可用，请恢复后重新设置")
        }
    }

    fun homeFeed(): String? = readDisplayPreference(null) { prefs.getString(KEY_HOME_FEED, null) }

    fun saveHomeFeed(feed: String) {
        saveDisplayPreference(KEY_HOME_FEED) { prefs.edit().putString(KEY_HOME_FEED, feed).apply() }
    }

    fun getTopicSortOrder(): TopicSortOrder =
        TopicSortOrder.fromName(readDisplayPreference(null) { prefs.getString(KEY_TOPIC_SORT_ORDER, null) })

    fun setTopicSortOrder(order: TopicSortOrder) {
        saveDisplayPreference(KEY_TOPIC_SORT_ORDER) { prefs.edit().putString(KEY_TOPIC_SORT_ORDER, order.name).apply() }
    }

    fun getTopicSortAscending(): Boolean =
        readDisplayPreference(false) { prefs.getBoolean(KEY_TOPIC_SORT_ASCENDING, false) }

    fun setTopicSortAscending(ascending: Boolean) {
        saveDisplayPreference(KEY_TOPIC_SORT_ASCENDING) { prefs.edit().putBoolean(KEY_TOPIC_SORT_ASCENDING, ascending).apply() }
    }

    fun isFloatingBallEnabled(): Boolean =
        plainPrefs.getBoolean(KEY_FLOATING_BALL_ENABLED, true)

    fun setFloatingBallEnabled(enabled: Boolean) {
        plainPrefs.edit().putBoolean(KEY_FLOATING_BALL_ENABLED, enabled).apply()
    }

    fun getSkinPresetId(): String = plainPrefs.getString(KEY_SKIN_PRESET, "spongebob") ?: "spongebob"

    fun setSkinPresetId(id: String) {
        plainPrefs.edit().putString(KEY_SKIN_PRESET, id).apply()
    }

    fun isUserCustomizedSkin(): Boolean = plainPrefs.getBoolean("user_customized_skin", false)

    fun setUserCustomizedSkin(customized: Boolean) {
        plainPrefs.edit().putBoolean("user_customized_skin", customized).apply()
    }

    fun isAutoReadClipboardEnabled(): Boolean =
        plainPrefs.getBoolean("auto_read_clipboard", true)

    fun setAutoReadClipboardEnabled(enabled: Boolean) {
        plainPrefs.edit().putBoolean("auto_read_clipboard", enabled).apply()
    }

    fun getLastHandledClipboardUrl(): String =
        plainPrefs.getString("last_handled_clipboard_url", "").orEmpty()

    fun setLastHandledClipboardUrl(url: String) {
        plainPrefs.edit().putString("last_handled_clipboard_url", url).apply()
    }

    fun getClipboardConsumedTextHash(): String =
        plainPrefs.getString("clipboard_consumed_text_hash", "").orEmpty()

    fun isClipboardConsumptionMarkerVerified(): Boolean =
        plainPrefs.getBoolean("clipboard_consumption_marker_verified", false)

    fun setClipboardConsumedText(textHash: String, markerVerified: Boolean) {
        plainPrefs.edit()
            .putString("clipboard_consumed_text_hash", textHash)
            .putBoolean("clipboard_consumption_marker_verified", markerVerified)
            .apply()
    }

    fun getLastHandledClipboardTimestamp(): Long =
        plainPrefs.getLong("last_handled_clipboard_timestamp", 0L)

    fun setLastHandledClipboardTimestamp(timestamp: Long) {
        plainPrefs.edit().putLong("last_handled_clipboard_timestamp", timestamp).apply()
    }

    fun getString(key: String): String? = plainPrefs.getString(key, null)

    fun putString(key: String, value: String) {
        plainPrefs.edit().putString(key, value).apply()
    }

    fun removeString(key: String) {
        plainPrefs.edit().remove(key).apply()
    }

    fun getFloatingBallActions(): List<FloatingAction> =
        FloatingAction.parseActions(plainPrefs.getString(KEY_FLOATING_BALL_ACTIONS, null))

    fun setFloatingBallActions(actions: List<FloatingAction>) {
        plainPrefs.edit().putString(KEY_FLOATING_BALL_ACTIONS, FloatingAction.serializeActions(actions)).apply()
    }

    fun getLauncherShortcutActions(): List<LauncherShortcutAction> =
        LauncherShortcutAction.parseActions(plainPrefs.getString(KEY_LAUNCHER_SHORTCUT_ACTIONS, null))

    fun setLauncherShortcutActions(actions: List<LauncherShortcutAction>) {
        plainPrefs.edit().putString(KEY_LAUNCHER_SHORTCUT_ACTIONS, LauncherShortcutAction.serializeActions(actions)).apply()
    }

    /** 上次成功同步到系统桌面的快捷方式签名；签名不变时启动不再重复调用 ShortcutManager。 */
    fun getLauncherShortcutSignature(): String = plainPrefs.getString(KEY_LAUNCHER_SHORTCUT_SIGNATURE, "").orEmpty()

    fun setLauncherShortcutSignature(signature: String) {
        plainPrefs.edit().putString(KEY_LAUNCHER_SHORTCUT_SIGNATURE, signature).apply()
    }

    fun getFloatingBallXRatio(): Float =
        plainPrefs.getFloat(KEY_FLOATING_BALL_X_RATIO, if (isFloatingBallOnRight()) 0.95f else 0.05f)

    fun setFloatingBallXRatio(ratio: Float) {
        plainPrefs.edit().putFloat(KEY_FLOATING_BALL_X_RATIO, ratio.coerceIn(0f, 1f)).apply()
    }

    fun getFloatingBallYRatio(): Float =
        plainPrefs.getFloat(KEY_FLOATING_BALL_Y_RATIO, 1.0f)

    fun setFloatingBallYRatio(ratio: Float) {
        plainPrefs.edit().putFloat(KEY_FLOATING_BALL_Y_RATIO, ratio.coerceIn(0f, 1f)).apply()
    }

    fun isFloatingBallOnRight(): Boolean =
        plainPrefs.getBoolean(KEY_FLOATING_BALL_ON_RIGHT, true)

    fun setFloatingBallOnRight(onRight: Boolean) {
        plainPrefs.edit().putBoolean(KEY_FLOATING_BALL_ON_RIGHT, onRight).apply()
    }

    fun getFloatingBallIdleAlpha(): Float =
        plainPrefs.getFloat(KEY_FLOATING_BALL_IDLE_ALPHA, 0.18f).coerceIn(0.10f, 1.00f)

    fun setFloatingBallIdleAlpha(alpha: Float) {
        plainPrefs.edit().putFloat(KEY_FLOATING_BALL_IDLE_ALPHA, alpha.coerceIn(0.10f, 1.00f)).apply()
    }

    fun savedLogin(): String? = readDisplayPreference(null) { prefs.getString(KEY_SAVED_LOGIN, null) }

    fun savedPassword(): String? = readDisplayPreference(null) {
        if (prefs.getBoolean(KEY_REMEMBER_PASSWORD, false)) prefs.getString(KEY_SAVED_PASSWORD, null) else null
    }

    fun isRememberPassword(): Boolean = readDisplayPreference(false) { prefs.getBoolean(KEY_REMEMBER_PASSWORD, false) }

    fun saveCredentials(login: String, password: String, remember: Boolean) {
        val editor = prefs.edit()
        editor.putString(KEY_SAVED_LOGIN, login)
        editor.putBoolean(KEY_REMEMBER_PASSWORD, remember)
        if (remember) {
            editor.putString(KEY_SAVED_PASSWORD, password)
        } else {
            editor.remove(KEY_SAVED_PASSWORD)
        }
        editor.apply()
    }

    private val plainPrefs: SharedPreferences = context.getSharedPreferences(PREFS_PLAIN_NAME, Context.MODE_PRIVATE)
    init {
        NoExcerptModeMigration.applyTo(plainPrefs)
        loadCdnConfig()
    }
    private val json = Json { ignoreUnknownKeys = true }

    private fun loadCdnConfig() {
        Config.updateCdnConfig(
            cdn = plainPrefs.getString(KEY_CDN_URL, null),
            s3Cdn = plainPrefs.getString(KEY_S3_CDN_URL, null),
            s3Base = plainPrefs.getString(KEY_S3_BASE_URL, null),
        )
    }

    fun saveCdnConfig(cdnUrl: String?, s3CdnUrl: String?, s3BaseUrl: String?) {
        Config.updateCdnConfig(cdnUrl, s3CdnUrl, s3BaseUrl)
        plainPrefs.edit().apply {
            Config.cdnUrl?.let { putString(KEY_CDN_URL, it) }
            Config.s3CdnUrl?.let { putString(KEY_S3_CDN_URL, it) }
            Config.s3BaseUrl?.let { putString(KEY_S3_BASE_URL, it) }
        }.apply()
    }

    fun savedCsrfToken(userId: Long = currentUserId()): String? {
        if (userId <= 0L) return null
        return readDisplayPreference(null) {
            prefs.getString("${KEY_CSRF_TOKEN_PREFIX}_$userId", null)?.takeIf { it.isNotBlank() }
        }
    }

    fun saveCsrfToken(userId: Long = currentUserId(), token: String?) {
        if (userId <= 0L) return
        val key = "${KEY_CSRF_TOKEN_PREFIX}_$userId"
        saveDisplayPreference(key) {
            val clean = token?.trim()?.takeIf { it.isNotEmpty() }
            if (clean == null) {
                prefs.edit().remove(key).apply()
            } else {
                prefs.edit().putString(key, clean).apply()
            }
        }
    }

    fun saveCategoryOrder(ids: List<Long>) {
        plainPrefs.edit().putString(KEY_CATEGORY_ORDER, ids.filter { it > 0L }.distinct().joinToString(",")).commit()
    }

    fun loadCategoryOrder(): List<Long> {
        val raw = plainPrefs.getString(KEY_CATEGORY_ORDER, null) ?: return emptyList()
        return raw.split(",").mapNotNull { it.trim().toLongOrNull()?.takeIf { id -> id > 0L } }.distinct()
    }

    fun resetCategoryOrder() {
        plainPrefs.edit().remove(KEY_CATEGORY_ORDER).commit()
    }

    fun saveCustomSection(section: CustomSection?) {
        if (section == null) {
            plainPrefs.edit().remove(KEY_CUSTOM_SECTION).commit()
        } else {
            val raw = json.encodeToString(CustomSection.serializer(), section)
            plainPrefs.edit().putString(KEY_CUSTOM_SECTION, raw).commit()
        }
    }

    fun loadCustomSection(): CustomSection? {
        val raw = plainPrefs.getString(KEY_CUSTOM_SECTION, null) ?: return null
        return runCatching {
            json.decodeFromString(CustomSection.serializer(), raw)
        }.getOrNull()
    }

    private val topicNotificationLevels = LinkedHashMap<Long, Int>(16, 0.75f, true).apply {
        plainPrefs.getString(KEY_TOPIC_NOTIFICATION_LEVELS, null)
            ?.split(',')
            ?.forEach { entry ->
                val parts = entry.split(':')
                if (parts.size == 2) {
                    val id = parts[0].trim().toLongOrNull()
                    val level = parts[1].trim().toIntOrNull()
                    if (id != null && id > 0L && level != null && level in 0..3) {
                        put(id, level)
                    }
                }
            }
        while (size > MAX_NOTIFICATION_LEVELS) remove(keys.first())
    }

    fun saveTopicNotificationLevel(topicId: Long, level: Int) {
        if (topicId <= 0L || level !in 0..3) return
        synchronized(topicNotificationLevels) {
            topicNotificationLevels.remove(topicId)
            topicNotificationLevels[topicId] = level
            while (topicNotificationLevels.size > MAX_NOTIFICATION_LEVELS) {
                val oldest = topicNotificationLevels.keys.firstOrNull() ?: break
                topicNotificationLevels.remove(oldest)
            }
            val csv = topicNotificationLevels.entries.joinToString(",") { "${it.key}:${it.value}" }
            plainPrefs.edit().putString(KEY_TOPIC_NOTIFICATION_LEVELS, csv).apply()
        }
    }

    private fun clearTopicNotificationLevels() = synchronized(topicNotificationLevels) {
        topicNotificationLevels.clear()
        plainPrefs.edit().remove(KEY_TOPIC_NOTIFICATION_LEVELS).apply()
    }

    fun getTopicNotificationLevel(topicId: Long): Int? = synchronized(topicNotificationLevels) {
        topicNotificationLevels[topicId]
    }

    fun allTopicNotificationLevels(): Map<Long, Int> = synchronized(topicNotificationLevels) {
        topicNotificationLevels.toMap()
    }

    fun isAutoRefreshIncomingEnabled(): Boolean = AUTOMATIC_NETWORK_FEATURES_AVAILABLE &&
        getAutoRefreshInterval() != AutoRefreshInterval.OFF

    fun getAutoRefreshInterval(): AutoRefreshInterval {
        val code = plainPrefs.getInt(KEY_AUTO_REFRESH_INTERVAL, -1)
        if (code >= 0) return AutoRefreshInterval.fromCode(code)
        // 兼容旧版 boolean（若用户曾保存过旧版设置）
        if (plainPrefs.contains(KEY_AUTO_REFRESH_INCOMING)) {
            val legacy = plainPrefs.getBoolean(KEY_AUTO_REFRESH_INCOMING, false)
            return if (legacy) AutoRefreshInterval.MIN_1 else AutoRefreshInterval.OFF
        }
        return AutoRefreshInterval.SEC_20
    }

    fun setAutoRefreshInterval(interval: AutoRefreshInterval) {
        plainPrefs.edit()
            .putInt(KEY_AUTO_REFRESH_INTERVAL, interval.code)
            .putBoolean(KEY_AUTO_REFRESH_INCOMING, interval != AutoRefreshInterval.OFF)
            .apply()
    }

    fun setAutoRefreshIncomingEnabled(enabled: Boolean) {
        setAutoRefreshInterval(if (enabled) AutoRefreshInterval.MIN_1 else AutoRefreshInterval.OFF)
    }

    fun isBackgroundNotificationEnabled(): Boolean = AUTOMATIC_NETWORK_FEATURES_AVAILABLE &&
        getNotificationPollInterval() != NotificationPollInterval.OFF

    fun getNotificationPollInterval(): NotificationPollInterval {
        val code = plainPrefs.getInt(KEY_BG_NOTIFICATION_INTERVAL, -1)
        if (code >= 0) return NotificationPollInterval.fromCode(code)
        // 兼容旧版 boolean
        val legacy = plainPrefs.getBoolean(KEY_BG_NOTIFICATION, false)
        return if (legacy) NotificationPollInterval.MIN_15 else NotificationPollInterval.OFF
    }

    fun setNotificationPollInterval(interval: NotificationPollInterval) {
        val editor = plainPrefs.edit()
            .putInt(KEY_BG_NOTIFICATION_INTERVAL, interval.code)
            .putBoolean(KEY_BG_NOTIFICATION, interval != NotificationPollInterval.OFF)
        if (interval != NotificationPollInterval.OFF) {
            editor.putInt(KEY_LAST_NON_OFF_INTERVAL, interval.code)
        }
        editor.apply()
    }

    fun setBackgroundNotificationEnabled(enabled: Boolean) {
        setKeepAliveServiceEnabled(enabled)
        if (!enabled) {
            setNotificationPollInterval(NotificationPollInterval.OFF)
        } else {
            val lastCode = plainPrefs.getInt(KEY_LAST_NON_OFF_INTERVAL, NotificationPollInterval.MIN_15.code)
            val restore = NotificationPollInterval.fromCode(lastCode).let {
                if (it == NotificationPollInterval.OFF) NotificationPollInterval.MIN_15 else it
            }
            setNotificationPollInterval(restore)
        }
    }

    fun getNotificationScope(): NotificationScope {
        val code = plainPrefs.getInt(KEY_NOTIFICATION_SCOPE, NotificationScope.INTERACTION_ONLY.code)
        return NotificationScope.fromCode(code)
    }

    fun setNotificationScope(scope: NotificationScope) {
        plainPrefs.edit().putInt(KEY_NOTIFICATION_SCOPE, scope.code).apply()
    }

    fun isKeepAliveServiceEnabled(): Boolean = AUTOMATIC_NETWORK_FEATURES_AVAILABLE &&
        plainPrefs.getBoolean(KEY_KEEP_ALIVE_SERVICE, false)

    fun setKeepAliveServiceEnabled(enabled: Boolean) {
        plainPrefs.edit().putBoolean(KEY_KEEP_ALIVE_SERVICE, enabled).apply()
    }

    fun getCustomRealtimeSeconds(): Int = plainPrefs.getInt(KEY_CUSTOM_REALTIME_SECONDS, 15).coerceIn(1, 60)

    fun setCustomRealtimeSeconds(seconds: Int) {
        val valid = seconds.coerceIn(1, 60)
        plainPrefs.edit().putInt(KEY_CUSTOM_REALTIME_SECONDS, valid).apply()
    }

    fun getLastSeenNotificationId(): Long = plainPrefs.getLong(KEY_LAST_SEEN_NOTIFICATION_ID, 0L)

    fun setLastSeenNotificationId(id: Long) {
        plainPrefs.edit().putLong(KEY_LAST_SEEN_NOTIFICATION_ID, id).apply()
    }

    fun currentUserId(): Long = plainPrefs.getLong(KEY_CURRENT_USER_ID, 0L)

    fun saveCurrentUserId(id: Long) {
        if (!prefs.edit().putLong(KEY_COOKIE_OWNER, id).commit() ||
            !plainPrefs.edit().putLong(KEY_CURRENT_USER_ID, id).commit()) throw EncryptedStorageUnavailableException()
    }

    fun clearCurrentUserId() {
        if (!prefs.edit().putLong(KEY_COOKIE_OWNER, 0L).commit() ||
            !plainPrefs.edit().remove(KEY_CURRENT_USER_ID).commit()) throw EncryptedStorageUnavailableException()
    }

    /** 按账号隔离缓存网页端「启用签名」(see_signatures) 开关，未登录或未开启过时默认关闭。 */
    fun isSeeSignaturesEnabled(userId: Long = currentUserId()): Boolean =
        userId > 0L && plainPrefs.getBoolean("${KEY_SEE_SIGNATURES_PREFIX}_$userId", false)

    fun setSeeSignaturesEnabled(userId: Long, enabled: Boolean) {
        if (userId <= 0L) return
        plainPrefs.edit().putBoolean("${KEY_SEE_SIGNATURES_PREFIX}_$userId", enabled).apply()
    }

    fun hasAutoPromptedBatteryWhitelist(): Boolean =
        plainPrefs.getBoolean(KEY_AUTO_PROMPTED_BATTERY_WHITELIST, false)

    fun markAutoPromptedBatteryWhitelist() {
        plainPrefs.edit().putBoolean(KEY_AUTO_PROMPTED_BATTERY_WHITELIST, true).apply()
    }

    fun getTestSimulatedUnreadCount(): Int = 0

    fun setTestSimulatedUnreadCount(count: Int) {
        plainPrefs.edit().remove(KEY_TEST_SIM_UNREAD_COUNT).commit()
    }

    fun incrementTestSimulatedUnreadCount(): Int = 0

    /**
     * 最近一次按通知作用域算出的桌面角标数,作为角标的单一真相源。
     *
     * MessageBus 实时推送只能拿到服务端的「全部未读数」,在「仅回复与互动类」作用域下
     * 含点赞等被过滤类型,直接写角标会出现「有角标却没有通知」的鬼数字。
     * 所以实时推送按实际弹出条数在这个值上递增,再由 REST 轮询与前台刷新校准为精确值。
     */
    fun getLastBadgeCount(): Int = plainPrefs.getInt(KEY_LAST_BADGE_COUNT, 0).coerceAtLeast(0)

    /**
     * 写入角标真相源。[force] 仅供实验室的角标实测按钮使用。
     *
     * 实测锁定期内拒绝常规来源(未读轮询、推送、本地已读)的写入,
     * 否则人造数字会在用户按 Home 之前就被真实未读覆盖掉,实测等于没测。
     */
    fun setLastBadgeCount(count: Int, force: Boolean = false) {
        if (!force && isBadgeTestHolding()) return
        plainPrefs.edit().putInt(KEY_LAST_BADGE_COUNT, count.coerceAtLeast(0)).commit()
    }

    fun incrementLastBadgeCount(): Int {
        val next = getLastBadgeCount() + 1
        setLastBadgeCount(next, force = true)
        return next
    }

    /**
     * 角标实测锁定窗口的到期时刻(墙上时钟)。0 表示未锁定。
     *
     * 实验室下发的人造角标数只用于验证厂商桌面接口是否生效,**不进入真实未读口径**,
     * 所以 APP 内的铃铛与未读计数不受这个窗口影响,只有桌面角标被临时冻结。
     */
    fun getBadgeTestHoldUntil(): Long = plainPrefs.getLong(KEY_BADGE_TEST_HOLD_UNTIL, 0L)

    fun setBadgeTestHoldUntil(timestamp: Long) {
        plainPrefs.edit().putLong(KEY_BADGE_TEST_HOLD_UNTIL, timestamp.coerceAtLeast(0L)).commit()
    }

    fun isBadgeTestHolding(): Boolean = System.currentTimeMillis() < getBadgeTestHoldUntil()

    fun decrementTestSimulatedUnreadCount(): Int = 0

    fun getPendingTestReplayTag(): String? =
        plainPrefs.getString(KEY_PENDING_TEST_REPLAY_TAG, null)?.takeIf { it.isNotBlank() }

    fun setPendingTestReplayTag(tag: String?) {
        plainPrefs.edit().putString(KEY_PENDING_TEST_REPLAY_TAG, tag).commit()
    }

    fun isTestWaitScreenOnArmed(): Boolean =
        plainPrefs.getBoolean(KEY_TEST_WAIT_SCREEN_ON, false)

    fun setTestWaitScreenOnArmed(armed: Boolean) {
        plainPrefs.edit().putBoolean(KEY_TEST_WAIT_SCREEN_ON, armed).commit()
    }

    /**
     * App 是否处于前台。
     *
     * 由 MainActivity 的 onResume / onStop 维护，供「亮屏最小化」兜底闹钟判断
     * 是否还需要续约下一跳。进程被杀后标记残留为 false，正好等价于「不在前台」。
     * 用 commit() 而非 apply()：onStop 之后进程随时可能被冻结或回收，
     * 异步落盘可能根本来不及写入。
     */
    fun isAppInForeground(): Boolean =
        plainPrefs.getBoolean(KEY_APP_IN_FOREGROUND, false)

    fun setAppInForeground(inForeground: Boolean) {
        plainPrefs.edit().putBoolean(KEY_APP_IN_FOREGROUND, inForeground).commit()
    }

    // ── DoH 偏好读写 ─────────────────────────────────────────────────────────────

    /** 是否开启 DoH（默认开启，支持免代理直连） */
    override fun isDohEnabled(): Boolean = plainPrefs.getBoolean(KEY_DOH_ENABLED, true)

    fun setDohEnabled(enabled: Boolean) {
        plainPrefs.edit().putBoolean(KEY_DOH_ENABLED, enabled).apply()
    }

    /**
     * 当前选中的 DoH 服务器 URL。
     * 存的是节点的 [org.linuxdo.android.net.DohServer.url]，
     * null 表示未选择（使用预设默认节点）。
     */
    override fun getDohServerUrl(): String? {
        val saved = plainPrefs.getString(KEY_DOH_SERVER_URL, null) ?: return null
        if (saved.contains("kudo.ddd.oaifree.com")) {
            val migrated = saved.replace("kudo.ddd.oaifree.com", "neo.ddd.oaifree.com")
            plainPrefs.edit().putString(KEY_DOH_SERVER_URL, migrated).apply()
            return migrated
        }
        return saved
    }

    fun setDohServerUrl(url: String?) {
        if (url == null) {
            plainPrefs.edit().remove(KEY_DOH_SERVER_URL).apply()
        } else {
            plainPrefs.edit().putString(KEY_DOH_SERVER_URL, url).apply()
        }
    }

    /** 是否开启自动故障切换（默认开启） */
    override fun isDohAutoFailoverEnabled(): Boolean = plainPrefs.getBoolean(KEY_DOH_AUTO_FAILOVER, true)

    fun setDohAutoFailoverEnabled(enabled: Boolean) {
        plainPrefs.edit().putBoolean(KEY_DOH_AUTO_FAILOVER, enabled).apply()
    }

    /** 是否开启定时优选与自动切换（默认开启） */
    override fun isDohAutoOptimizeEnabled(): Boolean = plainPrefs.getBoolean(KEY_DOH_AUTO_OPTIMIZE, true)

    override fun isDohServerPinned(): Boolean = plainPrefs.getBoolean(KEY_DOH_SERVER_PINNED, false)

    fun setDohServerPinned(pinned: Boolean) {
        plainPrefs.edit().putBoolean(KEY_DOH_SERVER_PINNED, pinned).apply()
    }

    override fun saveAutoSelectedDohServer(url: String) {
        plainPrefs.edit().putString(KEY_DOH_SERVER_URL, url).putBoolean(KEY_DOH_SERVER_PINNED, false).apply()
    }

    fun setDohAutoOptimizeEnabled(enabled: Boolean) {
        plainPrefs.edit().putBoolean(KEY_DOH_AUTO_OPTIMIZE, enabled).apply()
    }

    @Volatile
    private var dohForceOverProxyDefaultMigrated = false

    /**
     * 是否在开启 VPN 时强制保持 DoH + ECH 物理网卡直连（默认开启，避免代理切换出口 IP 触发 CF 认证）。
     * 新装默认开启；历史安装首次升级到本版本时一次性迁移为开启，之后始终尊重用户手动开关。
     */
    override fun isDohForceOverProxyEnabled(): Boolean {
        if (!dohForceOverProxyDefaultMigrated) {
            synchronized(this) {
                if (!dohForceOverProxyDefaultMigrated) {
                    if (!plainPrefs.getBoolean(KEY_DOH_FORCE_OVER_PROXY_DEFAULT_ON_V1, false)) {
                        plainPrefs.edit()
                            .putBoolean(KEY_DOH_FORCE_OVER_PROXY, true)
                            .putBoolean(KEY_DOH_FORCE_OVER_PROXY_DEFAULT_ON_V1, true)
                            .apply()
                    }
                    dohForceOverProxyDefaultMigrated = true
                }
            }
        }
        return plainPrefs.getBoolean(KEY_DOH_FORCE_OVER_PROXY, true)
    }

    fun setDohForceOverProxyEnabled(enabled: Boolean) {
        dohForceOverProxyDefaultMigrated = true
        plainPrefs.edit()
            .putBoolean(KEY_DOH_FORCE_OVER_PROXY, enabled)
            .putBoolean(KEY_DOH_FORCE_OVER_PROXY_DEFAULT_ON_V1, true)
            .apply()
    }

    /** 首页信息流显示模式：允许 大图(no_excerpt) / 小图(small_image) / 无图(text_only)，全部只显示标题不抓正文。 */
    fun getFeedDisplayMode(): String = when (plainPrefs.getString(KEY_FEED_DISPLAY_MODE, "no_excerpt")) {
        "small_image" -> "small_image"
        "text_only" -> "text_only"
        else -> "no_excerpt"
    }

    fun setFeedDisplayMode(mode: String) {
        val normalized = when (mode) {
            "small_image", "text_only" -> mode
            else -> "no_excerpt"
        }
        plainPrefs.edit().putString(KEY_FEED_DISPLAY_MODE, normalized).apply()
    }

    // 兼容旧接口（图文大卡片始终关闭）
    fun isFeedGraphicMode(): Boolean = false

    fun setFeedGraphicMode(enabled: Boolean) {
        val target = if (!enabled && getFeedDisplayMode() == "text_only") "text_only"
        else if (!enabled) "small_image"
        else "no_excerpt"
        setFeedDisplayMode(target)
    }

    /** 列表配图防剧透与折叠保护模式：smart（智能防护）/ blur_all（全部磨玻璃）/ off（关闭）。 */
    fun getListCoverGuardMode(): String = when (plainPrefs.getString(KEY_LIST_COVER_GUARD_MODE, "smart")) {
        "blur_all" -> "blur_all"
        "off" -> "off"
        else -> "smart"
    }

    fun setListCoverGuardMode(mode: String) {
        val normalized = when (mode) {
            "blur_all", "off" -> mode
            else -> "smart"
        }
        plainPrefs.edit().putString(KEY_LIST_COVER_GUARD_MODE, normalized).apply()
    }

    /** 按用户隔离的待用邀请链接本地缓存。 */
    fun getPendingInvitesCache(userId: Long = currentUserId()): List<InviteItem> {
        if (userId <= 0L) return emptyList()
        val raw = plainPrefs.getString("${KEY_PENDING_INVITES_PREFIX}_$userId", null) ?: return emptyList()
        return runCatching {
            json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(InviteItem.serializer()), raw)
        }.getOrDefault(emptyList())
    }

    fun savePendingInvitesCache(items: List<InviteItem>, userId: Long = currentUserId()) {
        if (userId <= 0L) return
        val raw = runCatching {
            json.encodeToString(kotlinx.serialization.builtins.ListSerializer(InviteItem.serializer()), items.take(30))
        }.getOrNull() ?: return
        plainPrefs.edit().putString("${KEY_PENDING_INVITES_PREFIX}_$userId", raw).apply()
    }

    /** Notion Integration Token 优先存放加密偏好；不可用时安全返回空串不崩溃。 */
    fun getNotionToken(): String = runCatching { prefs.getString(KEY_NOTION_TOKEN, null) }.getOrNull().orEmpty().trim()

    fun setNotionToken(token: String) {
        val trimmed = token.trim()
        runCatching {
            if (trimmed.isEmpty()) prefs.edit().remove(KEY_NOTION_TOKEN).apply()
            else prefs.edit().putString(KEY_NOTION_TOKEN, trimmed).apply()
        }
    }

    /**
     * LDC 打赏商户凭据按账号存进加密偏好；clientId 与 clientSecret 作为一个 JSON 整体写入，避免只写一半。
     * 加密存储不可用时读到 null、写入返回 false，不回退明文。
     */
    fun getLdcRewardCredentials(userId: Long = currentUserId()): org.linuxdo.android.net.LdcRewardCredentials? {
        if (userId <= 0L) return null
        val raw = runCatching { prefs.getString("$KEY_LDC_REWARD_CREDENTIALS_PREFIX$userId", null) }.getOrNull() ?: return null
        return runCatching {
            val obj = Json.parseToJsonElement(raw).jsonObject
            org.linuxdo.android.net.LdcRewardCredentials(
                clientId = obj["clientId"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                clientSecret = obj["clientSecret"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            )
        }.getOrNull()?.takeIf { it.isValid }
    }

    fun setLdcRewardCredentials(credentials: org.linuxdo.android.net.LdcRewardCredentials?, userId: Long = currentUserId()): Boolean {
        if (userId <= 0L) return false
        val key = "$KEY_LDC_REWARD_CREDENTIALS_PREFIX$userId"
        return runCatching {
            if (credentials == null || !credentials.isValid) {
                prefs.edit().remove(key).commit()
            } else {
                val encoded = kotlinx.serialization.json.buildJsonObject {
                    put("clientId", JsonPrimitive(credentials.clientId))
                    put("clientSecret", JsonPrimitive(credentials.clientSecret))
                }.toString()
                prefs.edit().putString(key, encoded).commit()
            }
        }.getOrDefault(false)
    }

    fun getNotionDatabaseId(): String = plainPrefs.getString(KEY_NOTION_DATABASE_ID, null).orEmpty().trim()

    fun setNotionDatabaseId(rawInput: String): String {
        val extracted = extractNotionDatabaseId(rawInput)
        if (extracted.isEmpty()) plainPrefs.edit().remove(KEY_NOTION_DATABASE_ID).apply()
        else plainPrefs.edit().putString(KEY_NOTION_DATABASE_ID, extracted).apply()
        return extracted
    }

    fun getExportHistory(): List<ExportHistoryItem> {
        val raw = plainPrefs.getString(KEY_EXPORT_HISTORY_JSON, null) ?: return emptyList()
        return runCatching {
            json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(ExportHistoryItem.serializer()), raw)
                .filterNot { it.kind == "notion" }
                .take(5)
        }.getOrDefault(emptyList())
    }

    fun addExportHistory(item: ExportHistoryItem): List<ExportHistoryItem> {
        val updated = (listOf(item) + getExportHistory().filterNot { it.id == item.id || it.kind == "notion" }).take(5)
        val raw = runCatching {
            json.encodeToString(kotlinx.serialization.builtins.ListSerializer(ExportHistoryItem.serializer()), updated)
        }.getOrNull() ?: return updated
        plainPrefs.edit().putString(KEY_EXPORT_HISTORY_JSON, raw).apply()
        return updated
    }

    fun clearExportHistory() {
        plainPrefs.edit().remove(KEY_EXPORT_HISTORY_JSON).apply()
    }

    /** 搜索历史记录（最多保留20条，最新在最前） */
    fun getSearchHistory(): List<String> {
        val raw = plainPrefs.getString(KEY_SEARCH_HISTORY_JSON, null) ?: return emptyList()
        return try {
            val arr = org.json.JSONArray(raw)
            val list = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                val item = arr.optString(i, "").trim()
                if (item.isNotEmpty() && !list.contains(item)) {
                    list.add(item)
                }
            }
            list.take(20)
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun addSearchHistory(keyword: String): List<String> {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) return getSearchHistory()
        val current = getSearchHistory().toMutableList()
        current.remove(trimmed)
        current.add(0, trimmed)
        val updated = current.take(20)
        val arr = org.json.JSONArray()
        updated.forEach { arr.put(it) }
        plainPrefs.edit().putString(KEY_SEARCH_HISTORY_JSON, arr.toString()).apply()
        return updated
    }

    fun getRateLimitedUntil(): Long = plainPrefs.getLong(KEY_RATE_LIMITED_UNTIL, 0L)

    fun setRateLimitedUntil(timeMs: Long) {
        synchronized(rateLimitPersistenceLock) {
            val current = getRateLimitCooldownState()
            val now = System.currentTimeMillis()
            val serverUntil = maxOf(timeMs, current.serverUntilWallMs.takeIf { it > now } ?: 0L)
            val until = maxOf(serverUntil, current.untilWallMs.takeIf { it > now } ?: 0L,
                current.challengeCircuitUntilWallMs.takeIf { it > now } ?: 0L)
            // 兼容旧调用只能补充普通硬冷却，不能由迟到的复位抹掉结构化熔断或服务端截止。
            setRateLimitCooldownState(current.copy(
                untilWallMs = until,
                serverUntilWallMs = serverUntil,
                cfChallenge = current.cfChallenge && timeMs <= 0L,
                probeRequired = current.probeRequired || until > now,
            ))
        }
    }

    internal data class RateLimitCooldownState(
        val untilWallMs: Long = 0L,
        val serverUntilWallMs: Long = 0L,
        val challengeCircuitUntilWallMs: Long = 0L,
        val lastManualProbeWallMs: Long = 0L,
        val cfChallenge: Boolean = false,
        val probeRequired: Boolean = false,
    )

    internal fun getRateLimitCooldownState(): RateLimitCooldownState = synchronized(rateLimitPersistenceLock) {
        val saved = plainPrefs.all
        val until = saved[KEY_RATE_LIMITED_UNTIL] as? Long ?: 0L
        // 旧格式没有区分客户端惩罚与服务端等待，保守保留为硬截止。
        if (saved[KEY_RATE_LIMIT_STATE_VERSION] != 1) {
            return@synchronized RateLimitCooldownState(untilWallMs = until, serverUntilWallMs = until)
        }
        RateLimitCooldownState(
            untilWallMs = until,
            serverUntilWallMs = saved[KEY_RATE_LIMIT_SERVER_UNTIL] as? Long ?: 0L,
            challengeCircuitUntilWallMs = saved[KEY_CHALLENGE_CIRCUIT_UNTIL] as? Long ?: 0L,
            lastManualProbeWallMs = saved[KEY_CHALLENGE_MANUAL_PROBE_AT] as? Long ?: 0L,
            cfChallenge = saved[KEY_RATE_LIMIT_CF_CHALLENGE] as? Boolean ?: false,
            probeRequired = saved[KEY_RATE_LIMIT_PROBE_REQUIRED] as? Boolean ?: false,
        )
    }

    internal fun setRateLimitCooldownState(state: RateLimitCooldownState) = synchronized(rateLimitPersistenceLock) {
        plainPrefs.edit()
            .putInt(KEY_RATE_LIMIT_STATE_VERSION, 1)
            .putLong(KEY_RATE_LIMITED_UNTIL, state.untilWallMs)
            .putLong(KEY_RATE_LIMIT_SERVER_UNTIL, state.serverUntilWallMs)
            .putLong(KEY_CHALLENGE_CIRCUIT_UNTIL, state.challengeCircuitUntilWallMs)
            .putLong(KEY_CHALLENGE_MANUAL_PROBE_AT, state.lastManualProbeWallMs)
            .putBoolean(KEY_RATE_LIMIT_CF_CHALLENGE, state.cfChallenge)
            .putBoolean(KEY_RATE_LIMIT_PROBE_REQUIRED, state.probeRequired)
            .apply()
    }

    fun clearSearchHistory() {
        plainPrefs.edit().remove(KEY_SEARCH_HISTORY_JSON).apply()
    }

    /**
     * 全部 DoH 节点的 JSON 序列化串（支持增删改查与预设持久化）。
     * 格式：`[{"url":"https://...","name":"...","isCustom":true},...]`
     */
    override fun getDohServersJson(): String? = plainPrefs.getString(KEY_DOH_SERVERS_JSON, null)

    fun setDohServersJson(json: String?) {
        if (json == null) {
            plainPrefs.edit().remove(KEY_DOH_SERVERS_JSON).apply()
        } else {
            plainPrefs.edit().putString(KEY_DOH_SERVERS_JSON, json).apply()
        }
    }

    override fun isBackupDohPresetMigrated(): Boolean =
        plainPrefs.getBoolean(KEY_DOH_BACKUP_PRESET_MIGRATED_V1, false)

    override fun markBackupDohPresetMigrated() {
        plainPrefs.edit().putBoolean(KEY_DOH_BACKUP_PRESET_MIGRATED_V1, true).apply()
    }

    override fun saveMigratedDohServersJson(json: String) {
        setDohServersJson(json)
    }

    /**
     * 用户自定义节点的 JSON 序列化串（旧版兼容）。
     */
    override fun getDohCustomServersJson(): String? = plainPrefs.getString(KEY_DOH_CUSTOM_SERVERS_JSON, null)

    fun setDohCustomServersJson(json: String?) {
        if (json == null) {
            plainPrefs.edit().remove(KEY_DOH_CUSTOM_SERVERS_JSON).apply()
        } else {
            plainPrefs.edit().putString(KEY_DOH_CUSTOM_SERVERS_JSON, json).apply()
        }
    }

    companion object {
        const val AUTOMATIC_NETWORK_FEATURES_AVAILABLE = true
        private const val PREFS_NAME = "session_secure"
        private const val PREFS_PLAIN_NAME = "app_preferences"
        private const val KEY_CURRENT_USER_ID = "current_user_id"
        private const val FORUM_SESSION_COOKIE = "_forum_session"
        private const val KEY_COOKIES = "cookies"
        private const val KEY_COOKIE_OWNER = "cookie_owner_user_id"
        private const val KEY_SESSION_SWITCH_PENDING = "session_switch_pending"
        private const val KEY_SAVED_AT = "saved_at"
        private const val KEY_USER_AGENT = "user_agent"
        private const val KEY_HOME_FEED = "home_feed"
        private const val KEY_TOPIC_SORT_ORDER = "topic_sort_order"
        private const val KEY_TOPIC_SORT_ASCENDING = "topic_sort_ascending"
        private const val KEY_FLOATING_BALL_ENABLED = "floating_ball_enabled"
        private const val KEY_FLOATING_BALL_ACTIONS = "floating_ball_actions"
        private const val KEY_LAUNCHER_SHORTCUT_ACTIONS = "launcher_shortcut_actions"
        private const val KEY_LDC_REWARD_CREDENTIALS_PREFIX = "ldc_reward_credentials_"
        private const val KEY_LAUNCHER_SHORTCUT_SIGNATURE = "launcher_shortcut_signature"
        private const val KEY_FLOATING_BALL_X_RATIO = "floating_ball_x_ratio"
        private const val KEY_FLOATING_BALL_Y_RATIO = "floating_ball_y_ratio"
        private const val KEY_FLOATING_BALL_ON_RIGHT = "floating_ball_on_right"
        private const val KEY_FLOATING_BALL_IDLE_ALPHA = "floating_ball_idle_alpha"
        private const val KEY_SAVED_LOGIN = "saved_login"
        private const val KEY_LAST_SEEN_NOTIFICATION_ID = "last_seen_notification_id"
        private const val KEY_SAVED_PASSWORD = "saved_password"
        private const val KEY_REMEMBER_PASSWORD = "remember_password"
        private const val KEY_CATEGORY_ORDER = "category_custom_order"
        private const val KEY_CUSTOM_SECTION = "custom_section_json"
        private const val KEY_TOPIC_NOTIFICATION_LEVELS = "topic_notification_levels"
        private const val KEY_AUTO_REFRESH_INCOMING = "auto_refresh_incoming"
        private const val KEY_AUTO_REFRESH_INTERVAL = "auto_refresh_interval"
        private const val KEY_BG_NOTIFICATION = "bg_notification_enabled"
        private const val KEY_BG_NOTIFICATION_INTERVAL = "bg_notification_interval"
        private const val KEY_LAST_NON_OFF_INTERVAL = "last_non_off_notification_interval"
        private const val KEY_NOTIFICATION_SCOPE = "notification_scope"
        private const val KEY_KEEP_ALIVE_SERVICE = "keep_alive_service_enabled"
        private const val KEY_CUSTOM_REALTIME_SECONDS = "custom_realtime_seconds"
        private const val KEY_SEE_SIGNATURES_PREFIX = "see_signatures_user"
        private const val KEY_AUTO_PROMPTED_BATTERY_WHITELIST = "auto_prompted_battery_whitelist_v130"
        // 带版本后缀：旧版实验室「设为 99」会把 99 写进这里并被当成真实未读累加，
        // 换 key 让历史残留在升级后直接作废，无需用户手动归零。
        private const val KEY_TEST_SIM_UNREAD_COUNT = "test_sim_unread_count_v131"
        private const val KEY_LAST_BADGE_COUNT = "last_badge_count"
        private const val KEY_BADGE_TEST_HOLD_UNTIL = "badge_test_hold_until"
        private const val KEY_PENDING_TEST_REPLAY_TAG = "pending_test_replay_tag"
        private const val KEY_TEST_WAIT_SCREEN_ON = "test_wait_screen_on"
        private const val KEY_APP_IN_FOREGROUND = "app_in_foreground"
        private const val MAX_NOTIFICATION_LEVELS = 1000
        private const val MAX_CHALLENGED_CLEARANCES = 16
        private const val MAX_REVOKED_CLEARANCES = 32
        private const val KEY_REVOKED_CLEARANCES = "revoked_cf_clearance_hashes_v1"
        private const val KEY_PUBLIC_TURNSTILE_SITEKEY = "public_turnstile_sitekey_v1"
        private const val KEY_PUBLIC_TURNSTILE_SITEKEY_AT = "public_turnstile_sitekey_at_v1"
        private const val KEY_REJECTED_BUILTIN_SITEKEY = "rejected_builtin_turnstile_sitekey_v1"
        private const val REJECTED_TURNSTILE_SITEKEY_COOLDOWN_MS = 6 * 3_600_000L
        private const val KEY_CLEARANCE_ISSUED_HASH = "cf_clearance_issued_hash_v1"
        private const val KEY_CLEARANCE_ISSUED_AT = "cf_clearance_issued_at_v1"
        private const val PUBLIC_TURNSTILE_SITEKEY_TTL_MS = 24 * 3_600_000L
        private const val PUBLIC_TURNSTILE_SITEKEY_MAX_TTL_MS = 14 * 86_400_000L
        private const val FRESH_CLEARANCE_EDGE_GRACE_MS = 8_000L
        /** 覆盖高水位 1,400ms 错峰并发请求首次 403，全部合并缓冲；重放仍 403 由调用方 bypassFreshGrace 立即关闭窗口。 */
        private const val SAME_GEN_CONCURRENT_BURST_WINDOW_MS = 3_200L
        private val TURNSTILE_FATAL_CONFIG_ERROR_REGEX =
            Regex("(?<![0-9A-Za-z_])(110100|110110|110200|110420|400020|invalid_sitekey)(?![0-9A-Za-z_])", RegexOption.IGNORE_CASE)
        private val PUBLIC_TURNSTILE_SITEKEY_REGEX = Regex("^0x4[0-9A-Za-z_-]{12,72}$")
        private val publicTurnstileLock = Any()
        private val rejectedTurnstileSitekeys = mutableMapOf<String, Long>()
        private val builtinTurnstileSitekey: String? by lazy {
            runCatching { org.linuxdo.android.net.NativeTunnelCore.getPreclearanceKey().trim() }
                .getOrNull()
                ?.takeIf { PUBLIC_TURNSTILE_SITEKEY_REGEX.matches(it) }
        }
        private const val CHALLENGED_CLEARANCE_PAUSE_MS = 60_000L
        private const val MAX_REASONABLE_CF_CLEARANCE_TTL_MS = 7 * 86_400_000L
        private const val STICKY_CLEARANCE_ROTATION_WINDOW_MS = 5 * 60_000L

        // ── DoH 相关偏好 ──────────────────────────────────────────────────────────
        const val KEY_DOH_ENABLED = "doh_enabled"
        const val KEY_DOH_SERVER_URL = "doh_server_url"
        const val KEY_DOH_AUTO_FAILOVER = "doh_auto_failover"
        const val KEY_DOH_AUTO_OPTIMIZE = "doh_auto_optimize"
        const val KEY_DOH_SERVER_PINNED = "doh_server_pinned"
        const val KEY_DOH_SERVERS_JSON = "doh_servers_json"
        const val KEY_DOH_CUSTOM_SERVERS_JSON = "doh_custom_servers_json"
        const val KEY_DOH_FORCE_OVER_PROXY = "doh_force_over_proxy"
        const val KEY_DOH_FORCE_OVER_PROXY_DEFAULT_ON_V1 = "doh_force_over_proxy_default_on_v1"
        const val KEY_DOH_BACKUP_PRESET_MIGRATED_V1 = "doh_backup_preset_migrated_v1"
        const val KEY_FEED_GRAPHIC_MODE = "feed_graphic_mode"
        const val KEY_FEED_DISPLAY_MODE = "feed_display_mode"
        const val KEY_LIST_COVER_GUARD_MODE = "list_cover_guard_mode"
        private const val KEY_PENDING_INVITES_PREFIX = "pending_invites_cache"
        private const val KEY_NOTION_TOKEN = "notion_integration_token"
        private const val KEY_NOTION_DATABASE_ID = "notion_database_id"
        private const val KEY_EXPORT_HISTORY_JSON = "export_history_json"
        const val KEY_SKIN_PRESET = "skin_preset"
        const val KEY_SEARCH_HISTORY_JSON = "search_history_json"
        const val KEY_RATE_LIMITED_UNTIL = "rate_limited_until_wall_ms"
        private const val KEY_RATE_LIMIT_STATE_VERSION = "rate_limit_state_version"
        private const val KEY_RATE_LIMIT_SERVER_UNTIL = "rate_limit_server_until_wall_ms"
        private const val KEY_CHALLENGE_CIRCUIT_UNTIL = "challenge_circuit_until_wall_ms"
        private const val KEY_CHALLENGE_MANUAL_PROBE_AT = "challenge_manual_probe_at_wall_ms"
        private const val KEY_RATE_LIMIT_CF_CHALLENGE = "rate_limit_cf_challenge"
        private const val KEY_RATE_LIMIT_PROBE_REQUIRED = "rate_limit_probe_required"
        private const val KEY_CSRF_TOKEN_PREFIX = "saved_csrf_token"
        private const val KEY_CDN_URL = "site_cdn_url"
        private const val KEY_S3_CDN_URL = "site_s3_cdn_url"
        private const val KEY_S3_BASE_URL = "site_s3_base_url"

        internal val SUBSITE_AUTH_COOKIE_HOSTS = mapOf(
            "auth.session-token" to "connect.linux.do",
            "linux_do_credit_session_id" to "credit.linux.do",
            "linux_do_cdk_session_id" to "cdk.linux.do",
        )

        internal fun isSubsiteOnlyCookie(name: String): Boolean =
            SUBSITE_AUTH_COOKIE_HOSTS.keys.any { it.equals(name, ignoreCase = true) }

        internal fun filterSubsiteCookies(host: String, rawHeader: String): String {
            if (rawHeader.isBlank()) return rawHeader
            return rawHeader.split(';')
                .map { it.trim() }
                .filter { part ->
                    if (part.isEmpty()) return@filter false
                    val name = part.substringBefore('=').trim()
                    val ownerHost = SUBSITE_AUTH_COOKIE_HOSTS.entries
                        .firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
                    ownerHost == null || ownerHost.equals(host, ignoreCase = true)
                }
                .joinToString("; ")
        }

        fun parseCookieHeader(raw: String?): Map<String, String> =
            raw.orEmpty().split(";").mapNotNull { part ->
                val index = part.indexOf('=')
                if (index <= 0) null else part.substring(0, index).trim() to part.substring(index + 1).trim()
            }.toMap()

        /** 支持用户直接粘贴 32 位 ID、带连字符 UUID 或完整 Notion Database 链接。 */
        fun extractNotionDatabaseId(rawInput: String): String {
            val trimmed = rawInput.trim()
            if (trimmed.isEmpty()) return ""
            val uuidRegex = Regex("""([0-9a-fA-F]{8})-?([0-9a-fA-F]{4})-?([0-9a-fA-F]{4})-?([0-9a-fA-F]{4})-?([0-9a-fA-F]{12})""")
            val noQuery = trimmed.substringBefore('?').substringBefore('#')
            val match = uuidRegex.findAll(noQuery).lastOrNull() ?: uuidRegex.findAll(trimmed).lastOrNull()
            return match?.let { "${it.groupValues[1]}-${it.groupValues[2]}-${it.groupValues[3]}-${it.groupValues[4]}-${it.groupValues[5]}".lowercase() }
                ?: trimmed
        }

        fun toCookieHeader(cookies: Map<String, String>): String =
            cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }

        fun authTokenHash(token: String?): String = if (token.isNullOrBlank()) "" else
            java.security.MessageDigest.getInstance("SHA-256").digest(token.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }

        private fun createPrefs(context: Context): SharedPreferences =
            SafeEncryptedPrefs.open(context, PREFS_NAME)

        private suspend fun setWebCookie(manager: CookieManager, value: String, url: String = Config.BASE_URL): Boolean =
            withTimeout(3_000L) {
                suspendCancellableCoroutine { continuation ->
                    manager.setCookie(url, value) { accepted ->
                        if (continuation.isActive) continuation.resume(accepted)
                    }
                }
            }

        /**
         * 零网络检测指定子站是否已在 WebView CookieJar 中持有非空独立会话 Cookie。
         */
        fun hasSubsiteAuthCookie(host: String): Boolean {
            val cleanHost = host.trim().lowercase().trimEnd('.')
            val cookieNames = SUBSITE_AUTH_COOKIE_HOSTS
                .filterValues { it.equals(cleanHost, ignoreCase = true) }
                .keys
            if (cookieNames.isEmpty()) return false
            val requestUrl = if (cleanHost == "connect.linux.do") "https://$cleanHost/oauth2/authorize"
                else "https://$cleanHost/api/v1/oauth/user-info"
            val manager = runCatching { CookieManager.getInstance() }.getOrNull() ?: return false
            return listOf("https://$cleanHost", requestUrl).any { url ->
                val rawHeader = runCatching { manager.getCookie(url) }.getOrNull().orEmpty()
                if (rawHeader.isBlank()) false
                else {
                    val parsed = parseCookieHeader(rawHeader)
                    cookieNames.any { name ->
                        parsed.entries.any { it.key.equals(name, ignoreCase = true) && it.value.isNotBlank() }
                    }
                }
            }
        }
    }
}

enum class AutoRefreshInterval(val code: Int, val label: String, val seconds: Long) {
    OFF(0, "关闭", 0L),
    SEC_20(7, "20 秒", 20L),
    SEC_30(1, "30 秒", 30L),
    MIN_1(2, "1 分钟", 60L),
    MIN_2(3, "2 分钟", 120L),
    MIN_5(4, "5 分钟", 300L),
    MIN_10(5, "10 分钟", 600L),
    MIN_15(6, "15 分钟", 900L);

    fun nextDelayMs(): Long = if (this == SEC_20) kotlin.random.Random.nextLong(18_000L, 25_001L) else seconds * 1_000L

    companion object {
        fun fromCode(code: Int): AutoRefreshInterval = entries.firstOrNull { it.code == code } ?: OFF
    }
}

enum class NotificationPollInterval(val code: Int, val label: String, val seconds: Long) {
    OFF(0, "关闭", 0L),
    REALTIME(1, "实时", 15L),
    MIN_1(2, "1 分钟", 60L),
    MIN_2(3, "2 分钟", 120L),
    MIN_5(4, "5 分钟", 300L),
    MIN_10(5, "10 分钟", 600L),
    MIN_15(6, "15 分钟", 900L);

    fun getDisplayLabel(store: SessionStore?): String = when (this) {
        REALTIME -> if (store != null) "实时 (${store.getCustomRealtimeSeconds()}秒)" else "实时"
        else -> label
    }

    fun getEffectiveSeconds(store: SessionStore?): Long = when (this) {
        REALTIME -> (store?.getCustomRealtimeSeconds() ?: seconds.toInt()).toLong()
        else -> seconds
    }

    companion object {
        fun fromCode(code: Int): NotificationPollInterval = entries.firstOrNull { it.code == code } ?: OFF
    }
}

enum class NotificationScope(val code: Int, val label: String, val description: String) {
    INTERACTION_ONLY(0, "仅回复与互动类通知", "仅推送与您直接相关的回复、@提及、引用、私信与简评"),
    ALL(1, "全部通知", "包含关注发帖、话题动态、点赞与全部社区消息");

    /**
     * 该作用域是否接收此类型通知。
     *
     * 推送下发、桌面角标与铃铛计数共用这一个判定 —— 三者各算一套口径,
     * 就会出现「后台弹了通知、前台一打开就把角标刷成 0」。
     */
    fun includes(notificationType: Int): Boolean = when (this) {
        ALL -> true
        INTERACTION_ONLY -> notificationType in INTERACTION_TYPES
    }

    companion object {
        /**
         * 严格与我直接相关的回复与互动类型：
         * 1:提及, 2:回复, 3:引用, 4:编辑, 6:私信, 7:邀请私信, 15:群组提及, 16:群私信, 29:聊天提及, 30:聊天消息, 33:聊天引用, 43:简评。
         * 注意：9 为 posted (关注话题中他人回帖/发帖)，14 为插件杂项，35 为问答公区评论，均属于全站/话题动态，绝非个人互动。
         */
        private val INTERACTION_TYPES = setOf(1, 2, 3, 4, 6, 7, 15, 16, 29, 30, 33, 43)

        fun fromCode(code: Int): NotificationScope = entries.firstOrNull { it.code == code } ?: INTERACTION_ONLY
    }
}

