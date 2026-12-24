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
    val settingsFile: File = File(rootDir, "settings.json")
    private val syncStateFile: File = File(rootDir, "sync_state.json")
    private val mutex = Mutex()

    constructor(context: Context) : this(File(context.filesDir, "starreacher"))

    init {
        workoutsDir.mkdirs()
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
        mutex.withLock {
            if (!syncStateFile.exists()) SyncState()
            else runCatching { AppJson.decodeFromString(SyncState.serializer(), syncStateFile.readText()) }.getOrDefault(SyncState())
        }
    }

    suspend fun saveSyncState(state: SyncState) = withContext(Dispatchers.IO) {
        mutex.withLock { writeAtomically(syncStateFile, AppJson.encodeToString(SyncState.serializer(), state)) }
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
