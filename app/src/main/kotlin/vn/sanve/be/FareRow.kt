package vn.sanve.be

import java.time.LocalDate

/** What the main screen says about one flight date. */
data class FareRow(val fare: String, val detail: String?, val hasFare: Boolean, val isBargain: Boolean)

fun fareRow(history: DateHistory?, conditions: WatchConditions, now: Long): FareRow {
    if (history == null) return FareRow("Chưa kiểm tra", null, hasFare = false, isBargain = false)
    val flight = history.current
    if (flight != null) {
        val difference = flight.price - conditions.threshold
        val isOld = now - history.lastReadAt > conditions.longestGapMs
        val comparison = when {
            isOld -> "Giá cũ, đọc lúc ${formatTime(history.lastReadAt)}"
            difference < 0 -> "Dưới ngưỡng ${formatPrice(-difference)}"
            difference > 0 -> "Trên ngưỡng ${formatPrice(difference)}"
            else -> "Bằng ngưỡng"
        }
        val detail = "${flight.departure} ${flight.airline}\n$comparison"
        return FareRow(formatPrice(flight.price), detail, hasFare = true, isBargain = difference < 0 && !isOld)
    }
    val lowest = history.lowest
    return FareRow(
        fare = if (lowest == null) "Chưa có vé" else "Hết vé",
        detail = lowest?.let { "Từng có ${formatPrice(it.flight!!.price)}, ${formatTime(it.checkedAt)}" },
        hasFare = false,
        isBargain = false,
    )
}

fun weekday(date: LocalDate): String = if (date.dayOfWeek.value == 7) "Chủ nhật" else "Thứ ${date.dayOfWeek.value + 1}"
