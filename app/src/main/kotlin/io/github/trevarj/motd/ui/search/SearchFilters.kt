package io.github.trevarj.motd.ui.search

import android.icu.text.DateFormat
import android.icu.util.TimeZone
import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.R
import io.github.trevarj.motd.data.CalendarDays
import io.github.trevarj.motd.data.repo.LocalSearchFilters
import io.github.trevarj.motd.search.SearchContentKind
import io.github.trevarj.motd.ui.components.CalendarDayPicker
import io.github.trevarj.motd.ui.components.EffectDropdownMenu
import io.github.trevarj.motd.ui.components.EffectModalBottomSheet
import io.github.trevarj.motd.ui.components.EmojiOutlinedTextField
import io.github.trevarj.motd.ui.theme.MotdMotion
import io.github.trevarj.motd.ui.theme.SheetSystemBars
import io.github.trevarj.motd.ui.theme.readableTextButtonColors
import io.github.trevarj.motd.ui.theme.revealOnChange
import java.util.Date
import io.github.trevarj.motd.ui.components.EmojiText as Text
import io.github.trevarj.motd.ui.theme.UiIcon as Icon

internal val SearchContentKind.label: Int
    @StringRes get() =
        when (this) {
            SearchContentKind.IMAGES -> R.string.search_filter_images
            SearchContentKind.FILES -> R.string.gallery_files
            SearchContentKind.LINKS -> R.string.gallery_links
            SearchContentKind.VIDEO -> R.string.search_filter_video
            SearchContentKind.AUDIO -> R.string.search_filter_audio
            SearchContentKind.VOICE -> R.string.settings_chat_sounds_voice
        }

internal val SearchContentKind.icon: ImageVector
    get() =
        when (this) {
            SearchContentKind.IMAGES -> Icons.Outlined.Image
            SearchContentKind.FILES -> Icons.Outlined.Description
            SearchContentKind.LINKS -> Icons.Outlined.Link
            SearchContentKind.VIDEO -> Icons.Filled.PlayCircle
            SearchContentKind.AUDIO -> Icons.Outlined.MusicNote
            SearchContentKind.VOICE -> Icons.Outlined.Mic
        }

private val SearchScope.label: Int
    @StringRes get() =
        when (this) {
            SearchScope.ALL -> R.string.search_chip_all
            SearchScope.CURRENT -> R.string.search_chip_current
            SearchScope.SERVER -> R.string.search_chip_server
        }

