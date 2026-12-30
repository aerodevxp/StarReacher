package com.starreacher.app.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.Image
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.starreacher.app.data.CheckupCadence
import com.starreacher.app.data.ActiveCardio
import com.starreacher.app.data.CardioCalc
import com.starreacher.app.data.CardioEntry
import com.starreacher.app.data.Checkup
import com.starreacher.app.data.HealthCalc
import com.starreacher.app.data.MapTiles
import com.starreacher.app.data.PhotoProcessing
import com.starreacher.app.data.ProgressPhoto
import com.starreacher.app.map.MapTileSource
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.StrokeJoin
import com.starreacher.app.data.TrackPoint

private val CARDIO_KINDS = listOf("Run", "Walk", "Cycle", "Hike")
private const val PHOTO_MATCH_WINDOW_MS = 7L * 24 * 60 * 60 * 1000

// ---- cardio ----------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CardioScreen(vm: StarReacherViewModel, snackbar: SnackbarHostState) {
    val cardio by vm.cardio.collectAsState()
    val active by vm.activeCardio.collectAsState()
    val clock by vm.clock.collectAsState()
    val settings by vm.settings.collectAsState()
    val checkups by vm.checkups.collectAsState()
    val weighIns by vm.weighIns.collectAsState()
    var showAdd by remember { mutableStateOf(false) }
    val baseline = remember(settings, checkups, weighIns) {
        HealthCalc.resolve(settings.profile, checkups, weighIns)
    }

    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = { StarBottomBar(vm, Screen.Cardio) },
        topBar = {
            StarTopBar(
                title = { Text("Cardio") },
                actions = {
                    IconButton(onClick = { showAdd = true }) {
                        Icon(Icons.Default.Add, contentDescription = "Add run manually")
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "active") {
                val running = active
                if (running != null) {
                    ActiveCardioCard(vm, running, clock, baseline.weightKg, baseline.heightCm, baseline.weightFrom)
                } else {
                    StartCardioCard(vm)
                }
            }

            if (cardio.isNotEmpty()) {
                item(key = "week") {
                    val (km, kcal) = remember(cardio) {
                        CardioCalc.weekTotals(cardio, System.currentTimeMillis())
                    }
                    if (km > 0.0) {
                        StarCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp)) {
                                Text(
                                    "This week",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    String.format(Locale.US, "%.2f km", km) +
                                        if (kcal > 0.0) String.format(Locale.US, " · %.0f kcal", kcal) else "",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
                item(key = "head") {
                    Text(
                        "Recent runs",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                items(cardio, key = { it.id }) { entry ->
                    CardioRow(
                        entry,
                        onDelete = { vm.deleteCardio(entry.id) },
                        onExportGpx = { vm.exportGpx(entry) },
                    )
                }
            } else if (active == null) {
                item(key = "empty") {
                    Text(
                        "No runs logged yet. Start the timer, or add one you timed elsewhere.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    if (showAdd) {
        ManualCardioDialog(
            onDismiss = { showAdd = false },
            onAdd = { kind, minutes, km, note ->
                showAdd = false
                vm.addCardio(kind, minutes, km, note)
            },
        )
    }
}

@Composable
private fun StartCardioCard(vm: StarReacherViewModel) {
    val context = LocalContext.current
    var kind by remember { mutableStateOf("Run") }
    var autoTrack by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        vm.startCardio(kind, autoTrack = granted)
    }
    StarCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(
                "Going out?",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "Start the timer and type the distance when you get back — or let GPS measure it. Calories are estimated from the distance, your time and your weight.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CARDIO_KINDS.forEach { k ->
                    FilterChip(
                        selected = kind == k,
                        onClick = { kind = k },
                        label = { Text(k) },
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = autoTrack, onCheckedChange = { autoTrack = it })
                Text("Auto-track distance (GPS)", style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = {
                    val fine = ContextCompat.checkSelfPermission(
                        context, Manifest.permission.ACCESS_FINE_LOCATION,
                    ) == PackageManager.PERMISSION_GRANTED
                    val coarse = ContextCompat.checkSelfPermission(
                        context, Manifest.permission.ACCESS_COARSE_LOCATION,
                    ) == PackageManager.PERMISSION_GRANTED
                    if (autoTrack && !fine && !coarse) {
                        permissionLauncher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION,
                            ),
                        )
                    } else {
                        vm.startCardio(kind, autoTrack)
                    }
                },
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text("Start $kind timer") }
        }
    }
}

@Composable
private fun ActiveCardioCard(
    vm: StarReacherViewModel,
    active: ActiveCardio,
    clock: Long,
    weightKg: Double?,
    heightCm: Double?,
    weightFrom: String,
) {
    val context = LocalContext.current
    val gpsPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) vm.updateCardioAutoTrack(true)
    }
    val elapsed = active.elapsedMs(clock)
    var distanceText by remember(active.startedAt) {
        mutableStateOf(if (active.distanceKm > 0.0) active.distanceKm.toString() else "")
    }
    // While GPS is measuring, mirror the accumulated distance into the field.
    LaunchedEffect(active.autoTrack, active.distanceKm) {
        if (active.autoTrack) {
            distanceText = if (active.distanceKm > 0.0) {
                String.format(Locale.US, "%.2f", active.distanceKm)
            } else ""
        }
    }
    val kcal = CardioCalc.estimateKcal(weightKg, elapsed, active.distanceKm, active.kind, heightCm)
    val pace = CardioCalc.formatPace(elapsed, active.distanceKm)
    val speed = CardioCalc.speedKmh(elapsed, active.distanceKm)

    StarCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(
                if (active.isPaused) "${active.kind} · paused" else active.kind,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                formatCardioClock(elapsed),
                fontSize = 56.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CARDIO_KINDS.forEach { k ->
                    FilterChip(
                        selected = active.kind == k,
                        onClick = { vm.updateCardioKind(k) },
                        label = { Text(k) },
                    )
                }
            }
            Spacer(Modifier.height(10.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = active.autoTrack,
                    onCheckedChange = { enabled ->
                        if (!enabled) {
                            vm.updateCardioAutoTrack(false)
                        } else {
                            val fine = ContextCompat.checkSelfPermission(
                                context, Manifest.permission.ACCESS_FINE_LOCATION,
                            ) == PackageManager.PERMISSION_GRANTED
                            val coarse = ContextCompat.checkSelfPermission(
                                context, Manifest.permission.ACCESS_COARSE_LOCATION,
                            ) == PackageManager.PERMISSION_GRANTED
                            if (fine || coarse) {
                                vm.updateCardioAutoTrack(true)
                            } else {
                                gpsPermissionLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION,
                                    ),
                                )
                            }
                        }
                    },
                )
                Text("Auto-track distance (GPS)", style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(4.dp))
            OutlinedTextField(
                value = distanceText,
                onValueChange = { text ->
                    if (!active.autoTrack) {
                        distanceText = text
                        vm.updateCardioDistance(CardioCalc.parseKm(text) ?: 0.0)
                    }
                },
                readOnly = active.autoTrack,
                label = { Text(if (active.autoTrack) "Distance (km) · GPS" else "Distance (km)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            if (active.route.size >= 2) {
                Spacer(Modifier.height(8.dp))
                RouteMap(
                    route = active.route,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                )
            }
            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                EstimateCell("Pace", pace ?: "—")
                EstimateCell("Speed", speed?.let { String.format(Locale.US, "%.1f km/h", it) } ?: "—")
                EstimateCell("Est. kcal", kcal?.roundToInt()?.toString() ?: "—")
            }
            Spacer(Modifier.height(6.dp))
            Text(
                when {
                    weightKg == null ->
                        "Calories need a body weight — add one in Settings or in a check-up."
                    weightFrom.isNotBlank() ->
                        "Calories use your weight from $weightFrom (${String.format(Locale.US, "%.1f lbs", weightKg * HealthCalc.LB_PER_KG)})."
                    else -> ""
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { if (active.isPaused) vm.resumeCardio() else vm.pauseCardio() },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(if (active.isPaused) "Resume" else "Pause")
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.finishCardio() }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Check, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Finish")
                }
                OutlinedButton(onClick = { vm.discardCardio() }, modifier = Modifier.weight(1f)) {
                    Text("Discard")
                }
            }
        }
    }
}

