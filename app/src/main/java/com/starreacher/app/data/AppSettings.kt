package com.starreacher.app.data

import kotlinx.serialization.Serializable

@Serializable
data class AppSettings(
    val protocol: String = "FTP",
    val host: String = "",
    val port: Int = 21,
    val share: String = "",
    val remotePath: String = "/starreacher",
    val username: String = "",
    val password: String = "",
    val passive: Boolean = true,
    val useTls: Boolean = false,
    val autoSync: Boolean = true,
    val syncIntervalMinutes: Int = 60,
    val aiBaseUrl: String = "https://api.venice.ai/api/v1",
    val aiModel: String = "venice-uncensored",
    val aiApiKey: String = "",
    val defaultRestSeconds: Int = 120,
    val transitionExtraSeconds: Int = 60,
    val autoAdvanceRest: Boolean = true,
    val coachAdviceEnabled: Boolean = true,
    val coachAdviceEverySessions: Int = 2,
    val restNotificationEnabled: Boolean = true,
    val restSoundEnabled: Boolean = true,
    val setSoundEnabled: Boolean = true,
    val finishSoundEnabled: Boolean = true,
    /** Sound-effect volume, 0-100. Applied on top of the normalised clip loudness. */
    val sfxVolume: Int = 80,
    val autoCheckUpdates: Boolean = true,
    val checkupReminderEnabled: Boolean = true,
    val checkupReminderEveryDays: Int = 30,
    val checkupReminderStartedAt: Long = 0L,
    val checkupLastNotifiedAt: Long = 0L,
    /** Day key ("2026-12-28") of the persistent check-up nudge currently showing, blank when none. */
    val checkupNudgeDayKey: String = "",
    /** Epoch millis until which a "remind me tonight" snooze suppresses the nudge. */
    val checkupSnoozeUntil: Long = 0L,
    val weighInReminderEnabled: Boolean = false,
    val weighInReminderEveryDays: Int = 7,
    val weighInReminderStartedAt: Long = 0L,
    val weighInLastNotifiedAt: Long = 0L,
    val gymReminderEnabled: Boolean = false,
    val gymReminderDays: List<Int> = emptyList(),
    val gymReminderHour: Int = 18,
    val gymReminderMinute: Int = 0,
    val gymLastNotifiedDay: String = "",
    /** Daily calorie target in kcal; 0 means not set. */
    val calorieTarget: Int = 0,
    /** Daily protein target in grams; 0 means not set. */
    val proteinTargetGrams: Int = 0,
    /** Daily carbs target in grams; 0 means not set. */
    val carbsTargetGrams: Int = 0,
    /** Daily fat target in grams; 0 means not set. */
    val fatTargetGrams: Int = 0,
    /** One-shot evening reminder to log food if the day isn't marked logged. */
    val dietReminderEnabled: Boolean = false,
    /** Hour (0-23) the diet reminder fires; default 19:00. */
    val dietReminderHour: Int = 19,
    /** Day key of the last diet reminder post; blank means never. */
    val dietLastNotifiedDay: String = "",
    /** Version the user dismissed the home-screen update banner for. */
    val updateDismissedVersion: String = "",
    val profile: CoachProfile = CoachProfile(),
) {
    val isSmb: Boolean get() = protocol.equals("SMB", ignoreCase = true)

    fun isRemoteConfigured(): Boolean =
        host.isNotBlank() && remotePath.isNotBlank() && (!isSmb || share.isNotBlank())

    fun isAiConfigured(): Boolean = aiBaseUrl.isNotBlank() && aiModel.isNotBlank()

    /** Copy safe to store on the remote server (no secrets). */
    fun syncedCopy(): AppSettings = copy(password = "", aiApiKey = "")
}

@Serializable
data class SyncState(
    val lastSyncAt: Long = 0L,
    val lastMessage: String = "",
    val fileHashes: Map<String, String> = emptyMap(),
    val lastBackupWeek: String = "",
    /**
     * Remote names deleted on this device that still need to go from the server, mapped to the
     * content hash the file had here when it was deleted (blank when unknown). Kept until the
     * remote copy is actually removed, or until it turns out to have been edited remotely (then
     * the edit wins), so a listing that misses a folder cannot bring a deleted file back.
     */
    val pendingDeletes: Map<String, String> = emptyMap(),

    /** When each pending deletion was recorded, so stale tombstones can be expired. */
    val pendingDeleteAt: Map<String, Long> = emptyMap(),
)
