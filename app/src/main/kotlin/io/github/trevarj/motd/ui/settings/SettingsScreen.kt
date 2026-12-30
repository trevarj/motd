package io.github.trevarj.motd.ui.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.ImportExport
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.trevarj.motd.R
import io.github.trevarj.motd.service.DeliveryMode
import io.github.trevarj.motd.ui.about.appVersion
import io.github.trevarj.motd.ui.theme.readableForeground
import java.util.Locale
import io.github.trevarj.motd.ui.components.EmojiOutlinedTextField as OutlinedTextField
import io.github.trevarj.motd.ui.components.EmojiText as Text
import io.github.trevarj.motd.ui.theme.UiIcon as Icon

@Composable
fun SettingsScreen(
    onBack: () -> Unit = {},
    onOpenAppearance: () -> Unit = {},
    onOpenChat: () -> Unit = {},
    onOpenSecurity: () -> Unit = {},
    onOpenDelivery: () -> Unit = {},
    onOpenNotifications: () -> Unit = {},
    onOpenHistory: () -> Unit = {},
    onOpenNetworks: () -> Unit = {},
    onOpenUploads: () -> Unit = {},
    onOpenBackupRestore: () -> Unit = {},
    onOpenLabs: () -> Unit = {},
    onOpenAbout: () -> Unit = {},
    onOpenSearchResult: (SettingsSearchDestination) -> Unit = {},
    viewModel: SettingsHomeViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val voiceInvitesEnabled by viewModel.voiceInvitesEnabled.collectAsStateWithLifecycle(initialValue = false)
    val usesGooglePush by viewModel.usesGooglePush.collectAsStateWithLifecycle(initialValue = false)
    SettingsContent(
        state = state,
        voiceInvitesEnabled = voiceInvitesEnabled,
        usesGooglePush = usesGooglePush,
        onQueryChange = viewModel::setQuery,
        onBack = onBack,
        onOpenAppearance = onOpenAppearance,
        onOpenChat = onOpenChat,
        onOpenSecurity = onOpenSecurity,
        onOpenDelivery = onOpenDelivery,
        onOpenNotifications = onOpenNotifications,
        onOpenHistory = onOpenHistory,
        onOpenNetworks = onOpenNetworks,
        onOpenUploads = onOpenUploads,
        onOpenBackupRestore = onOpenBackupRestore,
        onOpenLabs = onOpenLabs,
        onOpenAbout = onOpenAbout,
        onOpenSearchResult = onOpenSearchResult,
    )
}

