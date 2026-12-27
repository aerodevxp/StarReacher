package com.starreacher.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.graphicsLayer
import kotlin.math.abs
import kotlinx.coroutines.launch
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.starreacher.app.data.HistoryEntry
import com.starreacher.app.data.SessionPhase
import com.starreacher.app.data.SkipReason
import com.starreacher.app.data.UpcomingSet
import com.starreacher.app.data.WorkoutSession
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Guided workout mode: one set at a time, then a rest timer, then the next set, with a longer
 * buffer when moving to a new exercise. Everything is driven by [WorkoutSession], which the
 * ViewModel persists on every change so the flow survives the app being killed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkoutScreen(vm: StarReacherViewModel, snackbar: SnackbarHostState) {
    val session by vm.session.collectAsState()
    val clock by vm.clock.collectAsState()
    val lastFinished by vm.lastFinished.collectAsState()
    val weightInput by vm.weightInput.collectAsState()
    val repsInput by vm.repsInput.collectAsState()
    val rpeInput by vm.rpeInput.collectAsState()
    var menuOpen by remember { mutableStateOf(false) }
    var confirmFinish by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var reorderOpen by remember { mutableStateOf(false) }

    val context = LocalContext.current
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

    // Keep the screen awake for the whole session: hands are busy, phones lock fast.
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    val s = session
    val summary = lastFinished
    val title = s?.dayTitle?.takeIf { it.isNotBlank() }
        ?: summary?.dayTitle?.takeIf { it.isNotBlank() }
        ?: "Workout"
    val subtitle = when {
        s != null -> "${s.completedSets}/${s.totalSets} sets · ${s.programName}"
        summary != null -> "Finished · ${summary.programName}"
        else -> ""
    }

    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (subtitle.isNotBlank()) {
                            Text(
                                subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { vm.navigate(Screen.Programs) }) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (s != null) {
                        Box {
                            IconButton(onClick = { menuOpen = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "More")
                            }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text("Reorder exercises") },
                                    onClick = { menuOpen = false; reorderOpen = true },
                                )
                                DropdownMenuItem(
                                    text = { Text("Finish workout") },
                                    leadingIcon = { Icon(Icons.Default.Check, null) },
                                    onClick = { menuOpen = false; confirmFinish = true },
                                )
                                DropdownMenuItem(
                                    text = { Text("Discard workout") },
                                    leadingIcon = { Icon(Icons.Default.Delete, null) },
                                    onClick = { menuOpen = false; confirmDiscard = true },
                                )
                            }
                        }
                    }
                },
            )
        },
    ) { padding ->
        val body = Modifier.fillMaxSize().padding(padding)
        when {
            s != null && (s.phase == SessionPhase.RESTING || s.phase == SessionPhase.TRANSITION) ->
                RestBody(vm, s, clock, body)
            s != null -> WorkingBody(vm, s, weightInput, repsInput, rpeInput, body)
            summary != null -> SummaryBody(vm, summary, body)
            else -> Box(body, contentAlignment = Alignment.Center) {
                Text("No workout in progress", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    if (confirmFinish) {
        AlertDialog(
            onDismissRequest = { confirmFinish = false },
            title = { Text("Finish workout?") },
            text = { Text("Completed sets are saved to history. Anything left is skipped.") },
            confirmButton = {
                TextButton(onClick = { confirmFinish = false; vm.finishEarly() }) { Text("Finish") }
            },
            dismissButton = {
                TextButton(onClick = { confirmFinish = false }) { Text("Keep going") }
            },
        )
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("Discard workout?") },
            text = { Text("This session is thrown away and nothing is written to history.") },
            confirmButton = {
                TextButton(onClick = { confirmDiscard = false; vm.discardWorkout() }) { Text("Discard") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDiscard = false }) { Text("Keep going") }
            },
        )
    }

    val reorderSession = s
    if (reorderOpen && reorderSession != null) {
        ReorderExercisesDialog(
            session = reorderSession,
            onMove = { from, to -> vm.moveSessionExercise(from, to) },
            onDismiss = { reorderOpen = false },
        )
    }
}

