package vn.sanve.be

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import vn.sanve.be.core.AlertPolicy
import vn.sanve.be.core.Flight
import vn.sanve.be.core.ScanException
import vn.sanve.be.core.Trip

/** Ordered by severity: PARTIAL when some dates could not be read, FULL when the scan, every date or a fare message failed. */
enum class ErrorLevel { NONE, PARTIAL, FULL }

interface WatchState {
    /** The price last sent for [date], or null when it has no fare under the threshold that was sent. */
    fun notifiedPrice(date: LocalDate): Long?
    fun setNotifiedPrice(date: LocalDate, price: Long?)

    /** The level the owner knows about. */
    var errorLevel: ErrorLevel
}

data class CycleResult(val log: String, val finished: Boolean = false)

class WatchCycle(
    private val scan: (List<LocalDate>, onDate: (LocalDate, Flight?) -> Unit) -> List<String>,
    private val send: (String) -> Unit,
    private val trip: Trip,
    private val state: WatchState,
    private val record: (LocalDate, Flight?) -> Unit,
    /** When false, only fares are sent. */
    private val notifyErrors: Boolean,
) {
    fun run(dates: List<LocalDate>, threshold: Long, today: LocalDate): CycleResult = try {
        val remaining = dates.filter { !it.isBefore(today) }.sorted()
        if (remaining.isEmpty()) {
            if (notifyErrors) send("Săn vé Be đã dừng vì các ngày cần canh đều đã qua.")
            CycleResult("Đã dừng: các ngày cần canh đều đã qua", finished = true)
        } else {
            CycleResult(check(remaining, threshold))
        }
    } catch (e: InterruptedException) {
        throw e
    } catch (e: Exception) {
        val reason = if (e is ScanException || e is TelegramException) e.message!! else unexpectedError(e)
        CycleResult(reportError(ErrorLevel.FULL, reason))
    }

    private fun check(dates: List<LocalDate>, threshold: Long): String {
        var lowest: Flight? = null
        var alerts = 0
        var sendError: TelegramException? = null
        var historyFailed = false
        val dateErrors = scan(dates) { date, cheapest ->
            try {
                record(date, cheapest)
            } catch (_: Exception) {
                historyFailed = true
            }
            if (cheapest != null && cheapest.price < (lowest?.price ?: Long.MAX_VALUE)) lowest = cheapest
            if (cheapest == null || cheapest.price >= threshold) {
                state.setNotifiedPrice(date, null)
            } else if (AlertPolicy.shouldAlert(cheapest, threshold, state.notifiedPrice(date))) {
                try {
                    send(alertMessage(cheapest))
                    state.setNotifiedPrice(date, cheapest.price)
                    alerts++
                } catch (e: TelegramException) {
                    sendError = e
                }
            }
        }
        val cheapest = lowest?.let { "rẻ nhất ${formatPrice(it.price)} (${it.date.format(SHORT_DATE)}), báo $alerts vé" }
            ?: "chưa có chuyến nào"
        val historyNote = if (historyFailed) ", không lưu được lịch sử giá" else ""
        val summary = "Xem ${dates.size} ngày, $cheapest$historyNote"
        val errors = dateErrors + listOfNotNull(sendError?.message)
        if (errors.isNotEmpty()) {
            val failed = sendError != null || dateErrors.size == dates.size
            val level = if (failed) ErrorLevel.FULL else ErrorLevel.PARTIAL
            return "$summary. ${reportError(level, errors.joinToString("; "))}"
        }
        if (state.errorLevel != ErrorLevel.NONE && (!notifyErrors || trySend("Săn vé Be đã hoạt động lại bình thường."))) {
            state.errorLevel = ErrorLevel.NONE
        }
        return summary
    }

    private fun reportError(level: ErrorLevel, reason: String): String {
        if (!notifyErrors) return "Lỗi: $reason"
        val message = "Săn vé Be gặp lỗi, sẽ tự thử lại ở lượt sau.\n${reason.take(MAX_REASON)}"
        if (level > state.errorLevel && !trySend(message)) return "Lỗi: $reason (chưa nhắn được Telegram)"
        state.errorLevel = level
        return "Lỗi: $reason"
    }

    private fun trySend(text: String): Boolean = try {
        send(text)
        true
    } catch (_: TelegramException) {
        false
    }

    private fun alertMessage(flight: Flight) = "Có vé rẻ ${trip.describe()}:\n" +
        "${flight.date.format(DATE)}, ${flight.departure} → ${flight.arrival}, ${flight.airline}: " +
        "${formatPrice(flight.price)}/vé"

    private companion object {
        const val MAX_REASON = 1_000
        val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")
        val SHORT_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM")
    }
}

/** Leaves out the message, which could contain anything. */
fun unexpectedError(error: Throwable) = "Lỗi không mong đợi (${error.javaClass.simpleName})"

fun formatPrice(price: Long): String = "${formatNumber(price)}đ"
