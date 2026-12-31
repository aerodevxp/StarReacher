package com.starreacher.app

import com.starreacher.app.data.AppJson
import com.starreacher.app.data.AppSettings
import com.starreacher.app.data.CardioEntry
import com.starreacher.app.data.Checkup
import com.starreacher.app.data.WorkoutDay
import com.starreacher.app.data.WorkoutProgram
import com.starreacher.app.data.WorkoutStore
import com.starreacher.app.sync.RemoteEntry
import com.starreacher.app.sync.RemoteStorage
import com.starreacher.app.sync.SyncEngine
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.time.Instant
import java.util.zip.ZipInputStream

class FakeRemote : RemoteStorage {
    val files = mutableMapOf<String, ByteArray>()
    val modified = mutableMapOf<String, Long>()

    override suspend fun list(): List<RemoteEntry> =
        files.filterKeys { !it.startsWith(SyncEngine.BACKUPS_DIR) }
            .map { (name, bytes) -> RemoteEntry(name, bytes.size.toLong(), modified[name] ?: 0L) }

    override suspend fun read(name: String): ByteArray? = files[name]

    override suspend fun write(name: String, bytes: ByteArray) {
        files[name] = bytes
        modified[name] = System.currentTimeMillis()
    }

    override suspend fun delete(name: String): Boolean {
        modified.remove(name)
        return files.remove(name) != null
    }

    override suspend fun listBackups(): List<String> =
        files.keys.filter { it.startsWith(SyncEngine.BACKUPS_DIR) }.sorted()
}

class SyncEngineTest {
    private fun tempStore(): WorkoutStore {
        val dir = Files.createTempDirectory("starreacher-test").toFile()
        return WorkoutStore(dir)
    }

    private fun settings() = AppSettings(
        host = "example.org",
        remotePath = "/backup",
        username = "u",
        password = "secret",
        aiApiKey = "key123",
    )

    private fun program(name: String, dayTitle: String = "Day") =
        WorkoutProgram(name = name, days = listOf(WorkoutDay(title = dayTitle)))

    @Test
    fun firstSyncUploadsEverythingButNotSecrets() = runTest {
        val store = tempStore()
        store.saveSettings(settings())
        store.saveProgram(program("Push Day"))
        val remote = FakeRemote()
        val result = SyncEngine(store) { remote }.sync(settings())

        assertTrue(result.ok)
        assertTrue(result.uploaded.contains("settings.json"))
        assertTrue(result.uploaded.any { it.startsWith("workouts/") })

        val remoteSettings = AppJson.decodeFromString(
            AppSettings.serializer(), remote.files["settings.json"]!!.decodeToString()
        )
        assertEquals("", remoteSettings.password)
        assertEquals("", remoteSettings.aiApiKey)
        assertEquals("example.org", remoteSettings.host)

        // Device keeps its secrets.
        val local = store.settings()
        assertEquals("secret", local.password)
        assertEquals("key123", local.aiApiKey)
    }

    @Test
    fun unchangedSecondSyncDoesNothing() = runTest {
        val store = tempStore()
        store.saveSettings(settings())
        store.saveProgram(program("Push Day"))
        val remote = FakeRemote()
        val engine = SyncEngine(store) { remote }
        engine.sync(settings())
        val second = engine.sync(settings())
        assertTrue(second.uploaded.isEmpty())
        assertTrue(second.downloaded.isEmpty())
        assertFalse(second.didAnything)
    }

    @Test
    fun localEditIsPushedToRemote() = runTest {
        val store = tempStore()
        store.saveSettings(settings())
        val saved = store.saveProgram(program("Push Day"))
        val remote = FakeRemote()
        val engine = SyncEngine(store) { remote }
        engine.sync(settings())

        store.saveProgram(saved.copy(name = "Push Day v2"))
        val result = engine.sync(settings())

        val name = "workouts/${saved.id}.json"
        assertEquals(listOf(name), result.uploaded)
        val remoteProgram = AppJson.decodeFromString(
            WorkoutProgram.serializer(), remote.files[name]!!.decodeToString()
        )
        assertEquals("Push Day v2", remoteProgram.name)
    }

