package com.starreacher.app.sync

import com.starreacher.app.data.AppSettings
import java.security.MessageDigest

data class RemoteEntry(val name: String, val size: Long, val modified: Long)

/** A flat view of the backup folder on the server. Names are relative to the backup root. */
interface RemoteStorage : AutoCloseable {
    suspend fun list(): List<RemoteEntry>
    suspend fun read(name: String): ByteArray?
    suspend fun write(name: String, bytes: ByteArray)

    /** Removes a file. Returns false when the remote does not support deletion. */
    suspend fun delete(name: String): Boolean = false

    /** Full names of the files in the flat `backups/` folder. */
    suspend fun listBackups(): List<String> = emptyList()

    override fun close() {}
}

fun sha256(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

fun remoteFor(settings: AppSettings): RemoteStorage =
    if (settings.isSmb) SmbRemoteStorage(settings) else FtpRemoteStorage(settings)
