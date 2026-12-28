package vn.sanve.be

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.UUID
import vn.sanve.be.core.Flight
import vn.sanve.be.core.Trip

/**
 * The cheapest [flight] of a date from [checkedAt] on, or null when there were no flights.
 * [afterGap] when unusually long passed since [previousReadAt], so nothing is known about the time between.
 */
data class PriceRecord(
    val checkedAt: Long,
    val flight: Flight?,
    val previousReadAt: Long? = null,
    val afterGap: Boolean = false,
)

data class PriceSpan(val from: Long, val to: Long, val price: Long)

enum class ChangeKind(val label: String) {
    NONE_YET("Chưa có vé"),
    NEW("Vé mới"),
    CHEAPER("Giảm giá"),
    DEARER("Tăng giá"),
    OTHER_FLIGHT("Đổi chuyến"),
    SOLD_OUT("Hết vé"),
}

data class PriceChange(val kind: ChangeKind, val record: PriceRecord) {
    private val flight = record.flight?.let { "${it.departure} ${it.airline}" }
    private val previousRead = record.previousReadAt?.takeIf { record.afterGap }?.let { "(lần kiểm tra trước: ${formatTime(it)})" }

    fun describe(): String = listOfNotNull(
        formatTime(record.checkedAt),
        kind.label,
        record.flight?.let { formatPrice(it.price) },
        flight,
        previousRead,
    ).joinToString("  ")

    /** Everything but the kind and the price, which are shown apart. */
    fun detail(): String =
        listOfNotNull(listOfNotNull(formatTime(record.checkedAt), flight).joinToString(", "), previousRead).joinToString("\n")
}

/** [records] is never empty and holds changes and the first read after each gap, oldest first. */
data class DateHistory(val date: LocalDate, val records: List<PriceRecord>, val lastReadAt: Long) {
    val current: Flight? get() = records.last().flight

    val lowest: PriceRecord? get() = records.filter { it.flight != null }.minByOrNull { it.flight!!.price }

    val changes: List<PriceChange>
        get() = records.mapIndexedNotNull { index, record ->
            val kind = if (index == 0) firstKind(record.flight) else kindOf(records[index - 1].flight, record.flight)
            kind?.let { PriceChange(it, record) }
        }

    /** When each price is known to have held. */
    val spans: List<PriceSpan>
        get() = records.mapIndexedNotNull { index, record ->
            val next = records.getOrNull(index + 1)
            val end = if (next == null) lastReadAt else next.previousReadAt?.takeIf { next.afterGap } ?: next.checkedAt
            record.flight?.let { PriceSpan(record.checkedAt, end, it.price) }
        }

    fun isUnchecked(time: Long): Boolean =
        records.any { it.afterGap && time > it.previousReadAt!! && time < it.checkedAt }

    fun at(time: Long): PriceRecord = records.lastOrNull { it.checkedAt <= time } ?: records.first()

    private fun firstKind(flight: Flight?) = if (flight == null) ChangeKind.NONE_YET else ChangeKind.NEW

    private fun kindOf(before: Flight?, after: Flight?) = when {
        after == before -> null
        after == null -> ChangeKind.SOLD_OUT
        before == null -> ChangeKind.NEW
        after.price < before.price -> ChangeKind.CHEAPER
        after.price > before.price -> ChangeKind.DEARER
        else -> ChangeKind.OTHER_FLIGHT
    }
}

/** The date to show first: the nearest upcoming one with a fare, otherwise the first. */
fun List<DateHistory>.opening(today: LocalDate): DateHistory? =
    firstOrNull { it.date >= today && it.current != null } ?: firstOrNull()

/** Written by the worker and read by the UI, possibly through different instances. */
class PriceHistory(dir: File) {
    private val changesFile = File(dir, CHANGES_FILE)
    private val readsFile = File(dir, READS_FILE)

    fun dates(): List<DateHistory> = synchronized(LOCK) {
        val lastReads = lastReads()
        records().groupBy({ it.first }, { it.second })
            .map { (date, records) ->
                DateHistory(date, records, maxOf(records.last().checkedAt, lastReads[date] ?: 0))
            }
            .sortedBy { it.date }
    }

