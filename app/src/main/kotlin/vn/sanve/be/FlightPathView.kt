package vn.sanve.be

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.util.AttributeSet
import android.view.View
import kotlin.math.atan2

/** A plane flying from the origin to the destination; it lands when the next check starts. */
class FlightPathView(context: Context, attrs: AttributeSet) : View(context, attrs) {
    private val dp = resources.displayMetrics.density
    private val plane = context.getDrawable(R.drawable.ic_flight)!!.mutate()
    private val ahead = stroke(R.color.on_hero_secondary).apply {
        pathEffect = DashPathEffect(floatArrayOf(2 * dp, 6 * dp), 0f)
    }
    private val flown = stroke(R.color.on_hero)
    private val airport = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.on_hero) }
    private val path = Path()
    private val flownPath = Path()
    private val measure = PathMeasure()
    private val position = FloatArray(2)
    private val direction = FloatArray(2)

    /** From 0 to 1. */
    var progress = 0f
        set(value) {
            field = value.coerceIn(0f, 1f)
            invalidate()
        }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        val ground = height - 8 * dp
        path.reset()
        path.moveTo(PLANE / 2 * dp, ground)
        path.quadTo(width / 2f, -ground + PLANE * dp, width - PLANE / 2 * dp, ground)
        measure.setPath(path, false)
    }

    override fun onDraw(canvas: Canvas) {
        val distance = measure.length * progress
        measure.getPosTan(distance, position, direction)
        flownPath.reset()
        measure.getSegment(0f, distance, flownPath, true)

        canvas.drawPath(path, ahead)
        canvas.drawPath(flownPath, flown)
        floatArrayOf(PLANE / 2 * dp, width - PLANE / 2 * dp).forEach { canvas.drawCircle(it, height - 8 * dp, 4 * dp, airport) }

        val half = (PLANE / 2 * dp).toInt()
        canvas.translate(position[0], position[1])
        // The icon points up.
        canvas.rotate(Math.toDegrees(atan2(direction[1], direction[0]).toDouble()).toFloat() + 90)
        plane.setBounds(-half, -half, half, half)
        plane.draw(canvas)
    }

    private fun stroke(colorId: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(colorId)
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 2 * dp
    }

    private companion object {
        const val PLANE = 28f
    }
}
