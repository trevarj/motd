package io.github.trevarj.motd.ui.ai

import android.content.ClipData
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.BusinessCenter
import androidx.compose.material.icons.outlined.SentimentSatisfiedAlt
import androidx.compose.material.icons.outlined.Spellcheck
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.core.app.LocaleManagerCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import io.github.trevarj.motd.R
import io.github.trevarj.motd.ai.AiCustomStyle
import io.github.trevarj.motd.ai.AiLabsException
import io.github.trevarj.motd.ai.AiRuntimeException
import io.github.trevarj.motd.ai.AiRuntimeFailure
import io.github.trevarj.motd.ai.AiTranslationTarget
import io.github.trevarj.motd.ai.aiTranslationTargets
import io.github.trevarj.motd.ai.isValid
import io.github.trevarj.motd.ai.text.TextOperation
import io.github.trevarj.motd.ai.text.TextTermination
import io.github.trevarj.motd.ai.text.TextTransformResult
import io.github.trevarj.motd.ai.translation.GoogleTranslationSettings
import io.github.trevarj.motd.ai.translation.TranslationBadge
import io.github.trevarj.motd.ai.translation.TranslationDirection
import io.github.trevarj.motd.ai.translation.TranslationSettings
import io.github.trevarj.motd.ui.settings.RadioRow
import io.github.trevarj.motd.ui.theme.SheetSystemBars
import io.github.trevarj.motd.ui.theme.readableOutlinedTextFieldColors
import io.github.trevarj.motd.ui.theme.readableTextButtonColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.IOException
import java.text.Collator
import java.util.Locale
import java.util.UUID
import io.github.trevarj.motd.ui.components.EffectModalBottomSheet as ModalBottomSheet
import io.github.trevarj.motd.ui.components.EmojiOutlinedTextField as OutlinedTextField
import io.github.trevarj.motd.ui.components.EmojiText as Text
import io.github.trevarj.motd.ui.theme.UiIcon as Icon

fun defaultTranslationTarget(locale: Locale): AiTranslationTarget {
    val code =
        if (locale.language == "zh") {
            if (locale.script.equals("Hant", true) || locale.country == "TW" || locale.country == "HK" || locale.country == "MO") "zh-Hant" else "zh-Hans"
        } else {
            locale.language
        }
    return aiTranslationTargets.firstOrNull { it.code == code } ?: aiTranslationTargets.first()
}

@Composable
internal fun deviceTranslationTarget(): AiTranslationTarget {
    val context = LocalContext.current
    val locale = LocalLocale.current.platformLocale
    return remember(context, locale) { defaultTranslationTarget(LocaleManagerCompat.getSystemLocales(context)[0] ?: locale) }
}

internal fun AiTranslationTarget.displayName(locale: Locale): String = if (code == "other") name else Locale.forLanguageTag(code).getDisplayName(locale).ifBlank { name }

internal fun googleTranslationTarget(code: String): AiTranslationTarget = AiTranslationTarget(code, Locale.forLanguageTag(code).getDisplayName(Locale.ENGLISH))

@Composable
internal fun GoogleTranslationSettings.deviceTarget(forDraft: Boolean): AiTranslationTarget {
    val context = LocalContext.current
    val locale = LocalLocale.current.platformLocale
    return remember(this, forDraft, context, locale) {
        googleTranslationTarget(target(forDraft, LocaleManagerCompat.getSystemLocales(context)[0] ?: locale))
    }
}

@Composable
internal fun googleDownloadDetails(languages: Set<String>): String {
    val locale = LocalLocale.current.platformLocale
    return stringResource(R.string.ai_translation_pack_download, languages.joinToString { Locale.forLanguageTag(it).getDisplayName(locale) })
}

