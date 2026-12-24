package com.starreacher.app.ui

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import kotlin.math.abs
import kotlin.random.Random

private data class Star(
    val x: Float,
    val y: Float,
    val radiusDp: Float,
    val alpha: Float,
    val glow: Boolean,
    val depth: Float,
)

private fun wrap(value: Float, max: Float): Float {
    if (max <= 0f) return 0f
    val remainder = value % max
    return if (remainder < 0f) remainder + max else remainder
}

/**
 * Night-sky backdrop behind every screen: a deep indigo wash with a deterministic field of stars
 * so the layout never flickers between recompositions. Tilting the phone shifts nearer stars
 * further than distant ones (accelerometer parallax); without a sensor it stays static.
 */
@Composable
fun StarryBackground(modifier: Modifier = Modifier) {
    val stars = remember {
        val rnd = Random(20260801)
        List(150) { i ->
            val bright = i % 17 == 0
            val radius = if (bright) 1.9f else 0.5f + rnd.nextFloat() * 0.9f
            Star(
                x = rnd.nextFloat(),
                y = rnd.nextFloat(),
                radiusDp = radius,
                alpha = if (bright) 0.9f else 0.25f + rnd.nextFloat() * 0.35f,
                glow = bright,
                depth = (radius / 2.2f).coerceIn(0.35f, 1f),
            )
        }
    }

    val context = LocalContext.current
    var tilt by remember { mutableStateOf(Offset.Zero) }

    DisposableEffect(context) {
        val sm = context.getSystemService(SensorManager::class.java)
        val sensor = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val smoothed = floatArrayOf(0f, 0f)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val tx = (-event.values[0] / 9.81f).coerceIn(-1f, 1f)
                val ty = (event.values[1] / 9.81f).coerceIn(-1f, 1f)
                smoothed[0] += (tx - smoothed[0]) * 0.12f
                smoothed[1] += (ty - smoothed[1]) * 0.12f
                val next = Offset(smoothed[0], smoothed[1])
                if (abs(next.x - tilt.x) > 0.002f || abs(next.y - tilt.y) > 0.002f) {
                    tilt = next
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        if (sm != null && sensor != null) {
            sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
        }
        onDispose { sm?.unregisterListener(listener) }
    }

    Canvas(modifier.fillMaxSize()) {
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color(0xFF101A33), Color(0xFF0A1020), Color(0xFF06090F)),
            ),
        )
        val w = size.width
        val h = size.height
        val tiltNow = tilt
        val maxShift = 26f * density
        for (star in stars) {
            val shift = maxShift * star.depth
            val center = Offset(
                wrap(star.x * w + tiltNow.x * shift, w),
                wrap(star.y * h + tiltNow.y * shift, h),
            )
            val r = star.radiusDp * density
            if (star.glow) {
                drawCircle(Color(0xFFF2C879).copy(alpha = 0.14f), radius = r * 4.2f, center = center)
            }
            drawCircle(Color.White.copy(alpha = star.alpha), radius = r, center = center)
        }
    }
}
