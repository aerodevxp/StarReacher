package com.starreacher.app

import com.starreacher.app.data.MapTiles
import com.starreacher.app.data.TrackPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MapTilesTest {
    @Test
    fun worldXSpansTheFullWidthOfTheWorld() {
        val size = MapTiles.worldSize(3)
        assertEquals(0.0, MapTiles.worldX(-180.0, 3), 0.001)
        assertEquals(size, MapTiles.worldX(180.0, 3), 0.001)
        assertEquals(size / 2.0, MapTiles.worldX(0.0, 3), 0.001)
    }

    @Test
    fun worldYPutsTheEquatorInTheMiddleAndNorthAtTheTop() {
        val size = MapTiles.worldSize(4)
        assertEquals(size / 2.0, MapTiles.worldY(0.0, 4), 0.001)
        // Moving north means a smaller y.
        assertTrue(MapTiles.worldY(45.0, 4) < MapTiles.worldY(0.0, 4))
        // Beyond the Mercator limit the value is clamped, not infinite.
        assertTrue(MapTiles.worldY(90.0, 4).isFinite())
    }

    @Test
    fun fitZoomPicksAHigherZoomForASmallerRoute() {
        val tiny = listOf(
            TrackPoint(lat = 40.0000, lon = -74.0000, at = 1),
            TrackPoint(lat = 40.0005, lon = -74.0005, at = 2),
        )
        val wide = listOf(
            TrackPoint(lat = 40.0, lon = -74.0, at = 1),
            TrackPoint(lat = 41.0, lon = -73.0, at = 2),
        )
        val tinyZoom = MapTiles.fitZoom(tiny, 320f, 200f)
        val wideZoom = MapTiles.fitZoom(wide, 320f, 200f)
        assertTrue(tinyZoom > wideZoom)
        assertTrue(tinyZoom <= MapTiles.MAX_ZOOM)
        assertTrue(wideZoom >= MapTiles.MIN_ZOOM)
        assertEquals(MapTiles.MIN_ZOOM, MapTiles.fitZoom(emptyList(), 320f, 200f))
    }

    @Test
    fun fitZoomKeepsTheRouteInsideTheViewWithPadding() {
        val points = listOf(
            TrackPoint(lat = 40.10, lon = -74.10, at = 1),
            TrackPoint(lat = 40.20, lon = -74.00, at = 2),
        )
        val width = 300f
        val height = 180f
        val padding = 24f
        val zoom = MapTiles.fitZoom(points, width, height, padding)
        val spanX = MapTiles.worldX(points.maxOf { it.lon }, zoom) -
            MapTiles.worldX(points.minOf { it.lon }, zoom)
        val spanY = MapTiles.worldY(points.minOf { it.lat }, zoom) -
            MapTiles.worldY(points.maxOf { it.lat }, zoom)
        assertTrue(spanX <= width - 2 * padding + 0.001)
        assertTrue(spanY <= height - 2 * padding + 0.001)
    }

    @Test
    fun frameCentresTheRouteAndProjectsPointsInsideTheView() {
        val points = listOf(
            TrackPoint(lat = 40.00, lon = -74.00, at = 1),
            TrackPoint(lat = 40.05, lon = -73.95, at = 2),
        )
        val frame = MapTiles.frame(points, 320f, 200f)
        assertNotNull(frame)
        val f = frame!!
        val xs = points.map { f.screenX(it.lon) }
        val ys = points.map { f.screenY(it.lat) }
        assertTrue(xs.all { it >= -0.5f && it <= 320.5f })
        assertTrue(ys.all { it >= -0.5f && it <= 200.5f })
        // The midpoint of the route lands near the centre of the view.
        val midX = (xs.min() + xs.max()) / 2f
        val midY = (ys.min() + ys.max()) / 2f
        assertEquals(160f, midX, 1.0f)
        assertEquals(100f, midY, 1.0f)
    }

    @Test
    fun frameIsNullWithoutPointsOrASize() {
        assertNull(MapTiles.frame(emptyList(), 320f, 200f))
        assertNull(MapTiles.frame(listOf(TrackPoint(1.0, 2.0, 3)), 0f, 200f))
        assertNull(MapTiles.frame(listOf(TrackPoint(1.0, 2.0, 3)), 320f, 0f))
    }

    @Test
    fun tilesCoverTheViewAndStayInsideTheGrid() {
        val points = listOf(
            TrackPoint(lat = 40.00, lon = -74.00, at = 1),
            TrackPoint(lat = 40.05, lon = -73.95, at = 2),
        )
        val frame = MapTiles.frame(points, 320f, 200f)!!
        val tiles = MapTiles.tiles(frame, 320f, 200f)
        assertTrue(tiles.isNotEmpty())
        val maxIndex = (1 shl frame.zoom) - 1
        assertTrue(tiles.all { it.z == frame.zoom })
        assertTrue(tiles.all { it.x in 0..maxIndex && it.y in 0..maxIndex })
        assertEquals(tiles.size, tiles.map { it.key }.toSet().size)
        // The grid fully covers the viewport.
        val left = tiles.minOf { MapTiles.tileLeft(it, frame) }
        val top = tiles.minOf { MapTiles.tileTop(it, frame) }
        val right = tiles.maxOf { MapTiles.tileLeft(it, frame) + MapTiles.TILE_SIZE }
        val bottom = tiles.maxOf { MapTiles.tileTop(it, frame) + MapTiles.TILE_SIZE }
        assertTrue(left <= 0.5f)
        assertTrue(top <= 0.5f)
        assertTrue(right >= 320f - 0.5f)
        assertTrue(bottom >= 200f - 0.5f)
    }
}
