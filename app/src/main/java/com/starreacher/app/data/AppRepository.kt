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

    private var selectedProgramId: String? = null
    private var lastFinishedSnapshot: WorkoutSession? = null

    suspend fun bootstrap() {
        refreshPrograms()
        _settings.value = store.settings()
        _syncState.value = store.syncState()
        refreshHistory()
        refreshPhotos()
        refreshCardio()
        refreshCheckups()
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
        refreshCheckups()
    }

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
        refreshHistory()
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
        if (selectedProgramId == id) selectedProgramId = null
        refreshPrograms()
    }

    suspend fun saveSettings(settings: AppSettings) {
        store.saveSettings(settings)
        _settings.value = settings
    }

    suspend fun sync(propagateDeletions: Boolean = true): SyncResult {
        val result = SyncEngine(store).sync(_settings.value, propagateDeletions)
        _lastSync.value = result
        _syncState.value = store.syncState()
        refreshPrograms()
        refreshHistory()
        refreshPhotos()
        refreshCardio()
        refreshCheckups()
        _settings.value = store.settings()
        return result
    }

    /** Files deleted on this device that are still sitting on the backup server. */
    suspend fun pendingRemoteDeletions(): List<String> =
        SyncEngine(store).pendingDeletions(_settings.value)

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
