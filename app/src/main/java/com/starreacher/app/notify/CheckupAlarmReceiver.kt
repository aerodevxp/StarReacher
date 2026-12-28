package com.starreacher.app.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.starreacher.app.data.WorkoutStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Drives the check-up reminder. Runs on boot (to re-arm the alarm), on the due alarm, on the
 * 30-minute re-post while the persistent nudge is showing, and when the nudge is swiped away (its
 * delete intent) so it comes straight back until a check-up is logged or a reason is given.
 */
class CheckupAlarmReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_REMINDER = "com.starreacher.app.action.CHECKUP_REMINDER"
        const val ACTION_REPOST = "com.starreacher.app.action.CHECKUP_REPOST"
        const val ACTION_SWIPED = "com.starreacher.app.action.CHECKUP_SWIPED"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val store = WorkoutStore(app)
                val now = System.currentTimeMillis()
                when (intent.action) {
                    Intent.ACTION_BOOT_COMPLETED,
                    Intent.ACTION_MY_PACKAGE_REPLACED,
                    -> {
                        val settings = store.settings()
                        val checkups = store.checkups()
                        val deferrals = store.deferrals()
                        if (CheckupReminder.activeDay(settings, checkups, deferrals, now) != null) {
                            CheckupReminder.notify(app, checkups, now, silent = true)
                            CheckupScheduler.scheduleRepost(app, now)
                        } else {
                            CheckupScheduler.schedule(app, settings, checkups, deferrals, now)
                        }
                    }

                    ACTION_REMINDER -> {
                        val settings = store.settings()
                        val checkups = store.checkups()
                        val deferrals = store.deferrals()
                        val dueDay = CheckupReminder.dueDayKey(settings, checkups, deferrals, now)
                        if (dueDay != null) {
                            CheckupReminder.notify(app, checkups, now)
                            val updated = settings.copy(
                                checkupLastNotifiedAt = now,
                                checkupNudgeDayKey = dueDay,
                            )
                            store.saveSettings(updated)
                            CheckupScheduler.schedule(app, updated, checkups, deferrals, now)
                        } else if (CheckupReminder.activeDay(settings, checkups, deferrals, now) != null) {
                            // Snooze expiry: the nudge comes back and should alert again.
                            CheckupReminder.notify(app, checkups, now)
                            CheckupScheduler.scheduleRepost(app, now)
                        } else {
                            // Already handled or no longer due — make sure the alarm is right.
                            CheckupScheduler.schedule(app, settings, checkups, deferrals, now)
                        }
                    }

                    ACTION_REPOST,
                    ACTION_SWIPED -> {
                        // Re-post while the nudge's day is still active (ACTION_SWIPED is the
                        // delete intent when the user swipes an ongoing nudge away).
                        val settings = store.settings()
                        val checkups = store.checkups()
                        val deferrals = store.deferrals()
                        if (CheckupReminder.activeDay(settings, checkups, deferrals, now) != null) {
                            CheckupReminder.notify(app, checkups, now, silent = true)
                            CheckupScheduler.scheduleRepost(app, now)
                        } else {
                            // The day passed or it was handled: drop the notification and re-arm.
                            CheckupNotifier.cancel(app)
                            CheckupScheduler.schedule(app, settings, checkups, deferrals, now)
                        }
                    }
                }
            } catch (_: Throwable) {
                // A reminder is best-effort; never crash the process over it.
            } finally {
                pending.finish()
            }
        }
    }
}
