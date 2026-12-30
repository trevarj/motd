package io.github.trevarj.motd.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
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
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import io.github.trevarj.motd.R
import io.github.trevarj.motd.data.prefs.EffectSurface
import io.github.trevarj.motd.irc.format.IrcEditorDocument
import io.github.trevarj.motd.irc.format.IrcTextStyle
import io.github.trevarj.motd.irc.proto.IrcIdentityRules
import io.github.trevarj.motd.ui.chat.messageFormattingRange
import io.github.trevarj.motd.ui.theme.LocalInputCornerStyle
import io.github.trevarj.motd.ui.theme.LocalSurfaceEffects
import io.github.trevarj.motd.ui.theme.MotdMotion
import io.github.trevarj.motd.ui.theme.UiIcon
import io.github.trevarj.motd.ui.theme.cornerRadius
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import io.github.trevarj.motd.ui.components.EmojiText as Text

class ComposerAiTools(
    val translate: (() -> Unit)? = null,
    val fix: (() -> Unit)? = null,
    val rewrite: (() -> Unit)? = null,
) {
    val hasActions: Boolean get() = translate != null || fix != null || rewrite != null
}

private val ToolboxSparkle by lazy(LazyThreadSafetyMode.NONE) {
    val builder = ImageVector.Builder("ToolboxSparkle", 24.dp, 24.dp, 24f, 24f)
    val ink = SolidColor(Color.Black)
    builder.addGroup(translationX = -0.5f, translationY = -1f)
    builder.path(stroke = ink, strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
        moveTo(5.3f, 9.6f)
        horizontalLineTo(18.7f)
        arcTo(2.3f, 2.3f, 0f, false, true, 21f, 11.9f)
        verticalLineTo(18.3f)
        arcTo(2.3f, 2.3f, 0f, false, true, 18.7f, 20.6f)
        horizontalLineTo(5.3f)
        arcTo(2.3f, 2.3f, 0f, false, true, 3f, 18.3f)
        verticalLineTo(11.9f)
        arcTo(2.3f, 2.3f, 0f, false, true, 5.3f, 9.6f)
        close()
        moveTo(8.2f, 9.6f)
        verticalLineTo(7.5f)
        arcTo(1.7f, 1.7f, 0f, false, true, 9.9f, 5.8f)
        horizontalLineTo(12.4f)
        arcTo(1.7f, 1.7f, 0f, false, true, 14.1f, 7.5f)
        verticalLineTo(9.6f)
        moveTo(3f, 14.2f)
        horizontalLineTo(21f)
        moveTo(12f, 12.8f)
        verticalLineTo(15.6f)
    }
    builder.path(fill = ink) {
        moveTo(19.4f, 1f)
        lineTo(20.35f, 3.45f)
        lineTo(22.8f, 4.4f)
        lineTo(20.35f, 5.35f)
        lineTo(19.4f, 7.8f)
        lineTo(18.45f, 5.35f)
        lineTo(16f, 4.4f)
        lineTo(18.45f, 3.45f)
        close()
    }
    builder.clearGroup()
    builder.build()
}

private val ToolsHeight = 68.dp
private val ToolsGap = 8.dp
private val ToolTarget = 48.dp
private val ToolSpacing = 4.dp
internal val ToolsRise = ToolsHeight + ToolsGap

internal class ComposerRibbonMotion(
    val reveal: State<Float>,
) {
    fun lift(density: Density): Int = with(density) { (ToolsRise.roundToPx() * reveal.value).roundToInt() }
}

internal val LocalComposerToolsRegion = staticCompositionLocalOf<PaddingValues?> { null }

internal class ComposerDockEditorState {
    var locksWidth by mutableStateOf(false)
    var usesHeader by mutableStateOf(false)
}

internal class ComposerJumpDock(
    val editor: ComposerDockEditorState,
    val reveal: State<Float>,
    val control: (@Composable () -> Unit)?,
)

internal val LocalComposerJumpDock = compositionLocalOf<ComposerJumpDock?> { null }

private val JumpDockGap = 8.dp
private val JumpDockWidth = 48.dp + JumpDockGap

internal fun Modifier.reserveComposerJumpLane(reveal: State<Float>?): Modifier =
    if (reveal == null) {
        this
    } else {
        layout { measurable, constraints ->
            val laneWidth = (JumpDockWidth.roundToPx() * reveal.value).roundToInt()
            val input = measurable.measure(constraints.offset(horizontal = -laneWidth))
            layout(constraints.constrainWidth(input.width + laneWidth), input.height) {
                input.placeRelative(0, 0)
            }
        }
    }

