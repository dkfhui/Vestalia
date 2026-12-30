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
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.dkfhui.vestalia.R
import com.dkfhui.vestalia.VestaliaTheme
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun LiveScreen(state: LiveState, onSignOut: () -> Unit, onPastCooks: () -> Unit) {
    // Ticks so that the age of the readings stays current between fetches.
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(1_000)
        }
    }
    LiveScreen(state, onSignOut, onPastCooks, now)
}

@Composable
fun LiveScreen(state: LiveState, onSignOut: () -> Unit, onPastCooks: () -> Unit, nowMillis: Long) {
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

                is LiveState.Content -> Readings(state, nowMillis)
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
private fun Readings(state: LiveState.Content, nowMillis: Long) {
    val stale = state.isStale(nowMillis)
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
        item { HistoryChart(state.history, state.historyStatus) }
        if (state.probes.isEmpty()) {
            item { Text(stringResource(R.string.live_no_probes)) }
        }
        items(state.probes, key = { it.channel }) { ProbeCard(it, stale) }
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
private fun ProbeCard(probe: ProbeReading, stale: Boolean) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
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
    }
}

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