private enum class TextPage { TOOLS, REWRITE, TRANSLATE }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiTextSheet(
    state: AiTextUiState,
    target: AiTranslationTarget?,
    onGenerate: (AiTextAction) -> Unit,
    onChange: () -> Unit,
    onDismiss: () -> Unit,
    onOpenSetup: () -> Unit,
    styles: List<AiCustomStyle> = emptyList(),
    onManageStyles: (() -> Unit)? = null,
    onApply: (() -> Unit)? = null,
    editingAvailable: Boolean = true,
    translationAvailable: Boolean = true,
    translationSettings: TranslationSettings = TranslationSettings(),
) {
    if (state == AiTextUiState.Closed) return
    val source = state.source()
    val composer = source is AiTextSource.Composer
    val initialOperation = (state as? AiTextUiState.Choosing)?.initialOperation
    var page by remember(source, initialOperation, editingAvailable) {
        mutableStateOf(
            when {
                !composer || !editingAvailable || initialOperation == TextOperation.TRANSLATE -> TextPage.TRANSLATE
                initialOperation == TextOperation.FORMAL -> TextPage.REWRITE
                else -> TextPage.TOOLS
            },
        )
    }
    val google = translationSettings.google?.takeIf { it.selected }
    var picking by remember(source) { mutableStateOf(false) }
    var pickingSource by remember(source) { mutableStateOf(false) }
    var sourceLanguage by remember(source) { mutableStateOf<AiTranslationTarget?>(null) }
    var warning by remember(state) { mutableStateOf((state as? AiTextUiState.Choosing)?.translationWarning) }
    var oneOff by remember(source, google) { mutableStateOf<AiTranslationTarget?>(null) }
    var oneOffDirection by remember(source) { mutableStateOf<TranslationDirection?>(null) }
    val effectiveTarget = oneOff ?: google?.deviceTarget(composer) ?: target ?: deviceTranslationTarget()
    val locale = LocalLocale.current.platformLocale
    val direction =
        if (google != null) {
            sourceLanguage?.let { TranslationDirection(it.code, effectiveTarget.code) }
        } else if (translationSettings.enabled) {
            oneOffDirection?.takeIf { it in translationSettings.installed } ?: translationSettings.direction(composer)
        } else {
            null
        }
    val action =
        when (state) {
            is AiTextUiState.Download -> state.action
            is AiTextUiState.Running -> state.action
            is AiTextUiState.Result -> state.action
            else -> null
        }
    val title =
        when {
            state is AiTextUiState.Download -> stringResource(R.string.ai_translation_settings_review_download)
            action?.translationTarget != null -> stringResource(R.string.ai_text_translation_to, action.translationTarget.displayName(locale))
            !composer && state != AiTextUiState.DraftUnavailable -> stringResource(R.string.ai_text_translate_message)
            action != null -> action.label(styles)
            state is AiTextUiState.Choosing && page == TextPage.REWRITE -> stringResource(R.string.ai_text_rewrite)
            state is AiTextUiState.Choosing && page == TextPage.TRANSLATE -> stringResource(R.string.ai_text_translate)
            else -> stringResource(R.string.ai_text_tools)
        }
    val canGoBack =
        when (state) {
            is AiTextUiState.Choosing -> composer && editingAvailable && page != TextPage.TOOLS
            is AiTextUiState.Result, is AiTextUiState.Download -> true
            is AiTextUiState.Failed -> source != null && state.failure != AiRuntimeFailure.NO_TEXT
            else -> false
        }
    val back = {
        if (state is AiTextUiState.Choosing) page = TextPage.TOOLS else onChange()
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        modifier = Modifier.testTag("ai_text_sheet"),
    ) {
        SheetSystemBars()
        BackHandler(enabled = canGoBack, onBack = back)
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            if (canGoBack) {
                IconButton(onClick = back, modifier = Modifier.testTag("ai_text_back")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back))
                }
            }
            Text(title, Modifier.padding(vertical = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        }
        val scroll = key(source, state::class, page) { rememberScrollState() }
        Column(
            Modifier
                .weight(1f, fill = false)
                .fillMaxWidth()
                .verticalScroll(scroll)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when (state) {
                is AiTextUiState.Choosing -> {
                    if (source is AiTextSource.Composer && source.draft.prosePrefix == null) {
                        Text(stringResource(R.string.ai_text_preview_only), style = MaterialTheme.typography.bodyMedium)
                    }
                    when (page) {
                        TextPage.TOOLS -> {
                            TextTools(styles, onGenerate, translationAvailable) { page = it }
                        }

                        TextPage.REWRITE -> {
                            RewriteChoices(styles, onGenerate, onManageStyles)
                        }

                        TextPage.TRANSLATE -> {
                            Text(stringResource(if (composer) R.string.ai_text_one_off_write else R.string.ai_text_one_off_read), style = MaterialTheme.typography.bodySmall)
                            if (translationAvailable) {
                                if (google != null) {
                                    Text(stringResource(R.string.ai_translation_google_disclosure), style = MaterialTheme.typography.bodySmall)
                                    warning?.let { TextWarning(stringResource(it), "ai_text_error") }
                                    AiTextToolRow(
                                        Icons.Outlined.Translate,
                                        sourceLanguage?.displayName(locale) ?: stringResource(R.string.ai_translation_detect),
                                        stringResource(R.string.ai_translation_source),
                                        "ai_text_source_language",
                                    ) { pickingSource = true }
                                }
                                AiTextToolRow(
                                    Icons.Outlined.Translate,
                                    if (google != null) effectiveTarget.displayName(locale) else direction?.let { directionLabel(it, locale) } ?: effectiveTarget.displayName(locale),
                                    stringResource(if (google != null) R.string.ai_text_translation_language else R.string.ai_text_choose_language),
                                    "ai_text_target",
                                ) { picking = true }
                                Button(
                                    onClick = { onGenerate(AiTextAction(TextOperation.TRANSLATE, translationTarget = effectiveTarget, direction = direction)) },
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("ai_text_translate"),
                                ) { Text(stringResource(if (google != null) R.string.ai_translation_google_action else R.string.ai_text_translate)) }
                                if (google != null) {
                                    TextButton(colors = readableTextButtonColors(), onClick = onOpenSetup, modifier = Modifier.testTag("ai_text_setup")) {
                                        Text(stringResource(R.string.ai_text_open_setup))
                                    }
                                }
                            } else {
                                TextButton(colors = readableTextButtonColors(), onClick = onOpenSetup) { Text(stringResource(R.string.ai_text_open_setup)) }
                            }
                            AiTextPreview(stringResource(R.string.ai_text_source), state.source.body(), "ai_text_source")
                        }
                    }
                }

                is AiTextUiState.Download -> {
                    state.action.direction?.let { Text(directionLabel(it, locale), style = MaterialTheme.typography.titleMedium) }
                    Text(googleDownloadDetails(state.missing))
                    if (state.failed) TextWarning(stringResource(R.string.ai_translation_pack_error), "ai_text_error")
                    Button(
                        onClick = { onGenerate(state.action) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("ai_text_download"),
                    ) { Text(stringResource(if (state.failed) R.string.chat_retry else R.string.ai_download)) }
                    AiTextPreview(stringResource(R.string.ai_text_source), state.source.body(), "ai_text_source")
                }

                is AiTextUiState.Running -> {
                    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        CircularProgressIndicator()
                        Text(stringResource(if (state.downloading) R.string.ai_translation_pack_wait else R.string.ai_text_working), style = MaterialTheme.typography.titleMedium)
                    }
                    AiTextPreview(stringResource(R.string.ai_text_source), state.source.body(), "ai_text_source")
                }

                is AiTextUiState.Result -> {
                    TextReview(state)
                }

                is AiTextUiState.Failed -> {
                    TextWarning(stringResource(state.failure.messageResource()), "ai_text_error")
                    if (state.failure.canOpenSetup()) {
                        TextButton(colors = readableTextButtonColors(), onClick = onOpenSetup, modifier = Modifier.heightIn(min = 48.dp).testTag("ai_text_setup")) {
                            Text(stringResource(R.string.ai_text_open_setup))
                        }
                    }
                    if (canGoBack && source != null) AiTextPreview(stringResource(R.string.ai_text_source), source.body(), "ai_text_source")
                }

                AiTextUiState.DraftUnavailable -> {
                    TextWarning(stringResource(R.string.ai_text_draft_unavailable), "ai_text_error")
                }

                AiTextUiState.Closed -> {
                    Unit
                }
            }
        }
        HorizontalDivider()
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(colors = readableTextButtonColors(), onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp).testTag("ai_text_close")) {
                Text(stringResource(if (state is AiTextUiState.Running || composer) R.string.action_cancel else R.string.ai_text_close))
            }
            if (state is AiTextUiState.Result) {
                val scope = rememberCoroutineScope()
                val clipboard = LocalClipboard.current
                TextButton(
                    colors = readableTextButtonColors(),
                    onClick = { scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("", state.result.text))) } },
                    enabled = state.complete,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("ai_text_copy"),
                ) { Text(stringResource(R.string.ai_text_copy)) }
                if (composer && onApply != null && !state.unchanged) {
                    Button(onClick = onApply, enabled = state.canApply, modifier = Modifier.heightIn(min = 48.dp).testTag("ai_text_apply")) {
                        Text(stringResource(R.string.ai_text_apply))
                    }
                }
            }
        }
    }
    if (state is AiTextUiState.Choosing && google != null && (picking || pickingSource)) {
        AiTranslationTargetPicker(
            selected = if (pickingSource) sourceLanguage else effectiveTarget,
            onSelected = {
                if (pickingSource) sourceLanguage = it else oneOff = it
                warning = null
                picking = false
                pickingSource = false
            },
            onDismiss = {
                picking = false
                pickingSource = false
            },
            languages = google.languages,
            onDetect =
                if (pickingSource) {
                    {
                        sourceLanguage = null
                        warning = null
                        pickingSource = false
                    }
                } else {
                    null
                },
        )
    } else if (picking && state is AiTextUiState.Choosing) {
        if (translationSettings.enabled) {
            TranslationDirectionPicker(
                translationSettings.installed,
                direction,
                onSelected = {
                    picking = false
                    oneOffDirection = it
                },
                onDismiss = { picking = false },
                onOpenSetup = {
                    picking = false
                    onOpenSetup()
                },
            )
        } else {
            AiTranslationTargetPicker(effectiveTarget, {
                picking = false
                oneOff = it
            }, { picking = false })
        }
    }
}

