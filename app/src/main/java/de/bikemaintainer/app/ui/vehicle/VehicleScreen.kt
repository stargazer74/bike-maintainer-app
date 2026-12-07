package de.bikemaintainer.app.ui.vehicle

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import de.bikemaintainer.app.R
import de.bikemaintainer.app.domain.MaintenanceTask
import de.bikemaintainer.app.domain.PendingItem
import de.bikemaintainer.app.domain.TaskStatus
import de.bikemaintainer.app.domain.Vehicle
import de.bikemaintainer.app.ui.common.AppCard
import de.bikemaintainer.app.ui.common.ErrorText
import de.bikemaintainer.app.ui.common.OfflineNotice
import de.bikemaintainer.app.ui.common.UpdatingNotice
import de.bikemaintainer.app.ui.common.STATUS_LINE
import de.bikemaintainer.app.ui.common.StatusLinePlaceholder
import de.bikemaintainer.app.ui.common.rememberStatusLine
import de.bikemaintainer.app.ui.common.LoadingIndicator
import de.bikemaintainer.app.ui.common.ReadOnlyNotice
import de.bikemaintainer.app.ui.common.StatusDot
import de.bikemaintainer.app.ui.common.VehicleTypeTile
import de.bikemaintainer.app.ui.common.formatNumber
import de.bikemaintainer.app.ui.common.isNotFound
import de.bikemaintainer.app.ui.common.mileageText
import de.bikemaintainer.app.ui.odometer.OdometerCameraButton
import de.bikemaintainer.app.ui.common.saveMessageRes
import de.bikemaintainer.app.ui.common.statusColor
import de.bikemaintainer.app.ui.common.vehicleLoadMessageRes
import de.bikemaintainer.app.ui.logmaintenance.LogResult
import de.bikemaintainer.app.ui.template.parseTemplateResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

