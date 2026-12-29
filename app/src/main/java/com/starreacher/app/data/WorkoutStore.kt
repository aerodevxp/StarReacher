package com.starreacher.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * On-device storage. Everything lives in filesDir/starreacher so sync can treat each file
 * independently. The device is the primary store; the remote is a backup.
 */
class WorkoutStore(val rootDir: File) {
    val workoutsDir: File = File(rootDir, "workouts")
    val historyDir: File = File(rootDir, "history")
    val photosDir: File = File(rootDir, "photos")
    val cardioDir: File = File(rootDir, "cardio")
    val checkupsDir: File = File(rootDir, "checkups")
    val weighInsDir: File = File(rootDir, "weighins")
    val foodsDir: File = File(rootDir, "foods")
    val diaryDir: File = File(rootDir, "diary")
    val deferralsDir: File = File(rootDir, "deferrals")
    val dayLogsDir: File = File(rootDir, "daylogs")
    val settingsFile: File = File(rootDir, "settings.json")
    private val activeCardioFile: File = File(rootDir, "active_cardio.json")
    private val syncStateFile: File = File(rootDir, "sync_state.json")
    private val activeSessionFile: File = File(rootDir, "active_session.json")
    private val mutex = Mutex()

    constructor(context: Context) : this(File(context.filesDir, "starreacher"))

    init {
        workoutsDir.mkdirs()
        historyDir.mkdirs()
        photosDir.mkdirs()
        cardioDir.mkdirs()
        checkupsDir.mkdirs()
        weighInsDir.mkdirs()
        foodsDir.mkdirs()
        diaryDir.mkdirs()
        deferralsDir.mkdirs()
        dayLogsDir.mkdirs()
    }

    suspend fun programs(): List<WorkoutProgram> = withContext(Dispatchers.IO) {
        mutex.withLock {
            (workoutsDir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: emptyArray())
                .mapNotNull { readProgram(it) }
                .sortedBy { it.name.lowercase() }
        }
    }

    suspend fun program(id: String): WorkoutProgram? = withContext(Dispatchers.IO) {
        mutex.withLock { readProgram(File(workoutsDir, "$id.json")) }
    }

    private fun readProgram(file: File): WorkoutProgram? =
        if (file.exists()) {
            runCatching { AppJson.decodeFromString(WorkoutProgram.serializer(), file.readText()) }.getOrNull()
        } else null

    suspend fun saveProgram(program: WorkoutProgram): WorkoutProgram = withContext(Dispatchers.IO) {
        mutex.withLock {
            val updated = program.copy(updatedAt = System.currentTimeMillis())
            writeAtomically(File(workoutsDir, "${updated.id}.json"), AppJson.encodeToString(WorkoutProgram.serializer(), updated))
            updated
        }
    }

