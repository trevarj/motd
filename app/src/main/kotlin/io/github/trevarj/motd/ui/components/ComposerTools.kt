package io.github.trevarj.motd.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.TextSnippet
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.FormatClear
import androidx.compose.material.icons.filled.FormatColorText
import androidx.compose.material.icons.filled.FormatItalic
import androidx.compose.material.icons.filled.FormatUnderlined
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Mood
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Spellcheck
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.R
import io.github.trevarj.motd.irc.format.IrcEditorDocument
import io.github.trevarj.motd.irc.format.IrcTextStyle
import io.github.trevarj.motd.ui.chat.messageFormattingRange
import io.github.trevarj.motd.ui.theme.UiIcon
import io.github.trevarj.motd.ui.components.EmojiText as Text

class ComposerAiTools(
    val translate: (() -> Unit)? = null,
    val fix: (() -> Unit)? = null,
    val rewrite: (() -> Unit)? = null,
) {
    val hasActions: Boolean get() = translate != null || fix != null || rewrite != null
}

private val CircuitAi by lazy(LazyThreadSafetyMode.NONE) {
    val builder = ImageVector.Builder("CircuitAi", 24.dp, 24.dp, 24f, 24f)
    val ink = SolidColor(Color.Black)
    builder.path(stroke = ink, strokeLineWidth = 2.2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
        moveTo(2.5f, 19f)
        lineTo(8f, 5f)
        lineTo(13.5f, 19f)
        moveTo(4.5f, 14f)
        horizontalLineTo(11.5f)
        moveTo(16f, 10f)
        horizontalLineTo(19f)
        verticalLineTo(19f)
        horizontalLineTo(21f)
    }
    builder.path(fill = ink) {
        moveTo(20.85f, 5.25f)
        arcToRelative(1.85f, 1.85f, 0f, false, true, -3.7f, 0f)
        arcToRelative(1.85f, 1.85f, 0f, false, true, 3.7f, 0f)
        close()
    }
    builder.build()
}

