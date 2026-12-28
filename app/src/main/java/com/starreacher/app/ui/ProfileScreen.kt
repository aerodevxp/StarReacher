package com.starreacher.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starreacher.app.data.CardioCalc
import com.starreacher.app.data.CardioEntry
import com.starreacher.app.data.HistoryCalc
import com.starreacher.app.data.HealthCalc
import com.starreacher.app.data.PhotoProcessing
import com.starreacher.app.data.ProgressPhoto
import com.starreacher.app.data.WeighIn
import com.starreacher.app.data.WeighInSeries
import com.starreacher.app.data.WeightPoint
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private fun profileDate(millis: Long): String =
    SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(millis))

/**
 * The Profile section: display name, goals, the weight graph (with progress photos pinned to the
 * nearest weigh-in) and the weigh-in ledger. Replaces the old Settings profile block and the
 * standalone photo screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(vm: StarReacherViewModel, snackbar: SnackbarHostState) {
    val settings by vm.settings.collectAsState()
    val checkups by vm.checkups.collectAsState()
    val weighIns by vm.weighIns.collectAsState()
    val photos by vm.photos.collectAsState()
    val history by vm.history.collectAsState()
    var draft by remember(settings.profile) { mutableStateOf(settings.profile) }
    var addOpen by remember { mutableStateOf(false) }
    val dirty = draft != settings.profile
    val series = remember(weighIns, checkups, photos) {
        WeighInSeries.points(weighIns, checkups, photos)
    }
    val latest = series.lastOrNull()
    val delta = remember(weighIns, checkups) { WeighInSeries.deltaLbs(weighIns, checkups) }

    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = { StarBottomBar(vm, Screen.Profile) },
        topBar = {
            StarTopBar(
                title = { Text(settings.profile.displayName, maxLines = 1) },
                actions = {
                    IconButton(onClick = { vm.saveProfile(draft) }, enabled = dirty) {
                        Icon(Icons.Default.Check, contentDescription = "Save profile")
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
            item(key = "head") {
                StarCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            settings.profile.displayName,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(4.dp))
                        if (latest != null) {
                            val deltaText = delta?.let {
                                val sign = if (it >= 0) "+" else ""
                                "$sign${String.format(Locale.US, "%.1f", it)} lbs since last"
                            }
                            Text(
                                buildString {
                                    append(String.format(Locale.US, "%.1f lbs", latest.lbs))
                                    if (deltaText != null) append(" · $deltaText")
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        } else {
                            Text(
                                "No weigh-ins yet",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        CardioCalc.bmi(
                            HealthCalc.parseKg(settings.profile.bodyWeight),
                            HealthCalc.parseHeightCm(settings.profile.height),
                        )?.let { bmi ->
                            Spacer(Modifier.height(2.dp))
                            Text(
                                String.format(Locale.US, "BMI %.1f", bmi),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        checkups.maxByOrNull { it.createdAt }?.let { c ->
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "Last check-up ${profileDate(c.createdAt)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { addOpen = true }) { Text("Log weigh-in") }
                            OutlinedButton(onClick = { vm.openPhotos() }) {
                                Text("Photos (${photos.size})")
                            }
                        }
                    }
                }
            }

            item(key = "training") {
                val now = remember { System.currentTimeMillis() }
                val total = remember(history) { HistoryCalc.Stats.totalWorkouts(history) }
                val week = remember(history) { HistoryCalc.Stats.workoutsThisWeek(history, now) }
                val volume = remember(history) { HistoryCalc.Stats.totalVolume(history) }
                val weekVolume = remember(history) { HistoryCalc.Stats.volumeThisWeek(history, now) }
                val prs = remember(history) { HistoryCalc.Stats.totalPrs(history) }
                if (total > 0) {
                    StarCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp)) {
                            Text(
                                "Training",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "$total workout${if (total == 1) "" else "s"} · $week this week",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                "Volume ${formatVolume(volume)} · $prs PR${if (prs == 1) "" else "s"}" +
                                    if (weekVolume > 0.0) " — ${formatVolume(weekVolume)} this week" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            item(key = "review") {
                val now = remember { System.currentTimeMillis() }
                val cardio by vm.cardio.collectAsState()
                val thisWeek = remember(history, cardio, weighIns, now) {
                    HistoryCalc.WeeklyReview.snapshot(history, cardio, weighIns, now)
                }
                val lastWeek = remember(history, cardio, weighIns, now) {
                    HistoryCalc.WeeklyReview.snapshot(history, cardio, weighIns, now, weeksAgo = 1)
                }
                if (!thisWeek.isEmpty || !lastWeek.isEmpty) {
                    StarCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp)) {
                            Text(
                                "This week vs last week",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.height(6.dp))
                            WeeklyReviewRow("Workouts", thisWeek.workouts, lastWeek.workouts)
                            WeeklyReviewRow(
                                "Volume",
                                formatVolume(thisWeek.volumeLbs),
                                formatVolume(lastWeek.volumeLbs),
                            )
                            WeeklyReviewRow("PRs", thisWeek.prs, lastWeek.prs)
                            WeeklyReviewRow(
                                "Cardio",
                                String.format(Locale.US, "%.1f km", thisWeek.cardioKm),
                                String.format(Locale.US, "%.1f km", lastWeek.cardioKm),
                            )
                            WeeklyReviewRow("Weigh-ins", thisWeek.weighIns, lastWeek.weighIns)
                        }
                    }
                }
            }

            item(key = "graph") {
                WeightGraphCard(points = series, photoFile = { vm.photoFile(it) })
            }

            if (weighIns.isNotEmpty()) {
                item(key = "ledger-head") {
                    Text(
                        "Weigh-ins",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                items(weighIns.sortedByDescending { it.at }, key = { it.id }) { entry ->
                    WeighInRow(entry = entry, onDelete = { vm.deleteWeighIn(entry.id) })
                }
            }

            item(key = "reminders") {
                StarCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        ReminderSettingsSection(settings) { vm.saveSettings(it) }
                    }
                }
            }

            item(key = "goals") {
                StarCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Profile and goals",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        OutlinedTextField(
                            value = draft.name,
                            onValueChange = { draft = draft.copy(name = it) },
                            label = { Text("Name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = draft.bodyWeight,
                                onValueChange = { draft = draft.copy(bodyWeight = it) },
                                label = { Text("Body weight") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = draft.height,
                                onValueChange = { draft = draft.copy(height = it) },
                                label = { Text("Height") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        OutlinedTextField(
                            value = draft.goalWeight,
                            onValueChange = { draft = draft.copy(goalWeight = it) },
                            label = { Text("Goal weight") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = draft.goal,
                            onValueChange = { draft = draft.copy(goal = it) },
                            label = { Text("Training goal (recomp, cut, strength)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = draft.lookGoal,
                            onValueChange = { draft = draft.copy(lookGoal = it) },
                            label = { Text("Physique focus") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = draft.notes,
                            onValueChange = { draft = draft.copy(notes = it) },
                            label = { Text("Other context (injuries, schedule)") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Button(
                            onClick = { vm.saveProfile(draft) },
                            enabled = dirty,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(if (dirty) "Save profile" else "Saved") }
                    }
                }
            }
        }
    }

    if (addOpen) {
        var weight by remember { mutableStateOf(settings.profile.bodyWeight) }
        var note by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { addOpen = false },
            title = { Text("Log a weigh-in") },
            text = {
                Column {
                    OutlinedTextField(
                        value = weight,
                        onValueChange = { weight = it },
                        label = { Text("Weight (e.g. 180 lbs or 82 kg)") },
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
                }
            },
            confirmButton = {
                TextButton(
                    enabled = weight.isNotBlank(),
                    onClick = {
                        vm.addWeighIn(weight, note)
                        addOpen = false
                    },
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { addOpen = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun WeightGraphCard(points: List<WeightPoint>, photoFile: (ProgressPhoto) -> File) {
    val bitmaps = remember(points) {
        points.map { p -> p.photo?.let { PhotoProcessing.previewBitmap(photoFile(it), 96)?.asImageBitmap() } }
    }
    StarCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Text(
                "Weight progress",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
            if (points.isEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "Log a weigh-in (or a check-up with a weight) to start the graph. Progress photos taken near a weigh-in show on its point.",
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
            val fmt = { v: Double -> String.format(Locale.US, "%.1f lbs", v) }
            Spacer(Modifier.height(8.dp))
            Canvas(Modifier.fillMaxWidth().height(190.dp)) {
                val leftPad = 60.dp.toPx()
                val rightPad = 16.dp.toPx()
                val topPad = 14.dp.toPx()
                val bottomPad = 24.dp.toPx()
                val plotLeft = leftPad
                val plotRight = (size.width - rightPad).coerceAtLeast(plotLeft + 1f)
                val plotTop = topPad
                val plotBottom = (size.height - bottomPad).coerceAtLeast(plotTop + 1f)
                val usableW = plotRight - plotLeft
                val usableH = plotBottom - plotTop
                val vMin = points.minOf { it.lbs }
                val vMax = points.maxOf { it.lbs }
                val flat = vMax - vMin <= 0.0001
                val range = if (flat) 1.0 else vMax - vMin
                val t0 = points.first().at
                val t1 = points.last().at
                val tSpan = (t1 - t0).takeIf { it > 0L } ?: 1L
                val bandTop = plotTop + usableH * 0.1f
                val bandH = usableH * 0.8f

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

                val high = measurer.measure(fmt(vMax), axisStyle)
                val low = measurer.measure(fmt(vMin), axisStyle)
                drawText(
                    high,
                    topLeft = Offset(
                        plotLeft - high.size.width - 6.dp.toPx(),
                        bandTop - high.size.height / 2f,
                    ),
                )
                drawText(
                    low,
                    topLeft = Offset(
                        plotLeft - low.size.width - 6.dp.toPx(),
                        bandTop + bandH - low.size.height / 2f,
                    ),
                )

                val labelY = plotBottom + 5.dp.toPx()
                if (t0 == t1) {
                    val only = measurer.measure(profileDate(t0), axisStyle)
                    drawText(
                        only,
                        topLeft = Offset((plotLeft + plotRight) / 2f - only.size.width / 2f, labelY),
                    )
                } else {
                    val first = measurer.measure(profileDate(t0), axisStyle)
                    val last = measurer.measure(profileDate(t1), axisStyle)
                    drawText(first, topLeft = Offset(plotLeft, labelY))
                    drawText(last, topLeft = Offset(plotRight - last.size.width, labelY))
                }

                val coords = points.map { p ->
                    val xFrac = if (t1 > t0) (p.at - t0).toFloat() / tSpan.toFloat() else 0.5f
                    val yFrac = if (flat) 0.5f else ((p.lbs - vMin) / range).toFloat()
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
            val lowLbs = points.minOf { it.lbs }
            val highLbs = points.maxOf { it.lbs }
            Text(
                "${points.size} point${if (points.size == 1) "" else "s"} · low ${fmt(lowLbs)} · high ${fmt(highLbs)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (bitmaps.any { it != null }) {
                Text(
                    "A point shows the progress photo nearest that weigh-in (within 3 days).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun WeighInRow(entry: WeighIn, onDelete: () -> Unit) {
    StarCard(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    entry.weight.ifBlank { "—" },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    profileDate(entry.at),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (entry.note.isNotBlank()) {
                    Text(
                        entry.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.Delete, contentDescription = "Delete weigh-in")
            }
        }
    }
}


/** "12,450 lbs" style volume caption for the training card. */
private fun formatVolume(lbs: Double): String =
    if (lbs >= 1000.0) String.format(Locale.US, "%.0fk lbs", lbs / 1000.0)
    else String.format(Locale.US, "%.0f lbs", lbs)

/** One "Label: this ← last" line of the weekly review card. */
@Composable
private fun WeeklyReviewRow(label: String, thisWeek: Any, lastWeek: Any) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            "$thisWeek  (last week: $lastWeek)",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
