package org.linuxdo.android

object Config {
    const val BASE_URL = "https://linux.do"
    const val HOST = "linux.do"

    /** 两次请求之间的最小间隔,避免触发站方风控。 */
    const val MIN_REQUEST_INTERVAL_MS = 1_000L

    /**
     * 成组请求内部的最小间隔。
     * 只用于条数封顶的短突发 —— 通知分类扫描最多 5 轮、账号资料固定 2 个请求 ——
     * 所以峰值请求数是有上限的,不会变成持续高频。常规请求仍走 MIN_REQUEST_INTERVAL_MS。
     */
    const val BURST_REQUEST_INTERVAL_MS = 300L

    /** 「我的」各分区的缓存有效期,到期才在前台重新拉取。 */
    const val PROFILE_CACHE_TTL_MS = 3 * 60 * 1_000L

    /** 升级进度（Connect）缓存有效期（6小时），避免频繁爬取 connect.linux.do */
    const val TRUST_REPORT_CACHE_TTL_MS = 6 * 60 * 60 * 1_000L

    /** 等级积分（LDC Credit）缓存有效期（6小时），静默更新 */
    const val LDC_USER_INFO_CACHE_TTL_MS = 6 * 60 * 60 * 1_000L

    /** 社区分（CDK score）缓存有效期（6小时）。分数由 CDK 服务端按徽章定时结算，变化很慢。 */
    const val CDK_SCORE_CACHE_TTL_MS = 6 * 60 * 60 * 1_000L

    /** 升级进度与积分的手动刷新统计时间窗口（30分钟） */
    const val CONNECT_MANUAL_REFRESH_WINDOW_MS = 30 * 60 * 1_000L

    /** 30分钟内最大允许手动刷新次数（超出后限流提醒） */
    const val CONNECT_MANUAL_REFRESH_MAX_COUNT = 5

    /** 静默更新遭遇风控/错误时的熔断退避时长（30分钟内不再静默重试） */
    const val CONNECT_SILENT_REFRESH_BACKOFF_MS = 30 * 60 * 1_000L

    /**
     * 后台静默预热升级进度与积分的等待时长。冷启动时首次预热不早于进程启动后 2 分钟：
     * 首屏列表、头像、未读、CSRF 都挤在开头，此时再打 connect / credit 极易被 CF 质询。
     * 账号切换等后续触发至少再等这么久。
     */
    const val CONNECT_IDLE_WARMUP_DELAY_MS = 30_000L
    const val CONNECT_FIRST_WARMUP_AFTER_START_MS = 2 * 60 * 1_000L

    /** 本地还没有升级进度 / 积分缓存时，进程启动后多久内不允许手动拉取（交给后台首轮预热） */
    const val CONNECT_FIRST_FETCH_LOCK_MS = 10 * 60 * 1_000L

    const val UNREAD_POLL_INTERVAL_MS = 20_000L

    /** TCP/TLS 建连超时。连不上服务器时要尽快报错,而不是让用户干等。 */
    const val CONNECT_TIMEOUT_MS = 10_000L

    /**
     * 登录链路的单次请求总超时(含 DNS)。
     * connectTimeout 只覆盖建连,DNS 解析卡住时不生效,所以登录另外加这层硬上限。
     */
    const val LOGIN_CALL_TIMEOUT_MS = 20_000L

    /** 隐藏 WebView 静默通过 Cloudflare 挑战的最长等待时间。 */
    const val CHALLENGE_TIMEOUT_MS = 30_000L

    /** WebView fetch() 的单次请求超时。 */
    const val FETCH_TIMEOUT_MS = 30_000L

    /** 验收③使用的自动刷新间隔。 */
    const val AUTO_REFRESH_INTERVAL_MS = 10 * 60 * 1_000L

    /**
     * 开启「同步阅读进度与统计」后,在话题里停留多久才算一次有效阅读并静默上报。
     */
    const val READ_REPORT_THRESHOLD_MS = 3_500L

    /** 在话题内驻留阅读期间，周期性上报阅读时长的间隔（Discourse time_read 要求两次上报间隔 < 100s 才能累计）。 */
    const val READ_REPORT_HEARTBEAT_MS = 35_000L

