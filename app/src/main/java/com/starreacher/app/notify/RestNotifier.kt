package com.starreacher.app.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.starreacher.app.MainActivity
import com.starreacher.app.R
import com.starreacher.app.data.SessionPhase
import com.starreacher.app.data.WorkoutSession

/**
 * Ongoing "rest timer" notification plus the alert shown when rest runs out. Both channels are
 * silent on purpose: the sound is played explicitly so it follows the in-app setting.
 */
object RestNotifier {
    private const val CHANNEL_REST = "rest_timer"
    private const val CHANNEL_DONE = "rest_done"
    private const val ID_REST = 4101
    private const val ID_DONE = 4102

    private fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_REST) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_REST, "Rest timer", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Countdown while resting between sets"
                    setShowBadge(false)
                    enableVibration(false)
                    setSound(null, null)
                },
            )
        }
        if (nm.getNotificationChannel(CHANNEL_DONE) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_DONE, "Rest finished", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Alert when the rest timer runs out"
                    setSound(null, null)
                },
            )
        }
    }

    private fun contentIntent(context: Context): PendingIntent? {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return runCatching { PendingIntent.getActivity(context, 0, intent, flags) }.getOrNull()
    }

    private fun nextLabel(session: WorkoutSession): String {
        val ex = session.currentExercise ?: return "next set"
        val set = session.currentSet
        val label = set?.label?.ifBlank { "Set" } ?: "Set"
        return "${ex.name} · $label"
    }

    private fun clock(ms: Long): String {
        val total = (ms.coerceAtLeast(0L) + 999L) / 1000L
        return "${total / 60}:${(total % 60).toString().padStart(2, '0')}"
    }

    fun updateRest(context: Context, remainingMs: Long, session: WorkoutSession) {
        ensureChannels(context)
        val transitioning = session.phase == SessionPhase.TRANSITION
        val total = session.restTotalMs.coerceAtLeast(1L)
        val progress = ((remainingMs.toFloat() / total.toFloat()) * 100f).toInt().coerceIn(0, 100)
        // The chronometer ticks down with the screen off; no per-second updates needed.
        val endsAt = System.currentTimeMillis() + remainingMs.coerceAtLeast(0L)
        val builder = NotificationCompat.Builder(context, CHANNEL_REST)
            .setSmallIcon(R.drawable.ic_stat_rest)
            .setContentTitle(if (transitioning) "Next exercise" else "Rest")
            .setContentText("Up next: ${nextLabel(session)} · ${clock(remainingMs)} left")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setWhen(endsAt)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setProgress(100, progress, false)
        contentIntent(context)?.let { builder.setContentIntent(it) }
        runCatching { NotificationManagerCompat.from(context).notify(ID_REST, builder.build()) }
    }

    fun clear(context: Context) {
        runCatching { NotificationManagerCompat.from(context).cancel(ID_REST) }
    }

    fun notifyDone(context: Context, session: WorkoutSession) {
        ensureChannels(context)
        val builder = NotificationCompat.Builder(context, CHANNEL_DONE)
            .setSmallIcon(R.drawable.ic_stat_rest)
            .setContentTitle("Rest over")
            .setContentText("Time for ${nextLabel(session)}")
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
        contentIntent(context)?.let { builder.setContentIntent(it) }
        runCatching { NotificationManagerCompat.from(context).notify(ID_DONE, builder.build()) }
    }

}
