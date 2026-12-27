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

/** Notifications for the gym-day nudge and the weigh-in reminder. */
object HabitNotifier {
    private const val CHANNEL_GYM = "gym_reminder"
    private const val CHANNEL_WEIGH = "weighin_reminder"
    private const val ID_GYM = 4301
    private const val ID_WEIGH = 4302

    private fun ensureChannel(context: Context, id: String, name: String, description: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(id) != null) return
        nm.createNotificationChannel(
            NotificationChannel(id, name, NotificationManager.IMPORTANCE_DEFAULT).apply {
                this.description = description
            },
        )
    }

    private fun pending(context: Context, requestCode: Int): PendingIntent? {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return runCatching {
            PendingIntent.getActivity(
                context, requestCode, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }.getOrNull()
    }

    fun notifyGym(context: Context, body: String) {
        ensureChannel(context, CHANNEL_GYM, "Gym reminders", "Nudge on your training days")
        val builder = NotificationCompat.Builder(context, CHANNEL_GYM)
            .setSmallIcon(R.drawable.ic_stat_rest)
            .setContentTitle("Gym day")
            .setContentText(body.ifBlank { "Time to train." })
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        pending(context, 11)?.let { builder.setContentIntent(it) }
        runCatching { NotificationManagerCompat.from(context).notify(ID_GYM, builder.build()) }
    }

    fun notifyWeighIn(context: Context, daysSinceLast: Int?) {
        ensureChannel(context, CHANNEL_WEIGH, "Weigh-in reminders", "Reminder to step on the scale")
        val text = when (daysSinceLast) {
            null -> "No weigh-in logged yet. Add one so your weight graph and calorie estimate work."
            0 -> "Logged today. Keep it up!"
            1 -> "Your last weigh-in was yesterday."
            else -> "Your last weigh-in was $daysSinceLast days ago."
        }
        val builder = NotificationCompat.Builder(context, CHANNEL_WEIGH)
            .setSmallIcon(R.drawable.ic_stat_rest)
            .setContentTitle("Weigh-in time")
            .setContentText(text)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        pending(context, 12)?.let { builder.setContentIntent(it) }
        runCatching { NotificationManagerCompat.from(context).notify(ID_WEIGH, builder.build()) }
    }
}