@Composable
private fun directionLabel(
    direction: TranslationDirection,
    locale: Locale,
): String =
    stringResource(
        R.string.ai_translation_settings_direction,
        Locale.forLanguageTag(direction.source).getDisplayName(locale),
        Locale.forLanguageTag(direction.target).getDisplayName(locale),
    )

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TranslationDirectionPicker(
    installed: Set<TranslationDirection>,
    selected: TranslationDirection?,
    onSelected: (TranslationDirection) -> Unit,
    onDismiss: () -> Unit,
    onOpenSetup: () -> Unit,
) {
    val locale = LocalLocale.current.platformLocale
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), modifier = Modifier.testTag("ai_translation_picker")) {
        SheetSystemBars()
        Text(stringResource(R.string.ai_text_translation_language), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 16.dp).semantics { heading() })
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).selectableGroup()) {
            installed.forEach { direction ->
                RadioRow(directionLabel(direction, locale), selected == direction, true, { onSelected(direction) }, Modifier.testTag("ai_direction_${direction.id}"))
            }
            TextButton(
                colors = readableTextButtonColors(),
                onClick = onOpenSetup,
                modifier = Modifier.padding(horizontal = 16.dp),
            ) { Text(stringResource(R.string.ai_text_open_setup)) }
        }
    }
}

