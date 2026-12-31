package com.starreacher.app.ui

import android.app.Application
import android.net.Uri
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.starreacher.app.BuildConfig
import com.starreacher.app.MainActivity
import com.starreacher.app.StarReacherApplication
import com.starreacher.app.update.UpdateInfo
import com.starreacher.app.update.Updater
import com.starreacher.app.ai.AiMessage
import com.starreacher.app.ai.AiModelOption
import com.starreacher.app.ai.ModelCatalog
import com.starreacher.app.ai.CoachCadence
import com.starreacher.app.ai.PlanRequest
import com.starreacher.app.ai.PlannerPhoto
import com.starreacher.app.data.AppRepository
import com.starreacher.app.data.ActiveCardio
import com.starreacher.app.data.AppSettings
import com.starreacher.app.data.Exercise
import com.starreacher.app.data.CardioCalc
import com.starreacher.app.data.CardioEntry
import com.starreacher.app.data.CoachProfile
import com.starreacher.app.data.DayLog
import com.starreacher.app.data.DiaryEntry
import com.starreacher.app.data.DietCalc
import com.starreacher.app.data.Food
import com.starreacher.app.data.WeighIn
import com.starreacher.app.data.Checkup
import com.starreacher.app.data.CheckupCadence
import com.starreacher.app.data.CheckupDeferral
import com.starreacher.app.data.HealthBaseline
import com.starreacher.app.data.HealthCalc
import com.starreacher.app.data.HistoryEntry
import com.starreacher.app.data.PhotoProcessing
import com.starreacher.app.data.ProgramEdit
import com.starreacher.app.data.ProgressPhoto
import com.starreacher.app.data.SessionPhase
import com.starreacher.app.data.SkipReason
import com.starreacher.app.data.SetEntry
import com.starreacher.app.data.SyncState
import com.starreacher.app.data.WorkoutDay
import com.starreacher.app.data.WorkoutProgram
import com.starreacher.app.data.WorkoutSession
import com.starreacher.app.data.createSession
import com.starreacher.app.data.RouteMath
import com.starreacher.app.data.TrackMath
import com.starreacher.app.data.newId
import com.starreacher.app.location.LocationTracker
import com.starreacher.app.location.RunService
import com.starreacher.app.notify.DietScheduler
import com.starreacher.app.notify.HabitCadence
import com.starreacher.app.notify.HabitNotifier
import com.starreacher.app.notify.HabitScheduler
import com.starreacher.app.notify.CheckupNotifier
import com.starreacher.app.notify.CheckupReminder
import com.starreacher.app.notify.CheckupScheduler
import com.starreacher.app.notify.RestNotifier
import com.starreacher.app.notify.Sfx
import com.starreacher.app.nutrition.OpenFoodFacts
import com.starreacher.app.sync.SyncResult
import com.starreacher.app.sync.TrashBatch
import com.starreacher.app.widget.StarWidgetProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

sealed interface Screen {
    data object Programs : Screen
    data class Detail(val id: String) : Screen
    data object Workout : Screen
    data object History : Screen
    data object Photos : Screen
    data object Profile : Screen
    data object Diet : Screen
    data object Cardio : Screen
    data object Checkups : Screen
    data object Settings : Screen
    data object Chat : Screen
}

/** A scanned food waiting for the quantity dialog; [saveToLibrary] is true for OpenFoodFacts
 *  hits so the library copy is only written when the user confirms the log. */
data class PendingLog(val food: Food, val saveToLibrary: Boolean)

data class ChatItem(val role: String, val text: String)

data class CoachError(val entryId: String, val message: String)

data class PlanOutcome(val programId: String, val programName: String, val summary: String)

class StarReacherViewModel(app: Application) : AndroidViewModel(app) {
    private val repo: AppRepository = (app as StarReacherApplication).repository

    val programs: StateFlow<List<WorkoutProgram>> = repo.programs
    val settings: StateFlow<AppSettings> = repo.settings
    val syncState: StateFlow<SyncState> = repo.syncState
    val lastSync: StateFlow<SyncResult?> = repo.lastSync

    private val _screen = MutableStateFlow<Screen>(Screen.Programs)
    val screen: StateFlow<Screen> = _screen.asStateFlow()

    private val _openProgram = MutableStateFlow<WorkoutProgram?>(null)
    val openProgram: StateFlow<WorkoutProgram?> = _openProgram.asStateFlow()

    private val _selectedProgramId = MutableStateFlow<String?>(null)
    val selectedProgramId: StateFlow<String?> = _selectedProgramId.asStateFlow()

    private val _busy = MutableStateFlow<String?>(null)
    val busy: StateFlow<String?> = _busy.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    /** Id of the history entry currently being advised (null when idle). */
    private val _adviceBusy = MutableStateFlow<String?>(null)
    val adviceBusy: StateFlow<String?> = _adviceBusy.asStateFlow()

    private val _adviceError = MutableStateFlow<CoachError?>(null)
    val adviceError: StateFlow<CoachError?> = _adviceError.asStateFlow()

    private val _chat = MutableStateFlow<List<ChatItem>>(emptyList())
    val chat: StateFlow<List<ChatItem>> = _chat.asStateFlow()

    val session: StateFlow<WorkoutSession?> = repo.session
    val history: StateFlow<List<HistoryEntry>> = repo.history
    val lastFinished: StateFlow<HistoryEntry?> = repo.lastFinished
    val photos: StateFlow<List<ProgressPhoto>> = repo.photos
    val cardio: StateFlow<List<CardioEntry>> = repo.cardio
    val activeCardio: StateFlow<ActiveCardio?> = repo.activeCardio
    val checkups: StateFlow<List<Checkup>> = repo.checkups
    val deferrals: StateFlow<List<CheckupDeferral>> = repo.deferrals
    val weighIns: StateFlow<List<WeighIn>> = repo.weighIns

    /** True when the persistent check-up nudge wants a reason for skipping today. */
    private val _reasonPrompt = MutableStateFlow(false)
    val reasonPrompt: StateFlow<Boolean> = _reasonPrompt.asStateFlow()
    val foods: StateFlow<List<Food>> = repo.foods
    val diary: StateFlow<List<DiaryEntry>> = repo.diary
    val dayLogs: StateFlow<List<DayLog>> = repo.dayLogs

    /** Barcode awaiting manual entry after an OpenFoodFacts miss (null when idle). */
    private val _scanPrefill = MutableStateFlow<String?>(null)
    val scanPrefill: StateFlow<String?> = _scanPrefill.asStateFlow()

    /** Scanned food waiting for the quantity dialog; null when idle. */
    private val _pendingLog = MutableStateFlow<PendingLog?>(null)
    val pendingLog: StateFlow<PendingLog?> = _pendingLog.asStateFlow()

    /** OpenFoodFacts name-search hits; null until a search has run. */
    private val _remoteFoods = MutableStateFlow<List<Food>?>(null)
    val remoteFoods: StateFlow<List<Food>?> = _remoteFoods.asStateFlow()

    /** True while a barcode lookup or name search is in flight. */
    private val _foodBusy = MutableStateFlow(false)
    val foodBusy: StateFlow<Boolean> = _foodBusy.asStateFlow()

    private val _planBusy = MutableStateFlow(false)
    val planBusy: StateFlow<Boolean> = _planBusy.asStateFlow()

    private val _lastPlan = MutableStateFlow<PlanOutcome?>(null)
    val lastPlan: StateFlow<PlanOutcome?> = _lastPlan.asStateFlow()

    private val _clock = MutableStateFlow(System.currentTimeMillis())
    val clock: StateFlow<Long> = _clock.asStateFlow()

    private val _weightInput = MutableStateFlow("")
    val weightInput: StateFlow<String> = _weightInput.asStateFlow()

    private val _repsInput = MutableStateFlow("")
    val repsInput: StateFlow<String> = _repsInput.asStateFlow()

    private val _rpeInput = MutableStateFlow("")
    val rpeInput: StateFlow<String> = _rpeInput.asStateFlow()

    private val _updateInfo = MutableStateFlow<UpdateInfo?>(null)
    val updateInfo: StateFlow<UpdateInfo?> = _updateInfo.asStateFlow()

    private val _updateBusy = MutableStateFlow(false)
    val updateBusy: StateFlow<Boolean> = _updateBusy.asStateFlow()

    private val _updateStatus = MutableStateFlow("")
    val updateStatus: StateFlow<String> = _updateStatus.asStateFlow()

