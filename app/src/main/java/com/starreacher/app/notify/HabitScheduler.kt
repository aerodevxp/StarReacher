package com.starreacher.app.notify

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.starreacher.app.data.AppSettings
import com.starreacher.app.data.WeighIn

/**
 * Arms the gym-day and weigh-in reminders as inexact alarms so they fire with the app closed.
 * Both are re-armed after boot or an app update by [HabitReceiver].
 */
object HabitScheduler {
    private const val REQUEST_GYM = 4311
    private const val REQUEST_WEIGH = 4312

    fun schedule(
        context: Context,
        settings: AppSettings,
        weighIns: List<WeighIn>,
        now: Long = System.currentTimeMillis(),
    ) {
        val app = context.applicationContext
        val alarm = app.getSystemService(AlarmManager::class.java) ?: return
        scheduleGym(app, alarm, settings, now)
        scheduleWeighIn(app, alarm, settings, weighIns, now)
    }

    private fun scheduleGym(app: Context, alarm: AlarmManager, settings: AppSettings, now: Long) {
        if (!settings.gymReminderEnabled) {
            alarm.cancel(pending(app, REQUEST_GYM, HabitReceiver.ACTION_GYM))
            return
        }
        val at = HabitCadence.nextGymAt(
            now, settings.gymReminderDays, settings.gymReminderHour, settings.gymReminderMinute,
        ) ?: return
        runCatching {
            alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending(app, REQUEST_GYM, HabitReceiver.ACTION_GYM))
        }
    }

    private fun scheduleWeighIn(
        app: Context,
        alarm: AlarmManager,
        settings: AppSettings,
        weighIns: List<WeighIn>,
        now: Long,
    ) {
        if (!settings.weighInReminderEnabled) {
            alarm.cancel(pending(app, REQUEST_WEIGH, HabitReceiver.ACTION_WEIGH_IN))
            return
        }
        val dueAt = HabitCadence.nextWeighInAt(
            weighIns = weighIns,
            everyDays = settings.weighInReminderEveryDays,
            lastNotifiedAt = settings.weighInLastNotifiedAt,
            startedAt = settings.weighInReminderStartedAt,
        ) ?: return
        val target = maxOf(dueAt, now + 60_000L)
        runCatching {
            alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, target, pending(app, REQUEST_WEIGH, HabitReceiver.ACTION_WEIGH_IN))
        }
    }

    private fun pending(context: Context, requestCode: Int, action: String): PendingIntent {
        val intent = Intent(context, HabitReceiver::class.java).apply { this.action = action }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
