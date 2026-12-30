package com.starreacher.app.map

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.starreacher.app.data.MapTiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runInterruptible
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Fetches and caches OpenStreetMap raster tiles for the cardio route map.
 *
 * Tiles follow the OSM tile usage policy: a descriptive User-Agent, aggressive disk caching under
 * `cacheDir`, a hard cap on tiles per screen and parallel-but-bounded requests. Network failures
 * are swallowed — the map simply draws the route on the card background without a basemap.
 */
object MapTileSource {
    private const val TEMPLATE = "https://tile.openstreetmap.org/%d/%d/%d.png"
    private const val USER_AGENT = "StarReacher (Android)"

    /** Never request more than this many tiles for one view; a 256 px grid stays under it. */
    private const val MAX_TILES = 24

    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private fun cacheDir(context: Context): File =
        File(context.cacheDir, "osm-tiles").apply { runCatching { mkdirs() } }

    /**
     * Loads [tiles] and returns only the ones that decoded. The first [MAX_TILES] are used; more
     * than that means the zoom is too coarse to be worth drawing anyway.
     */
    suspend fun load(context: Context, tiles: List<MapTiles.Tile>): Map<MapTiles.Tile, ImageBitmap> =
        withContext(Dispatchers.IO) {
            coroutineScope {
                tiles.take(MAX_TILES)
                    .map { tile -> async { tile to runCatching { fetch(context, tile) }.getOrNull() } }
                    .awaitAll()
                    .mapNotNull { (tile, bitmap) -> bitmap?.let { tile to it } }
                    .toMap()
            }
        }

    private suspend fun fetch(context: Context, tile: MapTiles.Tile): ImageBitmap? {
        val file = File(cacheDir(context), "${tile.z}_${tile.x}_${tile.y}.png")
        val bytes = if (file.exists() && file.length() > 0L) {
            file.readBytes()
        } else {
            val request = Request.Builder()
                .url(String.format(java.util.Locale.US, TEMPLATE, tile.z, tile.x, tile.y))
                .header("User-Agent", USER_AGENT)
                .header("Accept", "image/png")
                .build()
            val downloaded = runInterruptible {
                http.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) null else response.body?.bytes()
                }
            } ?: return null
            runCatching { file.writeBytes(downloaded) }
            downloaded
        }
        if (bytes.isEmpty()) return null
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    }
}
