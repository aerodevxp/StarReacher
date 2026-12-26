package com.starreacher.app.notify

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.starreacher.app.data.AppSettings
import com.starreacher.app.data.Checkup
import com.starreacher.app.data.CheckupCadence

/**
 * Schedules the next check-up reminder as a system alarm so it fires while the app is closed,
 * not just when it happens to be open. Inexact on purpose: a nudge every ~30 days does not need
 * an exact wakeup, and inexact alarms avoid the permission requirements of exact ones.
 */
object CheckupScheduler {
    private const val REQUEST_CODE = 4207

    fun schedule(
        context: Context,
        settings: AppSettings,
        checkups: List<Checkup>,
        now: Long = System.currentTimeMillis(),
    ) {
        val app = context.applicationContext
        val alarm = app.getSystemService(AlarmManager::class.java)
        if (alarm == null || !settings.checkupReminderEnabled) {
            cancel(app)
            return
        }
        val dueAt = CheckupCadence.nextDueAt(
            checkups = checkups,
            everyDays = settings.checkupReminderEveryDays,
            lastNotifiedAt = settings.checkupLastNotifiedAt,
            startedAt = settings.checkupReminderStartedAt,
        )
        if (dueAt == null) {
            cancel(app)
            return
        }
        // Due already (reminder was missed while the app was closed): fire shortly rather than
        // scheduling in the past, which some implementations treat as "immediately".
        val target = maxOf(dueAt, now + 60_000L)
        runCatching {
            alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, target, pendingIntent(app))
        }
    }

    fun cancel(context: Context) {
        val app = context.applicationContext
        val alarm = app.getSystemService(AlarmManager::class.java) ?: return
        alarm.cancel(pendingIntent(app))
    }

    private fun pendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, CheckupAlarmReceiver::class.java).apply {
            action = CheckupAlarmReceiver.ACTION_REMINDER
        }
        return PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
