package com.starreacher.app.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.starreacher.app.data.DietCalc
import com.starreacher.app.data.WorkoutStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Fires the evening "log your food" reminder and re-arms it for the next evening. Runs on boot and
 * app update too so the alarm survives a device restart.
 */
class DietAlarmReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_REMINDER = "com.starreacher.app.action.DIET_REMINDER"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val store = WorkoutStore(app)
                val settings = store.settings()
                val now = System.currentTimeMillis()
                when (intent.action) {
                    Intent.ACTION_BOOT_COMPLETED,
                    Intent.ACTION_MY_PACKAGE_REPLACED,
                    -> DietScheduler.schedule(app, settings, store.dayLogs(), now)

                    ACTION_REMINDER -> {
                        val dayLogs = store.dayLogs()
                        val today = DietCalc.todayKey()
                        if (DietReminder.shouldFire(settings, dayLogs, now)) {
                            DietNotifier.notifyReminder(app)
                            store.saveSettings(settings.copy(dietLastNotifiedDay = today))
                        }
                        val latest = store.settings()
                        if (!latest.dietReminderEnabled) DietNotifier.cancel(app)
                        DietScheduler.schedule(app, latest, store.dayLogs(), now)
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
