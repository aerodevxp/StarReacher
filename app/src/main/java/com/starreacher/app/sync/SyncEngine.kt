package com.starreacher.app.sync

import com.starreacher.app.data.AppJson
import com.starreacher.app.data.AppSettings
import com.starreacher.app.data.WorkoutStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class SyncResult(
    val uploaded: List<String> = emptyList(),
    val downloaded: List<String> = emptyList(),
    val unchanged: List<String> = emptyList(),
    val errors: List<String> = emptyList(),
) {
    val ok: Boolean get() = errors.isEmpty()
    val didAnything: Boolean get() = uploaded.isNotEmpty() || downloaded.isNotEmpty()

    fun summary(): String {
        val parts = mutableListOf<String>()
        if (uploaded.isNotEmpty()) parts += "backed up ${uploaded.size}"
        if (downloaded.isNotEmpty()) parts += "pulled newer ${downloaded.size}"
        if (unchanged.isNotEmpty()) parts += "up to date ${unchanged.size}"
        if (errors.isNotEmpty()) parts += "${errors.size} failed"
        return if (parts.isEmpty()) "Nothing to sync" else parts.joinToString(", ")
    }
}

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
    private val remoteFactory: (AppSettings) -> RemoteStorage = { remoteFor(it) },
) {
    companion object {
        const val SETTINGS_FILE = "settings.json"
        const val WORKOUTS_DIR = "workouts/"
        const val HISTORY_DIR = "history/"
        const val PHOTOS_DIR = "photos/"
        const val ACTIVE_SESSION_FILE = "active_session.json"
        private const val SETTINGS_REMOTE_NAME = "settings.json"
    }

    suspend fun sync(settings: AppSettings): SyncResult = withContext(Dispatchers.IO) {
        if (!settings.isRemoteConfigured()) {
            return@withContext SyncResult(errors = listOf("Remote host/path not configured"))
        }
        val state = store.syncState()
        val uploads = mutableListOf<String>()
        val downloads = mutableListOf<String>()
        val unchanged = mutableListOf<String>()
        val errors = mutableListOf<String>()
        val newHashes = state.fileHashes.toMutableMap()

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

            // 2. workout programs and everything else.
            val allNames = (localFiles.keys + remoteEntries.keys)
                .filter { it != SETTINGS_REMOTE_NAME && !it.endsWith(".tmp") }
                .sorted()

            for (name in allNames) {
                val localFile = localFiles[name]
                val remoteEntry = remoteEntries[name]
                val lastHash = state.fileHashes[name]

                try {
                    when {
                        localFile != null && remoteEntry == null -> {
                            val bytes = store.readBytesOrNull(localFile)
                            if (bytes == null) {
                                errors += "$name: unreadable locally"
                            } else {
                                remote.write(name, bytes)
                                uploads += name
                                newHashes[name] = sha256(bytes)
                            }
                        }

                        localFile == null && remoteEntry != null -> {
                            val bytes = remote.read(name)
                            if (bytes == null) {
                                errors += "$name: remote read failed"
                            } else {
                                writeLocal(name, bytes)
                                downloads += name
                                newHashes[name] = sha256(bytes)
                            }
                        }

                        localFile != null && remoteEntry != null -> {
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

        val result = SyncResult(uploads, downloads, unchanged, errors)
        store.saveSyncState(
            state.copy(
                lastSyncAt = System.currentTimeMillis(),
                lastMessage = result.summary() + if (errors.isNotEmpty()) " — " + errors.first() else "",
                fileHashes = newHashes,
            )
        )
        result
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
        val active = File(store.rootDir, ACTIVE_SESSION_FILE)
        if (active.isFile) out += ACTIVE_SESSION_FILE to active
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
            else -> File(store.rootDir, remoteName)
        }
        store.writeBytesAtomic(target, bytes)
    }
}
