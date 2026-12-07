package de.bikemaintainer.app.ui.vehicle

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.bikemaintainer.app.data.repository.MaintenanceRepository
import de.bikemaintainer.app.data.repository.MeasurementRepository
import de.bikemaintainer.app.data.repository.PendingRepository
import de.bikemaintainer.app.data.repository.VehicleRepository
import de.bikemaintainer.app.domain.Access
import de.bikemaintainer.app.domain.AccessSource
import de.bikemaintainer.app.domain.AppError
import de.bikemaintainer.app.domain.MaintenanceLog
import de.bikemaintainer.app.domain.MaintenanceTask
import de.bikemaintainer.app.domain.MeasurementContext
import de.bikemaintainer.app.domain.Outcome
import de.bikemaintainer.app.domain.PendingItem
import de.bikemaintainer.app.domain.PendingState
import de.bikemaintainer.app.domain.Recorded
import de.bikemaintainer.app.domain.Snapshot
import de.bikemaintainer.app.domain.Vehicle
import de.bikemaintainer.app.domain.forDisplay
import de.bikemaintainer.app.domain.inactiveForDisplay
import de.bikemaintainer.app.domain.isSubscriptionRequired
import de.bikemaintainer.app.domain.olderOf
import de.bikemaintainer.app.domain.parseMileage
import de.bikemaintainer.app.ui.common.ReloadableLoader
import de.bikemaintainer.app.ui.common.isMileageBelowCurrent
import de.bikemaintainer.app.ui.common.isNotFound
import java.time.Instant
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class VehicleUiState(
    /** `null` until the first successful load; no vehicle and no error means the first load is running. */
    val vehicle: Vehicle? = null,
    /** Active tasks, most urgent first. */
    val tasks: List<MaintenanceTask> = emptyList(),
    /** Switched-off tasks by name; they can be edited and switched on again. */
    val inactiveTasks: List<MaintenanceTask> = emptyList(),
    /** Pull-to-refresh in flight. */
    val refreshing: Boolean = false,
    val error: AppError? = null,
    /** Set while vehicle and tasks are the ones stored offline (no connection): when they were loaded. */
    val asOf: Instant? = null,
    /** The stored vehicle and tasks are shown while the server is asked (app#69). */
    val updating: Boolean = false,
    /** The "enter mileage" dialog, `null` while closed. */
    val mileageDialog: MileageDialogState? = null,
    /** Target values and last measurements; `null` until loaded. A failure only hides them, the screen works on. */
    val measurements: MeasurementContext? = null,
    /** Read-only accounts ([Access.canWrite] false) cannot enter the mileage or log maintenance. */
    val access: Access = Access.FULL,
    val deleting: Boolean = false,
    val deleteError: AppError? = null,
    /** The vehicle is deleted; the screen leaves once. */
    val deleted: Boolean = false,
    /** Recordings of this vehicle not sent yet, oldest first (app#65). */
    val pending: List<PendingItem> = emptyList(),
    /** One-time message: the mileage was kept on the device (no connection). */
    val mileageQueued: Boolean = false,
    /** The log book, newest first (app#141); `null` until loaded. A failure only hides it. */
    val logs: List<MaintenanceLog>? = null,
) {
    /** Mileage, logs and tasks can be recorded: write access and no delete running. */
    val canRecord: Boolean get() = access.canWrite && !deleting && !deleted
}

data class MileageDialogState(val input: String, val error: MileageError? = null, val saving: Boolean = false)

sealed interface MileageError {
    data object Invalid : MileageError

    data class TooLow(val current: Int) : MileageError

    data class Save(val error: AppError) : MileageError
}