    suspend fun deleteProgram(id: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            File(workoutsDir, "$id.json").delete()
            Unit
        }
    }

    suspend fun settings(): AppSettings = withContext(Dispatchers.IO) {
        mutex.withLock { readSettings() }
    }

    private fun readSettings(): AppSettings {
        if (!settingsFile.exists()) return AppSettings()
        return runCatching { AppJson.decodeFromString(AppSettings.serializer(), settingsFile.readText()) }
            .getOrDefault(AppSettings())
    }

    suspend fun saveSettings(settings: AppSettings) = withContext(Dispatchers.IO) {
        mutex.withLock {
            writeAtomically(settingsFile, AppJson.encodeToString(AppSettings.serializer(), settings))
        }
    }

    suspend fun syncState(): SyncState = withContext(Dispatchers.IO) {
        mutex.withLock { readSyncState() }
    }

    private fun readSyncState(): SyncState =
        if (!syncStateFile.exists()) SyncState()
        else runCatching { AppJson.decodeFromString(SyncState.serializer(), syncStateFile.readText()) }.getOrDefault(SyncState())

    suspend fun saveSyncState(state: SyncState) = withContext(Dispatchers.IO) {
        mutex.withLock { writeAtomically(syncStateFile, AppJson.encodeToString(SyncState.serializer(), state)) }
    }

    /**
     * Remembers files deleted on this device so the next sync removes the remote copies even when
     * the last-synced hash is gone (a wiped sync state, or a listing that missed the folder). The
     * hash the file had when it was deleted is captured here, so an edit made on the server still
     * wins over the deletion instead of being erased.
     */
    suspend fun recordPendingDeletes(names: Collection<String>) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val clean = names.filter { it.isNotBlank() && !it.endsWith(".tmp") }
            if (clean.isEmpty()) return@withLock
            val now = System.currentTimeMillis()
            val state = readSyncState()
            val merged = state.pendingDeletes.toMutableMap()
            val stamps = state.pendingDeleteAt.toMutableMap()
            var changed = false
            for (name in clean) {
                // Keep a hash we already recorded for this name rather than overwriting it blank.
                val hash = state.fileHashes[name] ?: state.pendingDeletes[name] ?: ""
                if (merged.put(name, hash) != hash) changed = true
                if (stamps.put(name, now) != now) changed = true
            }
            if (!changed) return@withLock
            // Tombstones expire so an unreachable server cannot accumulate them forever.
            val cutoff = now - TOMBSTONE_TTL_MS
            val expired = stamps.filter { it.value < cutoff }.keys
            expired.forEach { merged.remove(it); stamps.remove(it) }
            val kept = merged.entries.toList().takeLast(200).map { it.key }.toSet()
            val capped = merged.filterKeys { it in kept }
            val cappedStamps = stamps.filterKeys { it in kept }
            writeAtomically(
                syncStateFile,
                AppJson.encodeToString(
                    SyncState.serializer(),
                    state.copy(pendingDeletes = capped, pendingDeleteAt = cappedStamps),
                ),
            )
        }
    }

    private companion object {
        /** How long a deletion tombstone is kept before it is given up on. */
        const val TOMBSTONE_TTL_MS = 45L * 24 * 60 * 60 * 1000

        /** How many check-up deferral reasons are kept. */
        const val MAX_DEFERRALS = 20
    }

    // ---- workout session + history -----------------------------------------------------

    suspend fun activeSession(): WorkoutSession? = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!activeSessionFile.exists()) null
            else runCatching {
                AppJson.decodeFromString(WorkoutSession.serializer(), activeSessionFile.readText())
            }.getOrNull()
        }
    }

    /** Passing null clears the in-progress workout. */
    suspend fun saveActiveSession(session: WorkoutSession?) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (session == null) {
                activeSessionFile.delete()
            } else {
                writeAtomically(
                    activeSessionFile,
                    AppJson.encodeToString(WorkoutSession.serializer(), session),
                )
            }
        }
    }

    /** Finished workouts, newest first. */
    suspend fun history(): List<HistoryEntry> = withContext(Dispatchers.IO) {
        mutex.withLock {
            (historyDir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: emptyArray())
                .mapNotNull { file ->
                    if (!file.exists()) null
                    else runCatching {
                        AppJson.decodeFromString(HistoryEntry.serializer(), file.readText())
                    }.getOrNull()
                }
                .sortedByDescending { it.finishedAt }
        }
    }

    suspend fun saveHistoryEntry(entry: HistoryEntry) = withContext(Dispatchers.IO) {
        mutex.withLock {
            writeAtomically(
                File(historyDir, "${entry.id}.json"),
                AppJson.encodeToString(HistoryEntry.serializer(), entry),
            )
        }
    }

    suspend fun deleteHistoryEntry(id: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            File(historyDir, "$id.json").delete()
            Unit
        }
    }

    // ---- progress photos ---------------------------------------------------------------

    /** Photo metadata, newest first. */
    suspend fun photos(): List<ProgressPhoto> = withContext(Dispatchers.IO) {
        mutex.withLock {
            (photosDir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: emptyArray())
                .mapNotNull { file ->
                    if (!file.exists()) null
                    else runCatching {
                        AppJson.decodeFromString(ProgressPhoto.serializer(), file.readText())
                    }.getOrNull()
                }
                .sortedByDescending { it.createdAt }
        }
    }

    suspend fun savePhoto(photo: ProgressPhoto, jpeg: ByteArray) {
        writeBytesAtomic(File(photosDir, photo.imageFileName), jpeg)
        savePhotoMetadata(photo)
    }

    suspend fun savePhotoMetadata(photo: ProgressPhoto) = withContext(Dispatchers.IO) {
        mutex.withLock {
            writeAtomically(
                File(photosDir, photo.metaFileName),
                AppJson.encodeToString(ProgressPhoto.serializer(), photo),
            )
        }
    }

    suspend fun deletePhoto(id: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            File(photosDir, "$id.jpg").delete()
            File(photosDir, "$id.json").delete()
            Unit
        }
    }

    fun photoFile(photo: ProgressPhoto): File = File(photosDir, photo.imageFileName)

    // ---- cardio + check-ups ------------------------------------------------------------

    /** Finished runs, newest first. */
    suspend fun cardio(): List<CardioEntry> = withContext(Dispatchers.IO) {
        mutex.withLock {
            (cardioDir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: emptyArray())
                .mapNotNull { file ->
                    runCatching { AppJson.decodeFromString(CardioEntry.serializer(), file.readText()) }.getOrNull()
                }
                .sortedByDescending { it.startedAt }
        }
    }

    suspend fun saveCardio(entry: CardioEntry) = withContext(Dispatchers.IO) {
        mutex.withLock {
            writeAtomically(File(cardioDir, "${entry.id}.json"), AppJson.encodeToString(CardioEntry.serializer(), entry))
        }
    }

    suspend fun deleteCardio(id: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            File(cardioDir, "$id.json").delete()
            Unit
        }
    }

    suspend fun activeCardio(): ActiveCardio? = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!activeCardioFile.exists()) null
            else runCatching { AppJson.decodeFromString(ActiveCardio.serializer(), activeCardioFile.readText()) }.getOrNull()
        }
    }

    /** Passing null clears the in-progress run. */
    suspend fun saveActiveCardio(active: ActiveCardio?) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (active == null) activeCardioFile.delete()
            else writeAtomically(activeCardioFile, AppJson.encodeToString(ActiveCardio.serializer(), active))
            Unit
        }
    }

    /** Check-ups, oldest first. */
    suspend fun checkups(): List<Checkup> = withContext(Dispatchers.IO) {
        mutex.withLock {
            (checkupsDir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: emptyArray())
                .mapNotNull { file ->
                    runCatching { AppJson.decodeFromString(Checkup.serializer(), file.readText()) }.getOrNull()
                }
                .sortedBy { it.createdAt }
        }
    }

    suspend fun saveCheckup(checkup: Checkup) = withContext(Dispatchers.IO) {
        mutex.withLock {
            writeAtomically(File(checkupsDir, "${checkup.id}.json"), AppJson.encodeToString(Checkup.serializer(), checkup))
        }
    }

    suspend fun deleteCheckup(id: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            File(checkupsDir, "$id.json").delete()
            Unit
        }
    }

    /** Weigh-ins, oldest first. */
    suspend fun weighIns(): List<WeighIn> = withContext(Dispatchers.IO) {
        mutex.withLock {
            (weighInsDir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: emptyArray())
                .mapNotNull { file ->
                    runCatching { AppJson.decodeFromString(WeighIn.serializer(), file.readText()) }.getOrNull()
                }
                .sortedBy { it.at }
        }
    }

    suspend fun saveWeighIn(entry: WeighIn) = withContext(Dispatchers.IO) {
        mutex.withLock {
            writeAtomically(File(weighInsDir, "${entry.id}.json"), AppJson.encodeToString(WeighIn.serializer(), entry))
        }
    }

    suspend fun deleteWeighIn(id: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            File(weighInsDir, "$id.json").delete()
            Unit
        }
    }

    /** The food library, alphabetical. */
    suspend fun foods(): List<Food> = withContext(Dispatchers.IO) {
        mutex.withLock {
            (foodsDir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: emptyArray())
                .mapNotNull { file ->
                    runCatching { AppJson.decodeFromString(Food.serializer(), file.readText()) }.getOrNull()
                }
                .sortedBy { it.name.lowercase() }
        }
    }

    suspend fun saveFood(food: Food) = withContext(Dispatchers.IO) {
        mutex.withLock {
            writeAtomically(File(foodsDir, "${food.id}.json"), AppJson.encodeToString(Food.serializer(), food))
        }
    }

    suspend fun deleteFood(id: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            File(foodsDir, "$id.json").delete()
            Unit
        }
    }

    /** Diary entries, newest first. */
    suspend fun diary(): List<DiaryEntry> = withContext(Dispatchers.IO) {
        mutex.withLock {
            (diaryDir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: emptyArray())
                .mapNotNull { file ->
                    runCatching { AppJson.decodeFromString(DiaryEntry.serializer(), file.readText()) }.getOrNull()
                }
                .sortedByDescending { it.at }
        }
    }

    suspend fun saveDiaryEntry(entry: DiaryEntry) = withContext(Dispatchers.IO) {
        mutex.withLock {
            writeAtomically(File(diaryDir, "${entry.id}.json"), AppJson.encodeToString(DiaryEntry.serializer(), entry))
        }
    }

    suspend fun deleteDiaryEntry(id: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            File(diaryDir, "$id.json").delete()
            Unit
        }
    }

    /** Per-day logged flags, newest day first. */
    suspend fun dayLogs(): List<DayLog> = withContext(Dispatchers.IO) {
        mutex.withLock {
            (dayLogsDir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: emptyArray())
                .mapNotNull { file ->
                    runCatching { AppJson.decodeFromString(DayLog.serializer(), file.readText()) }.getOrNull()
                }
                .sortedByDescending { it.dayKey.ifBlank { it.id } }
        }
    }

    suspend fun saveDayLog(log: DayLog) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val key = log.dayKey.ifBlank { log.id }
            writeAtomically(File(dayLogsDir, "$key.json"), AppJson.encodeToString(DayLog.serializer(), log))
        }
    }

    suspend fun deleteDayLog(id: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            File(dayLogsDir, "$id.json").delete()
            Unit
        }
    }

    /** Check-up deferrals (reasons a check-up was skipped), newest first. */
    suspend fun deferrals(): List<CheckupDeferral> = withContext(Dispatchers.IO) {
        mutex.withLock {
            (deferralsDir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: emptyArray())
                .mapNotNull { file ->
                    runCatching { AppJson.decodeFromString(CheckupDeferral.serializer(), file.readText()) }.getOrNull()
                }
                .sortedByDescending { it.at }
        }
    }

    suspend fun saveDeferral(deferral: CheckupDeferral) = withContext(Dispatchers.IO) {
        mutex.withLock {
            writeAtomically(
                File(deferralsDir, "${deferral.id}.json"),
                AppJson.encodeToString(CheckupDeferral.serializer(), deferral),
            )
            pruneDeferrals()
        }
    }

    /** Keeps only the newest [MAX_DEFERRALS] reasons; they are free text and sync, so cap them. */
    private fun pruneDeferrals() {
        val files = deferralsDir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: return
        if (files.size <= MAX_DEFERRALS) return
        val stamped = files.map { f ->
            val at = runCatching {
                AppJson.decodeFromString(CheckupDeferral.serializer(), f.readText()).at
            }.getOrDefault(0L)
            f to at
        }.sortedByDescending { it.second }
        for (old in stamped.drop(MAX_DEFERRALS)) old.first.delete()
    }

    suspend fun deleteDeferral(id: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            File(deferralsDir, "$id.json").delete()
            Unit
        }
    }

    suspend fun writeBytesAtomic(target: File, bytes: ByteArray) = withContext(Dispatchers.IO) {
        mutex.withLock {
            target.parentFile?.mkdirs()
            val tmp = File(target.parentFile, target.name + ".tmp")
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(target)) {
                target.writeBytes(bytes)
                tmp.delete()
            }
        }
    }

    fun readBytesOrNull(target: File): ByteArray? =
        if (target.exists() && target.isFile) runCatching { target.readBytes() }.getOrNull() else null

    private fun writeAtomically(target: File, text: String) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(target)) {
            target.writeText(text)
            tmp.delete()
        }
    }
}