    private val _aiModels = MutableStateFlow<List<AiModelOption>>(emptyList())
    val aiModels: StateFlow<List<AiModelOption>> = _aiModels.asStateFlow()

    private val _modelsBusy = MutableStateFlow(false)
    val modelsBusy: StateFlow<Boolean> = _modelsBusy.asStateFlow()

    private val _modelsStatus = MutableStateFlow("")
    val modelsStatus: StateFlow<String> = _modelsStatus.asStateFlow()

    /** Deletion batches stashed during sync so Settings can roll them back. */
    private val _trashBatches = MutableStateFlow<List<TrashBatch>>(emptyList())
    val trashBatches: StateFlow<List<TrashBatch>> = _trashBatches.asStateFlow()

    private var seededSetId: String? = null
    private var chatHistory: List<AiMessage> = emptyList()
    private var lastRestContentKey: String = ""
    private var lastRestPostAt: Long = 0L
    private var locationTracker: LocationTracker? = null
    private var autoModelsAttempted = false

    init {
        viewModelScope.launch {
            repo.bootstrap()
            _trashBatches.value = repo.trashBatches()
            val s = repo.store.settings()
            if (s.autoSync && s.isRemoteConfigured()) {
                runCatching { runSync() }
            }
            var effective = s
            if (s.checkupReminderStartedAt <= 0L) {
                effective = s.copy(checkupReminderStartedAt = System.currentTimeMillis())
                runCatching { repo.saveSettings(effective) }
            }
            if (effective.weighInReminderStartedAt <= 0L) {
                effective = effective.copy(weighInReminderStartedAt = System.currentTimeMillis())
                runCatching { repo.saveSettings(effective) }
            }
            maybeRemindCheckup()
            maybeRemindWeighIn()
            scheduleCheckupReminder(effective)
            scheduleHabits(effective)
            scheduleDietReminder(effective)
            autoCheckUpdate(effective)
            autoFetchModelsIfNeeded(effective.aiBaseUrl, effective.aiApiKey)
            if (repo.activeCardio.value?.autoTrack == true) {
                startGpsTracking()
                startRunService()
            }
        }
        // Hourly check-up reminder check.
        viewModelScope.launch {
            while (true) {
                delay(60 * 60_000L)
                maybeRemindCheckup()
                maybeRemindWeighIn()
            }
        }
        // Cardio ticker: moves the clock, and auto-pauses a GPS run that has stopped moving.
        viewModelScope.launch {
            while (true) {
                delay(250)
                val active = repo.activeCardio.value ?: continue
                val now = System.currentTimeMillis()
                _clock.value = now
                if (active.autoTrack && !active.isPaused && active.lastFixAt > 0L &&
                    now - active.lastFixAt > TrackMath.AUTO_PAUSE_MS
                ) {
                    repo.persistActiveCardio(active.copy(pausedAt = now, autoPaused = true))
                }
            }
        }
        viewModelScope.launch {
            while (true) {
                val interval = repo.store.settings().syncIntervalMinutes.coerceIn(5, 1440)
                delay(interval * 60_000L)
                val current = repo.store.settings()
                if (current.autoSync && current.isRemoteConfigured()) {
                    runCatching { runSync() }
                }
            }
        }
        // Rest-timer ticker: counts down from the persisted deadline and advances the phase.
        viewModelScope.launch {
            while (true) {
                delay(200)
                val current = repo.session.value ?: continue
                val now = System.currentTimeMillis()
                _clock.value = now
                if (current.phase == SessionPhase.RESTING || current.phase == SessionPhase.TRANSITION) {
                    val remaining = current.restRemaining(now)
                    updateRestNotification(current, remaining)
                    val ticked = current.tick(now)
                    if (ticked != current) {
                        repo.persistSession(ticked)
                        if (remaining == 0L) {
                            vibrateRestDone()
                            announceRestDone(ticked)
                        }
                    }
                } else {
                    clearRestNotification()
                }
            }
        }
        // Keep the weight/reps inputs in step with the set that is currently up.
        viewModelScope.launch {
            repo.session.collect { s ->
                val set = s?.currentSet
                if (set?.id != seededSetId) {
                    seededSetId = set?.id
                    _weightInput.value = set?.weight.orEmpty()
                    _repsInput.value = set?.reps.orEmpty()
                    _rpeInput.value = set?.rpe.orEmpty()
                }
                if (s != null) _clock.value = System.currentTimeMillis()
            }
        }
    }

    override fun onCleared() {
        stopGpsTracking()
        stopRunService()
        super.onCleared()
    }

    fun clearMessage() {
        _message.value = null
    }

    fun navigate(screen: Screen) {
        _screen.value = screen
    }

    /** Handles notification taps that open a specific screen or prompt (see CheckupNotifier). */
    fun handleIntentAction(action: String?) {
        when (action) {
            MainActivity.ACTION_CHECKUPS -> _screen.value = Screen.Checkups
            MainActivity.ACTION_CHECKUP_REASON -> _reasonPrompt.value = true
            MainActivity.ACTION_CHECKUP_SNOOZE -> snoozeCheckup()
            MainActivity.ACTION_DIET -> _screen.value = Screen.Diet
        }
    }

    fun openProgram(id: String) {
        repo.selectProgram(id)
        _selectedProgramId.value = id
        viewModelScope.launch {
            _openProgram.value = repo.store.program(id)
            _screen.value = Screen.Detail(id)
        }
    }

    fun backToList() {
        _openProgram.value = null
        _screen.value = Screen.Programs
        viewModelScope.launch { repo.refreshPrograms() }
    }

    fun createProgram(name: String, markdown: String) {
        viewModelScope.launch {
            _busy.value = if (markdown.isBlank()) "Creating…" else "Importing…"
            try {
                if (markdown.isBlank()) {
                    val program = WorkoutProgram(
                        name = name.ifBlank { "New Workout" },
                        days = listOf(
                            WorkoutDay(
                                title = "Day 1",
                                exercises = listOf(),
                            )
                        ),
                    )
                    repo.saveProgram(program)
                } else {
                    repo.importMarkdown(markdown, name.ifBlank { null })
                }
                _message.value = "Saved"
            } catch (e: Exception) {
                _message.value = "Failed: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                _busy.value = null
            }
        }
    }

    fun deleteProgram(id: String) {
        viewModelScope.launch {
            repo.deleteProgram(id)
            _openProgram.value = null
            _screen.value = Screen.Programs
            _message.value = "Deleted"
        }
    }

    fun renameProgram(name: String) {
        val program = _openProgram.value ?: return
        updateProgram(program.copy(name = name))
    }

    fun addDay() {
        val program = _openProgram.value ?: return
        updateProgram(program.copy(days = program.days + WorkoutDay(title = "Day ${program.days.size + 1}")))
    }

    /** Renames a day; a blank title keeps the existing name. */
    fun renameDay(dayId: String, title: String) {
        val program = _openProgram.value ?: return
        val days = ProgramEdit.renameDay(program.days, dayId, title)
        if (days == program.days) return
        updateProgram(program.copy(days = days))
    }

    /** Deletes a day and everything in it, unless it is the program's only day. */
    fun deleteDay(dayId: String) {
        val program = _openProgram.value ?: return
        val days = ProgramEdit.removeDay(program.days, dayId)
        if (days.size == program.days.size) {
            _message.value = "A program needs at least one day"
            return
        }
        updateProgram(program.copy(days = days))
    }

    /** Moves a day up or down; the workouts inside it travel with it. */
    fun moveDay(fromIndex: Int, toIndex: Int) {
        val program = _openProgram.value ?: return
        val days = ProgramEdit.moveDay(program.days, fromIndex, toIndex)
        if (days == program.days) return
        updateProgram(program.copy(days = days))
    }

    fun addExercise(
        dayId: String,
        name: String,
        setCount: Int = 3,
        scheme: String = "",
        rest: String = "",
        notes: String = "",
    ) {
        val program = _openProgram.value ?: return
        val updated = program.copy(days = program.days.map { d ->
            if (d.id != dayId) d else d.copy(
                exercises = d.exercises + Exercise(
                    name = name,
                    scheme = scheme.trim(),
                    rest = rest.trim(),
                    notes = notes.trim(),
                    sets = ProgramEdit.newSets(setCount),
                )
            )
        })
        updateProgram(updated)
    }