    @Test
    fun newerRemoteVersionIsImportedToDevice() = runTest {
        val store = tempStore()
        store.saveSettings(settings())
        val saved = store.saveProgram(program("Push Day"))
        val remote = FakeRemote()
        val engine = SyncEngine(store) { remote }
        engine.sync(settings())

        // Simulate another device editing the program and uploading it later.
        val name = "workouts/${saved.id}.json"
        val remoteEdited = saved.copy(name = "Edited Elsewhere")
        remote.files[name] = AppJson.encodeToString(
            WorkoutProgram.serializer(), remoteEdited
        ).toByteArray()
        remote.modified[name] = System.currentTimeMillis() + 60_000

        val result = engine.sync(settings())
        assertEquals(listOf(name), result.downloaded)
        val local = store.program(saved.id)
        assertNotNull(local)
        assertEquals("Edited Elsewhere", local!!.name)
    }

    @Test
    fun remoteOnlyProgramIsImported() = runTest {
        val store = tempStore()
        store.saveSettings(settings())
        val remote = FakeRemote()
        val other = program("From Laptop")
        val name = "workouts/${other.id}.json"
        remote.files[name] = AppJson.encodeToString(WorkoutProgram.serializer(), other).toByteArray()
        remote.modified[name] = System.currentTimeMillis()
        remote.files["settings.json"] = AppJson.encodeToString(
            AppSettings.serializer(),
            AppSettings(host = "example.org", remotePath = "/backup"),
        ).toByteArray()
        remote.modified["settings.json"] = System.currentTimeMillis()

        val result = SyncEngine(store) { remote }.sync(settings())
        assertTrue(result.downloaded.contains(name))
        val local = store.program(other.id)
        assertNotNull(local)
        assertEquals("From Laptop", local!!.name)
    }

    @Test
    fun remoteSettingsNewerButSecretsKeptLocally() = runTest {
        val store = tempStore()
        store.saveSettings(settings())
        val remote = FakeRemote()
        val engine = SyncEngine(store) { remote }
        engine.sync(settings())

        val remoteSettings = settings().syncedCopy().copy(
            syncIntervalMinutes = 15,
            host = "new.example.org",
        )
        remote.files["settings.json"] = AppJson.encodeToString(
            AppSettings.serializer(), remoteSettings
        ).toByteArray()
        remote.modified["settings.json"] = System.currentTimeMillis() + 60_000

        val result = engine.sync(settings())
        assertTrue(result.downloaded.contains("settings.json"))
        val local = store.settings()
        assertEquals(15, local.syncIntervalMinutes)
        assertEquals("new.example.org", local.host)
        assertEquals("secret", local.password)
        assertEquals("key123", local.aiApiKey)
    }

    @Test
    fun localDeletionRemovesTheBackupCopyAndKeepsAWeeklyArchive() = runTest {
        val store = tempStore()
        store.saveSettings(settings())
        val saved = store.saveProgram(program("Push Day"))
        val remote = FakeRemote()
        val engine = SyncEngine(store) { remote }
        engine.sync(settings())

        val name = "workouts/${saved.id}.json"
        assertTrue(remote.files.containsKey(name))
        val backups = remote.files.keys.filter { it.startsWith(SyncEngine.BACKUPS_DIR) }.sorted()
        assertEquals(1, backups.size)

        store.deleteProgram(saved.id)
        val result = engine.sync(settings())

        assertTrue(result.ok)
        assertEquals(listOf(name), result.deleted)
        assertFalse(remote.files.containsKey(name))

        // The weekly archive still holds the deleted program.
        ZipInputStream(ByteArrayInputStream(remote.files[backups[0]]!!)).use { zip ->
            val entries = generateSequence { zip.nextEntry }.map { it.name }.toList()
            assertTrue(entries.contains(name))
            assertTrue(entries.contains("settings.json"))
        }
    }

    @Test
    fun remoteEditBeatsALocalDeletion() = runTest {
        val store = tempStore()
        store.saveSettings(settings())
        val saved = store.saveProgram(program("Push Day"))
        val remote = FakeRemote()
        val engine = SyncEngine(store) { remote }
        engine.sync(settings())

        val name = "workouts/${saved.id}.json"
        store.deleteProgram(saved.id)
        remote.files[name] = AppJson.encodeToString(
            WorkoutProgram.serializer(), saved.copy(name = "Edited Elsewhere")
        ).toByteArray()
        remote.modified[name] = System.currentTimeMillis() + 60_000

        val result = engine.sync(settings())
        assertTrue(result.ok)
        assertEquals(listOf(name), result.downloaded)
        assertEquals("Edited Elsewhere", store.program(saved.id)?.name)
    }

