package com.starreacher.app.data

import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.tan

/**
 * Pure Web-Mercator maths for the cardio route map (OSM "slippy map" tiles, 256 px squares).
 * Kept free of Android types so the framing and tile picking can be unit-tested: [frame] picks
 * the highest zoom at which the whole route fits the view, and [tiles] lists the z/x/y tiles
 * needed to cover it.
 */
object MapTiles {
    const val TILE_SIZE = 256
    const val MIN_ZOOM = 2
    const val MAX_ZOOM = 18

    /** Latitude clamp used by Web Mercator; beyond it the projection blows up. */
    private const val MAX_LAT = 85.05112878

    data class Tile(val z: Int, val x: Int, val y: Int) {
        val key: String get() = "$z/$x/$y"
    }

    /**
     * Where the view sits in world-pixel space at [zoom]: a point's screen position is its world
     * pixel minus [originX] / [originY].
     */
    data class Frame(val zoom: Int, val originX: Double, val originY: Double) {
        fun screenX(lonDeg: Double): Float = (worldX(lonDeg, zoom) - originX).toFloat()
        fun screenY(latDeg: Double): Float = (worldY(latDeg, zoom) - originY).toFloat()
    }

    fun worldSize(zoom: Int): Double = TILE_SIZE.toDouble() * (1 shl zoom)

    fun worldX(lonDeg: Double, zoom: Int): Double =
        (lonDeg.coerceIn(-180.0, 180.0) + 180.0) / 360.0 * worldSize(zoom)

    fun worldY(latDeg: Double, zoom: Int): Double {
        val lat = latDeg.coerceIn(-MAX_LAT, MAX_LAT)
        val rad = Math.toRadians(lat)
        val merc = ln(tan(rad) + 1.0 / cos(rad))
        return (1.0 - merc / Math.PI) / 2.0 * worldSize(zoom)
    }

    /**
     * Highest zoom whose route bounds fit inside [widthPx] x [heightPx] with [paddingPx] clear on
     * each side. Single-point routes fit at [MAX_ZOOM]; empty input falls back to [MIN_ZOOM].
     */
    fun fitZoom(points: List<TrackPoint>, widthPx: Float, heightPx: Float, paddingPx: Float = 24f): Int {
        if (points.isEmpty()) return MIN_ZOOM
        val availW = max(1.0, widthPx - 2.0 * paddingPx)
        val availH = max(1.0, heightPx - 2.0 * paddingPx)
        val minLat = points.minOf { it.lat }
        val maxLat = points.maxOf { it.lat }
        val minLon = points.minOf { it.lon }
        val maxLon = points.maxOf { it.lon }
        for (z in MAX_ZOOM downTo MIN_ZOOM) {
            val w = worldX(maxLon, z) - worldX(minLon, z)
            // worldY grows southward, so the northern edge has the smaller y.
            val h = worldY(minLat, z) - worldY(maxLat, z)
            if (w <= availW && h <= availH) return z
        }
        return MIN_ZOOM
    }

    /** Frame that centres the route in a [widthPx] x [heightPx] view. Null without points. */
    fun frame(
        points: List<TrackPoint>,
        widthPx: Float,
        heightPx: Float,
        paddingPx: Float = 24f,
    ): Frame? {
        if (points.isEmpty() || widthPx <= 0f || heightPx <= 0f) return null
        val zoom = fitZoom(points, widthPx, heightPx, paddingPx)
        val minLat = points.minOf { it.lat }
        val maxLat = points.maxOf { it.lat }
        val minLon = points.minOf { it.lon }
        val maxLon = points.maxOf { it.lon }
        val cx = (worldX(minLon, zoom) + worldX(maxLon, zoom)) / 2.0
        val cy = (worldY(minLat, zoom) + worldY(maxLat, zoom)) / 2.0
        return Frame(zoom = zoom, originX = cx - widthPx / 2.0, originY = cy - heightPx / 2.0)
    }

    /** Tiles covering the view, clamped to the tile grid at the frame's zoom. */
    fun tiles(frame: Frame, widthPx: Float, heightPx: Float): List<Tile> {
        val size = TILE_SIZE.toDouble()
        val maxIndex = (1 shl frame.zoom) - 1
        val x0 = floor(frame.originX / size).toInt().coerceIn(0, maxIndex)
        val x1 = floor((frame.originX + widthPx) / size).toInt().coerceIn(0, maxIndex)
        val y0 = floor(frame.originY / size).toInt().coerceIn(0, maxIndex)
        val y1 = floor((frame.originY + heightPx) / size).toInt().coerceIn(0, maxIndex)
        val out = ArrayList<Tile>()
        for (y in y0..y1) {
            for (x in x0..x1) out += Tile(frame.zoom, x, y)
        }
        return out
    }

    /** Screen x of the tile's left edge. */
    fun tileLeft(tile: Tile, frame: Frame): Float = (tile.x * TILE_SIZE - frame.originX).toFloat()

    /** Screen y of the tile's top edge. */
    fun tileTop(tile: Tile, frame: Frame): Float = (tile.y * TILE_SIZE - frame.originY).toFloat()
}
