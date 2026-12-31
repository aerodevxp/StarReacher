package com.starreacher.app.sync

import com.starreacher.app.data.AppJson
import com.starreacher.app.data.AppSettings
import com.starreacher.app.data.WorkoutStore
import kotlinx.serialization.Serializable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.WeekFields
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class SyncResult(
    val uploaded: List<String> = emptyList(),
    val downloaded: List<String> = emptyList(),
    val deleted: List<String> = emptyList(),
    val unchanged: List<String> = emptyList(),
    val errors: List<String> = emptyList(),
    /** Files deleted on this device whose remote copy was left alone this round. */
    val skippedDeletions: List<String> = emptyList(),
) {
    val ok: Boolean get() = errors.isEmpty()
    val didAnything: Boolean
        get() = uploaded.isNotEmpty() || downloaded.isNotEmpty() || deleted.isNotEmpty()

    fun summary(): String {
        val parts = mutableListOf<String>()
        if (uploaded.isNotEmpty()) parts += "backed up ${uploaded.size}"
        if (deleted.isNotEmpty()) parts += "removed ${deleted.size}"
        if (skippedDeletions.isNotEmpty()) parts += "${skippedDeletions.size} awaiting removal"
        if (downloaded.isNotEmpty()) parts += "pulled newer ${downloaded.size}"
        if (unchanged.isNotEmpty()) parts += "up to date ${unchanged.size}"
        if (errors.isNotEmpty()) parts += "${errors.size} failed"
        return if (parts.isEmpty()) "Nothing to sync" else parts.joinToString(", ")
    }
}

/** One batch of files a sync removed from the server, stashed locally so it can be rolled back. */
@Serializable
data class TrashBatch(
    val id: String = "",
    val at: Long = 0L,
    val files: List<String> = emptyList(),
)

/**
 * Two-way backup sync with the device as the primary store.
 *
 *  - Files live on the device under [WorkoutStore.rootDir] (settings.json + workouts/<id>.json).
 *  - The remote folder holds copies of the same files.
 *  - Each file is compared three ways: local content hash, remote content hash, and the hash
 *    recorded at the end of the previous sync. Only the side that changed is used, unless both
 *    changed, in which case the newer modification time wins (remote newer => imported to device).
 *  - Secrets in settings.json (server password, AI API key) are never uploaded.
 */
