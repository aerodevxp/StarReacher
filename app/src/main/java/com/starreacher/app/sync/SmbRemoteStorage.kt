package com.starreacher.app.sync

import com.starreacher.app.data.AppSettings
import jcifs.CIFSContext
import jcifs.config.PropertyConfiguration
import jcifs.context.BaseContext
import jcifs.smb.NtlmPasswordAuthenticator
import jcifs.smb.SmbFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Properties

/** SMB backup folder via jcifs-ng (SMB2/3). The user supplies host, share and a path inside the share. */
class SmbRemoteStorage(private val settings: AppSettings) : RemoteStorage {

    private val ctx: CIFSContext by lazy {
        val props = Properties().apply {
            put("jcifs.smb.client.enableSMB2", "true")
            put("jcifs.smb.client.disableSMB1", "false")
            put("jcifs.smb.client.minVersion", "SMB202")
            put("jcifs.smb.client.maxVersion", "SMB311")
            put("jcifs.smb.client.connTimeout", "15000")
            put("jcifs.smb.client.responseTimeout", "20000")
            put("jcifs.smb.client.soTimeout", "20000")
            put("jcifs.smb.client.listSize", "100")
            put("jcifs.resolveOrder", "DNS")
        }
        BaseContext(PropertyConfiguration(props))
            .withCredentials(NtlmPasswordAuthenticator("", settings.username, settings.password))
    }

    private val basePath: String = settings.remotePath.trim().trim('/')
    private val shareUrl: String = "smb://${settings.host.trim()}/${settings.share.trim('/')}/"

    private fun url(relative: String): String {
        val sb = StringBuilder(shareUrl)
        if (basePath.isNotEmpty()) sb.append(basePath).append('/')
        sb.append(relative.trimStart('/'))
        return sb.toString()
    }

    private fun file(relative: String): SmbFile = SmbFile(url(relative), ctx)

    private fun ensureBase() {
        val base = SmbFile(shareUrl + if (basePath.isEmpty()) "" else basePath + "/", ctx)
        if (!base.exists()) base.mkdirs()
    }

    override suspend fun list(): List<RemoteEntry> = withContext(Dispatchers.IO) {
        ensureBase()
        val out = mutableListOf<RemoteEntry>()
        for (key in listOf("", "workouts/", "history/", "photos/", "cardio/", "checkups/", "weighins/", "foods/", "diary/", "deferrals/")) {
            val dir = file(key)
            if (!dir.exists()) continue
            val children = dir.listFiles() ?: continue
            for (child in children) {
                if (child.isDirectory) continue
                out += RemoteEntry(key + child.name.trimEnd('/'), child.length(), child.lastModified())
            }
        }
        out
    }

    override suspend fun read(name: String): ByteArray? = withContext(Dispatchers.IO) {
        val f = file(name)
        if (!f.exists()) return@withContext null
        f.inputStream.use { it.readBytes() }
    }

    override suspend fun write(name: String, bytes: ByteArray) = withContext(Dispatchers.IO) {
        ensureBase()
        val dir = name.substringBeforeLast('/', "")
        if (dir.isNotEmpty()) {
            val d = file("$dir/")
            if (!d.exists()) d.mkdirs()
        }
        val f = file(name)
        try {
            f.outputStream.use { it.write(bytes) }
        } catch (e: IOException) {
            throw IOException("SMB: upload failed for $name (${e.message})", e)
        }
    }

    override suspend fun delete(name: String): Boolean = withContext(Dispatchers.IO) {
        val f = file(name)
        if (!f.exists()) return@withContext true
        runCatching { f.delete() }.isSuccess
    }

    override suspend fun listBackups(): List<String> = withContext(Dispatchers.IO) {
        val dir = file("backups/")
        if (!dir.exists()) return@withContext emptyList()
        val children = dir.listFiles() ?: return@withContext emptyList()
        children.filter { !it.isDirectory }.map { "backups/" + it.name.trimEnd('/') }
    }
}
