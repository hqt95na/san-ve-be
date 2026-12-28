package vn.sanve.be

import java.time.Instant
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.math.abs

data class Tick(val value: Long, val label: String)

data class Axis(val min: Long, val max: Long, val ticks: List<Tick>) {
    /** Position of [value] between [min] and [max], from 0 to 1. */
    fun fraction(value: Long): Float = ((value - min).toDouble() / (max - min)).toFloat()
}

/** Covers the prices and the threshold with some room, and does not start at zero. */
fun priceAxis(prices: List<Long>, threshold: Long): Axis {
    val low = minOf(prices.min(), threshold)
    val high = maxOf(prices.max(), threshold)
    val padding = maxOf((high - low) / 8, MIN_PRICE_PADDING)
    val min = low - padding
    val max = high + padding
    val (step, values) = PRICE_STEPS.map { it to multiples(it, min, max) }.minBy { (_, values) -> abs(values.size - 4) }
    val decimals = (0..3).first { step % (MILLION / POWERS[it]) == 0L }
    return Axis(min, max, values.map { Tick(it, shortPrice(it, decimals)) })
}

private fun shortPrice(price: Long, decimals: Int): String {
    val scaled = price * POWERS[decimals] / MILLION
    val fraction = (scaled % POWERS[decimals]).toString().padStart(decimals, '0').trimEnd('0')
    return "${scaled / POWERS[decimals]}${if (fraction.isEmpty() || decimals == 0) "" else ",$fraction"}tr"
}

/** Covers [first] to [last], and at least an hour so that a single check is shown in context. */
fun timeAxis(first: Long, last: Long): Axis {
    val padding = maxOf((last - first) / 25, (HOUR - (last - first)) / 2)
    val min = first - padding
    val max = last + padding
    val offset = VIETNAM.rules.getOffset(Instant.ofEpochMilli(first)).totalSeconds * 1_000L
    val values = TIME_STEPS.map { step -> multiples(step, min + offset, max + offset).map { it - offset } }
        .firstOrNull { it.size <= MAX_TIME_TICKS && it.isNotEmpty() } ?: listOf(last)
    return Axis(min, max, values.map { Tick(it, shortTime(it)) })
}

private fun shortTime(time: Long): String {
    val local = Instant.ofEpochMilli(time).atZone(VIETNAM)
    return local.format(if (local.toLocalTime() == LocalTime.MIDNIGHT) DAY else HOUR_OF_DAY)
}

private fun multiples(step: Long, min: Long, max: Long): List<Long> =
    (Math.ceilDiv(min, step)..Math.floorDiv(max, step)).map { it * step }

private const val MILLION = 1_000_000L
private const val MIN_PRICE_PADDING = 50_000L
private const val MAX_TIME_TICKS = 4
private const val HOUR = 3_600_000L
private val POWERS = listOf(1L, 10L, 100L, 1_000L)
private val PRICE_STEPS = generateSequence(10_000L) { it * 10 }.takeWhile { it <= 100 * MILLION }
    .flatMap { listOf(it, it * 2, it * 5 / 2, it * 5) }.toList()
private val TIME_STEPS = listOf(HOUR / 4, HOUR / 2) + listOf(1, 2, 3, 6, 12, 24, 48, 96, 168, 336, 672, 1344).map { it * HOUR }
private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM")
private val HOUR_OF_DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