@Composable
fun VehicleScreen(
    viewModel: VehicleViewModel,
    onBack: () -> Unit,
    onLogMaintenance: () -> Unit,
    logResult: StateFlow<String?>,
    onLogResultShown: () -> Unit,
    onEditVehicle: () -> Unit = {},
    onAddTask: () -> Unit = {},
    onEditTask: (Long) -> Unit = {},
    onDeleted: () -> Unit = {},
    /** Set by the vehicle form after the user confirmed deleting there. */
    deleteRequested: StateFlow<Boolean> = MutableStateFlow(false),
    /** Opens the form for a queued maintenance (app#70). */
    onEditPendingLog: (String) -> Unit = {},
    /** Opens the form for an entry of the log book (app#141). */
    onEditLog: (Long) -> Unit = {},
    onDeleteRequestConsumed: () -> Unit = {},
    /** Opens the camera for the odometer (app#40); the value comes back via [odometerResult]. */
    onScanOdometer: () -> Unit = {},
    odometerResult: StateFlow<Int?> = MutableStateFlow(null),
    onOdometerResultShown: () -> Unit = {},
    /** Opens the template screen (online only). */
    onApplyTemplate: () -> Unit = {},
    onManageCustom: () -> Unit = {},
    /** Set by the template screen: `created/skipped` of the template that was just applied. */
    templateResult: StateFlow<String?> = MutableStateFlow(null),
    onTemplateResultShown: () -> Unit = {},
) {
    val state by viewModel.state.collectAsState()
    val currentOnDeleted by rememberUpdatedState(onDeleted)
    LaunchedEffect(state.deleted) { if (state.deleted) currentOnDeleted() }
    val deleteRequest by deleteRequested.collectAsState()
    val currentConsumed by rememberUpdatedState(onDeleteRequestConsumed)
    LaunchedEffect(deleteRequest) {
        if (!deleteRequest) return@LaunchedEffect
        // Consume first: a recreated screen must not delete a second time.
        currentConsumed()
        viewModel.deleteVehicle()
    }
    val odometer by odometerResult.collectAsState()
    val currentOdometerShown by rememberUpdatedState(onOdometerResultShown)
    LaunchedEffect(odometer) {
        odometer?.let {
            // Consume first: a recreated screen must not take the value over twice.
            currentOdometerShown()
            viewModel.applyOdometer(it)
        }
    }
    val applied by templateResult.collectAsState()
    val currentTemplateShown by rememberUpdatedState(onTemplateResultShown)
    val result by logResult.collectAsState()
    val snackbarHost = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val currentShown by rememberUpdatedState(onLogResultShown)
    // The messages are resolved up front: stringResource is not available inside the effect.
    val saved = stringResource(R.string.log_saved)
    val queued = stringResource(R.string.log_queued)
    val updated = stringResource(R.string.pending_edit_saved)
    val changed = stringResource(R.string.log_changed)
    val deleted = stringResource(R.string.log_deleted)
    val mileageQueued = stringResource(R.string.mileage_queued)
    // Resolved up front like the others: the numbers fill the sentence "n übernommen, m schon vorhanden".
    val appliedResult = parseTemplateResult(applied)
    val appliedMessage = appliedResult?.let { stringResource(R.string.template_applied, it.created.toString(), it.skipped.toString()) }
    LaunchedEffect(applied) {
        val message = appliedMessage ?: return@LaunchedEffect
        // Consume first, as for the log result: shown once even if the screen is recreated meanwhile.
        currentTemplateShown()
        scope.launch { snackbarHost.showSnackbar(message, duration = SnackbarDuration.Long) }
    }
    LaunchedEffect(state.mileageQueued) {
        if (!state.mileageQueued) return@LaunchedEffect
        viewModel.consumeMileageQueued()
        scope.launch { snackbarHost.showSnackbar(mileageQueued, duration = SnackbarDuration.Long) }
    }
    LaunchedEffect(result) {
        val (message, duration) = when (result) {
            LogResult.SAVED.name -> saved to SnackbarDuration.Short
            LogResult.QUEUED.name -> queued to SnackbarDuration.Long
            LogResult.UPDATED.name -> updated to SnackbarDuration.Short
            LogResult.CHANGED.name -> changed to SnackbarDuration.Short
            LogResult.DELETED.name -> deleted to SnackbarDuration.Short
            else -> return@LaunchedEffect
        }
        // Consume first (the effect restarts when the value changes, so the snackbar runs in its own scope):
        // the message is shown once even if the screen is recreated while the snackbar is visible.
        currentShown()
        scope.launch { snackbarHost.showSnackbar(message, duration = duration) }
    }

    // Reload when returning to the app; the ViewModel skips the first resume (it loaded in init).
    LifecycleResumeEffect(viewModel) {
        viewModel.onResume()
        onPauseOrDispose {}
    }

    VehicleContent(
        state = state,
        onBack = onBack,
        onRefresh = viewModel::refresh,
        onRetry = viewModel::refresh,
        snackbarHost = snackbarHost,
        actions = VehicleActions(
            onOpenMileage = viewModel::openMileageDialog,
            onMileageInput = viewModel::onMileageInput,
            onSaveMileage = viewModel::saveMileage,
            onDismissMileage = viewModel::dismissMileageDialog,
            onScanOdometer = onScanOdometer,
            onLogMaintenance = onLogMaintenance,
            onEditVehicle = onEditVehicle,
            onAddTask = onAddTask,
            onApplyTemplate = onApplyTemplate,
            onManageCustom = onManageCustom,
            onEditTask = onEditTask,
            onEditLog = onEditLog,
            onSendPendingAnyway = viewModel::sendPendingAnyway,
            onDiscardPending = viewModel::discardPending,
            onEditPending = { item ->
                if (item.kind == PendingItem.Kind.MILEAGE) viewModel.editPendingMileage(item.id) else onEditPendingLog(item.id)
            },
        ),
    )
}

