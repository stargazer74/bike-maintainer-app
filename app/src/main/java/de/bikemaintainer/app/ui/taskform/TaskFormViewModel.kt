package de.bikemaintainer.app.ui.taskform

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.bikemaintainer.app.data.repository.MaintenanceRepository
import de.bikemaintainer.app.data.repository.VehicleRepository
import de.bikemaintainer.app.domain.AccessSource
import de.bikemaintainer.app.domain.AppError
import de.bikemaintainer.app.domain.Outcome
import de.bikemaintainer.app.domain.TaskDraft
import de.bikemaintainer.app.domain.isSubscriptionRequired
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.time.LocalDate
import kotlinx.coroutines.launch

data class TaskFormUiState(
    val editing: Boolean,
    /** `null` while an existing task is loading (or failed to load, see [loadError]). */
    val draft: TaskDraft? = null,
    val loadError: AppError? = null,
    val showErrors: Boolean = false,
    val saving: Boolean = false,
    val saveError: AppError? = null,
    /** The task is saved; the screen leaves once. */
    val saved: Boolean = false,
    /** Mileage of the vehicle, `null` while unknown (then saving does not ask). */
    val currentMileage: Int? = null,
    /** Last maintenance of the task; both `null` while it has none (or for a new task). */
    val lastServiceDate: LocalDate? = null,
    val lastServiceMileage: Int? = null,
    /** Saving waits for the answer to "overdue right away?" (app#145). */
    val askOverdue: Boolean = false,
) {
    /**
     * The task has no maintenance entry yet, so its first due values are what counts. With one, its interval counts
     * from the last maintenance and the first due fields are hidden (app#145).
     */
    val neverPerformed: Boolean get() = lastServiceDate == null && lastServiceMileage == null

    /** The task would be overdue at once (app#140): saving asks first (app#145). */
    val firstDueKmPassed: Boolean get() = draft?.firstDueKmPassed(currentMileage, neverPerformed) == true
}

/** Creates a maintenance task of [vehicleId] ([taskId] `null`) or edits one, including switching it on or off. */
class TaskFormViewModel(
    private val vehicleId: Long,
    private val taskId: Long?,
    private val maintenance: MaintenanceRepository,
    private val accessSource: AccessSource = AccessSource.Unrestricted,
    private val vehicles: VehicleRepository? = null,
) : ViewModel() {
    private val _state = MutableStateFlow(TaskFormUiState(editing = taskId != null, draft = if (taskId == null) TaskDraft() else null))
    val state: StateFlow<TaskFormUiState> = _state.asStateFlow()

    init {
        if (taskId != null) load(taskId)
        loadMileage()
    }

    private fun loadMileage() {
        val repository = vehicles ?: return
        viewModelScope.launch {
            val result = repository.vehicle(vehicleId)
            if (result is Outcome.Success) _state.update { it.copy(currentMileage = result.value.currentMileage) }
        }
    }

    fun retryLoad() {
        if (taskId != null && _state.value.draft == null) load(taskId)
    }

    private fun load(id: Long) {
        _state.update { it.copy(loadError = null) }
        viewModelScope.launch {
            when (val result = maintenance.task(vehicleId, id)) {
                is Outcome.Success -> _state.update {
                    val task = result.value
                    it.copy(
                        draft = TaskDraft.of(task),
                        lastServiceDate = task.lastServiceDate,
                        lastServiceMileage = task.lastServiceMileage,
                    )
                }
                is Outcome.Failure -> _state.update { it.copy(loadError = result.error) }
            }
        }
    }

    fun edit(change: (TaskDraft) -> TaskDraft) = _state.update { s ->
        if (s.saving || s.saved || s.draft == null) s else s.copy(draft = change(s.draft), saveError = null)
    }

    /**
     * Saves; a first due mileage behind the vehicle asks first (app#145), since it is most likely the last service
     * typed in the wrong place. A never-done task that really is overdue is saved via [confirmOverdue].
     */
    fun save() {
        val s = _state.value
        if (s.saving || s.saved) return
        if (s.draft?.toInput() == null) {
            _state.update { it.copy(showErrors = true) }
            return
        }
        if (s.firstDueKmPassed) _state.update { it.copy(askOverdue = true) } else send()
    }

    /** "Trotzdem speichern". */
    fun confirmOverdue() {
        if (!_state.value.askOverdue) return
        _state.update { it.copy(askOverdue = false) }
        send()
    }

    /** "Zurück": back to the form, nothing is saved. */
    fun dismissOverdue() = _state.update { it.copy(askOverdue = false) }

    private fun send() {
        val s = _state.value
        if (s.saving || s.saved) return
        val input = s.draft?.toInput() ?: return
        _state.update { it.copy(saving = true, saveError = null, showErrors = true) }
        viewModelScope.launch {
            val result = if (taskId == null) {
                maintenance.createTask(vehicleId, input)
            } else {
                maintenance.updateTask(vehicleId, taskId, input)
            }
            when (result) {
                is Outcome.Success -> _state.update { it.copy(saving = false, saved = true) }
                is Outcome.Failure -> {
                    if (result.error.isSubscriptionRequired()) accessSource.subscriptionRequired()
                    _state.update { it.copy(saving = false, saveError = result.error) }
                }
            }
        }
    }
}