@Composable
private fun AiTextAction.label(styles: List<AiCustomStyle>): String =
    when (operation) {
        TextOperation.CORRECT -> stringResource(R.string.ai_text_correct)
        TextOperation.FORMAL -> stringResource(R.string.ai_text_formal)
        TextOperation.BUSINESS -> stringResource(R.string.ai_text_business)
        TextOperation.SILLY -> stringResource(R.string.ai_text_silly)
        TextOperation.CUSTOM -> styles.firstOrNull { it.id == customStyleId }?.name ?: stringResource(R.string.ai_text_rewrite)
        TextOperation.TRANSLATE -> stringResource(R.string.ai_text_translate)
    }

@Composable
private fun TextTools(
    styles: List<AiCustomStyle>,
    onGenerate: (AiTextAction) -> Unit,
    translationAvailable: Boolean,
    onPage: (TextPage) -> Unit,
) {
    Text(stringResource(R.string.ai_text_composer_context), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    AiTextToolRow(Icons.Outlined.Spellcheck, stringResource(R.string.ai_text_correct), stringResource(R.string.ai_text_correct_summary), "ai_text_correct") {
        onGenerate(AiTextAction(TextOperation.CORRECT))
    }
    AiTextToolRow(Icons.Filled.AutoFixHigh, stringResource(R.string.ai_text_rewrite), null, "ai_text_rewrite") { onPage(TextPage.REWRITE) }
    if (translationAvailable) {
        AiTextToolRow(Icons.Outlined.Translate, stringResource(R.string.ai_text_translate), null, "ai_text_translate_menu") { onPage(TextPage.TRANSLATE) }
    }
    if (styles.any { it.favorite }) {
        AiTextHeading(stringResource(R.string.ai_text_favorites))
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            styles.forEach { style ->
                if (style.favorite) {
                    key(style.id) {
                        TextButton(
                            colors = readableTextButtonColors(),
                            onClick = { onGenerate(AiTextAction(TextOperation.CUSTOM, style.id)) },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("ai_text_favorite_${style.id}"),
                        ) { Text(style.name) }
                    }
                }
            }
        }
    }
}

