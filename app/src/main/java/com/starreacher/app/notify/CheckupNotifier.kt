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

/**
 * Persistent check-up nudge: an ongoing notification shown all day on a check-up day. Android 14
 * lets users swipe ongoing notifications away, so this sets a delete intent that triggers
 * [CheckupAlarmReceiver] to re-post it, and [CheckupScheduler] re-posts it every 30 minutes until
 * the user logs a check-up, gives a reason, or the local day ends.
 */
object CheckupNotifier {
    private const val CHANNEL = "checkup_nudge"
    const val ID = 4207

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Check-up reminders", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Persistent reminder to log a check-up"
            },
        )
    }

    private fun openIntent(context: Context, action: String, requestCode: Int): PendingIntent? {
        val intent = Intent(context, MainActivity::class.java).apply {
            this.action = action
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return runCatching {
            PendingIntent.getActivity(
                context, requestCode, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }.getOrNull()
    }

    private fun deleteIntent(context: Context): PendingIntent? {
        val intent = Intent(context, CheckupAlarmReceiver::class.java).apply {
            action = CheckupAlarmReceiver.ACTION_SWIPED
        }
        return runCatching {
            PendingIntent.getBroadcast(
                context, 3, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }.getOrNull()
    }

    private fun snoozeIntent(context: Context): PendingIntent? {
        val intent = Intent(context, MainActivity::class.java).apply {
            action = MainActivity.ACTION_CHECKUP_SNOOZE
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return runCatching {
            PendingIntent.getActivity(
                context, 4, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }.getOrNull()
    }

    fun notifyNudge(context: Context, daysSinceLast: Int?, silent: Boolean = false) {
        ensureChannel(context)
        val text = when (daysSinceLast) {
            null -> "No check-up logged yet. Add your weight and height so calories and progress work."
            0 -> "Your last check-up was today. Keep it up!"
            1 -> "Your last check-up was yesterday. Log your weight and measurements."
            else -> "Your last check-up was $daysSinceLast days ago. Log your weight and measurements."
        }
        val builder = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_rest)
            .setContentTitle("Check-up due today")
            .setContentText(text)
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("$text\n\nTap to log it, or give a reason to put it off — \"Not today\" is stored for your coach."),
            )
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setSilent(silent)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .addAction(
                R.drawable.ic_stat_rest,
                "Give a reason",
                openIntent(context, MainActivity.ACTION_CHECKUP_REASON, 2),
            )
            .addAction(
                R.drawable.ic_stat_rest,
                "Remind tonight",
                snoozeIntent(context),
            )
        deleteIntent(context)?.let { builder.setDeleteIntent(it) }
        openIntent(context, MainActivity.ACTION_CHECKUPS, 1)?.let { builder.setContentIntent(it) }
        runCatching { NotificationManagerCompat.from(context).notify(ID, builder.build()) }
    }

    fun cancel(context: Context) {
        runCatching { NotificationManagerCompat.from(context).cancel(ID) }
    }
}
