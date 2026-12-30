package com.dkfhui.vestalia.live

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.AlertDialog as MaterialAlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.dkfhui.vestalia.R
import com.dkfhui.vestalia.VestaliaTheme
import com.dkfhui.vestalia.alerts.ProbeAlert
import com.dkfhui.vestalia.alerts.isBatteryLow
import com.dkfhui.vestalia.alerts.isRising
import com.dkfhui.vestalia.alerts.waiting
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.roundToInt

/** The temperature alerts, and what the dashboard can do with them. */
class AlertControls(
    val alerts: List<ProbeAlert> = emptyList(),
    val onSet: (channel: Int, target: Double, unit: TemperatureUnit, current: Double?) -> Unit = { _, _, _, _ -> },
    val onRemove: (channel: Int) -> Unit = {},
    val onSetRange: (channel: Int, low: Double, high: Double, byMargin: Boolean, unit: TemperatureUnit, current: Double?) -> Unit =
        { _, _, _, _, _, _ -> },
    val notificationsBlocked: Boolean = false,
    val onOpenNotificationSettings: () -> Unit = {},
    val lockScreen: Boolean = false,
    val onLockScreen: (Boolean) -> Unit = {},
)

@Composable
fun LiveScreen(
    state: LiveState,
    onSignOut: () -> Unit,
    onPastCooks: () -> Unit,
    alerts: AlertControls = AlertControls(),
) {
    // Ticks so that the age of the readings stays current between fetches.
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(1_000)
        }
    }
    LiveScreen(state, onSignOut, onPastCooks, now, alerts)
}

@Composable
fun LiveScreen(
    state: LiveState,
    onSignOut: () -> Unit,
    onPastCooks: () -> Unit,
    nowMillis: Long,
    alerts: AlertControls = AlertControls(),
) {
    Surface(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.safeDrawingPadding()) {
            Row(
                modifier = Modifier.padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.live_title),
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onPastCooks) { Text(stringResource(R.string.live_past_cooks)) }
                TextButton(onClick = onSignOut) { Text(stringResource(R.string.live_sign_out)) }
            }
            when (state) {
                LiveState.Loading -> Centered {
                    CircularProgressIndicator()
                    Text(stringResource(R.string.live_loading))
                }

                is LiveState.Error -> Centered {
                    Text(
                        stringResource(R.string.live_error_title),
                        style = MaterialTheme.typography.titleLarge,
                        textAlign = TextAlign.Center,
                    )
                    Text(state.message, textAlign = TextAlign.Center)
                    Text(
                        stringResource(R.string.live_retrying),
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center,
                    )
                }

                is LiveState.Content -> Readings(state, nowMillis, alerts)
            }
        }
    }
}

@Composable
private fun Centered(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) { content() }
}

@Composable
private fun Readings(state: LiveState.Content, nowMillis: Long, controls: AlertControls) {
    val stale = state.isStale(nowMillis)
    var editing by rememberSaveable { mutableStateOf<Int?>(null) }
    state.probes.find { it.channel == editing }?.let { probe ->
        AlertDialog(
            probe,
            // With no reading, go by what the other probes read in.
            unit = probe.unit ?: state.probes.firstNotNullOfOrNull { it.unit } ?: TemperatureUnit.FAHRENHEIT,
            alert = controls.alerts.find { it.channel == probe.channel },
            controls = controls,
            onDismiss = { editing = null },
        )
    }
    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (stale) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(stringResource(R.string.live_stale), style = MaterialTheme.typography.titleMedium)
                        state.refreshError?.let { Text(it) }
                    }
                }
            }
        }
        if (isBatteryLow(state.battery)) {
            item { LowBattery(state.battery!!) }
        }
        if (controls.notificationsBlocked && (controls.lockScreen || controls.alerts.waiting().isNotEmpty())) {
            item { NotificationsBlocked(controls.onOpenNotificationSettings) }
        }
        item { HistoryChart(state.history, state.historyStatus) }
        if (state.probes.isEmpty()) {
            item { Text(stringResource(R.string.live_no_probes)) }
        }
        items(state.probes, key = { it.channel }) { probe ->
            val alert = controls.alerts.find { it.channel == probe.channel }
            val estimate = alert?.takeUnless { it.reached || stale }?.let {
                val points = state.history.find { history -> history.channel == probe.channel }?.points.orEmpty()
                millisToTarget(points, it.targetFahrenheit, it.rising, nowMillis)
            }
            ProbeCard(probe, stale, alert, estimate, onEditAlert = { editing = probe.channel })
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.live_lock_screen), modifier = Modifier.weight(1f).padding(end = 12.dp))
                Switch(checked = controls.lockScreen, onCheckedChange = controls.onLockScreen)
            }
        }
        item {
            val newest = state.probes.mapNotNull { it.readAtMillis }.maxOrNull() ?: state.fetchedAtMillis
            val updated = stringResource(R.string.live_updated, age(nowMillis - newest))
            val battery = state.battery?.let { stringResource(R.string.live_battery, (it * 100).roundToInt()) }
            Text(
                listOfNotNull(updated, battery).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun ProbeCard(
    probe: ProbeReading,
    stale: Boolean,
    alert: ProbeAlert?,
    millisLeft: Long?,
    onEditAlert: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // The color of this probe's line in the graph.
                    ColorDot(channelColor(probe.channel))
                    Text(probe.label, style = MaterialTheme.typography.titleLarge)
                }
                Text(
                    stringResource(R.string.live_channel, probe.channel),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Spacer(Modifier.width(12.dp))
            val temperature = probe.temperature
            if (temperature == null) {
                Text(stringResource(R.string.live_no_reading), style = MaterialTheme.typography.bodyLarge)
            } else {
                Text(
                    "${temperature.roundToInt()}${probe.unit?.symbol ?: "°"}",
                    style = MaterialTheme.typography.displayMedium,
                    // Old numbers are faded so they aren't read as current.
                    modifier = Modifier.alpha(if (stale) 0.45f else 1f),
                )
            }
        }
        AlertRow(probe, alert, millisLeft, onEditAlert)
    }
}

