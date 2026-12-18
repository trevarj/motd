package io.github.trevarj.motd.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DisplayMode
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.R
import io.github.trevarj.motd.ui.theme.MotdShapes
import io.github.trevarj.motd.ui.theme.readableTextButtonColors
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CalendarDayPicker(
    initial: LocalDate?,
    onDismiss: () -> Unit,
    onSelect: (LocalDate) -> Unit,
    onClear: (() -> Unit)? = null,
) {
    val state = rememberDatePickerState(initialSelectedDateMillis = (initial ?: LocalDate.now()).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
    DatePickerDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.semantics { testTagsAsResourceId = true },
        confirmButton = {
            TextButton(
                colors = readableTextButtonColors(),
                enabled = state.selectedDateMillis != null,
                onClick = { state.selectedDateMillis?.let { onSelect(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) } },
                modifier = Modifier.testTag("date_picker_confirm"),
            ) { Text(stringResource(R.string.action_ok)) }
        },
        dismissButton = {
            // DatePickerDialog puts the whole dismiss slot in one Box.
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (onClear != null) {
                    TextButton(onClick = onClear, colors = readableTextButtonColors(), modifier = Modifier.testTag("date_picker_clear")) { Text(stringResource(R.string.network_activity_clear)) }
                }
                TextButton(onClick = onDismiss, colors = readableTextButtonColors()) { Text(stringResource(R.string.action_cancel)) }
            }
        },
    ) {
        val shapes = MaterialTheme.shapes
        MaterialTheme(shapes = if (state.displayMode == DisplayMode.Input) shapes.copy(extraSmall = MotdShapes.composer) else shapes) {
            if (LocalConfiguration.current.locales[0].language == "en") {
                DatePicker(
                    state = state,
                    title = {
                        Text(
                            stringResource(R.string.picker_select_date),
                            modifier = Modifier.padding(start = 24.dp, end = 12.dp, top = 16.dp),
                            color = DatePickerDefaults.colors().titleContentColor,
                        )
                    },
                )
            } else {
                DatePicker(state = state)
            }
        }
    }
}