class SyncEngine(
    private val store: WorkoutStore,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val remoteFactory: (AppSettings) -> RemoteStorage = { remoteFor(it) },
) {
    companion object {
        const val SETTINGS_FILE = "settings.json"
        const val WORKOUTS_DIR = "workouts/"
        const val HISTORY_DIR = "history/"
        const val PHOTOS_DIR = "photos/"
        const val CARDIO_DIR = "cardio/"
        const val CHECKUPS_DIR = "checkups/"
        const val WEIGHINS_DIR = "weighins/"
        const val FOODS_DIR = "foods/"
        const val DIARY_DIR = "diary/"
        const val DEFERRALS_DIR = "deferrals/"
        const val DAYLOGS_DIR = "daylogs/"
        const val ACTIVE_SESSION_FILE = "active_session.json"
        const val ACTIVE_CARDIO_FILE = "active_cardio.json"
        const val BACKUPS_DIR = "backups/"
        const val TRASH_DIR = "trash/"
        private const val BATCH_META = "_batch.json"
        private const val MAX_TRASH_BATCHES = 5
        private const val SETTINGS_REMOTE_NAME = "settings.json"
        private const val BACKUP_PREFIX = "starreacher-"
        private const val MAX_BACKUPS = 3

        /** ISO week key such as "2026-W52"; one backup archive per week. */
        fun isoWeekKey(millis: Long): String {
            val date = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()
            val year = date.get(WeekFields.ISO.weekBasedYear())
            val week = date.get(WeekFields.ISO.weekOfWeekBasedYear())
            return String.format(Locale.US, "%d-W%02d", year, week)
        }
    }

    // ---- deletion trash -----------------------------------------------------------

    private fun trashRoot(): File = File(store.rootDir, TRASH_DIR)

    private fun trashDir(batchId: String): File = File(trashRoot(), batchId)

    private fun stashDeleted(batchId: String, name: String, bytes: ByteArray) {
        val target = File(trashDir(batchId), name)
        runCatching {
            target.parentFile?.mkdirs()
            target.writeBytes(bytes)
        }
    }

    private fun writeBatch(batch: TrashBatch) {
        runCatching {
            val dir = trashDir(batch.id)
            dir.mkdirs()
            File(dir, BATCH_META).writeText(AppJson.encodeToString(TrashBatch.serializer(), batch))
        }
    }

    private fun pruneTrash() {
        val dirs = trashRoot().listFiles { f -> f.isDirectory } ?: return
        val sorted = dirs.sortedByDescending { d ->
            runCatching {
                val meta = File(d, BATCH_META)
                if (meta.isFile) AppJson.decodeFromString(TrashBatch.serializer(), meta.readText()).at else 0L
            }.getOrDefault(0L)
        }
        sorted.drop(MAX_TRASH_BATCHES).forEach { runCatching { it.deleteRecursively() } }
    }

    /** Deletion batches stashed locally, newest first, so Settings can offer a rollback. */
    suspend fun trashBatches(): List<TrashBatch> = withContext(Dispatchers.IO) {
        val dir = trashRoot()
        if (!dir.isDirectory) return@withContext emptyList()
        (dir.listFiles { f -> f.isDirectory } ?: emptyArray())
            .mapNotNull { d ->
                val meta = File(d, BATCH_META)
                if (!meta.isFile) return@mapNotNull null
                runCatching { AppJson.decodeFromString(TrashBatch.serializer(), meta.readText()) }.getOrNull()
            }
            .sortedByDescending { it.at }
    }

    /**
     * Restores the newest stashed deletion batch onto this device and clears its sync tombstones so
     * the next sync uploads the files again.
     */
    suspend fun restoreLatestDeletion(): List<String> = withContext(Dispatchers.IO) {
        val batch = trashBatches().firstOrNull() ?: return@withContext emptyList()
        val dir = trashDir(batch.id)
        val restored = mutableListOf<String>()
        for (name in batch.files) {
            val f = File(dir, name)
            val bytes = runCatching { f.readBytes() }.getOrNull() ?: continue
            writeLocal(name, bytes)
            restored += name
        }
        val state = store.syncState()
        val hashes = state.fileHashes.toMutableMap()
        val pending = state.pendingDeletes.toMutableMap()
        val pendingAt = state.pendingDeleteAt.toMutableMap()
        for (name in batch.files) {
            hashes.remove(name)
            pending.remove(name)
            pendingAt.remove(name)
        }
        store.saveSyncState(
            state.copy(
                fileHashes = hashes,
                pendingDeletes = pending,
                pendingDeleteAt = pendingAt,
            )
        )
        runCatching { dir.deleteRecursively() }
        restored
    }

    /**
     * Runs a sync. When [propagateDeletions] is false, files deleted on this device are left on
     * the remote (and reported in [SyncResult.skippedDeletions]) so the UI can ask first.
     */
    suspend fun sync(
        settings: AppSettings,
        propagateDeletions: Boolean = true,
    ): SyncResult = withContext(Dispatchers.IO) {
        if (!settings.isRemoteConfigured()) {
            return@withContext SyncResult(errors = listOf("Remote host/path not configured"))
        }
        val state = store.syncState()
        val uploads = mutableListOf<String>()
        val downloads = mutableListOf<String>()
        val deletions = mutableListOf<String>()
        val deletedBytes = mutableListOf<Pair<String, ByteArray>>()
        val skippedDeletions = mutableListOf<String>()
        val unchanged = mutableListOf<String>()
        val errors = mutableListOf<String>()
        val newHashes = state.fileHashes.toMutableMap()
        val pendingDeletes = state.pendingDeletes.toMutableMap()
        val pendingDeleteAt = state.pendingDeleteAt.toMutableMap()
        // Give up on tombstones that have sat unresolved for a long time.
        val tombstoneCutoff = clock() - 45L * 24 * 60 * 60 * 1000
        pendingDeleteAt.filter { it.value < tombstoneCutoff }.keys.forEach { key ->
            pendingDeleteAt.remove(key)
            pendingDeletes.remove(key)
        }
        var backupWeek = state.lastBackupWeek

        remoteFactory(settings).use { remote ->
            val remoteEntries = runCatching { remote.list() }
                .getOrElse {
                    return@withContext SyncResult(
                        errors = listOf("Cannot reach remote: ${it.message ?: it.javaClass.simpleName}")
                    )
                }
                .associateBy { it.name }

            val localFiles = localFiles().toMap() // remoteName -> File

            // 1. settings.json is special: never upload secrets, merge secrets on import.
            processSettings(
                settings = settings,
                remote = remote,
                remoteEntry = remoteEntries[SETTINGS_REMOTE_NAME],
                lastHash = state.fileHashes[SETTINGS_REMOTE_NAME],
                uploads = uploads,
                downloads = downloads,
                unchanged = unchanged,
                errors = errors,
            ) { hash -> newHashes[SETTINGS_REMOTE_NAME] = hash }

            // 2. One backup per ISO week, taken before anything is uploaded or removed remotely.
            val week = isoWeekKey(clock())
            if (week != backupWeek && localFiles.isNotEmpty()) {
                try {
                    writeWeeklyBackup(remote, localFiles, settings)
                    backupWeek = week
                } catch (e: Exception) {
                    errors += "backup: ${e.message ?: e.javaClass.simpleName}"
                }
            }

            // 3. Everything else: workouts, history, photos and the active session.
            val allNames = (localFiles.keys + remoteEntries.keys + state.fileHashes.keys + pendingDeletes.keys)
                .filter { it != SETTINGS_REMOTE_NAME && !it.endsWith(".tmp") }
                .sorted()

            for (name in allNames) {
                val localFile = localFiles[name]
                val remoteEntry = remoteEntries[name]
                val lastHash = state.fileHashes[name]

                try {
                    when {
                        localFile == null && remoteEntry == null -> {
                            // Gone on both sides: stop tracking the hash. A deletion tombstone is
                            // kept on purpose so a listing that missed the folder cannot make the
                            // file look "new on the remote" next time and resurrect it.
                            newHashes.remove(name)
                        }

                        localFile != null && remoteEntry == null -> {
                            val bytes = store.readBytesOrNull(localFile)
                            if (bytes == null) {
                                errors += "$name: unreadable locally"
                            } else {
                                remote.write(name, bytes)
                                uploads += name
                                newHashes[name] = sha256(bytes)
                                pendingDeletes.remove(name)
                            }
                        }

                        localFile == null && remoteEntry != null -> {
                            val remoteBytes = remote.read(name)
                            if (remoteBytes == null) {
                                errors += "$name: remote read failed"
                            } else {
                                val remoteHash = sha256(remoteBytes)
                                // The remote copy may go only when it still matches what we had:
                                // either the hash from the last sync, or the hash captured when the
                                // file was deleted. Anything else is a remote edit and wins.
                                val expected = lastHash ?: pendingDeletes[name]
                                val tombstoned = pendingDeletes.containsKey(name)
                                val untouchedRemotely = when {
                                    expected.isNullOrBlank() -> tombstoned
                                    else -> remoteHash == expected
                                }
                                if (untouchedRemotely) {
                                    if (!propagateDeletions) {
                                        skippedDeletions += name
                                        newHashes[name] = remoteHash
                                    } else if (remote.delete(name)) {
                                        deletions += name
                                        deletedBytes += name to remoteBytes
                                        newHashes.remove(name)
                                        pendingDeletes.remove(name)
                                    } else {
                                        errors += "$name: remote delete not supported"
                                    }
                                } else {
                                    // New on the remote, or edited there: the edit wins and is
                                    // brought onto this device, clearing any pending deletion.
                                    writeLocal(name, remoteBytes)
                                    downloads += name
                                    newHashes[name] = remoteHash
                                    pendingDeletes.remove(name)
                                }
                            }
                        }

                        localFile != null && remoteEntry != null -> {
                            pendingDeletes.remove(name)
                            val localBytes = store.readBytesOrNull(localFile)
                            val remoteBytes = remote.read(name)
                            if (localBytes == null || remoteBytes == null) {
                                errors += "$name: read failed"
                            } else {
                                val localHash = sha256(localBytes)
                                val remoteHash = sha256(remoteBytes)
                                val localChanged = localHash != lastHash
                                val remoteChanged = remoteHash != lastHash

                                when {
                                    localHash == remoteHash -> {
                                        unchanged += name
                                        newHashes[name] = localHash
                                    }

                                    localChanged && !remoteChanged -> {
                                        remote.write(name, localBytes)
                                        uploads += name
                                        newHashes[name] = localHash
                                    }

                                    remoteChanged && !localChanged -> {
                                        writeLocal(name, remoteBytes)
                                        downloads += name
                                        newHashes[name] = remoteHash
                                    }

                                    else -> {
                                        // Both sides changed since last sync: newest wins.
                                        val remoteNewer = remoteEntry.modified > localFile.lastModified()
                                        if (remoteNewer) {
                                            writeLocal(name, remoteBytes)
                                            downloads += name
                                            newHashes[name] = remoteHash
                                        } else {
                                            remote.write(name, localBytes)
                                            uploads += name
                                            newHashes[name] = localHash
                                        }
                                    }
                                }
                            }
                        }
                    }
                } catch (e: Exception) {
                    errors += "$name: ${e.message ?: e.javaClass.simpleName}"
                }
            }
        }

        if (deletedBytes.isNotEmpty()) {
            val now = clock()
            val batchId = "del-$now"
            deletedBytes.forEach { (name, bytes) -> stashDeleted(batchId, name, bytes) }
            writeBatch(TrashBatch(id = batchId, at = now, files = deletedBytes.map { it.first }))
            pruneTrash()
        }

        val result = SyncResult(
            uploaded = uploads,
            downloaded = downloads,
            deleted = deletions,
            unchanged = unchanged,
            errors = errors,
            skippedDeletions = skippedDeletions,
        )
        store.saveSyncState(
            state.copy(
                lastSyncAt = clock(),
                lastMessage = result.summary() + if (errors.isNotEmpty()) " — " + errors.first() else "",
                fileHashes = newHashes,
                lastBackupWeek = backupWeek,
                pendingDeletes = pendingDeletes.toSortedMap(),
                pendingDeleteAt = pendingDeleteAt.filterKeys { it in pendingDeletes },
            )
        )
        result
    }

    /**
     * Remote files a sync would delete: gone from this device, but still matching the hash recorded
     * at the end of the last sync. Used to ask before removing anything from the server.
     */
    suspend fun pendingDeletions(settings: AppSettings): List<String> = withContext(Dispatchers.IO) {
        if (!settings.isRemoteConfigured()) return@withContext emptyList()
        val state = store.syncState()
        val localFiles = localFiles().toMap()
        remoteFactory(settings).use { remote ->
            val remoteEntries = runCatching { remote.list() }.getOrNull()
                ?: return@withContext emptyList()
            val out = mutableListOf<String>()
            for (entry in remoteEntries) {
                val name = entry.name
                if (name == SETTINGS_REMOTE_NAME || name.endsWith(".tmp")) continue
                if (localFiles.containsKey(name)) continue
                val expected = state.fileHashes[name] ?: state.pendingDeletes[name]
                val tombstoned = state.pendingDeletes.containsKey(name)
                if (expected == null && !tombstoned) continue
                val bytes = runCatching { remote.read(name) }.getOrNull() ?: continue
                if (expected.isNullOrBlank() || sha256(bytes) == expected) out += name
            }
            out.sorted()
        }
    }

    /** Zips every local file into backups/starreacher-<week>.zip and keeps the newest [MAX_BACKUPS]. */
    private suspend fun writeWeeklyBackup(
        remote: RemoteStorage,
        localFiles: Map<String, File>,
        settings: AppSettings,
    ) {
        val buffer = ByteArrayOutputStream()
        ZipOutputStream(buffer).use { zip ->
            for ((name, file) in localFiles.toSortedMap()) {
                val bytes = if (name == SETTINGS_REMOTE_NAME) {
                    encodeSettingsForRemote(settings)
                } else {
                    store.readBytesOrNull(file)
                }
                if (bytes == null) continue
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        val week = isoWeekKey(clock())
        remote.write("$BACKUPS_DIR$BACKUP_PREFIX$week.zip", buffer.toByteArray())

        val archives = runCatching { remote.listBackups() }
            .getOrDefault(emptyList())
            .filter { it.startsWith(BACKUPS_DIR) && it.endsWith(".zip") }
            .sorted()
        for (old in archives.dropLast(MAX_BACKUPS)) {
            runCatching { remote.delete(old) }
        }
    }

    private suspend fun processSettings(
        settings: AppSettings,
        remote: RemoteStorage,
        remoteEntry: RemoteEntry?,
        lastHash: String?,
        uploads: MutableList<String>,
        downloads: MutableList<String>,
        unchanged: MutableList<String>,
        errors: MutableList<String>,
        recordHash: (String) -> Unit,
    ) {
        try {
            val localSyncedBytes = encodeSettingsForRemote(settings)
            val localHash = sha256(localSyncedBytes)
            if (remoteEntry == null) {
                remote.write(SETTINGS_REMOTE_NAME, localSyncedBytes)
                uploads += SETTINGS_REMOTE_NAME
                recordHash(localHash)
                return
            }
            val remoteBytes = remote.read(SETTINGS_REMOTE_NAME)
            if (remoteBytes == null) {
                errors += "$SETTINGS_REMOTE_NAME: remote read failed"
                return
            }
            val remoteHash = sha256(remoteBytes)
            if (localHash == remoteHash) {
                unchanged += SETTINGS_REMOTE_NAME
                recordHash(localHash)
                return
            }
            val localChanged = localHash != lastHash
            val remoteChanged = remoteHash != lastHash
            val remoteNewer = remoteEntry.modified > store.settingsFile.lastModified()

            val takeRemote = when {
                remoteChanged && !localChanged -> true
                localChanged && !remoteChanged -> false
                else -> remoteNewer
            }

            if (takeRemote) {
                val decoded = runCatching {
                    AppJson.decodeFromString(AppSettings.serializer(), remoteBytes.decodeToString())
                }.getOrNull()
                if (decoded == null) {
                    errors += "$SETTINGS_REMOTE_NAME: remote file unreadable"
                } else {
                    // Remote never carries secrets, so keep the local ones.
                    val merged = decoded.copy(
                        password = decoded.password.ifBlank { settings.password },
                        aiApiKey = decoded.aiApiKey.ifBlank { settings.aiApiKey },
                    )
                    store.saveSettings(merged)
                    downloads += SETTINGS_REMOTE_NAME
                    recordHash(remoteHash)
                }
            } else {
                remote.write(SETTINGS_REMOTE_NAME, localSyncedBytes)
                uploads += SETTINGS_REMOTE_NAME
                recordHash(localHash)
            }
        } catch (e: Exception) {
            errors += "$SETTINGS_REMOTE_NAME: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    private fun encodeSettingsForRemote(settings: AppSettings): ByteArray =
        AppJson.encodeToString(AppSettings.serializer(), settings.syncedCopy()).toByteArray()

    private fun localFiles(): List<Pair<String, File>> {
        val out = mutableListOf<Pair<String, File>>()
        if (store.settingsFile.isFile) out += SETTINGS_REMOTE_NAME to store.settingsFile
        val workouts = store.workoutsDir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: emptyArray()
        for (f in workouts) out += WORKOUTS_DIR + f.name to f
        val history = store.historyDir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: emptyArray()
        for (f in history) out += HISTORY_DIR + f.name to f
        val photos = store.photosDir.listFiles { f -> f.isFile } ?: emptyArray()
        for (f in photos) out += PHOTOS_DIR + f.name to f
        val cardio = store.cardioDir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: emptyArray()
        for (f in cardio) out += CARDIO_DIR + f.name to f
        val checkups = store.checkupsDir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: emptyArray()
        for (f in checkups) out += CHECKUPS_DIR + f.name to f
        val weighIns = store.weighInsDir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: emptyArray()
        for (f in weighIns) out += WEIGHINS_DIR + f.name to f
        val foods = store.foodsDir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: emptyArray()
        for (f in foods) out += FOODS_DIR + f.name to f
        val diary = store.diaryDir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: emptyArray()
        for (f in diary) out += DIARY_DIR + f.name to f
        val deferrals = store.deferralsDir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: emptyArray()
        for (f in deferrals) out += DEFERRALS_DIR + f.name to f
        val dayLogs = store.dayLogsDir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: emptyArray()
        for (f in dayLogs) out += DAYLOGS_DIR + f.name to f
        val active = File(store.rootDir, ACTIVE_SESSION_FILE)
        if (active.isFile) out += ACTIVE_SESSION_FILE to active
        val activeCardio = File(store.rootDir, ACTIVE_CARDIO_FILE)
        if (activeCardio.isFile) out += ACTIVE_CARDIO_FILE to activeCardio
        return out
    }

    private suspend fun writeLocal(remoteName: String, bytes: ByteArray) {
        val target = when {
            remoteName.startsWith(WORKOUTS_DIR) ->
                File(store.workoutsDir, remoteName.removePrefix(WORKOUTS_DIR))
            remoteName.startsWith(HISTORY_DIR) ->
                File(store.historyDir, remoteName.removePrefix(HISTORY_DIR))
            remoteName.startsWith(PHOTOS_DIR) ->
                File(store.photosDir, remoteName.removePrefix(PHOTOS_DIR))
            remoteName.startsWith(CARDIO_DIR) ->
                File(store.cardioDir, remoteName.removePrefix(CARDIO_DIR))
            remoteName.startsWith(CHECKUPS_DIR) ->
                File(store.checkupsDir, remoteName.removePrefix(CHECKUPS_DIR))
            remoteName.startsWith(WEIGHINS_DIR) ->
                File(store.weighInsDir, remoteName.removePrefix(WEIGHINS_DIR))
            remoteName.startsWith(FOODS_DIR) ->
                File(store.foodsDir, remoteName.removePrefix(FOODS_DIR))
            remoteName.startsWith(DIARY_DIR) ->
                File(store.diaryDir, remoteName.removePrefix(DIARY_DIR))
            remoteName.startsWith(DEFERRALS_DIR) ->
                File(store.deferralsDir, remoteName.removePrefix(DEFERRALS_DIR))
            remoteName.startsWith(DAYLOGS_DIR) ->
                File(store.dayLogsDir, remoteName.removePrefix(DAYLOGS_DIR))
            else -> File(store.rootDir, remoteName)
        }
        store.writeBytesAtomic(target, bytes)
    }
}
