package com.starreacher.app.data

import com.starreacher.app.ai.AgentHost
import com.starreacher.app.ai.CoachAdvisor
import com.starreacher.app.ai.ProgramPlanner
import com.starreacher.app.ai.AiClient
import com.starreacher.app.ai.OpenAiClient
import com.starreacher.app.ai.WorkoutAgent
import com.starreacher.app.importer.MarkdownImporter
import com.starreacher.app.sync.SyncEngine
import com.starreacher.app.sync.SyncResult
import com.starreacher.app.sync.TrashBatch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Single entry point used by the UI and the AI agent. Owns the on-device store and exposes
 * suspend helpers for programs, settings, markdown import, sync and agent conversations.
 */
class AppRepository(val store: WorkoutStore) : AgentHost {

    private val _programs = MutableStateFlow<List<WorkoutProgram>>(emptyList())
    val programs: StateFlow<List<WorkoutProgram>> = _programs.asStateFlow()

    private val _settings = MutableStateFlow(AppSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _syncState = MutableStateFlow(SyncState())
    val syncState: StateFlow<SyncState> = _syncState.asStateFlow()

    private val _lastSync = MutableStateFlow<SyncResult?>(null)
    val lastSync: StateFlow<SyncResult?> = _lastSync.asStateFlow()

    private val _session = MutableStateFlow<WorkoutSession?>(null)
    val session: StateFlow<WorkoutSession?> = _session.asStateFlow()

    private val _history = MutableStateFlow<List<HistoryEntry>>(emptyList())
    val history: StateFlow<List<HistoryEntry>> = _history.asStateFlow()

    private val _lastFinished = MutableStateFlow<HistoryEntry?>(null)
    val lastFinished: StateFlow<HistoryEntry?> = _lastFinished.asStateFlow()

    private val _photos = MutableStateFlow<List<ProgressPhoto>>(emptyList())
    val photos: StateFlow<List<ProgressPhoto>> = _photos.asStateFlow()

    private val _cardio = MutableStateFlow<List<CardioEntry>>(emptyList())
    val cardio: StateFlow<List<CardioEntry>> = _cardio.asStateFlow()

    private val _activeCardio = MutableStateFlow<ActiveCardio?>(null)
    val activeCardio: StateFlow<ActiveCardio?> = _activeCardio.asStateFlow()

    private val _checkups = MutableStateFlow<List<Checkup>>(emptyList())
    val checkups: StateFlow<List<Checkup>> = _checkups.asStateFlow()

    private val _weighIns = MutableStateFlow<List<WeighIn>>(emptyList())
    val weighIns: StateFlow<List<WeighIn>> = _weighIns.asStateFlow()

    private val _foods = MutableStateFlow<List<Food>>(emptyList())
    val foods: StateFlow<List<Food>> = _foods.asStateFlow()

    private val _diary = MutableStateFlow<List<DiaryEntry>>(emptyList())
    val diary: StateFlow<List<DiaryEntry>> = _diary.asStateFlow()

    private val _deferrals = MutableStateFlow<List<CheckupDeferral>>(emptyList())
    val deferrals: StateFlow<List<CheckupDeferral>> = _deferrals.asStateFlow()

    private val _dayLogs = MutableStateFlow<List<DayLog>>(emptyList())
    val dayLogs: StateFlow<List<DayLog>> = _dayLogs.asStateFlow()

    private var selectedProgramId: String? = null
    private var lastFinishedSnapshot: WorkoutSession? = null

    /** One sync at a time: overlapping runs would read and rewrite sync_state.json blindly. */
    private val syncMutex = Mutex()

    suspend fun bootstrap() {
        refreshPrograms()
        _settings.value = store.settings()
        _syncState.value = store.syncState()
        refreshHistory()
        refreshPhotos()
        refreshCardio()
        refreshCheckups()
        refreshDeferrals()
        refreshWeighIns()
        refreshFoods()
        refreshDiary()
        refreshDayLogs()
        _activeCardio.value = store.activeCardio()
        val saved = store.activeSession()
        if (saved != null && !saved.isFinished) {
            _session.value = saved.tick(System.currentTimeMillis())
        }
    }

    suspend fun refreshHistory() {
        _history.value = store.history()
    }

    suspend fun refreshPhotos() {
        _photos.value = store.photos()
    }

    suspend fun savePhoto(photo: ProgressPhoto, jpeg: ByteArray) {
        store.savePhoto(photo, jpeg)
        refreshPhotos()
    }

    suspend fun deletePhoto(id: String) {
        store.deletePhoto(id)
        tombstone("${SyncEngine.PHOTOS_DIR}$id.jpg", "${SyncEngine.PHOTOS_DIR}$id.json")
        refreshPhotos()
    }

    suspend fun updatePhotoMetadata(photo: ProgressPhoto) {
        store.savePhotoMetadata(photo)
        refreshPhotos()
    }

    fun photoFile(photo: ProgressPhoto) = store.photoFile(photo)

    suspend fun refreshCardio() {
        _cardio.value = store.cardio()
    }

    suspend fun refreshCheckups() {
        _checkups.value = store.checkups()
    }

    suspend fun saveCardio(entry: CardioEntry) {
        store.saveCardio(entry)
        refreshCardio()
    }

    suspend fun deleteCardio(id: String) {
        store.deleteCardio(id)
        tombstone("${SyncEngine.CARDIO_DIR}$id.json")
        refreshCardio()
    }

    suspend fun persistActiveCardio(active: ActiveCardio?) {
        _activeCardio.value = active
        store.saveActiveCardio(active)
    }

    suspend fun saveCheckup(checkup: Checkup) {
        store.saveCheckup(checkup)
        refreshCheckups()
    }

    suspend fun deleteCheckup(id: String) {
        store.deleteCheckup(id)
        tombstone("${SyncEngine.CHECKUPS_DIR}$id.json")
        refreshCheckups()
    }

    suspend fun refreshWeighIns() {
        _weighIns.value = store.weighIns()
    }

    suspend fun saveWeighIn(entry: WeighIn) {
        store.saveWeighIn(entry)
        refreshWeighIns()
    }

    suspend fun deleteWeighIn(id: String) {
        store.deleteWeighIn(id)
        tombstone("${SyncEngine.WEIGHINS_DIR}$id.json")
        refreshWeighIns()
    }

    suspend fun refreshFoods() {
        _foods.value = store.foods()
    }

    suspend fun saveFood(food: Food) {
        store.saveFood(food)
        refreshFoods()
    }

    suspend fun deleteFood(id: String) {
        store.deleteFood(id)
        tombstone("${SyncEngine.FOODS_DIR}$id.json")
        refreshFoods()
    }

    suspend fun refreshDiary() {
        _diary.value = store.diary()
    }

    suspend fun refreshDeferrals() {
        _deferrals.value = store.deferrals()
    }

    suspend fun saveDeferral(deferral: CheckupDeferral) {
        store.saveDeferral(deferral)
        refreshDeferrals()
    }

    suspend fun deleteDeferral(id: String) {
        store.deleteDeferral(id)
        tombstone("${SyncEngine.DEFERRALS_DIR}$id.json")
        refreshDeferrals()
    }

    suspend fun saveDiaryEntry(entry: DiaryEntry) {
        store.saveDiaryEntry(entry)
        refreshDiary()
    }

    suspend fun deleteDiaryEntry(id: String) {
        store.deleteDiaryEntry(id)
        tombstone("${SyncEngine.DIARY_DIR}$id.json")
        refreshDiary()
    }

    suspend fun refreshDayLogs() {
        _dayLogs.value = store.dayLogs()
    }

    /** Marks [dayKey] as logged so the day counts toward the weight timeline. Idempotent. */
    suspend fun markDayLogged(dayKey: String) {
        val now = System.currentTimeMillis()
        val existing = _dayLogs.value.firstOrNull { it.dayKey == dayKey }
        if (existing?.logged == true) return
        val log = (existing ?: DayLog(id = dayKey, dayKey = dayKey)).copy(logged = true, at = now)
        store.saveDayLog(log)
        refreshDayLogs()
    }

    /** Unmarks [dayKey] so the day no longer counts toward the timeline. Idempotent. */
    suspend fun unmarkDayLogged(dayKey: String) {
        val existing = _dayLogs.value.firstOrNull { it.dayKey == dayKey } ?: return
        if (!existing.logged) return
        val log = existing.copy(logged = false, at = System.currentTimeMillis())
        store.saveDayLog(log)
        refreshDayLogs()
    }

    fun isDayLogged(dayKey: String): Boolean =
        _dayLogs.value.any { it.dayKey == dayKey && it.logged }

    suspend fun saveProfile(profile: CoachProfile) {
        saveSettings(_settings.value.copy(profile = profile.copy(updatedAt = System.currentTimeMillis())))
    }

    /** In-memory update without touching disk; used for in-progress text edits. */
    fun updateSessionInMemory(session: WorkoutSession?) {
        _session.value = session
    }

    suspend fun persistSession(session: WorkoutSession?) {
        _session.value = session
        store.saveActiveSession(session)
    }

    /** Persists the finished session to history and clears the active session. */
    suspend fun finishSession(session: WorkoutSession): HistoryEntry {
        val prior = store.history()
        val entry = HistoryCalc.historyEntryFor(session, prior)
        store.saveHistoryEntry(entry)
        store.saveActiveSession(null)
        lastFinishedSnapshot = session
        _session.value = null
        _lastFinished.value = entry
        refreshHistory()
        return entry
    }

    fun clearLastFinished() {
        _lastFinished.value = null
        lastFinishedSnapshot = null
    }

    /** Stores a coaching note on an existing history entry (and refreshes the summary if open). */
    suspend fun saveAdvice(entryId: String, advice: String): HistoryEntry? {
        val entry = store.history().firstOrNull { it.id == entryId } ?: return null
        val updated = entry.copy(
            advice = advice.trim(),
            advisedAt = if (advice.isBlank()) 0L else System.currentTimeMillis(),
        )
        store.saveHistoryEntry(updated)
        if (_lastFinished.value?.id == entryId) _lastFinished.value = updated
        refreshHistory()
        return updated
    }

    /** Earlier sessions to give the coach context, newest first, excluding [entry]. */
    fun recentBefore(entry: HistoryEntry, max: Int = 3): List<HistoryEntry> =
        _history.value
            .filter { it.id != entry.id && it.finishedAt <= entry.finishedAt && it.sets.isNotEmpty() }
            .sortedByDescending { it.finishedAt }
            .take(max)

    suspend fun programFor(entry: HistoryEntry): WorkoutProgram? {
        val id = entry.programId.takeIf { it.isNotBlank() }
        if (id != null) store.program(id)?.let { return it }
        return _programs.value.firstOrNull()
    }

    suspend fun startSession(session: WorkoutSession) {
        store.saveActiveSession(session)
        _session.value = session
        _lastFinished.value = null
        lastFinishedSnapshot = null
    }

    /** Removes the just-finished history entry and reopens the session with its last set undone. */
    suspend fun undoFinish(): WorkoutSession? {
        val entry = _lastFinished.value ?: return null
        val snapshot = lastFinishedSnapshot ?: return null
        store.deleteHistoryEntry(entry.id)
        val reopened = snapshot.undoLastSet()
        lastFinishedSnapshot = null
        store.saveActiveSession(reopened)
        _session.value = reopened
        _lastFinished.value = null
        refreshHistory()
        return reopened
    }

    suspend fun deleteHistory(id: String) {
        store.deleteHistoryEntry(id)
        tombstone("${SyncEngine.HISTORY_DIR}$id.json")
        refreshHistory()
    }

    /** Queues remote names for deletion so the next sync removes the server copies. */
    private suspend fun tombstone(vararg names: String) {
        store.recordPendingDeletes(names.toList())
    }

    suspend fun refreshPrograms() {
        _programs.value = store.programs()
    }

    fun selectProgram(id: String?) {
        selectedProgramId = id
    }

    fun selectedId(): String? = selectedProgramId

    override suspend fun currentProgram(): WorkoutProgram? {
        val id = selectedProgramId ?: return _programs.value.firstOrNull()
        return store.program(id)
    }

    override suspend fun saveProgram(program: WorkoutProgram): WorkoutProgram {
        val saved = store.saveProgram(program)
        refreshPrograms()
        return saved
    }

    override suspend fun importMarkdown(markdown: String, name: String?): WorkoutProgram {
        val parsed = MarkdownImporter.parse(markdown, name).program
        return saveProgram(parsed)
    }

    suspend fun deleteProgram(id: String) {
        store.deleteProgram(id)
        tombstone("${SyncEngine.WORKOUTS_DIR}$id.json")
        if (selectedProgramId == id) selectedProgramId = null
        refreshPrograms()
    }

    suspend fun saveSettings(settings: AppSettings) {
        store.saveSettings(settings)
        _settings.value = settings
    }

    suspend fun sync(propagateDeletions: Boolean = true): SyncResult = syncMutex.withLock {
        val result = SyncEngine(store).sync(_settings.value, propagateDeletions)
        _lastSync.value = result
        _syncState.value = store.syncState()
        refreshPrograms()
        refreshHistory()
        refreshPhotos()
        refreshCardio()
        refreshCheckups()
        refreshWeighIns()
        refreshFoods()
        refreshDiary()
        refreshDayLogs()
        _settings.value = store.settings()
        result
    }

    /** Files deleted on this device that are still sitting on the backup server. */
    suspend fun pendingRemoteDeletions(): List<String> = syncMutex.withLock {
        SyncEngine(store).pendingDeletions(_settings.value)
    }

    /** Deletion batches stashed locally by sync, newest first, for Settings rollback. */
    suspend fun trashBatches(): List<TrashBatch> = SyncEngine(store).trashBatches()

    /** Restores the newest stashed deletion batch and refreshes every list it touched. */
    suspend fun restoreLatestDeletion(): List<String> = syncMutex.withLock {
        val restored = SyncEngine(store).restoreLatestDeletion()
        refreshPrograms()
        refreshHistory()
        refreshPhotos()
        refreshCardio()
        refreshCheckups()
        refreshWeighIns()
        refreshFoods()
        refreshDiary()
        refreshDayLogs()
        restored
    }

    // ---- agent -------------------------------------------------------------------------

    fun newAgent(settings: AppSettings): WorkoutAgent {
        val client: AiClient = OpenAiClient(
            baseUrl = settings.aiBaseUrl,
            apiKey = settings.aiApiKey,
            model = settings.aiModel,
        )
        return WorkoutAgent(client, this)
    }

    fun newPlanner(settings: AppSettings): ProgramPlanner {
        val client: AiClient = OpenAiClient(
            baseUrl = settings.aiBaseUrl,
            apiKey = settings.aiApiKey,
            model = settings.aiModel,
        )
        return ProgramPlanner(client)
    }

    fun newAdvisor(settings: AppSettings): CoachAdvisor {
        val client: AiClient = OpenAiClient(
            baseUrl = settings.aiBaseUrl,
            apiKey = settings.aiApiKey,
            model = settings.aiModel,
        )
        return CoachAdvisor(client)
    }
}
