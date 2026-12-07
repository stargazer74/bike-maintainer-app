package de.bikemaintainer.app.ui.logmaintenance

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.bikemaintainer.app.data.repository.MaintenanceRepository
import de.bikemaintainer.app.data.repository.MeasurementRepository
import de.bikemaintainer.app.data.repository.PendingRepository
import de.bikemaintainer.app.data.repository.VehicleRepository
import de.bikemaintainer.app.domain.Access
import de.bikemaintainer.app.domain.AccessSource
import de.bikemaintainer.app.domain.AppError
import de.bikemaintainer.app.domain.MaintenanceTask
import de.bikemaintainer.app.domain.MeasurementContext
import de.bikemaintainer.app.domain.MeasurementTemplate
import de.bikemaintainer.app.domain.ShimSuggestion
import de.bikemaintainer.app.domain.Outcome
import de.bikemaintainer.app.domain.PendingLog
import de.bikemaintainer.app.domain.Recorded
import de.bikemaintainer.app.domain.TaskStatus
import de.bikemaintainer.app.domain.Vehicle
import de.bikemaintainer.app.domain.forDisplay
import de.bikemaintainer.app.domain.isSubscriptionRequired
import de.bikemaintainer.app.domain.parseMileage
import de.bikemaintainer.app.ui.common.isNotFound
import java.io.IOException
import java.text.DecimalFormatSymbols
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

const val MAX_NOTES_LENGTH = 1000

const val SHIM_DEBOUNCE_MILLIS = 400L

/** Shim suggestions for the valve rows (same order), or why there are none. */
data class ShimState(
    val suggestions: List<ShimSuggestion>? = null,
    val error: AppError? = null,
    val calculating: Boolean = false,
)

/** How a logged maintenance ended; the vehicle screen shows the matching message. */
enum class LogResult {
    SAVED,

    /** No connection: kept on the device and sent later (app#65). */
    QUEUED,

    /** An entry of the queue was edited and is sent again (app#70). */
    UPDATED,

    /** An entry of the log book was changed (app#141). */
    CHANGED,

    /** An entry of the log book was deleted (app#141). */
    DELETED,
}

sealed interface LogError {
    data object InvalidMileage : LogError

    data object NoTask : LogError

    /** A measured value is invalid; the fields show what is wrong. */
    data object Measurements : LogError

    data class Save(val error: AppError) : LogError
}

data class LogMaintenanceUiState(
    /** `null` until the first successful load; the form is initialised from it exactly once. */
    val vehicle: Vehicle? = null,
    val tasks: List<MaintenanceTask> = emptyList(),
    val loadError: AppError? = null,
    val date: LocalDate,
    val mileageInput: String = "",
    val selected: Set<Long> = emptySet(),
    val notes: String = "",
    val saving: Boolean = false,
    val error: LogError? = null,
    /** Templates, target values and last measurements; `null` until loaded. The form works without them. */
    val measurementContext: MeasurementContext? = null,
    val measurementLoadError: AppError? = null,
    val measurements: MeasurementDrafts = MeasurementDrafts(),
    /** Field problems are shown once the user tried to save. */
    val showMeasurementErrors: Boolean = false,
    val shim: ShimState = ShimState(),
    val done: LogResult? = null,
    /** The log is saved; the form stays locked until the screen is gone (also while [done] has been consumed). */
    val finished: Boolean = false,
    /** Scanning needs [Access.canScan]; worksheets of the trial carry a demo code. */
    val access: Access = Access.FULL,
    /** Editing an entry of the queue (app#70): its tasks that are deleted meanwhile, by name (empty name: unknown). */
    val removedTasks: List<String> = emptyList(),
    /** The queued entry to edit is gone (sent or discarded meanwhile): nothing to edit. */
    val pendingGone: Boolean = false,
    /** The form edits an entry of the queue instead of recording a new maintenance. */
    val editingPending: Boolean = false,
    /** The form changes an entry of the log book (app#141): online only, it can be deleted. */
    val editingLog: Boolean = false,
    /** The entry of the log book to change is gone (deleted in the web app meanwhile). */
    val logGone: Boolean = false,
) {
    /** No edits and no save: a save is running or the log is already saved. */
    val locked: Boolean get() = saving || finished
}

