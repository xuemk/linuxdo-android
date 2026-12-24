package org.linuxdo.android.net.anycast

import android.net.Network
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.linuxdo.android.net.NativeTunnelCore
import org.linuxdo.android.net.TunnelConfig
import java.net.Inet4Address
import java.net.InetAddress
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * 池中单个节点的健康状态。
 *
 * [latencyMs] 为 [AnycastNode.UNPROBED] 表示尚未探测过 —— 这类节点不计入健康，但仍可在冷启动
 * 尚未完成首轮探测时作为兜底被取用。
 */
data class AnycastNode(
    val ip: String,
    val latencyMs: Long = UNPROBED,
    val consecutiveFailures: Int = 0,
) {
    val isProbed: Boolean get() = latencyMs != UNPROBED

    /**
     * 是否已尝试过探测（无论成功或失败）。
     *
     * 探测失败不会抹掉已测得的 [latencyMs]（只累加失败计数），因此单看 [isProbed] 无法区分
     * 「从未尝试」与「尝试过但失败」—— 必须结合失败计数判断，否则死节点会被当作新鲜种子反复取用。
     */
    val hasBeenTried: Boolean get() = isProbed || consecutiveFailures > 0

    /**
     * 成功测得过延迟、且连续失败次数未达 [FAILURE_TOLERANCE]，才算健康。
     *
     * 容忍少量连续失败是实测得出的必要设计：同一节点（104.26.0.1）在宿主机串行探测中 0.64s 正常
     * 握手，却在设备端的并发探测中失败一次。若一次失败即下线，会持续误杀仅是抖动的好节点。
     */
    val isHealthy: Boolean get() = isProbed && consecutiveFailures < FAILURE_TOLERANCE

    companion object {
        const val UNPROBED: Long = -1L

        /** 连续失败达到该次数才判定不健康。1 次失败多为瞬时抖动，不足以定罪。 */
        const val FAILURE_TOLERANCE = 2
    }
}

/**
 * Cloudflare Anycast 节点池，对应 design §2.4 容灾天梯的 L1 / L2 / L4。
 *
 * - **L1 内置常青种子池**：硬编码泛播段 IP（[DEFAULT_SEEDS]），零依赖，断网也能读，冷启动即可用；
 * - **L2 健康淘汰**：以完整 TLS 握手成功与耗时为判据，见 [AnycastProbe] 的说明；
 * - **L4 普通 DNS 借壳**：预置 IP 全部失效时，用系统 DNS 解析未被封锁的通用 CF 域名取 A 记录。
 *
 * L3（业务通道捎带 / OTA 热更新）留待远程托管位置确定后经 [merge] 接入。
 *
 * **全池不健康时 [best] 返回 null**，由上层可用性编排器据此降级到 DoH 通道；池内部不做静默兜底，
 * 以免把故障掩盖成「看起来还能用」。
 *
 * 本类线程安全：读路径走不加锁的不可变快照，写路径在 [lock] 内整体替换快照。
 */