@Composable
private fun WorkingBody(
    vm: StarReacherViewModel,
    session: WorkoutSession,
    weightInput: String,
    repsInput: String,
    rpeInput: String,
    modifier: Modifier,
) {
    val exercise = session.currentExercise
    val set = session.currentSet
    if (exercise == null || set == null) {
        Box(modifier, contentAlignment = Alignment.Center) {
            Text("Nothing left to do — finish up", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }

    val effectiveWeight = weightInput.trim().ifBlank { set.targetWeight }
    val effectiveReps = repsInput.trim().ifBlank { set.targetReps }
    val preview = previewText(effectiveWeight, effectiveReps)
    val upNext = session.upcoming(limit = 7).drop(1)
    val meta = buildList {
        if (exercise.scheme.isNotBlank()) add(exercise.scheme)
        add("Rest ${formatRestLabel(exercise.restSeconds)}")
    }.joinToString(" · ")
    var editExerciseNote by remember(exercise.id) { mutableStateOf(false) }
    var editSetNote by remember(set.id) { mutableStateOf(false) }
    var editWorkoutNote by remember(session.id) { mutableStateOf(false) }
    var skipOpen by remember(exercise.id) { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "current") {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            exercise.name,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { editExerciseNote = true }) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit exercise note")
                        }
                    }
                    Text(
                        meta,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (exercise.notes.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            exercise.notes,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (exercise.lastSummary.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Last time: ${exercise.lastSummary}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                    Spacer(Modifier.height(12.dp))

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            set.label.ifBlank { "Set" },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { editSetNote = true }) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit set note")
                        }
                    }
                    Text(
                        "Target ${previewText(set.targetWeight, set.targetReps).ifBlank { "—" }}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (set.note.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            set.note,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = weightInput,
                            onValueChange = { vm.setWeightInput(it) },
                            label = { Text("Weight") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = repsInput,
                            onValueChange = { vm.setRepsInput(it) },
                            label = { Text("Reps") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = rpeInput,
                            onValueChange = { vm.setRpeInput(it) },
                            label = { Text("RPE") },
                            singleLine = true,
                            modifier = Modifier.weight(0.8f),
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = { vm.completeSet() },
                        modifier = Modifier.fillMaxWidth().height(56.dp),
                    ) {
                        Icon(Icons.Default.Check, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (preview.isBlank()) "Set done" else "Set done · $preview",
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                }
            }
        }

        item(key = "workout-note") {
            NoteCard("Workout note", session.note) { editWorkoutNote = true }
        }

        item(key = "actions") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(onClick = { vm.addSet() }, modifier = Modifier.weight(1f)) {
                    Text("Add set")
                }
                OutlinedButton(
                    onClick = { vm.undoLastSet() },
                    enabled = session.completedSets > 0,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Undo set")
                }
                OutlinedButton(onClick = { skipOpen = true }, modifier = Modifier.weight(1f)) {
                    Text("Skip")
                }
            }
        }

        item(key = "tree") {
            SessionWheelCard(session) { ei, si, reopen ->
                vm.jumpToSessionSet(ei, si, reopen)
            }
        }

        if (upNext.isNotEmpty()) {
            item(key = "upnext-title") {
                Text(
                    "Up next",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            items(upNext, key = { it.setId }) { item -> UpcomingRow(item) }
        }
    }

    if (editWorkoutNote) {
        var note by remember(session.id) { mutableStateOf(session.note) }
        AlertDialog(
            onDismissRequest = { editWorkoutNote = false },
            title = { Text("Workout note") },
            text = {
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Note") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.updateSessionNote(note.trim())
                    editWorkoutNote = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editWorkoutNote = false }) { Text("Cancel") } },
        )
    }

    if (skipOpen) {
        SkipExerciseDialog(
            exerciseName = exercise.name,
            onDismiss = { skipOpen = false },
            onConfirm = { reason, note ->
                skipOpen = false
                vm.skipExercise(reason, note)
            },
        )
    }

    if (editExerciseNote) {
        var note by remember(exercise.id) { mutableStateOf(exercise.notes) }
        AlertDialog(
            onDismissRequest = { editExerciseNote = false },
            title = { Text("Exercise note") },
            text = {
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Note") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.updateSessionExerciseNote(exercise.id, note.trim())
                    editExerciseNote = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editExerciseNote = false }) { Text("Cancel") } },
        )
    }

    if (editSetNote) {
        var note by remember(set.id) { mutableStateOf(set.note) }
        AlertDialog(
            onDismissRequest = { editSetNote = false },
            title = { Text("Set note") },
            text = {
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Note") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.updateSessionSetNote(exercise.id, set.id, note.trim())
                    editSetNote = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editSetNote = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun RestBody(
    vm: StarReacherViewModel,
    session: WorkoutSession,
    now: Long,
    modifier: Modifier,
) {
    val remaining = session.restRemaining(now)
    val total = session.restTotalMs.coerceAtLeast(1L)
    val progress = (remaining.toFloat() / total.toFloat()).coerceIn(0f, 1f)
    val transitioning = session.phase == SessionPhase.TRANSITION
    val paused = !session.timerRunning && remaining > 0L
    val over = remaining == 0L
    val nextExercise = session.currentExercise
    val nextSet = session.currentSet
    val after = session.upcoming(limit = 7).drop(1)
    var editWorkoutNote by remember(session.id) { mutableStateOf(false) }
    var editNextSetNote by remember(nextSet?.id) { mutableStateOf(false) }

    Column(
        modifier = modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            when {
                over -> "Rest over"
                transitioning -> "Next exercise in"
                paused -> "Rest paused"
                else -> "Rest"
            },
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            formatClock(remaining),
            fontSize = 64.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(10.dp))
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth().height(8.dp),
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
        )
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { vm.addRestTime(30) }) { Text("+30s") }
            if (!over) {
                OutlinedButton(onClick = { if (paused) vm.resumeRest() else vm.pauseRest() }) {
                    Text(if (paused) "Resume" else "Pause")
                }
            }
            Button(onClick = { vm.skipRest() }) { Text(if (over) "Next set" else "Skip rest") }
        }

        Spacer(Modifier.height(14.dp))
        SessionWheelCard(session) { ei, si, reopen -> vm.jumpToSessionSet(ei, si, reopen) }

        Spacer(Modifier.height(12.dp))
        NoteCard("Workout note", session.note) { editWorkoutNote = true }

        if (nextExercise != null && nextSet != null) {
            Spacer(Modifier.height(18.dp))
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Next up",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { editNextSetNote = true }) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit set note")
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        nextExercise.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "${nextSet.label.ifBlank { "Set" }} · " +
                            previewText(nextSet.targetWeight, nextSet.targetReps).ifBlank { "—" },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (nextExercise.lastSummary.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Last time: ${nextExercise.lastSummary}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }

        if (after.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            Column(Modifier.fillMaxWidth()) {
                Text(
                    "After that",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(4.dp))
                after.forEach { UpcomingRow(it) }
            }
        }
        if (editWorkoutNote) {
            var note by remember(session.id) { mutableStateOf(session.note) }
            AlertDialog(
                onDismissRequest = { editWorkoutNote = false },
                title = { Text("Workout note") },
                text = {
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("Note") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        vm.updateSessionNote(note.trim())
                        editWorkoutNote = false
                    }) { Text("Save") }
                },
                dismissButton = { TextButton(onClick = { editWorkoutNote = false }) { Text("Cancel") } },
            )
        }

        if (editNextSetNote && nextExercise != null && nextSet != null) {
            var note by remember(nextSet.id) { mutableStateOf(nextSet.note) }
            AlertDialog(
                onDismissRequest = { editNextSetNote = false },
                title = { Text("${nextSet.label.ifBlank { "Set" }} note") },
                text = {
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("Note") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth(),
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        vm.updateSessionSetNote(nextExercise.id, nextSet.id, note.trim())
                        editNextSetNote = false
                    }) { Text("Save") }
                },
                dismissButton = { TextButton(onClick = { editNextSetNote = false }) { Text("Cancel") } },
            )
        }

        Spacer(Modifier.height(24.dp))
    }
}

