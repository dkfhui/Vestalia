package com.dkfhui.vestalia.cooks

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.text.format.DateFormat
import com.dkfhui.vestalia.R
import com.dkfhui.vestalia.live.ChartRange
import com.dkfhui.vestalia.live.Cook
import com.dkfhui.vestalia.live.ProbeHistory
import com.dkfhui.vestalia.live.fromFahrenheit
import com.dkfhui.vestalia.live.segments
import com.dkfhui.vestalia.live.temperatureTicks
import com.dkfhui.vestalia.live.thinned
import com.dkfhui.vestalia.live.timeTicks
import com.dkfhui.vestalia.live.timeWindow
import java.time.ZoneId
import java.util.Date
import kotlin.math.roundToInt

private const val WIDTH = 1600
private const val PLOT_HEIGHT = 800f
private const val MARGIN = 60f
private const val AXIS_WIDTH = 110f
private const val LEGEND_ROW = 56f

// The graph's light colors: a file gets looked at on white, whatever the phone's theme.
private val COLORS = listOf(
    0xFF257DE0, 0xFFF47230, 0xFF00B894, 0xFFF2A600, 0xFFEE7FAC, 0xFF008A17, 0xFF6A4CE2, 0xFFEC4647,
).map { it.toInt() }

/** Draws a whole cook as a picture that makes sense on its own. [history] must have points. */
fun graphImage(context: Context, cook: Cook, history: List<ProbeHistory>): Bitmap {
    val window = history.timeWindow(ChartRange.ALL)!!
    val unit = history.firstNotNullOfOrNull { it.unit }
    val symbol = unit?.symbol ?: "°"
    val height = (230f + PLOT_HEIGHT + 90f + history.size * LEGEND_ROW + MARGIN).toInt()
    val bitmap = Bitmap.createBitmap(WIDTH, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawColor(Color.WHITE)

    val text = Paint(Paint.ANTI_ALIAS_FLAG)
    fun write(value: String, x: Float, y: Float, size: Float = 32f, color: Int = Color.DKGRAY, bold: Boolean = false) {
        text.textSize = size
        text.color = color
        text.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        canvas.drawText(value, x, y, text)
    }

    val start = Date(cook.startMillis ?: window.first)
    val date = DateFormat.getMediumDateFormat(context).format(start)
    val time = DateFormat.getTimeFormat(context).format(start)
    write(cook.title.ifEmpty { context.getString(R.string.cooks_untitled) }, MARGIN, 100f, 60f, Color.BLACK, true)
    write("$date, $time", MARGIN, 160f, 36f)

    val temperatures = history.map { probe -> probe.points.map { unit.fromFahrenheit(it.fahrenheit) } }
    val ticks = temperatureTicks(temperatures.minOf { it.min() }, temperatures.maxOf { it.max() })
    val left = MARGIN + AXIS_WIDTH
    val right = WIDTH - MARGIN
    val top = 230f
    val bottom = top + PLOT_HEIGHT
    fun x(millis: Long) =
        left + (right - left) * ((millis - window.first).toDouble() / (window.last - window.first)).toFloat()
    fun y(value: Double) = bottom - PLOT_HEIGHT * ((value - ticks.first()) / (ticks.last() - ticks.first())).toFloat()

    val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    line.color = Color.LTGRAY
    line.strokeWidth = 2f
    ticks.forEach {
        canvas.drawLine(left, y(it.toDouble()), right, y(it.toDouble()), line)
        write("$it°", MARGIN, y(it.toDouble()) + 11f)
    }
    val timeFormat = DateFormat.getTimeFormat(context)
    timeTicks(window, maxCount = 7, ZoneId.systemDefault()).forEach {
        val label = timeFormat.format(Date(it))
        text.textSize = 32f
        val width = text.measureText(label)
        write(label, (x(it) - width / 2).coerceIn(left, right - width), bottom + 50f)
    }

    val free = ((1..COLORS.size) - history.mapNotNull { it.channel }.toSet()).iterator()
    val colors = history.map { COLORS[((it.channel ?: if (free.hasNext()) free.next() else 1) - 1).mod(COLORS.size)] }
    line.strokeWidth = 5f
    history.forEachIndexed { index, probe ->
        line.color = colors[index]
        probe.points.segments().forEach { segment ->
            val path = Path()
            segment.thinned(window, slices = 700).forEachIndexed { i, point ->
                val px = x(point.atMillis)
                val py = y(unit.fromFahrenheit(point.fahrenheit))
                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            // A lone reading still shows, as a dot.
            if (segment.size == 1) path.rLineTo(0.1f, 0f)
            canvas.drawPath(path, line)
        }
    }

    val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    history.forEachIndexed { index, probe ->
        val rowY = bottom + 120f + index * LEGEND_ROW
        dot.color = colors[index]
        canvas.drawCircle(MARGIN + 12f, rowY - 12f, 12f, dot)
        val values = temperatures[index]
        write(
            context.getString(
                R.string.graph_legend,
                probe.label,
                "${values.min().roundToInt()}$symbol",
                "${values.max().roundToInt()}$symbol",
                "${values.last().roundToInt()}$symbol",
            ),
            MARGIN + 44f,
            rowY,
        )
    }
    return bitmap
}
