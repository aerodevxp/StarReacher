package com.starreacher.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import com.starreacher.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.time.Duration

/** A published release that ships an APK asset. */
@Serializable
data class UpdateInfo(
    val version: String,
    val tag: String = "",
    val notes: String = "",
    val apkUrl: String = "",
    val apkName: String = "",
    val sizeBytes: Long = 0L,
)

@Serializable
private data class GhAsset(
    val name: String = "",
    val browser_download_url: String = "",
    val size: Long = 0L,
)

@Serializable
private data class GhRelease(
    val tag_name: String = "",
    val name: String = "",
    val body: String = "",
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val published_at: String = "",
    val assets: List<GhAsset> = emptyList(),
)

/**
 * Self-updater backed by GitHub releases on [REPO].
 *
 *  - [check] asks the GitHub API for published releases and returns the newest one whose version is
 *    higher than the running build (a stable release wins over a pre-release with the same number).
 *  - [download] pulls the `.apk` asset into the app cache, [install] hands it to the system package
 *    installer via a [FileProvider]; the user has to allow "install unknown apps" once.
 */
object Updater {
    const val REPO = "aerodevxp/StarReacher"
    private const val RELEASES_URL = "https://api.github.com/repos/$REPO/releases?per_page=10"
    private const val ATOM_URL = "https://github.com/$REPO/releases.atom"
    private const val UPDATE_DIR = "updates"

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val versionPattern = Regex("""v?(\d+(?:\.\d+){1,3}(?:-[0-9A-Za-z.]+)?)""")

    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(Duration.ofSeconds(15))
        .readTimeout(Duration.ofSeconds(120))
        .callTimeout(Duration.ofMinutes(3))
        .build()

    /** Pulls a dotted version out of a release name or tag ("v0.2.0-alpha" -> "0.2.0-alpha"). */
    fun extractVersion(vararg fields: String?): String? {
        for (field in fields) {
            val text = field ?: continue
            val match = versionPattern.find(text) ?: continue
            return match.groupValues[1]
        }
        return null
    }

    fun numericParts(version: String): List<Int> =
        version.trim().removePrefix("v").substringBefore('-').split('.')
            .mapNotNull { it.trim().toIntOrNull() }

