package com.starreacher.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.starreacher.app.data.DayLog
import com.starreacher.app.data.DayTotals
import com.starreacher.app.data.DiaryEntry
import com.starreacher.app.data.DietCalc
import com.starreacher.app.data.Food
import com.starreacher.app.data.HealthCalc
import com.starreacher.app.data.WeighIn
import java.util.Locale

/**
 * Beta nutrition tracker: a food library plus a daily diary with calorie and protein targets.
 * A scanned barcode that matches a saved food logs it straight away; an unknown code opens the
 * add-food dialog prefilled with the code so it can be saved to the library. Typing in the search
 * box queries the library first and OpenFoodFacts automatically; an empty box lists the last five
 * foods that were logged.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DietScreen(vm: StarReacherViewModel, snackbar: SnackbarHostState) {
    val foods by vm.foods.collectAsState()
    val diary by vm.diary.collectAsState()
    val settings by vm.settings.collectAsState()
    val checkups by vm.checkups.collectAsState()
    val weighIns by vm.weighIns.collectAsState()

    val scanPrefill by vm.scanPrefill.collectAsState()
    val remoteFoods by vm.remoteFoods.collectAsState()
    val foodBusy by vm.foodBusy.collectAsState()
    val pendingLog by vm.pendingLog.collectAsState()

    var query by remember { mutableStateOf("") }
    var addOpen by remember { mutableStateOf(false) }
    var logFor by remember { mutableStateOf<Food?>(null) }
    // True when the pending food came from OpenFoodFacts and must be saved to the library on log.
    var saveOnLog by remember { mutableStateOf(false) }
    var editFor by remember { mutableStateOf<DiaryEntry?>(null) }
    var targetsOpen by remember { mutableStateOf(false) }
    var heatZoom by remember { mutableStateOf(HeatZoom.WEEK) }
    var heatDay by remember { mutableStateOf<String?>(null) }
    var selectedDay by remember { mutableStateOf(DietCalc.todayKey()) }
    var calendarOpen by remember { mutableStateOf(false) }
    val dayLogs by vm.dayLogs.collectAsState()

    LaunchedEffect(Unit) { vm.clearRemoteFoods() }
    LaunchedEffect(scanPrefill) {
        if (!scanPrefill.isNullOrBlank()) addOpen = true
    }
    // A scanned barcode opens the same quantity dialog as a search hit.
    LaunchedEffect(pendingLog) {
        pendingLog?.let { pending ->
            saveOnLog = pending.saveToLibrary
            logFor = pending.food
            vm.clearPendingLog()
        }
    }
    // OpenFoodFacts is searched as the query changes; the ViewModel debounces and cancels stale calls.
    LaunchedEffect(query) { vm.searchOpenFoodFacts(query) }

    // Entries for the day in view. Defaults to today; the stepper moves it so a missed meal
    // can still be back-filled onto the right calendar day.
    val todayDayKey = DietCalc.todayKey()
    val viewingToday = selectedDay == todayDayKey
    val today = remember(diary, selectedDay) {
        diary.filter { DietCalc.dayKey(it.at) == selectedDay }.sortedByDescending { it.at }
    }
    val totals = remember(today) { DietCalc.totals(today) }
    val recents = remember(diary, foods) { DietCalc.recentFoods(diary, foods, 5) }
    val filtered = remember(foods, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) {
            emptyList()
        } else {
            foods.filter {
                it.name.lowercase().contains(q) ||
                    it.brand.lowercase().contains(q) ||
                    it.barcode.contains(q)
            }
        }
    }
    val baseline = remember(settings, checkups, weighIns) {
        HealthCalc.resolve(settings.profile, checkups, weighIns)
    }
    val suggested = remember(baseline, settings.profile) {
        DietCalc.suggestCalorieTarget(
            weightKg = baseline.weightKg,
            heightCm = baseline.heightCm,
            goal = settings.profile.goal,
            profileGoalWeightKg = HealthCalc.parseKg(settings.profile.goalWeight),
        )
    }

    val scanLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
        result.contents?.takeIf { it.isNotBlank() }?.let { vm.scanBarcode(it) }
    }

    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = { StarBottomBar(vm, Screen.Diet) },
        topBar = {
            StarTopBar(
                title = { Text("Nutrition (beta)") },
                actions = {
                    TextButton(onClick = {
                        scanLauncher.launch(
                            ScanOptions()
                                .setPrompt("Scan a food barcode")
                                .setCaptureActivity(PortraitCaptureActivity::class.java)
                                .setOrientationLocked(false),
                        )
                    }) { Text("Scan") }
                    IconButton(onClick = { vm.clearScanPrefill(); addOpen = true }) {
                        Icon(Icons.Default.Add, contentDescription = "Add food")
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).imePadding(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "today") {
                StarCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            IconButton(
                                onClick = { selectedDay = DietCalc.shiftDayKey(selectedDay, -1) },
                            ) {
                                Icon(Icons.Default.KeyboardArrowLeft, contentDescription = "Previous day")
                            }
                            Text(
                                DietCalc.dayLabel(selectedDay) + "  ▾",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .weight(1f)
                                    .pointerInput(selectedDay, todayDayKey) {
                                        var dragTotal = 0f
                                        detectHorizontalDragGestures(
                                            onDragStart = { dragTotal = 0f },
                                            onDragEnd = {
                                                // Swipe left = next day, swipe right = previous day.
                                                if (dragTotal > 60f) {
                                                    selectedDay = DietCalc.shiftDayKey(selectedDay, -1)
                                                } else if (dragTotal < -60f && selectedDay < todayDayKey) {
                                                    selectedDay = DietCalc.shiftDayKey(selectedDay, 1)
                                                }
                                                dragTotal = 0f
                                            },
                                            onHorizontalDrag = { _, dragAmount -> dragTotal += dragAmount },
                                        )
                                    }
                                    .clickable { calendarOpen = true },
                            )
                            if (!viewingToday) {
                                TextButton(onClick = { selectedDay = todayDayKey }) { Text("Today") }
                            }
                            IconButton(
                                onClick = { selectedDay = DietCalc.shiftDayKey(selectedDay, 1) },
                                enabled = !viewingToday,
                            ) {
                                Icon(Icons.Default.KeyboardArrowRight, contentDescription = "Next day")
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        val target = settings.calorieTarget
                        Text(
                            if (target > 0) {
                                String.format(Locale.US, "%.0f / %d kcal", totals.kcal, target)
                            } else {
                                String.format(Locale.US, "%.0f kcal", totals.kcal)
                            },
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (target > 0) {
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { (totals.kcal / target.toDouble()).toFloat().coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().height(8.dp),
                            )
                        }
                        val dayLogged = dayLogs.any { it.dayKey == selectedDay && it.logged }
                        val dayWord = if (viewingToday) "Today" else DietCalc.dayLabel(selectedDay)
                        Spacer(Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (dayLogged) "$dayWord is marked logged" else "$dayWord isn't marked logged yet",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (dayLogged) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = {
                                if (dayLogged) vm.unmarkDayLogged(selectedDay) else vm.markDayLogged(selectedDay)
                            }) { Text(if (dayLogged) "Unmark" else "Mark logged") }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            MacroCell("Protein", totals.proteinG, settings.proteinTargetGrams)
                            MacroCell("Carbs", totals.carbsG, settings.carbsTargetGrams)
                            MacroCell("Fat", totals.fatG, settings.fatTargetGrams)
                        }
                        if (settings.proteinTargetGrams > 0 || settings.carbsTargetGrams > 0 || settings.fatTargetGrams > 0) {
                            Spacer(Modifier.height(8.dp))
                            MacroBar("Protein", totals.proteinG, settings.proteinTargetGrams)
                            Spacer(Modifier.height(4.dp))
                            MacroBar("Carbs", totals.carbsG, settings.carbsTargetGrams)
                            Spacer(Modifier.height(4.dp))
                            MacroBar("Fat", totals.fatG, settings.fatTargetGrams)
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { targetsOpen = true }) { Text("Targets") }
                            if (suggested != null && settings.calorieTarget <= 0) {
                                OutlinedButton(onClick = {
                                    vm.saveTargets(suggested, settings.proteinTargetGrams)
                                }) {
                                    Text("Use suggested $suggested kcal")
                                }
                            }
                        }
                        if (suggested != null) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "Suggested target $suggested kcal from your weight, height and goal. Beta maths — adjust as needed.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            if (today.isNotEmpty()) {
                item(key = "today-head") {
                    Text(
                        if (viewingToday) "Logged today" else "Logged " + DietCalc.dayLabel(selectedDay),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                itemsIndexed(today, key = { _, entry -> entry.id }) { index, entry ->
                    val accent = entryAccents[index % entryAccents.size]
                    StarCard(
                        Modifier.fillMaxWidth().clickable { editFor = entry },
                        accent = accent,
                    ) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .width(4.dp)
                                    .height(40.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(accent),
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    entry.name.ifBlank { "Food" },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    String.format(
                                        Locale.US,
                                        "%.1f serving%s · %.0f kcal · P %.0f C %.0f F %.0f",
                                        entry.servings,
                                        if (entry.servings == 1.0) "" else "s",
                                        entry.kcal,
                                        entry.proteinG,
                                        entry.carbsG,
                                        entry.fatG,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = { vm.deleteDiaryEntry(entry.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Remove")
                            }
                        }
                    }
                }
            }

            item(key = "heatmap") {
                HeatmapCard(
                    diary = diary,
                    target = settings.calorieTarget,
                    dayLogs = dayLogs,
                    zoom = heatZoom,
                    onZoomChange = { heatZoom = it },
                    onPickDay = { heatDay = it },
                )
            }

            item(key = "library-head") {
                Text(
                    if (query.isBlank()) "Recent foods" else "Food library",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            item(key = "search") {
                Column {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text("Search foods or barcode") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        when {
                            foodBusy -> "Searching OpenFoodFacts…"
                            query.isBlank() -> "Your last 5 foods. Type to search your library and OpenFoodFacts."
                            else -> "Saved foods first, then OpenFoodFacts."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (query.isBlank()) {
                if (recents.isEmpty()) {
                    item(key = "empty") {
                        Text(
                            "No foods yet. Tap + to add one, or scan a barcode to build your library.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    items(recents, key = { "recent-${it.id}" }) { food ->
                        FoodRow(
                            food = food,
                            onClick = {
                                saveOnLog = false
                                logFor = food
                            },
                            onDelete = if (foods.any { it.id == food.id }) {
                                { vm.deleteFood(food.id) }
                            } else {
                                null
                            },
                        )
                    }
                }
            } else {
                if (filtered.isEmpty()) {
                    item(key = "empty") {
                        Text(
                            if (foodBusy) "Looking for \"${query.trim()}\"…"
                            else "No saved foods match \"${query.trim()}\".",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    items(filtered, key = { it.id }) { food ->
                        FoodRow(
                            food = food,
                            onClick = {
                                saveOnLog = false
                                logFor = food
                            },
                            onDelete = { vm.deleteFood(food.id) },
                        )
                    }
                }
                val hits = remoteFoods
                if (!hits.isNullOrEmpty()) {
                    item(key = "off-head") {
                        Text(
                            "OpenFoodFacts results",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    items(hits.size, key = { "off-$it" }) { index ->
                        val food = hits[index]
                        FoodRow(
                            food = food,
                            onClick = {
                                saveOnLog = true
                                logFor = food
                            },
                            onDelete = null,
                            actionLabel = "Log",
                        )
                    }
                }
            }
            item(key = "space") { Spacer(Modifier.height(8.dp)) }
        }
    }

    val logging = logFor
    if (logging != null) {
        var servings by remember(logging.id) { mutableStateOf("1") }
        var grams by remember(logging.id) {
            mutableStateOf(
                if (logging.servingGrams > 0.0)
                    String.format(Locale.US, "%.0f", logging.servingGrams)
                else "",
            )
        }
        val hasGrams = logging.servingGrams > 0.0
        val hasVolume = logging.volumeMl > 0.0
        val servingsValue = DietCalc.parseNumber(servings)
        val gramsValue = DietCalc.parseNumber(grams)
        val effectiveServings = when {
            hasGrams && gramsValue != null && gramsValue > 0.0 ->
                DietCalc.gramsToServings(logging, gramsValue)
            servingsValue != null && servingsValue > 0.0 -> servingsValue
            else -> 0.0
        }
        AlertDialog(
            onDismissRequest = {
                saveOnLog = false
                logFor = null
            },
            title = { Text(logging.name.ifBlank { "Food" }) },
            text = {
                Column {
                    Text(
                        "${logging.servingLabel.ifBlank { "1 serving" }} · " +
                            String.format(Locale.US, "%.0f kcal", logging.kcal),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = servings,
                        onValueChange = {
                            servings = it
                            val s = DietCalc.parseNumber(it) ?: 0.0
                            grams = if (hasGrams && s > 0.0)
                                String.format(Locale.US, "%.0f", DietCalc.servingsToGrams(logging, s))
                            else ""
                        },
                        label = { Text("Servings") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (hasGrams) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = grams,
                            onValueChange = {
                                grams = it
                                val g = DietCalc.parseNumber(it) ?: 0.0
                                servings = if (g > 0.0)
                                    String.format(Locale.US, "%.2f", DietCalc.gramsToServings(logging, g))
                                else ""
                            },
                            label = { Text("Grams") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (hasVolume) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            String.format(Locale.US, "Volume: %.0f ml", logging.volumeMl),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    val addKcal = logging.kcal * effectiveServings
                    val addProtein = logging.proteinG * effectiveServings
                    val addCarbs = logging.carbsG * effectiveServings
                    val addFat = logging.fatG * effectiveServings
                    Spacer(Modifier.height(12.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f))
                            .padding(10.dp),
                    ) {
                        Column {
                            Text(
                                if (effectiveServings > 0.0) String.format(Locale.US, "Adds %.0f kcal", addKcal)
                                else "Enter an amount",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            if (effectiveServings > 0.0) {
                                Text(
                                    String.format(Locale.US, "P %.0f C %.0f F %.0f g", addProtein, addCarbs, addFat),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                val target = settings.calorieTarget
                                val newTotal = totals.kcal + addKcal
                                Text(
                                    if (target > 0) String.format(Locale.US, "Day total %.0f / %d kcal", newTotal, target)
                                    else String.format(Locale.US, "Day total %.0f kcal", newTotal),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = effectiveServings > 0.0,
                    onClick = {
                        if (saveOnLog) {
                            vm.acceptRemoteFood(logging, effectiveServings, selectedDay)
                        } else {
                            vm.logFood(logging, effectiveServings, selectedDay)
                        }
                        saveOnLog = false
                        logFor = null
                    },
                ) { Text("Log") }
            },
            dismissButton = {
                TextButton(onClick = {
                    saveOnLog = false
                    logFor = null
                }) { Text("Cancel") }
            },
        )
    }

    val editing = editFor
    if (editing != null) {
        EditEntryDialog(
            entry = editing,
            dayTotalKcal = totals.kcal,
            target = settings.calorieTarget,
            onDismiss = { editFor = null },
            onSave = { servings ->
                vm.updateDiaryEntry(editing, servings)
                editFor = null
            },
        )
    }

    if (addOpen) {
        FoodDialog(
            initialBarcode = scanPrefill.orEmpty(),
            onDismiss = {
                addOpen = false
                vm.clearScanPrefill()
            },
            onSave = { food ->
                vm.saveFood(food)
                addOpen = false
                vm.clearScanPrefill()
            },
        )
    }

    if (targetsOpen) {
        var kcal by remember(settings.calorieTarget) { mutableStateOf(settings.calorieTarget.toString()) }
        var protein by remember(settings.proteinTargetGrams) {
            mutableStateOf(settings.proteinTargetGrams.toString())
        }
        var carbs by remember(settings.carbsTargetGrams) {
            mutableStateOf(settings.carbsTargetGrams.toString())
        }
        var fat by remember(settings.fatTargetGrams) {
            mutableStateOf(settings.fatTargetGrams.toString())
        }
        AlertDialog(
            onDismissRequest = { targetsOpen = false },
            title = { Text("Daily targets") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    OutlinedTextField(
                        value = kcal,
                        onValueChange = { kcal = it.filter { c -> c.isDigit() }.take(5) },
                        label = { Text("Calories (kcal)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = protein,
                        onValueChange = { protein = it.filter { c -> c.isDigit() }.take(4) },
                        label = { Text("Protein (g)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = carbs,
                        onValueChange = { carbs = it.filter { c -> c.isDigit() }.take(4) },
                        label = { Text("Carbs (g)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = fat,
                        onValueChange = { fat = it.filter { c -> c.isDigit() }.take(4) },
                        label = { Text("Fat (g)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.saveTargets(
                        kcal.toIntOrNull() ?: 0,
                        protein.toIntOrNull() ?: 0,
                        carbs.toIntOrNull() ?: 0,
                        fat.toIntOrNull() ?: 0,
                    )
                    targetsOpen = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { targetsOpen = false }) { Text("Cancel") } },
        )
    }

    if (calendarOpen) {
        DayCalendarDialog(
            selectedDay = selectedDay,
            totalsByDay = remember(diary) { DietCalc.totalsByDay(diary) },
            loggedDays = remember(dayLogs) { DietCalc.loggedDayKeys(dayLogs) },
            onPick = {
                selectedDay = it
                calendarOpen = false
            },
            onDismiss = { calendarOpen = false },
        )
    }

    val picked = heatDay
    if (picked != null) {
        val dayEntries = diary.filter { DietCalc.dayKey(it.at) == picked }
        val kcal = dayEntries.sumOf { it.kcal }
        val protein = dayEntries.sumOf { it.proteinG }
        val logged = dayLogs.any { it.dayKey == picked && it.logged }
        val dayMillis = remember(picked) {
            runCatching {
                java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(picked)?.time
            }.getOrNull()
        }
        val nearestWeight = dayMillis?.let { ms ->
            weighIns.minByOrNull { Math.abs(it.at - ms) }
                ?.takeIf { Math.abs(it.at - ms) <= 3L * 86_400_000L }
                ?.weight
        }
        AlertDialog(
            onDismissRequest = { heatDay = null },
            title = { Text(picked) },
            text = {
                Column {
                    Text(
                        String.format(Locale.US, "%.0f kcal", kcal),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        String.format(
                            Locale.US,
                            "Protein %.0f g · %d entr%s",
                            protein,
                            dayEntries.size,
                            if (dayEntries.size == 1) "y" else "ies",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!nearestWeight.isNullOrBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Weight: $nearestWeight",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (logged) "Marked logged — counts toward your timeline."
                        else "Not marked logged — skipped in your timeline.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = {
                        if (logged) vm.unmarkDayLogged(picked) else vm.markDayLogged(picked)
                    }) {
                        Text(if (logged) "Unmark this day" else "Mark this day logged")
                    }
                }
            },
            confirmButton = { TextButton(onClick = { heatDay = null }) { Text("Close") } },
        )
    }
}

@Composable
private fun MacroCell(label: String, grams: Double, target: Int) {
    Column {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            if (target > 0) String.format(Locale.US, "%.0f / %d g", grams, target)
            else String.format(Locale.US, "%.0f g", grams),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun MacroBar(label: String, grams: Double, target: Int) {
    if (target <= 0) return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(48.dp),
        )
        LinearProgressIndicator(
            progress = { (grams / target.toDouble()).toFloat().coerceIn(0f, 1f) },
            modifier = Modifier.weight(1f).height(6.dp),
        )
        Text(
            String.format(Locale.US, "%.0f/%d", grams, target),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(56.dp),
        )
    }
}

@Composable
private fun FoodDialog(
    initialBarcode: String,
    onDismiss: () -> Unit,
    onSave: (Food) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var brand by remember { mutableStateOf("") }
    var barcode by remember(initialBarcode) { mutableStateOf(initialBarcode) }
    var serving by remember { mutableStateOf("100 g") }
    var kcal by remember { mutableStateOf("") }
    var protein by remember { mutableStateOf("") }
    var carbs by remember { mutableStateOf("") }
    var fat by remember { mutableStateOf("") }
    val servingMeasure = remember(serving) { DietCalc.parseServing(serving.trim()) }
    val hasMeasure = servingMeasure.first > 0.0 || servingMeasure.second > 0.0
    val ready = name.isNotBlank() && hasMeasure && (DietCalc.parseNumber(kcal) ?: 0.0) > 0.0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add food") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = brand,
                        onValueChange = { brand = it },
                        label = { Text("Brand") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = serving,
                        onValueChange = { serving = it },
                        label = { Text("Serving (g or ml)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        isError = serving.isNotBlank() && !hasMeasure,
                    )
                }
                if (serving.isNotBlank() && !hasMeasure) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Enter a weight (e.g. 100 g) or volume (e.g. 250 ml) so servings can convert to grams.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = barcode,
                    onValueChange = { barcode = it },
                    label = { Text("Barcode (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = kcal,
                    onValueChange = { kcal = it },
                    label = { Text("Calories") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = protein,
                        onValueChange = { protein = it },
                        label = { Text("Protein") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = carbs,
                        onValueChange = { carbs = it },
                        label = { Text("Carbs") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = fat,
                        onValueChange = { fat = it },
                        label = { Text("Fat") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = ready,
                onClick = {
                    onSave(
                        Food(
                            name = name.trim(),
                            brand = brand.trim(),
                            barcode = barcode.trim(),
                            servingLabel = serving.trim().ifBlank { "1 serving" },
                            kcal = DietCalc.parseNumber(kcal) ?: 0.0,
                            proteinG = DietCalc.parseNumber(protein) ?: 0.0,
                            carbsG = DietCalc.parseNumber(carbs) ?: 0.0,
                            fatG = DietCalc.parseNumber(fat) ?: 0.0,
                            servingGrams = servingMeasure.first,
                            volumeMl = servingMeasure.second,
                        ),
                    )
                },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun FoodRow(
    food: Food,
    onClick: () -> Unit,
    onDelete: (() -> Unit)?,
    actionLabel: String? = null,
) {
    StarCard(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    food.name.ifBlank { "Food" },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    listOfNotNull(
                        food.brand.takeIf { it.isNotBlank() },
                        food.servingLabel.takeIf { it.isNotBlank() },
                        String.format(Locale.US, "%.0f kcal", food.kcal),
                        String.format(
                            Locale.US,
                            "P %.0f C %.0f F %.0f",
                            food.proteinG,
                            food.carbsG,
                            food.fatG,
                        ),
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            when {
                onDelete != null -> IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete food")
                }
                actionLabel != null -> Text(
                    actionLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
        }
    }
}

/**
 * Edit the amount of an already-logged entry. Values are re-scaled from the entry's own snapshot
 * (servings, label, serving weight), so it still works after the library food was edited or
 * deleted. Servings and grams stay in sync exactly as they do when logging a new food.
 */
