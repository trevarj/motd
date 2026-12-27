package io.github.trevarj.motd.ui.settings

import android.text.format.Formatter
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.trevarj.motd.R
import io.github.trevarj.motd.data.prefs.AUTO_COMPACT_MB_CHOICES
import io.github.trevarj.motd.data.prefs.HistoryPolicy
import io.github.trevarj.motd.data.prefs.HistoryRetention
import io.github.trevarj.motd.data.prefs.HistorySyncMode
import io.github.trevarj.motd.data.prefs.Settings
import io.github.trevarj.motd.data.prefs.historyPolicy
import io.github.trevarj.motd.data.sync.HistoryAction
import io.github.trevarj.motd.data.sync.HistoryMaintenance
import io.github.trevarj.motd.data.sync.HistoryMeasurement
import io.github.trevarj.motd.data.sync.HistoryPhase
import io.github.trevarj.motd.data.sync.HistoryProgress
import io.github.trevarj.motd.data.sync.HistoryResult
import io.github.trevarj.motd.ui.components.HistorySyncModeSheet
import io.github.trevarj.motd.ui.components.historySyncModeLabel
import io.github.trevarj.motd.ui.nav.SettingsTarget
import io.github.trevarj.motd.ui.theme.LocalLottieMotionEnabled
import io.github.trevarj.motd.ui.theme.MotdTheme
import io.github.trevarj.motd.ui.theme.readableTextButtonColors
import io.github.trevarj.motd.ui.theme.revealOnChange
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Locale
import io.github.trevarj.motd.ui.components.EmojiText as Text

@Composable
fun HistorySettingsScreen(
    onBack: () -> Unit = {},
    target: SettingsTarget? = null,
    viewModel: HistorySettingsViewModel = hiltViewModel(),
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val measurement by viewModel.measurement.collectAsStateWithLifecycle()
    val maintenance by viewModel.maintenance.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val resources = LocalResources.current
    LaunchedEffect(viewModel, resources) {
        viewModel.saveErrors.collect { snackbarHostState.showSnackbar(resources.getString(it)) }
    }
    HistorySettingsContent(
        settings = settings,
        measurement = measurement,
        maintenance = maintenance,
        onBack = onBack,
        onApply = viewModel::applyLimits,
        onHistorySyncMode = viewModel::setHistorySyncMode,
        onAutoCompactMb = viewModel::setAutoCompactMb,
        onCompactDatabase = viewModel::compactDatabase,
        onRetry = viewModel::retry,
        onDismissResult = viewModel::dismiss,
        onRefresh = viewModel::refresh,
        target = target,
        snackbarHostState = snackbarHostState,
    )
}

