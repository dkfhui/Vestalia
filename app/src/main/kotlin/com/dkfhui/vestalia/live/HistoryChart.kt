package com.dkfhui.vestalia.live

import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.dkfhui.vestalia.R
import java.time.ZoneId
import java.util.Date
import kotlin.math.roundToInt

private const val DAY_MILLIS = 24 * 60 * 60_000L

// In this order, neighbouring colors stay distinct for people with color blindness.
private val LIGHT_COLORS = listOf(
    Color(0xFF257DE0), Color(0xFFF47230), Color(0xFF00B894), Color(0xFFF2A600),
    Color(0xFFEE7FAC), Color(0xFF008A17), Color(0xFF6A4CE2), Color(0xFFEC4647),
)
private val DARK_COLORS = listOf(
    Color(0xFF338CED), Color(0xFFE76624), Color(0xFF00A888), Color(0xFFD28E05),
    Color(0xFFE24D8B), Color(0xFF0AAC23), Color(0xFF9887EF), Color(0xFFEB6263),
)

/** A channel keeps its color whichever other probes are plugged in. */
@Composable
fun channelColor(channel: Int): Color {
    val colors = if (isSystemInDarkTheme()) DARK_COLORS else LIGHT_COLORS
    return colors[(channel - 1).mod(colors.size)]
}

/** The temperatures of all probes over time. Tap or drag sideways to read off a moment. */
@Composable
fun HistoryChart(history: List<ProbeHistory>, status: HistoryStatus, modifier: Modifier = Modifier) {
    var range by rememberSaveable { mutableStateOf(ChartRange.ALL) }
    var selectedMillis by rememberSaveable { mutableStateOf<Long?>(null) }
    val window = remember(history, range) { history.timeWindow(range) }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (window != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChartRange.entries.forEach {
                    FilterChip(
                        selected = it == range,
                        onClick = { range = it },
                        label = {
                            Text(
                                stringResource(
                                    when (it) {
                                        ChartRange.HOUR -> R.string.chart_hour
                                        ChartRange.FOUR_HOURS -> R.string.chart_four_hours
                                        ChartRange.ALL -> R.string.chart_all
                                    },
                                ),
                            )
                        },
                    )
                }
            }
            val selected = selectedMillis?.takeIf { it in window }
            val colors = seriesColors(history)
            Plot(history, colors, window, selected, onSelect = { selectedMillis = it })
            Legend(history, colors, selected)
        }
        val note = when {
            status == HistoryStatus.LOADING -> R.string.chart_loading
            status == HistoryStatus.FAILED -> R.string.chart_failed
            window == null -> R.string.chart_empty
            else -> null
        }
        note?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun seriesColors(history: List<ProbeHistory>): List<Color> {
    val free = ((1..LIGHT_COLORS.size) - history.mapNotNull { it.channel }.toSet()).iterator()
    val slots = history.map { it.channel ?: if (free.hasNext()) free.next() else 1 }
    return slots.map { channelColor(it) }
}

@Composable
private fun Legend(history: List<ProbeHistory>, colors: List<Color>, selectedMillis: Long?) {
    val context = LocalContext.current
    val timeFormat = DateFormat.getTimeFormat(context)
    val dateFormat = DateFormat.getMediumDateFormat(context)
    // In a cook longer than a day, the time alone could be either day.
    val long = history.timeWindow(ChartRange.ALL)?.let { it.last - it.first > DAY_MILLIS } == true
    Text(
        selectedMillis?.let {
            val time = timeFormat.format(Date(it))
            if (long) "${dateFormat.format(Date(it))}, $time" else time
        } ?: stringResource(R.string.chart_hint),
        style = MaterialTheme.typography.bodySmall,
    )
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        history.forEachIndexed { index, probe ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ColorDot(colors[index])
                Text(probe.label, style = MaterialTheme.typography.bodyMedium)
                if (selectedMillis != null) {
                    val point = remember(probe, selectedMillis) { probe.points.nearest(selectedMillis) }
                    Text(
                        point?.let { formatTemperature(it.fahrenheit, probe.unit) } ?: "–",
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }
        }
    }
}

@Composable
fun ColorDot(color: Color) = Box(Modifier.size(10.dp).background(color, CircleShape))

private fun formatTemperature(fahrenheit: Double, unit: TemperatureUnit?) =
    "${unit.fromFahrenheit(fahrenheit).roundToInt()}${unit?.symbol ?: "°"}"