@Composable
internal fun ComposerInputBand(
    modifier: Modifier,
    jumpDock: ComposerJumpDock?,
    buttonBottomInset: Dp,
    content: @Composable BoxScope.() -> Unit,
) {
    if (jumpDock == null) {
        Box(modifier, content = content)
    } else {
        val reveal = jumpDock.reveal
        Box {
            Box(Modifier.reserveComposerJumpLane(reveal).then(modifier), content = content)
            jumpDock.control?.let { control ->
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = JumpDockGap, bottom = buttonBottomInset)
                        .clipToBounds()
                        .testTag("chat_composer_jump_dock"),
                ) {
                    Box(
                        Modifier.offset {
                            val laneWidth = JumpDockWidth.roundToPx()
                            IntOffset(laneWidth - (laneWidth * reveal.value).roundToInt(), 0)
                        },
                    ) { control() }
                }
            }
        }
    }
}

// The controls preceding the composer (typing, uploads, share review, etc.) rise together
// in placement only. The editor, host measurement and Scaffold's timeline inset never move.
@Composable
internal fun ComposerBottomHost(
    modifier: Modifier,
    topPadding: PaddingValues,
    jumpDock: ComposerJumpDock? = null,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalComposerToolsRegion provides topPadding, LocalComposerJumpDock provides jumpDock) {
        Layout(content, modifier) { children, constraints ->
            var height = 0
            var width = constraints.minWidth
            var ribbon: ComposerRibbonMotion? = null
            var editor = 0
            val rows =
                Array(children.size) { index ->
                    val child = children[index]
                    (child.layoutId as? ComposerRibbonMotion)?.let {
                        ribbon = it
                        editor = height
                    }
                    val remaining = if (constraints.hasBoundedHeight) constraints.maxHeight - height else Constraints.Infinity
                    child.measure(Constraints(maxWidth = constraints.maxWidth, maxHeight = remaining)).also {
                        width = maxOf(width, it.width)
                        height += it.height
                    }
                }
            layout(width, constraints.constrainHeight(height)) {
                val lift = if (editor == 0) 0 else ribbon?.lift(this@Layout) ?: 0
                var y = 0
                rows.forEach {
                    it.placeRelative(0, if (y < editor) y - lift else y)
                    y += it.height
                }
            }
        }
    }
}

// Apply the same editor limit open or closed, even for wrapped drafts in short windows.
// The host and the reply have already deducted their own heights from these constraints.
internal fun Modifier.toolsHeadroom(
    topPadding: PaddingValues,
    minimum: Dp,
): Modifier =
    layout { measurable, constraints ->
        val reserved = topPadding.calculateTopPadding() + ToolsRise
        val usable = (constraints.maxHeight - reserved.roundToPx()).coerceAtLeast(minimum.roundToPx())
        val editor = measurable.measure(constraints.copy(maxHeight = constraints.constrainHeight(usable)))
        layout(editor.width, editor.height) { editor.place(0, 0) }
    }

@Composable
internal fun BoxScope.ComposerRibbon(
    motion: ComposerRibbonMotion,
    open: Boolean,
    fill: Color,
    ink: Color,
    tools: @Composable (Modifier) -> Unit,
) {
    val shape = RoundedCornerShape(LocalInputCornerStyle.current.cornerRadius(20.dp, roundedRadius = 20.dp))
    val outline = LocalSurfaceEffects.current[EffectSurface.INPUT_BAR].opacityPercent != 0
    val layer = rememberGraphicsLayer()
    Layout(
        modifier = Modifier.matchParentSize().padding(horizontal = 4.dp),
        content = {
            val art =
                Modifier.drawWithContent {
                    if (open) layer.record { this@drawWithContent.drawContent() }
                    val fraction = motion.reveal.value
                    layer.alpha = fraction
                    translate(top = ToolsGap.toPx() * (1f - fraction)) { drawLayer(layer) }
                }
            if (open) {
                tools(
                    art
                        .effectSurface(EffectSurface.INPUT_BAR, fill, shape)
                        .then(if (outline) Modifier.border(0.8.dp, ink.copy(alpha = 0.14f), shape) else Modifier)
                        .clip(shape)
                        .testTag("chat_composer_tools_ribbon"),
                )
            } else {
                Spacer(art)
            }
        },
    ) { children, constraints ->
        val band =
            children.single().measure(
                if (open) {
                    Constraints(maxWidth = constraints.maxWidth, maxHeight = ToolsHeight.roundToPx())
                } else {
                    Constraints.fixed(minOf(constraints.maxWidth, layer.size.width), ToolsHeight.roundToPx())
                },
            )
        layout(constraints.maxWidth, constraints.maxHeight) {
            band.placeRelative(0, -ToolsRise.roundToPx())
        }
    }
}

