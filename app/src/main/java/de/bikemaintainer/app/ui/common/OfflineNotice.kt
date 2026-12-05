package de.bikemaintainer.app.ui.common

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import de.bikemaintainer.app.R
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * Shown instead of "No connection." while a screen shows the data stored offline: from when it is. Not an error
 * colour – the screen works, the data is only possibly out of date. Announced politely, like [ErrorText].
 */
@Composable
fun OfflineNotice(asOf: Instant, modifier: Modifier = Modifier, zone: ZoneId = ZoneId.systemDefault()) {
    val formatted = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withZone(zone).format(asOf)
    Text(
        text = stringResource(R.string.offline_as_of, formatted),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
        modifier = modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}

/**
 * Shown while a screen shows the data stored on the device and asks the server (app#69): quiet, no spinner over the
 * data; the fresh answer replaces it, or [OfflineNotice] follows.
 */
@Composable
fun UpdatingNotice(modifier: Modifier = Modifier) {
    Text(
        text = stringResource(R.string.updating),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
        modifier = modifier,
    )
}

/** List key of the status line, so it keeps its place in a lazy list when the notice in it changes. */
const val STATUS_LINE = "status-line"

/**
 * Whether a screen keeps the line of its status notice ([UpdatingNotice], [OfflineNotice], an error): once a notice
 * was [shown], its line stays (as [StatusLinePlaceholder]) after the notice goes, so the content below does not move
 * up under the user's finger and a tap in that moment still hits what was aimed at (app#114).
 */
@Composable
fun rememberStatusLine(shown: Boolean): Boolean {
    var kept by remember { mutableStateOf(false) }
    if (shown && !kept) SideEffect { kept = true }
    return shown || kept
}

/** Keeps the space of a notice that is gone: invisible and not announced (see [rememberStatusLine]). */
@Composable
fun StatusLinePlaceholder(modifier: Modifier = Modifier) {
    UpdatingNotice(modifier.alpha(0f).clearAndSetSemantics {})
}
