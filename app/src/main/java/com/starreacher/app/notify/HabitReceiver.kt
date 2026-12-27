package com.starreacher.app.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.starreacher.app.data.WorkoutStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Fires the gym-day and weigh-in reminders, and re-arms them after a reboot or app update. */
class HabitReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_GYM = "com.starreacher.app.action.GYM_REMINDER"
        const val ACTION_WEIGH_IN = "com.starreacher.app.action.WEIGH_IN_REMINDER"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val store = WorkoutStore(app)
                val settings = store.settings()
                val weighIns = store.weighIns()
                val now = System.currentTimeMillis()
                when (intent.action) {
                    Intent.ACTION_BOOT_COMPLETED,
                    Intent.ACTION_MY_PACKAGE_REPLACED,
                    -> HabitScheduler.schedule(app, settings, weighIns, now)

                    ACTION_GYM -> {
                        val wanted = settings.gymReminderDays.filter { it in 1..7 }
                        val today = HabitCadence.isoWeekday(now)
                        if (settings.gymReminderEnabled && (wanted.isEmpty() || today in wanted)) {
                            HabitNotifier.notifyGym(app, "")
                        }
                        HabitScheduler.schedule(app, settings, weighIns, now)
                    }

                    ACTION_WEIGH_IN -> {
                        if (settings.weighInReminderEnabled && HabitCadence.isWeighInDue(
                                weighIns = weighIns,
                                everyDays = settings.weighInReminderEveryDays,
                                lastNotifiedAt = settings.weighInLastNotifiedAt,
                                now = now,
                                startedAt = settings.weighInReminderStartedAt,
                            )
                        ) {
                            val latest = weighIns.maxOfOrNull { it.at }
                            val days = latest?.let { ((now - it).coerceAtLeast(0L) / 86_400_000L).toInt() }
                            HabitNotifier.notifyWeighIn(app, days)
                            store.saveSettings(settings.copy(weighInLastNotifiedAt = now))
                        }
                        HabitScheduler.schedule(app, store.settings(), weighIns, now)
                    }
                }
            } catch (_: Throwable) {
                // Best-effort; never crash the process over a reminder.
            } finally {
                pending.finish()
            }
        }
    }
}
