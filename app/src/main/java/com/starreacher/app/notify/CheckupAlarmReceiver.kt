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
 * Fires the scheduled check-up reminder. Runs on boot (to re-arm the alarm, which the system drops
 * on reboot) and on the alarm itself.
 */
class CheckupAlarmReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_REMINDER = "com.starreacher.app.action.CHECKUP_REMINDER"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val store = WorkoutStore(app)
                val settings = store.settings()
                val checkups = store.checkups()
                val now = System.currentTimeMillis()
                when (intent.action) {
                    Intent.ACTION_BOOT_COMPLETED,
                    Intent.ACTION_MY_PACKAGE_REPLACED,
                    -> CheckupScheduler.schedule(app, settings, checkups, now)

                    ACTION_REMINDER -> {
                        if (CheckupReminder.shouldNotify(checkups, settings, now)) {
                            CheckupReminder.notify(app, checkups, now)
                            store.saveSettings(settings.copy(checkupLastNotifiedAt = now))
                            CheckupScheduler.schedule(
                                app,
                                settings.copy(checkupLastNotifiedAt = now),
                                checkups,
                                now,
                            )
                        } else {
                            CheckupScheduler.schedule(app, settings, checkups, now)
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
