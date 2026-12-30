package io.github.trevarj.motd.ui.settings.labs

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.trevarj.motd.R
import io.github.trevarj.motd.ai.AiTranslationTarget
import io.github.trevarj.motd.ai.translation.GoogleLanguagePackState
import io.github.trevarj.motd.ai.translation.GoogleTranslationSettings
import io.github.trevarj.motd.ai.translation.LanguagePackOperation
import io.github.trevarj.motd.ai.translation.TRANSLATION_PACK_LICENSE
import io.github.trevarj.motd.ai.translation.TRANSLATION_PACK_SOURCE
import io.github.trevarj.motd.ai.translation.TranslationDirection
import io.github.trevarj.motd.ai.translation.TranslationLoadState
import io.github.trevarj.motd.ai.translation.TranslationPack
import io.github.trevarj.motd.ai.translation.TranslationSampleLength
import io.github.trevarj.motd.ui.ai.AiTranslationTargetPicker
import io.github.trevarj.motd.ui.ai.deviceTarget
import io.github.trevarj.motd.ui.ai.deviceTranslationTarget
import io.github.trevarj.motd.ui.ai.displayName
import io.github.trevarj.motd.ui.ai.googleDownloadDetails
import io.github.trevarj.motd.ui.nav.SettingsTarget
import io.github.trevarj.motd.ui.settings.ChoiceOption
import io.github.trevarj.motd.ui.settings.PersistentStatusNotice
import io.github.trevarj.motd.ui.settings.SettingsDivider
import io.github.trevarj.motd.ui.settings.SettingsGroup
import io.github.trevarj.motd.ui.settings.SettingsNavigationRow
import io.github.trevarj.motd.ui.settings.SettingsScaffold
import io.github.trevarj.motd.ui.settings.SettingsValueRow
import io.github.trevarj.motd.ui.settings.SingleChoiceSheet
import io.github.trevarj.motd.ui.settings.SwitchRow
import io.github.trevarj.motd.ui.theme.SheetSystemBars
import io.github.trevarj.motd.ui.theme.readableOutlinedTextFieldColors
import io.github.trevarj.motd.ui.theme.readableTextButtonColors
import java.text.Collator
import java.util.Locale
import io.github.trevarj.motd.ui.components.EffectModalBottomSheet as ModalBottomSheet
import io.github.trevarj.motd.ui.components.EmojiOutlinedTextField as OutlinedTextField
import io.github.trevarj.motd.ui.components.EmojiText as Text

@Composable
internal fun TranslationSettingsScreen(
    onBack: () -> Unit,
    legacyReadTarget: AiTranslationTarget?,
    legacyWriteTarget: AiTranslationTarget?,
    onLegacyTarget: (AiTranslationTarget, Boolean) -> Unit,
    legacyStatus: AiLabsStatus?,
    onDismissLegacyStatus: () -> Unit,
    target: SettingsTarget?,
    viewModel: TranslationSettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    TranslationSettingsContent(
        state = state,
        packs = viewModel.packs,
        supported = viewModel.supported,
        onBack = onBack,
        onAction = viewModel::dispatch,
        target = target,
        legacyStatus = {
            legacyStatus?.let {
                PersistentStatusNotice(stringResource(it.message), error = it.error, onDismiss = onDismissLegacyStatus)
            }
        },
    ) {
        QwenTranslationDefaults(legacyReadTarget, legacyWriteTarget, onLegacyTarget)
    }
}

