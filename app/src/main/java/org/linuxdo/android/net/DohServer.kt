package org.linuxdo.android.net

/**
 * 单个 DoH 服务器的描述符。
 *
 * @param url        RFC 8484 标准 DoH 端点，必须以 https:// 开头
 * @param name       在 UI 中展示的名称
 * @param bootstrapIps DoH 服务器自身域名的预置 IP，用于在 DNS 不可用时直接建立 TLS 连接，
 *                   彻底避免「先有鸡还是先有蛋」的启动死锁。
 * @param isCustom   true 表示用户手动添加的自定义节点，false 表示内置预设节点
 */
data class DohServer(
    val url: String,
    val name: String,
    val bootstrapIps: List<String> = emptyList(),
    val isCustom: Boolean = false,
) {
    /**
     * 唯一标识，以 URL 为主键（不含尾部斜杠）。
     * 持久化存储与故障惩罚 Map 均以此为 key。
     */
    val id: String get() = url.trimEnd('/')

    override fun equals(other: Any?): Boolean = other is DohServer && id == other.id
    override fun hashCode(): Int = id.hashCode()
}

/**
 * 内置预置节点池。
 *
 * 设计原则：
 * 1. L 站专属优选优先（一摩尔氚节点，内置 CF 国内三网优选 IP，延迟最低）
 * 2. 国内公共 DNS 备用（阿里 / 腾讯，不需要翻墙）
 * 3. Cloudflare 兜底（国际标准，在网络环境较好时可用）
 *
 * 顺序即默认选择优先级。
 */
object DohPresets {
    /** 始皇DoH：官方专享优选节点 (oaifree) */
    val SHIHUANG_DOH = DohServer(
        url = "https://neo.ddd.oaifree.com/query-dns",
        name = "始皇DoH（官方优选）",
        // 默认不写死引导 IP，走动态系统解析，避免 CDN IP 漂移后失效
        bootstrapIps = emptyList(),
    )

    /** L 站专属社区优选 DoH（一摩尔氚社区节点） */
    val LINUXDO_EDGE = DohServer(
        url = "https://edge.1molchuan.top/linuxdo",
        name = "L站专属（一摩尔氚优选）",
        // 默认不写死引导 IP，走动态系统解析，避免边缘反代 IP 漂移后失效
        bootstrapIps = emptyList(),
    )

    /** 自建备灾 DoH（圣何塞核心 + CF 优选 IPv4 边缘引导） */
    val SELF_BUILT_BACKUP_DOH = DohServer(
        url = "https://ld.mkx.ccwu.cc/ldo-dns",
        name = "自建备灾",
        // 仅填实测对免费域 ld.mkx.ccwu.cc 返回 200 的通用边缘 IPv4，跳过死 IPv6 2s 罚时与 DNS 污染
        bootstrapIps = listOf("172.64.146.66", "172.67.169.112", "172.64.149.44"),
    )

    /**
     * 全部内置预置节点，按优先级排列：一摩尔氚优先；自建备灾虽慢但稳定，排第二；始皇放最后，
     * 实测部分网络下它把挑战页与 Turnstile 解析到不同地址段，会让验证页点选后反复重新挑战。
     * 定时优选与故障切换都按这个顺序挑选。
     */
    val ALL: List<DohServer> = listOf(LINUXDO_EDGE, SELF_BUILT_BACKUP_DOH, SHIHUANG_DOH)

    /** 默认启用的节点（首选） */
    val DEFAULT: DohServer = LINUXDO_EDGE
}