@Composable
private fun EstimateCell(label: String, value: String) {
    Column {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    }
}

/**
 * Route map: OpenStreetMap tiles behind the recorded GPS track, framed so the whole route fits.
 * Tiles are fetched and cached by [MapTileSource]; while they load, or when the device is offline,
 * the route still draws on a neutral card so the shape is never lost. The map is dimmed slightly
 * so the gold track keeps its contrast against bright map imagery.
 */
@Composable
private fun RouteMap(route: List<TrackPoint>, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val density = LocalDensity.current
    // World pixels are treated as dp so the map looks the same size at any screen density.
    val scale = density.density
    var boxPx by remember { mutableStateOf(IntSize.Zero) }

    val frame = remember(route, boxPx, scale) {
        if (boxPx.width <= 0 || boxPx.height <= 0) {
            null
        } else {
            MapTiles.frame(
                points = route,
                widthPx = boxPx.width / scale,
                heightPx = boxPx.height / scale,
                paddingPx = 18f,
            )
        }
    }
    val tiles = remember(frame, boxPx, scale) {
        if (frame == null) {
            emptyList()
        } else {
            MapTiles.tiles(frame, boxPx.width / scale, boxPx.height / scale)
        }
    }
    var bitmaps by remember { mutableStateOf<Map<MapTiles.Tile, ImageBitmap>>(emptyMap()) }
    LaunchedEffect(tiles) {
        bitmaps = if (tiles.isEmpty()) emptyMap() else MapTileSource.load(context, tiles)
    }

    val routeColor = MaterialTheme.colorScheme.primary
    val markerColor = MaterialTheme.colorScheme.surface
    val scrim = Color(0xFF0A1122).copy(alpha = 0.30f)
    val fallback = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)

    Canvas(modifier.onSizeChanged { boxPx = it }) {
        if (route.size < 2) return@Canvas
        drawRect(fallback)
        val f = frame ?: return@Canvas
        val tileSide = (MapTiles.TILE_SIZE * scale).toInt()
        for ((tile, bitmap) in bitmaps) {
            drawImage(
                image = bitmap,
                dstOffset = IntOffset(
                    (MapTiles.tileLeft(tile, f) * scale).roundToInt(),
                    (MapTiles.tileTop(tile, f) * scale).roundToInt(),
                ),
                dstSize = IntSize(tileSide, tileSide),
            )
        }
        if (bitmaps.isNotEmpty()) drawRect(scrim)

        fun px(p: TrackPoint) = Offset(
            f.screenX(p.lon) * scale,
            f.screenY(p.lat) * scale,
        )
        val path = Path()
        route.forEachIndexed { i, p ->
            val o = px(p)
            if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
        }
        // Dark halo under the track so it reads over light map tiles.
        drawPath(
            path,
            color = Color.Black.copy(alpha = 0.55f),
            style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        drawPath(
            path,
            color = routeColor,
            style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        // Start and finish dots so loops and out-and-backs read correctly.
        drawCircle(color = routeColor, radius = 5.dp.toPx(), center = px(route.first()))
        drawCircle(color = markerColor, radius = 2.5.dp.toPx(), center = px(route.first()))
        drawCircle(color = routeColor, radius = 6.dp.toPx(), center = px(route.last()))
        drawCircle(color = markerColor, radius = 2.5.dp.toPx(), center = px(route.last()))
    }
}

@Composable
private fun CardioRow(entry: CardioEntry, onDelete: () -> Unit, onExportGpx: (() -> Unit)? = null) {
    val pace = CardioCalc.formatPace(entry.durationMs, entry.distanceKm)
    StarCard(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "${entry.kind} · ${formatCardioClock(entry.durationMs)}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                val bits = buildList {
                    add(CardioCalc.formatKm(entry.distanceKm))
                    if (pace != null) add(pace)
                    if (entry.calories > 0) add("${entry.calories.roundToInt()} kcal")
                }.joinToString(" · ")
                Text(
                    bits,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    formatCheckupDate(entry.startedAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (entry.note.isNotBlank()) {
                    Text(
                        entry.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (entry.route.size >= 2) {
                    Spacer(Modifier.height(8.dp))
                    RouteMap(
                        route = entry.route,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(110.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                    )
                }
            }
            Row {
                if (entry.route.size >= 2 && onExportGpx != null) {
                    IconButton(onClick = onExportGpx) {
                        Icon(Icons.Default.Share, contentDescription = "Share GPX route")
                    }
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete run")
                }
            }
        }
    }
}

@Composable
private fun ManualCardioDialog(
    onDismiss: () -> Unit,
    onAdd: (String, Int, Double, String) -> Unit,
) {
    var kind by remember { mutableStateOf("Run") }
    var minutes by remember { mutableStateOf("") }
    var distance by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    val minutesValue = minutes.toIntOrNull()
    val km = CardioCalc.parseKm(distance)
    val ready = minutesValue != null && minutesValue > 0 && km != null && km > 0.0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add a run") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CARDIO_KINDS.forEach { k ->
                        FilterChip(
                            selected = kind == k,
                            onClick = { kind = k },
                            label = { Text(k) },
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = minutes,
                    onValueChange = { minutes = it.filter { c -> c.isDigit() }.take(4) },
                    label = { Text("Duration (minutes)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = distance,
                    onValueChange = { distance = it },
                    label = { Text("Distance (km)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Note (optional)") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "Calories are estimated from the distance, your time and your body weight.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = ready,
                onClick = { onAdd(kind, minutesValue ?: 0, km ?: 0.0, note.trim()) },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// ---- check-ups -------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CheckupsScreen(vm: StarReacherViewModel, snackbar: SnackbarHostState) {
    val checkups by vm.checkups.collectAsState()
    val deferrals by vm.deferrals.collectAsState()
    val photos by vm.photos.collectAsState()
    val settings by vm.settings.collectAsState()
    val todayKey = CheckupCadence.dayKey(remember { System.currentTimeMillis() })
    var editing by remember { mutableStateOf<Checkup?>(null) }
    var showNew by remember { mutableStateOf(false) }
    var metric by remember { mutableStateOf(HealthCalc.METRIC_WEIGHT) }

    val context = LocalContext.current
    var pendingPhotoUri by remember { mutableStateOf<Uri?>(null) }
    var cameraTarget by remember { mutableStateOf<Uri?>(null) }
    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture(),
    ) { ok -> if (ok) pendingPhotoUri = cameraTarget }
    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri -> if (uri != null) pendingPhotoUri = uri }
    fun launchCamera() {
        val dir = File(context.cacheDir, "camera").apply { mkdirs() }
        val file = File(dir, "checkup-${System.currentTimeMillis()}.jpg")
        val uri = runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.updates", file)
        }.getOrNull() ?: return
        cameraTarget = uri
        cameraLauncher.launch(uri)
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            StarTopBar(
                title = { Text("Check-ups") },
                navigationIcon = {
                    IconButton(onClick = { vm.closeCheckups() }) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { pendingPhotoUri = null; showNew = true }) {
                        Icon(Icons.Default.Add, contentDescription = "New check-up")
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "graph") {
                CheckupGraphCard(
                    checkups = checkups,
                    photos = photos,
                    photoFile = { vm.photoFile(it) },
                    metric = metric,
                    onMetric = { metric = it },
                )
            }

            item(key = "defer") {
                val todayReason = deferrals.firstOrNull { it.dayKey == todayKey }
                val pastReasons = deferrals
                    .filter { it.dayKey != todayKey }
                    .sortedByDescending { it.at }
                    .take(3)
                Column(modifier = Modifier.fillMaxWidth()) {
                    if (todayReason != null) {
                        Text(
                            "Skipped today: ${todayReason.summary}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        OutlinedButton(
                            onClick = { vm.promptCheckupReason() },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Skip today's check-up…") }
                    }
                    if (pastReasons.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Recent reasons",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        for (d in pastReasons) {
                            Text(
                                "${d.dayKey} — ${d.summary}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            if (checkups.isEmpty()) {
                item(key = "empty") {
                    Text(
                        "No check-ups yet. Log your weight, height and measurements every few weeks — they feed the calorie estimates and the graph above.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(checkups.sortedByDescending { it.createdAt }, key = { it.id }) { checkup ->
                    CheckupRow(
                        checkup = checkup,
                        photos = photos,
                        photoFile = { vm.photoFile(it) },
                        onEdit = { pendingPhotoUri = null; editing = checkup },
                        onDelete = { vm.deleteCheckup(checkup.id) },
                    )
                }
            }
        }
    }

    if (showNew) {
        val preview = remember(pendingPhotoUri) { uriBitmap(context, pendingPhotoUri) }
        CheckupDialog(
            existing = null,
            prefillWeight = settings.profile.bodyWeight,
            prefillHeight = settings.profile.height,
            photoBitmap = preview,
            onTakePhoto = { launchCamera() },
            onPickPhoto = { galleryLauncher.launch("image/*") },
            onDismiss = { showNew = false; pendingPhotoUri = null },
            onSave = { checkup ->
                showNew = false
                vm.saveCheckup(checkup, pendingPhotoUri)
                pendingPhotoUri = null
            },
        )
    }

    val e = editing
    if (e != null) {
        val existingPhoto = remember(e.id, e.photoId, photos) {
            photos.firstOrNull { (e.photoId.isNotBlank() && it.id == e.photoId) || it.checkupId == e.id }
        }
        val preview = remember(pendingPhotoUri, existingPhoto) {
            when {
                pendingPhotoUri != null -> uriBitmap(context, pendingPhotoUri)
                existingPhoto != null -> PhotoProcessing.previewBitmap(vm.photoFile(existingPhoto), 320)
                else -> null
            }
        }
        CheckupDialog(
            existing = e,
            prefillWeight = e.weight,
            prefillHeight = e.height,
            photoBitmap = preview,
            onTakePhoto = { launchCamera() },
            onPickPhoto = { galleryLauncher.launch("image/*") },
            onDismiss = { editing = null; pendingPhotoUri = null },
            onSave = { checkup ->
                editing = null
                vm.saveCheckup(checkup, pendingPhotoUri)
                pendingPhotoUri = null
            },
        )
    }
}

@Composable
private fun CheckupGraphCard(
    checkups: List<Checkup>,
    photos: List<ProgressPhoto>,
    photoFile: (ProgressPhoto) -> File,
    metric: String,
    onMetric: (String) -> Unit,
) {
    val samples = remember(checkups, metric) {
        checkups.mapNotNull { c -> c.metric(metric)?.let { v -> c to v } }
            .sortedBy { it.first.createdAt }
    }
    val points = samples.map { it.first.createdAt to it.second }
    val matchedPhotos = remember(samples, photos) {
        samples.map { (c, _) ->
            photos.firstOrNull { (c.photoId.isNotBlank() && it.id == c.photoId) || it.checkupId == c.id }
                ?: photos.minByOrNull { abs(it.createdAt - c.createdAt) }
                    ?.takeIf { abs(it.createdAt - c.createdAt) <= PHOTO_MATCH_WINDOW_MS }
        }
    }
    val bitmaps = remember(matchedPhotos) {
        matchedPhotos.map { p -> p?.let { PhotoProcessing.previewBitmap(photoFile(it), 96)?.asImageBitmap() } }
    }
    val unit = HealthCalc.unitOf(metric)

    StarCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Text(
                "Progress",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HealthCalc.METRICS.forEach { m ->
                    FilterChip(
                        selected = metric == m,
                        onClick = { onMetric(m) },
                        label = { Text(m) },
                    )
                }
            }
            Spacer(Modifier.height(8.dp))

            if (points.isEmpty()) {
                Text(
                    "Nothing logged for $metric yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@Column
            }

            val primary = MaterialTheme.colorScheme.primary
            val axisColor = MaterialTheme.colorScheme.onSurfaceVariant
            val gridColor = MaterialTheme.colorScheme.surfaceVariant
            val measurer = rememberTextMeasurer()
            val axisStyle = TextStyle(fontSize = 10.sp, color = axisColor)
            val fmt = { v: Double ->
                val number = if (v == v.toLong().toDouble()) v.toLong().toString()
                else String.format(Locale.US, "%.1f", v)
                "$number $unit"
            }
            Canvas(Modifier.fillMaxWidth().height(200.dp)) {
                val leftPad = 56.dp.toPx()
                val rightPad = 18.dp.toPx()
                val topPad = 14.dp.toPx()
                val bottomPad = 26.dp.toPx()
                val plotLeft = leftPad
                val plotRight = (size.width - rightPad).coerceAtLeast(plotLeft + 1f)
                val plotTop = topPad
                val plotBottom = (size.height - bottomPad).coerceAtLeast(plotTop + 1f)
                val usableW = plotRight - plotLeft
                val usableH = plotBottom - plotTop
                val vMin = points.minOf { it.second }
                val vMax = points.maxOf { it.second }
                val flat = vMax - vMin <= 0.0001
                val range = if (flat) 1.0 else vMax - vMin
                val t0 = points.first().first
                val t1 = points.last().first
                val tSpan = (t1 - t0).takeIf { it > 0L } ?: 1L
                // Data band: 10% headroom top and bottom so dots and photos do not clip.
                val bandTop = plotTop + usableH * 0.1f
                val bandH = usableH * 0.8f

                // Axes and faint rules at the high/low values.
                drawLine(
                    color = axisColor.copy(alpha = 0.5f),
                    start = Offset(plotLeft, plotTop),
                    end = Offset(plotLeft, plotBottom),
                    strokeWidth = 1.5f,
                )
                drawLine(
                    color = axisColor.copy(alpha = 0.5f),
                    start = Offset(plotLeft, plotBottom),
                    end = Offset(plotRight, plotBottom),
                    strokeWidth = 1.5f,
                )
                drawLine(
                    color = gridColor,
                    start = Offset(plotLeft, bandTop),
                    end = Offset(plotRight, bandTop),
                    strokeWidth = 1f,
                )
                drawLine(
                    color = gridColor,
                    start = Offset(plotLeft, bandTop + bandH),
                    end = Offset(plotRight, bandTop + bandH),
                    strokeWidth = 1f,
                )

                // Value ticks on the left: the high and low of what is plotted.
                val highLayout = measurer.measure(fmt(vMax), axisStyle)
                val lowLayout = measurer.measure(fmt(vMin), axisStyle)
                drawText(
                    highLayout,
                    topLeft = Offset(
                        plotLeft - highLayout.size.width - 6.dp.toPx(),
                        bandTop - highLayout.size.height / 2f,
                    ),
                )
                drawText(
                    lowLayout,
                    topLeft = Offset(
                        plotLeft - lowLayout.size.width - 6.dp.toPx(),
                        bandTop + bandH - lowLayout.size.height / 2f,
                    ),
                )

                // Date ticks under the baseline: first and last (or the single point).
                val withYear = yearOf(t0) != yearOf(t1)
                val labelY = plotBottom + 5.dp.toPx()
                if (t0 == t1) {
                    val only = measurer.measure(formatAxisDate(t0, withYear), axisStyle)
                    drawText(
                        only,
                        topLeft = Offset((plotLeft + plotRight) / 2f - only.size.width / 2f, labelY),
                    )
                } else {
                    val first = measurer.measure(formatAxisDate(t0, withYear), axisStyle)
                    val last = measurer.measure(formatAxisDate(t1, withYear), axisStyle)
                    drawText(first, topLeft = Offset(plotLeft, labelY))
                    drawText(last, topLeft = Offset(plotRight - last.size.width, labelY))
                }

                val coords = points.mapIndexed { _, (t, v) ->
                    val xFrac = if (t1 > t0) (t - t0).toFloat() / tSpan.toFloat() else 0.5f
                    val yFrac = if (flat) 0.5f else ((v - vMin) / range).toFloat()
                    Offset(plotLeft + usableW * xFrac, bandTop + bandH * (1f - yFrac))
                }

                if (coords.size > 1) {
                    val path = Path().apply {
                        moveTo(coords.first().x, coords.first().y)
                        for (i in 1 until coords.size) lineTo(coords[i].x, coords[i].y)
                    }
                    drawPath(
                        path,
                        color = primary,
                        style = Stroke(width = 2.5f * density, cap = StrokeCap.Round),
                    )
                }

                val r = 5.dp.toPx()
                coords.forEachIndexed { i, c ->
                    val bmp = bitmaps.getOrNull(i)
                    if (bmp != null) {
                        val imgR = 15.dp.toPx()
                        val oval = Path().apply { addOval(Rect(c, imgR)) }
                        clipPath(oval) {
                            drawImage(
                                image = bmp,
                                srcOffset = IntOffset.Zero,
                                srcSize = IntSize(bmp.width, bmp.height),
                                dstOffset = IntOffset((c.x - imgR).roundToInt(), (c.y - imgR).roundToInt()),
                                dstSize = IntSize((imgR * 2).roundToInt(), (imgR * 2).roundToInt()),
                            )
                        }
                        drawCircle(color = primary, radius = imgR, center = c, style = Stroke(width = 2f * density))
                    } else {
                        drawCircle(color = primary, radius = r, center = c)
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
            val low = points.minOf { it.second }
            val high = points.maxOf { it.second }
            Text(
                "${points.size} point${if (points.size == 1) "" else "s"} · low ${fmt(low)} · high ${fmt(high)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (matchedPhotos.any { it != null }) {
                Text(
                    "A check-up's own photo is shown on its point; otherwise the nearest progress photo within 7 days.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun CheckupRow(
    checkup: Checkup,
    photos: List<ProgressPhoto>,
    photoFile: (ProgressPhoto) -> File,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val photo = remember(checkup.id, checkup.photoId, checkup.createdAt, photos) {
        photos.firstOrNull { (checkup.photoId.isNotBlank() && it.id == checkup.photoId) || it.checkupId == checkup.id }
            ?: photos.minByOrNull { abs(it.createdAt - checkup.createdAt) }
                ?.takeIf { abs(it.createdAt - checkup.createdAt) <= PHOTO_MATCH_WINDOW_MS }
    }
    val bitmap = remember(photo) { photo?.let { PhotoProcessing.previewBitmap(photoFile(it), 160) } }

    StarCard(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = "Progress photo",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(64.dp).clip(RoundedCornerShape(10.dp)),
                )
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    formatCheckupDate(checkup.createdAt),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                val bits = buildList {
                    if (checkup.weight.isNotBlank()) add("weight ${checkup.weight}")
                    if (checkup.height.isNotBlank()) add("height ${checkup.height}")
                    CardioCalc.bmi(
                        HealthCalc.parseKg(checkup.weight),
                        HealthCalc.parseHeightCm(checkup.height),
                    )?.let { add("BMI ${String.format(Locale.US, "%.1f", it)}") }
                    if (checkup.bodyFat.isNotBlank()) add("fat ${checkup.bodyFat}")
                    if (checkup.restingHr.isNotBlank()) add("HR ${checkup.restingHr}")
                    if (checkup.waist.isNotBlank()) add("waist ${checkup.waist}")
                }.joinToString(" · ")
                if (bits.isNotBlank()) {
                    Text(
                        bits,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (checkup.notes.isNotBlank()) {
                    Text(
                        checkup.notes,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(onClick = onEdit) { Icon(Icons.Default.Edit, contentDescription = "Edit") }
            IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, contentDescription = "Delete") }
        }
    }
}

@Composable
private fun CheckupDialog(
    existing: Checkup?,
    prefillWeight: String,
    prefillHeight: String,
    photoBitmap: Bitmap?,
    onTakePhoto: () -> Unit,
    onPickPhoto: () -> Unit,
    onDismiss: () -> Unit,
    onSave: (Checkup) -> Unit,
) {
    var weight by remember { mutableStateOf(existing?.weight ?: prefillWeight) }
    var height by remember { mutableStateOf(existing?.height ?: prefillHeight) }
    var bodyFat by remember { mutableStateOf(existing?.bodyFat.orEmpty()) }
    var restingHr by remember { mutableStateOf(existing?.restingHr.orEmpty()) }
    var waist by remember { mutableStateOf(existing?.waist.orEmpty()) }
    var notes by remember { mutableStateOf(existing?.notes.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "New check-up" else "Edit check-up") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = weight,
                    onValueChange = { weight = it },
                    label = { Text("Body weight (e.g. 180 lbs or 82 kg)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = height,
                    onValueChange = { height = it },
                    label = { Text("Height (e.g. 5'11 or 180 cm)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                if (photoBitmap != null) {
                    Image(
                        bitmap = photoBitmap.asImageBitmap(),
                        contentDescription = "Check-up photo",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(64.dp).clip(RoundedCornerShape(10.dp)),
                    )
                    Spacer(Modifier.height(6.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onTakePhoto) { Text("Take picture") }
                    TextButton(onClick = onPickPhoto) { Text("Choose") }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = bodyFat,
                        onValueChange = { bodyFat = it },
                        label = { Text("Body fat %") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = restingHr,
                        onValueChange = { restingHr = it },
                        label = { Text("Resting HR") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = waist,
                        onValueChange = { waist = it },
                        label = { Text("Waist") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Notes") },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val base = existing ?: Checkup()
                onSave(
                    base.copy(
                        weight = weight.trim(),
                        height = height.trim(),
                        bodyFat = bodyFat.trim(),
                        restingHr = restingHr.trim(),
                        waist = waist.trim(),
                        notes = notes.trim(),
                    ),
                )
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// ---- helpers ---------------------------------------------------------------------------

private fun formatCardioClock(ms: Long): String {
    val total = (ms.coerceAtLeast(0L) / 1000L)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

private fun formatCheckupDate(millis: Long): String =
    SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(millis))

/** Small bitmap for a picked/taken photo so the check-up dialog can preview it. */
private fun uriBitmap(context: Context, uri: Uri?): Bitmap? {
    if (uri == null) return null
    return runCatching {
        PhotoProcessing.loadJpeg(context, uri, 320, 80)
            ?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
    }.getOrNull()
}

private fun yearOf(millis: Long): Int =
    SimpleDateFormat("yyyy", Locale.getDefault()).format(Date(millis)).toInt()

/** Short date for the graph's x-axis ticks; adds the two-digit year when the span crosses one. */
private fun formatAxisDate(millis: Long, withYear: Boolean): String =
    SimpleDateFormat(if (withYear) "MMM d ''yy" else "MMM d", Locale.getDefault()).format(Date(millis))
