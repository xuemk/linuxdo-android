package org.linuxdo.android.data

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Process
import android.os.SystemClock
import androidx.annotation.RequiresApi
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class DiagnosticsStats(
    val lastPath: String = "-",
    val lastStatus: Int? = null,
    val silentRevalidations: Int = 0,
    val interactiveRequired: Int = 0,
)

/**
 * 诊断记录:内存里保留最近若干行并追加写入文件,
 * 这样验收③(24 小时)期间进程被杀后仍能回看历史。
 *
 * 磁盘按 diagnostics.log(活跃) + diagnostics.prev.log(上一周期) 双文件轮转，
 * 每个文件上限 2 MB，合计保留约 4 MB 历史轨迹；轮转只做一次 rename，不在写日志时整文件重写。
 */
class Diagnostics(private val logFile: File) {
    private val timeFormat = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)
    private val lock = Any()
    private val recentEvents = LinkedHashMap<String, Pair<String, Long>>()

    private val _lines = MutableStateFlow(loadTail())
    val lines: StateFlow<List<String>> = _lines.asStateFlow()

    private val _stats = MutableStateFlow(DiagnosticsStats())
    val stats: StateFlow<DiagnosticsStats> = _stats.asStateFlow()

    val previousLogFile: File get() = File(logFile.parentFile, logFile.nameWithoutExtension + ".prev.log")

    fun log(message: String) {
        val line = synchronized(lock) {
            val formatted = "${timeFormat.format(Date())} $message"
            runCatching {
                logFile.parentFile?.mkdirs()
                logFile.appendText(formatted + "\n", Charsets.UTF_8)
                if (logFile.length() > MAX_FILE_BYTES) rotateFile()
            }
            formatted
        }
        _lines.update { (it + line).takeLast(MAX_MEMORY_LINES) }
    }

    fun readLatestLines(limit: Int = MAX_MEMORY_LINES): List<String> = synchronized(lock) {
        val safeLimit = limit.coerceAtLeast(0)
        if (safeLimit == 0) return@synchronized emptyList()
        runCatching {
            val current = readTailLines(logFile, safeLimit)
            if (current.size >= safeLimit) current
            else readTailLines(previousLogFile, safeLimit - current.size) + current
        }.getOrDefault(emptyList()).ifEmpty {
            _lines.value.takeLast(safeLimit)
        }
    }

    fun clear() {
        synchronized(lock) {
            recentEvents.clear()
            runCatching {
                if (logFile.exists()) {
                    logFile.writeText("", Charsets.UTF_8)
                }
                if (previousLogFile.exists()) previousLogFile.delete()
            }
        }
        _lines.value = emptyList()
        _stats.update { DiagnosticsStats() }
    }

    /** 相同后台状态每分钟最多记录一次，状态变化和手动检查立即记录。 */
    fun logThrottled(key: String, message: String, force: Boolean = false) {
        val shouldLog = synchronized(lock) {
            val now = SystemClock.elapsedRealtime()
            val previous = recentEvents[key]
            if (!force && previous != null && previous.first == message && now - previous.second < 60_000L) {
                false
            } else {
                recentEvents[key] = message to now
                if (recentEvents.size > 128) recentEvents.remove(recentEvents.keys.first())
                true
            }
        }
        if (shouldLog) log(message)
    }

    fun recordStatus(pathName: String, status: Int, requestPath: String) {
        _stats.update { it.copy(lastPath = pathName, lastStatus = status) }
        log("[$pathName] $requestPath -> $status")
    }

    fun recordSilentRevalidation() {
        _stats.update { it.copy(silentRevalidations = it.silentRevalidations + 1) }
    }

    fun recordInteractiveRequired(reason: String) {
        _stats.update { it.copy(interactiveRequired = it.interactiveRequired + 1) }
        log("需要交互验证: $reason")
    }

    val crashFile: File get() = File(logFile.parentFile, "crash.log")
    private val lastExitTimestampFile: File get() = File(logFile.parentFile, "last_exit_ts.txt")

    fun hasCrashLog(): Boolean = runCatching { crashFile.exists() && crashFile.length() > 0 }.getOrDefault(false)

    fun readCrashLog(): String? = synchronized(lock) {
        runCatching {
            if (crashFile.exists()) crashFile.readText(Charsets.UTF_8) else null
        }.getOrNull()
    }

    fun clearCrashLog() = synchronized(lock) {
        runCatching {
            if (crashFile.exists()) {
                crashFile.delete()
            }
        }
    }

    /** 记录未捕获异常崩溃堆栈，强制同步刷盘 */
    fun recordCrash(thread: Thread, throwable: Throwable, context: Context? = null) {
        synchronized(lock) {
            runCatching {
                val timeStr = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
                // Log.getStackTraceString 遇到 UnknownHostException 链会直接返回空串，这里改用完整的 Kotlin 版本。
                val stackTrace = throwable.stackTraceToString()
                val runtime = Runtime.getRuntime()
                val freeMb = runtime.freeMemory() / (1024 * 1024f)
                val totalMb = runtime.totalMemory() / (1024 * 1024f)
                val maxMb = runtime.maxMemory() / (1024 * 1024f)
                val pkgInfo = context?.let {
                    runCatching { it.packageManager.getPackageInfo(it.packageName, 0) }.getOrNull()
                }
                val verName = pkgInfo?.versionName ?: "unknown"
                val verCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    pkgInfo?.longVersionCode ?: 0L
                } else {
                    @Suppress("DEPRECATION")
                    pkgInfo?.versionCode?.toLong() ?: 0L
                }
                val causeChain = generateSequence(throwable) { cause -> cause.cause?.takeIf { it !== cause } }
                    .take(MAX_CAUSE_DEPTH)
                    .toList()
                val recentTrail = _lines.value.takeLast(CRASH_TRAIL_LINES)

                val crashHeader = buildString {
                    appendLine("💥💥💥 ==================== CRASH REPORT ====================")
                    appendLine("Time: $timeStr")
                    appendLine("App Version: v$verName ($verCode)")
                    appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT})")
                    appendLine("Process: pid=${Process.myPid()} uptime=${SystemClock.elapsedRealtime() / 1000L}s")
                    appendLine("Thread: ${thread.name} (id=${thread.id})")
                    appendLine("Memory: Free=%.1fMB, Total=%.1fMB, Max=%.1fMB".format(Locale.US, freeMb, totalMb, maxMb))
                    appendLine("Exception: ${throwable.javaClass.name}: ${throwable.message}")
                    appendLine("-------------------- CAUSE CHAIN --------------------")
                    causeChain.forEachIndexed { index, cause ->
                        appendLine("#$index ${cause.javaClass.name}: ${cause.message}")
                    }
                    appendLine("-------------------- STACKTRACE --------------------")
                    appendLine(stackTrace.trimEnd())
                    if (recentTrail.isNotEmpty()) {
                        appendLine("-------------------- LAST ${recentTrail.size} DIAGNOSTICS --------------------")
                        recentTrail.forEach { appendLine(it) }
                    }
                    appendLine("============================================================")
                }

                // 1. 同步写入专属 crash.log 文件，追加并刷盘
                crashFile.parentFile?.mkdirs()
                FileOutputStream(crashFile, true).use { fos ->
                    fos.write((crashHeader + "\n\n").toByteArray(Charsets.UTF_8))
                    fos.flush()
                    fos.fd.sync()
                }

                // crash.log 超过 1 MB 时只保留最新 512 KB
                if (crashFile.length() > MAX_CRASH_FILE_BYTES) {
                    val content = crashFile.readText(Charsets.UTF_8)
                    val trimmed = content.takeLast(KEEP_CRASH_CHARS)
                    crashFile.writeText(trimmed, Charsets.UTF_8)
                }

                // 2. 将崩溃概要写入当前的 diagnostics.log 文件
                val diagLine = "${timeFormat.format(Date())} 💥 [CRASH] ${thread.name}: ${throwable.javaClass.simpleName}: ${throwable.message}"
                logFile.appendText(diagLine + "\n", Charsets.UTF_8)
            }
        }
    }

    /**
     * 在 Android 11+ (API 30+) 上回溯系统保留的进程历史退出记录，捕获未经过 JVM UncaughtExceptionHandler 的
     * Native 崩溃（SIGSEGV/SIGABRT/RenderThread/WebView 渲染进程连坐）、ANR 与低内存强杀，并写入 crash.log。
     */
    fun recordHistoricalProcessExits(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        runCatching { collectHistoricalExitsApi30(context) }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun collectHistoricalExitsApi30(context: Context) {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return
        val pkg = context.packageName
        val exits = am.getHistoricalProcessExitReasons(pkg, 0, MAX_HISTORICAL_EXIT_QUERY)
        if (exits.isEmpty()) return

        val appExits = exits.filter { exit ->
            val proc = exit.processName
            proc == pkg || proc.startsWith("$pkg:")
        }
        if (appExits.isEmpty()) return

        val baselineTs = readLastExitTimestamp() ?: (System.currentTimeMillis() - INITIAL_EXIT_LOOKBACK_MS)
        val pending = appExits
            .filter { it.timestamp > baselineTs && shouldRecordExit(it) }
            .sortedBy { it.timestamp }
        val maxSeenTs = appExits.maxOf { it.timestamp }
        if (pending.isEmpty()) {
            if (maxSeenTs > baselineTs) writeLastExitTimestamp(maxSeenTs)
            return
        }

        val timeFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
        val shortFmt = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)
        val existingCrashTail = synchronized(lock) {
            runCatching {
                if (crashFile.exists()) crashFile.readText(Charsets.UTF_8).takeLast(64 * 1024) else ""
            }.getOrDefault("")
        }

        val crashEntries = mutableListOf<String>()
        val diagLines = mutableListOf<String>()

        for (exit in pending) {
            val isMainProcess = exit.processName == pkg
            val isJvmDuplicate = exit.reason == ApplicationExitInfo.REASON_CRASH &&
                Regex("CRASH REPORT[\\s\\S]{0,480}?Process: pid=${exit.pid}\\b").containsMatchIn(existingCrashTail)
            val exitTimeStr = timeFmt.format(Date(exit.timestamp))
            val shortTimeStr = shortFmt.format(Date(exit.timestamp))
            val reasonLabel = exitReasonLabel(exit.reason)
            val statusLabel = exitStatusLabel(exit.reason, exit.status)
            val pssMb = exit.pss / 1024f
            val rssMb = exit.rss / 1024f
            val procLabel = if (isMainProcess) exit.processName else "${exit.processName} (子进程)"

            diagLines += "$shortTimeStr 💥 [历史异常退出] exitAt=$exitTimeStr pid=${exit.pid} proc=$procLabel reason=$reasonLabel status=$statusLabel pss=${"%.1f".format(Locale.US, pssMb)}MB desc=${exit.description ?: "-"}"

            if (isJvmDuplicate) continue

            val traceSummary = runCatching { extractExitTraceSummary(exit) }.getOrDefault("")
            crashEntries += buildString {
                appendLine("💥💥💥 ==================== HISTORICAL PROCESS EXIT ====================")
                appendLine("ExitTime: $exitTimeStr")
                appendLine("Process: ${exit.processName} pid=${exit.pid} mainProcess=$isMainProcess")
                appendLine("Reason: $reasonLabel (${exit.reason})")
                appendLine("Status: $statusLabel (raw=${exit.status})")
                appendLine("Memory: PSS=%.1fMB, RSS=%.1fMB".format(Locale.US, pssMb, rssMb))
                appendLine("Description: ${exit.description ?: "-"}")
                if (traceSummary.isNotBlank()) {
                    appendLine("-------------------- EXIT TRACE / TOMBSTONE --------------------")
                    appendLine(traceSummary.trimEnd())
                }
                appendLine("============================================================")
            }
        }

        synchronized(lock) {
            runCatching {
                if (crashEntries.isNotEmpty()) {
                    crashFile.parentFile?.mkdirs()
                    FileOutputStream(crashFile, true).use { fos ->
                        crashEntries.forEach { entry ->
                            fos.write((entry + "\n\n").toByteArray(Charsets.UTF_8))
                        }
                        fos.flush()
                        fos.fd.sync()
                    }
                    if (crashFile.length() > MAX_CRASH_FILE_BYTES) {
                        val content = crashFile.readText(Charsets.UTF_8)
                        crashFile.writeText(content.takeLast(KEEP_CRASH_CHARS), Charsets.UTF_8)
                    }
                }
                if (diagLines.isNotEmpty()) {
                    logFile.parentFile?.mkdirs()
                    diagLines.forEach { line -> logFile.appendText(line + "\n", Charsets.UTF_8) }
                    if (logFile.length() > MAX_FILE_BYTES) rotateFile()
                }
            }
        }
        if (diagLines.isNotEmpty()) {
            _lines.update { (it + diagLines).takeLast(MAX_MEMORY_LINES) }
        }
        if (maxSeenTs > baselineTs) writeLastExitTimestamp(maxSeenTs)
    }

    private fun readLastExitTimestamp(): Long? = synchronized(lock) {
        runCatching {
            if (lastExitTimestampFile.exists()) {
                lastExitTimestampFile.readText(Charsets.UTF_8).trim().toLongOrNull()
            } else {
                null
            }
        }.getOrNull()
    }

    private fun writeLastExitTimestamp(timestamp: Long) = synchronized(lock) {
        runCatching {
            lastExitTimestampFile.parentFile?.mkdirs()
            lastExitTimestampFile.writeText(timestamp.toString(), Charsets.UTF_8)
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun readHistoricalExitSnapshot(context: Context): Pair<String, Set<Int>> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return "" to emptySet()
        return runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                ?: return@runCatching "" to emptySet()
            val pkg = context.packageName
            val exits = am.getHistoricalProcessExitReasons(pkg, 0, MAX_HISTORICAL_EXIT_QUERY)
                .filter { it.processName == pkg || it.processName.startsWith("$pkg:") }
            if (exits.isEmpty()) return@runCatching "无系统历史退出记录" to emptySet()

            val pids = exits.map { it.pid }.filter { it > 0 }.toSet()
            val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
            val existingCrash = synchronized(lock) {
                runCatching { if (crashFile.exists()) crashFile.readText(Charsets.UTF_8) else "" }.getOrDefault("")
            }
            val crashHeaderTail = existingCrash.takeLast(64 * 1024)
            val text = buildString {
                exits.take(8).forEachIndexed { idx, exit ->
                    val reasonLabel = exitReasonLabel(exit.reason)
                    val statusLabel = exitStatusLabel(exit.reason, exit.status)
                    val pssMb = exit.pss / 1024f
                    val rssMb = exit.rss / 1024f
                    appendLine(
                        "#${idx + 1} ${fmt.format(Date(exit.timestamp))} | pid=${exit.pid} | proc=${exit.processName} | " +
                            "$reasonLabel | $statusLabel | PSS=%.1fMB RSS=%.1fMB | desc=%s"
                                .format(Locale.US, pssMb, rssMb, exit.description ?: "-"),
                    )
                    val alreadyLogged = Regex("(CRASH REPORT|HISTORICAL PROCESS EXIT)[\\s\\S]{0,480}?pid=${exit.pid}\\b")
                        .containsMatchIn(crashHeaderTail)
                    if (shouldRecordExit(exit) && !alreadyLogged) {
                        val trace = runCatching { extractExitTraceSummary(exit) }.getOrDefault("")
                        if (trace.isNotBlank()) {
                            appendLine("  --- trace 摘要 ---")
                            trace.lines().take(40).forEach { line -> appendLine("  $line") }
                        }
                    }
                }
            }.trimEnd()
            text to pids
        }.getOrDefault("读取系统历史退出记录失败" to emptySet())
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun shouldRecordExit(exit: ApplicationExitInfo): Boolean = when (exit.reason) {
        ApplicationExitInfo.REASON_CRASH,
        ApplicationExitInfo.REASON_CRASH_NATIVE,
        ApplicationExitInfo.REASON_ANR,
        ApplicationExitInfo.REASON_LOW_MEMORY,
        ApplicationExitInfo.REASON_SIGNALED,
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE,
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE,
        REASON_FREEZER_CODE -> true
        ApplicationExitInfo.REASON_UNKNOWN,
        ApplicationExitInfo.REASON_OTHER -> exit.status != 0
        ApplicationExitInfo.REASON_EXIT_SELF -> exit.status != 0
        else -> false
    }

    private fun exitReasonLabel(reason: Int): String = when (reason) {
        ApplicationExitInfo.REASON_UNKNOWN -> "UNKNOWN"
        ApplicationExitInfo.REASON_EXIT_SELF -> "EXIT_SELF"
        ApplicationExitInfo.REASON_SIGNALED -> "SIGNALED"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "LOW_MEMORY"
        ApplicationExitInfo.REASON_CRASH -> "CRASH(Java/Kotlin)"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH_NATIVE"
        ApplicationExitInfo.REASON_ANR -> "ANR"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "INIT_FAILURE"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "PERMISSION_CHANGE"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "EXCESSIVE_RESOURCE"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "USER_REQUESTED"
        ApplicationExitInfo.REASON_USER_STOPPED -> "USER_STOPPED"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "DEPENDENCY_DIED"
        ApplicationExitInfo.REASON_OTHER -> "OTHER"
        REASON_FREEZER_CODE -> "FREEZER"
        15 -> "PACKAGE_STATE_CHANGE"
        16 -> "PACKAGE_UPDATED"
        else -> "REASON_$reason"
    }

    private fun exitStatusLabel(reason: Int, status: Int): String {
        val sig = when (reason) {
            ApplicationExitInfo.REASON_CRASH_NATIVE,
            ApplicationExitInfo.REASON_SIGNALED -> when (status) {
                4 -> "SIGILL"
                5 -> "SIGTRAP"
                6 -> "SIGABRT"
                7 -> "SIGBUS"
                9 -> "SIGKILL"
                11 -> "SIGSEGV"
                15 -> "SIGTERM"
                else -> if (status > 128) "SIG(${status - 128})" else "signal=$status"
            }
            else -> "code=$status"
        }
        return sig
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun extractExitTraceSummary(exit: ApplicationExitInfo): String {
        val stream = exit.traceInputStream ?: return ""
        val bytes = stream.use { readBoundedTraceBytes(it, MAX_EXIT_TRACE_BYTES) }
        if (bytes.isEmpty()) return ""
        // ANR 或旧版文本 trace：直接按文本摘要
        if (isMostlyPrintableText(bytes)) {
            return String(bytes, Charsets.UTF_8)
                .lineSequence()
                .take(MAX_TEXT_TRACE_LINES)
                .joinToString("\n")
        }
        // Android 12+ REASON_CRASH_NATIVE 返回 Tombstone protobuf 二进制
        val parsed = runCatching { parseTombstoneProto(bytes) }.getOrNull().orEmpty()
        if (parsed.isNotBlank()) return parsed
        return extractReadableAsciiHints(bytes)
    }

    /**
     * 生成全量脱敏诊断包，必须在 IO 线程调用。
     *
     * 内容依次为：运行环境与网络快照、完整 crash.log 与系统历史进程退出摘要、按时间正序合并的两份诊断日志、
     * crash 缓冲区及本进程 logcat 尾部；整份文本最后再走一遍 [redact] 兜底清洗，避免任何凭据泄露。
     */
    fun exportBundle(context: Context, environmentSnapshot: String): File {
        val exportDir = File(context.cacheDir, EXPORT_DIR).apply { mkdirs() }
        exportDir.listFiles()?.forEach { runCatching { it.delete() } }
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val target = File(exportDir, "linuxdo-diag-$stamp.txt")

        recordHistoricalProcessExits(context)
        val (exitSnapshotText, historicalPids) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            readHistoricalExitSnapshot(context)
        } else {
            "" to emptySet()
        }

        val (crashText, historyText) = synchronized(lock) {
            val crash = runCatching { if (crashFile.exists()) crashFile.readText(Charsets.UTF_8) else "" }.getOrDefault("")
            val history = buildString {
                listOf(previousLogFile, logFile).forEach { file ->
                    runCatching { if (file.exists()) append(file.readText(Charsets.UTF_8)) }
                }
            }
            crash to history
        }
        val logcatText = readOwnLogcat(context.packageName, historicalPids)

        val raw = buildString {
            appendLine("LinuxDo 诊断日志包（已自动脱敏）")
            appendLine("生成时间: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())}")
            appendLine()
            appendLine("==================== 1. 运行环境与网络快照 ====================")
            appendLine(environmentSnapshot.trimEnd())
            appendLine()
            appendLine("==================== 2. 崩溃记录 (crash.log) ====================")
            appendLine(crashText.trimEnd().ifEmpty { "无崩溃记录" })
            if (exitSnapshotText.isNotBlank()) {
                appendLine()
                appendLine("---------- 系统历史进程退出记录 (ApplicationExitInfo) ----------")
                appendLine(exitSnapshotText)
            }
            appendLine()
            appendLine("==================== 3. 全量诊断日志（旧 → 新） ====================")
            appendLine(historyText.trimEnd().ifEmpty { "无诊断日志" })
            appendLine()
            appendLine("==================== 4. 崩溃缓冲与本进程 logcat 尾部 ====================")
            appendLine(logcatText.trimEnd())
        }
        target.writeText(redact(raw), Charsets.UTF_8)
        return target
    }

    /** 带超时读取跨 PID 的 crash 缓冲区及本进程 logcat；ROM 限制或超时只写说明，不阻塞导出。 */
    private fun readOwnLogcat(packageName: String, historicalPids: Set<Int>): String {
        val crashBufText = readCrashBufferLogcat(packageName, historicalPids)
        val ownMainText = runCatching {
            val process = ProcessBuilder(
                "logcat", "-d", "-v", "threadtime", "--pid=${Process.myPid()}", "-t", LOGCAT_TAIL_LINES.toString(),
            ).redirectErrorStream(true).start()
            val (text, finished) = drainProcessOutput(process, LOGCAT_TIMEOUT_MS, MAX_LOGCAT_CHARS)
            when {
                text.isNotBlank() && finished -> text
                text.isNotBlank() -> "$text\n(logcat 读取超时，已截断)"
                finished -> "logcat 无输出（系统可能限制了日志读取）"
                else -> "logcat 读取超时，已跳过"
            }
        }.getOrElse { "logcat 不可用: ${it.javaClass.simpleName}" }

        return if (crashBufText.isNotBlank()) {
            "--- [crash 缓冲区历史记录] ---\n$crashBufText\n\n--- [当前进程 logcat (pid=${Process.myPid()})] ---\n$ownMainText"
        } else {
            ownMainText
        }
    }

    private fun readCrashBufferLogcat(packageName: String, historicalPids: Set<Int>): String = runCatching {
        val process = ProcessBuilder(
            "logcat", "-b", "crash", "-d", "-v", "threadtime", "-t", CRASH_LOGCAT_TAIL_LINES.toString(),
        ).redirectErrorStream(true).start()
        val (raw, _) = drainProcessOutput(process, CRASH_LOGCAT_TIMEOUT_MS, MAX_CRASH_LOGCAT_CHARS)
        if (raw.isBlank()) return@runCatching ""
        val pidStrings = historicalPids.map { it.toString() }.toSet() + Process.myPid().toString()
        val threadtimeRegex = Regex("^\\d{2}-\\d{2}\\s+\\d{2}:\\d{2}:\\d{2}\\.\\d+\\s+(\\d+)\\s+\\d+\\s+.*$")
        val matched = mutableListOf<String>()
        var inMatchedBlock = false
        for (line in raw.lineSequence()) {
            val match = threadtimeRegex.matchEntire(line)
            val linePid = match?.groupValues?.getOrNull(1)
            val hitsOwner = line.contains(packageName, ignoreCase = true) || (linePid != null && linePid in pidStrings)
            if (hitsOwner) {
                inMatchedBlock = true
                matched += line
            } else if (inMatchedBlock) {
                val isContinuation = linePid == null ||
                    line.contains("Fatal signal", ignoreCase = true) ||
                    line.contains("Abort message", ignoreCase = true) ||
                    line.contains("    #") ||
                    line.contains("backtrace:", ignoreCase = true) ||
                    line.contains("Build fingerprint:", ignoreCase = true) ||
                    line.contains("*** *** ***") ||
                    line.contains("AndroidRuntime", ignoreCase = true)
                if (isContinuation && (linePid == null || linePid in pidStrings || line.contains("DEBUG"))) {
                    matched += line
                } else {
                    inMatchedBlock = false
                }
            }
            if (matched.size >= MAX_FILTERED_CRASH_LINES) break
        }
        matched.joinToString("\n").trim()
    }.getOrDefault("")

    private fun drainProcessOutput(process: java.lang.Process, timeoutMs: Long, maxChars: Int): Pair<String, Boolean> {
        val output = StringBuilder()
        val reader = Thread {
            runCatching {
                process.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                    for (line in lines) {
                        if (output.length > maxChars) break
                        synchronized(output) { output.appendLine(line) }
                    }
                }
            }
        }.apply { isDaemon = true; start() }
        val finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
        if (!finished) process.destroy()
        reader.join(300L)
        val text = synchronized(output) { output.toString() }
        return text to finished
    }

    private fun loadTail(): List<String> = runCatching {
        readTailLines(logFile, MAX_MEMORY_LINES)
    }.getOrDefault(emptyList())

    private fun rotateFile() {
        val previous = previousLogFile
        if (previous.exists()) previous.delete()
        if (!logFile.renameTo(previous)) {
            // rename 失败（极少数文件系统）时退回截断，至少保证单文件不无限增长。
            val tail = readTailLines(logFile, KEEP_FILE_LINES)
            logFile.writeText(tail.joinToString("\n", postfix = "\n"), Charsets.UTF_8)
        }
    }

    companion object {
        private const val MAX_MEMORY_LINES = 300
        private const val KEEP_FILE_LINES = 2_000
        private const val MAX_FILE_BYTES = 2L * 1024 * 1024
        private const val MAX_CRASH_FILE_BYTES = 1024L * 1024
        private const val KEEP_CRASH_CHARS = 512 * 1024
        private const val MAX_CAUSE_DEPTH = 12
        private const val CRASH_TRAIL_LINES = 20
        private const val LOGCAT_TAIL_LINES = 1_500
        private const val LOGCAT_TIMEOUT_MS = 2_000L
        private const val MAX_LOGCAT_CHARS = 768 * 1024
        private const val CRASH_LOGCAT_TAIL_LINES = 400
        private const val CRASH_LOGCAT_TIMEOUT_MS = 1_000L
        private const val MAX_CRASH_LOGCAT_CHARS = 192 * 1024
        private const val MAX_FILTERED_CRASH_LINES = 200
        private const val MAX_HISTORICAL_EXIT_QUERY = 12
        private const val INITIAL_EXIT_LOOKBACK_MS = 24L * 3600_000L
        private const val REASON_FREEZER_CODE = 14 // ApplicationExitInfo.REASON_FREEZER (API 33+)
        private const val MAX_EXIT_TRACE_BYTES = 256 * 1024
        private const val MAX_TEXT_TRACE_LINES = 120
        private const val TAIL_READ_BYTES_PER_LINE = 256L
        const val EXPORT_DIR = "exports"
        private const val REDACTED = "***[REDACTED]***"

        private fun readBoundedTraceBytes(input: InputStream, limit: Int): ByteArray {
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0
            while (total < limit) {
                val read = input.read(buf, 0, minOf(buf.size, limit - total))
                if (read <= 0) break
                out.write(buf, 0, read)
                total += read
            }
            return out.toByteArray()
        }

        private fun isMostlyPrintableText(bytes: ByteArray): Boolean {
            val sampleLen = minOf(bytes.size, 1024)
            if (sampleLen == 0) return false
            var printable = 0
            for (i in 0 until sampleLen) {
                val b = bytes[i].toInt() and 0xFF
                if (b == 0) return false
                if (b == 9 || b == 10 || b == 13 || b in 32..126 || b >= 128) printable++
            }
            return printable * 100 / sampleLen >= 92
        }

        /** 零依赖解析 AOSP debuggerd Tombstone protobuf，提取崩溃信号、abort 信息与崩溃线程/关键渲染线程堆栈。 */
        private fun parseTombstoneProto(bytes: ByteArray): String {
            class WireReader(private val data: ByteArray, var pos: Int = 0, private val end: Int = data.size) {
                fun hasMore(): Boolean = pos < end
                fun readVarint(): Long {
                    var result = 0L
                    var shift = 0
                    while (pos < end && shift < 64) {
                        val b = data[pos++].toInt() and 0xFF
                        result = result or ((b and 0x7F).toLong() shl shift)
                        if ((b and 0x80) == 0) return result
                        shift += 7
                    }
                    return result
                }

                fun readLengthDelimitedRange(): IntRange? {
                    val len = readVarint().toInt()
                    if (len < 0 || pos + len > end) {
                        pos = end
                        return null
                    }
                    val start = pos
                    pos += len
                    return start until (start + len)
                }

                fun readUtf8(): String {
                    val range = readLengthDelimitedRange() ?: return ""
                    return String(data, range.first, range.last - range.first + 1, Charsets.UTF_8)
                }

                fun skip(wireType: Int): Boolean {
                    when (wireType) {
                        0 -> readVarint()
                        1 -> pos = (pos + 8).coerceAtMost(end)
                        2 -> readLengthDelimitedRange() ?: return false
                        5 -> pos = (pos + 4).coerceAtMost(end)
                        else -> return false
                    }
                    return true
                }
            }

            data class FrameInfo(val relPc: Long, val funcName: String, val funcOffset: Long, val fileName: String)
            data class ThreadInfo(val id: Int, val name: String, val frames: List<FrameInfo>)

            var crashPid = 0
            var crashTid = 0
            var fingerprint = ""
            var signalSummary = ""
            var abortMessage = ""
            val causes = mutableListOf<String>()
            val threads = mutableListOf<ThreadInfo>()

            fun parseSignal(range: IntRange): String {
                val r = WireReader(bytes, range.first, range.last + 1)
                var sigNum = 0
                var sigName = ""
                var codeName = ""
                var hasFaultAddr = false
                var faultAddr = 0L
                while (r.hasMore()) {
                    val tag = r.readVarint().toInt()
                    val field = tag ushr 3
                    val wire = tag and 7
                    when {
                        field == 1 && wire == 0 -> sigNum = r.readVarint().toInt()
                        field == 2 && wire == 2 -> sigName = r.readUtf8()
                        field == 4 && wire == 2 -> codeName = r.readUtf8()
                        field == 8 && wire == 0 -> hasFaultAddr = r.readVarint() != 0L
                        field == 9 && wire == 0 -> faultAddr = r.readVarint()
                        else -> if (!r.skip(wire)) break
                    }
                }
                return buildString {
                    append(sigName.ifBlank { "signal $sigNum" })
                    if (codeName.isNotBlank()) append(" ($codeName)")
                    if (hasFaultAddr) append(" fault_addr=0x${java.lang.Long.toHexString(faultAddr)}")
                }
            }

            fun parseCause(range: IntRange): String {
                val r = WireReader(bytes, range.first, range.last + 1)
                var text = ""
                while (r.hasMore()) {
                    val tag = r.readVarint().toInt()
                    val field = tag ushr 3
                    val wire = tag and 7
                    when {
                        field == 1 && wire == 2 -> text = r.readUtf8()
                        else -> if (!r.skip(wire)) break
                    }
                }
                return text
            }

            fun parseFrame(range: IntRange): FrameInfo {
                val r = WireReader(bytes, range.first, range.last + 1)
                var relPc = 0L
                var func = ""
                var offset = 0L
                var file = ""
                while (r.hasMore()) {
                    val tag = r.readVarint().toInt()
                    val field = tag ushr 3
                    val wire = tag and 7
                    when {
                        field == 1 && wire == 0 -> relPc = r.readVarint()
                        field == 4 && wire == 2 -> func = r.readUtf8()
                        field == 5 && wire == 0 -> offset = r.readVarint()
                        field == 6 && wire == 2 -> file = r.readUtf8()
                        else -> if (!r.skip(wire)) break
                    }
                }
                return FrameInfo(relPc, func, offset, file)
            }

            fun parseThread(range: IntRange): ThreadInfo {
                val r = WireReader(bytes, range.first, range.last + 1)
                var id = 0
                var name = ""
                val frames = mutableListOf<FrameInfo>()
                while (r.hasMore()) {
                    val tag = r.readVarint().toInt()
                    val field = tag ushr 3
                    val wire = tag and 7
                    when {
                        field == 1 && wire == 0 -> id = r.readVarint().toInt()
                        field == 2 && wire == 2 -> name = r.readUtf8()
                        field == 4 && wire == 2 -> {
                            val fr = r.readLengthDelimitedRange() ?: break
                            if (frames.size < 32) frames += parseFrame(fr)
                        }
                        else -> if (!r.skip(wire)) break
                    }
                }
                return ThreadInfo(id, name, frames)
            }

            val root = WireReader(bytes)
            while (root.hasMore()) {
                val tag = root.readVarint().toInt()
                val field = tag ushr 3
                val wire = tag and 7
                when {
                    field == 2 && wire == 2 -> fingerprint = root.readUtf8()
                    field == 5 && wire == 0 -> crashPid = root.readVarint().toInt()
                    field == 6 && wire == 0 -> crashTid = root.readVarint().toInt()
                    field == 10 && wire == 2 -> root.readLengthDelimitedRange()?.let { signalSummary = parseSignal(it) }
                    field == 14 && wire == 2 -> abortMessage = root.readUtf8()
                    field == 15 && wire == 2 -> root.readLengthDelimitedRange()?.let { c ->
                        parseCause(c).takeIf { it.isNotBlank() }?.let { causes += it }
                    }
                    field == 16 && wire == 2 -> {
                        val entry = root.readLengthDelimitedRange() ?: break
                        val er = WireReader(bytes, entry.first, entry.last + 1)
                        var mapKey = 0
                        var tRange: IntRange? = null
                        while (er.hasMore()) {
                            val et = er.readVarint().toInt()
                            val ef = et ushr 3
                            val ew = et and 7
                            when {
                                ef == 1 && ew == 0 -> mapKey = er.readVarint().toInt()
                                ef == 2 && ew == 2 -> tRange = er.readLengthDelimitedRange()
                                else -> if (!er.skip(ew)) break
                            }
                        }
                        tRange?.let { tr ->
                            val info = parseThread(tr)
                            threads += if (info.id == 0 && mapKey != 0) info.copy(id = mapKey) else info
                        }
                    }
                    else -> if (!root.skip(wire)) break
                }
            }

            if (signalSummary.isBlank() && abortMessage.isBlank() && causes.isEmpty() && threads.isEmpty()) return ""
            return buildString {
                if (fingerprint.isNotBlank()) appendLine("Build: $fingerprint")
                if (crashPid != 0 || crashTid != 0) appendLine("Target: pid=$crashPid tid=$crashTid")
                if (signalSummary.isNotBlank()) appendLine("Signal: $signalSummary")
                if (abortMessage.isNotBlank()) appendLine("Abort: $abortMessage")
                causes.take(3).forEach { appendLine("Cause: $it") }
                val primary = threads.firstOrNull { it.id == crashTid && it.frames.isNotEmpty() }
                val extras = threads.filter { t ->
                    t !== primary && t.frames.isNotEmpty() && (
                        t.name.contains("RenderThread", ignoreCase = true) ||
                            t.name.contains("Chrome", ignoreCase = true) ||
                            t.name.contains("CrRenderer", ignoreCase = true) ||
                            t.name.equals("main", ignoreCase = true)
                        )
                }.take(2)
                val selected = listOfNotNull(primary) + extras
                val toPrint = if (selected.isNotEmpty()) selected else threads.filter { it.frames.isNotEmpty() }.take(1)
                toPrint.forEach { t ->
                    val maxFrames = if (t === primary) 25 else 15
                    appendLine("--- Thread ${t.id} (${t.name.ifBlank { "unnamed" }}) ---")
                    t.frames.take(maxFrames).forEachIndexed { i, f ->
                        val fn = buildString {
                            if (f.funcName.isNotBlank()) {
                                append(" (${f.funcName}")
                                if (f.funcOffset > 0L) append("+${f.funcOffset}")
                                append(")")
                            }
                        }
                        appendLine("#%02d pc %016x  %s%s".format(Locale.US, i, f.relPc, f.fileName.ifBlank { "<unknown>" }, fn))
                    }
                }
            }.trimEnd()
        }

        private fun extractReadableAsciiHints(bytes: ByteArray): String {
            val sb = StringBuilder()
            val cur = StringBuilder()
            val hints = mutableListOf<String>()
            val keywordRegex = Regex("(\\.so\\b|SIG[A-Z]+|Fatal|abort|Render|WebView|hwui|anco|Surface|chromium|libc)", RegexOption.IGNORE_CASE)
            for (b in bytes) {
                val ch = b.toInt() and 0xFF
                if (ch in 32..126) {
                    cur.append(ch.toChar())
                } else {
                    if (cur.length >= 6) {
                        val s = cur.toString().trim()
                        if (keywordRegex.containsMatchIn(s)) hints += s
                    }
                    cur.setLength(0)
                    if (hints.size >= 60) break
                }
            }
            if (cur.length >= 6 && hints.size < 60) {
                val s = cur.toString().trim()
                if (keywordRegex.containsMatchIn(s)) hints += s
            }
            hints.distinct().take(60).forEach { sb.appendLine(it) }
            return sb.toString().trimEnd()
        }

        /** 只读取文件尾部若干字节再切行，避免 2 MB 日志在启动或复制时整文件读入。 */
        private fun readTailLines(file: File, maxLines: Int): List<String> {
            if (maxLines <= 0 || !file.exists()) return emptyList()
            val length = file.length()
            if (length == 0L) return emptyList()
            val readBytes = (maxLines * TAIL_READ_BYTES_PER_LINE).coerceAtMost(length)
            val bytes = ByteArray(readBytes.toInt())
            RandomAccessFile(file, "r").use { raf ->
                raf.seek(length - readBytes)
                raf.readFully(bytes)
            }
            val lines = String(bytes, Charsets.UTF_8).split('\n').filter { it.isNotEmpty() }
            // 从中间截断时第一行通常不完整，丢弃。
            val complete = if (readBytes < length) lines.drop(1) else lines
            return complete.takeLast(maxLines)
        }

        private val headerPattern = Regex(
            "(?im)\\b(cookie|set-cookie|authorization|api-key|user-api-key|x-csrf-token|proxy-authorization)\\s*:\\s*[^\\r\\n]+",
        )
        private val keyValuePattern = Regex(
            "(?i)\\b(_t|_forum_session|cf_clearance|__cf_bm|_cfuvid|cf_chl_[a-z0-9_]*|authToken|auth_token|access_token|refresh_token|" +
                "client_secret|clientSecret|secret|password|passwd|api_key|apiKey|user_api_key|csrf|csrf_token|token|otp|oneTimePassword|payload|nonce)" +
                "(\"?\\s*[=:]\\s*)(\"?)([^\\s;&,\"'}]+)",
        )
        private val authSchemePattern = Regex("(?i)\\b(Bearer|Basic)\\s+[A-Za-z0-9._~+/=-]{8,}")
        private val otpPathPattern = Regex("(?i)(/session/(?:otp|email-login)/)[0-9a-zA-Z_-]+")
        private val qrLoginPattern = Regex("(?i)(linuxdo://qr-login\\?)[^\\s\"']+")
        private val emailPattern = Regex("([A-Za-z0-9._%+-]{1,3})[A-Za-z0-9._%+-]*@([A-Za-z0-9.-]+\\.[A-Za-z]{2,})")

        /** 导出前的兜底脱敏：凭据值、认证头、一次性口令路径与扫码登录载荷统一替换，邮箱只保留前缀与域名。 */
        fun redact(text: String): String = text
            .replace(headerPattern) { "${it.groupValues[1]}: $REDACTED" }
            .replace(authSchemePattern) { "${it.groupValues[1]} $REDACTED" }
            .replace(keyValuePattern) { "${it.groupValues[1]}${it.groupValues[2]}${it.groupValues[3]}$REDACTED" }
            .replace(otpPathPattern) { "${it.groupValues[1]}$REDACTED" }
            .replace(qrLoginPattern) { "${it.groupValues[1]}$REDACTED" }
            .replace(emailPattern) { "${it.groupValues[1]}***@${it.groupValues[2]}" }
    }
}
