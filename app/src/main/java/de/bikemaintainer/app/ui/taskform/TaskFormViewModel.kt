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
    /** Mileage of the vehicle, `null` while unknown (then there is no warning). */
    val currentMileage: Int? = null,
    /** The task has no maintenance entry yet, so its first due values are what counts. */
    val neverPerformed: Boolean = true,
) {
    /** Warn that the task would be overdue at once (app#140). */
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
                        neverPerformed = task.lastServiceMileage == null && task.lastServiceDate == null,
                    )
                }
                is Outcome.Failure -> _state.update { it.copy(loadError = result.error) }
            }
        }
    }

    fun edit(change: (TaskDraft) -> TaskDraft) = _state.update { s ->
        if (s.saving || s.saved || s.draft == null) s else s.copy(draft = change(s.draft), saveError = null)
    }

    fun save() {
        val s = _state.value
        if (s.saving || s.saved) return
        val input = s.draft?.toInput()
        if (input == null) {
            _state.update { it.copy(showErrors = true) }
            return
        }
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