@Composable
private fun AlertRow(probe: ProbeReading, alert: ProbeAlert?, millisLeft: Long?, onEdit: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (alert == null) {
            Spacer(Modifier.weight(1f))
        } else {
            fun shown(fahrenheit: Double) =
                "${probe.unit.fromFahrenheit(fahrenheit).roundToInt()}${probe.unit?.symbol ?: "°"}"
            val range = alert.range
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    if (range != null) {
                        stringResource(
                            if (alert.reached) R.string.alert_range_out else R.string.alert_range,
                            shown(range.low),
                            shown(range.high),
                        )
                    } else {
                        stringResource(
                            when {
                                alert.reached -> R.string.alert_reached
                                alert.rising -> R.string.alert_waiting_rising
                                else -> R.string.alert_waiting_falling
                            },
                            shown(alert.targetFahrenheit),
                        )
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (alert.reached) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                )
                millisLeft?.let { Text(timeLeft(it), style = MaterialTheme.typography.bodySmall) }
            }
        }
        TextButton(onClick = onEdit) {
            Text(stringResource(if (alert == null) R.string.alert_set else R.string.alert_change))
        }
    }
}

/** The ways of saying what to alert at. */
private enum class AlertKind { REACHES, LOW_AND_HIGH, TARGET_AND_MARGIN }

