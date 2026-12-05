package de.bikemaintainer.app.ui.customspec

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.bikemaintainer.app.R
import de.bikemaintainer.app.domain.CustomLimits
import de.bikemaintainer.app.domain.CustomSpecification
import de.bikemaintainer.app.domain.CustomSpecificationDraft
import de.bikemaintainer.app.domain.CustomSpecificationField
import de.bikemaintainer.app.domain.MaintenanceTask
import de.bikemaintainer.app.ui.common.AppCard
import de.bikemaintainer.app.ui.common.ErrorText
import de.bikemaintainer.app.ui.common.FormScaffold
import de.bikemaintainer.app.ui.common.FormTextField
import de.bikemaintainer.app.ui.common.saveMessageRes
import de.bikemaintainer.app.ui.common.targetText

@Composable
fun CustomSpecificationsScreen(viewModel: CustomSpecificationsViewModel, onBack: () -> Unit) {
    val state by viewModel.state.collectAsState()
    CustomSpecificationsContent(
        state,
        CustomSpecificationsActions(
            onBack = onBack,
            onRetry = viewModel::retryLoad,
            onNew = viewModel::startNew,
            onEdit = viewModel::startEdit,
            onChange = viewModel::edit,
            onCancel = viewModel::cancelEdit,
            onSave = viewModel::save,
            onDelete = viewModel::askDelete,
            onConfirmDelete = viewModel::confirmDelete,
            onDismissDelete = viewModel::dismissDelete,
            onRestore = viewModel::restore,
            takenNames = viewModel::takenNames,
        ),
    )
}

data class CustomSpecificationsActions(
    val onBack: () -> Unit,
    val onRetry: () -> Unit = {},
    val onNew: () -> Unit = {},
    val onEdit: (Long) -> Unit = {},
    val onChange: ((CustomSpecificationDraft) -> CustomSpecificationDraft) -> Unit = {},
    val onCancel: () -> Unit = {},
    val onSave: () -> Unit = {},
    val onDelete: (Long) -> Unit = {},
    val onConfirmDelete: () -> Unit = {},
    val onDismissDelete: () -> Unit = {},
    val onRestore: (Long) -> Unit = {},
    val takenNames: (Long?) -> List<String> = { emptyList() },
)