@Composable
internal fun TranslationSettingsContent(
    state: TranslationSettingsUiState,
    packs: List<TranslationPack>,
    supported: Boolean,
    onBack: () -> Unit,
    onAction: (TranslationSettingsAction) -> Unit,
    target: SettingsTarget? = null,
    legacyStatus: @Composable () -> Unit = {},
    legacyDefaults: @Composable () -> Unit = {},
) {
    var pickingProvider by rememberSaveable { mutableStateOf(false) }
    val google = state.settings.google
    var showBenchmarks by rememberSaveable { mutableStateOf(false) }
    var benchmarkDirection by rememberSaveable { mutableStateOf<String?>(null) }
    var picker by rememberSaveable { mutableStateOf<ScopePicker?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var reviewing by rememberSaveable { mutableStateOf(false) }
    var selectedKeys by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var removingKey by rememberSaveable { mutableStateOf<String?>(null) }
    val locale = LocalLocale.current.platformLocale
    val groups = if (adding) remember(packs, locale) { groupPacks(packs, locale) } else emptyList()
    val installed =
        remember(packs, state.settings.installed) {
            packs.map { it.direction }.filter { it in state.settings.installed }
        }

    if (showBenchmarks) {
        fun back() {
            onAction(TranslationSettingsAction.CancelBenchmark)
            showBenchmarks = false
        }
        BackHandler(onBack = ::back)
        TranslationBenchmarks(state, installed, benchmarkDirection, { benchmarkDirection = it }, ::back, onAction)
        return
    }

    fun review(pack: TranslationPack) {
        selectedKeys = listOf(pack.direction.id)
        reviewing = true
    }

    SettingsScaffold(
        title = stringResource(R.string.chat_translation_label),
        onBack = onBack,
        modifier = Modifier.testTag("screen_ai_translation"),
        status = {
            state.settingsError?.let {
                PersistentStatusNotice(stringResource(it), error = true, onDismiss = { onAction(TranslationSettingsAction.DismissError) })
            }
            legacyStatus()
        },
    ) {
        if (state.settings.loadState != TranslationLoadState.READY) {
            TranslationLoadStatus(state.settings.loadState, onAction)
            return@SettingsScaffold
        }
        if (google != null) {
            SettingsGroup {
                SettingsNavigationRow(
                    title = stringResource(R.string.ai_translation_provider),
                    summary = stringResource(if (google.selected) R.string.ai_translation_google else R.string.ai_translation_motd),
                    icon = Icons.Outlined.Translate,
                    modifier = Modifier.testTag("ai_translation_provider"),
                    requestedTarget = target?.name,
                    targetName = SettingsTarget.AI_TRANSLATION.name,
                    onClick = { pickingProvider = true },
                )
            }
            if (google.selected) GoogleTranslationDefaults(google, state.settings.showToolsAfterDictation, onAction)
            GoogleLanguagePackControls(google, requireNotNull(state.googlePacks), allowAdd = google.selected, onAction = onAction)
            if (google.selected) return@SettingsScaffold
        }
        SettingsGroup {
            SwitchRow(
                title = stringResource(R.string.chat_translation_label),
                subtitle = stringResource(R.string.ai_translation_settings_only_on_request),
                checked = state.settings.enabled,
                enabled = state.settings.enabled || supported && installed.isNotEmpty(),
                disabledExplanation =
                    stringResource(
                        if (supported) R.string.ai_translation_settings_install_first else R.string.ai_translation_settings_unsupported,
                    ),
                switchTag = "ai_translation_enabled",
                icon = Icons.Outlined.Translate,
                requestedTarget = if (google == null) target?.name else null,
                targetName = SettingsTarget.AI_TRANSLATION.name,
                onCheckedChange = { onAction(TranslationSettingsAction.SetEnabled(it)) },
            )
        }
        if (supported || installed.isNotEmpty()) {
            val visiblePacks =
                remember(packs, state.settings.installed, state.pending, state.removing, state.packErrors) {
                    packs.filter { pack ->
                        val direction = pack.direction
                        direction in state.settings.installed || direction in state.pending || direction in state.removing || direction in state.packErrors
                    }
                }
            SettingsGroup(title = stringResource(R.string.ai_translation_settings_languages)) {
                if (supported) {
                    TranslationNote(
                        stringResource(R.string.ai_translation_settings_pack_recommendation),
                        Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }
                if (visiblePacks.isEmpty()) {
                    SettingsValueRow(
                        title = stringResource(R.string.ai_translation_settings_no_languages),
                        value = stringResource(R.string.ai_translation_settings_install_first),
                        compactValue = false,
                    )
                    SettingsDivider()
                }
                visiblePacks.forEach { pack ->
                    key(pack.direction) {
                        TranslationPackRow(
                            pack = pack,
                            state = state,
                            onCancel = { onAction(TranslationSettingsAction.CancelInstall(pack.direction)) },
                            onRetry = { review(pack) },
                            onRemove = { removingKey = pack.direction.id },
                        )
                        SettingsDivider()
                    }
                }
                if (supported) {
                    SettingsNavigationRow(
                        title = stringResource(R.string.ai_translation_settings_add_languages),
                        icon = Icons.Outlined.Add,
                        enabled = state.pending.isEmpty(),
                        modifier = Modifier.testTag("ai_translation_add_languages"),
                        onClick = {
                            selectedKeys = emptyList()
                            adding = true
                        },
                    )
                }
            }
        }
        SettingsGroup(title = stringResource(R.string.ai_translation_settings_scopes)) {
            if (supported) {
                ScopePicker.entries.forEach { scope ->
                    val direction = state.settings.direction(scope.forDraft)
                    SettingsNavigationRow(
                        title = stringResource(scope.title),
                        summary = direction?.label(locale) ?: stringResource(R.string.ai_translation_settings_off),
                        enabled = installed.isNotEmpty(),
                        modifier = Modifier.testTag(scope.tag),
                        onClick = { picker = scope },
                    )
                    SettingsDivider()
                }
            }
            DictationToolsSwitch(state.settings.showToolsAfterDictation, onAction)
        }
        if (supported) {
            SettingsGroup {
                SettingsNavigationRow(
                    title = stringResource(R.string.ai_translation_settings_benchmarks),
                    summary =
                        stringResource(
                            if (installed.isEmpty()) R.string.ai_translation_settings_install_first else R.string.ai_translation_settings_benchmark_summary,
                        ),
                    enabled = installed.isNotEmpty(),
                    icon = Icons.Filled.Schedule,
                    modifier = Modifier.testTag("ai_translation_benchmarks"),
                    onClick = { showBenchmarks = true },
                )
            }
        }
        legacyDefaults()
    }

    if (pickingProvider && google != null) {
        SingleChoiceSheet(
            title = stringResource(R.string.ai_translation_provider),
            selected = google.selected,
            options =
                listOf(
                    ChoiceOption(true, stringResource(R.string.ai_translation_google), tag = "ai_translation_provider_google"),
                    ChoiceOption(false, stringResource(R.string.ai_translation_motd), tag = "ai_translation_provider_motd"),
                ),
            onSelect = { onAction(TranslationSettingsAction.SelectGoogle(it)) },
            onDismiss = { pickingProvider = false },
            tag = "ai_translation_provider_picker",
        )
    }
    picker?.let { scope ->
        SingleChoiceSheet(
            title = stringResource(scope.title),
            selected = state.settings.direction(scope.forDraft),
            options =
                buildList {
                    add(ChoiceOption(null, stringResource(R.string.ai_translation_settings_off), tag = "${scope.tag}_off"))
                    installed.forEach { add(ChoiceOption(it, it.label(locale), tag = "${scope.tag}_${it.id}")) }
                },
            onSelect = { onAction(TranslationSettingsAction.SetScope(it, scope.forDraft)) },
            onDismiss = { picker = null },
            tag = "${scope.tag}_picker",
        )
    }
    if (adding && !reviewing) {
        AddTranslationLanguages(
            groups = groups,
            installed = state.settings.installed,
            selectedKeys = selectedKeys,
            onToggle = { id, checked -> selectedKeys = if (checked) selectedKeys + id else selectedKeys - id },
            onReview = { reviewing = true },
            onDismiss = { adding = false },
        )
    }
    if (reviewing) {
        val selected = packs.filter { it.direction.id in selectedKeys && it.direction !in state.settings.installed }
        ReviewTranslationDownload(
            packs = selected,
            onConfirm = {
                reviewing = false
                adding = false
                selectedKeys = emptyList()
                onAction(TranslationSettingsAction.Install(selected.map { it.direction }))
            },
            onDismiss = { reviewing = false },
        )
    }
    removingKey?.let { id ->
        val direction = packs.firstOrNull { it.direction.id == id }?.direction
        if (direction != null) {
            TranslationConfirmation(
                title = stringResource(R.string.ai_translation_settings_remove_title),
                actionLabel = stringResource(R.string.manage_remove),
                actionTag = "ai_translation_confirm_remove",
                onConfirm = {
                    removingKey = null
                    onAction(TranslationSettingsAction.Remove(direction))
                },
                onDismiss = { removingKey = null },
            ) {
                Text(stringResource(R.string.ai_translation_settings_remove_summary, direction.label(locale)))
            }
        }
    }
}

private enum class ScopePicker(
    val forDraft: Boolean,
    @StringRes val title: Int,
    val tag: String,
) {
    INCOMING(false, R.string.ai_translation_settings_incoming, "ai_translation_incoming"),
    DRAFTS(true, R.string.ai_translation_settings_drafts, "ai_translation_drafts"),
}

@Composable
private fun DictationToolsSwitch(
    show: Boolean,
    onAction: (TranslationSettingsAction) -> Unit,
) {
    SwitchRow(
        title = stringResource(R.string.ai_translation_settings_show_tools),
        subtitle = stringResource(R.string.ai_translation_settings_show_tools_summary),
        checked = show,
        switchTag = "ai_translation_show_tools",
        onCheckedChange = { onAction(TranslationSettingsAction.SetShowTools(it)) },
    )
}

@Composable
internal fun TranslationLoadStatus(
    loadState: TranslationLoadState,
    onAction: (TranslationSettingsAction) -> Unit,
) {
    if (loadState == TranslationLoadState.FAILED) {
        PersistentStatusNotice(stringResource(R.string.ai_translation_settings_error_load), error = true)
        TranslationTextButton(R.string.chat_retry, "ai_translation_load_retry") { onAction(TranslationSettingsAction.RetryLoad) }
    } else {
        LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}

@Composable
private fun GoogleTranslationDefaults(
    settings: GoogleTranslationSettings,
    showTools: Boolean,
    onAction: (TranslationSettingsAction) -> Unit,
) {
    val locale = LocalLocale.current.platformLocale
    var picker by rememberSaveable { mutableStateOf<ScopePicker?>(null) }
    SettingsGroup(title = stringResource(R.string.ai_translation_settings_scopes)) {
        ScopePicker.entries.forEach { scope ->
            SettingsNavigationRow(
                title = stringResource(scope.title),
                value = settings.deviceTarget(scope.forDraft).displayName(locale),
                modifier = Modifier.testTag(scope.tag),
                onClick = { picker = scope },
            )
            SettingsDivider()
        }
        DictationToolsSwitch(showTools, onAction)
    }
    picker?.let { scope ->
        AiTranslationTargetPicker(
            selected = settings.deviceTarget(scope.forDraft),
            languages = settings.languages,
            onSelected = {
                picker = null
                onAction(TranslationSettingsAction.SetGoogleTarget(it.code, scope.forDraft))
            },
            onDismiss = { picker = null },
        )
    }
}

@Composable
internal fun GoogleLanguagePackControls(
    settings: GoogleTranslationSettings,
    packs: GoogleLanguagePackState,
    allowAdd: Boolean,
    onAction: (TranslationSettingsAction) -> Unit,
) {
    LaunchedEffect(Unit) { onAction(TranslationSettingsAction.CheckGooglePacks) }
    val installed = packs.installed
    val visible = remember(packs) { installed.orEmpty() + packs.operations.keys }
    if (!allowAdd && visible.isEmpty() && !packs.checkFailed) return
    val locale = LocalLocale.current.platformLocale
    var adding by rememberSaveable { mutableStateOf(false) }
    var review by rememberSaveable { mutableStateOf<String?>(null) }
    var remove by rememberSaveable { mutableStateOf<String?>(null) }
    SettingsGroup(title = stringResource(R.string.ai_translation_google), modifier = Modifier.testTag("ai_translation_google_packs")) {
        val available = remember(settings.languages, visible, allowAdd) { if (allowAdd) settings.languages - "en" - visible else emptySet() }
        val padding = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
        TranslationNote(stringResource(R.string.ai_translation_google_disclosure), padding)
        when {
            packs.checkFailed -> {
                PersistentStatusNotice(stringResource(R.string.ai_translation_pack_check_error), error = true)
                TranslationTextButton(R.string.chat_retry, "ai_translation_pack_check_retry") { onAction(TranslationSettingsAction.CheckGooglePacks) }
            }

            installed == null -> {
                LinearProgressIndicator(Modifier.fillMaxWidth().then(padding))
            }

            visible.isEmpty() -> {
                TranslationNote(stringResource(R.string.ai_translation_settings_no_languages), padding)
            }
        }
        visible.forEach { language ->
            key(language) {
                val tag = "ai_translation_google_pack_$language"
                Column(Modifier.testTag(tag).then(padding)) {
                    Text(languageName(language, locale), style = MaterialTheme.typography.titleSmall)
                    when (val operation = packs.operations[language]) {
                        LanguagePackOperation.DOWNLOADING, LanguagePackOperation.REMOVING -> {
                            TranslationNote(stringResource(if (operation == LanguagePackOperation.DOWNLOADING) R.string.ai_translation_pack_wait else R.string.ai_translation_settings_removing))
                            LinearProgressIndicator(Modifier.fillMaxWidth().testTag("${tag}_progress"))
                        }

                        LanguagePackOperation.DOWNLOAD_FAILED -> {
                            PersistentStatusNotice(stringResource(R.string.ai_translation_pack_error), error = true)
                            TranslationTextButton(R.string.chat_retry, "${tag}_retry") { review = language }
                        }

                        LanguagePackOperation.REMOVE_FAILED, null -> {
                            if (operation != null) PersistentStatusNotice(stringResource(R.string.ai_translation_pack_remove_error), error = true)
                            TranslationTextButton(R.string.manage_remove, "${tag}_remove") { remove = language }
                        }
                    }
                }
                SettingsDivider()
            }
        }
        if (installed != null && !packs.checkFailed && available.isNotEmpty()) {
            SettingsNavigationRow(
                title = stringResource(R.string.ai_translation_settings_add_languages),
                icon = Icons.Outlined.Add,
                modifier = Modifier.testTag("ai_translation_add_languages"),
                onClick = { adding = true },
            )
        }
        if (adding) {
            AiTranslationTargetPicker(
                selected = null,
                languages = available,
                onSelected = {
                    adding = false
                    review = it.code
                },
                onDismiss = { adding = false },
            )
        }
    }
    review?.let { language ->
        TranslationConfirmation(
            title = stringResource(R.string.ai_translation_settings_review_download),
            actionLabel = stringResource(R.string.ai_download),
            actionTag = "ai_translation_confirm_download",
            onConfirm = {
                review = null
                onAction(TranslationSettingsAction.ChangeGooglePack(language, remove = false))
            },
            onDismiss = { review = null },
        ) { Text(googleDownloadDetails(setOf(language))) }
    }
    remove?.let { language ->
        TranslationConfirmation(
            title = stringResource(R.string.manage_remove),
            actionLabel = stringResource(R.string.manage_remove),
            actionTag = "ai_translation_confirm_remove",
            onConfirm = {
                remove = null
                onAction(TranslationSettingsAction.ChangeGooglePack(language, remove = true))
            },
            onDismiss = { remove = null },
        ) { Text(stringResource(R.string.ai_translation_pack_remove, languageName(language, locale))) }
    }
}

@Composable
private fun TranslationPackRow(
    pack: TranslationPack,
    state: TranslationSettingsUiState,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onRemove: () -> Unit,
) {
    val direction = pack.direction
    val installed = direction in state.settings.installed
    val pending = direction in state.pending
    val removing = direction in state.removing
    val error = state.packErrors[direction]
    val progress = state.download?.takeIf { it.direction == direction }
    val status =
        when {
            removing -> {
                stringResource(R.string.ai_translation_settings_removing)
            }

            direction == state.installing && progress != null -> {
                stringResource(
                    R.string.ai_translation_settings_download_progress,
                    formatModelBytes(progress.bytesReceived),
                    formatModelBytes(progress.totalBytes),
                )
            }

            direction == state.installing -> {
                stringResource(R.string.ai_translation_settings_downloading)
            }

            pending -> {
                stringResource(R.string.ai_translation_settings_queued)
            }

            installed -> {
                stringResource(R.string.ai_translation_settings_installed, formatModelBytes(pack.sizeBytes))
            }

            else -> {
                null
            }
        }
    val tag = "ai_translation_pack_${direction.id}"
    Column(Modifier.testTag(tag).padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text(direction.label(LocalLocale.current.platformLocale), style = MaterialTheme.typography.titleSmall)
        status?.let { TranslationNote(it) }
        if (direction == state.installing) {
            val modifier = Modifier.fillMaxWidth().padding(top = 8.dp).testTag("${tag}_progress")
            if (progress != null && progress.totalBytes > 0) {
                LinearProgressIndicator(
                    progress = { (progress.bytesReceived.toDouble() / progress.totalBytes).toFloat().coerceIn(0f, 1f) },
                    modifier = modifier,
                )
            } else {
                LinearProgressIndicator(modifier = modifier)
            }
        }
        if (error != null) PersistentStatusNotice(stringResource(error), error = true, modifier = Modifier.padding(top = 8.dp))
        when {
            pending -> {
                TranslationTextButton(R.string.action_cancel, "${tag}_cancel", onClick = onCancel)
            }

            installed -> {
                TranslationTextButton(
                    R.string.manage_remove,
                    "${tag}_remove",
                    enabled = !removing && state.benchmarking != direction,
                    onClick = onRemove,
                )
            }

            error != null -> {
                TranslationTextButton(
                    R.string.ai_translation_settings_review_download,
                    "${tag}_retry",
                    enabled = state.pending.isEmpty(),
                    onClick = onRetry,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddTranslationLanguages(
    groups: List<List<TranslationPack>>,
    installed: Set<TranslationDirection>,
    selectedKeys: List<String>,
    onToggle: (String, Boolean) -> Unit,
    onReview: () -> Unit,
    onDismiss: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val locale = LocalLocale.current.platformLocale
    val filter = query.trim()
    val matching =
        remember(groups, locale, filter) {
            if (filter.isEmpty()) {
                groups
            } else {
                groups.filter { group ->
                    val (source, target) = group.first().direction
                    matchesLanguage(source, locale, filter) || matchesLanguage(target, locale, filter)
                }
            }
        }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        modifier = Modifier.testTag("ai_translation_language_picker"),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        SheetSystemBars()
        Column(Modifier.padding(horizontal = 16.dp)) {
            Text(stringResource(R.string.ai_translation_settings_add_languages), style = MaterialTheme.typography.headlineSmall)
            TranslationNote(stringResource(R.string.ai_translation_settings_choose_directions))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                colors = readableOutlinedTextFieldColors(),
                label = { Text(stringResource(R.string.ai_search_languages)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp).testTag("ai_translation_pack_search"),
            )
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(key(filter) { rememberScrollState() }).padding(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (matching.isEmpty()) TranslationNote(stringResource(R.string.ai_no_languages))
                matching.forEach { group ->
                    val languages = group.first().direction
                    SettingsGroup(title = stringResource(R.string.ai_translation_settings_language_pair, languageName(languages.source, locale), languageName(languages.target, locale))) {
                        group.forEachIndexed { index, pack ->
                            if (index > 0) SettingsDivider()
                            val id = pack.direction.id
                            val isInstalled = pack.direction in installed
                            val checked = isInstalled || id in selectedKeys
                            ListItem(
                                headlineContent = { Text(pack.direction.label(locale)) },
                                supportingContent = {
                                    Text(
                                        if (isInstalled) {
                                            stringResource(R.string.ai_translation_settings_installed, formatModelBytes(pack.sizeBytes))
                                        } else {
                                            formatModelBytes(pack.sizeBytes)
                                        },
                                    )
                                },
                                trailingContent = { Checkbox(checked, onCheckedChange = null, enabled = !isInstalled) },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                modifier =
                                    Modifier.testTag("ai_translation_choice_$id").toggleable(checked, enabled = !isInstalled, role = Role.Checkbox) {
                                        onToggle(id, it)
                                    },
                            )
                        }
                    }
                }
            }
            TranslationNote(stringResource(R.string.ai_translation_settings_review_details))
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.End) {
                TranslationTextButton(R.string.action_cancel, "ai_translation_cancel_choices", onClick = onDismiss)
                Button(onClick = onReview, enabled = selectedKeys.isNotEmpty(), modifier = Modifier.testTag("ai_translation_review_download")) {
                    Text(stringResource(R.string.ai_translation_settings_review_download))
                }
            }
        }
    }
}

@Composable
private fun ReviewTranslationDownload(
    packs: List<TranslationPack>,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val locale = LocalLocale.current.platformLocale
    TranslationConfirmation(
        title = stringResource(R.string.ai_translation_settings_review_download),
        actionLabel = stringResource(R.string.ai_download),
        actionTag = "ai_translation_confirm_download",
        enabled = packs.isNotEmpty(),
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    ) {
        packs.forEach { pack ->
            Text(stringResource(R.string.ai_translation_settings_download_pack, pack.direction.label(locale), formatModelBytes(pack.sizeBytes), pack.version))
        }
        Text(stringResource(R.string.ai_translation_settings_download_total, formatModelBytes(packs.sumOf { it.sizeBytes })))
        Text(stringResource(R.string.ai_translation_settings_download_source, TRANSLATION_PACK_SOURCE))
        Text(stringResource(R.string.ai_translation_settings_download_license, TRANSLATION_PACK_LICENSE))
        TranslationNote(stringResource(R.string.ai_translation_settings_download_disclosure))
    }
}

@Composable
private fun TranslationConfirmation(
    title: String,
    actionLabel: String,
    actionTag: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() } },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = enabled, colors = readableTextButtonColors(), modifier = Modifier.testTag(actionTag)) {
                Text(actionLabel)
            }
        },
        dismissButton = { TranslationTextButton(R.string.action_cancel, "${actionTag}_cancel", onClick = onDismiss) },
    )
}

@Composable
private fun TranslationBenchmarks(
    state: TranslationSettingsUiState,
    installed: List<TranslationDirection>,
    selectedKey: String?,
    onSelect: (String?) -> Unit,
    onBack: () -> Unit,
    onAction: (TranslationSettingsAction) -> Unit,
) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    val locale = LocalLocale.current.platformLocale
    val running = state.benchmarking
    val direction = running ?: installed.firstOrNull { it.id == selectedKey } ?: installed.firstOrNull()
    SettingsScaffold(
        title = stringResource(R.string.ai_translation_settings_benchmarks),
        onBack = onBack,
        modifier = Modifier.testTag("screen_ai_translation_benchmarks"),
    ) {
        TranslationNote(stringResource(R.string.ai_translation_settings_benchmark_disclosure))
        SettingsGroup(title = stringResource(R.string.chat_translation_label)) {
            SettingsNavigationRow(
                title = stringResource(R.string.ai_translation_settings_benchmark_direction),
                summary = direction?.label(locale) ?: stringResource(R.string.ai_translation_settings_install_first),
                enabled = running == null && installed.isNotEmpty(),
                modifier = Modifier.testTag("ai_translation_benchmark_direction"),
                onClick = { choosing = true },
            )
            SettingsDivider()
            SettingsValueRow(
                title = stringResource(R.string.ai_translation_settings_benchmark_lengths),
                value = stringResource(R.string.ai_translation_settings_benchmark_all_lengths),
                compactValue = false,
            )
        }
        val results = direction?.let { state.benchmarks[it] }.orEmpty()
        SettingsGroup(title = stringResource(R.string.ai_translation_settings_benchmark_results)) {
            when {
                running != null -> {
                    TranslationNote(stringResource(R.string.ai_translation_settings_benchmark_running), Modifier.padding(16.dp))
                    LinearProgressIndicator(Modifier.fillMaxWidth().testTag("ai_translation_benchmark_running"))
                }

                results.isEmpty() -> {
                    SettingsValueRow(
                        title = stringResource(R.string.ai_translation_settings_benchmark_no_results),
                        value = stringResource(R.string.ai_translation_settings_benchmark_run_summary),
                        compactValue = false,
                    )
                }

                else -> {
                    results.forEachIndexed { index, result ->
                        if (index > 0) SettingsDivider()
                        SettingsValueRow(
                            title =
                                stringResource(
                                    when (result.label) {
                                        TranslationSampleLength.SHORT -> R.string.ai_translation_settings_benchmark_short
                                        TranslationSampleLength.MEDIUM -> R.string.ai_translation_settings_benchmark_medium
                                        TranslationSampleLength.LONG -> R.string.ai_translation_settings_benchmark_long
                                    },
                                ),
                            summary = result.coldMs?.let { stringResource(R.string.ai_translation_settings_benchmark_cold, it) },
                            value = stringResource(R.string.ai_translation_settings_benchmark_warm, result.warmMedianMs, result.warmP95Ms),
                            compactValue = false,
                        )
                    }
                }
            }
        }
        if (direction != null && state.benchmarkError == direction) {
            PersistentStatusNotice(stringResource(R.string.ai_translation_settings_error_benchmark), error = true)
        }
        if (running != null) {
            TranslationTextButton(R.string.action_cancel, "ai_translation_cancel_benchmark") { onAction(TranslationSettingsAction.CancelBenchmark) }
        } else if (direction != null) {
            Button(
                onClick = { onAction(TranslationSettingsAction.Benchmark(direction)) },
                enabled = direction !in state.removing,
                modifier = Modifier.fillMaxWidth().testTag("ai_translation_run_benchmark"),
            ) { Text(stringResource(R.string.ai_translation_settings_benchmark_run)) }
        }
        TranslationNote(stringResource(R.string.ai_translation_settings_benchmark_method))
    }
    if (choosing) {
        SingleChoiceSheet(
            title = stringResource(R.string.ai_translation_settings_benchmark_direction),
            selected = direction,
            options = installed.map { ChoiceOption<TranslationDirection?>(it, it.label(locale), tag = "ai_translation_benchmark_${it.id}") },
            onSelect = { onSelect(it?.id) },
            onDismiss = { choosing = false },
            tag = "ai_translation_benchmark_picker",
        )
    }
}

