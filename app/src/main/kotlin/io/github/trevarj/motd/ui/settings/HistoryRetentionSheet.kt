package io.github.trevarj.motd.ui.settings

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.R
import io.github.trevarj.motd.data.prefs.HistoryPolicy
import io.github.trevarj.motd.data.prefs.HistoryRetention
import io.github.trevarj.motd.data.prefs.MAX_CUSTOM_RETENTION_ROWS
import io.github.trevarj.motd.data.prefs.MIN_CUSTOM_RETENTION_ROWS
import io.github.trevarj.motd.data.prefs.QUERY_RETENTION_MULTIPLIER
import io.github.trevarj.motd.data.sync.HistoryMeasurement
import io.github.trevarj.motd.data.sync.HistoryProgress
import io.github.trevarj.motd.data.sync.RetentionEstimate
import io.github.trevarj.motd.ui.components.EffectModalBottomSheet
import io.github.trevarj.motd.ui.theme.SheetSystemBars
import io.github.trevarj.motd.ui.theme.readableTextButtonColors
import io.github.trevarj.motd.ui.theme.revealOnChange
import java.text.DecimalFormatSymbols
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToLong
import io.github.trevarj.motd.ui.components.EmojiOutlinedTextField as OutlinedTextField
import io.github.trevarj.motd.ui.components.EmojiText as Text

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HistoryRetentionSheet(
    saved: HistoryPolicy,
    failedDraft: HistoryPolicy?,
    measurement: HistoryMeasurement?,
    progress: HistoryProgress?,
    onRefresh: () -> Unit,
    onApply: (HistoryPolicy) -> Unit,
    onDismiss: () -> Unit,
) {
    val initial = failedDraft ?: saved
    val locale = LocalResources.current.configuration.locales[0] ?: Locale.ROOT
    val decimalSeparator = remember(locale) { DecimalFormatSymbols.getInstance(locale).decimalSeparator }
    val numberFormat =
        remember(locale) {
            NumberFormat.getNumberInstance(locale).apply {
                isGroupingUsed = false
                maximumFractionDigits = 6
            }
        }
    var pickerOpen by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf(initial.retention) }
    var rowInput by rememberSaveable { mutableStateOf(numberFormat.format(initial.customRows)) }
    var sizeInput by rememberSaveable { mutableStateOf<String?>(null) }
    val profile = measurement?.profile
    val editingSize = sizeInput != null
    val target = remember(sizeInput, decimalSeparator) { sizeInput?.let { parseMegabytes(it, decimalSeparator) } }
    val customRows =
        remember(rowInput, editingSize, target, profile) {
            if (editingSize) {
                target?.let { profile?.channelRowsFor((it * MEGABYTE).roundToLong()) }
            } else {
                rowInput.takeIf { it.all(Char::isDigit) }?.toIntOrNull()?.takeIf { it in MIN_CUSTOM_RETENTION_ROWS..MAX_CUSTOM_RETENTION_ROWS }
            }
        }
    val draft =
        when {
            selected != HistoryRetention.CUSTOM -> saved.copy(retention = selected)
            customRows != null -> HistoryPolicy(selected, customRows)
            else -> null
        }
    val estimate = remember(profile, draft) { if (draft?.channelRows == null) null else profile?.estimate(draft) }
    val enabled = progress == null
    EffectModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("settings_history_retention_sheet"),
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        SheetSystemBars()
        Column(Modifier.fillMaxWidth().imePadding()) {
            Column(
                modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SectionHeader(stringResource(R.string.settings_history_retention))
                Text(stringResource(R.string.history_limits_saved, historyRetentionValue(saved)), style = MaterialTheme.typography.titleSmall)
                Text(retentionLimits(saved), style = MaterialTheme.typography.bodySmall)
                SettingsDivider()
                val choice = Modifier.revealOnChange(selected.takeUnless { pickerOpen })
                SettingsNavigationRow(
                    icon = Icons.Outlined.Tune,
                    title = stringResource(R.string.history_limits_draft, stringResource(historyRetentionLabel(selected))),
                    modifier = choice.testTag("settings_history_retention_picker"),
                    enabled = enabled,
                    onClick = { pickerOpen = !pickerOpen },
                )
                if (pickerOpen) {
                    Column(choice.selectableGroup()) {
                        for (retention in HistoryRetention.entries) {
                            RadioRow(
                                label = stringResource(historyRetentionLabel(retention)),
                                subtitle = stringResource(historyRetentionDescription(retention)),
                                selected = selected == retention,
                                enabled = enabled,
                                onClick = {
                                    selected = retention
                                    pickerOpen = false
                                },
                                modifier = Modifier.testTag("settings_history_retention_${retention.name.lowercase()}"),
                            )
                        }
                    }
                }
                if (selected == HistoryRetention.CUSTOM) {
                    val invalidRows = !editingSize && customRows == null
                    OutlinedTextField(
                        value = if (editingSize) customRows?.let { numberFormat.format(it) }.orEmpty() else rowInput,
                        onValueChange = {
                            rowInput = it
                            sizeInput = null
                        },
                        label = { Text(stringResource(R.string.history_rows_label)) },
                        singleLine = true,
                        enabled = enabled,
                        isError = invalidRows,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = choice.fillMaxWidth().testTag("settings_retention_rows_field"),
                    )
                    if (invalidRows) {
                        Text(
                            stringResource(R.string.history_rows_error, formatSettingsCount(MIN_CUSTOM_RETENTION_ROWS), formatSettingsCount(MAX_CUSTOM_RETENTION_ROWS)),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    val invalidSize = editingSize && customRows == null && profile != null
                    OutlinedTextField(
                        value = sizeInput ?: estimate?.let { numberFormat.format(it.projectedBytes / MEGABYTE) }.orEmpty(),
                        onValueChange = { sizeInput = it },
                        label = { Text(stringResource(R.string.history_size_label)) },
                        singleLine = true,
                        enabled = enabled && profile?.canPlanSize == true,
                        isError = invalidSize,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = choice.fillMaxWidth().testTag("settings_retention_size_field"),
                    )
                    if (invalidSize) {
                        Text(
                            if (target == null || profile?.canPlanSize != true) {
                                stringResource(R.string.history_size_error)
                            } else {
                                stringResource(R.string.history_size_minimum, numberFormat.format(profile.minimumBytes / MEGABYTE), formatSettingsCount(MIN_CUSTOM_RETENTION_ROWS))
                            },
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.testTag("settings_retention_size_error"),
                        )
                    }
                    Text(stringResource(R.string.settings_retention_planner_note, QUERY_RETENTION_MULTIPLIER), style = MaterialTheme.typography.bodySmall)
                }
                draft?.let { Text(retentionLimits(it), modifier = choice.testTag("settings_retention_draft_limits")) }
                if (selected != HistoryRetention.OFF) {
                    val measured = Modifier.revealOnChange(selected.takeIf { measurement != null })
                    when {
                        measurement == null -> {
                            Text(stringResource(R.string.settings_retention_planner_analyzing), modifier = measured)
                        }

                        profile == null -> {
                            Text(stringResource(R.string.history_measure_failed))
                            RefreshMeasurement(onRefresh, tag = "settings_retention_refresh")
                        }

                        estimate != null -> {
                            Column(measured, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                RetentionPreview(estimate)
                            }
                        }
                    }
                    Text(stringResource(R.string.history_local_only), style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(R.string.history_protected), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (progress != null) Text(phaseLabel(progress.phase), modifier = Modifier.padding(horizontal = 16.dp))
            SettingsDivider()
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss, colors = readableTextButtonColors(), modifier = Modifier.weight(1f).testTag("settings_retention_cancel")) {
                    Text(stringResource(R.string.action_cancel))
                }
                TextButton(
                    colors = readableTextButtonColors(),
                    onClick = { draft?.let(onApply) },
                    enabled = enabled && draft != null && draft != saved && (selected == HistoryRetention.OFF || estimate != null),
                    modifier = Modifier.weight(1f).testTag("settings_retention_apply"),
                ) {
                    Text(stringResource(R.string.settings_history_apply))
                }
            }
        }
    }
}

@Composable
internal fun retentionLimits(policy: HistoryPolicy): String {
    val channel = policy.channelRows ?: return stringResource(R.string.settings_history_retention_off_desc)
    val dm = requireNotNull(policy.queryRows)
    return stringResource(R.string.history_limits_channel, formatSettingsCount(channel)) + "\n" +
        stringResource(R.string.history_limits_dm, formatSettingsCount(dm))
}

@Composable
internal fun RetentionPreview(
    estimate: RetentionEstimate,
    saved: Boolean = false,
) {
    Text(
        pluralStringResource(R.plurals.history_over_limits, estimate.overLimit.pluralCount(), formatSettingsCount(estimate.overLimit)),
        style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.testTag(if (saved) "settings_history_over_limit" else "settings_retention_over_limit"),
    )
    Text(
        stringResource(R.string.history_over_breakdown, formatSettingsCount(estimate.chatAndOther), formatSettingsCount(estimate.presence)),
        style = MaterialTheme.typography.bodySmall,
    )
    Text(
        stringResource(R.string.history_size_estimate, Formatter.formatFileSize(LocalContext.current, estimate.projectedBytes)),
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.testTag(if (saved) "settings_history_projected" else "settings_retention_projected"),
    )
}

private const val MEGABYTE = 1_000_000.0

internal fun parseMegabytes(
    text: String,
    decimalSeparator: Char = '.',
): Double? =
    buildString(text.length) {
        for (char in text) {
            append(if (char == decimalSeparator || char == ',' || char == '.') '.' else char.digitToIntOrNull()?.digitToChar() ?: return null)
        }
    }.toDoubleOrNull()?.takeIf { it >= 0 && it < Long.MAX_VALUE / MEGABYTE }