internal fun composerFormattingRange(
    text: String,
    commandAware: Boolean,
    identityRules: IrcIdentityRules,
): IntRange? = if (commandAware) messageFormattingRange(text, identityRules) else text.indices

@Composable
private fun ToolRibbonArrow(
    scroll: ScrollState,
    later: Boolean,
    available: Boolean,
    reveal: State<Float>,
    lane: Int,
    step: Int,
    tint: Color,
) {
    val modifier = Modifier.size(ToolTarget).graphicsLayer { alpha = ((reveal.value - 0.4f) / 0.6f).coerceIn(0f, 1f) }
    val icon = Icons.AutoMirrored.Filled.KeyboardArrowRight
    val facing = Modifier.rotate(if (later) 0f else 180f)
    val revealed by remember(reveal) { derivedStateOf { reveal.value >= 1f } }
    if (available && revealed) {
        val scope = rememberCoroutineScope()
        PressIconButton(
            modifier = modifier.testTag(if (later) "chat_composer_tools_later" else "chat_composer_tools_earlier"),
            onClick = {
                scope.launch {
                    val position = scroll.value
                    val slots = ((scroll.viewportSize - 2 * lane) / step).coerceIn(1, 4)
                    val slot =
                        if (later) {
                            position / step + slots
                        } else {
                            (position - 1).coerceAtLeast(0) / step - slots + 1
                        }
                    scroll.animateScrollTo((slot * step).coerceIn(0, scroll.maxValue))
                }
            },
        ) { face ->
            UiIcon(
                icon,
                stringResource(if (later) R.string.chat_composer_tools_later else R.string.chat_composer_tools_earlier),
                modifier = face.then(facing),
                tint = tint,
            )
        }
    } else {
        Box(modifier, contentAlignment = Alignment.Center) {
            UiIcon(icon, null, modifier = facing, tint = tint)
        }
    }
}

