package org.linuxdo.android.net

import android.net.Uri

/**
 * 跨设备扫码 / 口令登录载荷（对齐 FluxDO v2 协议，可互相识别）：
 * `linuxdo://qr-login?v=2&k=<User API Key>&o=<一次性口令>&u=<用户名>&exp=0`
 *
 * 只携带服务端临时签发的 User API Key 与 10 分钟有效的一次性 OTP，绝不包含 `_t`、`_forum_session` 或密码；
 * 待登录端兑换 OTP 后立即吊销该 Key（用完即焚），已登录端据此判断对方已完成登录。
 */
data class QrLoginPayload(
    val version: Int,
    val apiKey: String,
    val otp: String,
    val username: String,
) {
    fun encode(): String = Uri.Builder()
        .scheme(SCHEME)
        .authority(HOST)
        .appendQueryParameter("v", version.toString())
        .appendQueryParameter("k", apiKey)
        .appendQueryParameter("o", otp)
        .appendQueryParameter("u", username)
        .appendQueryParameter("exp", "0")
        .build()
        .toString()

    companion object {
        const val SCHEME = "linuxdo"
        private const val FLUXDO_SCHEME = "fluxdo"
        const val HOST = "qr-login"
        const val CURRENT_VERSION = 2

        /** 已登录端在 /u/{username}.json 的 user_api_keys 里靠这个名字识别自己签发的分享 Key。 */
        const val APPLICATION_NAME = "LinuxDo Android QR Login"

        private val embeddedLink = Regex("(?i)\\b(?:$SCHEME|$FLUXDO_SCHEME)://+$HOST[^\\s\"'<>]*")
        private val otpFormat = Regex("^[0-9a-fA-F]{16,128}$")
        private val apiKeyFormat = Regex("^[0-9a-zA-Z_-]{16,256}$")

        /** 允许整段聊天文本粘贴：先从中提取链接，再校验字段；任何不合法内容都返回 null，不抛异常。 */
        fun parse(raw: String): QrLoginPayload? {
            val link = embeddedLink.find(raw.trim())?.value ?: return null
            val uri = runCatching { Uri.parse(link) }.getOrNull() ?: return null
            val scheme = uri.scheme?.lowercase()
            if (scheme != SCHEME && scheme != FLUXDO_SCHEME) return null
            // 兼容 linuxdo://qr-login?... 与 linuxdo:///qr-login?...
            val target = uri.host?.takeIf { it.isNotEmpty() } ?: uri.pathSegments.firstOrNull()
            if (!target.equals(HOST, ignoreCase = true)) return null
            val version = uri.getQueryParameter("v")?.trim()?.toIntOrNull() ?: return null
            val apiKey = uri.getQueryParameter("k")?.trim().orEmpty()
            val otp = uri.getQueryParameter("o")?.trim().orEmpty()
            val exp = uri.getQueryParameter("exp")?.trim()?.ifEmpty { "0" } ?: "0"
            val expMs = exp.toLongOrNull() ?: return null
            if (!apiKeyFormat.matches(apiKey) || !otpFormat.matches(otp)) return null
            // 旧版协议可能带软过期时间；当前版本恒为 0。
            if (expMs > 0L && System.currentTimeMillis() > expMs) return null
            return QrLoginPayload(
                version = version,
                apiKey = apiKey,
                otp = otp.lowercase(),
                username = uri.getQueryParameter("u")?.trim().orEmpty(),
            )
        }
    }
}
