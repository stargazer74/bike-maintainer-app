package de.bikemaintainer.app.ui.settings

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import de.bikemaintainer.app.ui.common.ErrorText
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import de.bikemaintainer.app.BuildConfig
import de.bikemaintainer.app.R
import de.bikemaintainer.app.domain.ServerMode
import de.bikemaintainer.app.ui.common.LoadingIndicator
import de.bikemaintainer.app.ui.common.WebLinks
import de.bikemaintainer.app.ui.common.accessStatusText
import de.bikemaintainer.app.ui.common.rememberWebLinkOpener
import de.bikemaintainer.app.ui.theme.ThemeMode
import de.bikemaintainer.app.ui.theme.ThemeSetting
import java.time.LocalDate

private enum class Confirm { LOGOUT, SWITCH_SERVER }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(viewModel: SettingsViewModel, onBack: () -> Unit, onNavigate: (Any) -> Unit) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current
    LaunchedEffect(state.next) {
        state.next?.let {
            if (state.accountDeleted) {
                Toast.makeText(context, R.string.settings_delete_account_done, Toast.LENGTH_LONG).show()
            }
            viewModel.navigated()
            onNavigate(it)
        }
    }
    var confirm by rememberSaveable { mutableStateOf<Confirm?>(null) }
    var deleteOpen by rememberSaveable { mutableStateOf(false) }
    val openLink = rememberWebLinkOpener()
    // The permission can change in the system settings meanwhile.
    LifecycleResumeEffect(Unit) {
        viewModel.refreshPermission()
        onPauseOrDispose {}
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.refreshPermission()
    }
    // The configuration locale follows setApplicationLocales, so this reacts to the picker below.
    val german = LocalConfiguration.current.locales[0]?.language == "de"
    val selected = AppCompatDelegate.getApplicationLocales().let { if (it.isEmpty) "" else it[0]?.language.orEmpty() }
    // AppCompat recreates the activity on a change; the state only matters until then.
    var theme by remember { mutableStateOf(ThemeMode.applied()) }

    Scaffold(

        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            painterResource(R.drawable.ic_arrow_back),
                            contentDescription = stringResource(R.string.back),
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Section(R.string.settings_language)
            RadioOption(R.string.settings_language_system, selected == "") { setLanguage("") }
            RadioOption(R.string.settings_language_german, selected == "de") { setLanguage("de") }
            RadioOption(R.string.settings_language_english, selected == "en") { setLanguage("en") }

            Section(R.string.settings_theme)
            ThemeMode.entries.forEach { mode ->
                RadioOption(themeLabel(mode), theme == mode) {
                    theme = mode
                    ThemeSetting.set(context, mode)
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .toggleable(
                        value = state.notificationsEnabled,
                        role = Role.Switch,
                        onValueChange = { on ->
                            viewModel.setNotificationsEnabled(on)
                            if (on && Build.VERSION.SDK_INT >= 33 &&
                                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                                PackageManager.PERMISSION_GRANTED
                            ) {
                                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        },
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.settings_notifications), modifier = Modifier.weight(1f))
                Switch(checked = state.notificationsEnabled, onCheckedChange = null)
            }
            if (state.notificationsBlocked) {
                Text(
                    stringResource(R.string.settings_notifications_blocked),
                    style = MaterialTheme.typography.bodyMedium,
                )
                TextButton(
                    onClick = {
                        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        // Some devices have no such screen; then there is nothing more to offer.
                        try {
                            context.startActivity(intent)
                        } catch (_: ActivityNotFoundException) {
                            // intentionally ignored
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.settings_open_system)) }
            }

            Section(R.string.settings_connection)
            state.serverUrl?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
            val who = state.account?.let { it.email ?: it.displayName }
            who?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
            // Trial or read-only; nothing in household mode, with a subscription or full access.
            if (state.mode == ServerMode.PORTAL) {
                state.account?.let { accessStatusText(it.access, LocalDate.now()) }?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            OutlinedButton(
                onClick = { confirm = Confirm.LOGOUT },
                enabled = !state.busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.settings_logout)) }
            OutlinedButton(
                onClick = { confirm = Confirm.SWITCH_SERVER },
                enabled = !state.busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.settings_switch_server)) }
            // Household profiles have no account; the server answers 404 there anyway.
            if (state.mode == ServerMode.PORTAL) {
                OutlinedButton(
                    onClick = { deleteOpen = true },
                    enabled = !state.busy && !state.deleting,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.settings_delete_account)) }
            }
            if (state.busy) LoadingIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))

            // Not tied to the website address, so it shows in household mode too.
            Section(R.string.settings_about)
            Text(
                stringResource(R.string.companion_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                stringResource(R.string.settings_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
                style = MaterialTheme.typography.bodyMedium,
            )

            state.websiteUrl?.let { site ->
                Section(R.string.settings_legal)
                LinkButton(R.string.legal_imprint) { openLink(WebLinks.imprint(site, german)) }
                LinkButton(R.string.legal_privacy) { openLink(WebLinks.privacy(site, german)) }
                LinkButton(R.string.legal_website) { openLink(WebLinks.home(site, german)) }
            }
        }
    }

    if (deleteOpen) {
        DeleteAccountDialog(
            email = state.account?.email,
            deleting = state.deleting,
            error = state.deleteError,
            onDelete = viewModel::deleteAccount,
            onPasswordChange = viewModel::clearDeleteError,
            onDismiss = {
                deleteOpen = false
                viewModel.clearDeleteError()
            },
        )
    }

    confirm?.let { which ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = {
                Text(
                    stringResource(
                        if (which == Confirm.LOGOUT) R.string.settings_logout else R.string.settings_switch_server,
                    ),
                )
            },
            text = {
                Column {
                    Text(
                        stringResource(
                            if (which == Confirm.LOGOUT) R.string.settings_logout_confirm
                            else R.string.settings_switch_server_confirm,
                        ),
                    )
                    if (state.pendingCount > 0) {
                        ErrorText(
                            pluralStringResource(R.plurals.settings_pending_lost, state.pendingCount, state.pendingCount),
                            Modifier.padding(top = 8.dp),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirm = null
                        if (which == Confirm.LOGOUT) viewModel.logout() else viewModel.switchServer()
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(
                        stringResource(
                            if (which == Confirm.LOGOUT) R.string.settings_logout else R.string.settings_switch_server,
                        ),
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirm = null }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

private fun themeLabel(mode: ThemeMode) = when (mode) {
    ThemeMode.SYSTEM -> R.string.settings_theme_system
    ThemeMode.LIGHT -> R.string.settings_theme_light
    ThemeMode.DARK -> R.string.settings_theme_dark
}

private fun setLanguage(tag: String) =
    AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag))

@Composable
private fun Section(title: Int) {
    Text(
        stringResource(title),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 16.dp),
    )
}

@Composable
private fun RadioOption(label: Int, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(stringResource(label), modifier = Modifier.padding(start = 12.dp))
    }
}

@Composable
private fun LinkButton(label: Int, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(label)) }
}