    @Test
    fun cardioAndCheckupsSyncIntoTheirOwnFolders() = runTest {
        val store = tempStore()
        store.saveSettings(settings())
        val run = CardioEntry(kind = "Run", startedAt = 1_000L, finishedAt = 2_000L, distanceKm = 5.0)
        val checkup = Checkup(createdAt = 1_000L, weight = "180 lbs")
        store.saveCardio(run)
        store.saveCheckup(checkup)
        val remote = FakeRemote()
        val result = SyncEngine(store) { remote }.sync(settings())
        assertTrue(result.ok)
        assertTrue(remote.files.containsKey("cardio/${run.id}.json"))
        assertTrue(remote.files.containsKey("checkups/${checkup.id}.json"))
        val pulled = AppJson.decodeFromString(CardioEntry.serializer(), remote.files["cardio/${run.id}.json"]!!.decodeToString())
        assertEquals(5.0, pulled.distanceKm, 0.001)
    }

    @Test
    fun deletionCanBeDeferredForConfirmation() = runTest {
        val store = tempStore()
        store.saveSettings(settings())
        val saved = store.saveProgram(program("Push Day"))
        val remote = FakeRemote()
        val engine = SyncEngine(store) { remote }
        engine.sync(settings())

        val name = "workouts/${saved.id}.json"
        store.deleteProgram(saved.id)
        val deferred = engine.sync(settings(), propagateDeletions = false)
        assertTrue(deferred.ok)
        assertTrue(deferred.deleted.isEmpty())
        assertEquals(listOf(name), deferred.skippedDeletions)
        assertTrue(remote.files.containsKey(name))

        // The pending list surfaces it, and approving removes it for real.
        assertEquals(listOf(name), engine.pendingDeletions(settings()))
        val approved = engine.sync(settings(), propagateDeletions = true)
        assertEquals(listOf(name), approved.deleted)
        assertFalse(remote.files.containsKey(name))
    }

    @Test
    fun localDeletionIsStashedSoItCanBeRolledBack() = runTest {
        val store = tempStore()
        store.saveSettings(settings())
        val saved = store.saveProgram(program("Push Day"))
        val remote = FakeRemote()
        val engine = SyncEngine(store) { remote }
        engine.sync(settings())

        val name = "workouts/${saved.id}.json"
        store.deleteProgram(saved.id)
        val result = engine.sync(settings())
        assertEquals(listOf(name), result.deleted)
        assertFalse(remote.files.containsKey(name))

        // The removed file is stashed locally and offered as a rollback batch.
        val batches = engine.trashBatches()
        assertEquals(1, batches.size)
        assertEquals(listOf(name), batches[0].files)

        // Rolling back puts the file back on the device and forgets the tombstone.
        val restored = engine.restoreLatestDeletion()
        assertEquals(listOf(name), restored)
        assertEquals("Push Day", store.program(saved.id)?.name)
        assertTrue(engine.trashBatches().isEmpty())
        assertTrue(store.syncState().pendingDeletes.isEmpty())

        // And the next sync uploads it to the server again.
        val after = engine.sync(settings())
        assertTrue(after.uploaded.contains(name))
        assertTrue(remote.files.containsKey(name))
    }

    @Test
    fun rollbackWithNothingStashedReturnsEmpty() = runTest {
        val store = tempStore()
        store.saveSettings(settings())
        val remote = FakeRemote()
        val engine = SyncEngine(store) { remote }
        engine.sync(settings())
        assertTrue(engine.trashBatches().isEmpty())
        assertTrue(engine.restoreLatestDeletion().isEmpty())
    }