@Composable
private fun RewriteChoices(
    styles: List<AiCustomStyle>,
    onGenerate: (AiTextAction) -> Unit,
    onManageStyles: (() -> Unit)?,
) {
    AiTextToolRow(Icons.Outlined.Style, stringResource(R.string.ai_text_formal), stringResource(R.string.ai_text_formal_summary), "ai_text_formal") {
        onGenerate(AiTextAction(TextOperation.FORMAL))
    }
    AiTextToolRow(Icons.Outlined.BusinessCenter, stringResource(R.string.ai_text_business), stringResource(R.string.ai_text_business_summary), "ai_text_business") {
        onGenerate(AiTextAction(TextOperation.BUSINESS))
    }
    AiTextToolRow(Icons.Outlined.SentimentSatisfiedAlt, stringResource(R.string.ai_text_silly), stringResource(R.string.ai_text_silly_summary), "ai_text_silly") {
        onGenerate(AiTextAction(TextOperation.SILLY))
    }
    if (onManageStyles != null) {
        TextButton(colors = readableTextButtonColors(), onClick = onManageStyles, modifier = Modifier.heightIn(min = 48.dp).testTag("ai_text_manage_styles")) {
            Text(stringResource(R.string.ai_text_manage_styles))
        }
    }
    styles.forEach { style ->
        key(style.id) {
            AiTextToolRow(if (style.favorite) Icons.Filled.Star else Icons.Outlined.AutoFixHigh, style.name, null, "ai_text_style_${style.id}") {
                onGenerate(AiTextAction(TextOperation.CUSTOM, style.id))
            }
        }
    }
}

@Composable
private fun AiTextToolRow(
    icon: ImageVector,
    title: String,
    supporting: String?,
    tag: String,
    onClick: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = supporting?.let { { Text(it) } },
        leadingContent = { Icon(icon, contentDescription = null) },
        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag(tag)
                .clickable(role = Role.Button, onClick = onClick),
    )
}

// Compare literal tokens, including duplicate occurrences, not the meaning or grammar of prose.
private val reviewLiteral = Regex("""https?://[^\s<>]+|`[^`\n]+`|[@#][\p{L}\p{N}_.\-]+|[+\-]?\p{N}+(?:[.:,/]\p{N}+)*%?""", RegexOption.IGNORE_CASE)

internal fun changedTextLiterals(
    original: String,
    result: String,
): Boolean {
    val counts = mutableMapOf<String, Int>()
    for (match in reviewLiteral.findAll(original)) {
        val token = match.value.trimEnd('.', ',', '!', '?', ';', ':')
        counts[token] = (counts[token] ?: 0) + 1
    }
    for (match in reviewLiteral.findAll(result)) {
        val token = match.value.trimEnd('.', ',', '!', '?', ';', ':')
        val count = counts[token] ?: return true
        if (count == 1) counts.remove(token) else counts[token] = count - 1
    }
    return counts.isNotEmpty()
}

// A single changed section keeps comparison linear even for long drafts. Never split a surrogate pair.
private data class EditedSection(
    val start: Int,
    val trailing: Int,
)

private fun editedSection(
    original: String,
    result: String,
): EditedSection {
    val limit = minOf(original.length, result.length)
    var start = 0
    while (start < limit && original[start] == result[start]) start++
    if (start > 0 && original[start - 1].isHighSurrogate()) start--
    var trailing = 0
    while (trailing < limit - start && original[original.lastIndex - trailing] == result[result.lastIndex - trailing]) trailing++
    if (trailing > 0 && original[original.length - trailing].isLowSurrogate()) trailing--
    return EditedSection(start, trailing)
}

