package com.dkfhui.vestalia.live

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
    val notificationsBlocked: Boolean = false,
    val onOpenNotificationSettings: () -> Unit = {},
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
        if (controls.notificationsBlocked && controls.alerts.waiting().isNotEmpty()) {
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
            val newest = state.probes.mapNotNull { it.readAtMillis }.maxOrNull() ?: state.fetchedAtMillis
            Text(
                stringResource(R.string.live_updated, age(nowMillis - newest)),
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
            val target = "${probe.unit.fromFahrenheit(alert.targetFahrenheit).roundToInt()}${probe.unit?.symbol ?: "°"}"
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    stringResource(
                        when {
                            alert.reached -> R.string.alert_reached
                            alert.rising -> R.string.alert_waiting_rising
                            else -> R.string.alert_waiting_falling
                        },
                        target,
                    ),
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

@Composable
private fun AlertDialog(
    probe: ProbeReading,
    unit: TemperatureUnit,
    alert: ProbeAlert?,
    controls: AlertControls,
    onDismiss: () -> Unit,
) {
    var text by rememberSaveable {
        mutableStateOf(alert?.let { unit.fromFahrenheit(it.targetFahrenheit).roundToInt().toString() }.orEmpty())
    }
    val target = text.replace(',', '.').toDoubleOrNull()?.takeIf { it in TARGET_RANGE }
    val current = probe.temperature?.let { unit.fromFahrenheit(probe.unit.toFahrenheit(it)) }
    MaterialAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.alert_dialog_title, probe.label)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text(stringResource(R.string.alert_dialog_field, unit.symbol)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                )
                // Says which way the probe has to go, before the alert is saved.
                if (target != null) {
                    Text(
                        stringResource(
                            if (isRising(current, target)) {
                                R.string.alert_waiting_rising
                            } else {
                                R.string.alert_waiting_falling
                            },
                            "${target.roundToInt()}${unit.symbol}",
                        ),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = target != null,
                onClick = {
                    target?.let { controls.onSet(probe.channel, it, unit, current) }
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

/** Rounded to 5 minutes past the first hour, since it is only a guess. */
@Composable
private fun timeLeft(millis: Long): String {
    val minutes = ((millis + 30_000) / 60_000).coerceAtLeast(1)
    if (minutes < 60) return stringResource(R.string.estimate_minutes, minutes)
    val rounded = (minutes + 2) / 5 * 5
    return stringResource(R.string.estimate_hours, rounded / 60, rounded % 60)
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
