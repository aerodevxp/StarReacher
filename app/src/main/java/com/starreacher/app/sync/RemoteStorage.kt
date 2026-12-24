package com.starreacher.app.sync

import com.starreacher.app.data.AppSettings
import java.security.MessageDigest

data class RemoteEntry(val name: String, val size: Long, val modified: Long)

/** A flat view of the backup folder on the server. Names are relative to the backup root. */
interface RemoteStorage : AutoCloseable {
    suspend fun list(): List<RemoteEntry>
    suspend fun read(name: String): ByteArray?
    suspend fun write(name: String, bytes: ByteArray)
    override fun close() {}
}

fun sha256(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

fun remoteFor(settings: AppSettings): RemoteStorage =
    if (settings.isSmb) SmbRemoteStorage(settings) else FtpRemoteStorage(settings)