@Composable
private fun TextReview(state: AiTextUiState.Result) {
    val composer = state.source is AiTextSource.Composer
    val original = state.original
    val result = state.result.text
    when {
        !state.complete -> TextWarning(stringResource(R.string.ai_text_incomplete_notice), "ai_text_incomplete")
        state.unchanged -> Text(stringResource(R.string.ai_text_no_changes), Modifier.testTag("ai_text_no_changes").semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleMedium)
        composer && !state.canApply -> TextWarning(stringResource(R.string.ai_text_preview_only), "ai_text_preview_only")
    }
    val edits =
        if (composer && state.complete && original != result) {
            remember(original, result) { editedSection(original, result) }
        } else {
            null
        }
    if (state.complete && original != result && remember(original, result) { changedTextLiterals(original, result) }) {
        TextWarning(stringResource(R.string.ai_text_literals_changed), "ai_text_literals_changed")
    }
    if (!state.unchanged) {
        AiTextPreview(stringResource(R.string.ai_text_result), result, "ai_text_result", emphasized = true, selectable = state.complete, edits = edits, translationBadge = state.translationBadge)
    }
    AiTextPreview(stringResource(if (composer) R.string.ai_text_original else R.string.ai_text_source), original, "ai_text_source", edits = edits)
    if (!state.unchanged) {
        Text(stringResource(if (composer) R.string.ai_text_quality_caveat else R.string.ai_text_read_caveat), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun TextWarning(
    message: String,
    tag: String,
) {
    Surface(color = MaterialTheme.colorScheme.errorContainer, shape = MaterialTheme.shapes.medium) {
        Text(
            message,
            Modifier
                .fillMaxWidth()
                .padding(12.dp)
                .testTag(tag)
                .semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.onErrorContainer,
        )
    }
}

@Composable
private fun AiTextPreview(
    label: String,
    text: String,
    tag: String,
    emphasized: Boolean = false,
    selectable: Boolean = true,
    edits: EditedSection? = null,
    translationBadge: TranslationBadge? = null,
) {
    val background = if (emphasized) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = background,
        contentColor = if (emphasized) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AiTextHeading(label)
            val modifier = Modifier.testTag(tag)
            if (!selectable) {
                Text(text, modifier, style = MaterialTheme.typography.bodyMedium)
            } else {
                SelectionContainer(if (emphasized) Modifier else Modifier.heightIn(max = 160.dp).verticalScroll(rememberScrollState())) {
                    if (edits == null || edits.start == text.length - edits.trailing) {
                        Text(text, modifier, style = MaterialTheme.typography.bodyMedium)
                    } else {
                        val end = text.length - edits.trailing
                        val description =
                            if (end - edits.start <= 96) {
                                stringResource(R.string.ai_text_edit_detail, text.substring(edits.start, end))
                            } else {
                                stringResource(R.string.ai_text_edit_range, text.codePointCount(0, edits.start) + 1, text.codePointCount(0, end))
                            }
                        val highlighted =
                            remember(text, edits) {
                                val emphasis = SpanStyle(fontWeight = FontWeight.Bold, textDecoration = TextDecoration.Underline)
                                AnnotatedString(text, spanStyles = listOf(AnnotatedString.Range(emphasis, edits.start, end)))
                            }
                        Text(highlighted, modifier.semantics { stateDescription = description }, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            translationBadge?.let { badge ->
                Image(
                    painterResource(if (background.luminance() < 0.4f) badge.dark else badge.light),
                    contentDescription = stringResource(R.string.ai_translation_google_badge),
                    modifier = Modifier.align(Alignment.End).testTag("ai_text_google_badge"),
                )
            }
        }
    }
}

@Composable
private fun AiTextHeading(label: String) {
    Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiTranslationTargetPicker(
    selected: AiTranslationTarget?,
    onSelected: (AiTranslationTarget) -> Unit,
    onDismiss: () -> Unit,
    languages: Set<String>? = null,
    onDetect: (() -> Unit)? = null,
) {
    var other by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf(if (selected?.code == "other") selected.name else "") }
    var query by remember { mutableStateOf("") }
    val locale = LocalLocale.current.platformLocale
    val labels =
        remember(locale, languages) {
            if (languages == null) {
                aiTranslationTargets.associateWith { it.displayName(locale) }
            } else {
                val collator = Collator.getInstance(locale)
                languages
                    .map { googleTranslationTarget(it) to Locale.forLanguageTag(it).getDisplayName(locale) }
                    .sortedWith { a, b -> collator.compare(a.second, b.second) }
                    .toMap()
            }
        }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), modifier = Modifier.testTag("ai_translation_picker")) {
        SheetSystemBars()
        Text(stringResource(if (onDetect != null) R.string.ai_translation_source else R.string.ai_text_translation_language), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 16.dp).semantics { heading() })
        OutlinedTextField(
            query,
            { query = it },
            colors = readableOutlinedTextFieldColors(),
            label = { Text(stringResource(R.string.ai_text_search_languages)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(16.dp).testTag("ai_language_search"),
        )
        val filter = query.trim()
        Column(Modifier.fillMaxWidth().verticalScroll(key(filter) { rememberScrollState() }).selectableGroup()) {
            if (onDetect != null && filter.isEmpty()) {
                RadioRow(stringResource(R.string.ai_translation_detect), selected == null, true, onDetect, Modifier.testTag("ai_language_detect"))
            }
            labels.forEach { (target, label) ->
                if (label.contains(filter, true) || target.name.contains(filter, true) || target.code.equals(filter, true) ||
                    languages != null && Locale.forLanguageTag(target.code).let { it.getDisplayName(it).contains(filter, true) }
                ) {
                    RadioRow(label, selected == target, true, { onSelected(target) }, Modifier.testTag("ai_language_${target.code}"))
                }
            }
            if (languages == null) {
                RadioRow(
                    label = if (selected?.code == "other") stringResource(R.string.ai_text_other) + " · " + selected.name else stringResource(R.string.ai_text_other),
                    selected = selected?.code == "other",
                    enabled = true,
                    onClick = {
                        if (filter.isNotEmpty()) name = filter
                        other = true
                    },
                    modifier = Modifier.testTag("ai_language_other"),
                )
            }
        }
    }
    if (other) {
        AlertDialog(
            onDismissRequest = { other = false },
            title = { Text(stringResource(R.string.ai_text_other_language)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    OutlinedTextField(name, { name = it }, colors = readableOutlinedTextFieldColors(), label = { Text(stringResource(R.string.ai_text_language_name)) }, singleLine = true, modifier = Modifier.testTag("ai_language_other_name"))
                    Text(stringResource(R.string.ai_text_other_bounds))
                }
            },
            confirmButton = { TextButton(colors = readableTextButtonColors(), onClick = { onSelected(AiTranslationTarget("other", name.trim())) }, enabled = AiTranslationTarget("other", name.trim()).isValid(), modifier = Modifier.testTag("ai_language_other_save")) { Text(stringResource(R.string.action_save)) } },
            dismissButton = { TextButton(colors = readableTextButtonColors(), onClick = { other = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
fun AiCustomStylesSheet(
    styles: List<AiCustomStyle>,
    onSave: (AiCustomStyle) -> Unit,
    onDelete: (String) -> Unit,
    onDismiss: () -> Unit,
) = AiCustomStylesSheet(styles, onSave, onDelete, onDismiss, error = null)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AiCustomStylesSheet(
    styles: List<AiCustomStyle>,
    onSave: (AiCustomStyle) -> Unit,
    onDelete: (String) -> Unit,
    onDismiss: () -> Unit,
    error: String?,
) {
    var editing by remember { mutableStateOf<AiCustomStyle?>(null) }
    var saved by remember { mutableStateOf<AiCustomStyle?>(null) }
    var deleted by remember { mutableStateOf<AiCustomStyle?>(null) }
    val save: (AiCustomStyle) -> Unit = {
        saved = it
        deleted = null
        onSave(it)
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), modifier = Modifier.testTag("ai_custom_styles")) {
        SheetSystemBars()
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(stringResource(R.string.ai_text_custom_styles), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            val removed = deleted
            val committed = saved
            when {
                error != null -> {
                    TextWarning(error, "ai_style_error")
                }

                removed != null && styles.none { it.id == removed.id } -> {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.ai_style_deleted, removed.name), Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite })
                        TextButton(colors = readableTextButtonColors(), onClick = { save(removed) }, modifier = Modifier.testTag("ai_style_undo")) { Text(stringResource(R.string.ai_text_undo)) }
                    }
                }

                committed != null && committed in styles -> {
                    Text(stringResource(R.string.ai_style_saved), Modifier.testTag("ai_style_saved").semantics { liveRegion = LiveRegionMode.Polite })
                }
            }
            TextButton(
                colors = readableTextButtonColors(),
                onClick = { editing = AiCustomStyle(UUID.randomUUID().toString(), "", "") },
                enabled = styles.size < 20,
                modifier = Modifier.testTag("ai_style_add"),
            ) { Text(stringResource(R.string.ai_text_add_style)) }
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                styles.forEach { style ->
                    key(style.id) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            IconToggleButton(
                                checked = style.favorite,
                                enabled = remember(style) { style.isValid() },
                                onCheckedChange = { save(style.copy(favorite = it)) },
                                modifier = Modifier.testTag("ai_style_favorite_${style.id}"),
                            ) {
                                Icon(if (style.favorite) Icons.Filled.Star else Icons.Outlined.StarBorder, stringResource(R.string.ai_style_favorite, style.name))
                            }
                            TextButton(colors = readableTextButtonColors(), onClick = { editing = style }, modifier = Modifier.weight(1f).testTag("ai_style_edit_${style.id}")) { Text(style.name) }
                            TextButton(colors = readableTextButtonColors(), onClick = {
                                deleted = style
                                saved = null
                                onDelete(style.id)
                            }, modifier = Modifier.testTag("ai_style_delete_${style.id}")) { Text(stringResource(R.string.action_delete)) }
                        }
                    }
                }
            }
        }
    }
    editing?.let { original ->
        key(original.id) {
            StyleEditor(original, onSave = {
                save(it)
                editing = null
            }, onDismiss = { editing = null })
        }
    }
}

@Composable
private fun StyleEditor(
    original: AiCustomStyle,
    onSave: (AiCustomStyle) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(original.name) }
    var instruction by remember { mutableStateOf(original.instruction) }
    val candidate = original.copy(name = name.trim(), instruction = instruction)
    val valid = candidate.isValid()
    var preview by remember(candidate) { mutableStateOf(false) }
    val sample = stringResource(R.string.ai_style_sample)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ai_text_writing_style)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, colors = readableOutlinedTextFieldColors(), singleLine = true, label = { Text(stringResource(R.string.ai_text_style_name)) }, modifier = Modifier.testTag("ai_style_name"))
                OutlinedTextField(instruction, { instruction = it }, colors = readableOutlinedTextFieldColors(), label = { Text(stringResource(R.string.ai_text_style_instruction)) }, modifier = Modifier.testTag("ai_style_instruction"))
                if (!valid && (name.isNotEmpty() || instruction.isNotEmpty())) {
                    Text(stringResource(R.string.ai_style_validation), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                AiTextHeading(stringResource(R.string.ai_style_sample_label))
                Text(sample)
                TextButton(colors = readableTextButtonColors(), onClick = { preview = !preview }, enabled = valid, modifier = Modifier.testTag("ai_style_preview")) {
                    Text(stringResource(if (preview) R.string.ai_hide else R.string.ai_style_preview))
                }
                if (preview) StylePreview(candidate, sample)
            }
        },
        confirmButton = {
            TextButton(colors = readableTextButtonColors(), onClick = { onSave(candidate) }, enabled = valid, modifier = Modifier.testTag("ai_style_save")) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = { TextButton(colors = readableTextButtonColors(), onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun StylePreview(
    style: AiCustomStyle,
    sample: String,
    viewModel: AiTextViewModel = hiltViewModel(),
) {
    var result by remember { mutableStateOf<TextTransformResult?>(null) }
    var error by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(Unit) {
        try {
            result = viewModel.previewStyle(style, sample)
        } catch (_: CancellationException) {
            error = R.string.ai_style_preview_cancelled
        } catch (failure: AiRuntimeException) {
            error = if (failure.failure == AiRuntimeFailure.NO_MODEL_LOADED) R.string.ai_style_preview_setup else failure.failure.messageResource()
        } catch (_: AiLabsException) {
            error = R.string.ai_error_invalid_settings
        } catch (_: IOException) {
            error = R.string.ai_error_source_read
        }
    }
    val output = result
    val failure = error
    when {
        failure != null -> TextWarning(stringResource(failure), "ai_style_preview_error")
        output == null -> Text(stringResource(R.string.ai_text_working))
        output.termination != TextTermination.EOG -> TextWarning(stringResource(R.string.ai_text_incomplete_notice), "ai_style_preview_incomplete")
        else -> Text(output.text, Modifier.testTag("ai_style_preview_result").semantics { liveRegion = LiveRegionMode.Polite })
    }
}

private fun AiRuntimeFailure.canOpenSetup(): Boolean =
    when (this) {
        AiRuntimeFailure.NO_MODEL_LOADED,
        AiRuntimeFailure.MODEL_OPEN,
        AiRuntimeFailure.INVALID_FORMAT,
        AiRuntimeFailure.TRUNCATED_MODEL,
        AiRuntimeFailure.CORRUPT_MODEL,
        AiRuntimeFailure.UNSUPPORTED_ARCHITECTURE,
        AiRuntimeFailure.UNSUPPORTED_TEMPLATE,
        AiRuntimeFailure.INVALID_REQUEST,
        -> true

        else -> false
    }

private fun AiRuntimeFailure.messageResource(): Int =
    when (this) {
        AiRuntimeFailure.MODEL_OPEN -> R.string.ai_error_source_open
        AiRuntimeFailure.INVALID_FORMAT -> R.string.ai_error_invalid_format
        AiRuntimeFailure.TRUNCATED_MODEL -> R.string.ai_error_truncated_model
        AiRuntimeFailure.CORRUPT_MODEL -> R.string.ai_error_corrupt_model
        AiRuntimeFailure.UNSUPPORTED_ARCHITECTURE -> R.string.ai_error_unsupported_architecture
        AiRuntimeFailure.UNSUPPORTED_TEMPLATE -> R.string.ai_error_unsupported_template
        AiRuntimeFailure.INPUT_TOO_LONG -> R.string.ai_error_input_too_long
        AiRuntimeFailure.INVALID_OUTPUT -> R.string.ai_error_invalid_output
        AiRuntimeFailure.NO_TEXT -> R.string.ai_error_no_text
        AiRuntimeFailure.INVALID_REQUEST -> R.string.ai_error_invalid_settings
        AiRuntimeFailure.OUT_OF_MEMORY -> R.string.ai_error_native_out_of_memory
        AiRuntimeFailure.NO_MODEL_LOADED -> R.string.ai_error_model_not_ready
        AiRuntimeFailure.INVALID_AUDIO, AiRuntimeFailure.INFERENCE, AiRuntimeFailure.NATIVE -> R.string.ai_error_runtime
    }
