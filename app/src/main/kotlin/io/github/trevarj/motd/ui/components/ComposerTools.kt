package io.github.trevarj.motd.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.layoutId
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
import io.github.trevarj.motd.ui.chat.messageFormattingRange
import io.github.trevarj.motd.ui.theme.LocalInputCornerStyle
import io.github.trevarj.motd.ui.theme.LocalSurfaceEffects
import io.github.trevarj.motd.ui.theme.MotdMotion
import io.github.trevarj.motd.ui.theme.UiIcon
import io.github.trevarj.motd.ui.theme.cornerRadius
import kotlin.math.roundToInt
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

private val ToolsHeight = 60.dp
private val ToolsGap = 8.dp
internal val ToolsRise = ToolsHeight + ToolsGap

internal class ComposerShoulder(
    val reveal: State<Float>,
) {
    var seat by mutableFloatStateOf(0f)
    var railWidth by mutableIntStateOf(0)

    fun lift(density: Density): Int = with(density) { (ToolsRise.roundToPx() * reveal.value).roundToInt() }
}

internal val LocalComposerToolsRegion = staticCompositionLocalOf<PaddingValues?> { null }

internal class ComposerDockEditorState {
    var locksWidth by mutableStateOf(false)
    var usesHeader by mutableStateOf(false)
}

internal class ComposerJumpDock(
    val editor: ComposerDockEditorState,
    val reserveLane: Boolean,
    val control: (@Composable () -> Unit)?,
)

internal val LocalComposerJumpDock = compositionLocalOf<ComposerJumpDock?> { null }

