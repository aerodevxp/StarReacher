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

/** Reminder posted every so often when no check-up has been logged for the configured period. */
object CheckupNotifier {
    private const val CHANNEL = "checkup_reminder"
    private const val ID = 4207

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Check-up reminders", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Reminder to log a check-up"
            },
        )
    }

    fun notifyDue(context: Context, daysSinceLast: Int?) {
        ensureChannel(context)
        val intent = Intent(context, MainActivity::class.java).apply {
            action = MainActivity.ACTION_CHECKUPS
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = runCatching {
            PendingIntent.getActivity(
                context, 1, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }.getOrNull()
        val text = when (daysSinceLast) {
            null -> "No check-up logged yet. Add your weight and height so calories and progress work."
            0 -> "Your last check-up was today. Keep it up!"
            1 -> "Your last check-up was yesterday. Log your weight and measurements."
            else -> "Your last check-up was $daysSinceLast days ago. Log your weight and measurements."
        }
        val builder = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_rest)
            .setContentTitle("Time for a check-up")
            .setContentText(text)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        pending?.let { builder.setContentIntent(it) }
        runCatching { NotificationManagerCompat.from(context).notify(ID, builder.build()) }
    }
}