    /** 离开话题时,停留时长比上次上报多出这么久才值得补报一次。 */
    const val READ_REPORT_TOP_UP_MS = 10_000L

    /** Discourse 登录后下发的认证 Cookie 名。 */
    const val SESSION_COOKIE = "_t"
    const val CF_CLEARANCE_COOKIE = "cf_clearance"

    /** 站点静态资源与图片 CDN 域名（默认对齐线上 CDN，首页 #data-discourse-setup 动态提取后覆盖并持久化）。 */
    const val DEFAULT_CDN_URL = "https://cdn.ldstatic.com"
    const val DEFAULT_S3_CDN_URL = "https://cdn3.ldstatic.com"
    @Volatile var cdnUrl: String? = DEFAULT_CDN_URL
    @Volatile var s3CdnUrl: String? = DEFAULT_S3_CDN_URL
    @Volatile var s3BaseUrl: String? = null

    fun updateCdnConfig(cdn: String?, s3Cdn: String?, s3Base: String?) {
        cdn?.trim()?.trimEnd('/')?.takeIf { it.startsWith("https://", ignoreCase = true) }?.let { cdnUrl = it }
        s3Cdn?.trim()?.trimEnd('/')?.takeIf { it.startsWith("https://", ignoreCase = true) }?.let { s3CdnUrl = it }
        s3Base?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() }?.let { s3BaseUrl = it }
    }

    fun isStaticCdnPath(path: String): Boolean {
        val p = if (path.startsWith("/")) path else "/$path"
        if (p.startsWith("/uploads/short-url/")) return false
        return p.startsWith("/user_avatar/") ||
            p.startsWith("/letter_avatar") ||
            p.startsWith("/images/") ||
            p.startsWith("/svg-sprite/") ||
            p.startsWith("/uploads/default/") ||
            p.startsWith("/stylesheets/")
    }

    /**
     * 对齐 Fluxdo UrlHelper.resolveUrlWithCdn：将相对静态资源、头像、表情与 S3 上传路径
     * 自动改写为站点配置的 CDN / S3 CDN 地址，避免静默消耗主站源站限流预算。
     */
    fun resolveUrlWithCdn(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return trimmed
        val normalized = if (trimmed.startsWith("//")) "https:$trimmed" else trimmed
        val s3Base = s3BaseUrl
        val s3Cdn = s3CdnUrl
        if (!s3Base.isNullOrBlank() && !s3Cdn.isNullOrBlank()) {
            val fullS3Base = when {
                s3Base.startsWith("//") -> "https:$s3Base"
                s3Base.startsWith("http", ignoreCase = true) -> s3Base
                else -> "https://$s3Base"
            }
            if (normalized.startsWith(fullS3Base, ignoreCase = true)) {
                return s3Cdn + normalized.substring(fullS3Base.length)
            }
        }
        val activeCdn = cdnUrl
        if (normalized.startsWith("/")) {
            val base = if (!activeCdn.isNullOrBlank() && isStaticCdnPath(normalized)) activeCdn else BASE_URL
            return base + normalized
        }
        if (!activeCdn.isNullOrBlank() && normalized.startsWith(BASE_URL, ignoreCase = true)) {
            val rel = normalized.substring(BASE_URL.length)
            if (rel.startsWith("/") && isStaticCdnPath(rel)) {
                return activeCdn + rel
            }
        }
        return normalized
    }

    /** 应用版本检查与升级（CF CDN -> OCI-2 直连 -> OCI-1 热备 -> jsDelivr -> GitHub 上游）。 */
    val UPDATE_VERSION_JSON_URLS = listOf(
        "https://dl.mkx.cc.cd/version.json",
        "https://dl-us.mkx.cc.cd:8443/version.json",
        "https://dl-us1.mkx.cc.cd:8443/version.json",
        "https://fastly.jsdelivr.net/gh/xuemk/linuxdo-android@master/version.json",
        "https://raw.githubusercontent.com/xuemk/linuxdo-android/master/version.json",
        "https://api.github.com/repos/xuemk/linuxdo-android/contents/version.json",
    )
    const val UPDATE_RELEASES_API_URL = "https://api.github.com/repos/xuemk/linuxdo-android/releases/latest"
    const val UPDATE_RELEASES_PAGE_URL = "https://github.com/xuemk/linuxdo-android/releases/latest"

    private const val MIRROR_CDN_BASE = "https://dl.mkx.cc.cd"
    private const val MIRROR_DIRECT_PRIMARY = "https://dl-us.mkx.cc.cd:8443"
    private const val MIRROR_DIRECT_STANDBY = "https://dl-us1.mkx.cc.cd:8443"
    private const val GITHUB_DOWNLOAD_PREFIX = "https://github.com/xuemk/linuxdo-android/releases/download/"

    /**
     * 从任意 APK 地址生成有序的 4 级容灾下载列表：
     * CF CDN -> OCI-2 直连 -> OCI-1 热备 -> GitHub 原链。
     */
    fun resolveApkDownloadCandidates(apkUrl: String): List<String> {
        val trimmed = apkUrl.trim()
        if (trimmed.isEmpty()) return emptyList()
        val relRaw = when {
            trimmed.startsWith(GITHUB_DOWNLOAD_PREFIX, ignoreCase = true) ->
                trimmed.substring(GITHUB_DOWNLOAD_PREFIX.length)
            trimmed.startsWith("$MIRROR_CDN_BASE/releases/", ignoreCase = true) ->
                trimmed.substring("$MIRROR_CDN_BASE/releases/".length)
            trimmed.startsWith("$MIRROR_DIRECT_PRIMARY/releases/", ignoreCase = true) ->
                trimmed.substring("$MIRROR_DIRECT_PRIMARY/releases/".length)
            trimmed.startsWith("$MIRROR_DIRECT_STANDBY/releases/", ignoreCase = true) ->
                trimmed.substring("$MIRROR_DIRECT_STANDBY/releases/".length)
            else -> return listOf(trimmed)
        }
        val rel = relRaw.substringBefore("?").substringBefore("#").trimStart('/')
        if (rel.isEmpty()) return listOf(trimmed)
        return listOf(
            "$MIRROR_CDN_BASE/releases/$rel",
            "$MIRROR_DIRECT_PRIMARY/releases/$rel",
            "$MIRROR_DIRECT_STANDBY/releases/$rel",
            "$GITHUB_DOWNLOAD_PREFIX$rel",
        ).distinct()
    }

    /**
     * 远端 version.json 尚未推送到仓库时的本地兜底清单（与根目录 version.json 保持一致，便于本地预演测试）。
     *
     * `apkSha256` 为可选字段：填了就在应用内下载完成后校验，不匹配拒绝安装；
     * 留空或省略则跳过校验，不阻塞发版流程。
     */
    const val FALLBACK_VERSION_MANIFEST_JSON = """
        {
          "versionCode": 21,
          "versionName": "1.6.3",
          "forceUpdate": false,
          "minVersionCode": 1,
          "title": "LINUX DO Android v1.6.3 正式版更新说明",
          "changelog": [
            "1、合并社区佬友多项 PR 贡献（#12 #13 #14）：支持帖子 @用户 直达原生主页、个人简介表情渲染与展开，修复导航页点击穿透",
            "2、阅读与页面交互升级：新增图片与文字磨玻璃遮罩（点击查看）、适配 Discourse 新版 POST /srv/pv 浏览统计、修复最小化回前台新帖自动感知失效",
            "3、更新容灾与直连稳定增强：应用内更新支持 CDN 与主备直连节点多级自动回退加速，新增备灾 DoH 并联动内置浏览器同步切线",
            "4、会话风控与微应用修复：实现 _t 凭据双端同步防掉登录、修复新安装徽章无法加载与 cdk 授权误中断，修复专属邮箱重登与微应用保存图片"
          ],
          "apkUrl": "https://dl.mkx.cc.cd/releases/v1.6.3/linuxdo-1.6.3-release.apk?sha=bba071bf",
          "apkSha256": "bba071bfad3f26b5ebeb4add03da6229b59bf848a2d6e61c1fc45d9d33ec474a"
        }
    """
}