    /** A time since the previous read above [longestGap] is kept as a gap, whatever the interval becomes later. */
    fun record(date: LocalDate, cheapest: Flight?, checkedAt: Long, longestGap: Long) = synchronized(LOCK) {
        val oldest = Instant.ofEpochMilli(checkedAt).atZone(VIETNAM).toLocalDate().minusDays(KEPT_DAYS)
        val (kept, dropped) = records().partition { it.first >= oldest }
        if (dropped.isNotEmpty()) replace(changesFile, kept.joinToString("") { line(it.first, it.second) })

        val lastReads = lastReads().filterKeys { it >= oldest }
        val previous = kept.lastOrNull { it.first == date }?.second
        val previousReadAt = previous?.let { maxOf(it.checkedAt, lastReads[date] ?: 0) }
        val afterGap = previousReadAt != null && checkedAt - previousReadAt > longestGap
        if (previous == null || previous.flight != cheapest || afterGap) {
            changesFile.appendText(line(date, PriceRecord(checkedAt, cheapest, previousReadAt, afterGap)))
        }
        replace(readsFile, (lastReads + (date to checkedAt)).entries.joinToString("\n") { "${it.key}\t${it.value}" })
    }

    private fun records(): List<Pair<LocalDate, PriceRecord>> = parseLines(changesFile) { fields ->
        require(fields.size == FIELDS && fields.last() == END)
        val (time, day, previousReadAt, afterGap, price) = fields
        val date = LocalDate.parse(day)
        val flight = if (price == NONE) null else Flight(date, fields[5], fields[6], fields[7], price.toLong())
        date to PriceRecord(
            time.toLong(),
            flight,
            if (previousReadAt == NONE) null else previousReadAt.toLong(),
            afterGap.toBooleanStrict(),
        )
    }

    private fun lastReads(): Map<LocalDate, Long> =
        parseLines(readsFile) { (date, time) -> LocalDate.parse(date) to time.toLong() }.toMap()

    /** Skips damaged lines, for example one cut short by a power failure. */
    private fun <T> parseLines(file: File, parse: (List<String>) -> T): List<T> =
        if (!file.exists()) emptyList() else file.readLines().mapNotNull { runCatching { parse(it.split('\t')) }.getOrNull() }

    /** Starts with the line break, so that a line cut short before it stays on its own; [END] tells a whole line. */
    private fun line(date: LocalDate, record: PriceRecord): String {
        val flight = record.flight
        val fields = listOf(record.checkedAt, date, record.previousReadAt ?: NONE, record.afterGap) +
            (flight?.let { listOf(it.price, it.departure, it.arrival, it.airline) } ?: List(4) { NONE }) + END
        return "\n" + fields.joinToString("\t")
    }

    private fun replace(file: File, text: String) {
        val temporary = File(file.path + ".tmp")
        temporary.writeText(text)
        Files.move(temporary.toPath(), file.toPath(), REPLACE_EXISTING)
    }

    companion object {
        const val CHANGES_FILE = "price-history.txt"
        const val READS_FILE = "price-last-read.txt"
        /** The history of one trip, in a folder of its own whose name is safe for any route. */
        fun of(filesDir: File, trip: Trip): PriceHistory = synchronized(LOCK) {
            moveOldFiles(filesDir)
            PriceHistory(folder(filesDir, trip))
        }

        /** The first version kept a single history. Each move is atomic, so an interrupted one resumes next time. */
        private fun moveOldFiles(filesDir: File) {
            val target = folder(filesDir, Trip.DEFAULT)
            listOf(CHANGES_FILE, READS_FILE).forEach { name ->
                val old = File(filesDir, name)
                val new = File(target, name)
                if (old.exists() && !new.exists()) Files.move(old.toPath(), new.toPath())
            }
        }

        private fun folder(filesDir: File, trip: Trip): File {
            val name = UUID.nameUUIDFromBytes("${trip.route}|${trip.passengers}".toByteArray()).toString()
            return File(filesDir, "history/$name").also { Files.createDirectories(it.toPath()) }
        }

        private const val KEPT_DAYS = 30L
        private const val NONE = "-"
        private const val END = "."
        private const val FIELDS = 9
        private val LOCK = Any()
    }
}

private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM HH:mm").withZone(VIETNAM)

fun formatTime(time: Long): String = TIME.format(Instant.ofEpochMilli(time))
