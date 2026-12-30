package com.dkfhui.vestalia.alerts

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import com.dkfhui.vestalia.R
import com.dkfhui.vestalia.VestaliaApplication
import com.dkfhui.vestalia.live.LiveState
import com.dkfhui.vestalia.live.ProbeReading
import com.dkfhui.vestalia.live.STALE_AFTER_MILLIS
import com.dkfhui.vestalia.signin.SessionState
import com.dkfhui.vestalia.signin.SignInProblem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.minutes

private const val CHECK_INTERVAL_MILLIS = 30_000L
private val WAKE_LOCK_TIMEOUT = 10.minutes

/** With no alerts waiting, this long without a reading means the cook is over. */
private const val COOK_OVER_MILLIS = 30 * 60_000L

/**
 * Keeps the app reading the Fireboard, with the screen off too, while alerts are waiting
 * or temperatures are wanted on the lock screen. It stops itself once neither is so.
 */
class AlertService : Service() {
    private val app by lazy { application as VestaliaApplication }
    private val notifications by lazy { AlertNotifications(this) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null
    private val watchdog = ReadingWatchdog()

    /** When a probe last reported, or when watching began. */
    private var lastReadingMillis = System.currentTimeMillis()

    /** What the probes read now. Empty when that isn't known. */
    private var current = emptyList<ProbeReading>()

    private val batteryWarning = BatteryWarning()

    /** The latest reading seen of each probe, for its name and unit. */
    private val readings = mutableMapOf<Int, ProbeReading>()

    private val wakeLock by lazy {
        getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "vestalia:alerts")
            .apply { setReferenceCounted(false) }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            app.alerts.state.value.waiting().forEach { app.alerts.remove(it.channel) }
            app.lockScreen.set(false)
            stopSelf()
            return START_NOT_STICKY
        }
        // Android requires this soon after the service starts.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(WATCHING_ID, watching(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } else {
            startForeground(WATCHING_ID, watching())
        }
        if (job == null) {
            app.watching.value = true
            job = scope.launch { watch() }
        }
        // Start again if Android ends the app to free memory.
        return START_STICKY
    }

    override fun onDestroy() {
        app.watching.value = false
        scope.cancel()
        if (wakeLock.isHeld) wakeLock.release()
        super.onDestroy()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun watch() {
        app.session.restore()
        // Readings are checked again every so often, to notice when none are arriving.
        val ticks = flow {
            while (true) {
                wakeLock.acquire(WAKE_LOCK_TIMEOUT.inWholeMilliseconds)
                emit(Unit)
                delay(CHECK_INTERVAL_MILLIS)
            }
        }
        val live = app.session.state.flatMapLatest { session ->
            if (session is SessionState.SignedIn) {
                session.monitor.state.map { session to it }
            } else {
                flowOf(session to null)
            }
        }
        combine(live, app.alerts.state, app.lockScreen.on, ticks) { (session, state), _, _, _ -> session to state }
            .collectLatest { (session, state) -> check(session, state) }
    }

    private fun check(session: SessionState, state: LiveState?) {
        if (session is SessionState.SignedOut) {
            if (session.problem == SignInProblem.SIGNED_OUT_BY_FIREBOARD) {
                notifications.problem(getString(R.string.alerts_signed_out))
            }
            // Opening the app and signing in starts the service again.
            stopSelf()
            return
        }
        val now = System.currentTimeMillis()
        val fresh = (state as? LiveState.Content)
            ?.takeIf { it.refreshError == null && now - it.fetchedAtMillis < STALE_AFTER_MILLIS }
        current = fresh?.probes.orEmpty().filter { it.temperature != null }
        if (current.isNotEmpty()) lastReadingMillis = now
        if (fresh != null) {
            if (batteryWarning.shouldWarn(fresh.battery)) notifications.lowBattery(fresh.battery!!)
            fresh.probes.forEach { readings[it.channel] = it }
            watchdog.read(fresh.probes.filter { it.temperature != null }.map { it.channel }, fresh.fetchedAtMillis)
            app.alerts.check(fresh.probes).forEach(notifications::reached)
            // Stops the ringing once a probe is back in its range.
            app.alerts.state.value.filter { it.range != null && !it.reached }
                .forEach { notifications.cancelReached(it.channel) }
        }
        val waiting = app.alerts.state.value.waiting()
        if (waiting.isEmpty()) {
            notifications.cancelProblem()
            problemShownFor = emptyList()
            // Turned off rather than left to run down the phone's battery after the cook.
            if (now - lastReadingMillis >= COOK_OVER_MILLIS) app.lockScreen.set(false)
            if (app.lockScreen.on.value) {
                notifications.updateWatching(lines(waiting))
            } else {
                stopSelf()
            }
            return
        }
        val unread = watchdog.unread(waiting.map { it.channel }, now)
        if (unread.isEmpty()) {
            notifications.cancelProblem()
            problemShownFor = emptyList()
        } else if (unread != problemShownFor) {
            // Only when it changes, so that it doesn't sound again every half minute.
            problemShownFor = unread
            notifications.problem(getString(R.string.alerts_unread, unread.joinToString { nameOf(it) }))
        }
        notifications.updateWatching(lines(waiting))
    }

    private var problemShownFor = emptyList<Int>()

    private fun watching() = notifications.watching(lines(app.alerts.state.value.waiting()))

    /** One line for each probe that is reporting or has an alert waiting. */
    private fun lines(alerts: List<ProbeAlert>): List<String> {
        val byChannel = alerts.associateBy { it.channel }
        val now = current.associateBy { it.channel }
        return (now.keys + byChannel.keys).sorted().map { channel ->
            val reading = now[channel]
            val temperature = reading?.temperature?.let { "${it.roundToInt()}${reading.unit?.symbol ?: "°"}" }
                ?: getString(R.string.alerts_no_reading)
            val alert = byChannel[channel]
                ?: return@map getString(R.string.alerts_line, nameOf(channel), temperature)
            val target = alert.range?.let { range ->
                getString(
                    R.string.alerts_range,
                    notifications.temperature(range.low, readings[channel]),
                    notifications.temperature(range.high, readings[channel]),
                )
            } ?: notifications.temperature(alert.targetFahrenheit, readings[channel])
            getString(R.string.alerts_line_target, nameOf(channel), temperature, target)
        }
    }

    private fun nameOf(channel: Int): String =
        readings[channel]?.label ?: getString(R.string.live_channel, channel)

    companion object {
        const val ACTION_STOP = "com.dkfhui.vestalia.STOP_ALERTS"

        /** Call only while the app is on screen; Android refuses otherwise. */
        fun start(context: Context) {
            context.startForegroundService(Intent(context, AlertService::class.java))
        }
    }
}