data class VehicleActions(
    val onOpenMileage: () -> Unit,
    val onMileageInput: (String) -> Unit,
    val onSaveMileage: () -> Unit,
    val onDismissMileage: () -> Unit,
    val onLogMaintenance: () -> Unit,
    /** Photograph the odometer instead of typing (app#40). */
    val onScanOdometer: () -> Unit = {},
    val onEditVehicle: () -> Unit = {},
    val onAddTask: () -> Unit = {},
    /** The maintenance plan from a template; only online. */
    val onApplyTemplate: () -> Unit = {},
    val onEditTask: (Long) -> Unit = {},
    /** Own target values of the vehicle (Epic backend#192); only online. */
    val onManageCustom: () -> Unit = {},
    val onSendPendingAnyway: (String) -> Unit = {},
    val onDiscardPending: (String) -> Unit = {},
    /** A maintenance opens the form, a mileage the mileage dialog (app#70). */
    val onEditPending: (PendingItem) -> Unit = {},
    /** Opens an entry of the log book to change or delete it (app#141). */
    val onEditLog: (Long) -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VehicleContent(
    state: VehicleUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    actions: VehicleActions,
    snackbarHost: SnackbarHostState = remember { SnackbarHostState() },
) {
    Scaffold(
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(snackbarHost) },
        topBar = {
            TopAppBar(
                title = { Text(state.vehicle?.name.orEmpty()) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        state.mileageDialog?.let { MileageDialog(it, actions) }
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = onRefresh,
            modifier = Modifier.padding(padding),
        ) {
            val vehicle = state.vehicle
            val error = state.error
            val statusLine = rememberStatusLine(state.updating || state.asOf != null)
            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when {
                    vehicle == null && error != null -> item {
                        Column(
                            Modifier.fillParentMaxSize(),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            ErrorText(stringResource(error.vehicleLoadMessageRes()), Modifier.padding(bottom = 8.dp))
                            if (error.isNotFound()) {
                                TextButton(onClick = onBack) { Text(stringResource(R.string.back)) }
                            } else {
                                TextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
                            }
                        }
                    }
                    vehicle == null -> item {
                        Box(Modifier.fillParentMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator() }
                    }
                    else -> {
                        val asOf = state.asOf
                        if (state.updating) {
                            item(key = STATUS_LINE) { UpdatingNotice() }
                        } else if (asOf != null) {
                            item(key = STATUS_LINE) { OfflineNotice(asOf) }
                        } else if (statusLine) {
                            item(key = STATUS_LINE) { StatusLinePlaceholder() }
                        }
                        item { VehicleHeader(vehicle) }
                        item { VehicleButtons(state, actions) }
                        if (state.pending.isNotEmpty()) {
                            item {
                                PendingSection(
                                    state.pending,
                                    state.tasks + state.inactiveTasks,
                                    actions.onSendPendingAnyway,
                                    actions.onDiscardPending,
                                    actions.onEditPending,
                                    enabled = !state.deleting,
                                )
                            }
                        }
                        if (asOf == null && error != null) item { ErrorText(stringResource(error.vehicleLoadMessageRes())) }
                        if (state.tasks.isEmpty()) {
                            item {
                                Text(
                                    stringResource(R.string.vehicle_tasks_empty),
                                    textAlign = TextAlign.Center,
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                        val editTask = if (state.canRecord) actions.onEditTask else null
                        items(state.tasks, key = { it.id }) { TaskCard(it, editTask) }
                        state.measurements?.takeIf { it.templates.isNotEmpty() || it.customSpecifications.isNotEmpty() }?.let { context ->
                            item(key = "measurements") { LatestMeasurementsCard(context) }
                            item(key = "specification") {
                                SpecificationCard(context.specification, context.activeCustom)
                            }
                        }
                        state.logs?.takeIf { it.isNotEmpty() }?.let { logs ->
                            item(key = "log-book") {
                                LogBookSection(logs, state.tasks + state.inactiveTasks, if (state.canRecord) actions.onEditLog else null)
                            }
                        }
                        if (state.inactiveTasks.isNotEmpty()) {
                            item(key = "inactive") {
                                Text(stringResource(R.string.tasks_inactive), style = MaterialTheme.typography.titleMedium)
                            }
                            items(state.inactiveTasks, key = { it.id }) { InactiveTaskCard(it, editTask) }
                        }
                        item(key = "vehicle-actions") { VehicleManagement(state, actions) }
                    }
                }
            }
        }
    }
}

@Composable
private fun MileageDialog(dialog: MileageDialogState, actions: VehicleActions) {
    AlertDialog(
        onDismissRequest = actions.onDismissMileage,
        title = { Text(stringResource(R.string.mileage_enter)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = dialog.input,
                    onValueChange = actions.onMileageInput,
                    label = { Text(stringResource(R.string.mileage_label)) },
                    singleLine = true,
                    enabled = !dialog.saving,
                    isError = dialog.error != null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { actions.onSaveMileage() }),
                    trailingIcon = { OdometerCameraButton(onClick = actions.onScanOdometer, enabled = !dialog.saving) },
                    modifier = Modifier.fillMaxWidth(),
                )
                when (val error = dialog.error) {
                    null -> {}
                    MileageError.Invalid -> ErrorText(stringResource(R.string.error_mileage_invalid))
                    is MileageError.TooLow ->
                        ErrorText(stringResource(R.string.error_mileage_too_low, formatNumber(error.current)))
                    is MileageError.Save -> ErrorText(stringResource(error.error.saveMessageRes()))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = actions.onSaveMileage, enabled = !dialog.saving) {
                if (dialog.saving) LoadingIndicator(small = true) else Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = actions.onDismissMileage, enabled = !dialog.saving) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

@Composable
private fun VehicleHeader(vehicle: Vehicle) {
    AppCard(Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            VehicleTypeTile(vehicle.type, size = 56.dp)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    mileageText(vehicle.currentMileage),
                    style = MaterialTheme.typography.headlineMedium,
                )
                val makeModel = listOfNotNull(vehicle.make, vehicle.model).joinToString(" ")
                Text(
                    if (makeModel.isEmpty()) {
                        stringResource(R.string.vehicle_subtitle_year, vehicle.modelYear)
                    } else {
                        stringResource(R.string.vehicle_subtitle, makeModel, vehicle.modelYear)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * The main action (log maintenance) full width on top, the two others side by side below. While a delete runs the
 * buttons stay, disabled.
 */
@Composable
private fun VehicleButtons(state: VehicleUiState, actions: VehicleActions) {
    if (!state.access.canWrite) {
        ReadOnlyNotice(state.access)
        return
    }
    val enabled = state.canRecord
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.tasks.isNotEmpty()) {
            Button(onClick = actions.onLogMaintenance, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.log_title))
            }
        }
        // Same height for both, also when one label wraps.
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = actions.onOpenMileage, enabled = enabled, modifier = Modifier.weight(1f).fillMaxHeight()) {
                Text(stringResource(R.string.mileage_enter), maxLines = 2, textAlign = TextAlign.Center)
            }
            OutlinedButton(onClick = actions.onAddTask, enabled = enabled, modifier = Modifier.weight(1f).fillMaxHeight()) {
                Text(stringResource(R.string.task_add), maxLines = 2, textAlign = TextAlign.Center)
            }
        }
        // Applying a template needs the server (nothing is queued): without a connection the button is off.
        val offline = state.asOf != null
        OutlinedButton(onClick = actions.onApplyTemplate, enabled = enabled && !offline, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.template_open))
        }
        if (offline) {
            Text(
                stringResource(R.string.template_online_only),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Opens the vehicle form; deleting is there, not on this page. A read-only account gets the form too, showing the data,
 * so it can still delete (Epic backend#136). A failed delete is reported here, where it runs.
 */
@Composable
private fun VehicleManagement(state: VehicleUiState, actions: VehicleActions) {
    Column(Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        state.deleteError?.let { ErrorText(stringResource(R.string.vehicle_delete_failed)) }
        OutlinedButton(onClick = actions.onEditVehicle, enabled = !state.deleting, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(if (state.access.canWrite) R.string.vehicle_edit else R.string.vehicle_show))
        }
        // Own target values are changed on the server at once: only with write access and a connection.
        if (state.canRecord && state.asOf == null) {
            OutlinedButton(onClick = actions.onManageCustom, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.custom_spec_manage))
            }
        }
    }
}

/** A switched-off task: only its name; tapping it opens the form, where it can be switched on again. */
@Composable
private fun InactiveTaskCard(task: MaintenanceTask, onEdit: ((Long) -> Unit)?) {
    val click = onEdit?.let { Modifier.clickable(role = Role.Button) { it(task.id) } } ?: Modifier
    AppCard(Modifier.fillMaxWidth().then(click).semantics(mergeDescendants = true) {}) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(task.name, style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.task_inactive),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TaskCard(task: MaintenanceTask, onEdit: ((Long) -> Unit)? = null) {
    val color = task.status.statusColor()
    val click = onEdit?.let { Modifier.clickable(role = Role.Button) { it(task.id) } } ?: Modifier
    // One TalkBack stop per task: name, status text (the dot is decoration only).
    AppCard(Modifier.fillMaxWidth().then(click).semantics(mergeDescendants = true) {}) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(task.name, style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusDot(color)
                Text(task.label().text(), style = MaterialTheme.typography.bodyMedium, color = color)
            }
            val progress = task.progress
            if (progress != null && task.status != TaskStatus.DONE) {
                LinearProgressIndicator(
                    progress = { progress.toFloat().coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                    color = color,
                )
            }
        }
    }
}