@Composable
internal fun SearchFilterRail(
    state: SearchUiState,
    parsed: ParsedQuery,
    onScopeChange: (SearchScope) -> Unit,
    onOpen: () -> Unit,
    onApply: (String, CalendarDays, SearchContentKind?) -> Unit,
) {
    var sheet by rememberSaveable { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val kind = state.contentKind
    val filters = parsed.filters
    var count = 0
    if (filters.room != null) count++
    if (filters.network != null) count++
    if (filters.senders.isNotEmpty()) count++
    if (!state.dates.isEmpty) count++
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (state.hasBufferScope) {
            var menu by remember { mutableStateOf(false) }
            Box {
                FilterChip(
                    selected = true,
                    onClick = { menu = true },
                    label = { Text(stringResource(state.scope.label), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    trailingIcon = {
                        val angle by animateFloatAsState(if (menu) 180f else 0f, MotdMotion.microFadeIn, label = "search scope")
                        Icon(Icons.Filled.ExpandMore, null, Modifier.size(18.dp).graphicsLayer { rotationZ = angle })
                    },
                    modifier = Modifier.widthIn(max = 144.dp).testTag("search_scope"),
                )
                EffectDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    for (scope in SearchScope.entries) {
                        if (scope == SearchScope.SERVER && !state.serverSearchAvailable) continue
                        val enabled = scope != SearchScope.SERVER || kind == null
                        DropdownMenuItem(
                            text = { Text(stringResource(scope.label)) },
                            enabled = enabled,
                            onClick = {
                                menu = false
                                onScopeChange(scope)
                            },
                            trailingIcon = if (scope == state.scope) ({ Icon(Icons.Filled.Check, null) }) else null,
                            modifier = Modifier.testTag("search_scope_${scope.name.lowercase()}"),
                        )
                        if (!enabled) {
                            Text(stringResource(R.string.search_filter_device), Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
        // The selected chip starts at the leading edge on its very first frame. Keep the
        // choices parked separately so clearing it returns to the same part of the rail.
        val choices = key(state.scope) { rememberScrollState() }
        val scroll = if (kind == null) choices else key(kind) { rememberScrollState() }
        Row(
            Modifier
                .weight(1f)
                .revealOnChange(kind)
                .horizontalScroll(scroll)
                .padding(end = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (kind != null) {
                val name = stringResource(kind.label)
                FilterChip(
                    selected = true,
                    onClick = { onApply(state.rawQuery, state.dates, null) },
                    leadingIcon = { Icon(Icons.Filled.Check, null, Modifier.size(18.dp)) },
                    label = { Text(name) },
                    trailingIcon = { Icon(Icons.Filled.Close, stringResource(R.string.search_filter_remove, name), Modifier.size(18.dp)) },
                    modifier = Modifier.testTag("search_kind_clear"),
                )
            }
            FilterChip(
                selected = count > 0,
                onClick = {
                    onOpen()
                    keyboard?.hide()
                    sheet = true
                },
                leadingIcon = { Icon(if (count > 0) Icons.Outlined.Tune else Icons.Filled.Add, null, Modifier.size(18.dp)) },
                label = { Text(stringResource(R.string.search_filter)) },
                trailingIcon = if (count > 0) ({ Badge(containerColor = MaterialTheme.colorScheme.primary) { Text(count.toString()) } }) else null,
                modifier = Modifier.testTag("search_filter"),
            )
            if (kind == null && state.scope != SearchScope.SERVER) {
                for (choice in SearchContentKind.entries) {
                    FilterChip(
                        selected = false,
                        onClick = { onApply(state.rawQuery, state.dates, choice) },
                        label = { Text(stringResource(choice.label)) },
                        modifier = Modifier.testTag("search_quick_${choice.name.lowercase()}"),
                    )
                }
            }
        }
    }
    if (sheet) {
        SearchFilterSheet(state, parsed, onClose = { sheet = false }) { query, dates, content ->
            sheet = false
            onApply(query, dates, content)
        }
    }
}

private val senderSeparators = Regex("[,\\s\\p{Z}]+")
private val sheetKinds =
    listOf(
        SearchContentKind.IMAGES,
        SearchContentKind.VIDEO,
        SearchContentKind.AUDIO,
        SearchContentKind.VOICE,
        SearchContentKind.FILES,
        SearchContentKind.LINKS,
    )

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchFilterSheet(
    state: SearchUiState,
    parsed: ParsedQuery,
    onClose: () -> Unit,
    onApply: (String, CalendarDays, SearchContentKind?) -> Unit,
) {
    val filters = parsed.filters
    var kind by rememberSaveable { mutableStateOf(state.contentKind) }
    val originalSenders = remember(filters.senders) { filters.senders.joinToString(" ") }
    var senders by rememberSaveable { mutableStateOf(originalSenders) }
    var network by rememberSaveable { mutableStateOf(filters.network.orEmpty()) }
    var room by rememberSaveable { mutableStateOf(filters.room.orEmpty()) }
    var from by rememberSaveable { mutableStateOf(state.dates.from) }
    var through by rememberSaveable { mutableStateOf(state.dates.through) }
    val dates = CalendarDays(from, through)
    val local = state.scope != SearchScope.SERVER
    EffectModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        modifier = Modifier.testTag("search_filter_sheet"),
    ) {
        SheetSystemBars()
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.search_filter_title),
                    modifier = Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                )
                TextButton(
                    onClick = {
                        kind = null
                        senders = ""
                        network = ""
                        room = ""
                        from = null
                        through = null
                    },
                    colors = readableTextButtonColors(),
                    modifier = Modifier.testTag("search_filter_reset"),
                ) { Text(stringResource(R.string.action_reset)) }
            }
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (local) {
                    ContentChoices(kind) { kind = it }
                } else {
                    Text(stringResource(R.string.search_filter_device), style = MaterialTheme.typography.bodySmall)
                }
                EmojiOutlinedTextField(
                    value = senders,
                    onValueChange = { senders = it },
                    isError = '"' in senders,
                    supportingText = if ('"' in senders) ({ Text(stringResource(R.string.search_filter_help_examples)) }) else null,
                    label = { Text(stringResource(R.string.search_filter_sender)) },
                    leadingIcon = { Icon(Icons.Outlined.Person, null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("search_filter_sender"),
                )
                EmojiOutlinedTextField(
                    value = network,
                    onValueChange = { network = it },
                    label = { Text(stringResource(R.string.new_sheet_network)) },
                    leadingIcon = { Icon(Icons.Outlined.Lan, null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("search_filter_network"),
                )
                EmojiOutlinedTextField(
                    value = room,
                    onValueChange = { room = it },
                    label = { Text(stringResource(R.string.settings_chat)) },
                    leadingIcon = { Icon(Icons.Outlined.ChatBubbleOutline, null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("search_filter_chat"),
                )
                SearchDateFields(dates) { fromDate, value -> if (fromDate) from = value else through = value }
            }
            Button(
                enabled = !dates.reversed && '"' !in senders,
                onClick = {
                    val updated =
                        LocalSearchFilters(
                            room = room.takeIf(String::isNotBlank),
                            network = network.takeIf(String::isNotBlank),
                            senders = if (senders == originalSenders) filters.senders else senders.split(senderSeparators).filter(String::isNotBlank).distinct(),
                        )
                    onApply(parsed.withQualifiers(state.rawQuery, updated), dates, kind)
                },
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp).testTag("search_filter_apply"),
            ) { Text(stringResource(R.string.search_filter_apply)) }
        }
    }
}

@Composable
private fun ContentChoices(
    current: SearchContentKind?,
    onSelect: (SearchContentKind?) -> Unit,
) {
    Text(stringResource(R.string.search_filter_content), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = maxWidth / LocalDensity.current.fontScale
        val columns =
            if (width >= 330.dp) {
                3
            } else if (width >= 224.dp) {
                2
            } else {
                1
            }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), maxItemsInEachRow = columns) {
            for (choice in sheetKinds) {
                val selected = current == choice
                FilterChip(
                    selected = selected,
                    onClick = { onSelect(choice.takeUnless { selected }) },
                    leadingIcon = { Icon(if (selected) Icons.Filled.Check else choice.icon, null, Modifier.size(18.dp).revealOnChange(selected)) },
                    label = { Text(stringResource(choice.label)) },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("search_kind_${choice.name.lowercase()}"),
                )
            }
        }
    }
}

@Composable
private fun SearchDateFields(
    dates: CalendarDays,
    onChange: (Boolean, java.time.LocalDate?) -> Unit,
) {
    var pickingFrom by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val locale = LocalConfiguration.current.locales[0]
    val formatter = remember(locale) { DateFormat.getDateInstance(DateFormat.SHORT, locale).apply { timeZone = TimeZone.getTimeZone("UTC") } }
    val keyboard = LocalSoftwareKeyboardController.current
    Text(stringResource(R.string.search_filter_date), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (from in listOf(true, false)) {
            val date = if (from) dates.from else dates.through
            val label = stringResource(if (from) R.string.search_from_date else R.string.search_through_date)
            FilterChip(
                selected = date != null,
                label = {
                    if (date == null) {
                        Text(label)
                    } else {
                        val display = remember(date, formatter) { formatter.format(Date(date.toEpochDay() * 86_400_000L)) }
                        Text(stringResource(R.string.search_date_value, label, display))
                    }
                },
                onClick = {
                    keyboard?.hide()
                    pickingFrom = from
                },
                modifier = Modifier.testTag(if (from) "search_from_date" else "search_through_date").revealOnChange(date),
            )
        }
    }
    if (dates.reversed) Text(stringResource(R.string.search_reversed_dates), color = MaterialTheme.colorScheme.error)
    pickingFrom?.let { from ->
        val date = if (from) dates.from else dates.through

        fun change(value: java.time.LocalDate?) {
            onChange(from, value)
            pickingFrom = null
        }
        CalendarDayPicker(date, onDismiss = { pickingFrom = null }, onSelect = ::change, onClear = if (date != null) ({ change(null) }) else null)
    }
}
