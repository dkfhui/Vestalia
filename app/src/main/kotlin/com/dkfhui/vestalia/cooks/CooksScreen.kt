package com.dkfhui.vestalia.cooks

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dkfhui.vestalia.R
import com.dkfhui.vestalia.live.Cook
import com.dkfhui.vestalia.live.HistoryChart
import com.dkfhui.vestalia.live.HistoryStatus
import com.dkfhui.vestalia.live.ProbeHistory
import kotlinx.coroutines.delay
import java.util.Date

/** The list of past cooks, or the graph of one of them. */
@Composable
fun CooksScreen(
    state: CooksState,
    onBack: () -> Unit,
    onSelect: (Cook) -> Unit,
    onRetry: () -> Unit,
    onShare: (Cook, List<ProbeHistory>) -> Unit = { _, _ -> },
    nowMillis: Long = System.currentTimeMillis(),
) {
    // Kept here, so that coming back from a cook doesn't jump to the top of the list.
    val listPosition = rememberLazyListState()
    Surface(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.safeDrawingPadding()) {
            Row(
                modifier = Modifier.padding(start = 4.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onBack) { Text(stringResource(R.string.cooks_back)) }
                Text(
                    if (state is CooksState.Viewing) title(state.cook) else stringResource(R.string.cooks_title),
                    style = MaterialTheme.typography.headlineSmall,
                )
            }
            Text(
                stringResource(R.string.cooks_paused),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            when (state) {
                is CooksState.Listing -> Loaded(
                    state.cooks, R.string.cooks_loading, R.string.cooks_failed, onRetry,
                ) { cooks ->
                    if (cooks.isEmpty()) {
                        Text(stringResource(R.string.cooks_none), modifier = Modifier.padding(16.dp))
                    }
                    LazyColumn(
                        state = listPosition,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(cooks, key = { it.id }) { CookCard(it, onClick = { onSelect(it) }) }
                    }
                }

                is CooksState.Viewing -> key(state.cook.id) {
                    Loaded(state.history, R.string.cooks_loading_one, R.string.cooks_failed_one, onRetry) {
                        val finished = isFinished(it, state.isNewest, nowMillis)
                        Graph(state.cook, it, finished, onShare = { onShare(state.cook, it) })
                    }
                }

                CooksState.Closed -> Unit
            }
        }
    }
}

@Composable
private fun <T> Loaded(load: Load<T>, loading: Int, failed: Int, onRetry: () -> Unit, content: @Composable (T) -> Unit) {
    when (load) {
        Load.Loading -> Centered {
            CircularProgressIndicator()
            Text(stringResource(loading))
            // A fetch that takes this long is probably waiting for the call limit.
            val slow by produceState(false) {
                delay(5_000)
                value = true
            }
            if (slow) Text(stringResource(R.string.cooks_slow), textAlign = TextAlign.Center)
        }

        is Load.Failed -> Centered {
            Text(stringResource(failed), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            Text(load.message, textAlign = TextAlign.Center)
            Button(onClick = onRetry) { Text(stringResource(R.string.cooks_retry)) }
        }

        is Load.Done -> content(load.value)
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
private fun CookCard(cook: Cook, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(title(cook), style = MaterialTheme.typography.titleMedium)
            details(cook)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun Graph(cook: Cook, history: List<ProbeHistory>, finished: Boolean, onShare: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        details(cook)?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
        if (history.isEmpty()) {
            Text(stringResource(R.string.cooks_no_temperatures))
        } else {
            HistoryChart(history, HistoryStatus.LOADED)
            if (finished) {
                Button(onClick = onShare) { Text(stringResource(R.string.share_graph)) }
            } else {
                Text(stringResource(R.string.share_still_going), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun title(cook: Cook) = cook.title.ifEmpty { stringResource(R.string.cooks_untitled) }

/** When the cook started and how long it took, as far as Fireboard says. */
@Composable
private fun details(cook: Cook): String? {
    val start = cook.startMillis ?: return null
    val context = LocalContext.current
    val date = DateFormat.getMediumDateFormat(context).format(Date(start))
    val time = DateFormat.getTimeFormat(context).format(Date(start))
    val minutes = cook.endMillis?.let { (it - start) / 60_000 }?.takeIf { it > 0 }
    val duration = minutes?.let {
        if (it < 60) {
            stringResource(R.string.cooks_duration_minutes, it)
        } else {
            stringResource(R.string.cooks_duration_hours, it / 60, it % 60)
        }
    }
    return listOfNotNull("$date, $time", duration).joinToString(" · ")
}
