package com.starreacher.app

import com.starreacher.app.data.AppJson
import com.starreacher.app.data.AppSettings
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
import java.nio.file.Files

class FakeRemote : RemoteStorage {
    val files = mutableMapOf<String, ByteArray>()
    val modified = mutableMapOf<String, Long>()

    override suspend fun list(): List<RemoteEntry> =
        files.map { (name, bytes) -> RemoteEntry(name, bytes.size.toLong(), modified[name] ?: 0L) }

    override suspend fun read(name: String): ByteArray? = files[name]

    override suspend fun write(name: String, bytes: ByteArray) {
        files[name] = bytes
        modified[name] = System.currentTimeMillis()
    }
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
}
