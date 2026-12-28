package vn.sanve.be

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs

/** Step line of the cheapest price of one flight date against check time. */
class PriceChartView(context: Context, attrs: AttributeSet) : View(context, attrs) {
    private val dp = resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private val font = resources.getFont(R.font.be_vietnam_regular)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.text)
        textSize = sp(14f)
        typeface = font
    }
    private val axisText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.text_secondary)
        textSize = sp(12f)
        typeface = font
    }
    private val grid = Paint().apply {
        color = context.getColor(R.color.text_secondary)
        alpha = 50
        strokeWidth = 1f
    }
    private val dashed = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.threshold)
        strokeWidth = 1.5f * dp
        style = Paint.Style.STROKE
        pathEffect = DashPathEffect(floatArrayOf(6 * dp, 4 * dp), 0f)
    }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.accent)
        strokeWidth = 2 * dp
        strokeCap = Paint.Cap.ROUND
    }
    private val surface = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.surface) }
    private val crosshair = Paint().apply {
        color = context.getColor(R.color.text_secondary)
        strokeWidth = dp
    }

    private val readoutHeight = text.fontSpacing + axisText.fontSpacing + 8 * dp
    private val plot = RectF()
    private var history: DateHistory? = null
    private var threshold = 0L
    private lateinit var prices: Axis
    private lateinit var times: Axis
    private var touchedAt: Long? = null
    private var downX = 0f
    private var downY = 0f

    /** [history] must contain at least one flight. */
    fun show(history: DateHistory, threshold: Long) {
        if (history.date != this.history?.date) touchedAt = null
        this.history = history
        this.threshold = threshold
        prices = priceAxis(history.records.mapNotNull { it.flight?.price }, threshold)
        times = timeAxis(history.records.first().checkedAt, history.lastReadAt)
        contentDescription = context.getString(R.string.chart_description, formatPrice(threshold))
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val history = history ?: return
        plot.set(
            prices.ticks.maxOf { axisText.measureText(it.label) } + 8 * dp,
            readoutHeight + 6 * dp,
            width - 6 * dp,
            height - axisText.fontSpacing - 6 * dp,
        )
        drawAxes(canvas)
        val segments = segments(history)
        drawThreshold(canvas, segments)
        segments.forEach { canvas.drawLine(it.left, it.top, it.right, it.bottom, line) }
        history.changes.filter { it.kind in DOTTED }.forEach {
            drawDot(canvas, x(it.record.checkedAt), y(it.record.flight!!.price))
        }
        drawReadout(canvas, history)
    }

    private fun drawAxes(canvas: Canvas) {
        prices.ticks.forEach {
            val y = y(it.value)
            canvas.drawLine(plot.left, y, plot.right, y, grid)
            canvas.drawText(it.label, plot.left - 8 * dp - axisText.measureText(it.label), y + axisText.textSize / 3, axisText)
        }
        times.ticks.forEach {
            val width = axisText.measureText(it.label)
            val left = (x(it.value) - width / 2).coerceIn(plot.left, plot.right - width)
            canvas.drawText(it.label, left, height - axisText.descent(), axisText)
        }
    }

    /** Horizontal while a price holds, vertical where it changes; nothing without flights or without checks. */
    private fun segments(history: DateHistory): List<RectF> {
        val spans = history.spans
        val steps = spans.zipWithNext().filter { (before, after) -> before.to == after.from }
        // A single read between two gaps has no duration, but must still be seen.
        return spans.map {
            val extra = if (it.from == it.to) 3 * dp else 0f
            RectF(x(it.from) - extra, y(it.price), x(it.to) + extra, y(it.price))
        } +
            steps.map { (before, after) -> RectF(x(after.from), y(before.price), x(after.from), y(after.price)) }
    }

    private fun drawThreshold(canvas: Canvas, segments: List<RectF>) {
        val y = y(threshold)
        canvas.drawLine(plot.left, y, plot.right, y, dashed)

        val label = context.getString(R.string.chart_threshold, formatPrice(threshold))
        val width = axisText.measureText(label)
        val height = axisText.fontSpacing
        val lines = segments.map { segment -> RectF(segment).apply { sort(); inset(-6 * dp, -6 * dp) } }
        val places = listOf(plot.right - width, plot.left).flatMap { left ->
            listOf(y - height - 3 * dp, y + 3 * dp).map { top -> RectF(left, top, left + width, top + height) }
        }.filter { it.top >= plot.top && it.bottom <= plot.bottom }
        val place = places.firstOrNull { place -> lines.none { RectF.intersects(it, place) } } ?: places.first()
        canvas.drawRect(place, surface)
        canvas.drawText(label, place.left, place.bottom - axisText.descent(), axisText)
    }

    private fun drawDot(canvas: Canvas, x: Float, y: Float) {
        canvas.drawCircle(x, y, 6 * dp, surface)
        canvas.drawCircle(x, y, 4 * dp, line)
    }

    private fun drawReadout(canvas: Canvas, history: DateHistory) {
        val firstLine = -text.ascent()
        val secondLine = text.fontSpacing - axisText.ascent()
        val time = touchedAt?.coerceIn(history.records.first().checkedAt, history.lastReadAt)
        if (time == null) {
            canvas.drawText(context.getString(R.string.chart_hint), 0f, firstLine, axisText)
            return
        }
        canvas.drawLine(x(time), plot.top, x(time), plot.bottom, crosshair)
        if (history.isUnchecked(time)) {
            canvas.drawText(formatTime(time), 0f, firstLine, text)
            canvas.drawText(context.getString(R.string.chart_unchecked), 0f, secondLine, axisText)
            return
        }
        val record = history.at(time)
        val flight = record.flight
        val price = flight?.let { formatPrice(it.price) } ?: context.getString(R.string.no_fare)
        val since = context.getString(R.string.chart_since, formatTime(record.checkedAt))
        canvas.drawText("${formatTime(time)}  $price", 0f, firstLine, text)
        canvas.drawText(listOfNotNull(flight?.let { "${it.departure} ${it.airline}" }, since).joinToString(", "), 0f, secondLine, axisText)
        if (flight != null) drawDot(canvas, x(time), y(flight.price))
    }

    @SuppressLint("ClickableViewAccessibility") // Nothing to click; the list below the chart is the text alternative.
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val history = history ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
            }
            // Only a sideways drag belongs to the chart; the page keeps scrolling up and down.
            MotionEvent.ACTION_MOVE -> if (abs(event.x - downX) > touchSlop && abs(event.x - downX) > abs(event.y - downY)) {
                parent.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_CANCEL -> {
                touchedAt = null
                invalidate()
                return true
            }
        }
        val nearest = history.records.flatMap { listOfNotNull(it.checkedAt, it.previousReadAt?.takeIf { _ -> it.afterGap }) }
            .minBy { abs(x(it) - event.x) }
        touchedAt = if (abs(x(nearest) - event.x) < 12 * dp) nearest else timeAt(event.x)
        invalidate()
        return true
    }

    private fun x(time: Long) = plot.left + times.fraction(time) * plot.width()

    private fun y(price: Long) = plot.bottom - prices.fraction(price) * plot.height()

    private fun timeAt(x: Float) = times.min + ((x - plot.left).toDouble() / plot.width() * (times.max - times.min)).toLong()

    private fun sp(size: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, size, resources.displayMetrics)

    private companion object {
        val DOTTED = setOf(ChangeKind.NEW, ChangeKind.CHEAPER, ChangeKind.DEARER)
    }
}
