package com.starreacher.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import kotlin.random.Random

private data class Star(
    val x: Float,
    val y: Float,
    val radiusDp: Float,
    val alpha: Float,
    val glow: Boolean,
)

/**
 * Night-sky backdrop behind every screen: a deep indigo wash with a deterministic field of stars
 * so the layout never flickers between recompositions.
 */
@Composable
fun StarryBackground(modifier: Modifier = Modifier) {
    val stars = remember {
        val rnd = Random(20260801)
        List(150) { i ->
            val bright = i % 17 == 0
            Star(
                x = rnd.nextFloat(),
                y = rnd.nextFloat(),
                radiusDp = if (bright) 1.9f else 0.5f + rnd.nextFloat() * 0.9f,
                alpha = if (bright) 0.9f else 0.25f + rnd.nextFloat() * 0.35f,
                glow = bright,
            )
        }
    }

    Canvas(modifier.fillMaxSize()) {
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color(0xFF101A33), Color(0xFF0A1020), Color(0xFF06090F)),
            ),
        )
        val w = size.width
        val h = size.height
        for (star in stars) {
            val center = Offset(star.x * w, star.y * h)
            val r = star.radiusDp * density
            if (star.glow) {
                drawCircle(Color(0xFFF2C879).copy(alpha = 0.14f), radius = r * 4.2f, center = center)
            }
            drawCircle(Color.White.copy(alpha = star.alpha), radius = r, center = center)
        }
    }
}
