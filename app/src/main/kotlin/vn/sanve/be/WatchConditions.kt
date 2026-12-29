package vn.sanve.be

import java.time.LocalDate
import java.time.temporal.ChronoUnit.DAYS

data class WatchConditions(
    val threshold: Long,
    val intervalMinutes: Long,
    val firstDate: LocalDate,
    val lastDate: LocalDate,
    val notifyErrors: Boolean = false,
) {
    val dates: List<LocalDate>
        get() = (0..DAYS.between(firstDate, lastDate)).map { firstDate.plusDays(it) }

    /** The longest time between two reads of a date that still counts as regular checking. */
    val longestGapMs: Long
        get() = (2 * intervalMinutes + 10) * 60_000

    /** Time left until the next check, given how long ago the last one ended. */
    fun delayMs(sinceLastCheck: Long): Long = (intervalMinutes * 60_000 - sinceLastCheck).coerceAtLeast(0)

    /** Why these conditions cannot be watched, or null when they are valid. */
    fun error(today: LocalDate): String? = when {
        threshold <= 0 -> "Ngưỡng giá phải là số lớn hơn 0"
        intervalMinutes !in MIN_INTERVAL..MAX_INTERVAL -> "Chu kỳ phải từ $MIN_INTERVAL đến $MAX_INTERVAL phút"
        lastDate < firstDate -> "Đến ngày phải bằng hoặc sau Từ ngày"
        lastDate < today -> "Đến ngày đã qua, hãy chọn ngày khác"
        DAYS.between(firstDate, lastDate) >= MAX_DAYS -> "Chỉ canh được tối đa $MAX_DAYS ngày"
        else -> null
    }

    companion object {
        const val MIN_INTERVAL = 5L
        const val MAX_INTERVAL = 1440L
        const val MAX_DAYS = 14L
    }
}

/** Accepts thousands separators; 0 when [text] is not a number. */
fun parseNumber(text: String): Long = text.filterNot { it in "., " }.toLongOrNull() ?: 0

fun formatNumber(value: Long): String = value.toString().reversed().chunked(3).joinToString(".").reversed()
