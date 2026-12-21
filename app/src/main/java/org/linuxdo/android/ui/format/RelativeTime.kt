package org.linuxdo.android.ui.format

import android.content.Context
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import org.linuxdo.android.R

/** 把 Discourse 的 ISO 时间戳格式化成 iOS 论坛客户端惯用的相对时间。 */
object RelativeTime {

    fun format(context: Context, iso: String?, now: Instant = Instant.now()): String {
        val instant = parse(iso) ?: return "-"
        val seconds = ChronoUnit.SECONDS.between(instant, now)
        if (seconds < 60) return context.getString(R.string.time_just_now)
        if (seconds < 3_600) return context.getString(R.string.time_minutes_ago, seconds / 60)
        if (seconds < 86_400) return context.getString(R.string.time_hours_ago, seconds / 3_600)

        val zone = ZoneId.systemDefault()
        val date = instant.atZone(zone).toLocalDate()
        val today = now.atZone(zone).toLocalDate()
        return when (val days = ChronoUnit.DAYS.between(date, today)) {
            1L -> context.getString(R.string.time_yesterday)
            in 2L..6L -> context.getString(R.string.time_days_ago, days)
            else -> {
                val patternRes = if (date.year == today.year) {
                    R.string.time_date_pattern_same_year
                } else {
                    R.string.time_date_pattern_other_year
                }
                val locale = context.resources.configuration.locales[0]
                DateTimeFormatter.ofPattern(context.getString(patternRes), locale).format(date)
            }
        }
    }

    /** Discourse 多数端点返回 Z 结尾,少数带 +08:00 偏移,两种都要能解析。 */
    private fun parse(iso: String?): Instant? {
        if (iso.isNullOrBlank()) return null
        return runCatching { OffsetDateTime.parse(iso).toInstant() }
            .recoverCatching { Instant.parse(iso) }
            .getOrNull()
    }
}