@Composable
private fun EditEntryDialog(
    entry: DiaryEntry,
    dayTotalKcal: Double,
    target: Int,
    onDismiss: () -> Unit,
    onSave: (Double) -> Unit,
) {
    fun fmt(v: Double): String =
        if (v == v.toLong().toDouble()) v.toLong().toString()
        else String.format(Locale.US, "%.2f", v).trimEnd('0').trimEnd('.')

    val hasGrams = entry.servingGrams > 0.0
    val base = entry.servings.takeIf { it > 0.0 } ?: 1.0
    val kcalPerServing = entry.kcal / base
    var servings by remember(entry.id) { mutableStateOf(fmt(entry.servings)) }
    var grams by remember(entry.id) {
        mutableStateOf(if (hasGrams) fmt(DietCalc.entryGrams(entry, entry.servings)) else "")
    }
    val servingsValue = DietCalc.parseNumber(servings)
    val gramsValue = DietCalc.parseNumber(grams)
    val effectiveServings = when {
        hasGrams && gramsValue != null && gramsValue > 0.0 ->
            DietCalc.entryServingsForGrams(entry, gramsValue)
        servingsValue != null && servingsValue > 0.0 -> servingsValue
        else -> 0.0
    }
    val updated = if (effectiveServings > 0.0) DietCalc.rescale(entry, effectiveServings) else null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(entry.name.ifBlank { "Food" }) },
        text = {
            Column {
                Text(
                    String.format(
                        Locale.US,
                        "%s · %.0f kcal per serving",
                        entry.servingLabel.ifBlank { "1 serving" },
                        kcalPerServing,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = servings,
                    onValueChange = {
                        servings = it
                        val s = DietCalc.parseNumber(it) ?: 0.0
                        grams = if (hasGrams && s > 0.0)
                            String.format(Locale.US, "%.0f", DietCalc.entryGrams(entry, s))
                        else ""
                    },
                    label = { Text("Servings") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (hasGrams) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = grams,
                        onValueChange = {
                            grams = it
                            val g = DietCalc.parseNumber(it) ?: 0.0
                            servings = if (g > 0.0)
                                String.format(Locale.US, "%.2f", DietCalc.entryServingsForGrams(entry, g))
                            else ""
                        },
                        label = { Text("Grams") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(Modifier.height(12.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f))
                        .padding(10.dp),
                ) {
                    Column {
                        if (updated != null) {
                            Text(
                                String.format(
                                    Locale.US,
                                    "%.0f kcal -> %.0f kcal",
                                    entry.kcal,
                                    updated.kcal,
                                ),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                String.format(
                                    Locale.US,
                                    "P %.0f C %.0f F %.0f g",
                                    updated.proteinG,
                                    updated.carbsG,
                                    updated.fatG,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            val newDayTotal = dayTotalKcal - entry.kcal + updated.kcal
                            Text(
                                if (target > 0) String.format(Locale.US, "Day total %.0f / %d kcal", newDayTotal, target)
                                else String.format(Locale.US, "Day total %.0f kcal", newDayTotal),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            Text(
                                "Enter an amount",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = effectiveServings > 0.0,
                onClick = { onSave(effectiveServings) },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// Accent colours cycled across the logged-food cards so neighbouring entries read as separate
// items instead of one long list. Tuned to sit on the navy StarCard without clashing with the
// starlight primary.
private val entryAccents: List<Color> = listOf(
    Starlight,
    StarBlue,
    Nebula,
    Color(0xFF7FD8A6),
    Color(0xFFFF9E7F),
)

/**
 * Month calendar used by the date picker at the top of the Nutrition screen. Each day cell is
 * colour-coded: green when the day is marked fully logged, yellow when it has at least one diary
 * entry but is not marked logged, and the default surface colour when it is empty. Days with food
 * also show their kcal and protein inline. Tapping a day loads it into the diary view.
 */
@Composable
private fun DayCalendarDialog(
    selectedDay: String,
    totalsByDay: Map<String, DayTotals>,
    loggedDays: Set<String>,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val todayKey = remember { DietCalc.todayKey() }
    val selectedMs = remember(selectedDay) { DietCalc.parseDayKey(selectedDay) ?: System.currentTimeMillis() }
    var monthAnchor by remember(selectedDay) { mutableStateOf(DietCalc.startOfMonth(selectedMs)) }
    val monthKeys = remember(monthAnchor) {
        val start = monthAnchor
        val c = java.util.Calendar.getInstance().apply {
            timeInMillis = start
            add(java.util.Calendar.MONTH, 1)
            add(java.util.Calendar.DAY_OF_YEAR, -1)
        }
        DietCalc.dayKeyRange(start, c.timeInMillis)
    }
    val leadingBlanks = remember(monthKeys) {
        monthKeys.firstOrNull()?.let { DietCalc.parseDayKey(it) }?.let { DietCalc.mondayIndex(it) } ?: 0
    }
    val monthTitle = remember(monthAnchor) {
        DietCalc.formatDay(DietCalc.dayKey(monthAnchor), "MMMM yyyy")
    }
    val defaultCell = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
    val entryCell = Color(0xFFF2C879).copy(alpha = 0.35f)
    val loggedCell = Color(0xFF2E7D32).copy(alpha = 0.75f)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                IconButton(onClick = { monthAnchor = DietCalc.monthStartPlus(monthAnchor, -1) }) {
                    Icon(Icons.Default.KeyboardArrowLeft, contentDescription = "Previous month")
                }
                Text(
                    monthTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                )
                IconButton(onClick = { monthAnchor = DietCalc.monthStartPlus(monthAnchor, 1) }) {
                    Icon(Icons.Default.KeyboardArrowRight, contentDescription = "Next month")
                }
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Row(Modifier.fillMaxWidth()) {
                    listOf("M", "T", "W", "T", "F", "S", "S").forEach { d ->
                        Text(
                            d,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                val cells: List<String?> = List(leadingBlanks) { null } + monthKeys
                val cellHeight = 56.dp
                for (row in cells.chunked(7)) {
                    Row(Modifier.fillMaxWidth()) {
                        for (cell in row) {
                            if (cell == null) {
                                Spacer(Modifier.weight(1f).height(cellHeight))
                            } else {
                                val logged = cell in loggedDays
                                val dayTotals = totalsByDay[cell]
                                val bg = when {
                                    logged -> loggedCell
                                    dayTotals != null -> entryCell
                                    else -> defaultCell
                                }
                                val isSelected = cell == selectedDay
                                val isToday = cell == todayKey
                                val borderColor = when {
                                    isSelected -> MaterialTheme.colorScheme.primary
                                    isToday -> MaterialTheme.colorScheme.secondary
                                    else -> Color.Transparent
                                }
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .height(cellHeight)
                                        .padding(2.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Column(
                                        Modifier
                                            .fillMaxSize()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(bg)
                                            .border(1.5.dp, borderColor, RoundedCornerShape(8.dp))
                                            .clickable { onPick(cell) },
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center,
                                    ) {
                                        Text(
                                            cell.takeLast(2).trimStart('0'),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color.White,
                                            fontWeight = if (isSelected || isToday) FontWeight.Bold else FontWeight.Normal,
                                        )
                                        if (dayTotals != null && dayTotals.kcal > 0.0) {
                                            Text(
                                                String.format(Locale.US, "%.0f", dayTotals.kcal),
                                                fontSize = 9.sp,
                                                color = Color.White.copy(alpha = 0.92f),
                                                maxLines = 1,
                                            )
                                            if (dayTotals.proteinG >= 0.5) {
                                                Text(
                                                    String.format(Locale.US, "P%.0f", dayTotals.proteinG),
                                                    fontSize = 8.sp,
                                                    color = Color.White.copy(alpha = 0.78f),
                                                    maxLines = 1,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    LegendDot(Color(0xFF2E7D32).copy(alpha = 0.75f), "Marked logged")
                    LegendDot(Color(0xFFF2C879).copy(alpha = 0.35f), "Food logged")
                    LegendDot(defaultCell, "Empty")
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "In a cell: kcal, then protein (P). Swipe the date up top to change days.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(color))
        Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private enum class HeatZoom(val label: String) {
    WEEK("Week"),
    MONTH("Month"),
    YEAR("Year"),
}

private fun heatColor(bucket: Int, logged: Boolean): Color = when {
    !logged -> Color.White.copy(alpha = 0.06f)
    bucket == 1 -> Color(0xFF2E7D32)
    bucket == 2 -> Color(0xFF1B5E20)
    bucket == 3 -> Color(0xFFE65100)
    bucket == 4 -> Color(0xFFBF360C)
    else -> Color.White.copy(alpha = 0.22f)
}

@Composable
private fun HeatmapCard(
    diary: List<DiaryEntry>,
    target: Int,
    dayLogs: List<DayLog>,
    zoom: HeatZoom,
    onZoomChange: (HeatZoom) -> Unit,
    onPickDay: (String) -> Unit,
) {
    val now = remember { System.currentTimeMillis() }
    val keys = remember(zoom) {
        when (zoom) {
            HeatZoom.WEEK -> DietCalc.weekKeys(now)
            HeatZoom.MONTH -> DietCalc.monthKeys(now)
            HeatZoom.YEAR -> DietCalc.yearKeys(now)
        }
    }
    val deltas = remember(diary, target) { DietCalc.calorieDeltas(diary, target) }
    val loggedDays = remember(dayLogs) {
        dayLogs.filter { it.logged }.map { it.dayKey }.toSet()
    }
    val columns = if (zoom == HeatZoom.YEAR) 31 else 7
    val cellSize = when (zoom) {
        HeatZoom.WEEK -> 22.dp
        HeatZoom.MONTH -> 18.dp
        HeatZoom.YEAR -> 8.dp
    }
    val gap = if (zoom == HeatZoom.YEAR) 2.dp else 4.dp

    StarCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Timeline",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                HeatZoom.entries.forEach { z ->
                    TextButton(onClick = { onZoomChange(z) }) {
                        Text(
                            z.label,
                            fontWeight = if (z == zoom) FontWeight.Bold else FontWeight.Normal,
                        )
                    }
                }
            }
            Text(
                "Green = under target, orange = over. Only days marked logged are counted.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                for (row in keys.chunked(columns)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                        for (key in row) {
                            val logged = key in loggedDays
                            val bucket = if (logged) DietCalc.heatBucket(deltas[key]) else 0
                            Box(
                                Modifier
                                    .size(cellSize)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(heatColor(bucket, logged))
                                    .clickable { onPickDay(key) },
                            )
                        }
                    }
                }
            }
        }
    }
}