@Composable
private fun ToolGroup(
    tint: Color,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = Modifier.background(tint, CircleShape),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ComposerToolsToolbar(
    active: Boolean,
    modifier: Modifier,
    value: TextFieldValue,
    document: IrcEditorDocument,
    showEmoji: Boolean,
    showFormatting: Boolean,
    onEmoji: () -> Unit,
    onToggle: (IrcEditorDocument, TextRange, IrcTextStyle) -> Unit,
    onColor: (IrcEditorDocument, TextRange) -> Unit,
    onClear: (IrcEditorDocument, TextRange) -> Unit,
    onMarkdown: (IrcEditorDocument, TextRange) -> Unit,
    onUploadDraft: (() -> Unit)?,
    onAttachment: (() -> Unit)?,
    onCallInvite: (() -> Unit)?,
    onToggleExpanded: (() -> Unit)?,
    expanded: Boolean,
    aiTools: ComposerAiTools?,
    showAi: Boolean,
    onShowAi: () -> Unit,
    onBack: () -> Unit,
    onAiAction: (() -> Unit) -> Unit,
    contentColor: Color,
    accent: Color,
) {
    // Only one scroll node. Never measure the short AI page against the main page's scroll
    // state: clamping that offset would make Back jump, even if it were restored a frame later.
    val mainScroll = rememberScrollState()
    val scroll = if (showAi) rememberScrollState() else mainScroll
    val haptics = LocalHapticFeedback.current
    val wash = contentColor.copy(alpha = 0.065f)
    val accentWash = accent.copy(alpha = 0.13f)
    Row(
        modifier =
            modifier
                .then(if (active) Modifier else Modifier.clearAndSetSemantics { hideFromAccessibility() })
                .fillMaxWidth()
                .drawWithContent {
                    drawContent()
                    val overflow = scroll.maxValue
                    val inset = 8.dp.toPx()
                    val trackWidth = size.width - 2f * inset
                    if (!active || overflow == 0 || overflow == Int.MAX_VALUE || trackWidth <= 0f) return@drawWithContent

                    val thickness = 1.dp.toPx()
                    val y = size.height - 2.dp.toPx()
                    val thumbWidth = (trackWidth * size.width / (size.width + overflow)).coerceAtLeast(12.dp.toPx()).coerceAtMost(trackWidth)
                    val progress = scroll.value.toFloat() / overflow
                    val offset = if (layoutDirection == LayoutDirection.Rtl) 1f - progress else progress
                    val start = inset + (trackWidth - thumbWidth) * offset
                    drawLine(contentColor.copy(alpha = 0.13f), Offset(inset, y), Offset(size.width - inset, y), thickness, StrokeCap.Round)
                    drawLine(contentColor.copy(alpha = 0.50f), Offset(start, y), Offset(start + thumbWidth, y), thickness, StrokeCap.Round)
                }.horizontalScroll(scroll, enabled = active)
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .testTag("chat_composer_format_toolbar"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        @Composable
        fun AiButton(
            label: Int,
            tag: String,
            icon: ImageVector,
            onClick: () -> Unit,
        ) {
            Row(
                modifier =
                    Modifier
                        .height(48.dp)
                        .widthIn(min = 48.dp)
                        .testTag(tag)
                        .clip(CircleShape)
                        .clickable(enabled = active, role = Role.Button) {
                            if (active) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onClick()
                            }
                        }.padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                UiIcon(icon, null, Modifier.size(18.dp), tint = contentColor)
                Text(stringResource(label), style = MaterialTheme.typography.labelLarge, color = contentColor, maxLines = 1)
            }
        }

        if (showAi && aiTools != null) {
            IconButton(
                onClick = { if (active) onBack() },
                enabled = active,
                modifier = Modifier.size(48.dp).background(wash, CircleShape).testTag("chat_composer_ai_back"),
            ) {
                UiIcon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back), tint = contentColor)
            }
            ToolGroup(accentWash) {
                aiTools.translate?.let { action ->
                    AiButton(R.string.ai_text_translate, "chat_composer_ai_translate", Icons.Outlined.Translate) { onAiAction(action) }
                }
                aiTools.fix?.let { action ->
                    AiButton(R.string.ai_text_correct, "chat_composer_ai_fix", Icons.Outlined.Spellcheck) { onAiAction(action) }
                }
                aiTools.rewrite?.let { action ->
                    AiButton(R.string.ai_text_rewrite, "chat_composer_ai_rewrite", Icons.Filled.AutoFixHigh) { onAiAction(action) }
                }
            }
            return@Row
        }

        @Composable
        fun ToolButton(
            label: String,
            description: String,
            icon: ImageVector,
            tag: String,
            enabled: Boolean = true,
            isSelected: Boolean = false,
            onClick: () -> Unit,
        ) {
            TooltipBox(
                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
                tooltip = {
                    PlainTooltip(modifier = Modifier.testTag("${tag}_tooltip")) {
                        Text(stringResource(R.string.chat_composer_tooltip, label, description))
                    }
                },
                state = rememberTooltipState(),
                enableUserInput = active,
            ) {
                val fill = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent
                val ink = if (isSelected) MaterialTheme.colorScheme.onPrimary else contentColor
                IconButton(
                    onClick = {
                        if (active && enabled) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onClick()
                        }
                    },
                    enabled = active && enabled,
                    modifier = Modifier.size(48.dp).testTag(tag).semantics { selected = isSelected },
                    colors =
                        IconButtonDefaults.iconButtonColors(
                            containerColor = fill,
                            contentColor = ink,
                            disabledContainerColor = fill,
                            disabledContentColor = if (enabled) ink else contentColor.copy(alpha = 0.38f),
                        ),
                ) {
                    UiIcon(icon, contentDescription = label)
                }
            }
        }

        if (onCallInvite != null || showEmoji || onAttachment != null) {
            ToolGroup(wash) {
                onCallInvite?.let { invite ->
                    ToolButton(
                        stringResource(R.string.call_invite_action),
                        stringResource(R.string.call_invite_tooltip),
                        Icons.Outlined.RecordVoiceOver,
                        "chat_composer_call_invite",
                        onClick = invite,
                    )
                }
                if (showEmoji) {
                    ToolButton(
                        stringResource(R.string.chat_composer_emoji),
                        stringResource(R.string.chat_composer_emoji_help),
                        Icons.Outlined.Mood,
                        "chat_composer_emoji",
                        onClick = onEmoji,
                    )
                }
                onAttachment?.let { attach ->
                    ToolButton(
                        stringResource(R.string.chat_composer_attachment),
                        stringResource(R.string.chat_composer_attachment_help),
                        Icons.Outlined.AttachFile,
                        "chat_composer_attachment",
                        onClick = attach,
                    )
                }
            }
        }
        if (aiTools != null) {
            IconButton(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onShowAi()
                },
                enabled = active,
                modifier = Modifier.size(48.dp).background(accentWash, CircleShape).testTag("chat_composer_toolbar_ai"),
            ) {
                UiIcon(rememberVectorPainter(CircuitAi), stringResource(R.string.chat_composer_ai_tools), Modifier.size(24.dp), tint = contentColor)
            }
        }

        val allowed = if (showFormatting) messageFormattingRange(value.text) else null
        if (showFormatting) {
            val selection =
                value.selection.takeIf {
                    allowed != null && it.min >= allowed.first && it.max <= allowed.last + 1
                }
            val currentDocument = rememberUpdatedState(document)
            val currentSelection = rememberUpdatedState(selection)

            @Composable
            fun FormatButton(
                style: IrcTextStyle?,
                label: Int,
                description: Int,
                icon: ImageVector,
                tag: String,
                onClick: (IrcEditorDocument, TextRange) -> Unit,
            ) {
                ToolButton(
                    label = stringResource(label),
                    description = stringResource(description),
                    icon = icon,
                    tag = tag,
                    enabled = selection != null,
                    isSelected = style != null && selection != null && document.isStyleSelected(selection.start, selection.end, style),
                ) {
                    currentSelection.value?.let { onClick(currentDocument.value, it) }
                }
            }
            ToolGroup(wash) {
                FormatButton(IrcTextStyle.BOLD, R.string.chat_format_bold, R.string.chat_format_bold_help, Icons.Filled.FormatBold, "chat_format_bold") { doc, range ->
                    onToggle(doc, range, IrcTextStyle.BOLD)
                }
                FormatButton(IrcTextStyle.ITALIC, R.string.chat_format_italic, R.string.chat_format_italic_help, Icons.Filled.FormatItalic, "chat_format_italic") { doc, range ->
                    onToggle(doc, range, IrcTextStyle.ITALIC)
                }
                FormatButton(IrcTextStyle.UNDERLINE, R.string.chat_format_underline, R.string.chat_format_underline_help, Icons.Filled.FormatUnderlined, "chat_format_underline") { doc, range ->
                    onToggle(doc, range, IrcTextStyle.UNDERLINE)
                }
                FormatButton(IrcTextStyle.MONOSPACE, R.string.chat_format_monospace, R.string.chat_format_monospace_help, Icons.Filled.Code, "chat_format_monospace") { doc, range ->
                    onToggle(doc, range, IrcTextStyle.MONOSPACE)
                }
                FormatButton(null, R.string.chat_format_color, R.string.chat_format_color_help, Icons.Filled.FormatColorText, "chat_format_color", onColor)
                FormatButton(null, R.string.chat_format_clear, R.string.chat_format_clear_help, Icons.Filled.FormatClear, "chat_format_clear", onClear)
            }
        }
        if (onToggleExpanded != null || showFormatting || onUploadDraft != null) {
            ToolGroup(wash) {
                onToggleExpanded?.let { toggle ->
                    ToolButton(
                        label = stringResource(if (expanded) R.string.chat_composer_collapse_editor else R.string.chat_composer_expand_editor),
                        description = stringResource(if (expanded) R.string.chat_composer_collapse_help else R.string.chat_composer_expand_help),
                        icon = if (expanded) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen,
                        tag = "chat_composer_format_expand",
                        isSelected = expanded,
                        onClick = toggle,
                    )
                }
                if (showFormatting) {
                    ToolButton(
                        label = stringResource(R.string.chat_format_markdown),
                        description = stringResource(R.string.chat_format_markdown_help),
                        icon = Icons.AutoMirrored.Filled.TextSnippet,
                        tag = "chat_format_markdown",
                        enabled = allowed != null,
                    ) {
                        if (allowed != null) onMarkdown(document, TextRange(allowed.first, allowed.last + 1))
                    }
                }
                onUploadDraft?.let { upload ->
                    ToolButton(
                        label = stringResource(R.string.chat_composer_upload_draft),
                        description = stringResource(R.string.chat_composer_upload_draft_help),
                        icon = Icons.Filled.UploadFile,
                        tag = "chat_composer_upload_draft",
                        onClick = upload,
                    )
                }
            }
        }
    }
}
