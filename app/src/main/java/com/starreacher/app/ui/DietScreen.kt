package com.starreacher.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.starreacher.app.data.DietCalc
import com.starreacher.app.data.Food
import com.starreacher.app.data.HealthCalc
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

    var query by remember { mutableStateOf("") }
    var addOpen by remember { mutableStateOf(false) }
    var logFor by remember { mutableStateOf<Food?>(null) }
    var targetsOpen by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { vm.clearRemoteFoods() }
    LaunchedEffect(scanPrefill) {
        if (!scanPrefill.isNullOrBlank()) addOpen = true
    }
    // OpenFoodFacts is searched as the query changes; the ViewModel debounces and cancels stale calls.
    LaunchedEffect(query) { vm.searchOpenFoodFacts(query) }

    val today = remember(diary) { DietCalc.entriesOn(diary, System.currentTimeMillis()) }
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
                        scanLauncher.launch(ScanOptions().setPrompt("Scan a food barcode"))
                    }) { Text("Scan") }
                    IconButton(onClick = { vm.clearScanPrefill(); addOpen = true }) {
                        Icon(Icons.Default.Add, contentDescription = "Add food")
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
            item(key = "today") {
                StarCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            "Today",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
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
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            MacroCell("Protein", totals.proteinG, settings.proteinTargetGrams)
                            MacroCell("Carbs", totals.carbsG, 0)
                            MacroCell("Fat", totals.fatG, 0)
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
                        "Logged today",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                items(today, key = { it.id }) { entry ->
                    StarCard(Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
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
                            onClick = { logFor = food },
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
                            onClick = { logFor = food },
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
                            onClick = { vm.acceptRemoteFood(food) },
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
        val value = DietCalc.parseNumber(servings)
        AlertDialog(
            onDismissRequest = { logFor = null },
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
                        onValueChange = { servings = it },
                        label = { Text("Servings") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = value != null && value > 0.0,
                    onClick = {
                        vm.logFood(logging, value ?: 1.0)
                        logFor = null
                    },
                ) { Text("Log") }
            },
            dismissButton = { TextButton(onClick = { logFor = null }) { Text("Cancel") } },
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
        AlertDialog(
            onDismissRequest = { targetsOpen = false },
            title = { Text("Daily targets") },
            text = {
                Column {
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
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.saveTargets(kcal.toIntOrNull() ?: 0, protein.toIntOrNull() ?: 0)
                    targetsOpen = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { targetsOpen = false }) { Text("Cancel") } },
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
    val ready = name.isNotBlank() && (DietCalc.parseNumber(kcal) ?: 0.0) > 0.0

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
                        label = { Text("Serving") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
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
