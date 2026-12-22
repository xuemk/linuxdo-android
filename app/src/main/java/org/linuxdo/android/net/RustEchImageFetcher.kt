package org.linuxdo.android.net

import android.net.Uri
import android.os.SystemClock
import android.webkit.MimeTypeMap
import coil.ImageLoader
import coil.decode.DataSource
import coil.decode.ImageSource
import coil.disk.DiskCache
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.fetch.SourceResult
import coil.request.Options
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Path.Companion.toOkioPath
import org.json.JSONArray
import org.json.JSONObject
import org.linuxdo.android.Config
import org.linuxdo.android.data.Diagnostics
import org.linuxdo.android.data.SessionStore
import org.linuxdo.android.net.anycast.AnycastPool
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong

internal data class RustFetchResult(
    val ok: Boolean,
    val statusCode: Int,
    val finalUrl: String,
    val contentType: String?,
    val contentLength: Long,
    val bytesWritten: Long,
    val etag: String?,
    val contentDisposition: String?,
    val cfMitigated: String?,
    val retryAfter: String?,
    val usedIp: String?,
    val failedIps: List<String>,
    val protocol: String?,
    val echSource: String?,
    val errorStage: String?,
    val errorCode: String?,
    val errorDetail: String?,
) {
    companion object {
        fun fromJson(raw: String, fallbackUrl: String): RustFetchResult {
            val obj = runCatching { JSONObject(raw) }.getOrNull()
                ?: return RustFetchResult(
                    ok = false,
                    statusCode = 0,
                    finalUrl = fallbackUrl,
                    contentType = null,
                    contentLength = -1L,
                    bytesWritten = 0L,
                    etag = null,
                    contentDisposition = null,
                    cfMitigated = null,
                    retryAfter = null,
                    usedIp = null,
                    failedIps = emptyList(),
                    protocol = null,
                    echSource = null,
                    errorStage = "init",
                    errorCode = "invalid_native_response",
                    errorDetail = "Native fetch returned unreadable JSON",
                )
            fun optNullableString(key: String): String? =
                if (obj.isNull(key)) null else obj.optString(key).takeIf { it.isNotBlank() }

            val failedArr = obj.optJSONArray("failed_ips")
            val failedList = if (failedArr != null) {
                buildList(failedArr.length()) {
                    for (i in 0 until failedArr.length()) {
                        failedArr.optString(i).takeIf { it.isNotBlank() }?.let(::add)
                    }
                }
            } else {
                emptyList()
            }
            return RustFetchResult(
                ok = obj.optBoolean("ok", false),
                statusCode = obj.optInt("status_code", 0),
                finalUrl = obj.optString("final_url").ifBlank { fallbackUrl },
                contentType = optNullableString("content_type"),
                contentLength = obj.optLong("content_length", -1L),
                bytesWritten = obj.optLong("bytes_written", 0L),
                etag = optNullableString("etag"),
                contentDisposition = optNullableString("content_disposition"),
                cfMitigated = optNullableString("cf_mitigated"),
                retryAfter = optNullableString("retry_after"),
                usedIp = optNullableString("used_ip"),
                failedIps = failedList,
                protocol = optNullableString("protocol"),
                echSource = optNullableString("ech_source"),
                errorStage = optNullableString("error_stage"),
                errorCode = optNullableString("error_code"),
                errorDetail = optNullableString("error_detail"),
            )
        }
    }
}

/**
 * 进程内 Rust 异步流式落盘调度器（方案 C）：
 * 复用 `tokio + hyper + tokio-rustls + ECH` 直接写盘，绕开阻塞 JNI SSLSocket 的 EINTR 与单 IP 锁死问题。
 */
internal object RustEchDownloader {
    private val nextTokenId = AtomicLong(1L)

    fun allocateTokenId(): Long = nextTokenId.incrementAndGet()

    fun isManagedSiteOrCdnHost(host: String): Boolean {
        val h = host.trimEnd('.').lowercase()
        return h == Config.HOST ||
            h.endsWith(".${Config.HOST}") ||
            h == "ldstatic.com" ||
            h.endsWith(".ldstatic.com")
    }