class LogMaintenanceViewModel(
    private val vehicleId: Long,
    private val vehicles: VehicleRepository,
    private val maintenance: MaintenanceRepository,
    /** Keeps the form (and a finished save) across process death; only what the user can see or typed, never logged. */
    private val savedState: SavedStateHandle,
    private val measurementRepository: MeasurementRepository,
    private val today: () -> LocalDate = LocalDate::now,
    /** Waits this long after the last change of a valve row before asking the backend for shim suggestions. */
    private val shimDebounceMillis: Long = SHIM_DEBOUNCE_MILLIS,
    private val decimalSeparator: Char = DecimalFormatSymbols.getInstance().decimalSeparator,
    private val accessSource: AccessSource = AccessSource.Unrestricted,
    /** Set to edit this entry of the queue instead of recording a new maintenance (app#70). */
    private val pendingId: String? = null,
    private val pending: PendingRepository = PendingRepository(),
    /** Set to change this entry of the log book instead of recording a new maintenance (app#141). */
    private val logId: Long? = null,
) : ViewModel() {
    /** The latest selectable day. */
    val latestDate: LocalDate get() = today()

    private val _state = MutableStateFlow(
        LogMaintenanceUiState(date = today(), editingPending = pendingId != null, editingLog = logId != null).let { initial ->
            val result = savedState.get<String>(KEY_RESULT)?.let { name -> LogResult.entries.firstOrNull { it.name == name } }
            // Restored after the log was saved: hand the result on again instead of offering a second save.
            if (result == null) initial else initial.copy(done = result, finished = true)
        },
    )
    val state: StateFlow<LogMaintenanceUiState> = _state.asStateFlow()

    private var loading = false
    private var loadingMeasurements = false
    private var shimJob: Job? = null

    init {
        viewModelScope.launch { accessSource.access.collect { a -> _state.update { it.copy(access = a) } } }
        retryLoad()
        retryMeasurements()
    }

    /** Loads what the measurements need; a failure only hides adding new templates, the rest of the form works. */
    fun retryMeasurements() {
        if (loadingMeasurements || _state.value.measurementContext != null || _state.value.finished) return
        loadingMeasurements = true
        _state.update { it.copy(measurementLoadError = null) }
        viewModelScope.launch {
            try {
                when (val result = measurementRepository.context(vehicleId)) {
                    is Outcome.Failure -> _state.update { it.copy(measurementLoadError = result.error) }
                    is Outcome.Success -> {
                        _state.update { it.copy(measurementContext = result.value) }
                        scheduleShims()
                    }
                }
            } finally {
                loadingMeasurements = false
            }
        }
    }

    fun retryLoad() {
        val s = _state.value
        if (loading || s.vehicle != null || s.loadError?.isNotFound() == true || s.pendingGone || s.logGone) return
        loading = true
        _state.update { it.copy(loadError = null) }
        viewModelScope.launch {
            try {
                val stored = when (val result = logId?.let { maintenance.log(vehicleId, it) }) {
                    null -> null
                    is Outcome.Failure -> {
                        if (result.error.isNotFound()) {
                            _state.update { it.copy(logGone = true) }
                        } else {
                            _state.update { it.copy(loadError = result.error) }
                        }
                        return@launch
                    }
                    is Outcome.Success -> result.value
                }
                when (val result = fetchForm(keep = stored?.taskIds.orEmpty())) {
                    is Outcome.Failure -> _state.update { it.copy(loadError = result.error) }
                    is Outcome.Success -> {
                        val (vehicle, tasks) = result.value
                        val ids = tasks.map { it.id }.toSet()
                        val queued = try {
                            pendingId?.let { pending.log(it) }
                        } catch (_: IOException) {
                            _state.update { it.copy(loadError = AppError.Storage) }
                            return@launch
                        }
                        if (pendingId != null && queued == null && !_state.value.finished) {
                            _state.update { it.copy(pendingGone = true) }
                            return@launch
                        }
                        val removed = queued?.let { log ->
                            (log.taskIds - ids).map { id -> log.taskNames[id].orEmpty() }
                        }.orEmpty()
                        _state.update {
                            if (savedState.contains(KEY_SELECTED)) {
                                // Restored: the user's form wins over the prefill; deleted tasks drop out.
                                it.copy(
                                    vehicle = vehicle,
                                    tasks = tasks,
                                    selected = savedState.get<LongArray>(KEY_SELECTED)?.toSet().orEmpty() intersect ids,
                                    mileageInput = savedState.get<String>(KEY_MILEAGE).orEmpty(),
                                    date = savedState.get<Long>(KEY_DATE)?.let(LocalDate::ofEpochDay) ?: today(),
                                    notes = savedState.get<String>(KEY_NOTES).orEmpty(),
                                    measurements = restoreMeasurements(),
                                    removedTasks = removed,
                                )
                            } else if (stored != null) {
                                // The entry as it is on the server; its tasks deleted meanwhile drop out.
                                it.copy(
                                    vehicle = vehicle,
                                    tasks = tasks,
                                    selected = stored.taskIds intersect ids,
                                    mileageInput = stored.mileage.toString(),
                                    date = stored.performedAt,
                                    notes = stored.notes.orEmpty(),
                                    measurements = stored.measurements?.toDrafts(decimalSeparator) ?: MeasurementDrafts(),
                                )
                            } else if (queued != null) {
                                // The queued entry as it was recorded; deleted tasks are dropped and named.
                                it.copy(
                                    vehicle = vehicle,
                                    tasks = tasks,
                                    selected = queued.taskIds intersect ids,
                                    mileageInput = queued.mileage.toString(),
                                    date = queued.date,
                                    notes = queued.notes.orEmpty(),
                                    measurements = queued.measurements?.toDrafts(decimalSeparator) ?: MeasurementDrafts(),
                                    removedTasks = removed,
                                )
                            } else {
                                it.copy(
                                    vehicle = vehicle,
                                    tasks = tasks,
                                    selected = tasks.filter { t -> t.status.isDue() }.map { t -> t.id }.toSet(),
                                    mileageInput = vehicle.currentMileage.toString(),
                                    date = today(),
                                )
                            }
                        }
                        persist()
                        scheduleShims()
                    }
                }
            } finally {
                loading = false
            }
        }
    }

    /** The queued entry [id] is gone (sent or discarded meanwhile); false while it cannot be read. */
    private suspend fun isGone(id: String): Boolean = try {
        pending.log(id) == null
    } catch (_: IOException) {
        false
    }

    /** Called once the screen has handed [LogMaintenanceUiState.done] on, so a recreated screen does not report it again. */
    fun consumeDone() = _state.update { it.copy(done = null) }

    fun onDate(date: LocalDate) = edit { it.copy(date = date) }

    fun onMileageInput(text: String) = edit { it.copy(mileageInput = text) }

    fun toggleTask(id: Long) = edit { it.copy(selected = if (id in it.selected) it.selected - id else it.selected + id) }

    fun onNotes(text: String) = edit { it.copy(notes = text.capNotes()) }

    /** Adds a template that fits the vehicle; valve rows and chain links are prefilled from the vehicle. */
    fun addTemplate(template: MeasurementTemplate) {
        val context = _state.value.measurementContext ?: return
        if (template !in context.templates) return
        editMeasurements { drafts ->
            when (template) {
                MeasurementTemplate.VALVE_CLEARANCE -> drafts.copy(
                    valves = newValveDrafts(context.specification, context.latest.measurements.valves, decimalSeparator),
                )
                MeasurementTemplate.BRAKES -> drafts.copy(brakes = BrakeDraft())
                MeasurementTemplate.CHAIN -> drafts.copy(chain = newChainDraft(context.specification))
                MeasurementTemplate.TIRES -> drafts.copy(tires = TireDraft())
            }
        }
    }

    fun removeTemplate(template: MeasurementTemplate) = editMeasurements { it.without(template) }

    /**
     * Takes over the checked values of a photographed worksheet page (Epic #120). Like adding by hand, only templates
     * that fit the vehicle; the scan screen only offers the photo once the context is loaded.
     */
    fun applyScan(scan: ScanTransfer) {
        val context = _state.value.measurementContext ?: return
        if (scan.template !in context.templates) return
        editMeasurements { it.withScan(scan, context.specification, context.latest.measurements.valves, decimalSeparator) }
    }

    fun changeLayout(cylinders: Int, valvesPerCylinder: Int) = editMeasurements { drafts ->
        drafts.valves?.let { drafts.copy(valves = valveLayout(cylinders, valvesPerCylinder, it)) } ?: drafts
    }

    fun onValve(index: Int, valve: ValveDraft) = editMeasurements { drafts ->
        drafts.copy(valves = drafts.valves?.mapIndexed { i, old -> if (i == index) valve else old })
    }

    /** Takes the suggested shim of a row over as its new shim; it stays editable. */
    fun applyShim(index: Int) {
        val s = _state.value
        val shim = s.shim.suggestions?.getOrNull(index)?.suggestedShim ?: return
        val valve = s.measurements.valves?.getOrNull(index) ?: return
        onValve(index, valve.copy(shimNew = shim.toInput(decimalSeparator)))
    }

    fun onBrakes(brakes: BrakeDraft) = editMeasurements { it.copy(brakes = it.brakes?.let { brakes }) }

    fun onChain(chain: ChainDraft) = editMeasurements { it.copy(chain = it.chain?.let { chain }) }

    fun onTires(tires: TireDraft) = editMeasurements { it.copy(tires = it.tires?.let { tires }) }

    /** Value of an own target value; typing into a suggested row makes it part of the log. */
    fun onCustom(specificationId: Long, value: String) = editMeasurements { it.withCustom(specificationId, value) }

    /** Adds an active own target value that is not suggested by a ticked task. */
    fun addCustom(specificationId: Long) {
        val context = _state.value.measurementContext ?: return
        if (context.activeCustom.none { it.id == specificationId }) return
        editMeasurements { it.withCustom(specificationId, it.customValue(specificationId)) }
    }

    fun removeCustom(specificationId: Long) = editMeasurements { it.withoutCustom(specificationId) }

    /** A measurement edit; a change of a measured value or an old shim asks for new shim suggestions. */
    private fun editMeasurements(change: (MeasurementDrafts) -> MeasurementDrafts) {
        val before = _state.value.measurements.valves?.shimInputs()
        edit { it.copy(measurements = change(it.measurements)) }
        if (_state.value.measurements.valves?.shimInputs() != before || _state.value.measurements.valves == null) {
            scheduleShims()
        }
    }

    /**
     * Asks the backend for shim suggestions once typing pauses; a newer change cancels the pending request. Without
     * the target values or a complete row there is nothing to ask. A failure (e.g. no connection) keeps the input.
     */
    private fun scheduleShims() {
        shimJob?.cancel()
        val s = _state.value
        val inputs = s.measurements.valves?.shimInputs()
        if (inputs == null || s.measurementContext?.specification?.canSuggestShims != true) {
            _state.update { it.copy(shim = ShimState()) }
            return
        }
        shimJob = viewModelScope.launch {
            delay(shimDebounceMillis)
            _state.update { it.copy(shim = it.shim.copy(calculating = true)) }
            when (val result = measurementRepository.calculateShims(vehicleId, inputs)) {
                is Outcome.Success -> _state.update { it.copy(shim = ShimState(suggestions = result.value)) }
                is Outcome.Failure -> _state.update { it.copy(shim = ShimState(error = result.error)) }
            }
        }
    }

    fun save() {
        val s = _state.value
        if (s.vehicle == null || s.locked) return
        val km = parseMileage(s.mileageInput)
        when {
            km == null -> _state.update { it.copy(error = LogError.InvalidMileage) }
            s.selected.isEmpty() -> _state.update { it.copy(error = LogError.NoTask) }
            s.measurements.firstError() != null ->
                _state.update { it.copy(error = LogError.Measurements, showMeasurementErrors = true) }
            else -> {
                _state.update { it.copy(saving = true, error = null) }
                if (pendingId != null) {
                    replacePending(pendingId, s, km)
                    return
                }
                if (logId != null) {
                    changeLog(logId, s, km)
                    return
                }
                viewModelScope.launch {
                    val result = maintenance.logMaintenance(
                        vehicleId,
                        s.date,
                        km,
                        s.selected,
                        s.notes.ifBlank { null },
                        s.measurements.toMeasurements().takeUnless { it.isEmpty },
                        clientEntryId = clientEntryId(),
                        taskNames = s.tasks.filter { it.id in s.selected }.associate { it.id to it.name },
                    )
                    when (result) {
                        is Outcome.Failure -> onSaveFailed(result.error)
                        is Outcome.Success -> {
                            // The server raises the vehicle's mileage with a log above it (backend#90).
                            val done = if (result.value == Recorded.QUEUED) LogResult.QUEUED else LogResult.SAVED
                            savedState[KEY_RESULT] = done.name
                            shimJob?.cancel()
                            _state.update { it.copy(saving = false, finished = true, done = done) }
                        }
                    }
                }
            }
        }
    }

    /** Changes the entry of the log book (app#141); online only, a failure keeps the input. */
    private fun changeLog(id: Long, s: LogMaintenanceUiState, km: Int) {
        viewModelScope.launch {
            val result = maintenance.updateLog(
                vehicleId,
                id,
                s.date,
                km,
                s.selected,
                s.notes.ifBlank { null },
                s.measurements.toMeasurements().takeUnless { it.isEmpty },
            )
            when {
                result is Outcome.Success -> finish(LogResult.CHANGED)
                result is Outcome.Failure && result.error.isNotFound() -> onLogGone()
                else -> onSaveFailed((result as Outcome.Failure).error)
            }
        }
    }

    /** Deletes the entry of the log book (app#141); one that is gone already counts as deleted. */
    fun delete() {
        val id = logId ?: return
        val s = _state.value
        if (s.vehicle == null || s.locked) return
        _state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            when (val result = maintenance.deleteLog(vehicleId, id)) {
                is Outcome.Success -> finish(LogResult.DELETED)
                is Outcome.Failure -> if (result.error.isNotFound()) {
                    finish(LogResult.DELETED)
                } else {
                    if (result.error.isSubscriptionRequired()) accessSource.subscriptionRequired()
                    _state.update { it.copy(saving = false, error = LogError.Save(result.error)) }
                }
            }
        }
    }

    private fun finish(result: LogResult) {
        savedState[KEY_RESULT] = result.name
        shimJob?.cancel()
        _state.update { it.copy(saving = false, finished = true, done = result) }
    }

    private fun onLogGone() = _state.update {
        it.copy(vehicle = null, tasks = emptyList(), saving = false, error = null, logGone = true)
    }

    /**
     * Saves the edited entry back into the queue (app#70) instead of sending a new log; it keeps its id, so it never
     * becomes a second log on the server.
     */
    private fun replacePending(id: String, s: LogMaintenanceUiState, km: Int) {
        val log = PendingLog(
            date = s.date,
            mileage = km,
            taskIds = s.selected,
            taskNames = s.tasks.filter { it.id in s.selected }.associate { it.id to it.name },
            notes = s.notes.ifBlank { null },
            measurements = s.measurements.toMeasurements().takeUnless { it.isEmpty },
        )
        viewModelScope.launch {
            if (pending.replaceLog(id, log)) {
                savedState[KEY_RESULT] = LogResult.UPDATED.name
                shimJob?.cancel()
                _state.update { it.copy(saving = false, finished = true, done = LogResult.UPDATED) }
            } else if (isGone(id)) {
                _state.update { it.copy(saving = false, pendingGone = true) }
            } else {
                _state.update { it.copy(saving = false, error = LogError.Save(AppError.Storage)) }
            }
        }
    }

    /**
     * Identifies this form's log on the server: every attempt sends the same id, so a retry after a lost answer (or
     * the offline queue) never creates a second log. Kept across process death with the rest of the form.
     */
    private fun clientEntryId(): UUID {
        val stored = savedState.get<String>(KEY_ENTRY_ID)?.let { runCatching { UUID.fromString(it) }.getOrNull() }
        return stored ?: UUID.randomUUID().also { savedState[KEY_ENTRY_ID] = it.toString() }
    }

    private suspend fun onSaveFailed(error: AppError) {
        if (error.isSubscriptionRequired()) accessSource.subscriptionRequired()
        when {
            // Deleted meanwhile: the same terminal state as when loading (message and Back, no form).
            error.isNotFound() -> showNotFound()
            // Rejected input is often a task deleted in the web app meanwhile: reload the tasks (still locked), keep
            // the input and drop selected tasks that no longer exist.
            error is AppError.Http && error.status == 400 -> {
                when (val reload = fetchForm(keep = _state.value.selected)) {
                    is Outcome.Failure -> if (reload.error.isNotFound()) {
                        showNotFound()
                        return
                    }
                    is Outcome.Success -> {
                        val (vehicle, tasks) = reload.value
                        val ids = tasks.map { it.id }.toSet()
                        _state.update { it.copy(vehicle = vehicle, tasks = tasks, selected = it.selected intersect ids) }
                        persist()
                    }
                }
                _state.update { it.copy(saving = false, error = LogError.Save(error)) }
            }
            else -> _state.update { it.copy(saving = false, error = LogError.Save(error)) }
        }
    }

    private fun showNotFound() = _state.update {
        it.copy(vehicle = null, tasks = emptyList(), loadError = AppError.NotFound, saving = false, error = null)
    }

    /**
     * Vehicle and the tasks to offer: the active ones, plus switched-off ones in [keep] (tasks of the entry being
     * changed, app#141 – leaving them out would drop them from the entry on save).
     */
    private suspend fun fetchForm(keep: Set<Long> = emptySet()): Outcome<Pair<Vehicle, List<MaintenanceTask>>> = coroutineScope {
        val v = async { vehicles.vehicle(vehicleId) }
        val t = async { maintenance.tasks(vehicleId) }
        val vehicle = v.await()
        val tasks = t.await()
        when {
            vehicle is Outcome.Failure -> vehicle
            tasks is Outcome.Failure -> tasks
            else -> {
                val all = (tasks as Outcome.Success).value
                val kept = all.filter { !it.active && it.id in keep }
                Outcome.Success((vehicle as Outcome.Success).value to all.forDisplay() + kept)
            }
        }
    }

    private fun TaskStatus.isDue() = this == TaskStatus.OVERDUE || this == TaskStatus.DUE_SOON

    /** A form edit; ignored while saving and after the log was saved, and it clears the last error. */
    private fun edit(change: (LogMaintenanceUiState) -> LogMaintenanceUiState) {
        if (_state.value.locked || _state.value.vehicle == null) return
        _state.update { if (it.locked) it else change(it).copy(error = null) }
        persist()
    }

    private fun persist() {
        val s = _state.value
        savedState[KEY_SELECTED] = s.selected.toLongArray()
        savedState[KEY_MILEAGE] = s.mileageInput
        savedState[KEY_DATE] = s.date.toEpochDay()
        savedState[KEY_NOTES] = s.notes
        savedState[KEY_MEASUREMENTS] = Json.encodeToString(s.measurements)
    }

    private fun restoreMeasurements(): MeasurementDrafts {
        val json = savedState.get<String>(KEY_MEASUREMENTS) ?: return MeasurementDrafts()
        return try {
            Json.decodeFromString<MeasurementDrafts>(json)
        } catch (_: SerializationException) {
            MeasurementDrafts()
        } catch (_: IllegalArgumentException) {
            MeasurementDrafts()
        }
    }

    private companion object {
        const val KEY_SELECTED = "log_selected"
        const val KEY_MILEAGE = "log_mileage"
        const val KEY_DATE = "log_date"
        const val KEY_NOTES = "log_notes"
        const val KEY_RESULT = "log_done"
        const val KEY_MEASUREMENTS = "log_measurements"
        const val KEY_ENTRY_ID = "log_entry_id"
    }
}

/** At most [MAX_NOTES_LENGTH] chars, without cutting an emoji (surrogate pair) in half. */
private fun String.capNotes(): String {
    if (length <= MAX_NOTES_LENGTH) return this
    val end = if (this[MAX_NOTES_LENGTH - 1].isHighSurrogate()) MAX_NOTES_LENGTH - 1 else MAX_NOTES_LENGTH
    return substring(0, end)
}
