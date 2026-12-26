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
    val confirmRemoteDeletions: Boolean = true,
    val autoCheckUpdates: Boolean = true,
    val checkupReminderEnabled: Boolean = true,
    val checkupReminderEveryDays: Int = 30,
    val checkupReminderStartedAt: Long = 0L,
    val checkupLastNotifiedAt: Long = 0L,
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
)
