package de.bikemaintainer.app.ui.vehicle

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.bikemaintainer.app.R
import de.bikemaintainer.app.domain.MaintenanceLog
import de.bikemaintainer.app.domain.MaintenanceTask
import de.bikemaintainer.app.ui.common.AppCard
import de.bikemaintainer.app.ui.common.mileageText
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** How many entries the log book shows before "Show all". */
const val LOG_BOOK_PREVIEW = 5

/**
 * The maintenance entries of the vehicle, newest first (app#141). Tapping one opens it to be changed or deleted;
 * without [onOpen] (read-only account) they are only listed. Tasks deleted meanwhile are left out of the names.
 */
@Composable
fun LogBookSection(logs: List<MaintenanceLog>, tasks: List<MaintenanceTask>, onOpen: ((Long) -> Unit)?) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val names = tasks.associate { it.id to it.name }
    val shown = if (expanded) logs else logs.take(LOG_BOOK_PREVIEW)
    Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.log_book_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        shown.forEach { log -> LogBookEntry(log, names, onOpen) }
        if (!expanded && logs.size > LOG_BOOK_PREVIEW) {
            TextButton(onClick = { expanded = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.log_book_show_all, logs.size))
            }
        }
    }
}

@Composable
private fun LogBookEntry(log: MaintenanceLog, names: Map<Long, String>, onOpen: ((Long) -> Unit)?) {
    val locale = LocalConfiguration.current.locales[0]
    val date = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(log.performedAt)
    val click = onOpen?.let { Modifier.clickable(role = Role.Button) { it(log.id) } } ?: Modifier
    val taskNames = log.taskIds.mapNotNull { names[it] }.sorted().joinToString(", ")
    // One TalkBack stop per entry: date, mileage, tasks.
    AppCard(Modifier.fillMaxWidth().then(click).semantics(mergeDescendants = true) {}) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.log_book_entry, date, mileageText(log.mileage)), style = MaterialTheme.typography.titleSmall)
            if (taskNames.isNotEmpty()) {
                Text(taskNames, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
