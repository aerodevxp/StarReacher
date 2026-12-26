package com.starreacher.app.notify

import android.content.Context
import com.starreacher.app.data.AppSettings
import com.starreacher.app.data.CheckupCadence
import com.starreacher.app.data.Checkup

/** Decides whether a check-up reminder is due right now. */
object CheckupReminder {
    fun shouldNotify(checkups: List<Checkup>, settings: AppSettings, now: Long): Boolean {
        if (!settings.checkupReminderEnabled) return false
        return CheckupCadence.isDue(
            checkups = checkups,
            everyDays = settings.checkupReminderEveryDays,
            lastNotifiedAt = settings.checkupLastNotifiedAt,
            now = now,
            startedAt = settings.checkupReminderStartedAt,
        )
    }

    fun notify(context: Context, checkups: List<Checkup>, now: Long) {
        val latest = checkups.maxOfOrNull { it.createdAt }
        val days = latest?.let { CheckupCadence.daysSince(it, now) }
        CheckupNotifier.notifyDue(context, days)
    }
}
