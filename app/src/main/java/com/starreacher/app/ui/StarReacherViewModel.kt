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
import com.starreacher.app.data.Checkup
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
import com.starreacher.app.data.TrackMath
import com.starreacher.app.data.newId
import com.starreacher.app.location.LocationTracker
import com.starreacher.app.notify.CheckupReminder
import com.starreacher.app.notify.CheckupScheduler
import com.starreacher.app.notify.RestNotifier
import com.starreacher.app.notify.Sfx
import com.starreacher.app.sync.SyncResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
    data object Cardio : Screen
    data object Checkups : Screen
    data object Settings : Screen
    data object Chat : Screen
}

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

    /** Files removed on this device that are still on the backup server, awaiting confirmation. */
    private val _pendingDeletions = MutableStateFlow<List<String>>(emptyList())
    val pendingDeletions: StateFlow<List<String>> = _pendingDeletions.asStateFlow()

    private var seededSetId: String? = null
    private var chatHistory: List<AiMessage> = emptyList()
    private var lastRestNotificationSecond: Long = -1L
    private var locationTracker: LocationTracker? = null
    private var autoModelsAttempted = false

    init {
        viewModelScope.launch {
            repo.bootstrap()
            val s = repo.store.settings()
            if (s.autoSync && s.isRemoteConfigured()) {
                runCatching { runSync() }
            }
            var effective = s
            if (s.checkupReminderStartedAt <= 0L) {
                effective = s.copy(checkupReminderStartedAt = System.currentTimeMillis())
                runCatching { repo.saveSettings(effective) }
            }
            maybeRemindCheckup()
            scheduleCheckupReminder(effective)
            autoCheckUpdate(effective)
            if (repo.activeCardio.value?.autoTrack == true) startGpsTracking()
        }
        // Hourly check-up reminder check.
        viewModelScope.launch {
            while (true) {
                delay(60 * 60_000L)
                maybeRemindCheckup()
            }
        }
        // Cardio timer ticker: keeps the elapsed clock moving while a run is active.
        viewModelScope.launch {
            while (true) {
                delay(250)
                if (repo.activeCardio.value != null) _clock.value = System.currentTimeMillis()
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
                }
                if (s != null) _clock.value = System.currentTimeMillis()
            }
        }
    }

    override fun onCleared() {
        stopGpsTracking()
        super.onCleared()
    }

    fun clearMessage() {
        _message.value = null
    }

    fun navigate(screen: Screen) {
        _screen.value = screen
    }

    /** Handles notification taps that open a specific screen (see CheckupNotifier). */
    fun handleIntentAction(action: String?) {
        if (action == MainActivity.ACTION_CHECKUPS) {
            _screen.value = Screen.Checkups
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
            _message.value = "Settings saved"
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
     * Syncs; when "ask before deleting from the server" is on, remote removals are deferred and
     * surfaced through [pendingDeletions] so the user can approve them.
     */
    private suspend fun runSync(): SyncResult {
        val ask = repo.settings.value.confirmRemoteDeletions
        val result = repo.sync(propagateDeletions = !ask)
        if (ask && result.skippedDeletions.isNotEmpty()) {
            _pendingDeletions.value = result.skippedDeletions
        }
        return result
    }

    private suspend fun refreshOpenProgram() {
        val open = _openProgram.value ?: return
        _openProgram.value = repo.store.program(open.id)
    }

    /** User approved removing the deleted-on-device files from the backup server. */
    fun confirmPendingDeletions() {
        val names = _pendingDeletions.value
        if (names.isEmpty()) return
        _pendingDeletions.value = emptyList()
        viewModelScope.launch {
            _busy.value = "Removing from server…"
            try {
                val result = repo.sync(propagateDeletions = true)
                _message.value = if (result.ok) result.summary() else result.errors.first()
                refreshOpenProgram()
            } catch (e: Exception) {
                _message.value = "Sync failed: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                _busy.value = null
            }
        }
    }

    fun dismissPendingDeletions() {
        _pendingDeletions.value = emptyList()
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
        val secondKey = (remainingMs + 999L) / 1000L
        if (secondKey == lastRestNotificationSecond) return
        lastRestNotificationSecond = secondKey
        runCatching { RestNotifier.updateRest(app, remainingMs, session) }
    }

    private fun clearRestNotification() {
        if (lastRestNotificationSecond < 0L) return
        lastRestNotificationSecond = -1L
        runCatching { RestNotifier.clear(getApplication()) }
    }

    private fun announceRestDone(session: WorkoutSession) {
        val app = getApplication<Application>()
        val s = repo.settings.value
        runCatching { RestNotifier.clear(app) }
        lastRestNotificationSecond = -1L
        if (s.restSoundEnabled) Sfx.playRestDone(app)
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
        if (!repo.settings.value.finishSoundEnabled) return
        val app = getApplication<Application>()
        viewModelScope.launch {
            delay(450)
            runCatching {
                if (fullyCompleted) Sfx.playFinishFull(app) else Sfx.playFinishPartial(app)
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
                val text = advisor.advise(entry, repo.recentBefore(entry), repo.programFor(entry), s.profile)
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
        val extra = repo.settings.value.transitionExtraSeconds.coerceIn(0, 600) * 1000L
        if (repo.settings.value.setSoundEnabled) {
            runCatching { Sfx.playCheckpoint(getApplication<Application>()) }
        }
        viewModelScope.launch {
            commitSession(current.completeCurrentSet(now, weight, reps, extra))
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
        HealthCalc.resolve(repo.settings.value.profile, repo.checkups.value)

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
            if (autoTrack) startGpsTracking()
        }
    }

    /** Turns GPS distance tracking on or off for the run in progress. */
    fun updateCardioAutoTrack(enabled: Boolean) {
        val active = repo.activeCardio.value ?: return
        viewModelScope.launch {
            repo.persistActiveCardio(active.copy(autoTrack = enabled))
            if (enabled) startGpsTracking() else stopGpsTracking()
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
        viewModelScope.launch {
            repo.persistActiveCardio(
                active.copy(
                    distanceKm = km,
                    lastLat = if (decision.moveAnchor) lat else active.lastLat,
                    lastLon = if (decision.moveAnchor) lon else active.lastLon,
                    lastFixAt = if (decision.moveAnchor) at else active.lastFixAt,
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
        val calories = CardioCalc.estimateKcal(
            baseline.weightKg,
            now - active.startedAt,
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
        )
        stopGpsTracking()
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

    private fun maybeRemindCheckup() {
        val app = getApplication<Application>()
        val s = repo.settings.value
        val list = repo.checkups.value
        val now = System.currentTimeMillis()
        if (!CheckupReminder.shouldNotify(list, s, now)) return
        if (!NotificationManagerCompat.from(app).areNotificationsEnabled()) return
        runCatching { CheckupReminder.notify(app, list, now) }
        viewModelScope.launch {
            val updated = repo.settings.value.copy(checkupLastNotifiedAt = now)
            repo.saveSettings(updated)
            scheduleCheckupReminder(updated)
        }
    }

    /** Arms the system alarm so the reminder fires even when the app is closed. */
    private fun scheduleCheckupReminder(settings: AppSettings = repo.settings.value) {
        runCatching {
            CheckupScheduler.schedule(
                getApplication(),
                settings,
                repo.checkups.value,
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
