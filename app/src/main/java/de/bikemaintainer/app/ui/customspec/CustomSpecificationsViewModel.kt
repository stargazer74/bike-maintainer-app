package de.bikemaintainer.app.ui.customspec

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.bikemaintainer.app.data.repository.CustomSpecificationRepository
import de.bikemaintainer.app.data.repository.MaintenanceRepository
import de.bikemaintainer.app.domain.AccessSource
import de.bikemaintainer.app.domain.AppError
import de.bikemaintainer.app.domain.CustomLimits
import de.bikemaintainer.app.domain.CustomSpecification
import de.bikemaintainer.app.domain.CustomSpecificationDraft
import de.bikemaintainer.app.domain.CustomSpecificationRemoved
import de.bikemaintainer.app.domain.CustomSpecificationSaved
import de.bikemaintainer.app.domain.MaintenanceTask
import de.bikemaintainer.app.domain.Outcome
import de.bikemaintainer.app.domain.isSubscriptionRequired
import java.text.DecimalFormatSymbols
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The form for one own target value; [id] `null` creates a new one. */
data class CustomEditor(
    val id: Long?,
    val draft: CustomSpecificationDraft,
    val showErrors: Boolean = false,
    val saving: Boolean = false,
    val error: CustomSaveError? = null,
)

/** Why a save or an action failed. */
sealed interface CustomSaveError {
    /** Another active target value has the name already (409). */
    data object NameTaken : CustomSaveError

    /** The vehicle has the most active target values already (409 [CustomLimits.LIMIT_CODE]). */
    data object Limit : CustomSaveError

    data class Other(val error: AppError) : CustomSaveError
}

/** One-time message after an action, with the target value's name. */
data class CustomNotice(val kind: Kind, val name: String) {
    enum class Kind { CREATED, RESTORED, UPDATED, DELETED, ARCHIVED }
}

data class CustomSpecificationsUiState(
    /** All own target values in their order, archived ones last; `null` until loaded. */
    val specifications: List<CustomSpecification>? = null,
    val loadError: AppError? = null,
    /** Tasks of the vehicle, to link a target value to one; empty if they could not be loaded. */
    val tasks: List<MaintenanceTask> = emptyList(),
    val editor: CustomEditor? = null,
    /** Asks before deleting this one. */
    val confirmDelete: CustomSpecification? = null,
    /** A delete or restore is running. */
    val busy: Boolean = false,
    val actionError: CustomSaveError? = null,
    val notice: CustomNotice? = null,
) {
    val active: List<CustomSpecification> get() = specifications.orEmpty().filterNot { it.archived }
    val archived: List<CustomSpecification> get() = specifications.orEmpty().filter { it.archived }
    val atLimit: Boolean get() = active.size >= CustomLimits.MAX_ACTIVE
}

/**
 * Manages the own target values of [vehicleId] (Epic backend#192): create, edit, delete (archived if it has
 * measurements) and restore. Every change goes to the server at once; without a connection it fails with a message.
 */
