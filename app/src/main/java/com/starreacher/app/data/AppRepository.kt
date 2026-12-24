package com.starreacher.app.data

import com.starreacher.app.ai.AgentHost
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

    private var selectedProgramId: String? = null

    suspend fun bootstrap() {
        refreshPrograms()
        _settings.value = store.settings()
        _syncState.value = store.syncState()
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

    suspend fun sync(): SyncResult {
        val result = SyncEngine(store).sync(_settings.value)
        _lastSync.value = result
        _syncState.value = store.syncState()
        refreshPrograms()
        _settings.value = store.settings()
        return result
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
}