@Composable
private fun AlertDialog(
    probe: ProbeReading,
    unit: TemperatureUnit,
    alert: ProbeAlert?,
    controls: AlertControls,
    onDismiss: () -> Unit,
) {
    val range = alert?.range
    fun degrees(fahrenheit: Double) = unit.fromFahrenheit(fahrenheit).roundToInt().toString()
    var kind by rememberSaveable {
        mutableStateOf(
            when {
                range == null -> AlertKind.REACHES
                range.byMargin -> AlertKind.TARGET_AND_MARGIN
                else -> AlertKind.LOW_AND_HIGH
            },
        )
    }
    var target by rememberSaveable {
        mutableStateOf(alert?.let { degrees(range?.target ?: it.targetFahrenheit) }.orEmpty())
    }
    var low by rememberSaveable { mutableStateOf(range?.let { degrees(it.low) }.orEmpty()) }
    var high by rememberSaveable { mutableStateOf(range?.let { degrees(it.high) }.orEmpty()) }
    // A margin is a difference, so it converts without the 32 degrees between the scales.
    var margin by rememberSaveable {
        mutableStateOf(
            range?.let { (if (unit == TemperatureUnit.CELSIUS) it.margin * 5 / 9 else it.margin).roundToInt().toString() }
                .orEmpty(),
        )
    }
    val current = probe.temperature?.let { unit.fromFahrenheit(probe.unit.toFahrenheit(it)) }
    val reaches = temperatureIn(target)
    // The ends of the range that has been typed, once it makes sense.
    val ends: Pair<Double, Double>? = when (kind) {
        AlertKind.REACHES -> null
        AlertKind.LOW_AND_HIGH -> {
            val from = temperatureIn(low)
            val to = temperatureIn(high)
            if (from != null && to != null && from < to) from to to else null
        }
        AlertKind.TARGET_AND_MARGIN -> {
            val either = temperatureIn(margin)?.takeIf { it > 0 }
            if (reaches != null && either != null) reaches - either to reaches + either else null
        }
    }
    MaterialAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.alert_dialog_title, probe.label)) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AlertKind.entries.forEach {
                        FilterChip(
                            selected = it == kind,
                            onClick = { kind = it },
                            label = {
                                Text(
                                    stringResource(
                                        when (it) {
                                            AlertKind.REACHES -> R.string.alert_kind_reaches
                                            AlertKind.LOW_AND_HIGH -> R.string.alert_kind_low_high
                                            AlertKind.TARGET_AND_MARGIN -> R.string.alert_kind_margin
                                        },
                                    ),
                                )
                            },
                        )
                    }
                }
                when (kind) {
                    AlertKind.REACHES ->
                        TemperatureField(R.string.alert_dialog_field, unit, target) { target = it }
                    AlertKind.LOW_AND_HIGH -> {
                        TemperatureField(R.string.alert_dialog_low, unit, low) { low = it }
                        TemperatureField(R.string.alert_dialog_high, unit, high) { high = it }
                    }
                    AlertKind.TARGET_AND_MARGIN -> {
                        TemperatureField(R.string.alert_dialog_field, unit, target) { target = it }
                        TemperatureField(R.string.alert_dialog_margin, unit, margin) { margin = it }
                    }
                }
                // Says what will happen, before the alert is saved.
                if (kind == AlertKind.REACHES && reaches != null) {
                    Text(
                        stringResource(
                            if (isRising(current, reaches)) {
                                R.string.alert_waiting_rising
                            } else {
                                R.string.alert_waiting_falling
                            },
                            "${reaches.roundToInt()}${unit.symbol}",
                        ),
                    )
                }
                ends?.let { (from, to) ->
                    Text(
                        stringResource(
                            R.string.alert_range_explained,
                            "${from.roundToInt()}${unit.symbol}",
                            "${to.roundToInt()}${unit.symbol}",
                        ),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = if (kind == AlertKind.REACHES) reaches != null else ends != null,
                onClick = {
                    if (kind == AlertKind.REACHES) {
                        reaches?.let { controls.onSet(probe.channel, it, unit, current) }
                    } else {
                        ends?.let { (from, to) ->
                            val byMargin = kind == AlertKind.TARGET_AND_MARGIN
                            controls.onSetRange(probe.channel, from, to, byMargin, unit, current)
                        }
                    }
                    onDismiss()
                },
            ) { Text(stringResource(R.string.alert_dialog_save)) }
        },
        dismissButton = {
            Row {
                if (alert != null) {
                    TextButton(
                        onClick = {
                            controls.onRemove(probe.channel)
                            onDismiss()
                        },
                    ) { Text(stringResource(R.string.alert_dialog_remove)) }
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.alert_dialog_cancel)) }
            }
        },
    )
}

private fun temperatureIn(text: String) = text.replace(',', '.').toDoubleOrNull()?.takeIf { it in TARGET_RANGE }

@Composable
private fun TemperatureField(label: Int, unit: TemperatureUnit, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(label, unit.symbol)) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        singleLine = true,
    )
}

/** Rounded to 5 minutes past the first hour, since it is only a guess. */
@Composable
private fun timeLeft(millis: Long): String {
    val minutes = ((millis + 30_000) / 60_000).coerceAtLeast(1)
    if (minutes < 60) return stringResource(R.string.estimate_minutes, minutes)
    val rounded = (minutes + 2) / 5 * 5
    return stringResource(R.string.estimate_hours, rounded / 60, rounded % 60)
}

@Composable
private fun LowBattery(battery: Double) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            stringResource(R.string.battery_low, (battery * 100).roundToInt()),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(16.dp),
        )
    }
}

@Composable
private fun NotificationsBlocked(onOpenSettings: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(stringResource(R.string.alert_blocked), style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = onOpenSettings) { Text(stringResource(R.string.alert_blocked_open)) }
        }
    }
}

/** Anything outside this is a typing mistake, in either unit. */
private val TARGET_RANGE = -50.0..1000.0

private fun age(millis: Long): String {
    val seconds = (millis / 1_000).coerceAtLeast(0)
    return if (seconds < 60) {
        String.format(Locale.getDefault(), "%d s", seconds)
    } else {
        String.format(Locale.getDefault(), "%d min", seconds / 60)
    }
}

@Preview
@Composable
private fun LiveScreenPreview() {
    VestaliaTheme {
        LiveScreen(
            LiveState.Content(
                listOf(ProbeReading(1, "Pit", 225.0, TemperatureUnit.FAHRENHEIT, 0L)),
                fetchedAtMillis = 0L,
            ),
            onSignOut = {},
            onPastCooks = {},
            nowMillis = 5_000L,
        )
    }
}