class CustomSpecificationsViewModel(
    private val vehicleId: Long,
    private val repository: CustomSpecificationRepository,
    private val maintenance: MaintenanceRepository,
    private val accessSource: AccessSource = AccessSource.Unrestricted,
    private val decimalSeparator: Char = DecimalFormatSymbols.getInstance().decimalSeparator,
) : ViewModel() {
    private val _state = MutableStateFlow(CustomSpecificationsUiState())
    val state: StateFlow<CustomSpecificationsUiState> = _state.asStateFlow()

    init {
        load()
    }

    fun retryLoad() {
        if (_state.value.specifications == null) load()
    }

    private fun load() {
        _state.update { it.copy(loadError = null) }
        viewModelScope.launch {
            coroutineScope {
                val tasks = async { maintenance.tasks(vehicleId) }
                when (val result = repository.list(vehicleId)) {
                    is Outcome.Success -> _state.update { it.copy(specifications = result.value) }
                    is Outcome.Failure -> _state.update { it.copy(loadError = result.error) }
                }
                val t = tasks.await()
                if (t is Outcome.Success) _state.update { it.copy(tasks = t.value.filter { task -> task.active }) }
            }
        }
    }

    private suspend fun reload() {
        val result = repository.list(vehicleId)
        if (result is Outcome.Success) _state.update { it.copy(specifications = result.value) }
    }

    fun startNew() {
        val s = _state.value
        if (s.specifications == null || s.busy || s.atLimit) return
        _state.update { it.copy(editor = CustomEditor(null, CustomSpecificationDraft()), notice = null, actionError = null) }
    }

    fun startEdit(id: Long) {
        val spec = _state.value.specifications?.firstOrNull { it.id == id } ?: return
        if (_state.value.busy) return
        _state.update {
            it.copy(
                editor = CustomEditor(id, CustomSpecificationDraft.of(spec, decimalSeparator)),
                notice = null,
                actionError = null,
            )
        }
    }

    fun edit(change: (CustomSpecificationDraft) -> CustomSpecificationDraft) = _state.update { s ->
        val editor = s.editor
        if (editor == null || editor.saving) s else s.copy(editor = editor.copy(draft = change(editor.draft), error = null))
    }

    fun cancelEdit() = _state.update { if (it.editor?.saving == true) it else it.copy(editor = null) }

    /** Names of the other active target values; the backend refuses them (case ignored). */
    fun takenNames(editingId: Long?): List<String> = _state.value.active.filter { it.id != editingId }.map { it.name }

    fun save() {
        val editor = _state.value.editor ?: return
        if (editor.saving) return
        val input = editor.draft.toInput(takenNames(editor.id))
        if (input == null) {
            _state.update { it.copy(editor = editor.copy(showErrors = true)) }
            return
        }
        _state.update { it.copy(editor = editor.copy(saving = true, showErrors = true, error = null)) }
        viewModelScope.launch {
            val result = if (editor.id == null) repository.create(vehicleId, input) else repository.update(vehicleId, editor.id, input)
            when (result) {
                is Outcome.Success -> {
                    reload()
                    val kind = when (result.value) {
                        CustomSpecificationSaved.CREATED -> CustomNotice.Kind.CREATED
                        CustomSpecificationSaved.RESTORED -> CustomNotice.Kind.RESTORED
                        CustomSpecificationSaved.UPDATED -> CustomNotice.Kind.UPDATED
                    }
                    _state.update { it.copy(editor = null, notice = CustomNotice(kind, input.name)) }
                }
                is Outcome.Failure -> {
                    if (result.error.isSubscriptionRequired()) accessSource.subscriptionRequired()
                    _state.update { s -> s.copy(editor = s.editor?.copy(saving = false, error = result.error.toSaveError())) }
                }
            }
        }
    }

    fun askDelete(id: Long) {
        val spec = _state.value.specifications?.firstOrNull { it.id == id } ?: return
        if (_state.value.busy) return
        _state.update { it.copy(confirmDelete = spec) }
    }

    fun dismissDelete() = _state.update { it.copy(confirmDelete = null) }

    fun confirmDelete() {
        val spec = _state.value.confirmDelete ?: return
        _state.update { it.copy(confirmDelete = null, editor = null, busy = true, actionError = null, notice = null) }
        viewModelScope.launch {
            when (val result = repository.delete(vehicleId, spec.id)) {
                is Outcome.Success -> {
                    reload()
                    val kind = if (result.value == CustomSpecificationRemoved.ARCHIVED) CustomNotice.Kind.ARCHIVED else CustomNotice.Kind.DELETED
                    _state.update { it.copy(busy = false, notice = CustomNotice(kind, spec.name)) }
                }
                is Outcome.Failure -> {
                    // Gone meanwhile (deleted elsewhere): the list shows the current state.
                    if (result.error == AppError.NotFound) reload()
                    _state.update { it.copy(busy = false, actionError = result.error.toSaveError()) }
                }
            }
        }
    }

    fun restore(id: Long) {
        val spec = _state.value.specifications?.firstOrNull { it.id == id } ?: return
        if (_state.value.busy || _state.value.atLimit) return
        _state.update { it.copy(busy = true, actionError = null, notice = null) }
        viewModelScope.launch {
            when (val result = repository.restore(vehicleId, id)) {
                is Outcome.Success -> {
                    reload()
                    _state.update { it.copy(busy = false, notice = CustomNotice(CustomNotice.Kind.RESTORED, spec.name)) }
                }
                is Outcome.Failure -> {
                    if (result.error.isSubscriptionRequired()) accessSource.subscriptionRequired()
                    _state.update { it.copy(busy = false, actionError = result.error.toSaveError()) }
                }
            }
        }
    }

    private fun AppError.toSaveError(): CustomSaveError = when {
        this is AppError.Http && status == HTTP_CONFLICT && code == CustomLimits.LIMIT_CODE -> CustomSaveError.Limit
        this is AppError.Http && status == HTTP_CONFLICT -> CustomSaveError.NameTaken
        else -> CustomSaveError.Other(this)
    }

    private companion object {
        const val HTTP_CONFLICT = 409
    }
}