    /** Grows or shrinks an exercise's set list to [count]; existing sets keep their values. */
    fun setSetCount(exerciseId: String, count: Int) {
        mutateExercise(exerciseId) { it.copy(sets = ProgramEdit.resizeSets(it.sets, count)) }
    }

    /** Adds a single set at the end of an exercise, using the last set as a template. */
    fun addSetToExercise(exerciseId: String) {
        mutateExercise(exerciseId) { ex ->
            val last = ex.sets.lastOrNull()
            val next = SetEntry(
                label = "Set ${ex.sets.size + 1}",
                weight = last?.weight.orEmpty(),
                reps = last?.reps.orEmpty(),
            )
            ex.copy(sets = ex.sets + next)
        }
    }

    /** Removes the last set of an exercise; the last remaining set stays. */
    fun removeSetFromExercise(exerciseId: String) {
        mutateExercise(exerciseId) { ex ->
            if (ex.sets.size <= ProgramEdit.MIN_SETS) ex else ex.copy(sets = ex.sets.dropLast(1))
        }
    }

    /** Edits an exercise's metadata (name, scheme, rest, notes). */
    fun updateExercise(exerciseId: String, updated: Exercise) {
        mutateExercise(exerciseId) { updated }
    }

    private fun mutateExercise(exerciseId: String, transform: (Exercise) -> Exercise) {
        val program = _openProgram.value ?: return
        val updated = program.copy(days = program.days.map { d ->
            d.copy(exercises = d.exercises.map { e ->
                if (e.id != exerciseId) e else transform(e)
            })
        })
        updateProgram(updated)
    }

    fun removeExercise(dayId: String, exerciseId: String) {
        val program = _openProgram.value ?: return
        val updated = program.copy(days = program.days.map { d ->
            if (d.id != dayId) d else d.copy(exercises = d.exercises.filter { it.id != exerciseId })
        })
        updateProgram(updated)
    }

    private fun updateProgram(program: WorkoutProgram) {
        _openProgram.value = program
        viewModelScope.launch {
            val saved = repo.saveProgram(program)
            _openProgram.value = saved
        }
    }

    fun toggleSet(exerciseId: String, setId: String) {
        val program = _openProgram.value ?: return
        val updated = program.copy(days = program.days.map { d ->
            d.copy(exercises = d.exercises.map { e ->
                if (e.id != exerciseId) e
                else e.copy(sets = e.sets.map { s -> if (s.id == setId) s.copy(done = !s.done) else s })
            })
        })
        updateProgram(updated)
    }

    fun updateSet(exerciseId: String, set: SetEntry) {
        val program = _openProgram.value ?: return
        val updated = program.copy(days = program.days.map { d ->
            d.copy(exercises = d.exercises.map { e ->
                if (e.id != exerciseId) e
                else e.copy(sets = e.sets.map { s -> if (s.id == set.id) set else s })
            })
        })
        updateProgram(updated)
    }

    fun saveSettings(settings: AppSettings) {
        viewModelScope.launch {
            repo.saveSettings(settings)
            scheduleCheckupReminder(settings)
            scheduleHabits(settings)
            scheduleDietReminder(settings)
            _message.value = "Settings saved"
            refreshWidget()
        }
    }

    fun syncNow() {
        if (_busy.value != null) return
        viewModelScope.launch {
            _busy.value = "Syncing…"
            try {
                val result = runSync()
                _message.value = if (result.ok) result.summary() else result.errors.first()
                refreshOpenProgram()
            } catch (e: Exception) {
                _message.value = "Sync failed: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                _busy.value = null
            }
        }
    }

    /**
     * Syncs, pushing deletions made on this device to the server without asking. Anything removed
     * this way is stashed in the local trash by [SyncEngine], so it can be rolled back from
     * Settings if the deletion was a mistake.
     */
    private suspend fun runSync(): SyncResult {
        val result = repo.sync()
        _trashBatches.value = repo.trashBatches()
        return result
    }

    private suspend fun refreshOpenProgram() {
        val open = _openProgram.value ?: return
        _openProgram.value = repo.store.program(open.id)
    }

    /** Restores the newest batch of files a sync removed; the next sync uploads them again. */
    fun rollbackLastDeletion() {
        viewModelScope.launch {
            _busy.value = "Restoring deleted files…"
            try {
                val restored = repo.restoreLatestDeletion()
                _trashBatches.value = repo.trashBatches()
                refreshOpenProgram()
                _message.value = if (restored.isEmpty()) "Nothing to restore" else
                    "Restored ${restored.size} file${if (restored.size == 1) "" else "s"}"
            } catch (e: Exception) {
                _message.value = "Rollback failed: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                _busy.value = null
            }
        }
    }

    /** Loads the text models the endpoint offers so the user can pick one instead of typing it. */
    fun fetchModels(
        baseUrl: String = repo.settings.value.aiBaseUrl,
        apiKey: String = repo.settings.value.aiApiKey,
        silentOnError: Boolean = false,
    ) {
        if (_modelsBusy.value) return
        viewModelScope.launch {
            _modelsBusy.value = true
            _modelsStatus.value = if (silentOnError) "" else "Fetching models…"
            try {
                val models = ModelCatalog.fetch(baseUrl, apiKey)
                _aiModels.value = models
                _modelsStatus.value = "${models.size} model${if (models.size == 1) "" else "s"} available"
            } catch (e: Exception) {
                _aiModels.value = emptyList()
                _modelsStatus.value = if (silentOnError) "" else
                    "Couldn't fetch models: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                _modelsBusy.value = false
            }
        }
    }

    /**
     * Auto-loads the model list the first time Settings opens in this session, so the user can
     * pick a model without hunting for its name. Failures stay quiet here — the explicit
     * "Fetch models" button reports them.
     */
    fun autoFetchModelsIfNeeded(
        baseUrl: String = repo.settings.value.aiBaseUrl,
        apiKey: String = repo.settings.value.aiApiKey,
    ) {
        if (autoModelsAttempted || _modelsBusy.value || _aiModels.value.isNotEmpty()) return
        if (baseUrl.isBlank()) return
        autoModelsAttempted = true
        fetchModels(baseUrl, apiKey, silentOnError = true)
    }

    // ---- self-update -------------------------------------------------------------------

    fun checkForUpdate() {
        if (_updateBusy.value) return
        viewModelScope.launch {
            _updateBusy.value = true
            _updateStatus.value = "Checking GitHub…"
            try {
                val info = Updater.check(BuildConfig.VERSION_NAME)
                _updateInfo.value = info
                _updateStatus.value = if (info == null) {
                    "You're on the latest version (${BuildConfig.VERSION_NAME})."
                } else {
                    "Update available: ${info.version}"
                }
            } catch (e: Exception) {
                _updateInfo.value = null
                _updateStatus.value = "Couldn't check: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                _updateBusy.value = false
            }
        }
    }

    /** Silent release check when the app starts so a new version shows up under Settings -> Updates. */
    private fun autoCheckUpdate(settings: AppSettings) {
        if (!settings.autoCheckUpdates) return
        viewModelScope.launch {
            runCatching {
                val info = Updater.check(BuildConfig.VERSION_NAME)
                if (info != null) {
                    _updateInfo.value = info
                    _updateStatus.value = "Update available: ${info.version}"
                }
            }
        }
    }

    /** Hides the home-screen update banner for [version] until a newer one ships. */
    fun dismissUpdate(version: String) {
        viewModelScope.launch {
            val s = repo.settings.value
            if (s.updateDismissedVersion == version) return@launch
            repo.saveSettings(s.copy(updateDismissedVersion = version))
        }
    }

    fun downloadAndInstallUpdate() {
        val info = _updateInfo.value ?: return
        if (_updateBusy.value) return
        val app = getApplication<Application>()
        viewModelScope.launch {
            _updateBusy.value = true
            _updateStatus.value = "Downloading ${info.version}…"
            try {
                val apk = Updater.download(app, info)
                _updateStatus.value = "Opening the installer…"
                val started = Updater.install(app, apk)
                if (!started) {
                    _updateStatus.value =
                        "Allow \"install unknown apps\" for Star Reacher, then tap Install again."
                }
            } catch (e: Exception) {
                _updateStatus.value = "Download failed: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                _updateBusy.value = false
            }
        }
    }