@Composable
internal fun QwenTranslationDefaults(
    legacyReadTarget: AiTranslationTarget?,
    legacyWriteTarget: AiTranslationTarget?,
    onLegacyTarget: (AiTranslationTarget, Boolean) -> Unit,
) {
    var pickingForDraft by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val locale = LocalLocale.current.platformLocale
    val deviceTarget = deviceTranslationTarget()
    val readTarget = legacyReadTarget ?: deviceTarget
    val writeTarget = legacyWriteTarget ?: deviceTarget
    SettingsGroup(title = stringResource(R.string.ai_translation_settings_qwen), modifier = Modifier.testTag("ai_translation_qwen_defaults")) {
        TranslationNote(stringResource(R.string.ai_translation_settings_qwen_summary), Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        SettingsNavigationRow(
            title = stringResource(R.string.ai_read_in),
            summary = stringResource(R.string.ai_read_in_summary),
            value = readTarget.displayName(locale),
            modifier = Modifier.testTag("ai_read_translation_target"),
            onClick = { pickingForDraft = false },
        )
        SettingsDivider()
        SettingsNavigationRow(
            title = stringResource(R.string.ai_write_in),
            summary = stringResource(R.string.ai_write_in_summary),
            value = writeTarget.displayName(locale),
            modifier = Modifier.testTag("ai_write_translation_target"),
            onClick = { pickingForDraft = true },
        )
    }
    pickingForDraft?.let { forDraft ->
        AiTranslationTargetPicker(if (forDraft) writeTarget else readTarget, {
            onLegacyTarget(it, forDraft)
            pickingForDraft = null
        }, { pickingForDraft = null })
    }
}

@Composable
private fun TranslationTextButton(
    @StringRes label: Int,
    tag: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    TextButton(onClick = onClick, enabled = enabled, colors = readableTextButtonColors(), modifier = Modifier.testTag(tag)) {
        Text(stringResource(label))
    }
}

@Composable
private fun TranslationNote(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(text, modifier = modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun TranslationDirection.label(locale: Locale): String =
    stringResource(
        R.string.ai_translation_settings_direction,
        languageName(source, locale),
        languageName(target, locale),
    )

private fun languageName(
    tag: String,
    locale: Locale,
): String = Locale.forLanguageTag(tag).getDisplayName(locale).ifBlank { tag }

private fun matchesLanguage(
    tag: String,
    locale: Locale,
    filter: String,
): Boolean {
    val language = Locale.forLanguageTag(tag)
    return tag.equals(filter, ignoreCase = true) ||
        language.getDisplayName(locale).contains(filter, ignoreCase = true) ||
        language.getDisplayName(Locale.ENGLISH).contains(filter, ignoreCase = true) ||
        language.getDisplayName(language).contains(filter, ignoreCase = true)
}

private fun groupPacks(
    packs: List<TranslationPack>,
    locale: Locale,
): List<List<TranslationPack>> {
    val collator = Collator.getInstance(locale)
    val byLanguage = Comparator<String> { left, right -> collator.compare(languageName(left, locale), languageName(right, locale)) }
    val directionOrder = compareBy(byLanguage) { pack: TranslationPack -> pack.direction.source }
    return packs
        .groupBy { pack ->
            val (source, target) = pack.direction
            if (source < target) source to target else target to source
        }.values
        .map { it.sortedWith(directionOrder) }
        .sortedWith { left, right ->
            directionOrder.compare(left.first(), right.first()).takeIf { it != 0 }
                ?: byLanguage.compare(left.first().direction.target, right.first().direction.target)
        }
}
