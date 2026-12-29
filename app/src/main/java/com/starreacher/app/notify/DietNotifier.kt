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

/** Evening reminder to log food if the day isn't marked logged. */
object DietNotifier {
    private const val CHANNEL = "diet_reminder"
    const val ID = 4401

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Food log reminder", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Reminds you to log food if the day isn't marked logged"
            },
        )
    }

    private fun openIntent(context: Context): PendingIntent? {
        val intent = Intent(context, MainActivity::class.java).apply {
            action = MainActivity.ACTION_DIET
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return runCatching {
            PendingIntent.getActivity(
                context, 21, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }.getOrNull()
    }

    fun notifyReminder(context: Context) {
        ensureChannel(context)
        val builder = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_rest)
            .setContentTitle("Log your food")
            .setContentText("Today isn't marked logged yet. Add what you ate so your timeline counts it.")
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        openIntent(context)?.let { builder.setContentIntent(it) }
        runCatching { NotificationManagerCompat.from(context).notify(ID, builder.build()) }
    }

    fun cancel(context: Context) {
        runCatching { NotificationManagerCompat.from(context).cancel(ID) }
    }
}