class VehicleViewModel(
    private val vehicleId: Long,
    private val vehicles: VehicleRepository,
    private val maintenance: MaintenanceRepository,
    private val measurementRepository: MeasurementRepository,
    private val accessSource: AccessSource = AccessSource.Unrestricted,
    private val pending: PendingRepository = PendingRepository(),
    /** Removes the due notification of the deleted vehicle; it would otherwise open a vehicle that is gone. */
    private val cancelNotification: (Long) -> Unit = {},
) : ViewModel() {
    private val _state = MutableStateFlow(VehicleUiState(access = accessSource.access.value))
    val state: StateFlow<VehicleUiState> = _state.asStateFlow()

    // A deleted vehicle is terminal: its old data must not stay on screen, also not after a silent reload.
    private val loader = ReloadableLoader(
        viewModelScope,
        isTerminal = AppError::isNotFound,
        stored = {
            val vehicle = vehicles.storedVehicle(vehicleId)
            val tasks = maintenance.storedTasks(vehicleId)
            val logs = maintenance.storedLogs(vehicleId)?.value
            if (vehicle == null || tasks == null) null else Snapshot(Loaded(vehicle.value, tasks.value, logs), minOf(vehicle.asOf, tasks.asOf))
        },
    ) {
        coroutineScope {
            val v = async { vehicles.vehicle(vehicleId) }
            val t = async { maintenance.tasks(vehicleId) }
            // Loaded together with the vehicle, so the page does not move when it arrives; a failure only hides it.
            val l = async { maintenance.logs(vehicleId) }
            val vehicle = v.await()
            val tasks = t.await()
            val logs = (l.await() as? Outcome.Success)?.value
            when {
                vehicle is Outcome.Failure -> vehicle
                tasks is Outcome.Failure -> tasks
                else -> Outcome.Success(
                    Loaded((vehicle as Outcome.Success).value, (tasks as Outcome.Success).value, logs),
                    olderOf(vehicle.asOf, tasks.asOf),
                )
            }
        }
    }

    /** What the page shows; [logs] is `null` if the log book could not be loaded (app#141). */
    private data class Loaded(val vehicle: Vehicle, val tasks: List<MaintenanceTask>, val logs: List<MaintenanceLog>?)

    init {
        viewModelScope.launch {
            var loaded: Any? = null
            loader.state.collect { l ->
                // Every successful (re)load also refreshes the measurements, e.g. after a log was saved; not yet for
                // the stored state shown while the server is asked – the answer follows.
                if (!l.updating) {
                    if (l.data != null && l.data !== loaded) loadMeasurements()
                    loaded = l.data
                }
                _state.update {
                    VehicleUiState(
                        vehicle = l.data?.vehicle,
                        tasks = l.data?.tasks.orEmpty().forDisplay(),
                        inactiveTasks = l.data?.tasks.orEmpty().inactiveForDisplay(),
                        refreshing = l.refreshing,
                        error = l.error,
                        asOf = l.asOf,
                        updating = l.updating,
                        // The dialog outlives silent reloads, but not the vehicle (deleted).
                        mileageDialog = if (l.data == null) null else it.mileageDialog,
                        measurements = if (l.data == null) null else it.measurements,
                        access = it.access,
                        deleting = it.deleting,
                        deleteError = it.deleteError,
                        deleted = it.deleted,
                        pending = it.pending,
                        mileageQueued = it.mileageQueued,
                        logs = l.data?.logs,
                    )
                }
            }
        }
        viewModelScope.launch { accessSource.access.collect { a -> _state.update { it.copy(access = a) } } }
        viewModelScope.launch { accessSource.refreshAccess() }
        viewModelScope.launch {
            var before = emptyList<PendingItem>()
            pending.items.map { list -> list.filter { it.vehicleId == vehicleId } }.collect { list ->
                _state.update { it.copy(pending = list) }
                // Something was sent meanwhile: show the server's state.
                if (list.size < before.size) loader.reloadSilently()
                before = list
            }
        }
        loader.refresh()
    }

    private fun currentMileage(vehicle: Vehicle): Int = maxOf(
        vehicle.currentMileage,
        _state.value.pending
            .filter { it.kind == PendingItem.Kind.MILEAGE && it.state == PendingState.Waiting }
            .maxOfOrNull { it.mileage } ?: 0,
    )

    fun consumeMileageQueued() = _state.update { it.copy(mileageQueued = false) }

    /** Sends a possible duplicate anyway. */
    fun sendPendingAnyway(id: String) {
        viewModelScope.launch { pending.confirm(id) }
    }

    fun discardPending(id: String) {
        viewModelScope.launch { pending.discard(id) }
    }

    /** The queued mileage the open dialog replaces (app#70); dropped once a value is saved or the server's is kept. */
    private var replacingMileage: String? = null

    /**
     * A queued mileage below the server's (app#70): the dialog opens with the server's current value; whatever is
     * saved there replaces the entry.
     */
    fun editPendingMileage(id: String) {
        if (!_state.value.canRecord) return
        val vehicle = loader.state.value.data?.vehicle ?: return
        replacingMileage = id
        _state.update { it.copy(mileageDialog = MileageDialogState(currentMileage(vehicle).toString())) }
    }

    /** The replaced entry is obsolete once the dialog saved a value (or kept the server's). */
    private fun dropReplacedMileage() {
        val id = replacingMileage ?: return
        replacingMileage = null
        viewModelScope.launch { pending.discard(id) }
    }

    private var measurementJob: Job? = null

    private fun loadMeasurements() {
        measurementJob?.cancel()
        measurementJob = viewModelScope.launch {
            val result = measurementRepository.context(vehicleId)
            if (result is Outcome.Success) {
                _state.update { if (it.vehicle == null) it else it.copy(measurements = result.value) }
            }
        }
    }

    /** Pull-to-refresh and "Try again". */
    fun refresh() = loader.refresh()

    /** Reload on return to the app: no spinner, an error only if there is nothing to show yet. */
    fun reloadSilently() = loader.reloadSilently()

    /** Every resume of the screen; the first one is skipped (loaded at creation), later ones reload silently. */
    fun onResume() = loader.onResume()

    fun openMileageDialog() {
        if (!_state.value.canRecord) return
        replacingMileage = null
        val vehicle = loader.state.value.data?.vehicle ?: return
        _state.update { it.copy(mileageDialog = MileageDialogState(currentMileage(vehicle).toString())) }
    }

    fun onMileageInput(text: String) = updateDialog { it.copy(input = text, error = null) }

    /**
     * A mileage read from a photo (app#40) goes into the dialog, which is opened again if it was closed meanwhile
     * (e.g. the app was restarted while the camera was open). Saved only with "Save".
     */
    fun applyOdometer(km: Int) {
        if (_state.value.mileageDialog == null) openMileageDialog()
        onMileageInput(km.toString())
    }

    fun dismissMileageDialog() {
        if (_state.value.mileageDialog?.saving == true) return
        replacingMileage = null
        _state.update { it.copy(mileageDialog = null) }
    }

    fun saveMileage() {
        val dialog = _state.value.mileageDialog ?: return
        if (dialog.saving) return
        val vehicle = loader.state.value.data?.vehicle ?: return
        val km = parseMileage(dialog.input)
        // A higher mileage waiting to be sent counts as the current one: a lower value would be refused later.
        val current = currentMileage(vehicle)
        when {
            km == null -> updateDialog { it.copy(error = MileageError.Invalid) }
            km < current -> updateDialog { it.copy(error = MileageError.TooLow(current)) }
            km == current -> {
                dropReplacedMileage()
                _state.update { it.copy(mileageDialog = null) }
            }
            else -> {
                updateDialog { it.copy(saving = true, error = null) }
                viewModelScope.launch {
                    when (val result = vehicles.raiseMileage(vehicleId, km)) {
                        is Outcome.Success -> if (result.value == Recorded.QUEUED) {
                            dropReplacedMileage()
                            _state.update { it.copy(mileageDialog = null, mileageQueued = true) }
                        } else {
                            dropReplacedMileage()
                            _state.update { it.copy(mileageDialog = null) }
                            loader.refresh()
                        }
                        is Outcome.Failure -> if (result.error.isNotFound()) {
                            // Deleted meanwhile: close the dialog; the reload turns the detail into its terminal
                            // not-found state.
                            _state.update { it.copy(mileageDialog = null) }
                            loader.refresh()
                        } else {
                            if (result.error.isSubscriptionRequired()) accessSource.subscriptionRequired()
                            // Raised elsewhere meanwhile: the reload shows the server's value.
                            if (result.error.isMileageBelowCurrent()) loader.refresh()
                            updateDialog { it.copy(saving = false, error = MileageError.Save(result.error)) }
                        }
                    }
                }
            }
        }
    }

    /** Deletes the vehicle with everything recorded for it; also possible on a read-only account. */
    fun deleteVehicle() {
        if (_state.value.deleting || _state.value.deleted) return
        _state.update { it.copy(deleting = true, deleteError = null) }
        viewModelScope.launch {
            when (val result = vehicles.deleteVehicle(vehicleId)) {
                is Outcome.Success -> onDeleted()
                // Already gone counts as deleted.
                is Outcome.Failure -> if (result.error.isNotFound()) {
                    onDeleted()
                } else {
                    _state.update { it.copy(deleting = false, deleteError = result.error) }
                }
            }
        }
    }

    private fun onDeleted() {
        cancelNotification(vehicleId)
        _state.update { it.copy(deleting = false, deleted = true) }
    }

    private fun updateDialog(change: (MileageDialogState) -> MileageDialogState) {
        _state.update { s -> s.mileageDialog?.let { s.copy(mileageDialog = change(it)) } ?: s }
    }
}