@Composable
internal fun HistorySettingsContent(
    settings: Settings?,
    measurement: HistoryMeasurement?,
    maintenance: HistoryMaintenance,
    onBack: () -> Unit,
    onApply: (HistoryPolicy) -> Boolean,
    onHistorySyncMode: (HistorySyncMode) -> Unit,
    onAutoCompactMb: (Int) -> Unit,
    onCompactDatabase: () -> Boolean,
    onRetry: (HistoryResult) -> Boolean,
    onDismissResult: (HistoryResult) -> Unit,
    onRefresh: () -> Unit,
    target: SettingsTarget? = null,
    snackbarHostState: SnackbarHostState? = null,
) {
    var retentionSheetOpen by rememberSaveable { mutableStateOf(false) }
    var historySyncSheetOpen by rememberSaveable { mutableStateOf(false) }
    var autoCompactSheetOpen by rememberSaveable { mutableStateOf(false) }
    val progress = maintenance.progress
    val running = progress != null
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()

    fun showStatus() {
        scope.launch { scroll.scrollTo(0) }
    }

    SettingsScaffold(
        title = stringResource(R.string.settings_history),
        onBack = onBack,
        snackbarHostState = snackbarHostState,
        scrollState = scroll,
    ) {
        // Replace the live region and any retry actions immediately, not at the end of
        // an exit animation. A row-count update within a phase isn't a new status.
        val action = progress?.action ?: maintenance.result?.action
        val status = if (action == HistoryAction.AUTOMATIC) Modifier else Modifier.revealOnChange(progress?.phase ?: action)
        if (progress != null) {
            HistoryRunning(progress, status)
        } else {
            maintenance.result?.let { result ->
                HistoryOutcome(
                    result = result,
                    modifier = status,
                    onRetry = {
                        if (result.failure == HistoryPhase.SAVING) {
                            retentionSheetOpen = true
                        } else if (onRetry(result)) {
                            showStatus()
                        }
                    },
                    onDismiss = { onDismissResult(result) },
                )
            }
        }
        HistoryOverview(measurement, running, onRefresh)
        if (settings == null) return@SettingsScaffold
        val saved = settings.historyPolicy
        SettingsGroup(title = stringResource(R.string.settings_local_history_section)) {
            SettingsTarget(target?.name, SettingsTarget.HISTORY_RETENTION.name) { targetModifier ->
                Box(targetModifier) {
                    SettingsNavigationRow(
                        icon = Icons.Outlined.History,
                        title = stringResource(R.string.settings_history_retention),
                        value = historyRetentionValue(settings),
                        summary = if (progress?.action == HistoryAction.APPLY) phaseLabel(progress.phase) else retentionLimits(saved),
                        enabled = !running,
                        modifier = Modifier.testTag("settings_history_retention"),
                        onClick = { retentionSheetOpen = true },
                    )
                }
            }
            if (saved.retention != HistoryRetention.OFF && !running) {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    measurement?.profile?.let { profile ->
                        RetentionPreview(remember(profile, saved) { profile.estimate(saved) }, saved = true)
                    }
                    Text(stringResource(R.string.history_local_only), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        SettingsGroup(title = stringResource(R.string.settings_history_maintenance_section)) {
            SettingsTarget(target?.name, SettingsTarget.AUTO_COMPACT.name) { targetModifier ->
                Box(targetModifier) {
                    SettingsNavigationRow(
                        icon = Icons.Outlined.Tune,
                        title = stringResource(R.string.settings_auto_compact),
                        value = autoCompactLabel(settings.autoCompactMb),
                        summary = stringResource(R.string.settings_auto_compact_desc),
                        modifier = Modifier.testTag("settings_auto_compact").revealOnChange(settings.autoCompactMb),
                        enabled = !running,
                        onClick = { autoCompactSheetOpen = true },
                    )
                }
            }
            SettingsDivider()
            SettingsTarget(target?.name, SettingsTarget.COMPACT_DATABASE.name) { targetModifier ->
                Box(targetModifier) {
                    SettingsActionRow(
                        title = progress?.let { phaseLabel(it.phase) } ?: stringResource(R.string.settings_compact_database),
                        summary = stringResource(R.string.history_compact_explanation),
                        modifier = Modifier.testTag("settings_compact_database"),
                        enabled = !running,
                        onClick = { if (onCompactDatabase()) showStatus() },
                    )
                }
            }
        }
        SettingsGroup {
            SettingsTarget(
                if (target == SettingsTarget.HISTORY) SettingsTarget.HISTORY_SYNC_MODE.name else target?.name,
                SettingsTarget.HISTORY_SYNC_MODE.name,
            ) { targetModifier ->
                Box(targetModifier) {
                    SettingsNavigationRow(
                        icon = Icons.Outlined.Sync,
                        title = stringResource(R.string.settings_history_sync_mode),
                        value = stringResource(historySyncModeLabel(settings.historySyncMode)),
                        summary = stringResource(R.string.settings_history_sync_disclosure),
                        modifier = Modifier.testTag("settings_history_sync_mode").revealOnChange(settings.historySyncMode),
                        onClick = { historySyncSheetOpen = true },
                    )
                }
            }
        }
    }
    if (settings == null) return
    if (historySyncSheetOpen) {
        HistorySyncModeSheet(
            selected = settings.historySyncMode,
            global = settings.historySyncMode,
            includeInherit = false,
            onSelect = { mode -> mode?.let(onHistorySyncMode) },
            onDismiss = { historySyncSheetOpen = false },
            tag = "settings_history_sync_sheet",
        )
    }
    if (autoCompactSheetOpen && !running) {
        SingleChoiceSheet(
            title = stringResource(R.string.settings_auto_compact),
            selected = settings.autoCompactMb,
            options = AUTO_COMPACT_MB_CHOICES.map { mb -> ChoiceOption(mb, autoCompactLabel(mb), tag = "settings_auto_compact_$mb") },
            onSelect = onAutoCompactMb,
            onDismiss = { autoCompactSheetOpen = false },
            tag = "settings_auto_compact_sheet",
        )
    }
    if (retentionSheetOpen) {
        HistoryRetentionSheet(
            saved = settings.historyPolicy,
            failedDraft = maintenance.failedDraft,
            measurement = measurement,
            progress = progress,
            onRefresh = onRefresh,
            onApply = { policy ->
                if (onApply(policy)) {
                    retentionSheetOpen = false
                    showStatus()
                }
            },
            onDismiss = {
                retentionSheetOpen = false
                maintenance.result?.takeIf { it.failure == HistoryPhase.SAVING }?.let(onDismissResult)
            },
        )
    }
}

@Composable
private fun HistoryOverview(
    measurement: HistoryMeasurement?,
    running: Boolean,
    onRefresh: () -> Unit,
) {
    val context = LocalContext.current
    SettingsGroup(title = stringResource(R.string.history_on_device)) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp).revealOnChange(measurement != null),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (running && measurement != null) Text(stringResource(R.string.history_before_cleanup), style = MaterialTheme.typography.labelMedium)
            val loading = stringResource(R.string.settings_retention_planner_analyzing)
            HistoryStorageMetric(
                label = stringResource(R.string.history_database_log),
                value =
                    when {
                        measurement == null -> loading
                        measurement.bytes == null -> stringResource(R.string.history_size_unavailable)
                        else -> Formatter.formatFileSize(context, measurement.bytes)
                    },
                modifier = Modifier.testTag("settings_history_db_size"),
            )
            HistoryStorageMetric(
                label = stringResource(R.string.settings_history_messages),
                value =
                    when {
                        measurement == null -> loading
                        measurement.profile == null -> stringResource(R.string.history_measure_failed)
                        else -> formatSettingsCount(measurement.profile.totalRows)
                    },
                modifier = Modifier.testTag("settings_history_messages"),
            )
            if (!running && measurement != null && (measurement.profile == null || measurement.bytes == null)) {
                RefreshMeasurement(onRefresh)
            }
        }
    }
}

