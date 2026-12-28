package com.starreacher.app.sync

import com.starreacher.app.data.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPFile
import org.apache.commons.net.ftp.FTPSClient
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.time.Duration

/** FTP/FTPS backup folder. All operations are serialized by the caller (sync runs on one thread). */
class FtpRemoteStorage(private val settings: AppSettings) : RemoteStorage {

    private val root: String = "/" + settings.remotePath.trim().trim('/')
    private val client: FTPClient = if (settings.useTls) FTPSClient() else FTPClient()
    private var connected = false

    private fun connect() {
        if (connected) return
        client.connectTimeout = 15_000
        client.defaultTimeout = 20_000
        client.dataTimeout = Duration.ofSeconds(20)
        client.connect(settings.host.trim(), settings.port)
        if (!client.login(settings.username.ifEmpty { "anonymous" }, settings.password)) {
            throw IOException("FTP login failed")
        }
        if (client is FTPSClient && settings.useTls) {
            client.execPBSZ(0)
            client.execPROT("P")
        }
        if (settings.passive) client.enterLocalPassiveMode() else client.enterLocalActiveMode()
        client.setFileType(FTP.BINARY_FILE_TYPE)
        client.soTimeout = 20_000
        connected = true
    }

    /** Creates the backup root (and sub folders) if needed, then changes into [sub]. */
    private fun enter(sub: String) {
        connect()
        client.changeWorkingDirectory("/")
        val parts = root.split('/').filter { it.isNotEmpty() } + listOfNotNull(sub.ifEmpty { null })
        for (part in parts) {
            if (!client.changeWorkingDirectory(part)) {
                client.makeDirectory(part)
                if (!client.changeWorkingDirectory(part)) {
                    throw IOException("FTP: cannot enter $part (${client.replyString.trim()})")
                }
            }
        }
    }

    override suspend fun list(): List<RemoteEntry> = withContext(Dispatchers.IO) {
        val out = mutableListOf<RemoteEntry>()
        enter("")
        out += entries("")
        for (sub in listOf("workouts", "history", "photos", "cardio", "checkups", "weighins", "foods", "diary", "deferrals")) {
            client.makeDirectory(sub)
            enter(sub)
            out += entries("$sub/")
        }
        out
    }

    private fun entries(prefix: String): List<RemoteEntry> {
        val files: Array<FTPFile> = client.listFiles() ?: return emptyList()
        return files.filter { it.isFile && it.name != "." && it.name != ".." }
            .map { RemoteEntry(prefix + it.name, it.size, it.timestamp?.timeInMillis ?: 0L) }
    }

    override suspend fun read(name: String): ByteArray? = withContext(Dispatchers.IO) {
        val (dir, file) = split(name)
        enter(dir)
        val buffer = ByteArrayOutputStream()
        val ok = client.retrieveFile(file, buffer)
        if (!ok) null else buffer.toByteArray()
    }

    override suspend fun write(name: String, bytes: ByteArray) = withContext(Dispatchers.IO) {
        val (dir, file) = split(name)
        enter(dir)
        val ok = client.storeFile(file, ByteArrayInputStream(bytes))
        if (!ok) throw IOException("FTP: upload failed for $name (${client.replyString.trim()})")
    }

    override suspend fun delete(name: String): Boolean = withContext(Dispatchers.IO) {
        val (dir, file) = split(name)
        enter(dir)
        client.deleteFile(file)
    }

    override suspend fun listBackups(): List<String> = withContext(Dispatchers.IO) {
        enter("backups")
        entries("backups/").map { it.name }
    }

    override fun close() {
        runCatching {
            if (connected) {
                client.logout()
                client.disconnect()
            }
        }
        connected = false
    }

    private fun split(name: String): Pair<String, String> {
        val idx = name.lastIndexOf('/')
        return if (idx < 0) "" to name else name.substring(0, idx) to name.substring(idx + 1)
    }
}
