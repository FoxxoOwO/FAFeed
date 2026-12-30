package cz.foxxo.fafeed.ui

import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import cz.foxxo.fafeed.BuildConfig
import cz.foxxo.fafeed.R
import cz.foxxo.fafeed.data.AccountCredentials
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import cz.foxxo.fafeed.FaApp
import cz.foxxo.fafeed.data.FaParser
import cz.foxxo.fafeed.data.Prefs
import cz.foxxo.fafeed.ui.theme.THEME_DARK
import cz.foxxo.fafeed.ui.theme.THEME_LIGHT
import cz.foxxo.fafeed.ui.theme.THEME_SYSTEM
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    state: FeedState,
    updateVm: UpdateViewModel,
    onSafeOnly: (Boolean) -> Unit,
    onBlurNsfw: (Boolean) -> Unit,
    onSyncAll: () -> Unit,
    onMuteUser: (String) -> Unit,
    onUnmuteUser: (String) -> Unit,
    onLogout: () -> Unit,
    onDismiss: () -> Unit,
    lang: String = LANG_SYSTEM,
    onSetLang: (String) -> Unit = {},
    theme: String = THEME_SYSTEM,
    onSetTheme: (String) -> Unit = {},
    dynamicColor: Boolean = false,
    onSetDynamicColor: (Boolean) -> Unit = {},
    accounts: List<AccountCredentials> = emptyList(),
    activeAccount: String = "",
    onSwitchAccount: (String) -> Unit = {},
    onRemoveAccount: (String) -> Unit = {},
    onAddAccount: () -> Unit = {},
    onExportBackup: () -> String = { "" },
    onImportBackup: (String) -> Boolean = { false },
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
    val app = context.applicationContext as? FaApp
    val prefs = remember { app?.prefs ?: Prefs(context) }
    var folderName by remember { mutableStateOf(prefs.downloadTreeName) }
    var hasCustomFolder by remember { mutableStateOf(prefs.downloadTreeUri.isNotBlank()) }
    var autoUpdate by remember { mutableStateOf(prefs.autoUpdate) }
    var muteInput by remember { mutableStateOf("") }
    var confirmLogout by remember { mutableStateOf(false) }
    var confirmRemoveUser by remember { mutableStateOf<String?>(null) }

    val selectedFolderLabel = stringResource(R.string.selected_folder)
    val scope = rememberCoroutineScope()
    var cacheBytes by remember { mutableLongStateOf(-1L) }
    var cacheRefresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(cacheRefresh) {
        cacheBytes = withContext(Dispatchers.IO) { app?.imageDiskCache?.size ?: 0L }
    }

    val backupExport = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val payload = onExportBackup()
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(payload.toByteArray(Charsets.UTF_8))
                    } != null
                }.getOrDefault(false)
            }
            val msg = resources.getString(if (ok) R.string.backup_exported else R.string.backup_export_failed)
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    }
    val backupImport = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val json = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        input.readBytes().toString(Charsets.UTF_8)
                    }
                }.getOrNull()
            }
            val ok = json != null && onImportBackup(json)
            if (ok) {
                folderName = prefs.downloadTreeName
                hasCustomFolder = prefs.downloadTreeUri.isNotBlank()
            }
            val msg = resources.getString(if (ok) R.string.backup_imported else R.string.backup_import_failed)
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    }

    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            val name = DocumentFile.fromTreeUri(context, uri)?.name ?: uri.lastPathSegment ?: selectedFolderLabel
            prefs.downloadTreeUri = uri.toString()
            prefs.downloadTreeName = name
            folderName = name
            hasCustomFolder = true
        }
    }

    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text(stringResource(R.string.confirm_logout_title)) },
            text = { Text(stringResource(R.string.confirm_logout_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmLogout = false
                        onDismiss()
                        onLogout()
                    },
                ) {
                    Text(stringResource(R.string.log_out), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmLogout = false }) {
                    Text(stringResource(R.string.update_cancel))
                }
            },
        )
    }

    confirmRemoveUser?.let { userToRemove ->
        AlertDialog(
            onDismissRequest = { confirmRemoveUser = null },
            title = { Text(stringResource(R.string.confirm_remove_account_title, userToRemove)) },
            text = { Text(stringResource(R.string.confirm_remove_account_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmRemoveUser = null
                        onRemoveAccount(userToRemove)
                    },
                ) {
                    Text(stringResource(R.string.account_remove), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemoveUser = null }) {
                    Text(stringResource(R.string.update_cancel))
                }
            },
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
        ) {
            Text(stringResource(R.string.settings_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(
                if (state.user.isNotBlank()) stringResource(R.string.signed_in_as, state.user)
                else stringResource(R.string.not_signed_in),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(14.dp))
            HorizontalDivider()
            Spacer(Modifier.height(14.dp))

            Text(stringResource(R.string.accounts), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.accounts_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            accounts.forEach { account ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "@${account.user}" + if (account.user.equals(activeAccount, ignoreCase = true)) {
                            " • ${stringResource(R.string.account_active)}"
                        } else {
                            ""
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    if (!account.user.equals(activeAccount, ignoreCase = true)) {
                        TextButton(onClick = { onSwitchAccount(account.user) }) {
                            Text(stringResource(R.string.account_switch))
                        }
                    }
                    TextButton(onClick = { confirmRemoveUser = account.user }) {
                        Text(stringResource(R.string.account_remove))
                    }
                }
            }
            TextButton(onClick = onAddAccount) {
                Text(stringResource(R.string.add_account))
            }

            Spacer(Modifier.height(18.dp))

            SettingSwitch(
                title = stringResource(R.string.hide_nsfw),
                subtitle = stringResource(R.string.hide_nsfw_subtitle),
                checked = state.safeOnly,
                onChange = onSafeOnly,
            )
            SettingSwitch(
                title = stringResource(R.string.blur_nsfw),
                subtitle = stringResource(R.string.blur_nsfw_subtitle),
                checked = state.blurNsfw,
                onChange = onBlurNsfw,
            )

            Spacer(Modifier.height(10.dp))
            HorizontalDivider()
            Spacer(Modifier.height(14.dp))

            Text(stringResource(R.string.muted_users), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.muted_users_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            if (state.mutedUsers.isEmpty()) {
                Text(
                    stringResource(R.string.no_muted_users),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    state.mutedUsers.sorted().forEach { user ->
                        FilterChip(
                            selected = true,
                            onClick = { onUnmuteUser(user) },
                            label = { Text("@$user") },
                            trailingIcon = {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.mute_remove, user),
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = muteInput,
                onValueChange = { muteInput = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(stringResource(R.string.mute_add)) },
                placeholder = { Text("@username") },
                trailingIcon = {
                    IconButton(
                        onClick = {
                            onMuteUser(muteInput)
                            muteInput = ""
                        },
                        enabled = normalizeUser(muteInput).isNotBlank(),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.mute_add))
                    }
                },
            )

            Spacer(Modifier.height(14.dp))

            Text(
                stringResource(R.string.language),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    LANG_SYSTEM to stringResource(R.string.lang_system),
                    "cs" to stringResource(R.string.lang_czech),
                    "en" to stringResource(R.string.lang_english),
                ).forEach { (tag, label) ->
                    FilterChip(
                        selected = lang == tag,
                        onClick = { onSetLang(tag) },
                        label = { Text(label) },
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            HorizontalDivider()
            Spacer(Modifier.height(14.dp))

            Text(stringResource(R.string.theme), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    THEME_SYSTEM to stringResource(R.string.theme_system),
                    THEME_LIGHT to stringResource(R.string.theme_light),
                    THEME_DARK to stringResource(R.string.theme_dark),
                ).forEach { (value, label) ->
                    FilterChip(
                        selected = theme == value,
                        onClick = { onSetTheme(value) },
                        label = { Text(label) },
                    )
                }
            }
            SettingSwitch(
                title = stringResource(R.string.dynamic_color),
                subtitle = stringResource(
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        R.string.dynamic_color_subtitle
                    } else {
                        R.string.dynamic_color_unavailable
                    },
                ),
                checked = dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
                enabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
                onChange = onSetDynamicColor,
            )

            Spacer(Modifier.height(10.dp))
            HorizontalDivider()
            Spacer(Modifier.height(14.dp))

            Text(stringResource(R.string.watchlist), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            val syncedSuffix = if (state.lastSyncAt > 0) {
                stringResource(
                    R.string.synced_at,
                    Instant.ofEpochMilli(state.lastSyncAt)
                        .atZone(ZoneId.systemDefault())
                        .format(
                            DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT, FormatStyle.SHORT)
                                .withLocale(locale),
                        ),
                )
            } else ""
            Text(
                pluralStringResource(
                    R.plurals.followed_count,
                    state.followedCount,
                    state.followedCount,
                ) + (if (syncedSuffix.isEmpty()) "" else " $syncedSuffix"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (state.refreshing) {
                Text(
                    if (state.progressTotal > 0) {
                        stringResource(R.string.syncing_progress, state.progressDone, state.progressTotal)
                    } else {
                        stringResource(R.string.syncing)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            TextButton(onClick = onSyncAll, enabled = !state.refreshing) {
                Text(stringResource(R.string.sync_all))
            }
            Text(
                stringResource(R.string.sync_all_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(10.dp))
            HorizontalDivider()
            Spacer(Modifier.height(14.dp))

            Text(stringResource(R.string.download_folder), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(
                folderName.ifBlank { stringResource(R.string.default_folder) },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = { folderPicker.launch(null) }) {
                    Icon(Icons.Rounded.Folder, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.choose_folder))
                }
                if (hasCustomFolder) {
                    TextButton(onClick = {
                        prefs.downloadTreeUri = ""
                        prefs.downloadTreeName = ""
                        folderName = ""
                        hasCustomFolder = false
                    }) {
                        Text(stringResource(R.string.default_option))
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            HorizontalDivider()
            Spacer(Modifier.height(14.dp))

            Text(stringResource(R.string.thumb_cache), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(
                if (cacheBytes < 0) stringResource(R.string.cache_counting)
                else stringResource(
                    R.string.cache_usage,
                    formatBytes(cacheBytes),
                    formatBytes(FaApp.DISK_CACHE_MAX_BYTES),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(
                onClick = {
                    scope.launch {
                        withContext(Dispatchers.IO) { app?.imageDiskCache?.clear() }
                        cacheRefresh++
                    }
                },
            ) {
                Text(stringResource(R.string.clear_cache))
            }

            Spacer(Modifier.height(10.dp))
            HorizontalDivider()
            Spacer(Modifier.height(14.dp))

            Text(stringResource(R.string.updates_section), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.current_version, BuildConfig.VERSION_NAME),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SettingSwitch(
                title = stringResource(R.string.auto_update),
                subtitle = stringResource(R.string.auto_update_subtitle),
                checked = autoUpdate,
                onChange = {
                    autoUpdate = it
                    updateVm.setAutoUpdate(it)
                },
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = { updateVm.checkNow() }, enabled = !updateVm.state.checking && !updateVm.state.downloading) {
                    Text(stringResource(if (updateVm.state.checking) R.string.update_checking else R.string.check_updates))
                }
                if (updateVm.state.release != null) {
                    TextButton(onClick = { updateVm.showPrompt() }) {
                        Text(stringResource(R.string.update_available_short))
                    }
                }
            }
            updateVm.state.notice?.let {
                Text(
                    stringResource(it),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(10.dp))
            HorizontalDivider()
            Spacer(Modifier.height(14.dp))

            Text(stringResource(R.string.backup), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.backup_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { backupExport.launch("fafeed-backup-${System.currentTimeMillis()}.json") }) {
                    Text(stringResource(R.string.backup_export))
                }
                TextButton(onClick = { backupImport.launch(arrayOf("application/json", "*/*")) }) {
                    Text(stringResource(R.string.backup_import))
                }
            }

            Spacer(Modifier.height(10.dp))
            HorizontalDivider()
            Spacer(Modifier.height(14.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        onDismiss()
                        openInBrowser(context, FaParser.BASE + "/msg/submissions/")
                    }
                    .padding(vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.open_feed_on_fa), style = MaterialTheme.typography.bodyLarge)
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { confirmLogout = true }
                    .padding(vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.Logout,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    stringResource(R.string.log_out),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun SettingSwitch(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1_000_000_000L -> String.format(Locale.US, "%.1f GB", bytes / 1_000_000_000.0)
    bytes >= 1_000_000L -> String.format(Locale.US, "%.0f MB", bytes / 1_000_000.0)
    bytes >= 1_000L -> "${bytes / 1_000} kB"
    else -> "$bytes B"
}