@Composable
internal fun RefreshMeasurement(
    onRefresh: () -> Unit,
    tag: String = "settings_history_refresh",
) {
    TextButton(onClick = onRefresh, colors = readableTextButtonColors(), modifier = Modifier.testTag(tag)) {
        Text(stringResource(R.string.action_refresh))
    }
}

@Composable
private fun HistoryStorageMetric(
    label: String,
    value: String,
    modifier: Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f).alignByBaseline(),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f).alignByBaseline(),
        )
    }
}

@Composable
internal fun phaseLabel(phase: HistoryPhase): String =
    stringResource(
        when (phase) {
            HistoryPhase.SAVING -> R.string.history_saving
            HistoryPhase.PRUNING -> R.string.history_pruning
            HistoryPhase.REWRITING -> R.string.settings_compact_database_running
            HistoryPhase.CHECKPOINTING -> R.string.history_finishing
        },
    )

@Composable
private fun HistoryRunning(
    progress: HistoryProgress,
    modifier: Modifier,
) {
    val motion = LocalLottieMotionEnabled.current
    SettingsGroup(modifier = modifier.testTag("settings_history_running")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                phaseLabel(progress.phase),
                style = MaterialTheme.typography.titleSmall,
                modifier =
                    Modifier.semantics {
                        liveRegion = LiveRegionMode.Polite
                        if (!motion) progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
                    },
            )
            if (motion) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (progress.removed > 0) {
                Text(pluralStringResource(R.plurals.history_removed_so_far, progress.removed.pluralCount(), formatSettingsCount(progress.removed)))
            }
            if (progress.phase == HistoryPhase.REWRITING || progress.phase == HistoryPhase.CHECKPOINTING) {
                Text(stringResource(R.string.history_lock_notice), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun HistoryOutcome(
    result: HistoryResult,
    modifier: Modifier,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val failure = result.failure
    val headline =
        when (failure) {
            HistoryPhase.SAVING -> {
                R.string.history_save_failed
            }

            HistoryPhase.PRUNING -> {
                R.string.history_cleanup_failed
            }

            HistoryPhase.REWRITING -> {
                R.string.history_rewrite_failed
            }

            HistoryPhase.CHECKPOINTING -> {
                R.string.history_checkpoint_failed
            }

            null -> {
                when {
                    result.rewritten -> R.string.history_compacted
                    result.action == HistoryAction.APPLY -> R.string.history_saved
                    else -> R.string.history_cleaned
                }
            }
        }
    SettingsGroup(modifier = modifier.testTag("settings_history_result")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                stringResource(headline),
                style = MaterialTheme.typography.titleSmall,
                color = if (failure == null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            if (failure != HistoryPhase.SAVING) {
                if (result.action == HistoryAction.APPLY && headline != R.string.history_saved) Text(stringResource(R.string.history_saved))
                Text(
                    if (result.removed == 0L) {
                        stringResource(R.string.history_nothing_removed)
                    } else {
                        pluralStringResource(R.plurals.history_removed, result.removed.pluralCount(), formatSettingsCount(result.removed))
                    },
                )
                if (result.rewritten || result.removed > 0L) {
                    val before = result.beforeBytes
                    val after = result.afterBytes
                    if (before != null && after != null) {
                        Text(stringResource(R.string.history_size_change, Formatter.formatFileSize(context, before), Formatter.formatFileSize(context, after)))
                        if (after >= before) Text(stringResource(R.string.history_no_reduction))
                    } else {
                        Text(stringResource(R.string.history_change_unknown))
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                if (failure != null) {
                    val retry =
                        when (failure) {
                            HistoryPhase.SAVING -> R.string.history_review_limits
                            HistoryPhase.PRUNING -> R.string.history_retry_cleanup
                            HistoryPhase.REWRITING -> R.string.history_retry_compaction
                            HistoryPhase.CHECKPOINTING -> R.string.history_retry_checkpoint
                        }
                    TextButton(onClick = onRetry, colors = readableTextButtonColors(), modifier = Modifier.weight(1f).testTag("settings_history_retry")) {
                        Text(stringResource(retry))
                    }
                }
                TextButton(onClick = onDismiss, colors = readableTextButtonColors(), modifier = Modifier.testTag("settings_history_dismiss")) {
                    Text(stringResource(R.string.action_dismiss))
                }
            }
        }
    }
}

internal fun Long.pluralCount(): Int = coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

@Composable
internal fun formatSettingsCount(count: Number): String {
    val locale = LocalResources.current.configuration.locales[0] ?: Locale.ROOT
    return remember(count, locale) { NumberFormat.getIntegerInstance(locale).format(count) }
}

@Composable
private fun autoCompactLabel(mb: Int): String = if (mb == 0) stringResource(R.string.settings_auto_compact_off) else stringResource(R.string.settings_auto_compact_threshold, mb)

@Composable
internal fun historyRetentionValue(settings: Settings): String = historyRetentionValue(settings.historyPolicy)

@Composable
internal fun historyRetentionValue(policy: HistoryPolicy): String =
    if (policy.retention == HistoryRetention.CUSTOM) {
        stringResource(R.string.settings_history_retention_custom_value, formatSettingsCount(policy.customRows))
    } else {
        stringResource(historyRetentionLabel(policy.retention))
    }

@StringRes
internal fun historyRetentionLabel(retention: HistoryRetention): Int =
    when (retention) {
        HistoryRetention.OFF -> R.string.settings_history_retention_off
        HistoryRetention.COMPACT -> R.string.settings_history_retention_compact
        HistoryRetention.BALANCED -> R.string.settings_history_retention_balanced
        HistoryRetention.GENEROUS -> R.string.settings_history_retention_generous
        HistoryRetention.CUSTOM -> R.string.settings_history_retention_custom
    }

@StringRes
internal fun historyRetentionDescription(retention: HistoryRetention): Int =
    when (retention) {
        HistoryRetention.OFF -> R.string.settings_history_retention_off_desc
        HistoryRetention.COMPACT -> R.string.settings_history_retention_compact_desc
        HistoryRetention.BALANCED -> R.string.settings_history_retention_balanced_desc
        HistoryRetention.GENEROUS -> R.string.settings_history_retention_generous_desc
        HistoryRetention.CUSTOM -> R.string.settings_history_retention_custom_desc
    }

@Preview
@Composable
private fun HistorySettingsPreview() {
    MotdTheme {
        HistorySettingsContent(
            settings = Settings(),
            measurement = null,
            maintenance = HistoryMaintenance(),
            onBack = {},
            onApply = { false },
            onHistorySyncMode = {},
            onAutoCompactMb = {},
            onCompactDatabase = { false },
            onRetry = { false },
            onDismissResult = {},
            onRefresh = {},
        )
    }
}