private val JumpDockGap = 8.dp
private val JumpDockWidth = 48.dp + JumpDockGap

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
        val reveal =
            animateFloatAsState(
                targetValue = if (jumpDock.reserveLane) 1f else 0f,
                animationSpec = MotdMotion.microFadeIn,
                label = "composer jump lane",
            )
        Box {
            Box(
                Modifier
                    .layout { measurable, constraints ->
                        val laneWidth = (JumpDockWidth.roundToPx() * reveal.value).roundToInt()
                        val input = measurable.measure(constraints.offset(horizontal = -laneWidth))
                        layout(constraints.constrainWidth(input.width + laneWidth), input.height) {
                            input.placeRelative(0, 0)
                        }
                    }.then(modifier),
                content = content,
            )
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
            var shoulder: ComposerShoulder? = null
            var editor = 0
            val rows =
                Array(children.size) { index ->
                    val child = children[index]
                    (child.layoutId as? ComposerShoulder)?.let {
                        shoulder = it
                        editor = height
                    }
                    val remaining = if (constraints.hasBoundedHeight) constraints.maxHeight - height else Constraints.Infinity
                    child.measure(Constraints(maxWidth = constraints.maxWidth, maxHeight = remaining)).also {
                        width = maxOf(width, it.width)
                        height += it.height
                    }
                }
            layout(width, constraints.constrainHeight(height)) {
                val lift = if (editor == 0) 0 else shoulder?.lift(this@Layout) ?: 0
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

private fun shoulderWidth(fraction: Float) = fraction * (2f - fraction)

// One clockwise contour. The two sides of the waist end tangent to the adjoining
// surfaces. In particular there is no editor top edge underneath the join.
private fun Path.shoulderOutline(
    width: Float,
    height: Float,
    top: Float,
    gap: Float,
    radius: Float,
    railRadius: Float,
    halfNeck: Float,
    seat: Float,
    railWidth: Float,
    fraction: Float,
    rtl: Boolean,
) {
    fun x(logical: Float) = if (rtl) width - logical else logical

    rewind()
    val spread = shoulderWidth(fraction)
    val left = seat * (1f - spread)
    val right = left + railWidth * spread
    val upper = top * (1f - fraction)
    val lower = top - gap * fraction
    val middle = (lower + top) / 2f
    val neckStart = seat - halfNeck * fraction
    val neckEnd = seat + halfNeck * fraction
    val r = minOf(railRadius, (lower - upper) / 2f, right - neckEnd - gap * fraction / 2f)
    val bend = minOf(gap * fraction, right - neckEnd - r)
    val k = 0.5522848f // cubic quarter circle
    moveTo(x(neckStart), middle)
    if (left + r + bend < neckStart) {
        cubicTo(x(neckStart), lower, x(neckStart - bend / 2f), lower, x(neckStart - bend), lower)
        lineTo(x(left + r), lower)
        cubicTo(x(left + r * (1 - k)), lower, x(left), lower - r * (1 - k), x(left), lower - r)
    } else {
        cubicTo(x(neckStart), lower - r * 0.1f, x(left), lower - r * 0.25f, x(left), lower - r)
    }
    lineTo(x(left), upper + r)
    cubicTo(x(left), upper + r * (1 - k), x(left + r * (1 - k)), upper, x(left + r), upper)
    lineTo(x(right - r), upper)
    cubicTo(x(right - r * (1 - k)), upper, x(right), upper + r * (1 - k), x(right), upper + r)
    lineTo(x(right), lower - r)
    cubicTo(x(right), lower - r * (1 - k), x(right - r * (1 - k)), lower, x(right - r), lower)
    lineTo(x(neckEnd + bend), lower)
    cubicTo(x(neckEnd + bend / 2f), lower, x(neckEnd), lower, x(neckEnd), middle)
    cubicTo(x(neckEnd), top, x(neckEnd + bend / 2f), top, x(neckEnd + bend), top)
    val inset = radius * (1 - k)
    lineTo(x(width - radius), top)
    cubicTo(x(width - inset), top, x(width), top + inset, x(width), top + radius)
    lineTo(x(width), height - radius)
    cubicTo(x(width), height - inset, x(width - inset), height, x(width - radius), height)
    lineTo(x(radius), height)
    cubicTo(x(inset), height, x(0f), height - inset, x(0f), height - radius)
    lineTo(x(0f), top + radius)
    if (radius + bend < neckStart) {
        cubicTo(x(0f), top + inset, x(inset), top, x(radius), top)
        lineTo(x(neckStart - bend), top)
        cubicTo(x(neckStart - bend / 2f), top, x(neckStart), top, x(neckStart), middle)
    } else {
        cubicTo(x(0f), top + inset, x(neckStart), top + radius * 0.1f * fraction, x(neckStart), middle)
    }
    close()
}

@Composable
internal fun BoxScope.ToolsShoulder(
    shoulder: ComposerShoulder,
    open: Boolean,
    fill: Color,
    ink: Color,
    pillRadius: Dp,
    tools: @Composable (Modifier) -> Unit,
) {
    val railRadius = LocalInputCornerStyle.current.cornerRadius(22.dp, roundedRadius = 22.dp)
    val outline = LocalSurfaceEffects.current[EffectSurface.INPUT_BAR].opacityPercent != 0
    // Record the *live* toolbar, not a second set of controls. On dismissal the nodes
    // leave immediately; only their last drawing can follow the retracting surface.
    val layer = rememberGraphicsLayer()
    Layout(
        modifier = Modifier.matchParentSize().testTag("chat_composer_pill"),
        content = {
            Spacer(
                Modifier
                    .drawWithCache {
                        val mask = Path()
                        val stroke = Stroke(width = 0.8.dp.toPx(), join = StrokeJoin.Round)
                        val top = ToolsRise.roundToPx().toFloat()
                        val radius = minOf(pillRadius.toPx(), (size.height - top) / 2f, size.width / 2f)
                        val rtl = layoutDirection == LayoutDirection.Rtl
                        onDrawWithContent {
                            val p = shoulder.reveal.value
                            mask.shoulderOutline(
                                width = size.width,
                                height = size.height,
                                top = top,
                                gap = ToolsGap.toPx(),
                                radius = radius,
                                railRadius = railRadius.toPx(),
                                halfNeck = 12.dp.toPx(),
                                seat = shoulder.seat,
                                railWidth = shoulder.railWidth.toFloat(),
                                fraction = p,
                                rtl = rtl,
                            )
                            clipPath(mask) { this@onDrawWithContent.drawContent() }
                            if (outline) drawPath(mask, ink.copy(alpha = 0.14f * p), style = stroke)
                        }
                    }.effectSurface(EffectSurface.INPUT_BAR, fill),
            )
            val art =
                Modifier.drawWithContent {
                    if (open) layer.record { this@drawWithContent.drawContent() }
                    val p = shoulder.reveal.value
                    val seat = if (layoutDirection == LayoutDirection.Ltr) shoulder.seat else size.width - shoulder.seat
                    layer.alpha = p
                    scale(shoulderWidth(p), p, pivot = Offset(seat, ToolsRise.roundToPx().toFloat())) {
                        drawLayer(layer)
                    }
                }
            if (open) tools(art.clip(RoundedCornerShape(railRadius))) else Spacer(art)
        },
    ) { children, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val rise = ToolsRise.roundToPx()
        val plate = children[0].measure(Constraints.fixed(width, height + rise))
        val rail =
            children[1].measure(
                if (open) Constraints(maxWidth = width) else Constraints.fixed(minOf(width, layer.size.width), ToolsHeight.roundToPx()),
            )
        layout(width, height) {
            shoulder.railWidth = rail.width
            plate.place(0, -rise)
            rail.placeRelative(0, -rise)
        }
    }
}

internal fun composerFormattingRange(
    text: String,
    commandAware: Boolean,
): IntRange? = if (commandAware) messageFormattingRange(text) else text.indices

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ComposerToolsToolbar(
    active: Boolean,
    shoulder: Boolean,
    modifier: Modifier,
    mainScroll: ScrollState,
    value: TextFieldValue,
    document: IrcEditorDocument,
    showEmoji: Boolean,
    showFormatting: Boolean,
    commandAware: Boolean,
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
        if (!first) Spacer(Modifier.width(8.dp))
        Row(
            modifier = Modifier.background(tint, CircleShape),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }

    Row(
        modifier =
            modifier
                .then(if (active) Modifier else Modifier.clearAndSetSemantics { hideFromAccessibility() })
                .then(if (shoulder) Modifier.height(ToolsHeight) else Modifier.fillMaxWidth())
                .drawWithContent {
                    drawContent()
                    val overflow = scroll.maxValue
                    val inset = if (shoulder) 20.dp.toPx() else 8.dp.toPx()
                    val trackWidth = size.width - 2f * inset
                    if (!active || overflow == 0 || overflow == Int.MAX_VALUE || trackWidth <= 0f) return@drawWithContent

                    val thickness = 1.dp.toPx()
                    val y = size.height - if (shoulder) 3.dp.toPx() else 2.dp.toPx()
                    val thumbWidth = (trackWidth * size.width / (size.width + overflow)).coerceAtLeast(12.dp.toPx()).coerceAtMost(trackWidth)
                    val progress = scroll.value.toFloat() / overflow
                    val offset = if (layoutDirection == LayoutDirection.Rtl) 1f - progress else progress
                    val start = inset + (trackWidth - thumbWidth) * offset
                    drawLine(contentColor.copy(alpha = 0.13f), Offset(inset, y), Offset(size.width - inset, y), thickness, StrokeCap.Round)
                    drawLine(contentColor.copy(alpha = 0.50f), Offset(start, y), Offset(start + thumbWidth, y), thickness, StrokeCap.Round)
                }.horizontalScroll(scroll, enabled = active)
                .padding(horizontal = 8.dp, vertical = if (shoulder) 0.dp else 4.dp)
                .testTag("chat_composer_format_toolbar"),
        verticalAlignment = Alignment.CenterVertically,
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
            ToolGroup(first = true) {
                IconButton(
                    onClick = { if (active) onBack() },
                    enabled = active,
                    modifier = Modifier.size(48.dp).testTag("chat_composer_ai_back"),
                ) {
                    UiIcon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back), tint = contentColor)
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
                val primary = MaterialTheme.colorScheme.primary
                val fill = if (isSelected) primary else Color.Transparent
                val ink = if (isSelected) MaterialTheme.colorScheme.onPrimary else contentColor
                IconButton(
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
                ) {
                    UiIcon(icon, contentDescription = label)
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
                IconButton(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onShowAi()
                    },
                    enabled = active,
                    modifier = Modifier.size(48.dp).testTag("chat_composer_toolbar_ai"),
                ) {
                    UiIcon(rememberVectorPainter(CircuitAi), stringResource(R.string.chat_composer_ai_tools), Modifier.size(24.dp), tint = contentColor)
                }
            }
        }

        val allowed = if (showFormatting) composerFormattingRange(value.text, commandAware) else null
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