    /**
     * Zips every stored file into the app cache and hands it to the system share sheet, so the
     * data can leave the device without a backup server. Returns the file when it was created.
     */
    fun exportData() {
        viewModelScope.launch {
            _busy.value = "Packing export…"
            try {
                val file = withContext(Dispatchers.IO) {
                    val root = repo.store.rootDir
                    val dir = java.io.File(getApplication<Application>().cacheDir, "exports").apply { mkdirs() }
                    val stamp = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
                        .format(java.util.Date())
                    val out = java.io.File(dir, "starreacher-export-$stamp.zip")
                    java.util.zip.ZipOutputStream(out.outputStream().buffered()).use { zip ->
                        root.walkTopDown()
                            .filter { it.isFile && !it.name.endsWith(".tmp") }
                            // Deletion trash is a rollback stash, not part of the export.
                            .filterNot { it.relativeTo(root).path.startsWith("trash") }
                            .forEach { f ->
                                val rel = f.relativeTo(root).path.replace('\\', '/')
                                zip.putNextEntry(java.util.zip.ZipEntry(rel))
                                f.inputStream().use { it.copyTo(zip) }
                                zip.closeEntry()
                            }
                    }
                    out
                }
                val app = getApplication<Application>()
                val uri = androidx.core.content.FileProvider.getUriForFile(
                    app,
                    "${app.packageName}.updates",
                    file,
                )
                val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type = "application/zip"
                    putExtra(android.content.Intent.EXTRA_STREAM, uri)
                    addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                app.startActivity(android.content.Intent.createChooser(intent, "Export Star Reacher data"))
                _message.value = "Export ready"
            } catch (e: Exception) {
                _message.value = "Export failed: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                _busy.value = null
            }
        }
    }

    /** Restores files from a zip written by [exportData] — handy when moving to a new phone. */
    fun importData(uri: Uri) {
        viewModelScope.launch {
            _busy.value = "Importing…"
            try {
                val count = withContext(Dispatchers.IO) {
                    val root = repo.store.rootDir
                    val rootPath = root.canonicalPath
                    var restored = 0
                    getApplication<Application>().contentResolver.openInputStream(uri)?.use { input ->
                        java.util.zip.ZipInputStream(input.buffered()).use { zip ->
                            while (true) {
                                val entry = zip.nextEntry ?: break
                                if (entry.isDirectory) continue
                                val name = entry.name.replace(Char(92).toString(), "/").trimStart('/')
                                if (name.isEmpty() || name.contains("..")) continue
                                val target = java.io.File(root, name)
                                if (!target.canonicalPath.startsWith(rootPath + java.io.File.separator)) continue
                                target.parentFile?.mkdirs()
                                target.outputStream().use { zip.copyTo(it) }
                                restored++
                            }
                        }
                    } ?: 0
                    restored
                }
                if (count == 0) {
                    _message.value = "Nothing to import"
                } else {
                    repo.bootstrap()
                    scheduleCheckupReminder(repo.settings.value)
                    scheduleHabits(repo.settings.value)
                    scheduleDietReminder(repo.settings.value)
                    refreshWidget()
                    _message.value = "Restored $count files"
                }
            } catch (e: Exception) {
                _message.value = "Import failed: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                _busy.value = null
            }
        }
    }

    fun sendAgent(text: String) {
        if (text.isBlank()) return
        val currentSettings = repo.settings.value
        if (!currentSettings.isAiConfigured()) {
            _message.value = "Set the AI endpoint and model in Settings first"
            return
        }
        _chat.value = _chat.value + ChatItem("user", text)
        viewModelScope.launch {
            _busy.value = "Thinking…"
            try {
                val agent = repo.newAgent(currentSettings)
                val reply = agent.send(chatHistory, repo.selectedId(), text)
                chatHistory = reply.messages
                _chat.value = _chat.value + ChatItem("assistant", reply.text)
                if (reply.programChanged) {
                    repo.refreshPrograms()
                    val open = _openProgram.value
                    if (open != null) _openProgram.value = repo.store.program(open.id)
                }
                if (_selectedProgramId.value == null) {
                    _selectedProgramId.value = repo.programs.value.firstOrNull()?.id
                }
            } catch (e: Exception) {
                _chat.value = _chat.value + ChatItem("assistant", "Error: ${e.message ?: e.javaClass.simpleName}")
            } finally {
                _busy.value = null
            }
        }
    }

    fun clearChat() {
        chatHistory = emptyList()
        _chat.value = emptyList()
    }

    // ---- workout session ---------------------------------------------------------------

