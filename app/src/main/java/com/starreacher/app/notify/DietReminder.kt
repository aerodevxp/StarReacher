package com.starreacher.app.notify

import com.starreacher.app.data.AppSettings
import com.starreacher.app.data.DayLog
import com.starreacher.app.data.DietCalc

/** Pure logic for the once-a-day "log your food" reminder. */
object DietReminder {
    /** True when the reminder should fire now: enabled, not yet fired today, and today is not
     *  marked logged. Logging food without marking the day still reminds, so the timeline gate
     *  gets closed. */
    fun shouldFire(
        settings: AppSettings,
        dayLogs: List<DayLog>,
        now: Long,
    ): Boolean {
        if (!settings.dietReminderEnabled) return false
        val today = DietCalc.dayKey(now)
        if (settings.dietLastNotifiedDay == today) return false
        if (dayLogs.any { it.dayKey == today && it.logged }) return false
        return true
    }
}