/** The list of own target values, or the form while one is created or edited (Back closes the form). */
@Composable
fun CustomSpecificationsContent(state: CustomSpecificationsUiState, actions: CustomSpecificationsActions) {
    val editor = state.editor
    BackHandler(enabled = editor != null) { actions.onCancel() }
    val title = when {
        editor == null -> R.string.custom_spec_title
        editor.id == null -> R.string.custom_spec_new
        else -> R.string.custom_spec_edit
    }
    FormScaffold(
        title = stringResource(title),
        onBack = if (editor != null) actions.onCancel else actions.onBack,
        loading = state.specifications == null,
        loadError = state.loadError,
        onRetry = actions.onRetry,
    ) {
        if (editor != null) {
            EditorForm(editor, state, actions)
        } else {
            SpecificationList(state, actions)
        }
    }
    state.confirmDelete?.let { spec ->
        AlertDialog(
            onDismissRequest = actions.onDismissDelete,
            title = { Text(stringResource(R.string.custom_spec_delete_title, spec.name)) },
            text = { Text(stringResource(R.string.custom_spec_delete_text)) },
            confirmButton = { TextButton(onClick = actions.onConfirmDelete) { Text(stringResource(R.string.delete)) } },
            dismissButton = { TextButton(onClick = actions.onDismissDelete) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun SpecificationList(state: CustomSpecificationsUiState, actions: CustomSpecificationsActions) {
    Text(
        stringResource(R.string.custom_spec_intro),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    state.notice?.let { Text(stringResource(it.messageRes(), it.name), style = MaterialTheme.typography.bodyMedium) }
    state.actionError?.let { ErrorText(stringResource(it.messageRes())) }
    if (state.active.isEmpty()) {
        Text(stringResource(R.string.custom_spec_empty), style = MaterialTheme.typography.bodyLarge)
    }
    state.active.forEach { spec ->
        SpecificationItem(spec, taskName(spec, state.tasks), enabled = !state.busy, onEdit = { actions.onEdit(spec.id) })
    }
    Button(
        onClick = actions.onNew,
        enabled = !state.busy && !state.atLimit,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) { Text(stringResource(R.string.custom_spec_add)) }
    if (state.atLimit) {
        Text(
            stringResource(R.string.custom_spec_error_limit),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (state.archived.isNotEmpty()) {
        Text(
            stringResource(R.string.custom_spec_archived_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 8.dp),
        )
        Text(
            stringResource(R.string.custom_spec_archived_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        state.archived.forEach { spec ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(spec.name, style = MaterialTheme.typography.bodyLarge)
                    Text(customTarget(spec), style = MaterialTheme.typography.bodySmall)
                }
                val label = stringResource(R.string.custom_spec_restore_named, spec.name)
                TextButton(
                    onClick = { actions.onRestore(spec.id) },
                    enabled = !state.busy && !state.atLimit,
                    modifier = Modifier.semantics { contentDescription = label },
                ) { Text(stringResource(R.string.custom_spec_restore)) }
            }
        }
    }
}

@Composable
private fun SpecificationItem(spec: CustomSpecification, task: String?, enabled: Boolean, onEdit: () -> Unit) {
    val label = stringResource(R.string.custom_spec_edit_named, spec.name)
    AppCard(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onEdit),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(spec.name, style = MaterialTheme.typography.titleMedium)
            Text(customTarget(spec), style = MaterialTheme.typography.bodyMedium)
            task?.let {
                Text(
                    stringResource(R.string.custom_spec_for_task, it),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun taskName(spec: CustomSpecification, tasks: List<MaintenanceTask>): String? =
    spec.taskId?.let { id -> tasks.firstOrNull { it.id == id }?.name }

/** "Soll 0,6–0,7 mm", "Soll min. 1100 U/min". */
@Composable
private fun customTarget(spec: CustomSpecification): String =
    stringResource(R.string.measure_custom_value, targetText(spec.min, spec.max).orEmpty(), spec.unit)

@Composable
private fun EditorForm(editor: CustomEditor, state: CustomSpecificationsUiState, actions: CustomSpecificationsActions) {
    val draft = editor.draft
    val invalid = if (editor.showErrors) draft.invalidFields(actions.takenNames(editor.id)) else emptySet()
    val enabled = !editor.saving
    val nameError = when {
        CustomSpecificationField.NAME in invalid -> stringResource(R.string.custom_spec_error_name)
        CustomSpecificationField.NAME_TAKEN in invalid -> stringResource(R.string.custom_spec_error_name_taken)
        else -> null
    }
    FormTextField(
        value = draft.name,
        onValueChange = { v -> actions.onChange { it.copy(name = v.take(CustomLimits.MAX_NAME)) } },
        label = stringResource(R.string.custom_spec_name),
        error = nameError,
        enabled = enabled,
    )
    FormTextField(
        value = draft.unit,
        onValueChange = { v -> actions.onChange { it.copy(unit = v.take(CustomLimits.MAX_UNIT)) } },
        label = stringResource(R.string.custom_spec_unit),
        error = if (CustomSpecificationField.UNIT in invalid) stringResource(R.string.custom_spec_error_unit) else null,
        enabled = enabled,
    )
    val limitError = stringResource(R.string.custom_spec_error_limit_value)
    FormTextField(
        value = draft.min,
        onValueChange = { v -> actions.onChange { it.copy(min = v) } },
        label = stringResource(R.string.custom_spec_min),
        error = when {
            CustomSpecificationField.MIN in invalid -> limitError
            CustomSpecificationField.MIN_ABOVE_MAX in invalid -> stringResource(R.string.custom_spec_error_min_above_max)
            else -> null
        },
        enabled = enabled,
    )
    FormTextField(
        value = draft.max,
        onValueChange = { v -> actions.onChange { it.copy(max = v) } },
        label = stringResource(R.string.custom_spec_max),
        error = if (CustomSpecificationField.MAX in invalid) limitError else null,
        enabled = enabled,
    )
    if (CustomSpecificationField.NO_LIMIT in invalid) {
        ErrorText(stringResource(R.string.custom_spec_error_no_limit))
    } else {
        Text(
            stringResource(R.string.custom_spec_limits_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    TaskChoice(draft.taskId, state.tasks, enabled) { id -> actions.onChange { it.copy(taskId = id) } }
    editor.error?.let { ErrorText(stringResource(it.messageRes())) }
    Button(onClick = actions.onSave, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(stringResource(R.string.save))
    }
    if (editor.id != null) {
        OutlinedButton(
            onClick = { actions.onDelete(editor.id) },
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) { Text(stringResource(R.string.custom_spec_delete)) }
    }
}

/** The task that suggests the target value when it is recorded; "none" is the first choice. */
@Composable
private fun TaskChoice(selected: Long?, tasks: List<MaintenanceTask>, enabled: Boolean, onSelect: (Long?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val none = stringResource(R.string.custom_spec_no_task)
    val current = tasks.firstOrNull { it.id == selected }?.name ?: none
    Box {
        OutlinedButton(onClick = { open = true }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.custom_spec_task_value, current))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(none) }, onClick = {
                open = false
                onSelect(null)
            })
            tasks.forEach { task ->
                DropdownMenuItem(text = { Text(task.name) }, onClick = {
                    open = false
                    onSelect(task.id)
                })
            }
        }
    }
}

private fun CustomNotice.messageRes(): Int = when (kind) {
    CustomNotice.Kind.CREATED -> R.string.custom_spec_notice_created
    CustomNotice.Kind.RESTORED -> R.string.custom_spec_notice_restored
    CustomNotice.Kind.UPDATED -> R.string.custom_spec_notice_updated
    CustomNotice.Kind.DELETED -> R.string.custom_spec_notice_deleted
    CustomNotice.Kind.ARCHIVED -> R.string.custom_spec_notice_archived
}

private fun CustomSaveError.messageRes(): Int = when (this) {
    CustomSaveError.NameTaken -> R.string.custom_spec_error_name_taken
    CustomSaveError.Limit -> R.string.custom_spec_error_limit_reached
    is CustomSaveError.Other -> error.saveMessageRes(R.string.error_custom_spec_not_found)
}