    suspend fun fetchToFile(
        url: String,
        tempFile: File,
        coordinator: DohFailoverCoordinator,
        anycastPool: AnycastPool,
        sessionStore: SessionStore,
        userAgent: String,
        isExplicitViewer: Boolean = false,
        isAttachment: Boolean = false,
        extraHeaders: Map<String, String> = emptyMap(),
        cancelTokenId: Long = allocateTokenId(),
        onProgress: ((downloadedBytes: Long, totalBytes: Long) -> Unit)? = null,
    ): RustFetchResult {
        val epoch = coordinator.currentEpoch.get()
        val profileHandle = epoch.transport?.profileHandle ?: 0L
        if (profileHandle <= 0L) {
            return RustFetchResult(
                ok = false,
                statusCode = 0,
                finalUrl = url,
                contentType = null,
                contentLength = -1L,
                bytesWritten = 0L,
                etag = null,
                contentDisposition = null,
                cfMitigated = null,
                retryAfter = null,
                usedIp = null,
                failedIps = emptyList(),
                protocol = null,
                echSource = null,
                errorStage = "init",
                errorCode = "transport_unavailable",
                errorDetail = "Native DoH profile not active",
            )
        }

        val httpUrl = url.toHttpUrlOrNull()
        val host = httpUrl?.host?.lowercase().orEmpty()
        val isCdn = isCdnHost(host)

        val outboundHeaders = linkedMapOf<String, String>()
        outboundHeaders["User-Agent"] = userAgent
        val referer = when (host) {
            "credit.linux.do" -> "https://credit.linux.do/home"
            "cdk.linux.do" -> "https://cdk.linux.do/dashboard"
            else -> "${Config.BASE_URL}/"
        }
        outboundHeaders["Referer"] = referer
        for ((k, v) in extraHeaders) {
            if (!k.equals(SiteImageGateInterceptor.EXPLICIT_IMAGE_HEADER, ignoreCase = true) &&
                !k.equals("Cookie", ignoreCase = true) &&
                !k.equals("User-Agent", ignoreCase = true)
            ) {
                outboundHeaders[k] = v
            }
        }
        if (httpUrl != null && httpUrl.isHttps && !isCdn &&
            (host == Config.HOST || host.endsWith(".${Config.HOST}"))
        ) {
            val isPublicIcon = !isAttachment && isPublicStaticIconUrl(httpUrl)
            val cookieHeader = resolveSiteImageCookieHeader(
                url = httpUrl,
                store = sessionStore,
                isPublicStaticIcon = isPublicIcon,
            )
            if (cookieHeader.isNotBlank()) {
                outboundHeaders["Cookie"] = cookieHeader
            }
        }

        val candidateIps = if (host.isNotBlank() && isManagedSiteOrCdnHost(host)) {
            anycastPool.orderedForHost(host).take(6)
        } else {
            emptyList()
        }
        val cdnCandidateIps = anycastPool.orderedForHost("cdn3.ldstatic.com").take(6)

        val headersJson = JSONObject()
        outboundHeaders.forEach { (k, v) -> headersJson.put(k, v) }
        val requestJson = JSONObject().apply {
            put("url", url)
            put("headers", headersJson)
            put("candidate_ips", JSONArray(candidateIps))
            put("cdn_candidate_ips", JSONArray(cdnCandidateIps))
            put("is_cdn", isCdn)
            put("connect_timeout_ms", if (isExplicitViewer || isAttachment) 10_000L else 7_000L)
            put(
                "read_timeout_ms",
                when {
                    isAttachment -> 60_000L
                    isExplicitViewer -> 45_000L
                    else -> 20_000L
                },
            )
            put(
                "total_timeout_ms",
                when {
                    isAttachment -> 180_000L
                    isExplicitViewer -> 90_000L
                    else -> 35_000L
                },
            )
            put("max_redirects", 5)
            put("max_ip_attempts", if (isExplicitViewer || isAttachment) 4 else 3)
        }.toString()

        val progressBridge = onProgress?.let { cb ->
            NativeFetchProgressListener { done, total -> cb(done, total) }
        }

        val result = withContext(Dispatchers.IO) {
            val cancelHandle = currentCoroutineContext().job.invokeOnCompletion { cause ->
                if (cause != null) {
                    NativeDoh.cancelFetch(cancelTokenId)
                }
            }
            try {
                val raw = NativeDoh.fetchToFile(
                    profileId = profileHandle,
                    requestJson = requestJson,
                    tempFilePath = tempFile.absolutePath,
                    cancelTokenId = cancelTokenId,
                    progress = progressBridge,
                )
                RustFetchResult.fromJson(raw, url)
            } finally {
                cancelHandle.dispose()
            }
        }

        if (result.errorCode == "vpn_bypass_denied") {
            DohTransport.onVpnBypassDenied?.invoke()
        }

        val finalHost = result.finalUrl.toHttpUrlOrNull()?.host?.lowercase() ?: host
        val finalIsCdn = isCdnHost(finalHost) || isCdn
        result.failedIps.forEach { ip ->
            if (finalIsCdn) {
                anycastPool.reportCdnFailure(ip)
            } else {
                anycastPool.reportFailure(ip)
            }
        }
        result.usedIp?.let { ip ->
            if (result.ok && finalIsCdn) {
                anycastPool.reportCdnSuccess(ip)
            }
        }

        if (!result.ok && result.statusCode > 0 && finalHost == Config.HOST) {
            SiteImageGateInterceptor.recordExternalFailureSignal(
                status = result.statusCode,
                cfMitigated = result.cfMitigated,
                retryAfter = result.retryAfter,
                path = result.finalUrl.toHttpUrlOrNull()?.encodedPath ?: "/",
            )
        }

        return result
    }
}