    @Test
    fun weeklyBackupsKeepOnlyTheNewestThree() = runTest {
        val store = tempStore()
        store.saveSettings(settings())
        store.saveProgram(program("Push Day"))
        val remote = FakeRemote()
        var now = Instant.parse("2026-01-05T12:00:00Z").toEpochMilli()
        val engine = SyncEngine(store, { now }, { remote })

        repeat(4) {
            assertTrue(engine.sync(settings()).ok)
            now += 7L * 24 * 60 * 60 * 1000
        }

        val backups = remote.files.keys.filter { it.startsWith(SyncEngine.BACKUPS_DIR) }.sorted()
        assertEquals(3, backups.size)
        assertTrue(backups.all { it.endsWith(".zip") })

        // A second sync in the same week does not add a fourth archive.
        assertTrue(engine.sync(settings()).ok)
        assertEquals(3, remote.files.keys.count { it.startsWith(SyncEngine.BACKUPS_DIR) })
    }

    @Test
    fun unreachableRemoteReportsError() = runTest {
        val store = tempStore()
        store.saveSettings(settings())
        val remote = object : RemoteStorage {
            override suspend fun list(): List<RemoteEntry> =
                throw java.io.IOException("connection refused")
            override suspend fun read(name: String): ByteArray? = null
            override suspend fun write(name: String, bytes: ByteArray) {}
        }
        val result = SyncEngine(store) { remote }.sync(settings())
        assertFalse(result.ok)
        assertTrue(result.errors.first().contains("connection refused"))
    }

    @Test
    fun tombstonedDeletionRemovesTheRemoteCopyWithoutAStoredHash() = runTest {
        val store = tempStore()
        store.saveSettings(settings())
        val saved = store.saveProgram(program("Push Day"))
        val remote = FakeRemote()
        val engine = SyncEngine(store) { remote }
        engine.sync(settings())

        val name = "workouts/${saved.id}.json"
        store.deleteProgram(saved.id)
        store.recordPendingDeletes(listOf(name))
        // Simulate a wiped hash map: the tombstone alone must still remove the server copy.
        store.saveSyncState(store.syncState().copy(fileHashes = emptyMap()))

        val result = engine.sync(settings())
        assertTrue(result.ok)
        assertEquals(listOf(name), result.deleted)
        assertFalse(remote.files.containsKey(name))
        assertTrue(store.syncState().pendingDeletes.isEmpty())
    }

    @Test
    fun remoteEditStillBeatsATombstonedDeletion() = runTest {
        val store = tempStore()
        store.saveSettings(settings())
        val saved = store.saveProgram(program("Push Day"))
        val remote = FakeRemote()
        val engine = SyncEngine(store) { remote }
        engine.sync(settings())

        val name = "workouts/${saved.id}.json"
        store.deleteProgram(saved.id)
        store.recordPendingDeletes(listOf(name))
        store.saveSyncState(store.syncState().copy(fileHashes = emptyMap()))
        remote.files[name] = AppJson.encodeToString(
            WorkoutProgram.serializer(), saved.copy(name = "Edited Elsewhere")
        ).toByteArray()
        remote.modified[name] = System.currentTimeMillis() + 60_000

        val result = engine.sync(settings())
        assertTrue(result.ok)
        assertEquals(listOf(name), result.downloaded)
        assertEquals("Edited Elsewhere", store.program(saved.id)?.name)
        assertTrue(store.syncState().pendingDeletes.isEmpty())
    }

    @Test
    fun aListingThatMissedTheFolderDoesNotResurrectADeletedProgram() = runTest {
        val store = tempStore()
        store.saveSettings(settings())
        val saved = store.saveProgram(program("Push Day"))
        val remote = FakeRemote()
        val full = SyncEngine(store) { remote }
        full.sync(settings())
        val name = "workouts/${saved.id}.json"

        store.deleteProgram(saved.id)
        store.recordPendingDeletes(listOf(name))

        // One round where the server listing omits the workouts folder entirely.
        val flaky = object : RemoteStorage by remote {
            override suspend fun list(): List<RemoteEntry> =
                remote.list().filterNot { it.name.startsWith("workouts/") }
        }
        val first = SyncEngine(store) { flaky }.sync(settings())
        assertTrue(first.ok)
        assertTrue(remote.files.containsKey(name))
        assertTrue(store.syncState().pendingDeletes.contains(name))

        // The next full listing still knows it was deleted and removes it.
        val second = full.sync(settings())
        assertTrue(second.ok)
        assertEquals(listOf(name), second.deleted)
        assertFalse(remote.files.containsKey(name))
    }
}
