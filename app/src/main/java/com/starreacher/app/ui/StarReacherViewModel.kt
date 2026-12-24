package com.starreacher.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.starreacher.app.StarReacherApplication
import com.starreacher.app.ai.AiMessage
import com.starreacher.app.data.AppRepository
import com.starreacher.app.data.AppSettings
import com.starreacher.app.data.SetEntry
import com.starreacher.app.data.SyncState
import com.starreacher.app.data.WorkoutDay
import com.starreacher.app.data.WorkoutProgram
import com.starreacher.app.data.newId
import com.starreacher.app.sync.SyncResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface Screen {
    data object Programs : Screen
    data class Detail(val id: String) : Screen
    data object Settings : Screen
    data object Chat : Screen
}

data class ChatItem(val role: String, val text: String)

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

    private val _chat = MutableStateFlow<List<ChatItem>>(emptyList())
    val chat: StateFlow<List<ChatItem>> = _chat.asStateFlow()

    private var history: List<AiMessage> = emptyList()

    init {
        viewModelScope.launch {
            repo.bootstrap()
            val s = repo.store.settings()
            if (s.autoSync && s.isRemoteConfigured()) {
                runCatching { repo.sync() }
            }
        }
        viewModelScope.launch {
            while (true) {
                val interval = repo.store.settings().syncIntervalMinutes.coerceIn(5, 1440)
                delay(interval * 60_000L)
                val current = repo.store.settings()
                if (current.autoSync && current.isRemoteConfigured()) {
                    runCatching { repo.sync() }
                }
            }
        }
    }

    fun clearMessage() {
        _message.value = null
    }

    fun navigate(screen: Screen) {
        _screen.value = screen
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

    fun addExercise(dayId: String, name: String) {
        val program = _openProgram.value ?: return
        val updated = program.copy(days = program.days.map { d ->
            if (d.id != dayId) d else d.copy(
                exercises = d.exercises + com.starreacher.app.data.Exercise(
                    name = name,
                    sets = listOf(
                        SetEntry(label = "Set 1"), SetEntry(label = "Set 2"), SetEntry(label = "Set 3"),
                    ),
                )
            )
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
            _message.value = "Settings saved"
        }
    }

    fun syncNow() {
        if (_busy.value != null) return
        viewModelScope.launch {
            _busy.value = "Syncing…"
            try {
                val result = repo.sync()
                _message.value = if (result.ok) result.summary() else result.errors.first()
                val open = _openProgram.value
                if (open != null) _openProgram.value = repo.store.program(open.id)
            } catch (e: Exception) {
                _message.value = "Sync failed: ${e.message ?: e.javaClass.simpleName}"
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
                val reply = agent.send(history, repo.selectedId(), text)
                history = reply.messages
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
        history = emptyList()
        _chat.value = emptyList()
    }
}