/**
 * Coil 自定义高速图片 Fetcher（方案 C）：
 * - 先查 Coil DiskCache，命中零 JNI 零网络开销；
 * - 未命中时走进程内 Rust 异步 ECH 流式落盘并原子写入 DiskCache（支持列表滚出协程秒级中断）；
 * - 若无 Cookie 的 `*.ldstatic.com` CDN 资源在 Rust 多 IP 轮询后仍因传输失败受阻，自动兜底系统 TLS 客户端一次。
 */
internal class RustEchImageFetcher(
    private val url: String,
    private val options: Options,
    private val imageLoader: ImageLoader,
    private val coordinator: DohFailoverCoordinator,
    private val anycastPool: AnycastPool,
    private val sessionStore: SessionStore,
    private val userAgentProvider: () -> String,
    private val systemFallbackClientProvider: () -> OkHttpClient,
    private val diagnostics: Diagnostics,
) : Fetcher {

    @OptIn(coil.annotation.ExperimentalCoilApi::class)
    override suspend fun fetch(): FetchResult {
        val diskCache = imageLoader.diskCache
        val diskCacheKey = options.diskCacheKey ?: url

        if (diskCache != null && options.diskCachePolicy.readEnabled) {
            val snapshot = runCatching { diskCache.openSnapshot(diskCacheKey) }.getOrNull()
            if (snapshot != null) {
                return SourceResult(
                    source = ImageSource(
                        file = snapshot.data,
                        fileSystem = diskCache.fileSystem,
                        diskCacheKey = diskCacheKey,
                        closeable = snapshot,
                    ),
                    mimeType = inferMimeType(url, null),
                    dataSource = DataSource.DISK,
                )
            }
        }

        if (!options.networkCachePolicy.readEnabled) {
            throw IOException("已禁用网络加载且本地无缓存")
        }

        val httpUrl = url.toHttpUrlOrNull()
            ?: throw IOException("无效图片地址")
        val host = httpUrl.host.lowercase()
        val isCdn = isCdnHost(host)
        val isExplicitViewer = options.headers[SiteImageGateInterceptor.EXPLICIT_IMAGE_HEADER] == "1"
        val progressListener = options.parameters.value<NativeFetchProgressListener>(PROGRESS_CALLBACK_PARAM)

        if (!isCdn) {
            SiteImageGateInterceptor.checkBeforeExternalFetch(httpUrl, sessionStore, isExplicitViewer)
        }

        val extraHeaders = linkedMapOf<String, String>()
        for (i in 0 until options.headers.size) {
            val name = options.headers.name(i)
            val value = options.headers.value(i)
            if (!name.equals(SiteImageGateInterceptor.EXPLICIT_IMAGE_HEADER, ignoreCase = true)) {
                extraHeaders[name] = value
            }
        }

        val tokenId = RustEchDownloader.allocateTokenId()
        val tmpDir = File(options.context.cacheDir, "rust_img_tmp").apply { mkdirs() }
        val tempFile = File(tmpDir, "coil_${tokenId}.tmp")
        var keepTempForCaller = false

        try {
            val rustResult = RustEchDownloader.fetchToFile(
                url = url,
                tempFile = tempFile,
                coordinator = coordinator,
                anycastPool = anycastPool,
                sessionStore = sessionStore,
                userAgent = userAgentProvider(),
                isExplicitViewer = isExplicitViewer,
                isAttachment = false,
                extraHeaders = extraHeaders,
                cancelTokenId = tokenId,
                onProgress = progressListener?.let { listener -> { done, total -> listener.onProgress(done, total) } },
            )

            var finalContentType = rustResult.contentType
            if (!rustResult.ok) {
                if (rustResult.errorCode == "cancelled") {
                    throw CancellationException("图片加载已取消")
                }
                if (rustResult.statusCode > 0) {
                    throw RustImageHttpException(rustResult.statusCode, "HTTP ${rustResult.statusCode}")
                }
                val canSystemFallback = isCdnHost(host) || isCdnHost(rustResult.finalUrl.toHttpUrlOrNull()?.host.orEmpty())
                if (canSystemFallback) {
                    if (isExplicitViewer) {
                        diagnostics.log(
                            "Rust ECH 看大图未完成(${rustResult.errorStage}/${rustResult.errorCode}, " +
                                "failed=${rustResult.failedIps.joinToString(",")})，切换系统通道兜底: $url",
                        )
                    }
                    finalContentType = fetchViaSystemClient(
                        targetUrl = if (rustResult.finalUrl.startsWith("https://", ignoreCase = true) &&
                            isCdnHost(rustResult.finalUrl.toHttpUrlOrNull()?.host.orEmpty())
                        ) {
                            rustResult.finalUrl
                        } else {
                            url
                        },
                        tempFile = tempFile,
                        progressListener = progressListener,
                    )
                } else {
                    throw IOException(
                        "RustFetch(${rustResult.errorStage}/${rustResult.errorCode}): " +
                            (rustResult.errorDetail ?: "connection_failed"),
                    )
                }
            }

            if (!tempFile.isFile || tempFile.length() <= 0L) {
                throw IOException("图片下载为空")
            }
            val writtenBytes = tempFile.length()
            if (writtenBytes > 0L) {
                val reportedTotal = if (rustResult.ok && rustResult.contentLength > 0L) {
                    maxOf(rustResult.contentLength, writtenBytes)
                } else {
                    writtenBytes
                }
                progressListener?.onProgress(writtenBytes, reportedTotal)
            }

            val mime = inferMimeType(rustResult.finalUrl, finalContentType)
            if (diskCache != null && options.diskCachePolicy.writeEnabled) {
                val snapshot = commitToDiskCache(diskCache, diskCacheKey, tempFile)
                if (snapshot != null) {
                    return SourceResult(
                        source = ImageSource(
                            file = snapshot.data,
                            fileSystem = diskCache.fileSystem,
                            diskCacheKey = diskCacheKey,
                            closeable = snapshot,
                        ),
                        mimeType = mime,
                        dataSource = DataSource.NETWORK,
                    )
                }
            }

            keepTempForCaller = true
            return SourceResult(
                source = ImageSource(
                    file = tempFile.toOkioPath(),
                    fileSystem = okio.FileSystem.SYSTEM,
                    diskCacheKey = null,
                    closeable = Closeable { tempFile.delete() },
                ),
                mimeType = mime,
                dataSource = DataSource.NETWORK,
            )
        } finally {
            if (!keepTempForCaller && tempFile.exists()) {
                tempFile.delete()
            }
        }
    }

    private suspend fun fetchViaSystemClient(
        targetUrl: String,
        tempFile: File,
        progressListener: NativeFetchProgressListener? = null,
    ): String? =
        withContext(Dispatchers.IO) {
            val req = Request.Builder()
                .url(targetUrl)
                .header("User-Agent", userAgentProvider())
                .header("Referer", "${Config.BASE_URL}/")
                .build()
            val call = systemFallbackClientProvider().newCall(req)
            val cancelReg = currentCoroutineContext().job.invokeOnCompletion {
                call.cancel()
            }
            try {
                call.execute().use { resp ->
                    if (!resp.isSuccessful) {
                        throw RustImageHttpException(resp.code, "HTTP ${resp.code}")
                    }
                    val body = resp.body ?: throw IOException("系统通道响应体为空")
                    val expected = body.contentLength()
                    progressListener?.onProgress(0L, expected)
                    var copied = 0L
                    var lastReportedBytes = 0L
                    var lastReportedMs = SystemClock.elapsedRealtime()
                    val buf = ByteArray(32 * 1024)
                    tempFile.outputStream().use { out ->
                        body.byteStream().use { input ->
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val n = input.read(buf)
                                if (n < 0) break
                                if (n == 0) continue
                                out.write(buf, 0, n)
                                copied += n
                                if (progressListener != null) {
                                    val now = SystemClock.elapsedRealtime()
                                    if (now - lastReportedMs >= 80L || copied - lastReportedBytes >= 64L * 1024L) {
                                        progressListener.onProgress(copied, expected)
                                        lastReportedBytes = copied
                                        lastReportedMs = now
                                    }
                                }
                            }
                        }
                        out.flush()
                    }
                    if (expected > 0L && copied < expected) {
                        throw IOException("系统通道响应不完整($copied/$expected)")
                    }
                    progressListener?.onProgress(copied, if (expected > 0L) expected else copied)
                    resp.header("Content-Type")
                }
            } finally {
                cancelReg.dispose()
            }
        }

    @OptIn(coil.annotation.ExperimentalCoilApi::class)
    private suspend fun commitToDiskCache(
        diskCache: DiskCache,
        diskCacheKey: String,
        sourceFile: File,
    ): DiskCache.Snapshot? = withContext(Dispatchers.IO) {
        val editor = runCatching { diskCache.openEditor(diskCacheKey) }.getOrNull() ?: return@withContext null
        try {
            sourceFile.inputStream().use { input ->
                editor.data.toFile().outputStream().use { output ->
                    input.copyTo(output, bufferSize = 32 * 1024)
                }
            }
            editor.commitAndOpenSnapshot()
        } catch (err: Throwable) {
            runCatching { editor.abort() }
            if (err is CancellationException) throw err
            null
        }
    }

    private fun inferMimeType(targetUrl: String, headerContentType: String?): String? {
        val cleanHeader = headerContentType
            ?.substringBefore(';')
            ?.trim()
            ?.lowercase()
            ?.takeIf { it.startsWith("image/") && it != "image/*" }
        if (cleanHeader != null) return cleanHeader
        val cleanUrl = targetUrl.substringBefore('?').substringBefore('#')
        val ext = cleanUrl.substringAfterLast('/', "").substringAfterLast('.', "").lowercase()
        if (ext.isBlank()) return null
        return when (ext) {
            "avif" -> "image/avif"
            "heic" -> "image/heic"
            "heif" -> "image/heif"
            "webp" -> "image/webp"
            "svg" -> "image/svg+xml"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
        }
    }

    companion object {
        const val PROGRESS_CALLBACK_PARAM = "linuxdo_fetch_progress"
    }

    class Factory(
        private val coordinator: DohFailoverCoordinator,
        private val anycastPool: AnycastPool,
        private val sessionStore: SessionStore,
        private val userAgentProvider: () -> String,
        private val systemFallbackClientProvider: () -> OkHttpClient,
        private val diagnostics: Diagnostics,
    ) : Fetcher.Factory<Uri> {
        override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
            val scheme = data.scheme?.lowercase() ?: return null
            if (scheme != "http" && scheme != "https") return null
            val host = data.host?.trimEnd('.')?.lowercase() ?: return null
            if (!RustEchDownloader.isManagedSiteOrCdnHost(host)) return null
            if (coordinator.currentEpoch.get().transport == null) return null
            return RustEchImageFetcher(
                url = data.toString(),
                options = options,
                imageLoader = imageLoader,
                coordinator = coordinator,
                anycastPool = anycastPool,
                sessionStore = sessionStore,
                userAgentProvider = userAgentProvider,
                systemFallbackClientProvider = systemFallbackClientProvider,
                diagnostics = diagnostics,
            )
        }
    }
}
