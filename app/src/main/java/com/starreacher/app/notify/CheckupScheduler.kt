package com.starreacher.app.notify

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.starreacher.app.data.AppSettings
import com.starreacher.app.data.Checkup
import com.starreacher.app.data.CheckupCadence
import com.starreacher.app.data.CheckupDeferral

/**
 * Schedules the check-up reminder as a system alarm so it fires while the app is closed.
 *
 * Once the cadence has elapsed the reminder is a **persistent nudge**: it stays in the shade all
 * day and is re-posted every [REPOST_INTERVAL_MS] (Android 14 lets users swipe ongoing
 * notifications away). It stops when the user logs a check-up, gives a reason for skipping, turns
 * reminders off, or the local day ends — then re-arms for the next morning if still overdue.
 * Inexact on purpose: there is no need for exact wakeups here.
 */
object CheckupScheduler {
    private const val REQUEST_DUE = 4207
    private const val REQUEST_REPOST = 4208

    /** How often the persistent nudge is re-posted while its day is active. */
    const val REPOST_INTERVAL_MS = 30 * 60_000L

    fun schedule(
        context: Context,
        settings: AppSettings,
        checkups: List<Checkup>,
        deferrals: List<CheckupDeferral> = emptyList(),
        now: Long = System.currentTimeMillis(),
    ) {
        val app = context.applicationContext
        val alarm = app.getSystemService(AlarmManager::class.java)
        if (alarm == null || !settings.checkupReminderEnabled) {
            cancel(app)
            CheckupNotifier.cancel(app)
            return
        }

        val activeToday = CheckupReminder.activeDay(settings, checkups, deferrals, now) != null
        if (activeToday) {
            // Keep the nudge alive: re-post shortly and keep the day alive until midnight.
            val target = now + REPOST_INTERVAL_MS
            arm(app, alarm, target, REQUEST_REPOST, CheckupAlarmReceiver.ACTION_REPOST)
            return
        }

        val overdue = CheckupCadence.overdue(
            checkups = checkups,
            everyDays = settings.checkupReminderEveryDays,
            now = now,
            startedAt = settings.checkupReminderStartedAt,
        )
        val snoozed = now < settings.checkupSnoozeUntil
        val handledToday = CheckupCadence.loggedOn(checkups, now) ||
            CheckupCadence.deferredOn(deferrals, now) ||
            snoozed
        val target = when {
            overdue && snoozed ->
                // "Remind me tonight" — wake up when the snooze ends so the nudge comes back.
                settings.checkupSnoozeUntil
            overdue && handledToday ->
                // Done for today — come back tomorrow morning if still overdue.
                CheckupCadence.nextMorning(now)
            overdue -> now + 60_000L
            else -> CheckupCadence.overdueAt(
                checkups = checkups,
                everyDays = settings.checkupReminderEveryDays,
                startedAt = settings.checkupReminderStartedAt,
            ) ?: return
        }
        arm(app, alarm, maxOf(target, now + 60_000L), REQUEST_DUE, CheckupAlarmReceiver.ACTION_REMINDER)
    }

    /** Reschedules only the re-post while the persistent nudge is showing. */
    fun scheduleRepost(context: Context, now: Long = System.currentTimeMillis()) {
        val app = context.applicationContext
        val alarm = app.getSystemService(AlarmManager::class.java) ?: return
        arm(app, alarm, now + REPOST_INTERVAL_MS, REQUEST_REPOST, CheckupAlarmReceiver.ACTION_REPOST)
    }

    fun cancel(context: Context) {
        val app = context.applicationContext
        val alarm = app.getSystemService(AlarmManager::class.java) ?: return
        alarm.cancel(pendingIntent(app, REQUEST_DUE, CheckupAlarmReceiver.ACTION_REMINDER))
        alarm.cancel(pendingIntent(app, REQUEST_REPOST, CheckupAlarmReceiver.ACTION_REPOST))
    }

    private fun arm(
        app: Context,
        alarm: AlarmManager,
        at: Long,
        requestCode: Int,
        action: String,
    ) {
        runCatching {
            alarm.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                at,
                pendingIntent(app, requestCode, action),
            )
        }
    }

    private fun pendingIntent(context: Context, requestCode: Int, action: String): PendingIntent {
        val intent = Intent(context, CheckupAlarmReceiver::class.java).apply {
            this.action = action
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