    /** Compares dotted versions numerically; a pre-release is older than the same release. */
    fun compareVersions(a: String, b: String): Int {
        val pa = numericParts(a)
        val pb = numericParts(b)
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val x = pa.getOrElse(i) { 0 }
            val y = pb.getOrElse(i) { 0 }
            if (x != y) return x.compareTo(y)
        }
        val preA = a.contains('-')
        val preB = b.contains('-')
        if (preA != preB) return if (preA) -1 else 1
        return 0
    }

    fun isNewer(candidate: String, current: String): Boolean =
        compareVersions(candidate, current) > 0

    private fun toUpdateInfo(release: GhRelease): UpdateInfo? {
        if (release.draft) return null
        val version = extractVersion(release.name, release.tag_name) ?: return null
        val apk = release.assets.firstOrNull { it.name.endsWith(".apk", ignoreCase = true) } ?: return null
        if (apk.browser_download_url.isBlank()) return null
        return UpdateInfo(
            version = version,
            tag = release.tag_name,
            notes = release.body.trim(),
            apkUrl = apk.browser_download_url,
            apkName = apk.name,
            sizeBytes = apk.size,
        )
    }

    /** Pure JSON parser used by [check] and by tests: newest newer-than-current release, or null. */
    fun pickFromJson(payload: String, currentVersion: String): UpdateInfo? {
        val releases = runCatching {
            json.decodeFromString(ListSerializer(GhRelease.serializer()), payload)
        }.getOrNull() ?: return null
        return pickNewest(releases.mapNotNull { toUpdateInfo(it) }, currentVersion)
    }

    /**
     * Parses the releases Atom feed (`/releases.atom`). The unauthenticated REST API allows only
     * 60 requests an hour per IP and answers 403 once that is spent; the feed is not limited.
     *
     * The feed has no asset list, so the APK URL is built from the release tag and the name the
     * release workflow always uses (`starreacher-<version>.apk`).
     */
    fun pickFromAtom(xml: String, currentVersion: String): UpdateInfo? {
        val entries = Regex("<entry>(.*?)</entry>", RegexOption.DOT_MATCHES_ALL)
            .findAll(xml)
            .map { it.groupValues[1] }
            .toList()
        val infos = entries.mapNotNull { entry ->
            val tag = Regex("releases/tag/([A-Za-z0-9._-]+)").find(entry)?.groupValues?.get(1)
                ?: return@mapNotNull null
            val version = extractVersion(tag) ?: return@mapNotNull null
            val title = Regex("<title>(.*?)</title>", RegexOption.DOT_MATCHES_ALL)
                .find(entry)?.groupValues?.get(1).orEmpty()
            val content = Regex("<content[^>]*>(.*?)</content>", RegexOption.DOT_MATCHES_ALL)
                .find(entry)?.groupValues?.get(1).orEmpty()
            val apkName = "starreacher-$version.apk"
            UpdateInfo(
                version = version,
                tag = tag,
                notes = cleanHtml(content).ifBlank { cleanHtml(title) },
                apkUrl = "https://github.com/$REPO/releases/download/$tag/$apkName",
                apkName = apkName,
            )
        }
        return pickNewest(infos, currentVersion)
    }

    private fun pickNewest(infos: List<UpdateInfo>, currentVersion: String): UpdateInfo? {
        val newer = infos.filter { isNewer(it.version, currentVersion) }
        if (newer.isEmpty()) return null
        val stable = newer.filterNot { it.version.contains('-') }
        return (stable.ifEmpty { newer }).maxWithOrNull { x, y -> compareVersions(x.version, y.version) }
    }

    private fun cleanHtml(raw: String): String =
        raw.replace(Regex("(?s)<[^>]+>"), " ")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&amp;", "&")
            .replace(Regex("\\s+"), " ")
            .trim()

    suspend fun check(currentVersion: String = BuildConfig.VERSION_NAME): UpdateInfo? =
        withContext(Dispatchers.IO) {
            try {
                fetch(RELEASES_URL, "application/vnd.github+json", currentVersion) { body ->
                    pickFromJson(body, currentVersion)
                }
            } catch (apiError: IOException) {
                // 403 = unauthenticated rate limit. Fall back to the Atom feed, which is not
                // capped the same way; if that fails too, surface the original error.
                try {
                    fetch(ATOM_URL, "application/atom+xml", currentVersion) { body ->
                        pickFromAtom(body, currentVersion)
                    }
                } catch (feedError: Exception) {
                    throw apiError
                }
            }
        }

    private inline fun fetch(
        url: String,
        accept: String,
        currentVersion: String,
        handle: (String) -> UpdateInfo?,
    ): UpdateInfo? {
        val request = Request.Builder()
            .url(url)
            .header("Accept", accept)
            .header("User-Agent", "StarReacher/$currentVersion")
            .build()
        http.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val hint = if (response.code == 403 || response.code == 429) {
                    " (rate limited)"
                } else {
                    ""
                }
                throw IOException("GitHub returned ${response.code}$hint")
            }
            return handle(body)
        }
    }

    suspend fun download(context: Context, info: UpdateInfo): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, UPDATE_DIR).apply { mkdirs() }
        dir.listFiles()?.forEach { runCatching { it.delete() } }
        val target = File(dir, info.apkName.ifBlank { "starreacher-${info.version}.apk" })
        val request = Request.Builder()
            .url(info.apkUrl)
            .header("User-Agent", "StarReacher")
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Download failed (${response.code})")
            val body = response.body ?: throw IOException("Download failed: empty response")
            target.outputStream().use { out -> body.byteStream().copyTo(out) }
        }
        target
    }

    fun canInstall(context: Context): Boolean =
        runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)

    fun openInstallPermission(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    /** Hands [apk] to the system installer. Returns false when the permission is still missing. */
    fun install(context: Context, apk: File): Boolean {
        if (!apk.isFile || apk.length() <= 0L) return false
        if (!canInstall(context)) {
            openInstallPermission(context)
            return false
        }
        val uri = runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
        }.getOrNull() ?: return false
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching { context.startActivity(intent) }.isSuccess
    }
}