@Composable
private fun Plot(
    history: List<ProbeHistory>,
    colors: List<Color>,
    window: LongRange,
    selectedMillis: Long?,
    onSelect: (Long?) -> Unit,
) {
    val unit = history.firstNotNullOfOrNull { it.unit }
    val lines = remember(history, window, unit) {
        history.map { probe ->
            probe.points.filter { it.atMillis in window }.segments().map { segment ->
                segment.thinned(window).map { it.atMillis to unit.fromFahrenheit(it.fahrenheit) }
            }
        }
    }
    val yTicks = remember(lines) {
        val values = lines.flatten().flatten().map { it.second }
        temperatureTicks(values.min(), values.max())
    }
    val context = LocalContext.current
    val timeFormat = remember(context) { DateFormat.getTimeFormat(context) }
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val yLabels = yTicks.map { measurer.measure("$it°", labelStyle) }
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val cursorColor = MaterialTheme.colorScheme.onSurfaceVariant
    val surface = MaterialTheme.colorScheme.surface
    val currentWindow by rememberUpdatedState(window)
    val currentSelection by rememberUpdatedState(selectedMillis)
    val axisWidth = yLabels.maxOf { it.size.width } + 16

    val summary = history.zip(lines).filter { it.second.isNotEmpty() }.map { (probe, segments) ->
        val values = segments.flatten().map { it.second.roundToInt() }
        stringResource(R.string.chart_summary, probe.label, values.min(), values.max(), values.last())
    }.joinToString(" ")

    fun timeAt(x: Float, width: Int): Long {
        val fraction = ((x - axisWidth) / (width - axisWidth)).coerceIn(0f, 1f)
        return currentWindow.first + ((currentWindow.last - currentWindow.first) * fraction.toDouble()).toLong()
    }

    Canvas(
        Modifier
            .fillMaxWidth()
            .height(240.dp)
            .testTag("plot")
            .semantics { contentDescription = summary }
            .pointerInput(axisWidth) {
                // A second tap puts the reading away.
                detectTapGestures { onSelect(if (currentSelection == null) timeAt(it.x, size.width) else null) }
            }
            .pointerInput(axisWidth) {
                detectHorizontalDragGestures { change, _ -> onSelect(timeAt(change.position.x, size.width)) }
            },
    ) {
        val left = axisWidth.toFloat()
        val labelHeight = yLabels.first().size.height
        val top = labelHeight / 2f
        val bottom = size.height - labelHeight - 6.dp.toPx()
        // Room for half a dot, so that the newest reading isn't cut off.
        val right = size.width - 5.dp.toPx()
        fun x(millis: Long) =
            left + (right - left) * ((millis - window.first).toDouble() / (window.last - window.first)).toFloat()
        fun y(value: Double) =
            bottom - (bottom - top) * ((value - yTicks.first()) / (yTicks.last() - yTicks.first())).toFloat()

        yTicks.forEachIndexed { index, tick ->
            val lineY = y(tick.toDouble())
            drawLine(gridColor, Offset(left, lineY), Offset(right, lineY), 1.dp.toPx())
            val label = yLabels[index]
            drawText(label, topLeft = Offset(left - 8 - label.size.width, lineY - label.size.height / 2f))
        }
        timeTicks(window, maxCount = 4, ZoneId.systemDefault()).forEach { time ->
            val label = measurer.measure(timeFormat.format(Date(time)), labelStyle)
            val labelX = (x(time) - label.size.width / 2f).coerceIn(left, size.width - label.size.width)
            drawText(label, topLeft = Offset(labelX, size.height - labelHeight))
        }

        selectedMillis?.let { drawLine(cursorColor, Offset(x(it), top), Offset(x(it), bottom), 1.dp.toPx()) }

        fun dot(color: Color, center: Offset) {
            drawCircle(surface, 6.dp.toPx(), center)
            drawCircle(color, 4.dp.toPx(), center)
        }
        lines.forEachIndexed { index, segments ->
            segments.forEach { segment ->
                val path = Path()
                segment.forEachIndexed { i, (time, value) ->
                    if (i == 0) path.moveTo(x(time), y(value)) else path.lineTo(x(time), y(value))
                }
                drawPath(path, colors[index], style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                if (segment.size == 1) drawCircle(colors[index], 2.dp.toPx(), Offset(x(segment[0].first), y(segment[0].second)))
            }
        }
        history.forEachIndexed { index, probe ->
            val point = if (selectedMillis != null) {
                probe.points.nearest(selectedMillis)
            } else {
                probe.points.last()
            }
            if (point != null && point.atMillis in window) {
                dot(colors[index], Offset(x(point.atMillis), y(unit.fromFahrenheit(point.fahrenheit))))
            }
        }
    }
}