class AnycastPool(
    seeds: List<String> = DEFAULT_SEEDS,
    private val targetHost: String = TunnelConfig.DEFAULT_TARGET_HOST,
) {

    private val lock = Any()

    @Volatile
    private var nodes: Map<String, AnycastNode> = seeds.associateWith { AnycastNode(ip = it) }

    @Volatile
    private var stickyWinner: String? = null

    /** 当前活跃 DoH 节点解析并经回源校验的优选边缘 IPv4，优先于默认种子以便与 GeckoView 落点一致。 */
    @Volatile
    private var dohAlignedServerId: String? = null

    @Volatile
    private var dohAlignedIps: List<String> = emptyList()

    /** CDN（cdn.ldstatic.com / cdn3.ldstatic.com）专用 DoH 对齐 IP，避免与主站节点不通用时污染图片。 */
    @Volatile
    private var dohCdnAlignedIps: List<String> = emptyList()

    /** CDN 节点近期失败软降级截止时间（ms）：避免单个异常 CDN IP 持续卡死图片下载，过期自动恢复。 */
    private val cdnDemotedUntilMs = ConcurrentHashMap<String, Long>()

    /** 已确认非 linux.do Zone 的不良 IP，进程期内不再入选与合并。 */
    private val invalidZoneIps: MutableSet<String> = Collections.newSetFromMap(ConcurrentHashMap())

    /** 已通过 `/cdn-cgi/trace` 验证 `h=linux.do` 的 IP 缓存。 */
    private val verifiedZoneIps: MutableSet<String> = Collections.newSetFromMap(ConcurrentHashMap())

    private val originCheckScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val originCheckInFlight = AtomicBoolean(false)
    private val lastOriginCheckAtMs = AtomicLong(0L)

    /** 开启 VPN 物理网卡绕过时注入，确保节点探测和借壳解析走物理网络而非代理通道。 */
    @Volatile
    var boundNetworkProvider: (() -> Network?)? = null

    @Volatile
    var onBypassDenied: (() -> Unit)? = null

    /** 当前池快照，按优先级排序（已剔除回源验证失败的不良 IP）。 */
    fun snapshot(): List<AnycastNode> = nodes.values
        .filter { it.ip !in invalidZoneIps }
        .sortedWith(PRIORITY)

    /**
     * 按优先级排序的可用 IP 列表（对齐 cfluxdo 1.1.0 的单一赢家与出口 IP 粘性策略）。
     *
     * 当 DoH 对齐优选层非空时，优先排列经回源验证的 DoH 优选 IP，再排列内置常青种子兜底，
     * 使 OkHttp、Coil 图片与 GeckoView 尽量收敛到同一 CF 边缘 POP；否则退回纯常青池顺序。
     */
    fun ordered(): List<String> {
        val all = snapshot().map { it.ip }
        val alignedSet = dohAlignedIps.toSet()
        val prioritized = if (alignedSet.isNotEmpty()) {
            val (aligned, fallback) = all.partition { it in alignedSet }
            aligned + fallback
        } else {
            all
        }
        val currentWinner = winner() ?: return prioritized
        return listOf(currentWinner) + prioritized.filterNot { it == currentWinner }
    }

    /** 针对具体域名给出有序候选 IP：静态 CDN 域优先走其 DoH 对齐列表，且同域复用当前主赢家，近期失败节点自动后置。 */
    fun orderedForHost(hostname: String): List<String> {
        val host = hostname.trimEnd('.').lowercase()
        val isCdn = host == "ldstatic.com" || host.endsWith(".ldstatic.com")
        val mainOrdered = ordered()
        if (!isCdn) return mainOrdered
        val cdnAligned = dohCdnAlignedIps
        val combined = if (cdnAligned.isEmpty()) {
            mainOrdered
        } else {
            val currentWinner = winner()
            val prioritizedCdn = if (currentWinner != null && currentWinner in cdnAligned) {
                listOf(currentWinner) + cdnAligned.filterNot { it == currentWinner }
            } else {
                cdnAligned
            }
            (prioritizedCdn + mainOrdered).distinct()
        }
        val now = System.currentTimeMillis()
        val (active, demoted) = combined.partition { (cdnDemotedUntilMs[it] ?: 0L) <= now }
        return active + demoted
    }

    /** 同步当前活跃 DoH 节点的已校验边缘 IP，使直连/代理/图片统一到一致边缘。 */
    fun updateDohAlignedIps(serverId: String, mainIps: List<String>, cdnIps: List<String>) {
        val cleanMain = mainIps.asSequence()
            .map { it.trim() }
            .filter { isUsablePublicIpv4(it) && it !in invalidZoneIps }
            .distinct()
            .toList()
        val cleanCdn = cdnIps.asSequence()
            .map { it.trim() }
            .filter { isUsablePublicIpv4(it) && it !in invalidZoneIps }
            .distinct()
            .toList()
        synchronized(lock) {
            val additions = cleanMain.filter { it !in nodes }
            if (additions.isNotEmpty()) {
                nodes = nodes + additions.associateWith { AnycastNode(ip = it) }
            }
            val serverChanged = dohAlignedServerId != serverId
            dohAlignedServerId = serverId
            dohAlignedIps = cleanMain
            dohCdnAlignedIps = cleanCdn
            val current = stickyWinner
            if (serverChanged || (current != null && cleanMain.isNotEmpty() && current !in cleanMain)) {
                stickyWinner = null
            }
        }
        winner()?.let { elected ->
            runCatching { NativeTunnelCore.setProxyUpstreamIp(elected) }
        }
    }

    /** 清空 DoH 边缘对齐层（例如关闭 DoH 或让渡系统代理时），恢复默认内置常青种子池。 */
    fun clearDohAlignedIps() {
        clearDohAlignedLocked(onlyIfServerDiffersFrom = null)
    }

    /** 仅当之前绑定的是另一 DoH 节点时立即清掉旧对齐 IP，防止切节点瞬间跨洲错位，同时保留同节点网络切换的平滑复用。 */
    fun clearDohAlignedIpsIfServerDiffers(serverId: String): Boolean =
        clearDohAlignedLocked(onlyIfServerDiffersFrom = serverId)

    private fun clearDohAlignedLocked(onlyIfServerDiffersFrom: String?): Boolean {
        val evergreenIps = (DEFAULT_SEEDS + FALLBACK_SEEDS).toSet()
        val cleared = synchronized(lock) {
            if (onlyIfServerDiffersFrom != null &&
                (dohAlignedServerId == null || dohAlignedServerId == onlyIfServerDiffersFrom)
            ) {
                return false
            }
            val alignedSet = dohAlignedIps.toSet()
            dohAlignedServerId = null
            dohAlignedIps = emptyList()
            dohCdnAlignedIps = emptyList()
            nodes = nodes.filterKeys { it in evergreenIps || it !in alignedSet }
            val current = stickyWinner
            if (current != null && current !in evergreenIps) {
                stickyWinner = null
            }
            true
        }
        if (cleared) {
            winner()?.let { elected ->
                runCatching { NativeTunnelCore.setProxyUpstreamIp(elected) }
            }
        }
        return cleared
    }

    /** 查询指定候选集合中已测速且健康的最快 IP 与延迟（未测速或不可达返回 null）。 */
    fun bestLatencyAmong(ips: Collection<String>): Pair<String, Long>? = synchronized(lock) {
        ips.asSequence()
            .distinct()
            .mapNotNull { ip ->
                val node = nodes[ip] ?: return@mapNotNull null
                if (node.isHealthy && node.latencyMs >= 0L) ip to node.latencyMs else null
            }
            .minByOrNull { it.second }
    }

    fun isUsingDohAlignedWinner(): Boolean {
        val aligned = dohAlignedIps
        if (aligned.isEmpty()) return false
        val current = winner() ?: return false
        return current in aligned
    }

    fun currentWinnerLatencyMs(): Long? {
        val current = winner() ?: return null
        return nodes[current]?.latencyMs?.takeIf { it >= 0L }
    }

    /**
     * 获取当前粘性赢家节点（Sticky Winner）。
     * 若已绑定的赢家仍然健康且未被更高优先级的 DoH 对齐集取代，保持不变；否则从 [best] 重选。
     */
    fun winner(): String? {
        val current = stickyWinner
        val aligned = dohAlignedIps
        if (current != null && nodes[current]?.isHealthy == true) {
            if (aligned.isEmpty() || current in aligned) {
                return current
            }
            // 若 DoH 对齐集合中已有健康节点，优先切过去保证与 GeckoView 一致
            val hasHealthyAligned = aligned.any { ip -> ip !in invalidZoneIps && nodes[ip]?.isHealthy == true }
            if (!hasHealthyAligned) return current
        }
        val elected = best()
        stickyWinner = elected
        if (elected != null) {
            runCatching { NativeTunnelCore.setProxyUpstreamIp(elected) }
        }
        return elected
    }

    /**
     * 解除旧网络环境下的粘性赢家绑定（不累加失败计数），下次请求时重新从健康池选优。
     */
    fun clearStickyWinner() = synchronized(lock) {
        stickyWinner = null
    }

    /**
     * 业务主动触发优选节点轮换（用于遇到 Cloudflare 403 质询或盾时避开被特定风控标记的 IP）。
     */
    fun rotateWinner(): String? = synchronized(lock) {
        val current = stickyWinner
        if (current != null) {
            val node = nodes[current]
            if (node != null) {
                nodes = nodes + (current to node.copy(consecutiveFailures = node.consecutiveFailures + 1))
            }
        }
        stickyWinner = null
        val newWinner = winner()
        if (newWinner != null) {
            runCatching { NativeTunnelCore.setProxyUpstreamIp(newWinner) }
        }
        newWinner
    }

    /** 是否已有至少一个经过真实探测且健康的节点（防止冷启动盲选未测速死节点）。 */
    fun hasHealthyProbedNode(): Boolean = synchronized(lock) {
        nodes.values.any { it.isHealthy }
    }

    /** 当前最优节点；若启用了 DoH 对齐集则先从对齐节点择优，否则或全灭时退回内置常青池。 */
    fun best(): String? {
        val alignedSet = dohAlignedIps.toSet()
        val sorted = snapshot()
        if (alignedSet.isNotEmpty()) {
            val alignedSorted = sorted.filter { it.ip in alignedSet }
            alignedSorted.firstOrNull { it.isHealthy }?.let { return it.ip }
            alignedSorted.firstOrNull { !it.hasBeenTried }?.let { return it.ip }
        }
        // snapshot 已按 PRIORITY 排序，首个健康节点即最优
        sorted.firstOrNull { it.isHealthy }?.let { return it.ip }
        // 首轮探测尚未完成时，按种子优先级取第一个从未尝试过的节点兜底；
        // 全部尝试过且均失败则返回 null，不做静默兜底（见类注释）。
        return sorted.firstOrNull { !it.hasBeenTried }?.ip
    }

    /**
     * 主池是否已耗尽：所有节点都尝试过且无一健康。
     *
     * 上层编排器据此决定下一步 —— 先 [merge] 入 [FALLBACK_SEEDS] 或 [borrowViaSystemDns] 的结果
     * 再试一轮，仍不行才降级到 DoH 通道。
     */
    fun isExhausted(): Boolean {
        val all = nodes.values
        return all.isNotEmpty() && all.none { it.isHealthy } && all.all { it.hasBeenTried }
    }

    /** 仅对指定候选 IP 并发做 TLS 握手测速，常用于 DoH 优选对齐节点测延并重选最快赢家。 */
    suspend fun refreshIps(targetIps: Collection<String>, reselectStickyWinner: Boolean = false): List<AnycastNode> {
        val targets = targetIps.map { it.trim() }.filter { it.isNotBlank() && it !in invalidZoneIps }.distinct()
        if (targets.isEmpty()) return snapshot()
        synchronized(lock) {
            val additions = targets.filter { it !in nodes }
            if (additions.isNotEmpty()) {
                nodes = nodes + additions.associateWith { AnycastNode(ip = it) }
            }
        }
        val gate = Semaphore(PROBE_CONCURRENCY)
        val boundNetwork = boundNetworkProvider?.invoke()
        val bypassCallback = onBypassDenied
        coroutineScope {
            targets.map { ip ->
                async(Dispatchers.IO) {
                    val result = gate.withPermit {
                        AnycastProbe.probe(ip, network = boundNetwork, onBypassDenied = bypassCallback)
                    }
                    synchronized(lock) {
                        val current = nodes[result.ip] ?: return@synchronized
                        val updatedNode = if (result.ok) {
                            current.copy(latencyMs = result.elapsedMs, consecutiveFailures = 0)
                        } else {
                            current.copy(consecutiveFailures = current.consecutiveFailures + 1)
                        }
                        nodes = nodes + (result.ip to updatedNode)
                    }
                    result
                }
            }.awaitAll()
        }
        if (reselectStickyWinner) {
            synchronized(lock) { stickyWinner = null }
            winner()?.let { elected ->
                runCatching { NativeTunnelCore.setProxyUpstreamIp(elected) }
            }
        }
        return snapshot()
    }

    /**
     * 并发对全池发起健康探测并就地更新状态，返回更新后的快照。
     *
     * 并发度限制为 [PROBE_CONCURRENCY] 而非全量并发：实测全量并发会严重污染延迟测量 —— 同一节点
     * （104.18.0.1）宿主机串行测得 0.68s，设备端 15 路并发下测得 5606ms，相差 8 倍。带宽竞争使
     * 延迟数字失去可比性，而选优恰恰依赖延迟排序。
     */
    suspend fun refresh(): List<AnycastNode> {
        val targets = nodes.keys.toList()
        val gate = Semaphore(PROBE_CONCURRENCY)
        val boundNetwork = boundNetworkProvider?.invoke()
        val bypassCallback = onBypassDenied
        coroutineScope {
            targets.map { ip ->
                async(Dispatchers.IO) {
                    val result = gate.withPermit {
                        AnycastProbe.probe(ip, network = boundNetwork, onBypassDenied = bypassCallback)
                    }
                    synchronized(lock) {
                        val current = nodes[result.ip] ?: return@synchronized
                        val updatedNode = if (result.ok) {
                            current.copy(latencyMs = result.elapsedMs, consecutiveFailures = 0)
                        } else {
                            // 保留历史延迟：失败可能只是抖动，等连续失败达阈值再判死（见 isHealthy）
                            current.copy(consecutiveFailures = current.consecutiveFailures + 1)
                        }
                        nodes = nodes + (result.ip to updatedNode)
                    }
                    result
                }
            }.awaitAll()
        }
        return snapshot()
    }

    /**
     * 业务侧真实失败回馈。
     *
     * 比定时探测灵敏得多：节点可能在两次探测之间被掐断，等下一轮探测才发现会白白损失多次请求。
     */
    fun reportFailure(ip: String) = synchronized(lock) {
        val current = nodes[ip] ?: return
        if (ip == stickyWinner) {
            stickyWinner = null
        }
        // 同 refresh：保留历史延迟，靠连续失败计数定罪，避免单次抖动误杀
        nodes = nodes + (ip to current.copy(consecutiveFailures = current.consecutiveFailures + 1))
    }

    /** 业务侧成功回馈，用于把此前被误判的节点放回健康集合。 */
    fun reportSuccess(ip: String, latencyMs: Long) = synchronized(lock) {
        val current = nodes[ip] ?: return
        nodes = nodes + (ip to current.copy(
            latencyMs = latencyMs.coerceAtLeast(0),
            consecutiveFailures = 0,
        ))
    }

    /** CDN 大图/资源在某 IP 下载失败时短暂软降级并记录主池失败，促使下次自动优先选用其他边缘 IP。 */
    fun reportCdnFailure(ip: String) {
        cdnDemotedUntilMs[ip] = System.currentTimeMillis() + 120_000L
        reportFailure(ip)
    }

    /** CDN IP 下载成功后解除软降级。 */
    fun reportCdnSuccess(ip: String) {
        cdnDemotedUntilMs.remove(ip)
    }

    /** 合并新节点（L3 的 OTA 列表、L4 的借壳结果）。已存在的节点保留其既有健康状态，已证实无效的 IP 不再合并。 */
    fun merge(ips: List<String>) = synchronized(lock) {
        val additions = ips.filter { it.isNotBlank() && it !in invalidZoneIps && it !in nodes }
        if (additions.isEmpty()) return
        nodes = nodes + additions.associateWith { AnycastNode(ip = it) }
    }

    /**
     * L4 紧急再生：用系统 DNS 解析通用 CF 域名，借其 A 记录作为 Anycast 节点。
     *
     * 对不在内置种子池中的未知新 IP，单点执行 1 次无 Cookie `/cdn-cgi/trace` 校验 `h=linux.do`，
     * 淘汰不可回源节点，兼顾准确性与零日常风控。
     */
    suspend fun borrowViaSystemDns(): List<String> = withContext(Dispatchers.IO) {
        val hosts = listOf(targetHost, "www.$targetHost")
        val boundNetwork = boundNetworkProvider?.invoke()
        val bypassCallback = onBypassDenied
        val candidates = hosts.asSequence()
            .flatMap { host ->
                runCatching {
                    val resolved = boundNetwork?.getAllByName(host) ?: InetAddress.getAllByName(host)
                    resolved.asSequence()
                }.getOrElse { emptySequence() }
            }
            .filterIsInstance<Inet4Address>()
            .mapNotNull { it.hostAddress }
            .filter { isUsablePublicIpv4(it) && it !in invalidZoneIps }
            .distinct()
            .take(3)
            .toList()
        candidates.filter { ip ->
            if (ip in DEFAULT_SEEDS || ip in FALLBACK_SEEDS || ip in verifiedZoneIps) {
                true
            } else {
                val valid = AnycastProbe.verifyZoneOrigin(
                    ip = ip,
                    targetHost = targetHost,
                    network = boundNetwork,
                    onBypassDenied = bypassCallback,
                )
                if (valid) verifiedZoneIps.add(ip) else invalidZoneIps.add(ip)
                valid
            }
        }
    }

    /** 当业务遭遇疑似非目标 Zone 回源错误码时，按需异步单点校验当前赢家；异常立即拉黑并轮换。 */
    fun checkWinnerOriginAsync() {
        val targetIp = winner() ?: return
        if (targetIp in verifiedZoneIps && lastOriginCheckAtMs.get() > 0L) return
        val now = System.currentTimeMillis()
        val prev = lastOriginCheckAtMs.get()
        if (now - prev < 60_000L) return
        if (!originCheckInFlight.compareAndSet(false, true)) return
        lastOriginCheckAtMs.set(now)
        originCheckScope.launch {
            try {
                val boundNetwork = boundNetworkProvider?.invoke()
                val valid = AnycastProbe.verifyZoneOrigin(
                    ip = targetIp,
                    targetHost = targetHost,
                    network = boundNetwork,
                    onBypassDenied = onBypassDenied,
                )
                if (valid) {
                    verifiedZoneIps.add(targetIp)
                } else {
                    invalidZoneIps.add(targetIp)
                    synchronized(lock) {
                        nodes = nodes - targetIp
                        if (stickyWinner == targetIp) stickyWinner = null
                    }
                    rotateWinner()
                }
            } finally {
                originCheckInFlight.set(false)
            }
        }
    }

    companion object {
        /**
         * L1 常青种子池：由 libtunnel_core.so 内存混淆安全解密加载，防静态脱壳提取。
         */
        val DEFAULT_SEEDS: List<String> = runCatching { NativeTunnelCore.getSeeds() }
            .getOrElse { emptyList() }

        /**
         * 通用 CF 泛播入口：由 libtunnel_core.so 内存混淆安全解密加载。
         */
        val FALLBACK_SEEDS: List<String> = runCatching { NativeTunnelCore.getFallbackSeeds() }
            .getOrElse { emptyList() }

        /**
         * 健康优先，同为健康时先比失败计数（抖动过的靠后）再比延迟；
         * 从未尝试的次之；确认失败的排最后（失败次数多的更靠后）。
         */
        private val PRIORITY = Comparator<AnycastNode> { left, right ->
            val leftRank = rankOf(left)
            val rightRank = rankOf(right)
            when {
                leftRank != rightRank -> leftRank.compareTo(rightRank)
                leftRank == 0 -> compareValuesBy(left, right, { it.consecutiveFailures }, { it.latencyMs })
                leftRank == 2 -> left.consecutiveFailures.compareTo(right.consecutiveFailures)
                else -> 0
            }
        }

        private fun rankOf(node: AnycastNode): Int = when {
            node.isHealthy -> 0
            !node.hasBeenTried -> 1
            else -> 2
        }

        /**
         * 探测并发度。不做全量并发 —— 见 [refresh] 的说明：带宽竞争会让延迟测量失去可比性。
         */
        private const val PROBE_CONCURRENCY = 4

        /**
         * 排除回环、私有、链路本地、组播以及 `198.18.0.0/15`。
         */
        internal fun isUsablePublicIpv4(ip: String): Boolean {
            val parts = ip.split('.')
            if (parts.size != 4) return false
            val octets = parts.map { it.toIntOrNull() ?: return false }
            if (octets.any { it !in 0..255 }) return false
            val (first, second) = octets
            return when {
                first == 0 || first == 127 -> false
                first == 10 -> false
                first == 172 && second in 16..31 -> false
                first == 192 && second == 168 -> false
                first == 169 && second == 254 -> false
                first == 198 && second in 18..19 -> false
                first >= 224 -> false
                else -> true
            }
        }
    }
}
