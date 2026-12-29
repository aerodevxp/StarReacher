package com.starreacher.app.notify

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.starreacher.app.data.AppSettings
import com.starreacher.app.data.DayLog
import java.util.Calendar

/**
 * Arms the once-a-day evening "log your food" reminder. The alarm fires at
 * [AppSettings.dietReminderHour] local time; [DietAlarmReceiver] posts the notification if the
 * day is still unlogged and re-arms for the next evening. Inexact on purpose.
 */
object DietScheduler {
    private const val REQUEST_DIET = 4401

    fun schedule(
        context: Context,
        settings: AppSettings,
        dayLogs: List<DayLog> = emptyList(),
        now: Long = System.currentTimeMillis(),
    ) {
        val app = context.applicationContext
        val alarm = app.getSystemService(AlarmManager::class.java)
        if (alarm == null || !settings.dietReminderEnabled) {
            cancel(app)
            DietNotifier.cancel(app)
            return
        }
        // One alarm for the next evening regardless of today's logged state; the receiver decides
        // whether to post (it stays silent when the day is marked logged) and re-arms for tomorrow.
        arm(app, alarm, nextFireAt(now, settings.dietReminderHour), REQUEST_DIET)
    }

    /** Next occurrence of [hour]:00 local time strictly after [now]. */
    fun nextFireAt(now: Long, hour: Int): Long {
        val c = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (c.timeInMillis <= now) c.add(Calendar.DAY_OF_YEAR, 1)
        return c.timeInMillis
    }

    fun cancel(context: Context) {
        val app = context.applicationContext
        val alarm = app.getSystemService(AlarmManager::class.java) ?: return
        alarm.cancel(pending(app))
    }

    private fun arm(app: Context, alarm: AlarmManager, at: Long, requestCode: Int) {
        runCatching {
            alarm.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                maxOf(at, System.currentTimeMillis() + 60_000L),
                pending(app),
            )
        }
    }

    private fun pending(context: Context): PendingIntent {
        val intent = Intent(context, DietAlarmReceiver::class.java).apply {
            action = DietAlarmReceiver.ACTION_REMINDER
        }
        return PendingIntent.getBroadcast(
            context,
            REQUEST_DIET,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