@Composable
fun SettingsContent(
    state: SettingsHomeUiState,
    onQueryChange: (String) -> Unit,
    onBack: () -> Unit,
    onOpenAppearance: () -> Unit,
    onOpenChat: () -> Unit,
    onOpenSecurity: () -> Unit = {},
    onOpenDelivery: () -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenNetworks: () -> Unit,
    onOpenUploads: () -> Unit,
    onOpenBackupRestore: () -> Unit,
    onOpenLabs: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenSearchResult: (SettingsSearchDestination) -> Unit,
    onOpenHistory: () -> Unit = {},
    voiceInvitesEnabled: Boolean = false,
    usesGooglePush: Boolean = false,
) {
    var searching by rememberSaveable { mutableStateOf(state.query.isNotEmpty()) }
    var searchFocusRequested by rememberSaveable(searching) { mutableStateOf(false) }
    val fieldReveal = Modifier.disclosureClip(searching, fromEnd = true)
    val closeSearch = {
        searching = false
        onQueryChange("")
    }
    BackHandler(enabled = searching, onBack = closeSearch)

    SettingsScaffold(
        title = stringResource(R.string.settings_title),
        onBack = if (searching) closeSearch else onBack,
        modifier = Modifier.testTag("screen_settings"),
        topActions = {
            IconButton(
                onClick = {
                    if (searching) closeSearch() else searching = true
                },
                modifier = Modifier.testTag("settings_search_action"),
            ) {
                Icon(
                    if (searching) Icons.Filled.Close else Icons.Outlined.Search,
                    stringResource(if (searching) R.string.settings_search_close else R.string.settings_search_open),
                )
            }
        },
    ) {
        if (searching) {
            val focusRequester = remember { FocusRequester() }
            val keyboard = LocalSoftwareKeyboardController.current
            LaunchedEffect(Unit) {
                if (!searchFocusRequested) {
                    focusRequester.requestFocus()
                    keyboard?.show()
                    searchFocusRequested = true
                }
            }
            OutlinedTextField(
                value = state.query,
                onValueChange = onQueryChange,
                singleLine = true,
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                label = { Text(stringResource(R.string.settings_search_hint)) },
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .then(fieldReveal)
                        .focusRequester(focusRequester)
                        .testTag("settings_search_field"),
            )
            if (state.query.isBlank()) {
                Text(stringResource(R.string.settings_search_prompt), modifier = Modifier.testTag("settings_search_prompt"))
            } else {
                val resources = LocalResources.current
                val configuration = LocalConfiguration.current
                val locale = configuration.locales[0] ?: Locale.ROOT
                val entries =
                    remember(resources, configuration, state.networks, state.uploads, voiceInvitesEnabled, usesGooglePush) {
                        buildSettingsSearchEntries(
                            networks = state.networks,
                            uploads = state.uploads,
                            resolve = resources::getString,
                            networkTitle = { network, section -> resources.getString(R.string.settings_search_network_title, network, section) },
                            locale = locale,
                            voiceInvitesEnabled = voiceInvitesEnabled,
                            usesGooglePush = usesGooglePush,
                        )
                    }
                val results = remember(state.query, entries, locale) { searchSettings(state.query, entries, locale) }
                Text(
                    stringResource(R.string.settings_search_results),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.readableForeground(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.semantics { heading() },
                )
                if (results.isEmpty()) {
                    Text(stringResource(R.string.settings_search_empty), modifier = Modifier.testTag("settings_search_empty"))
                } else {
                    SettingsGroup {
                        results.forEachIndexed { index, result ->
                            val destination = result.destination
                            SettingsNavigationRow(
                                title = result.title,
                                summary = result.summary,
                                icon = destination.directoryIcon(),
                                modifier =
                                    Modifier.testTag(
                                        when (destination) {
                                            SettingsSearchDestination.Language -> "settings_search_result_language"
                                            is SettingsSearchDestination.Page -> "settings_search_result_page_${destination.page.name}_${destination.target.name}"
                                            is SettingsSearchDestination.Network -> "settings_search_result_network_${destination.networkId}_${destination.target.name}"
                                        },
                                    ),
                                onClick = { onOpenSearchResult(destination) },
                            )
                            if (index != results.lastIndex) SettingsDivider(afterLeadingIcon = true)
                        }
                    }
                }
            }
        } else {
            SettingsRoot(
                state = state,
                usesGooglePush = usesGooglePush,
                onOpenAppearance = onOpenAppearance,
                onOpenChat = onOpenChat,
                onOpenSecurity = onOpenSecurity,
                onOpenDelivery = onOpenDelivery,
                onOpenNotifications = onOpenNotifications,
                onOpenHistory = onOpenHistory,
                onOpenNetworks = onOpenNetworks,
                onOpenUploads = onOpenUploads,
                onOpenBackupRestore = onOpenBackupRestore,
                onOpenLabs = onOpenLabs,
                onOpenAbout = onOpenAbout,
            )
        }
    }
}

private fun SettingsSearchDestination.directoryIcon() =
    when (this) {
        SettingsSearchDestination.Language -> {
            Icons.Outlined.Translate
        }

        is SettingsSearchDestination.Network -> {
            Icons.Outlined.Lan
        }

        is SettingsSearchDestination.Page -> {
            when (page) {
                SettingsSearchPage.ROOT -> Icons.Outlined.Search
                SettingsSearchPage.APPEARANCE -> Icons.Outlined.Palette
                SettingsSearchPage.CHAT -> Icons.Outlined.ChatBubbleOutline
                SettingsSearchPage.SECURITY -> Icons.Outlined.Security
                SettingsSearchPage.CHAT_SOUNDS -> Icons.Outlined.MusicNote
                SettingsSearchPage.DELIVERY -> Icons.AutoMirrored.Outlined.Send
                SettingsSearchPage.NOTIFICATIONS -> Icons.Outlined.Notifications
                SettingsSearchPage.HISTORY -> Icons.Outlined.History
                SettingsSearchPage.UPLOADS -> Icons.Outlined.CloudUpload
                SettingsSearchPage.NETWORKS -> Icons.Outlined.Lan
                SettingsSearchPage.BACKUP -> Icons.Outlined.ImportExport
                SettingsSearchPage.LABS -> Icons.Outlined.Science
                SettingsSearchPage.AI_LABS -> Icons.Outlined.AutoAwesome
                SettingsSearchPage.ABOUT -> Icons.Outlined.Info
            }
        }
    }

@Composable
private fun SettingsRoot(
    state: SettingsHomeUiState,
    usesGooglePush: Boolean,
    onOpenAppearance: () -> Unit,
    onOpenChat: () -> Unit,
    onOpenSecurity: () -> Unit = {},
    onOpenDelivery: () -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenNetworks: () -> Unit,
    onOpenUploads: () -> Unit,
    onOpenBackupRestore: () -> Unit,
    onOpenLabs: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenHistory: () -> Unit = {},
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    SettingsGroup(title = stringResource(R.string.settings_group_connections)) {
        SettingsNavigationRow(
            title = stringResource(R.string.settings_networks),
            icon = Icons.Outlined.Lan,
            summary = stringResource(R.string.settings_networks_summary),
            value = pluralStringResource(R.plurals.settings_network_count, state.networks.size, state.networks.size),
            modifier = Modifier.testTag("settings_category_networks"),
            onClick = onOpenNetworks,
        )
    }
    SettingsGroup(title = stringResource(R.string.settings_group_experience)) {
        SettingsNavigationRow(
            title = stringResource(R.string.settings_appearance),
            icon = Icons.Outlined.Palette,
            iconTint = colors.tertiary,
            summary = stringResource(R.string.settings_appearance_summary),
            value = appearancePaletteSummary(state.appearance),
            modifier = Modifier.testTag("settings_category_appearance"),
            onClick = onOpenAppearance,
        )
        SettingsDivider(afterLeadingIcon = true)
        SettingsNavigationRow(
            title = stringResource(R.string.settings_app_language),
            icon = Icons.Outlined.Translate,
            summary = stringResource(appLanguageSummary()),
            modifier = Modifier.testTag("settings_category_language"),
            onClick = { context.openLanguageSettings() },
        )
        SettingsDivider(afterLeadingIcon = true)
        SettingsNavigationRow(
            title = stringResource(R.string.settings_chat),
            icon = Icons.Outlined.ChatBubbleOutline,
            iconTint = colors.secondary,
            summary = stringResource(R.string.settings_chat_summary),
            modifier = Modifier.testTag("settings_category_chat"),
            onClick = onOpenChat,
        )
        SettingsDivider(afterLeadingIcon = true)
        SettingsNavigationRow(
            title = stringResource(R.string.settings_security),
            icon = Icons.Outlined.Security,
            summary = stringResource(R.string.settings_security_summary),
            modifier = Modifier.testTag("settings_category_security"),
            onClick = onOpenSecurity,
        )
    }
    SettingsGroup(title = stringResource(R.string.settings_group_services)) {
        SettingsNavigationRow(
            title = stringResource(R.string.settings_delivery),
            icon = Icons.AutoMirrored.Outlined.Send,
            iconTint = colors.secondary,
            summary = stringResource(R.string.settings_delivery_summary),
            value =
                stringResource(
                    when {
                        state.settings.deliveryMode != DeliveryMode.UNIFIED_PUSH -> R.string.settings_delivery_socket
                        usesGooglePush -> R.string.settings_delivery_google_push
                        else -> R.string.settings_delivery_push
                    },
                ),
            modifier = Modifier.testTag("settings_category_delivery"),
            onClick = onOpenDelivery,
        )
        SettingsDivider(afterLeadingIcon = true)
        SettingsNavigationRow(
            title = stringResource(R.string.settings_notifications),
            icon = Icons.Outlined.Notifications,
            iconTint = colors.tertiary,
            summary = stringResource(R.string.settings_notifications_summary),
            modifier = Modifier.testTag("settings_category_notifications"),
            onClick = onOpenNotifications,
        )
        SettingsDivider(afterLeadingIcon = true)
        SettingsNavigationRow(
            title = stringResource(R.string.settings_uploads),
            icon = Icons.Outlined.CloudUpload,
            summary = stringResource(R.string.settings_uploads_summary),
            value = attachmentBackendLabel(state.uploads.backend),
            modifier = Modifier.testTag("settings_category_uploads"),
            onClick = onOpenUploads,
        )
    }
    SettingsGroup(title = stringResource(R.string.settings_group_data_support)) {
        SettingsNavigationRow(
            title = stringResource(R.string.settings_history),
            icon = Icons.Outlined.History,
            iconTint = colors.secondary,
            summary = stringResource(R.string.settings_history_summary),
            value = historyRetentionValue(state.settings),
            modifier = Modifier.testTag("settings_category_history"),
            onClick = onOpenHistory,
        )
        SettingsDivider(afterLeadingIcon = true)
        SettingsNavigationRow(
            title = stringResource(R.string.settings_backup_restore),
            icon = Icons.Outlined.ImportExport,
            summary = stringResource(R.string.settings_backup_restore_summary),
            modifier = Modifier.testTag("settings_category_backup_restore"),
            onClick = onOpenBackupRestore,
        )
        SettingsDivider(afterLeadingIcon = true)
        SettingsNavigationRow(
            title = stringResource(R.string.settings_labs),
            icon = Icons.Outlined.Science,
            iconTint = colors.tertiary,
            summary = stringResource(R.string.settings_labs_summary),
            modifier = Modifier.testTag("settings_category_labs"),
            onClick = onOpenLabs,
        )
        SettingsDivider(afterLeadingIcon = true)
        SettingsNavigationRow(
            title = stringResource(R.string.settings_about),
            icon = Icons.Outlined.Info,
            iconTint = colors.secondary,
            summary = stringResource(R.string.settings_about_summary, appVersion(context)),
            modifier = Modifier.testTag("settings_category_about"),
            onClick = onOpenAbout,
        )
    }
}

internal fun Context.openLanguageSettings() {
    val intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Intent(Settings.ACTION_APP_LOCALE_SETTINGS, "package:$packageName".toUri())
        } else {
            Intent(Settings.ACTION_LOCALE_SETTINGS)
        }
    try {
        startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        startActivity(Intent(Settings.ACTION_SETTINGS))
    }
}