private fun Modifier.toolStripViewport(
    lane: Int,
    earlier: State<Float>,
    later: State<Float>,
): Modifier =
    layout { clipped, constraints ->
        val start = (lane * earlier.value).roundToInt()
        val end = (lane * later.value).roundToInt()
        val viewport = clipped.measure(constraints.offset(horizontal = -(start + end)))
        layout(constraints.constrainWidth(viewport.width + start + end), viewport.height) {
            viewport.placeRelative(start, 0)
        }
    }.clipToBounds()
        .testTag("chat_composer_format_toolbar")
        .layout { tools, constraints ->
            val start = (lane * earlier.value).roundToInt()
            val end = (lane * later.value).roundToInt()
            val row = tools.measure(constraints.offset(horizontal = start + end))
            layout(constraints.constrainWidth(row.width - start - end), row.height) {
                row.placeRelative(-start, 0)
            }
        }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ComposerToolStrip(
    modifier: Modifier,
    active: Boolean,
    ribbon: Boolean,
    scroll: ScrollState,
    accent: Color,
    content: @Composable RowScope.() -> Unit,
) {
    val density = LocalDensity.current
    val lane = with(density) { ToolTarget.roundToPx() }
    val step = lane + with(density) { ToolSpacing.roundToPx() }
    val hasRoom = active && scroll.viewportSize >= 3 * lane
    val earlier = hasRoom && scroll.canScrollBackward
    val later = hasRoom && scroll.canScrollForward
    val startReveal = animateFloatAsState(if (earlier) 1f else 0f, MotdMotion.microFadeIn, label = "earlier tools")
    val endReveal = animateFloatAsState(if (later) 1f else 0f, MotdMotion.microFadeIn, label = "later tools")
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val baseBringIntoView = LocalBringIntoViewSpec.current
    val bringIntoView =
        remember(baseBringIntoView, scroll, lane, rtl) {
            object : BringIntoViewSpec {
                override fun calculateScrollDistance(
                    offset: Float,
                    size: Float,
                    containerSize: Float,
                ): Float {
                    val showArrows = scroll.viewportSize >= 3 * lane
                    val start = if (showArrows && scroll.canScrollBackward) lane else 0
                    val end = if (showArrows && scroll.canScrollForward) lane else 0
                    val leading = if (rtl) end else start
                    return baseBringIntoView.calculateScrollDistance(offset - leading, size, containerSize - start - end)
                }
            }
        }

    Layout(
        modifier =
            modifier
                .then(if (active) Modifier else Modifier.clearAndSetSemantics { hideFromAccessibility() })
                .then(if (ribbon) Modifier.height(ToolsHeight) else Modifier.fillMaxWidth()),
        content = {
            CompositionLocalProvider(LocalBringIntoViewSpec provides bringIntoView) {
                Row(
                    modifier =
                        Modifier
                            .toolStripViewport(lane, startReveal, endReveal)
                            .horizontalScroll(scroll, enabled = active)
                            .padding(horizontal = 8.dp, vertical = if (ribbon) 0.dp else 4.dp),
                    horizontalArrangement = if (ribbon) Arrangement.spacedBy(ToolSpacing) else Arrangement.Start,
                    verticalAlignment = Alignment.CenterVertically,
                    content = content,
                )
            }
            ToolRibbonArrow(scroll, later = false, earlier, startReveal, lane, step, accent)
            ToolRibbonArrow(scroll, later = true, later, endReveal, lane, step, accent)
        },
    ) { children, constraints ->
        val row = children[0].measure(constraints)
        val arrowConstraints = Constraints.fixed(lane, lane)
        val back = children[1].measure(arrowConstraints)
        val next = children[2].measure(arrowConstraints)
        layout(row.width, row.height) {
            val top = (row.height - lane) / 2
            row.placeRelative(0, 0)
            back.placeRelative(0, top)
            next.placeRelative(row.width - lane, top)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ComposerToolsToolbar(
    active: Boolean,
    ribbon: Boolean,
    modifier: Modifier,
    mainScroll: ScrollState,
    value: TextFieldValue,
    document: IrcEditorDocument,
    showEmoji: Boolean,
    showFormatting: Boolean,
    commandAware: Boolean,
    identityRules: IrcIdentityRules,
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
    val scroll = if (showAi) rememberScrollState() else mainScroll
    val haptics = LocalHapticFeedback.current
    val wash = contentColor.copy(alpha = 0.065f)
    val accentWash = accent.copy(alpha = 0.13f)

    @Composable
    fun RowScope.ToolGroup(
        first: Boolean,
        tint: Color = wash,
        content: @Composable RowScope.() -> Unit,
    ) {
        if (ribbon) {
            content()
        } else {
            if (!first) Spacer(Modifier.width(8.dp))
            Row(
                modifier = Modifier.background(tint, CircleShape),
                horizontalArrangement = Arrangement.spacedBy(ToolSpacing),
                verticalAlignment = Alignment.CenterVertically,
                content = content,
            )
        }
    }

    ComposerToolStrip(modifier, active, ribbon, scroll, accent) {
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
                        .pressClickable(enabled = active, role = Role.Button) {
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
            ToolGroup(first = true) {
                PressIconButton(
                    onClick = { if (active) onBack() },
                    enabled = active,
                    modifier = Modifier.size(48.dp).testTag("chat_composer_ai_back"),
                ) { face ->
                    UiIcon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back), modifier = face, tint = contentColor)
                }
            }
            ToolGroup(first = false, tint = accentWash) {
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
            return@ComposerToolStrip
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
                val primary = MaterialTheme.colorScheme.primary
                val fill = if (isSelected) primary else Color.Transparent
                val ink = if (isSelected) MaterialTheme.colorScheme.onPrimary else contentColor
                PressIconButton(
                    onClick = {
                        if (active && enabled) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onClick()
                        }
                    },
                    enabled = active && enabled,
                    modifier =
                        Modifier
                            .size(48.dp)
                            .testTag(tag)
                            .semantics { selected = isSelected },
                    colors =
                        IconButtonDefaults.iconButtonColors(
                            containerColor = fill,
                            contentColor = ink,
                            disabledContainerColor = fill,
                            disabledContentColor = if (enabled) ink else contentColor.copy(alpha = 0.38f),
                        ),
                ) { face ->
                    UiIcon(icon, contentDescription = label, modifier = face)
                }
            }
        }

        val leading = onCallInvite != null || showEmoji || onAttachment != null
        if (leading) {
            ToolGroup(first = true) {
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
            ToolGroup(first = !leading, tint = accentWash) {
                PressIconButton(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onShowAi()
                    },
                    enabled = active,
                    modifier = Modifier.size(48.dp).testTag("chat_composer_toolbar_ai"),
                ) { face ->
                    UiIcon(rememberVectorPainter(ToolboxSparkle), stringResource(R.string.chat_composer_ai_tools), face.size(24.dp), tint = if (ribbon) accent else contentColor)
                }
            }
        }

        val allowed = if (showFormatting) composerFormattingRange(value.text, commandAware, identityRules) else null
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
            ToolGroup(first = !leading && aiTools == null) {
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
            ToolGroup(first = !leading && aiTools == null && !showFormatting) {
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
