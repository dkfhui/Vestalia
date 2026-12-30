package com.dkfhui.vestalia.alerts

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import com.dkfhui.vestalia.MainActivity
import com.dkfhui.vestalia.R
import com.dkfhui.vestalia.live.ProbeReading
import com.dkfhui.vestalia.live.fromFahrenheit
import com.dkfhui.vestalia.live.toFahrenheit
import kotlin.math.roundToInt

private const val WATCHING_CHANNEL = "watching"
private const val REACHED_CHANNEL = "reached"
private const val PROBLEM_CHANNEL = "problem"

private const val PROBLEM_ID = 2
private const val BATTERY_ID = 3
private const val REACHED_ID = 100

/** The ID of the notification that stays up while alerts are waiting. */
const val WATCHING_ID = 1

class AlertNotifications(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    init {
        val watching = NotificationChannel(
            WATCHING_CHANNEL,
            context.getString(R.string.alerts_channel_watching),
            NotificationManager.IMPORTANCE_LOW,
        )
        val reached = NotificationChannel(
            REACHED_CHANNEL,
            context.getString(R.string.alerts_channel_reached),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            // Plays at the alarm volume, so it is heard when the ringer is off.
            setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 800, 400, 800)
        }
        val problem = NotificationChannel(
            PROBLEM_CHANNEL,
            context.getString(R.string.alerts_channel_problem),
            NotificationManager.IMPORTANCE_HIGH,
        )
        manager.createNotificationChannels(listOf(watching, reached, problem))
    }

    fun lowBattery(battery: Double) {
        manager.notify(
            BATTERY_ID,
            builder(PROBLEM_CHANNEL)
                .setContentTitle(context.getString(R.string.battery_low_title))
                .setContentText(context.getString(R.string.battery_low, (battery * 100).roundToInt()))
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setAutoCancel(true)
                .build(),
        )
    }

    /** [lines] has one entry for each probe to show. */
    fun watching(lines: List<String>): Notification {
        val stop = PendingIntent.getService(
            context,
            0,
            Intent(context, AlertService::class.java).setAction(AlertService.ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return builder(WATCHING_CHANNEL)
            .setContentTitle(context.getString(R.string.alerts_watching))
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentText(lines.joinToString(" · "))
            .setStyle(Notification.BigTextStyle().bigText(lines.joinToString("\n")))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, context.getString(R.string.alerts_stop), stop).build())
            .build()
    }

    fun updateWatching(lines: List<String>) = manager.notify(WATCHING_ID, watching(lines))

    /** Rings until the notification is opened or swiped away. */
    fun reached(reached: ReachedAlert) {
        val reading = reached.reading
        val range = reached.alert.range
        val title = if (range == null) {
            context.getString(
                R.string.alerts_reached,
                reading.label,
                temperature(reached.alert.targetFahrenheit, reading),
            )
        } else {
            val tooLow = reading.temperature?.let { reading.unit.toFahrenheit(it) < range.low } == true
            context.getString(
                if (tooLow) R.string.alerts_below else R.string.alerts_above,
                reading.label,
                temperature(if (tooLow) range.low else range.high, reading),
            )
        }
        val now = reading.temperature?.let { "${it.roundToInt()}${reading.unit?.symbol ?: "°"}" }.orEmpty()
        val notification = builder(REACHED_CHANNEL)
            .setContentTitle(title)
            .setContentText(context.getString(R.string.alerts_reads_now, now))
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .build()
        notification.flags = notification.flags or Notification.FLAG_INSISTENT
        manager.notify(REACHED_ID + reached.alert.channel, notification)
    }

    fun cancelReached(channel: Int) = manager.cancel(REACHED_ID + channel)

    /** Says that alerts can't go off, and why. */
    fun problem(text: String) {
        manager.notify(
            PROBLEM_ID,
            builder(PROBLEM_CHANNEL)
                .setContentTitle(context.getString(R.string.alerts_problem))
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setAutoCancel(true)
                .build(),
        )
    }

    fun cancelProblem() = manager.cancel(PROBLEM_ID)

    private fun builder(channel: String) = Notification.Builder(context, channel)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentIntent(
            PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE,
            ),
        )

    /** A target in the unit the probe is reading in. */
    fun temperature(fahrenheit: Double, reading: ProbeReading?): String =
        "${reading?.unit.fromFahrenheit(fahrenheit).roundToInt()}${reading?.unit?.symbol ?: "°"}"
}