private val WheelItemHeight = 40.dp
private val WheelHeight = 200.dp

private data class WheelSet(
    val exerciseIndex: Int,
    val setIndex: Int,
    val exerciseName: String,
    val setLabel: String,
    val preview: String,
    val completed: Boolean,
    val isCurrent: Boolean,
)

/**
 * Roulette-style vertical wheel (like the iOS Clock timer picker) over every set in the session.
 * Spin it to any set and jump there: past sets reopen, future sets are skipped to.
 */
@Composable
private fun SessionWheelCard(session: WorkoutSession, onJump: (Int, Int, Boolean) -> Unit) {
    val items = remember(session) {
        session.exercises.flatMapIndexed { ei, ex ->
            ex.sets.mapIndexed { si, set ->
                WheelSet(
                    exerciseIndex = ei,
                    setIndex = si,
                    exerciseName = ex.name.ifBlank { "Exercise" },
                    setLabel = set.label.ifBlank { "Set ${si + 1}" },
                    preview = previewText(
                        set.weight.ifBlank { set.targetWeight },
                        set.reps.ifBlank { set.targetReps },
                    ).ifBlank { "—" },
                    completed = set.completed,
                    isCurrent = ei == session.exerciseIndex && si == session.setIndex,
                )
            }
        }
    }
    if (items.isEmpty()) return
    val currentIndex = items.indexOfFirst { it.isCurrent }.coerceAtLeast(0)
    val state = rememberLazyListState(initialFirstVisibleItemIndex = currentIndex)
    val fling = rememberSnapFlingBehavior(lazyListState = state, snapPosition = SnapPosition.Center)
    val scope = rememberCoroutineScope()
    val selectedIndex by remember {
        derivedStateOf {
            val info = state.layoutInfo
            val center = (info.viewportStartOffset + info.viewportEndOffset) / 2
            info.visibleItemsInfo
                .minByOrNull { abs(it.offset + it.size / 2 - center) }
                ?.index
                ?: currentIndex
        }
    }

    // Re-centre whenever the active set changes (set done, undo, jump).
    LaunchedEffect(currentIndex) {
        state.animateScrollToItem(currentIndex)
    }

    val selected = items.getOrNull(selectedIndex) ?: items[currentIndex]

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text(
                "Go to set",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(4.dp))
            Box(
                modifier = Modifier.fillMaxWidth().height(WheelHeight),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(WheelItemHeight)
                        .background(
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                            RoundedCornerShape(12.dp),
                        ),
                )
                LazyColumn(
                    state = state,
                    flingBehavior = fling,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(vertical = (WheelHeight - WheelItemHeight) / 2f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    itemsIndexed(items) { index, item ->
                        val distance = abs(index - selectedIndex)
                        val scale = (1f - distance * 0.12f).coerceIn(0.6f, 1f)
                        val alpha = (1f - distance * 0.26f).coerceIn(0.18f, 1f)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(WheelItemHeight)
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                    this.alpha = alpha
                                }
                                .clickable(onClick = {
                                    scope.launch { state.animateScrollToItem(index) }
                                })
                                .padding(horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier.width(22.dp).height(22.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                when {
                                    item.isCurrent -> Text(
                                        "●",
                                        color = MaterialTheme.colorScheme.primary,
                                        fontSize = 12.sp,
                                    )
                                    item.completed -> Icon(
                                        Icons.Default.Check,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.height(16.dp).width(16.dp),
                                    )
                                }
                            }
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "${item.setLabel} · ${item.exerciseName}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (item.isCurrent) FontWeight.Bold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                item.preview,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            val label = when {
                selected.isCurrent -> "You're on ${selected.setLabel} · ${selected.exerciseName}"
                selected.completed -> "Reopen ${selected.setLabel} · ${selected.exerciseName}"
                else -> "Jump to ${selected.setLabel} · ${selected.exerciseName}"
            }
            Button(
                onClick = { onJump(selected.exerciseIndex, selected.setIndex, selected.completed) },
                enabled = !selected.isCurrent,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun UpcomingRow(item: UpcomingSet) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                item.exerciseName,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (item.label.isNotBlank()) {
                Text(
                    item.label,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Text(
            previewText(item.weight, item.reps).ifBlank { "—" },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SummaryBody(vm: StarReacherViewModel, entry: HistoryEntry, modifier: Modifier) {
    val groups = entry.sets.groupBy { it.exerciseName }
    val adviceBusy by vm.adviceBusy.collectAsState()
    val adviceError by vm.adviceError.collectAsState()
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "head") {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text(
                        "Workout complete",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        entry.dayTitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    StatGrid(entry)
                    if (entry.prCount > 0) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "★ ${entry.prCount} PR${if (entry.prCount > 1) "s" else ""}",
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    val skipLines = skippedLines(entry)
                    if (skipLines.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        skipLines.forEach { line ->
                            Text(
                                "Skipped: $line",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        if (entry.note.isNotBlank()) {
            item(key = "workout-note") {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(
                            "Workout note",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(entry.note, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }

        items(groups.keys.toList(), key = { it }) { name ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(
                        name.ifBlank { "Exercise" },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    groups[name].orEmpty().forEach { s ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                listOf(s.label, previewText(s.weight, s.reps))
                                    .filter { it.isNotBlank() }
                                    .joinToString(" · "),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            if (s.isPr) {
                                Text(
                                    "PR",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                        if (s.note.isNotBlank()) {
                            Text(
                                s.note,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        item(key = "coach") {
            CoachNoteCard(
                entry = entry,
                busyId = adviceBusy,
                error = adviceError?.takeIf { it.entryId == entry.id }?.message,
                onRequest = { vm.requestAdvice(entry) },
            )
        }

        item(key = "buttons") {
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { vm.dismissSummary() }, modifier = Modifier.weight(1f)) {
                        Text("Done")
                    }
                    OutlinedButton(onClick = { vm.startNextDay(entry) }, modifier = Modifier.weight(1f)) {
                        Text("Start next day")
                    }
                }
                Spacer(Modifier.height(4.dp))
                TextButton(onClick = { vm.undoFinish() }) { Text("Undo last set and reopen") }
            }
        }
    }
}

@Composable
private fun StatGrid(entry: HistoryEntry) {
    Column {
        StatRow("Duration", formatDuration(entry.durationMs))
        StatRow("Sets", entry.sets.size.toString())
        StatRow("Reps", entry.totalReps.toString())
        if (entry.volume > 0) StatRow("Volume", formatVolume(entry.volume))
    }
}

@Composable
private fun StatRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    }
}

/** Shows the coach's note for a session, with ask/refresh actions and a loading/error state. */
@Composable
private fun CoachNoteCard(
    entry: HistoryEntry,
    busyId: String?,
    error: String?,
    onRequest: () -> Unit,
) {
    val busy = busyId == entry.id
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    "Coach's note",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (entry.advice.isNotBlank() && !busy && busyId == null) {
                    TextButton(onClick = onRequest) { Text("Refresh") }
                }
            }
            when {
                busy -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        Modifier.height(16.dp).width(16.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(10.dp))
                    Text("Reviewing your session…", style = MaterialTheme.typography.bodyMedium)
                }
                entry.advice.isNotBlank() -> Text(
                    entry.advice,
                    style = MaterialTheme.typography.bodyMedium,
                )
                error != null -> {
                    Text(
                        "Couldn't get a note: $error",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = onRequest,
                        enabled = busyId == null,
                    ) { Text("Try again") }
                }
                else -> {
                    Text(
                        "Ask the coach for feedback on this session based on your recent workouts.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = onRequest,
                        enabled = busyId == null,
                    ) { Text("Ask the coach") }
                }
            }
        }
    }
}

/** Banner shown on the programs list when a workout is still open. */
@Composable
fun ResumeCard(session: WorkoutSession, onResume: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable { onResume() }) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Default.PlayArrow,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "Workout in progress",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    "${session.dayTitle} · ${session.completedSets}/${session.totalSets} sets",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                "Resume",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(vm: StarReacherViewModel, snackbar: SnackbarHostState) {
    val history by vm.history.collectAsState()
    val adviceBusy by vm.adviceBusy.collectAsState()
    val adviceError by vm.adviceError.collectAsState()
    var expanded by remember { mutableStateOf<String?>(null) }

    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("History") },
                navigationIcon = {
                    IconButton(onClick = { vm.closeHistory() }) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        if (history.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(padding).padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("No workouts logged yet", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    "Start a day from a program and finish it — it lands here with duration, volume and PRs.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(history, key = { it.id }) { entry ->
                    HistoryCard(
                        entry = entry,
                        expanded = expanded == entry.id,
                        adviceBusy = adviceBusy,
                        adviceError = adviceError?.takeIf { it.entryId == entry.id }?.message,
                        onToggle = { expanded = if (expanded == entry.id) null else entry.id },
                        onDelete = { vm.deleteHistory(entry.id) },
                        onAskAdvice = { vm.requestAdvice(entry) },
                    )
                }
            }
        }
    }
}

@Composable
private fun HistoryCard(
    entry: HistoryEntry,
    expanded: Boolean,
    adviceBusy: String?,
    adviceError: String?,
    onToggle: () -> Unit,
    onDelete: () -> Unit,
    onAskAdvice: () -> Unit,
) {
    Card(Modifier.fillMaxWidth().clickable { onToggle() }) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        entry.dayTitle.ifBlank { "Workout" },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        entry.programName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        formatDateTime(entry.finishedAt),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete entry")
                }
            }

            val summary = buildList {
                add(formatDuration(entry.durationMs))
                add("${entry.sets.size} sets")
                if (entry.volume > 0) add(formatVolume(entry.volume))
            }.joinToString(" · ")
            Text(
                summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (entry.prCount > 0) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "★ ${entry.prCount} PR${if (entry.prCount > 1) "s" else ""}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (entry.advice.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "Coach's note",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary,
                )
            }

            if (expanded) {
                Spacer(Modifier.height(8.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                Spacer(Modifier.height(8.dp))
                entry.sets.groupBy { it.exerciseName }.forEach { (name, sets) ->
                    Text(
                        name.ifBlank { "Exercise" },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    sets.forEach { s ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                listOf(s.label, previewText(s.weight, s.reps))
                                    .filter { it.isNotBlank() }
                                    .joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (s.isPr) {
                                Text(
                                    "PR",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                }
                skippedLines(entry).forEach { line ->
                    Text(
                        "Skipped: $line",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (entry.note.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Note: ${entry.note}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(10.dp))
                CoachNoteCard(
                    entry = entry,
                    busyId = adviceBusy,
                    error = adviceError,
                    onRequest = onAskAdvice,
                )
            }
        }
    }
}

/** Small editable note panel shown during a session. */
@Composable
private fun NoteCard(label: String, note: String, onEdit: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    note.ifBlank { "Tap the pencil to add a note" },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (note.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant
                    else MaterialTheme.colorScheme.onSurface,
                )
            }
            IconButton(onClick = onEdit) {
                Icon(Icons.Default.Edit, contentDescription = "Edit $label")
            }
        }
    }
}

/** Asks why an exercise is being skipped; "not doing it today" requires a note. */
@Composable
private fun SkipExerciseDialog(
    exerciseName: String,
    onDismiss: () -> Unit,
    onConfirm: (SkipReason, String) -> Unit,
) {
    var reason by remember { mutableStateOf(SkipReason.MACHINE_OCCUPIED) }
    var note by remember { mutableStateOf("") }
    val requiresNote = reason == SkipReason.NOT_TODAY
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Skip exercise?") },
        text = {
            Column {
                Text(
                    exerciseName.ifBlank { "Exercise" },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = reason == SkipReason.NOT_TODAY,
                        onClick = { reason = SkipReason.NOT_TODAY },
                        label = { Text("Not doing it today") },
                    )
                    FilterChip(
                        selected = reason == SkipReason.MACHINE_OCCUPIED,
                        onClick = { reason = SkipReason.MACHINE_OCCUPIED },
                        label = { Text("Machine occupied") },
                    )
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text(if (requiresNote) "Why not today? (required)" else "Note (optional)") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (requiresNote && note.isBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Add a short reason so the coach can follow up later.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !requiresNote || note.isNotBlank(),
                onClick = { onConfirm(reason, note.trim()) },
            ) { Text("Skip") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Moves exercises up/down for this session only; the saved program keeps its order. */
@Composable
private fun ReorderExercisesDialog(
    session: WorkoutSession,
    onMove: (Int, Int) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Reorder exercises") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Changes apply to this session only; the saved program keeps its order.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                session.exercises.forEachIndexed { index, ex ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            ex.name.ifBlank { "Exercise" },
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        IconButton(
                            onClick = { onMove(index, index - 1) },
                            enabled = index > 0,
                        ) {
                            Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Move up")
                        }
                        IconButton(
                            onClick = { onMove(index, index + 1) },
                            enabled = index < session.exercises.lastIndex,
                        ) {
                            Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Move down")
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

/** One readable line per skipped exercise, including the reason when one was recorded. */
private fun skippedLines(entry: HistoryEntry): List<String> {
    val covered = entry.skipRecords.map { it.exerciseName }.toSet()
    val out = mutableListOf<String>()
    for (rec in entry.skipRecords) {
        val why = when (rec.reason) {
            SkipReason.NOT_TODAY -> "not doing it today" +
                if (rec.note.isNotBlank()) " — ${rec.note}" else ""
            SkipReason.MACHINE_OCCUPIED -> "machine occupied" +
                if (rec.note.isNotBlank()) " — ${rec.note}" else ""
        }
        out += "${rec.exerciseName.ifBlank { "Exercise" }} · $why"
    }
    val leftovers = entry.skipped.filter { it !in covered }
    if (leftovers.isNotEmpty()) out += leftovers.joinToString(", ")
    return out
}

// ---- small formatting helpers shared by the workout screens --------------------------------

private fun previewText(weight: String, reps: String): String {
    val w = weight.trim()
    val r = reps.trim()
    return when {
        w.isNotEmpty() && r.isNotEmpty() -> "$w×$r"
        w.isNotEmpty() -> w
        r.isNotEmpty() -> "×$r"
        else -> ""
    }
}

/** 90_400 ms -> "1:31" (rounded up so the last second is shown as 0:01, not 0:00). */
private fun formatClock(ms: Long): String {
    val totalSeconds = ((ms.coerceAtLeast(0L) + 999L) / 1000L)
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "$minutes:${seconds.toString().padStart(2, '0')}"
}

private fun formatRestLabel(seconds: Int): String {
    val m = seconds / 60
    val s = seconds % 60
    return when {
        m > 0 && s > 0 -> "${m}m ${s}s"
        m > 0 -> "${m}m"
        else -> "${s}s"
    }
}

private fun formatDuration(ms: Long): String {
    val totalMinutes = ms.coerceAtLeast(0L) / 60_000L
    if (totalMinutes <= 0L) return "<1 min"
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return if (hours > 0) "${hours}h ${minutes}m" else "${minutes} min"
}

private fun formatVolume(volume: Double): String =
    String.format(Locale.US, "%,.0f lbs", volume)

private fun formatDateTime(millis: Long): String =
    SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(millis))
