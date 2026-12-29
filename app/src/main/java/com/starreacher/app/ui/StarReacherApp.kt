package com.starreacher.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.starreacher.app.BuildConfig
import com.starreacher.app.MainActivity
import com.starreacher.app.ai.AiModelOption
import com.starreacher.app.data.AppSettings
import com.starreacher.app.update.Updater
import com.starreacher.app.data.Exercise
import com.starreacher.app.data.SetEntry
import com.starreacher.app.data.WorkoutDay
import com.starreacher.app.data.CheckupSkipReasons
import com.starreacher.app.data.WorkoutProgram
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun StarReacherApp(vm: StarReacherViewModel) {
    val screen by vm.screen.collectAsState()
    val message by vm.message.collectAsState()
    val busy by vm.busy.collectAsState()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(message) {
        val m = message
        if (m != null) {
            snackbar.showSnackbar(m)
            vm.clearMessage()
        }
    }

    val reasonPrompt by vm.reasonPrompt.collectAsState()
    if (reasonPrompt) {
        var reason by remember { mutableStateOf("") }
        var code by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { vm.dismissReasonPrompt() },
            title = { Text("Skip today's check-up?") },
            text = {
                Column {
                    Text(
                        "Tell your coach why you can't do the check-up today. The reason is saved with your data and shown when the coach reviews your check-ups.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CheckupSkipReasons.OPTIONS.forEach { (c, label) ->
                            FilterChip(
                                selected = code == c,
                                onClick = { code = if (code == c) "" else c },
                                label = { Text(label) },
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = reason,
                        onValueChange = { reason = it },
                        label = { Text("Details (optional)") },
                        singleLine = false,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            vm.dismissReasonPrompt()
                            vm.snoozeCheckup()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Remind me tonight") }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = code.isNotBlank() || reason.isNotBlank(),
                    onClick = { vm.deferCheckup(reason, code) },
                ) { Text("Save reason") }
            },
            dismissButton = {
                TextButton(onClick = { vm.dismissReasonPrompt() }) { Text("Cancel") }
            },
        )
    }

    val pendingDeletions by vm.pendingDeletions.collectAsState()
    if (pendingDeletions.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { vm.dismissPendingDeletions() },
            title = { Text("Delete from the server?") },
            text = {
                Column {
                    Text(
                        "These were deleted on this device but are still on the backup server. " +
                            "Remove them?",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(8.dp))
                    pendingDeletions.take(8).forEach { name ->
                        Text(
                            "• $name",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (pendingDeletions.size > 8) {
                        Text(
                            "…and ${pendingDeletions.size - 8} more",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { vm.confirmPendingDeletions() }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { vm.dismissPendingDeletions() }) { Text("Not now") }
            },
        )
    }

    Box(Modifier.fillMaxSize()) {
        StarryBackground()
        when (val s = screen) {
            Screen.Programs -> ProgramsScreen(vm, snackbar)
            is Screen.Detail -> DetailScreen(vm, s.id, snackbar)
            Screen.Workout -> WorkoutScreen(vm, snackbar)
            Screen.History -> HistoryScreen(vm, snackbar)
            Screen.Photos -> PhotosScreen(vm, snackbar)
            Screen.Profile -> ProfileScreen(vm, snackbar)
            Screen.Diet -> DietScreen(vm, snackbar)
            Screen.Cardio -> CardioScreen(vm, snackbar)
            Screen.Checkups -> CheckupsScreen(vm, snackbar)
            Screen.Settings -> SettingsScreen(vm, snackbar)
            Screen.Chat -> ChatScreen(vm, snackbar)
        }
        val b = busy
        if (b != null) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 72.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    CircularProgressIndicator(Modifier.height(18.dp).width(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(b, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun FitnessShortcuts(
    lastCheckupAt: Long?,
    onCheckups: () -> Unit,
) {
    // Cardio lives in the bottom-bar pane now; the home screen only keeps the check-up shortcut.
    StarCard(Modifier.fillMaxWidth().clickable { onCheckups() }) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Default.Favorite,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "Check-ups",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    lastCheckupAt?.let { "Last ${formatDay(it)}" } ?: "None yet",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                "Open",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProgramsScreen(vm: StarReacherViewModel, snackbar: SnackbarHostState) {
    val programs by vm.programs.collectAsState()
    val session by vm.session.collectAsState()
    val checkups by vm.checkups.collectAsState()
    val updateInfo by vm.updateInfo.collectAsState()
    val settings by vm.settings.collectAsState()
    val syncState by vm.syncState.collectAsState()
    var showNew by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = { StarBottomBar(vm, Screen.Programs) },
        topBar = {
            StarTopBar(
                title = { Text("Star Reacher") },
                actions = {
                    IconButton(onClick = { vm.openHistory() }) {
                        Icon(Icons.Default.DateRange, contentDescription = "History")
                    }
                    IconButton(onClick = { vm.syncNow() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Sync now")
                    }
                    IconButton(onClick = { vm.navigate(Screen.Settings) }) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings")
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showNew = true }) {
                Icon(Icons.Default.Add, contentDescription = "New program")
            }
        },
    ) { padding ->
        if (programs.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(padding).padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val active = session
                if (active != null) {
                    ResumeCard(session = active, onResume = { vm.resumeWorkout() })
                    Spacer(Modifier.height(16.dp))
                }
                Text("No workouts yet", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground)
                Spacer(Modifier.height(8.dp))
                Text(
                    "Create one, or paste one of your markdown workout notes to import it.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(20.dp))
                FitnessShortcuts(
                    lastCheckupAt = checkups.maxOfOrNull { it.createdAt },
                    onCheckups = { vm.openCheckups() },
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val available = updateInfo
                if (available != null && available.version != settings.updateDismissedVersion) {
                    item(key = "update") {
                        StarCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { vm.navigate(Screen.Settings) },
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        "Update available: ${available.version}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        "Tap to install from Settings → Updates",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                IconButton(onClick = { vm.dismissUpdate(available.version) }) {
                                    Icon(Icons.Default.Close, contentDescription = "Dismiss update")
                                }
                            }
                        }
                    }
                }
                val pending = syncState.pendingDeletes.size
                if (pending > 0) {
                    item(key = "pending-deletes") {
                        Text(
                            "$pending deletion${if (pending == 1) "" else "s"} waiting to reach the server — tap Sync to send them.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                item(key = "shortcuts") {
                    FitnessShortcuts(
                        lastCheckupAt = checkups.maxOfOrNull { it.createdAt },
                        onCheckups = { vm.openCheckups() },
                    )
                }
                val active = session
                if (active != null) {
                    item(key = "resume") {
                        ResumeCard(session = active, onResume = { vm.resumeWorkout() })
                    }
                }
                items(programs, key = { it.id }) { program ->
                    StarCard(
                        modifier = Modifier.fillMaxWidth().clickable { vm.openProgram(program.id) },
                    ) {
                        Column(Modifier.padding(14.dp)) {
                            Text(
                                program.name,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "${program.days.size} days · ${program.exerciseCount} exercises · ${program.setCount} sets",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "Updated ${formatTime(program.updatedAt)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showNew) {
        NewProgramDialog(
            onDismiss = { showNew = false },
            onCreate = { name, markdown ->
                showNew = false
                vm.createProgram(name, markdown)
            },
        )
    }
}

@Composable
private fun NewProgramDialog(onDismiss: () -> Unit, onCreate: (String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var markdown by remember { mutableStateOf("") }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val text = runCatching {
                context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }
            }.getOrNull()
            if (text != null) {
                markdown = text
                if (name.isBlank()) {
                    name = uri.lastPathSegment?.substringAfterLast('/')?.removeSuffix(".md") ?: ""
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New workout") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                OutlinedButton(onClick = { picker.launch(arrayOf("text/*", "*/*")) }) {
                    Text("Load .md file")
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = markdown,
                    onValueChange = { markdown = it },
                    label = { Text("Markdown (optional)") },
                    minLines = 3,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "Paste or load a markdown workout note to import sets, weights and notes. Leave empty for an empty program.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onCreate(name.trim(), markdown) }) { Text("Create") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailScreen(vm: StarReacherViewModel, id: String, snackbar: SnackbarHostState) {
    val program by vm.openProgram.collectAsState()
    val photos by vm.photos.collectAsState()
    val planBusy by vm.planBusy.collectAsState()
    val lastPlan by vm.lastPlan.collectAsState()
    var menuOpen by remember { mutableStateOf(false) }
    var renameOpen by remember { mutableStateOf(false) }
    var iterationOpen by remember { mutableStateOf(false) }
    var addExerciseFor by remember { mutableStateOf<String?>(null) }
    var editSet by remember { mutableStateOf<Pair<String, SetEntry>?>(null) }
    var editExercise by remember { mutableStateOf<Exercise?>(null) }
    var renameDay by remember { mutableStateOf<WorkoutDay?>(null) }
    var deleteDay by remember { mutableStateOf<WorkoutDay?>(null) }

    val p = program
    var selectedDayId by remember(p?.id) { mutableStateOf<String?>(null) }
    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            StarTopBar(
                title = {
                    Text(p?.name ?: "Workout", maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                navigationIcon = {
                    IconButton(onClick = { vm.backToList() }) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { vm.navigate(Screen.Chat) }) {
                        Icon(Icons.Default.Send, contentDescription = "AI coach")
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "More")
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("New AI iteration") },
                                leadingIcon = { Icon(Icons.Default.Refresh, null) },
                                onClick = { menuOpen = false; iterationOpen = true },
                            )
                            DropdownMenuItem(
                                text = { Text("Rename") },
                                leadingIcon = { Icon(Icons.Default.Edit, null) },
                                onClick = { menuOpen = false; renameOpen = true },
                            )
                            DropdownMenuItem(
                                text = { Text("Sync now") },
                                leadingIcon = { Icon(Icons.Default.Refresh, null) },
                                onClick = { menuOpen = false; vm.syncNow() },
                            )
                            DropdownMenuItem(
                                text = { Text("Delete") },
                                leadingIcon = { Icon(Icons.Default.Delete, null) },
                                onClick = { menuOpen = false; vm.deleteProgram(id) },
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        if (p == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text("Loading…")
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val plan = lastPlan
                if (plan != null && plan.programId == p.id) {
                    item(key = "plan") {
                        StarCard(Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        "AI iteration",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(plan.summary, style = MaterialTheme.typography.bodyMedium)
                                }
                                IconButton(onClick = { vm.clearLastPlan() }) {
                                    Icon(Icons.Default.Close, contentDescription = "Dismiss")
                                }
                            }
                        }
                    }
                }
                val days = p.days
                val activeDayId = selectedDayId?.takeIf { id -> days.any { it.id == id } }
                    ?: days.firstOrNull()?.id
                if (days.size > 1) {
                    item(key = "day-chips") {
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            days.forEach { day ->
                                FilterChip(
                                    selected = day.id == activeDayId,
                                    onClick = { selectedDayId = day.id },
                                    label = {
                                        Text(
                                            day.title.ifBlank { "Day" },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
                val activeDay = days.firstOrNull { it.id == activeDayId }
                if (activeDay != null) {
                    item(key = "day-${activeDay.id}") {
                        val activeIndex = days.indexOf(activeDay)
                        DayHeader(
                            day = activeDay,
                            index = activeIndex,
                            dayCount = days.size,
                            onStart = { vm.startWorkout(p.id, activeDay.id) },
                            onAddExercise = { addExerciseFor = activeDay.id },
                            onRename = { renameDay = activeDay },
                            onDelete = { deleteDay = activeDay },
                            onMoveUp = { vm.moveDay(activeIndex, activeIndex - 1) },
                            onMoveDown = { vm.moveDay(activeIndex, activeIndex + 1) },
                        )
                    }
                    items(activeDay.exercises, key = { it.id }) { exercise ->
                        ExerciseCard(
                            exercise = exercise,
                            onToggleSet = { setId -> vm.toggleSet(exercise.id, setId) },
                            onEditSet = { set -> editSet = exercise.id to set },
                            onEditExercise = { editExercise = exercise },
                            onSetCount = { count -> vm.setSetCount(exercise.id, count) },
                            onDelete = { vm.removeExercise(activeDay.id, exercise.id) },
                        )
                    }
                    item(key = "space-${activeDay.id}") { Spacer(Modifier.height(4.dp)) }
                }
                item(key = "add-day") {
                    OutlinedButton(
                        onClick = { vm.addDay() },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Add day") }
                }
            }
        }
    }

    if (renameOpen && p != null) {
        var newName by remember { mutableStateOf(p.name) }
        AlertDialog(
            onDismissRequest = { renameOpen = false },
            title = { Text("Rename program") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("Name") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.renameProgram(newName.trim().ifBlank { p.name })
                    renameOpen = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renameOpen = false }) { Text("Cancel") } },
        )
    }

    val dayBeingRenamed = renameDay
    if (dayBeingRenamed != null) {
        var dayTitle by remember(dayBeingRenamed.id) { mutableStateOf(dayBeingRenamed.title) }
        AlertDialog(
            onDismissRequest = { renameDay = null },
            title = { Text("Rename day") },
            text = {
                OutlinedTextField(
                    value = dayTitle,
                    onValueChange = { dayTitle = it },
                    label = { Text("Day name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.renameDay(dayBeingRenamed.id, dayTitle)
                    renameDay = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renameDay = null }) { Text("Cancel") } },
        )
    }

    val dayBeingDeleted = deleteDay
    if (dayBeingDeleted != null) {
        val name = dayBeingDeleted.title.ifBlank { "Day" }
        val exercises = dayBeingDeleted.exercises.size
        AlertDialog(
            onDismissRequest = { deleteDay = null },
            title = { Text("Delete day?") },
            text = {
                Text(
                    if (exercises == 0) {
                        "This removes the day $name."
                    } else {
                        "This removes the day $name and its " +
                            "$exercises exercise${if (exercises == 1) "" else "s"}."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteDay(dayBeingDeleted.id)
                    deleteDay = null
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleteDay = null }) { Text("Cancel") } },
        )
    }

    val dayForExercise = addExerciseFor
    if (dayForExercise != null) {
        var exName by remember { mutableStateOf("") }
        var exSets by remember { mutableStateOf(3) }
        var exScheme by remember { mutableStateOf("") }
        var exRest by remember { mutableStateOf("") }
        var exNotes by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { addExerciseFor = null },
            title = { Text("Add exercise") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    OutlinedTextField(
                        value = exName,
                        onValueChange = { exName = it },
                        label = { Text("Exercise name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    SetCountRow(label = "Sets", count = exSets, onChange = { exSets = it })
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = exScheme,
                            onValueChange = { exScheme = it },
                            label = { Text("Scheme (4×6-8)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = exRest,
                            onValueChange = { exRest = it },
                            label = { Text("Rest (2-3 min)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = exNotes,
                        onValueChange = { exNotes = it },
                        label = { Text("Notes (optional)") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (exName.isNotBlank()) {
                        vm.addExercise(
                            dayId = dayForExercise,
                            name = exName.trim(),
                            setCount = exSets,
                            scheme = exScheme,
                            rest = exRest,
                            notes = exNotes,
                        )
                    }
                    addExerciseFor = null
                }) { Text("Add") }
            },
            dismissButton = { TextButton(onClick = { addExerciseFor = null }) { Text("Cancel") } },
        )
    }

    val editing = editSet
    if (editing != null) {
        val (exerciseId, set) = editing
        var weight by remember { mutableStateOf(set.weight) }
        var reps by remember { mutableStateOf(set.reps) }
        var note by remember { mutableStateOf(set.note) }
        AlertDialog(
            onDismissRequest = { editSet = null },
            title = { Text(set.label.ifBlank { "Set" }) },
            text = {
                Column {
                    OutlinedTextField(
                        value = weight,
                        onValueChange = { weight = it },
                        label = { Text("Weight") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = reps,
                        onValueChange = { reps = it },
                        label = { Text("Reps") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("Note") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.updateSet(exerciseId, set.copy(weight = weight.trim(), reps = reps.trim(), note = note.trim()))
                    editSet = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editSet = null }) { Text("Cancel") } },
        )
    }

    val editingExercise = editExercise
    if (editingExercise != null) {
        var exName by remember(editingExercise.id) { mutableStateOf(editingExercise.name) }
        var exScheme by remember(editingExercise.id) { mutableStateOf(editingExercise.scheme) }
        var exRest by remember(editingExercise.id) { mutableStateOf(editingExercise.rest) }
        var exNotes by remember(editingExercise.id) { mutableStateOf(editingExercise.notes) }
        AlertDialog(
            onDismissRequest = { editExercise = null },
            title = { Text("Edit exercise") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    OutlinedTextField(
                        value = exName,
                        onValueChange = { exName = it },
                        label = { Text("Exercise name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = exScheme,
                            onValueChange = { exScheme = it },
                            label = { Text("Scheme") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = exRest,
                            onValueChange = { exRest = it },
                            label = { Text("Rest") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = exNotes,
                        onValueChange = { exNotes = it },
                        label = { Text("Notes") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.updateExercise(
                        editingExercise.id,
                        editingExercise.copy(
                            name = exName.trim().ifBlank { editingExercise.name },
                            scheme = exScheme.trim(),
                            rest = exRest.trim(),
                            notes = exNotes.trim(),
                        ),
                    )
                    editExercise = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editExercise = null }) { Text("Cancel") } },
        )
    }

    if (iterationOpen && p != null) {
        IterationDialog(
            programName = p.name,
            photoCount = photos.size,
            busy = planBusy,
            onDismiss = { iterationOpen = false },
            onRun = { note, includePhotos ->
                iterationOpen = false
                vm.planIteration(p.id, note, includePhotos)
            },
        )
    }
}

/** Compact −/+ stepper over an integer, used for the exercise set count. */
@Composable
private fun SetCountRow(label: String, count: Int, onChange: (Int) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(
                onClick = { onChange(count - 1) },
                enabled = count > 1,
            ) { Text("−") }
            Text(
                count.toString(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            TextButton(
                onClick = { onChange(count + 1) },
                enabled = count < 20,
            ) { Text("+") }
        }
    }
}

@Composable
private fun DayHeader(
    day: WorkoutDay,
    index: Int,
    dayCount: Int,
    onStart: () -> Unit,
    onAddExercise: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                day.title.ifBlank { "Day" },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onMoveUp, enabled = index > 0) {
                Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Move day up")
            }
            IconButton(onClick = onMoveDown, enabled = index < dayCount - 1) {
                Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Move day down")
            }
            IconButton(onClick = onRename) {
                Icon(Icons.Default.Edit, contentDescription = "Rename day")
            }
            IconButton(onClick = onDelete, enabled = dayCount > 1) {
                Icon(Icons.Default.Delete, contentDescription = "Delete day")
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (day.exercises.any { it.sets.isNotEmpty() }) {
                TextButton(onClick = onStart) { Text("Start") }
            }
            TextButton(onClick = onAddExercise) { Text("Add exercise") }
        }
    }
}

@Composable
private fun ExerciseCard(
    exercise: Exercise,
    onToggleSet: (String) -> Unit,
    onEditSet: (SetEntry) -> Unit,
    onEditExercise: () -> Unit,
    onSetCount: (Int) -> Unit,
    onDelete: () -> Unit,
) {
    StarCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        exercise.name.ifBlank { "Exercise" },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    val meta = listOfNotNull(
                        exercise.scheme.takeIf { it.isNotBlank() },
                        exercise.rest.takeIf { it.isNotBlank() }?.let { "Rest $it" },
                    ).joinToString(" · ")
                    if (meta.isNotBlank()) {
                        Text(
                            meta,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (exercise.notes.isNotBlank()) {
                        Text(
                            exercise.notes,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                IconButton(onClick = onEditExercise) {
                    Icon(Icons.Default.Edit, contentDescription = "Edit exercise")
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Close, contentDescription = "Remove exercise")
                }
            }
            Spacer(Modifier.height(4.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
            Spacer(Modifier.height(4.dp))
            exercise.sets.forEach { set ->
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { onEditSet(set) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = set.done, onCheckedChange = { onToggleSet(set.id) })
                    Column(Modifier.weight(1f).padding(vertical = 2.dp)) {
                        val parts = listOfNotNull(
                            set.label.takeIf { it.isNotBlank() },
                            set.weight.takeIf { it.isNotBlank() }?.let { formatWeight(it) },
                            set.reps.takeIf { it.isNotBlank() }?.let { "× $it" },
                        )
                        val main = if (parts.isEmpty()) "Tap to edit" else parts.joinToString(" ")
                        Text(main, style = MaterialTheme.typography.bodyMedium)
                        if (set.note.isNotBlank()) {
                            Text(
                                set.note,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(2.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                TextButton(
                    onClick = { onSetCount(exercise.sets.size - 1) },
                    enabled = exercise.sets.size > 1,
                ) { Text("− Set") }
                Text(
                    "${exercise.sets.size} set${if (exercise.sets.size == 1) "" else "s"}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(
                    onClick = { onSetCount(exercise.sets.size + 1) },
                    enabled = exercise.sets.size < 20,
                ) { Text("+ Set") }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsScreen(vm: StarReacherViewModel, snackbar: SnackbarHostState) {
    val settings by vm.settings.collectAsState()
    val syncState by vm.syncState.collectAsState()
    val lastSync by vm.lastSync.collectAsState()
    val updateInfo by vm.updateInfo.collectAsState()
    val updateBusy by vm.updateBusy.collectAsState()
    val updateStatus by vm.updateStatus.collectAsState()
    val aiModels by vm.aiModels.collectAsState()
    val modelsBusy by vm.modelsBusy.collectAsState()
    val modelsStatus by vm.modelsStatus.collectAsState()

    var draft by remember(settings) { mutableStateOf(settings) }
    var modelPickerOpen by remember { mutableStateOf(false) }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importData(uri)
    }

    // Fetch the endpoint's model list once when Settings opens, and fill in a blank model field.
    LaunchedEffect(Unit) {
        vm.autoFetchModelsIfNeeded()
    }
    LaunchedEffect(aiModels) {
        if (aiModels.isNotEmpty() && draft.aiModel.isBlank()) {
            draft = draft.copy(aiModel = aiModels.first().id)
        }
    }

    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            StarTopBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = { vm.navigate(Screen.Programs) }) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { vm.saveSettings(draft) }) {
                        Icon(Icons.Default.Check, contentDescription = "Save")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(14.dp),
        ) {
            Text("Backup server", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !draft.isSmb,
                    onClick = { draft = draft.copy(protocol = "FTP", port = if (draft.port == 445) 21 else draft.port) },
                    label = { Text("FTP") },
                )
                FilterChip(
                    selected = draft.isSmb,
                    onClick = { draft = draft.copy(protocol = "SMB", port = if (draft.port == 21) 445 else draft.port) },
                    label = { Text("SMB") },
                )
            }
            Spacer(Modifier.height(8.dp))

            OutlinedTextField(
                value = draft.host,
                onValueChange = { draft = draft.copy(host = it) },
                label = { Text("Host") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = draft.port.toString(),
                    onValueChange = { draft = draft.copy(port = it.toIntOrNull() ?: draft.port) },
                    label = { Text("Port") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.width(110.dp),
                )
                if (draft.isSmb) {
                    OutlinedTextField(
                        value = draft.share,
                        onValueChange = { draft = draft.copy(share = it) },
                        label = { Text("Share") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))

            OutlinedTextField(
                value = draft.remotePath,
                onValueChange = { draft = draft.copy(remotePath = it) },
                label = { Text("Remote path") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))

            OutlinedTextField(
                value = draft.username,
                onValueChange = { draft = draft.copy(username = it) },
                label = { Text("Username") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))

            OutlinedTextField(
                value = draft.password,
                onValueChange = { draft = draft.copy(password = it) },
                label = { Text("Password") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))

            if (!draft.isSmb) {
                SwitchRow("Passive mode", draft.passive) { draft = draft.copy(passive = it) }
                SwitchRow("Use TLS (FTPS)", draft.useTls) { draft = draft.copy(useTls = it) }
            }
            SwitchRow("Auto backup", draft.autoSync) { draft = draft.copy(autoSync = it) }
            SwitchRow("Ask before deleting from the server", draft.confirmRemoteDeletions) {
                draft = draft.copy(confirmRemoteDeletions = it)
            }

            OutlinedTextField(
                value = draft.syncIntervalMinutes.toString(),
                onValueChange = { draft = draft.copy(syncIntervalMinutes = it.toIntOrNull() ?: draft.syncIntervalMinutes) },
                label = { Text("Sync interval (minutes)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(16.dp))

            Text("Workout mode", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = draft.defaultRestSeconds.toString(),
                    onValueChange = { draft = draft.copy(defaultRestSeconds = it.toIntOrNull() ?: draft.defaultRestSeconds) },
                    label = { Text("Default rest (s)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = draft.transitionExtraSeconds.toString(),
                    onValueChange = { draft = draft.copy(transitionExtraSeconds = it.toIntOrNull() ?: draft.transitionExtraSeconds) },
                    label = { Text("Transition extra (s)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "Default rest is used when an exercise has no usable rest time. The transition extra is added on top when moving to a different exercise.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SwitchRow("Continue automatically when rest ends", draft.autoAdvanceRest) {
                draft = draft.copy(autoAdvanceRest = it)
            }
            SwitchRow("Rest timer notification", draft.restNotificationEnabled) {
                draft = draft.copy(restNotificationEnabled = it)
            }
            SwitchRow("Sound when rest ends", draft.restSoundEnabled) {
                draft = draft.copy(restSoundEnabled = it)
            }
            SwitchRow("Checkpoint sound when a set is done", draft.setSoundEnabled) {
                draft = draft.copy(setSoundEnabled = it)
            }
            SwitchRow("Announcer when a workout ends", draft.finishSoundEnabled) {
                draft = draft.copy(finishSoundEnabled = it)
            }
            Spacer(Modifier.height(16.dp))

            Text(
                "The device keeps its copy. Changes are backed up to the server, and if the server has a newer version of a file it is imported to the device. Passwords and AI keys are never uploaded.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { vm.saveSettings(draft) }) { Text("Save") }
                OutlinedButton(onClick = {
                    vm.saveSettings(draft)
                    vm.syncNow()
                }) { Text("Save & sync now") }
            }
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = { vm.exportData() }, modifier = Modifier.fillMaxWidth()) {
                Text("Export data (zip)")
            }
            Spacer(Modifier.height(6.dp))
            OutlinedButton(
                onClick = { importLauncher.launch(arrayOf("application/zip", "*/*")) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Import data from zip")
            }

            Spacer(Modifier.height(10.dp))
            val syncLine = buildString {
                val last = syncState.lastSyncAt
                if (last > 0) append("Last sync: ${formatTime(last)}") else append("Never synced")
                val s = lastSync
                if (s != null) append(" — ${if (s.ok) s.summary() else s.errors.first()}")
                else if (syncState.lastMessage.isNotBlank()) append(" — ${syncState.lastMessage}")
            }
            Text(syncLine, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

            Spacer(Modifier.height(20.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
            Spacer(Modifier.height(16.dp))

            Text("AI coach", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))

            OutlinedTextField(
                value = draft.aiBaseUrl,
                onValueChange = { draft = draft.copy(aiBaseUrl = it) },
                label = { Text("API base URL") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = draft.aiModel,
                onValueChange = { draft = draft.copy(aiModel = it) },
                label = { Text("Model") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { vm.fetchModels(draft.aiBaseUrl, draft.aiApiKey) },
                    enabled = !modelsBusy,
                ) { Text(if (modelsBusy) "Fetching…" else "Fetch models") }
                if (aiModels.isNotEmpty()) {
                    OutlinedButton(onClick = { modelPickerOpen = true }) { Text("Choose model") }
                }
            }
            if (modelsStatus.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    modelsStatus,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = draft.aiApiKey,
                onValueChange = { draft = draft.copy(aiApiKey = it) },
                label = { Text("API key") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "Any OpenAI-compatible endpoint works (e.g. Venice.ai). The model list is fetched from GET /models when this screen opens — *Fetch models* refreshes it — so you can pick a name instead of typing it. Typing still works. The key stays on this device.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            Text("Coach notes", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            SwitchRow("Suggest advice after sessions", draft.coachAdviceEnabled) {
                draft = draft.copy(coachAdviceEnabled = it)
            }
            OutlinedTextField(
                value = draft.coachAdviceEverySessions.toString(),
                onValueChange = { draft = draft.copy(coachAdviceEverySessions = it.toIntOrNull() ?: draft.coachAdviceEverySessions) },
                label = { Text("Coach advice every N sessions") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "After a workout finishes, the coach reviews that session and your recent history and leaves a short note. You can also ask for a note on any past session from History. Notes are stored with the session and sync with your backups.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(20.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
            Spacer(Modifier.height(16.dp))

            Text("Profile and goals", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(
                draft.profile.summary(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { vm.openProfile() }, modifier = Modifier.fillMaxWidth()) {
                Text("Open profile, weigh-ins and progress photos")
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "Used by the AI coach, the program planner and the cardio calorie estimate. The newest weigh-in wins, then a check-up, then the profile.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(20.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
            Spacer(Modifier.height(16.dp))

            ReminderSettingsSection(draft) { draft = it }

            Spacer(Modifier.height(20.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
            Spacer(Modifier.height(16.dp))

            Text("Updates", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(
                "Version ${BuildConfig.VERSION_NAME}. Releases are read from github.com/${Updater.REPO}.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            val info = updateInfo
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { vm.checkForUpdate() },
                    enabled = !updateBusy,
                ) { Text(if (updateBusy) "Checking…" else "Check for updates") }
                if (info != null) {
                    Button(
                        onClick = { vm.downloadAndInstallUpdate() },
                        enabled = !updateBusy,
                    ) { Text("Install ${info.version}") }
                }
            }
            Spacer(Modifier.height(8.dp))
            SwitchRow("Check for updates on app start", draft.autoCheckUpdates) {
                draft = draft.copy(autoCheckUpdates = it)
            }
            if (updateStatus.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    updateStatus,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (info != null && info.notes.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    info.notes.take(600),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (modelPickerOpen) {
        ModelPickerDialog(
            models = aiModels,
            current = draft.aiModel,
            onPick = { id ->
                draft = draft.copy(aiModel = id)
                modelPickerOpen = false
            },
            onDismiss = { modelPickerOpen = false },
        )
    }
}

/** Searchable list of the endpoint's models; tapping one fills in the model field. */
@Composable
private fun ModelPickerDialog(
    models: List<AiModelOption>,
    current: String,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(models, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) models else models.filter { it.id.lowercase().contains(q) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose a model") },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Search") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.height(320.dp)) {
                    items(filtered, key = { it.id }) { model ->
                        val selected = model.id == current
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPick(model.id) }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                model.id,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    if (filtered.isEmpty()) {
                        item {
                            Text(
                                "No models match \"${query.trim()}\".",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
fun ReminderSettingsSection(settings: AppSettings, onChange: (AppSettings) -> Unit) {
    Column {
        Text("Reminders", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        SwitchRow("Check-up reminder", settings.checkupReminderEnabled) {
            onChange(settings.copy(checkupReminderEnabled = it))
        }
        OutlinedTextField(
            value = settings.checkupReminderEveryDays.toString(),
            onValueChange = { onChange(settings.copy(checkupReminderEveryDays = it.toIntOrNull() ?: settings.checkupReminderEveryDays)) },
            label = { Text("Check-up reminder every N days") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        SwitchRow("Weigh-in reminder", settings.weighInReminderEnabled) {
            onChange(settings.copy(weighInReminderEnabled = it))
        }
        OutlinedTextField(
            value = settings.weighInReminderEveryDays.toString(),
            onValueChange = { onChange(settings.copy(weighInReminderEveryDays = it.toIntOrNull() ?: settings.weighInReminderEveryDays)) },
            label = { Text("Weigh-in reminder every N days") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        SwitchRow("Gym day reminder", settings.gymReminderEnabled) {
            onChange(settings.copy(gymReminderEnabled = it))
        }
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val dayLabels = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
            (1..7).forEachIndexed { index, day ->
                FilterChip(
                    selected = settings.gymReminderDays.contains(day),
                    onClick = {
                        val days = if (settings.gymReminderDays.contains(day)) {
                            settings.gymReminderDays - day
                        } else {
                            (settings.gymReminderDays + day).sorted()
                        }
                        onChange(settings.copy(gymReminderDays = days))
                    },
                    label = { Text(dayLabels[index]) },
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = settings.gymReminderHour.toString(),
                onValueChange = { onChange(settings.copy(gymReminderHour = (it.toIntOrNull() ?: settings.gymReminderHour).coerceIn(0, 23))) },
                label = { Text("Hour") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = settings.gymReminderMinute.toString(),
                onValueChange = { onChange(settings.copy(gymReminderMinute = (it.toIntOrNull() ?: settings.gymReminderMinute).coerceIn(0, 59))) },
                label = { Text("Minute") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            "A notification fires on each selected gym day; with no days picked it reminds you every day. Check-up and weigh-in reminders repeat until you log one.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        SwitchRow("Log-food reminder", settings.dietReminderEnabled) {
            onChange(settings.copy(dietReminderEnabled = it))
        }
        OutlinedTextField(
            value = settings.dietReminderHour.toString(),
            onValueChange = { onChange(settings.copy(dietReminderHour = (it.toIntOrNull() ?: settings.dietReminderHour).coerceIn(0, 23))) },
            label = { Text("Reminder hour (0-23)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "Fires once at the chosen hour if the day isn't marked logged. Silent when you've marked it.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        Text("Nutrition targets", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = settings.calorieTarget.toString(),
                onValueChange = { onChange(settings.copy(calorieTarget = it.toIntOrNull() ?: settings.calorieTarget)) },
                label = { Text("Calories") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = settings.proteinTargetGrams.toString(),
                onValueChange = { onChange(settings.copy(proteinTargetGrams = it.toIntOrNull() ?: settings.proteinTargetGrams)) },
                label = { Text("Protein g") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = settings.carbsTargetGrams.toString(),
                onValueChange = { onChange(settings.copy(carbsTargetGrams = it.toIntOrNull() ?: settings.carbsTargetGrams)) },
                label = { Text("Carbs g") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = settings.fatTargetGrams.toString(),
                onValueChange = { onChange(settings.copy(fatTargetGrams = it.toIntOrNull() ?: settings.fatTargetGrams)) },
                label = { Text("Fat g") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            "Daily targets shown on the Nutrition screen. 0 hides the progress bar.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatScreen(vm: StarReacherViewModel, snackbar: SnackbarHostState) {
    val chat by vm.chat.collectAsState()
    val busy by vm.busy.collectAsState()
    val programs by vm.programs.collectAsState()
    val selectedId by vm.selectedProgramId.collectAsState()
    var input by remember { mutableStateOf("") }


    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            StarTopBar(
                title = {
                    Column {
                        Text("AI coach")
                        val selected = programs.firstOrNull { it.id == selectedId } ?: programs.firstOrNull()
                        Text(
                            if (selected != null) "Editing: ${selected.name}" else "No program selected",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { vm.navigate(Screen.Programs) }) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { vm.clearChat() }) {
                        Icon(Icons.Default.Delete, contentDescription = "Clear chat")
                    }
                },
            )
        },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surface) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        placeholder = { Text("Ask for changes…") },
                        modifier = Modifier.weight(1f),
                        maxLines = 4,
                    )
                    Spacer(Modifier.width(6.dp))
                    IconButton(
                        enabled = busy == null && input.isNotBlank(),
                        onClick = {
                            val text = input.trim()
                            input = ""
                            vm.sendAgent(text)
                        },
                    ) {
                        Icon(Icons.Default.Send, contentDescription = "Send")
                    }
                }
            }
        },
    ) { padding ->
        if (chat.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(padding).padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("Ask the coach", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    "Try: \"Swap Romanian deadlifts for leg curls and drop front squat to 4×6\", or paste a markdown workout and ask me to import it.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(chat) { item ->
                    val isUser = item.role == "user"
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
                    ) {
                        Surface(
                            color = if (isUser) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceVariant,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth(0.9f),
                        ) {
                            Text(
                                item.text,
                                modifier = Modifier.padding(10.dp),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Appends " lbs" only for bare numeric weights; leaves "160lbs", "BW", "plate10" etc. alone. */
private fun formatWeight(weight: String): String {
    val w = weight.trim()
    val numeric = Regex("""^~?\d+(?:\.\d+)?(?:\s*[-–]\s*\d+)?$""").matches(w)
    return if (numeric) "$w lbs" else w
}

private fun formatTime(millis: Long): String =
    SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(millis))

private fun formatDay(millis: Long): String =
    SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(millis))