    private fun vibrateRestDone() {
        runCatching {
            val vibrator = getApplication<Application>().getSystemService(Vibrator::class.java)
            vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 220, 140, 220), -1))
        }
    }

    private fun updateRestNotification(session: WorkoutSession, remainingMs: Long) {
        val s = repo.settings.value
        if (!s.restNotificationEnabled) return
        if (remainingMs <= 0L) return
        val app = getApplication<Application>()
        if (!NotificationManagerCompat.from(app).areNotificationsEnabled()) return
        // The notification ticks itself via a chronometer, so reposting every second would only
        // reset the countdown. Repost when the phase/set changes (content) or every 10 seconds
        // (progress bar), whichever comes first.
        val now = System.currentTimeMillis()
        val contentKey = session.phase.name + "/" + (session.currentExercise?.name ?: "") +
            "/" + (session.currentSet?.label ?: "")
        val repost = contentKey != lastRestContentKey || now - lastRestPostAt >= 10_000L
        if (!repost) return
        lastRestContentKey = contentKey
        lastRestPostAt = now
        runCatching { RestNotifier.updateRest(app, remainingMs, session) }
    }

    private fun clearRestNotification() {
        if (lastRestPostAt == 0L) return
        lastRestPostAt = 0L
        lastRestContentKey = ""
        runCatching { RestNotifier.clear(getApplication()) }
    }

    private fun announceRestDone(session: WorkoutSession) {
        val app = getApplication<Application>()
        val s = repo.settings.value
        runCatching { RestNotifier.clear(app) }
        lastRestPostAt = 0L
        lastRestContentKey = ""
        if (s.restSoundEnabled) Sfx.playRestDone(app, s.sfxVolume)
        if (s.restNotificationEnabled && NotificationManagerCompat.from(app).areNotificationsEnabled()) {
            runCatching { RestNotifier.notifyDone(app, session) }
        }
    }

    fun setWeightInput(value: String) {
        _weightInput.value = value
    }

    fun setRepsInput(value: String) {
        _repsInput.value = value
    }

    fun setRpeInput(value: String) {
        _rpeInput.value = value
    }

    fun startWorkout(programId: String, dayId: String) {
        val existing = repo.session.value
        if (existing != null && !existing.isFinished) {
            _message.value = "A workout is already in progress — resume or discard it first"
            _screen.value = Screen.Workout
            return
        }
        viewModelScope.launch {
            val program = repo.store.program(programId)
            if (program == null) {
                _message.value = "Program not found"
                return@launch
            }
            val day = program.days.firstOrNull { it.id == dayId }
            if (day == null) {
                _message.value = "Day not found"
                return@launch
            }
            val created = createSession(
                program = program,
                day = day,
                now = System.currentTimeMillis(),
                settings = repo.settings.value,
                history = repo.history.value,
            )
            if (created == null) {
                _message.value = "That day has no sets to track"
                return@launch
            }
            repo.clearLastFinished()
            repo.startSession(created)
            _screen.value = Screen.Workout
        }
    }

    fun resumeWorkout() {
        if (repo.session.value != null) _screen.value = Screen.Workout
    }

    private suspend fun commitSession(next: WorkoutSession) {
        if (next.isFinished) {
            clearRestNotification()
            val fullyCompleted = next.totalSets > 0 && next.completedSets >= next.totalSets
            announceWorkoutFinished(fullyCompleted)
            val entry = repo.finishSession(next)
            maybeAutoAdvice(entry)
        } else {
            repo.persistSession(next)
        }
    }

    /** Plays the finish announcer after a short gap so it does not clash with the set-done chime. */
    private fun announceWorkoutFinished(fullyCompleted: Boolean) {
        val s = repo.settings.value
        if (!s.finishSoundEnabled) return
        val app = getApplication<Application>()
        viewModelScope.launch {
            delay(450)
            runCatching {
                if (fullyCompleted) Sfx.playFinishFull(app, s.sfxVolume)
                else Sfx.playFinishPartial(app, s.sfxVolume)
            }
        }
    }

    /** Asks the coach for a note on [entry] if the cadence says it is due and AI is configured. */
    private fun maybeAutoAdvice(entry: HistoryEntry) {
        val s = repo.settings.value
        if (!s.coachAdviceEnabled || !s.isAiConfigured() || s.aiApiKey.isBlank()) return
        if (CoachCadence.isDue(repo.history.value, s.coachAdviceEverySessions)) requestAdvice(entry)
    }

    /** Manual trigger: writes (or refreshes) the coach note for a history entry. */
    fun requestAdvice(entry: HistoryEntry) {
        if (_adviceBusy.value != null) return
        val s = repo.settings.value
        if (!s.isAiConfigured()) {
            _message.value = "Configure the AI coach in Settings first"
            return
        }
        _adviceBusy.value = entry.id
        _adviceError.value = null
        viewModelScope.launch {
            try {
                val advisor = repo.newAdvisor(s)
                val text = advisor.advise(
                    entry,
                    repo.recentBefore(entry),
                    repo.programFor(entry),
                    s.profile,
                    repo.deferrals.value,
                )
                repo.saveAdvice(entry.id, text)
                _message.value = "Coach note saved"
            } catch (e: Exception) {
                _adviceError.value = CoachError(entry.id, e.message ?: "Coach request failed")
            } finally {
                _adviceBusy.value = null
            }
        }
    }

    fun clearAdviceError() {
        _adviceError.value = null
    }

    fun completeSet() {
        val current = repo.session.value ?: return
        if (current.phase != SessionPhase.WORKING) return
        val now = System.currentTimeMillis()
        val set = current.currentSet
        val weight = _weightInput.value.trim().ifBlank { set?.targetWeight.orEmpty() }
        val reps = _repsInput.value.trim().ifBlank { set?.targetReps.orEmpty() }
        val rpe = _rpeInput.value.trim()
        val extra = repo.settings.value.transitionExtraSeconds.coerceIn(0, 600) * 1000L
        val settings = repo.settings.value
        val next = current.completeCurrentSet(now, weight, reps, extra, rpe)
        // The last set that ends the workout gets only the finish announcer (rung by
        // commitSession); the plain set-done chime would layer on top and read as a second cue.
        if (!next.isFinished && settings.setSoundEnabled) {
            runCatching { Sfx.playCheckpoint(getApplication<Application>(), settings.sfxVolume) }
        }
        viewModelScope.launch {
            commitSession(next)
        }
    }

    fun skipRest() {
        val current = repo.session.value ?: return
        if (current.phase == SessionPhase.WORKING) return
        viewModelScope.launch { repo.persistSession(current.skipRest()) }
    }

    fun pauseRest() {
        val current = repo.session.value ?: return
        viewModelScope.launch { repo.persistSession(current.pauseRest(System.currentTimeMillis())) }
    }

    fun resumeRest() {
        val current = repo.session.value ?: return
        viewModelScope.launch { repo.persistSession(current.resumeRest(System.currentTimeMillis())) }
    }

    fun addRestTime(seconds: Int) {
        val current = repo.session.value ?: return
        if (current.phase == SessionPhase.WORKING) return
        viewModelScope.launch {
            repo.persistSession(current.addRestTime(System.currentTimeMillis(), seconds * 1000L))
        }
    }

    fun skipExercise(reason: SkipReason, note: String = "") {
        val current = repo.session.value ?: return
        if (current.isFinished) return
        viewModelScope.launch {
            commitSession(current.skipExercise(System.currentTimeMillis(), reason, note))
        }
    }

    /** Reorders the exercises of the running session only; the saved program is untouched. */
    fun moveSessionExercise(fromIndex: Int, toIndex: Int) {
        val current = repo.session.value ?: return
        if (current.isFinished) return
        viewModelScope.launch { repo.persistSession(current.moveExercise(fromIndex, toIndex)) }
    }

    fun addSet() {
        val current = repo.session.value ?: return
        if (current.isFinished) return
        viewModelScope.launch { repo.persistSession(current.addSet()) }
    }

    fun undoLastSet() {
        val current = repo.session.value ?: return
        if (current.phase == SessionPhase.WORKING && current.completedSets == 0) return
        viewModelScope.launch { repo.persistSession(current.undoLastSet()) }
    }

    /** Session tree navigation: jump to any set, reopening it when going back. */
    fun jumpToSessionSet(exerciseIdx: Int, setIdx: Int, reopen: Boolean) {
        val current = repo.session.value ?: return
        viewModelScope.launch { repo.persistSession(current.jumpToSet(exerciseIdx, setIdx, reopen)) }
    }

    fun updateSessionExerciseNote(exerciseId: String, notes: String) {
        val current = repo.session.value ?: return
        viewModelScope.launch { repo.persistSession(current.updateExerciseNotes(exerciseId, notes)) }
    }

    fun updateSessionSetNote(exerciseId: String, setId: String, note: String) {
        val current = repo.session.value ?: return
        val ex = current.exercises.firstOrNull { it.id == exerciseId } ?: return
        val set = ex.sets.firstOrNull { it.id == setId } ?: return
        viewModelScope.launch { repo.persistSession(current.updateSet(exerciseId, set.copy(note = note))) }
    }

    fun updateSessionNote(note: String) {
        val current = repo.session.value ?: return
        viewModelScope.launch { repo.persistSession(current.updateNote(note)) }
    }

    fun finishEarly() {
        val current = repo.session.value ?: return
        viewModelScope.launch { commitSession(current.forceFinish(System.currentTimeMillis())) }
    }

    fun discardWorkout() {
        viewModelScope.launch {
            clearRestNotification()
            repo.persistSession(null)
            repo.clearLastFinished()
            _screen.value = Screen.Programs
            _message.value = "Workout discarded"
        }
    }

    fun undoFinish() {
        viewModelScope.launch {
            val reopened = repo.undoFinish()
            if (reopened != null) {
                _screen.value = Screen.Workout
                _message.value = "Last set reopened"
            }
        }
    }

    fun dismissSummary() {
        repo.clearLastFinished()
        _screen.value = Screen.Programs
        viewModelScope.launch {
            repo.refreshPrograms()
            repo.refreshHistory()
        }
    }

    /** Starts the day that follows the one in [entry], wrapping to the first trainable day. */
    fun startNextDay(entry: HistoryEntry) {
        viewModelScope.launch {
            val program = entry.programId.takeIf { it.isNotBlank() }?.let { repo.store.program(it) }
                ?: repo.programs.value.firstOrNull()
            if (program == null) {
                _message.value = "Program not found"
                return@launch
            }
            val days = program.days.filter { d -> d.exercises.any { it.sets.isNotEmpty() } }
            if (days.isEmpty()) {
                _message.value = "No trainable days in that program"
                return@launch
            }
            val currentIndex = days.indexOfFirst { it.id == entry.dayId }
            val next = if (currentIndex >= 0 && days.size > 1) {
                days[(currentIndex + 1) % days.size]
            } else {
                days.first()
            }
            startWorkout(program.id, next.id)
        }
    }

    fun openHistory() {
        _screen.value = Screen.History
    }

    fun closeHistory() {
        _screen.value = Screen.Programs
    }

    fun deleteHistory(id: String) {
        viewModelScope.launch {
            repo.deleteHistory(id)
            _message.value = "Deleted"
        }
    }

    // ---- cardio -------------------------------------------------------------------------

    fun openCardio() {
        _screen.value = Screen.Cardio
    }

    fun closeCardio() {
        _screen.value = Screen.Programs
    }

    /** Weight/height used for calorie estimates: newest check-up first, Settings as fallback. */
    fun healthBaseline(): HealthBaseline =
        HealthCalc.resolve(repo.settings.value.profile, repo.checkups.value, repo.weighIns.value)

    fun startCardio(kind: String = "Run", autoTrack: Boolean = false) {
        if (repo.activeCardio.value != null) return
        viewModelScope.launch {
            repo.persistActiveCardio(
                ActiveCardio(
                    startedAt = System.currentTimeMillis(),
                    distanceKm = 0.0,
                    kind = kind,
                    autoTrack = autoTrack,
                ),
            )
            _clock.value = System.currentTimeMillis()
            if (autoTrack) {
                startGpsTracking()
                startRunService()
            }
        }
    }

    /** Turns GPS distance tracking on or off for the run in progress. */
    fun updateCardioAutoTrack(enabled: Boolean) {
        val active = repo.activeCardio.value ?: return
        viewModelScope.launch {
            repo.persistActiveCardio(active.copy(autoTrack = enabled))
            if (enabled) {
                startGpsTracking()
                startRunService()
            } else {
                stopGpsTracking()
                stopRunService()
            }
        }
    }

    /**
     * Starts streaming location fixes for the active run. Needs the location permission and an
     * enabled provider; otherwise it reports why and leaves distance manual.
     */
    fun startGpsTracking() {
        val tracker = locationTracker ?: LocationTracker(getApplication()) { lat, lon, at, accuracy ->
            onGpsFix(lat, lon, at, accuracy)
        }.also { locationTracker = it }
        if (!tracker.hasPermission()) {
            _message.value = "Location permission needed for GPS distance"
            return
        }
        if (!tracker.isProviderReady()) {
            _message.value = "Location is off — distance stays manual"
            return
        }
        tracker.start()
    }

    fun stopGpsTracking() {
        locationTracker?.stop()
    }

    /** Holds a foreground notification so a GPS run keeps tracking with the screen off. */
    private fun startRunService() {
        runCatching {
            getApplication<Application>().startForegroundService(RunService.intent(getApplication()))
        }
    }

    private fun stopRunService() {
        runCatching { getApplication<Application>().stopService(RunService.intent(getApplication())) }
    }

    /** Accumulates an accepted fix into the active run; jitter and jumps are filtered by [TrackMath]. */
    private fun onGpsFix(lat: Double, lon: Double, at: Long, accuracyM: Double) {
        val active = repo.activeCardio.value ?: return
        if (!active.autoTrack) return
        val decision = TrackMath.decide(
            prevLat = active.lastLat,
            prevLon = active.lastLon,
            prevAt = active.lastFixAt,
            lat = lat,
            lon = lon,
            at = at,
            accuracyM = accuracyM,
        )
        if (!decision.moveAnchor && decision.addMetres <= 0.0) return
        val km = active.distanceKm + decision.addMetres / 1000.0
        // Real movement ends an auto-pause, the way a running watch does.
        val resumed = active.autoPaused && decision.addMetres > 0.0
        val now = System.currentTimeMillis()
        // Only record fixes that actually move the anchor, so the route stays clean.
        val route = if (decision.moveAnchor) {
            RouteMath.append(active.route, lat, lon, at)
        } else {
            active.route
        }
        viewModelScope.launch {
            repo.persistActiveCardio(
                active.copy(
                    distanceKm = km,
                    route = route,
                    lastLat = if (decision.moveAnchor) lat else active.lastLat,
                    lastLon = if (decision.moveAnchor) lon else active.lastLon,
                    lastFixAt = if (decision.moveAnchor) at else active.lastFixAt,
                    pausedAt = if (resumed) 0L else active.pausedAt,
                    pausedMs = if (resumed && active.pausedAt > 0L) {
                        active.pausedMs + (now - active.pausedAt).coerceAtLeast(0L)
                    } else active.pausedMs,
                    autoPaused = if (resumed) false else active.autoPaused,
                ),
            )
        }
    }

    fun pauseCardio() {
        val active = repo.activeCardio.value ?: return
        if (active.isPaused) return
        viewModelScope.launch {
            repo.persistActiveCardio(active.copy(pausedAt = System.currentTimeMillis()))
        }
    }

    fun resumeCardio() {
        val active = repo.activeCardio.value ?: return
        if (!active.isPaused) return
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            repo.persistActiveCardio(
                active.copy(
                    pausedAt = 0L,
                    pausedMs = active.pausedMs + (now - active.pausedAt).coerceAtLeast(0L),
                ),
            )
        }
    }

    fun updateCardioDistance(km: Double) {
        val active = repo.activeCardio.value ?: return
        viewModelScope.launch {
            repo.persistActiveCardio(active.copy(distanceKm = km.coerceAtLeast(0.0)))
        }
    }

    fun updateCardioKind(kind: String) {
        val active = repo.activeCardio.value ?: return
        viewModelScope.launch { repo.persistActiveCardio(active.copy(kind = kind)) }
    }

    fun finishCardio() {
        val active = repo.activeCardio.value ?: return
        val now = System.currentTimeMillis()
        val baseline = healthBaseline()
        val elapsed = active.elapsedMs(now)
        val calories = CardioCalc.estimateKcal(
            baseline.weightKg,
            elapsed,
            active.distanceKm,
            active.kind,
            baseline.heightCm,
        ) ?: 0.0
        val entry = CardioEntry(
            kind = active.kind,
            startedAt = active.startedAt,
            finishedAt = now,
            distanceKm = active.distanceKm,
            calories = calories,
            weightKg = baseline.weightKg ?: 0.0,
            route = active.route,
        )
        stopGpsTracking()
        stopRunService()
        viewModelScope.launch {
            repo.saveCardio(entry)
            repo.persistActiveCardio(null)
            val km = CardioCalc.formatKm(entry.distanceKm)
            _message.value = if (calories > 0.0) {
                "Saved $km · ${calories.roundToInt()} kcal"
            } else {
                "Saved $km"
            }
        }
    }

    fun discardCardio() {
        stopGpsTracking()
        stopRunService()
        viewModelScope.launch {
            repo.persistActiveCardio(null)
            _message.value = "Run discarded"
        }
    }

    /** Manual entry for a run that was timed elsewhere. */
    fun addCardio(kind: String, minutes: Int, distanceKm: Double, note: String) {
        val durationMs = minutes.coerceIn(1, 1440) * 60_000L
        val now = System.currentTimeMillis()
        val baseline = healthBaseline()
        val calories = CardioCalc.estimateKcal(baseline.weightKg, durationMs, distanceKm, kind, baseline.heightCm) ?: 0.0
        val entry = CardioEntry(
            kind = kind,
            startedAt = now - durationMs,
            finishedAt = now,
            distanceKm = distanceKm,
            calories = calories,
            weightKg = baseline.weightKg ?: 0.0,
            note = note.trim(),
        )
        viewModelScope.launch {
            repo.saveCardio(entry)
            _message.value = "Run saved"
        }
    }

    fun deleteCardio(id: String) {
        viewModelScope.launch {
            repo.deleteCardio(id)
            _message.value = "Deleted"
        }
    }

    /**
     * Writes the run's GPS route as a GPX file into the app cache and hands it to the system
     * share sheet, so it can be imported into Strava, Komoot and friends.
     */
    fun exportGpx(entry: CardioEntry) {
        if (entry.route.size < 2) {
            _message.value = "No GPS route recorded for this run"
            return
        }
        viewModelScope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    val dir = java.io.File(getApplication<Application>().cacheDir, "exports").apply { mkdirs() }
                    val stamp = java.text.SimpleDateFormat("yyyy-MM-dd-HHmm", java.util.Locale.US)
                        .format(java.util.Date(entry.startedAt))
                    val out = java.io.File(dir, "starreacher-" + entry.kind.lowercase() + "-" + stamp + ".gpx")
                    out.writeText(RouteMath.toGpx(entry.route, entry.note.ifBlank { entry.kind }))
                    out
                }
                val app = getApplication<Application>()
                val uri = androidx.core.content.FileProvider.getUriForFile(
                    app,
                    app.packageName + ".updates",
                    file,
                )
                val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type = "application/gpx+xml"
                    putExtra(android.content.Intent.EXTRA_STREAM, uri)
                    addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                app.startActivity(android.content.Intent.createChooser(intent, "Share GPX route"))
                _message.value = "GPX export ready"
            } catch (e: Exception) {
                _message.value = "Export failed: " + (e.message ?: e.javaClass.simpleName)
            }
        }
    }

    // ---- profile, weigh-ins and diet ----------------------------------------------------

    fun openProfile() {
        _screen.value = Screen.Profile
    }

    fun closeProfile() {
        _screen.value = Screen.Programs
    }

    fun saveProfile(profile: CoachProfile) {
        viewModelScope.launch {
            repo.saveProfile(profile)
            _message.value = "Profile saved"
        }
    }

    fun addWeighIn(weight: String, note: String = "") {
        val text = weight.trim()
        if (text.isBlank()) return
        viewModelScope.launch {
            repo.saveWeighIn(WeighIn(weight = text, note = note.trim()))
            val s = repo.settings.value
            runCatching {
                repo.saveSettings(
                    s.copy(profile = s.profile.copy(bodyWeight = text, updatedAt = System.currentTimeMillis())),
                )
            }
            scheduleHabits(repo.settings.value)
            _message.value = "Weigh-in saved"
            refreshWidget()
        }
    }

    fun deleteWeighIn(id: String) {
        viewModelScope.launch {
            repo.deleteWeighIn(id)
            _message.value = "Weigh-in deleted"
        }
    }

    fun openDiet() {
        _screen.value = Screen.Diet
    }

    fun closeDiet() {
        _screen.value = Screen.Programs
    }

    fun saveFood(food: Food) {
        viewModelScope.launch {
            repo.saveFood(food)
            _message.value = "Food saved"
        }
    }

    fun deleteFood(id: String) {
        viewModelScope.launch {
            repo.deleteFood(id)
            _message.value = "Food deleted"
        }
    }

    /** Logs [servings] of [food] for [dayKey] (default today). */
    fun logFood(food: Food, servings: Double, dayKey: String = DietCalc.todayKey()) {
        viewModelScope.launch {
            val entry = DietCalc.scale(food, servings)
                .copy(at = DietCalc.logTimestamp(dayKey))
            repo.saveDiaryEntry(entry)
            _message.value = if (dayKey == DietCalc.todayKey()) "Logged" else "Logged to ${DietCalc.dayLabel(dayKey)}"
            refreshWidget()
        }
    }

    /** Re-scales an already-logged entry (e.g. 1 serving -> 1.5) without deleting and re-adding. */
    fun updateDiaryEntry(entry: DiaryEntry, servings: Double) {
        viewModelScope.launch {
            repo.saveDiaryEntry(DietCalc.rescale(entry, servings))
            _message.value = "Updated"
            refreshWidget()
        }
    }

    fun deleteDiaryEntry(id: String) {
        viewModelScope.launch {
            repo.deleteDiaryEntry(id)
            _message.value = "Removed"
        }
    }

    /** Marks today (or [dayKey]) as logged so it counts toward the weight timeline. */
    fun markDayLogged(dayKey: String = DietCalc.todayKey()) {
        viewModelScope.launch {
            repo.markDayLogged(dayKey)
            _message.value = "Day marked logged"
            scheduleDietReminder(repo.settings.value)
        }
    }

    /** Unmarks [dayKey] so it no longer counts toward the timeline. */
    fun unmarkDayLogged(dayKey: String = DietCalc.todayKey()) {
        viewModelScope.launch {
            repo.unmarkDayLogged(dayKey)
            _message.value = "Day unmarked"
        }
    }

    fun isDayLogged(dayKey: String = DietCalc.todayKey()): Boolean = repo.isDayLogged(dayKey)

    fun saveTargets(
        calories: Int,
        proteinGrams: Int,
        carbsGrams: Int = 0,
        fatGrams: Int = 0,
    ) {
        viewModelScope.launch {
            val s = repo.settings.value
            repo.saveSettings(
                s.copy(
                    calorieTarget = calories.coerceAtLeast(0),
                    proteinTargetGrams = proteinGrams.coerceAtLeast(0),
                    carbsTargetGrams = carbsGrams.coerceAtLeast(0),
                    fatTargetGrams = fatGrams.coerceAtLeast(0),
                ),
            )
            _message.value = "Targets saved"
            refreshWidget()
        }
    }

    /**
     * Handles a scanned barcode. A code already in the library, or an OpenFoodFacts hit, is handed
     * to the quantity dialog through [pendingLog] instead of being logged at one serving; an
     * OpenFoodFacts hit is saved to the library when that log is confirmed. A miss leaves the code
     * in [scanPrefill] so the add-food dialog can open filled in.
     */
    fun scanBarcode(code: String) {
        val trimmed = code.trim()
        if (trimmed.isEmpty()) return
        repo.foods.value.firstOrNull { it.barcode == trimmed }?.let {
            _pendingLog.value = PendingLog(food = it, saveToLibrary = false)
            return
        }
        viewModelScope.launch {
            _foodBusy.value = true
            val found = runCatching { OpenFoodFacts.lookup(trimmed) }.getOrNull()
            _foodBusy.value = false
            if (found != null) {
                val saved = found.copy(barcode = found.barcode.ifBlank { trimmed })
                _pendingLog.value = PendingLog(food = saved, saveToLibrary = true)
            } else {
                _scanPrefill.value = trimmed
            }
        }
    }

    /** Clears the scanned food once the quantity dialog has taken it. */
    fun clearPendingLog() {
        _pendingLog.value = null
    }

    fun clearScanPrefill() {
        _scanPrefill.value = null
    }

    private var foodSearchJob: Job? = null

    /**
     * Auto-search as the user types. A short debounce avoids one request per keystroke, the last
     * query wins, and hits that are already in the library are dropped before they reach
     * [remoteFoods] so the UI can list saved foods first.
     */
    fun searchOpenFoodFacts(query: String) {
        val q = query.trim()
        foodSearchJob?.cancel()
        if (q.length < 2) {
            _foodBusy.value = false
            _remoteFoods.value = null
            return
        }
        foodSearchJob = viewModelScope.launch {
            delay(350)
            _foodBusy.value = true
            val hits = runCatching { OpenFoodFacts.search(q) }.getOrDefault(emptyList())
            if (isActive) {
                _remoteFoods.value = DietCalc.dedupeRemote(repo.foods.value, hits)
                _foodBusy.value = false
            }
        }
    }

    fun clearRemoteFoods() {
        _remoteFoods.value = null
    }

    /** Saves an OpenFoodFacts hit to the library (unless it is already there) and logs [servings]. */
    fun acceptRemoteFood(
        food: Food,
        servings: Double = 1.0,
        dayKey: String = DietCalc.todayKey(),
    ) {
        viewModelScope.launch {
            val existing = repo.foods.value.firstOrNull {
                (food.barcode.isNotBlank() && it.barcode == food.barcode) ||
                    it.name.equals(food.name, ignoreCase = true)
            }
            val target = existing ?: food
            if (existing == null) repo.saveFood(food)
            repo.saveDiaryEntry(
                DietCalc.scale(target, servings).copy(at = DietCalc.logTimestamp(dayKey)),
            )
            _remoteFoods.value = null
            _message.value = if (existing != null) {
                "Logged ${target.name}"
            } else {
                "Saved and logged ${target.name}"
            }
            refreshWidget()
        }
    }

    private fun maybeRemindWeighIn() {
        val app = getApplication<Application>()
        val s = repo.settings.value
        if (!s.weighInReminderEnabled) return
        val list = repo.weighIns.value
        val now = System.currentTimeMillis()
        if (!HabitCadence.isWeighInDue(list, s.weighInReminderEveryDays, s.weighInLastNotifiedAt, now, s.weighInReminderStartedAt)) return
        if (!NotificationManagerCompat.from(app).areNotificationsEnabled()) return
        val latest = list.maxOfOrNull { it.at }
        val days = latest?.let { ((now - it).coerceAtLeast(0L) / 86_400_000L).toInt() }
        runCatching { HabitNotifier.notifyWeighIn(app, days) }
        viewModelScope.launch {
            val updated = repo.settings.value.copy(weighInLastNotifiedAt = now)
            repo.saveSettings(updated)
            scheduleHabits(updated)
        }
    }

    /** Asks the launcher to redraw any placed home-screen widget. */
    private fun refreshWidget() {
        runCatching { StarWidgetProvider.requestUpdate(getApplication()) }
    }

    /** Arms the gym-day and weigh-in alarms; called whenever the relevant settings change. */
    private fun scheduleHabits(settings: AppSettings = repo.settings.value) {
        runCatching { HabitScheduler.schedule(getApplication(), settings, repo.weighIns.value) }
    }

    // ---- check-ups ----------------------------------------------------------------------

    fun openCheckups() {
        _screen.value = Screen.Checkups
    }

    fun closeCheckups() {
        _screen.value = Screen.Programs
    }

    /**
     * Stores [uri] as the check-up's progress photo (replacing an older one) and returns its id,
     * or null when the image could not be decoded.
     */
    private suspend fun saveCheckupPhoto(checkup: Checkup, uri: Uri): String? {
        val jpeg = withContext(Dispatchers.IO) {
            PhotoProcessing.loadJpeg(getApplication(), uri)
        } ?: return null
        val existing = repo.photos.value.firstOrNull { it.checkupId == checkup.id }
        val photo = (existing ?: ProgressPhoto(checkupId = checkup.id)).copy(
            createdAt = checkup.createdAt,
            weight = checkup.weight.trim().ifBlank { existing?.weight.orEmpty() },
        )
        repo.savePhoto(photo, jpeg)
        return photo.id
    }

    fun saveCheckup(checkup: Checkup, photoUri: Uri? = null) {
        viewModelScope.launch {
            var saved = checkup
            if (photoUri != null) {
                val photoId = saveCheckupPhoto(checkup, photoUri)
                if (photoId != null) {
                    saved = saved.copy(photoId = photoId)
                } else {
                    _message.value = "Couldn't read that photo"
                }
            }
            repo.saveCheckup(saved)
            // Keep the profile weight in step so the AI coach and calorie estimates don't drift.
            if (checkup.weight.isNotBlank()) {
                val s = repo.settings.value
                repo.saveSettings(
                    s.copy(
                        profile = s.profile.copy(
                            bodyWeight = checkup.weight.trim(),
                            updatedAt = System.currentTimeMillis(),
                        ),
                    ),
                )
            }
            val s = repo.settings.value
            if (s.checkupNudgeDayKey.isNotBlank()) {
                repo.saveSettings(s.copy(checkupNudgeDayKey = ""))
            }
            CheckupNotifier.cancel(getApplication())
            scheduleCheckupReminder(repo.settings.value)
            _message.value = "Check-up saved"
        }
    }

    fun deleteCheckup(id: String) {
        viewModelScope.launch {
            repo.deleteCheckup(id)
            scheduleCheckupReminder(repo.settings.value)
            _message.value = "Check-up deleted"
        }
    }

    /**
     * Starts (or re-posts) the persistent check-up nudge when one is due and not already showing
     * for today. Returns silently with the app closed — [CheckupAlarmReceiver] is the fallback.
     */
    private fun maybeRemindCheckup() {
        val app = getApplication<Application>()
        val s = repo.settings.value
        val checkups = repo.checkups.value
        val deferrals = repo.deferrals.value
        val now = System.currentTimeMillis()
        if (!NotificationManagerCompat.from(app).areNotificationsEnabled()) return

        val dueDay = CheckupReminder.dueDayKey(s, checkups, deferrals, now)
        if (dueDay != null) {
            runCatching { CheckupReminder.notify(app, checkups, now) }
            viewModelScope.launch {
                val updated = repo.settings.value.copy(
                    checkupLastNotifiedAt = now,
                    checkupNudgeDayKey = dueDay,
                )
                repo.saveSettings(updated)
                scheduleCheckupReminder(updated)
            }
            return
        }
        // If today's nudge is still active, keep it visible.
        if (CheckupReminder.activeDay(s, checkups, deferrals, now) != null) {
            runCatching { CheckupReminder.notify(app, checkups, now) }
        }
    }

    /**
     * Stores the reason the user skipped today's check-up and dismisses the nudge. The reason is
     * handed to the coach (see [CoachAdvisor] / [ProgramPlanner]) and synced with the rest.
     */
    fun deferCheckup(reason: String, code: String = "") {
        val text = reason.trim()
        val c = code.trim()
        if (text.isEmpty() && c.isEmpty()) {
            _message.value = "Please give a reason"
            return
        }
        val now = System.currentTimeMillis()
        val deferral = CheckupDeferral(
            dayKey = CheckupCadence.dayKey(now),
            code = c,
            reason = text.take(300),
            at = now,
        )
        viewModelScope.launch {
            repo.saveDeferral(deferral)
            val s = repo.settings.value
            repo.saveSettings(s.copy(checkupNudgeDayKey = ""))
            CheckupNotifier.cancel(getApplication())
            scheduleCheckupReminder(repo.settings.value)
            _reasonPrompt.value = false
            _message.value = "Reason saved for your coach"
        }
    }

    fun promptCheckupReason() {
        _reasonPrompt.value = true
    }

    /**
     * "Remind me tonight": hides the nudge until the snooze ends, then the alarm brings it back.
     * The scheduler treats a snooze as handled, so nothing fires until [AppSettings.checkupSnoozeUntil].
     */
    fun snoozeCheckup() {
        val now = System.currentTimeMillis()
        viewModelScope.launch {
            val s = repo.settings.value
            repo.saveSettings(s.copy(checkupSnoozeUntil = CheckupCadence.eveningSnoozeUntil(now)))
            CheckupNotifier.cancel(getApplication())
            scheduleCheckupReminder(repo.settings.value)
            _message.value = "Reminding you tonight"
        }
    }

    fun dismissReasonPrompt() {
        _reasonPrompt.value = false
    }

    /** Arms the system alarm so the nudge fires even when the app is closed. */
    private fun scheduleCheckupReminder(settings: AppSettings = repo.settings.value) {
        runCatching {
            CheckupScheduler.schedule(
                getApplication(),
                settings,
                repo.checkups.value,
                repo.deferrals.value,
            )
        }
    }

    /** Arms the evening "log your food" reminder; called when settings or the logged flag change. */
    private fun scheduleDietReminder(settings: AppSettings = repo.settings.value) {
        runCatching {
            DietScheduler.schedule(
                getApplication(),
                settings,
                repo.dayLogs.value,
            )
        }
    }

    // ---- progress photos + AI iterations -------------------------------------------------

    fun openPhotos() {
        _screen.value = Screen.Photos
    }

    fun closePhotos() {
        _screen.value = Screen.Programs
    }

    fun photoFile(photo: ProgressPhoto) = repo.photoFile(photo)

    fun addPhoto(uri: Uri) {
        viewModelScope.launch {
            _busy.value = "Saving photo…"
            try {
                val jpeg = withContext(Dispatchers.IO) {
                    PhotoProcessing.loadJpeg(getApplication(), uri)
                }
                if (jpeg == null) {
                    _message.value = "Couldn't read that image"
                } else {
                    val defaultWeight = repo.settings.value.profile.bodyWeight.trim()
                    repo.savePhoto(ProgressPhoto(weight = defaultWeight), jpeg)
                    _message.value = "Progress photo saved"
                }
            } catch (e: Exception) {
                _message.value = "Photo failed: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                _busy.value = null
            }
        }
    }

    fun updatePhoto(photo: ProgressPhoto) {
        viewModelScope.launch {
            repo.updatePhotoMetadata(photo)
            _message.value = "Photo updated"
        }
    }

    fun deletePhoto(id: String) {
        viewModelScope.launch {
            repo.deletePhoto(id)
            _message.value = "Photo deleted"
        }
    }

    /**
     * Asks the coach to design the next iteration of [programId] from logged workouts, profile
     * goals and (optionally) the most recent progress photos, then saves and opens it.
     */
    fun planIteration(programId: String, userNote: String, includePhotos: Boolean) {
        if (_planBusy.value) return
        val s = repo.settings.value
        if (!s.isAiConfigured()) {
            _message.value = "Configure the AI coach in Settings first"
            return
        }
        _planBusy.value = true
        viewModelScope.launch {
            _busy.value = "Designing next iteration…"
            _lastPlan.value = null
            try {
                val base = repo.store.program(programId)
                if (base == null) {
                    _message.value = "Program not found"
                    return@launch
                }
                val plannerPhotos = if (includePhotos) {
                    repo.photos.value.take(4).sortedBy { it.createdAt }.mapNotNull { photo ->
                        val url = withContext(Dispatchers.IO) {
                            PhotoProcessing.dataUrlFromFile(repo.photoFile(photo))
                        }
                        url?.let { PlannerPhoto(photo, it) }
                    }
                } else {
                    emptyList()
                }
                val planner = repo.newPlanner(s)
                val result = planner.plan(
                    PlanRequest(
                        base = base,
                        history = repo.history.value,
                        profile = s.profile,
                        photos = plannerPhotos,
                        userNote = userNote,
                        deferrals = repo.deferrals.value,
                    )
                )
                val saved = repo.saveProgram(result.program)
                _lastPlan.value = PlanOutcome(
                    programId = saved.id,
                    programName = saved.name,
                    summary = result.summary.ifBlank { "New iteration created." },
                )
                _busy.value = null
                openProgram(saved.id)
            } catch (e: Exception) {
                _message.value = "Iteration failed: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                _planBusy.value = false
                _busy.value = null
            }
        }
    }

    fun clearLastPlan() {
        _lastPlan.value = null
    }
}
