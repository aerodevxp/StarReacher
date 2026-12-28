package com.starreacher.app.notify

import android.content.Context
import com.starreacher.app.data.AppSettings
import com.starreacher.app.data.Checkup
import com.starreacher.app.data.CheckupCadence
import com.starreacher.app.data.CheckupDeferral

/** Decides when a check-up reminder fires and when the persistent nudge should stay up. */
object CheckupReminder {
    /**
     * The local day key to start a persistent nudge for right now, or null when nothing new is
     * due. Nothing fires when reminders are off, the nudge already ran today, a check-up was
     * logged today, a reason was already given today, or the cadence has not elapsed yet.
     */
    fun dueDayKey(
        settings: AppSettings,
        checkups: List<Checkup>,
        deferrals: List<CheckupDeferral>,
        now: Long,
    ): String? {
        if (!settings.checkupReminderEnabled) return null
        val today = CheckupCadence.dayKey(now)
        if (settings.checkupNudgeDayKey == today) return null
        if (CheckupCadence.loggedOn(checkups, now)) return null
        if (CheckupCadence.deferredOn(deferrals, now)) return null
        // Once the cadence has elapsed the user is overdue: every day is a check-up day until a
        // check-up is logged (or a reason given for that day), not just the first day it fired.
        val due = CheckupCadence.overdue(
            checkups = checkups,
            everyDays = settings.checkupReminderEveryDays,
            now = now,
            startedAt = settings.checkupReminderStartedAt,
        )
        return if (due) today else null
    }

    /** Day key of the nudge that should still be on screen right now, or null. */
    fun activeDay(
        settings: AppSettings,
        checkups: List<Checkup>,
        deferrals: List<CheckupDeferral>,
        now: Long,
    ): String? = CheckupCadence.activeNudgeDay(settings, checkups, deferrals, now)

    /** Posts (or re-posts) the persistent nudge, saying how long it has been since a check-up.
     * The first post of the day alerts; every re-post (30-minute or swipe-away) is silent. */
    fun notify(context: Context, checkups: List<Checkup>, now: Long, silent: Boolean = false) {
        val latest = checkups.maxOfOrNull { it.createdAt }
        val days = latest?.let { CheckupCadence.daysSince(it, now) }
        CheckupNotifier.notifyNudge(context, days, silent)
    }
}
