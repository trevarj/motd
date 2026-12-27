package io.github.trevarj.motd.ui.components

import android.net.Uri
import android.os.Build
import android.view.KeyEvent
import android.view.ViewTreeObserver
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.content.consume
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.focusable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.contextmenu.builder.item
import androidx.compose.foundation.text.contextmenu.modifier.appendTextContextMenuComponents
import androidx.compose.foundation.text.contextmenu.modifier.filterTextContextMenuComponents
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalAbsoluteTonalElevation
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onLayoutRectChanged
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.focused
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.trevarj.motd.R
import io.github.trevarj.motd.audio.VoiceInputMode
import io.github.trevarj.motd.data.emoji.EmojiDataset
import io.github.trevarj.motd.data.emoji.EmojiSequenceCatalog
import io.github.trevarj.motd.data.prefs.ComposerCaretTrailStyle
import io.github.trevarj.motd.data.prefs.ComposerStyle
import io.github.trevarj.motd.data.prefs.EffectSurface
import io.github.trevarj.motd.data.prefs.UiIconSet
import io.github.trevarj.motd.irc.format.IrcColor
import io.github.trevarj.motd.irc.format.IrcEditorDocument
import io.github.trevarj.motd.irc.format.IrcFormatState
import io.github.trevarj.motd.irc.format.IrcTextStyle
import io.github.trevarj.motd.irc.format.containsIrcFormatting
import io.github.trevarj.motd.irc.format.parseIrcFormatting
import io.github.trevarj.motd.irc.format.plainIrcText
import io.github.trevarj.motd.irc.format.readableForeground
import io.github.trevarj.motd.irc.proto.IrcIdentityRules
import io.github.trevarj.motd.ui.chat.COMMAND_HINTS
import io.github.trevarj.motd.ui.chat.EmojiSearchEntry
import io.github.trevarj.motd.ui.chat.LocalSendTravel
import io.github.trevarj.motd.ui.chat.VoiceRecordingUi
import io.github.trevarj.motd.ui.chat.applyPick
import io.github.trevarj.motd.ui.chat.emojiSearchEntries
import io.github.trevarj.motd.ui.chat.insertDictation
import io.github.trevarj.motd.ui.chat.remainingCommandParameters
import io.github.trevarj.motd.ui.chat.searchEmojis
import io.github.trevarj.motd.ui.theme.LocalAdjustPaletteReadability
import io.github.trevarj.motd.ui.theme.LocalComfortableBubbleColors
import io.github.trevarj.motd.ui.theme.LocalEmojiRenderer
import io.github.trevarj.motd.ui.theme.LocalEmojiSequenceCatalog
import io.github.trevarj.motd.ui.theme.LocalInputCornerStyle
import io.github.trevarj.motd.ui.theme.LocalNickColors
import io.github.trevarj.motd.ui.theme.LocalSurfaceEffects
import io.github.trevarj.motd.ui.theme.LocalUiIconSet
import io.github.trevarj.motd.ui.theme.MotdMotion
import io.github.trevarj.motd.ui.theme.MotdShapes
import io.github.trevarj.motd.ui.theme.MotdTheme
import io.github.trevarj.motd.ui.theme.SheetSystemBars
import io.github.trevarj.motd.ui.theme.backingAlpha
import io.github.trevarj.motd.ui.theme.contrastRatio
import io.github.trevarj.motd.ui.theme.cornerRadius
import io.github.trevarj.motd.ui.theme.ensureContrast
import io.github.trevarj.motd.ui.theme.readableForeground
import io.github.trevarj.motd.ui.theme.readableSelectionColors
import io.github.trevarj.motd.ui.theme.readableTextButtonColors
import io.github.trevarj.motd.ui.theme.readingInk
import io.github.trevarj.motd.ui.theme.revealOnChange
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.ceil
import kotlin.math.roundToInt
import android.graphics.Rect as AndroidRect
import androidx.compose.foundation.lazy.items as lazyItems
import io.github.trevarj.motd.ui.components.EffectModalBottomSheet as ModalBottomSheet
import io.github.trevarj.motd.ui.components.EmojiText as Text
import io.github.trevarj.motd.ui.theme.UiIcon as Icon

data class ComposerReply(
    val sender: String,
    val text: String,
)

data class ComposerDictationActions(
    val onStart: () -> Boolean,
    val onStop: () -> Unit,
    val onCancel: () -> Unit,
    val listening: Boolean,
    val finishing: Boolean,
    val provisionalText: String = "",
    val onSwitchToVoice: (() -> Unit)? = null,
    val preview: TextFieldValue? = null,
    val releasingForVoice: Boolean = false,
)

private val ComposerDictationActions.active: Boolean
    get() = listening || finishing

internal enum class ComposerPanel { NONE, AUTOCOMPLETE, EMOJI }

internal fun composerPanel(
    showEmoji: Boolean,
    hasAutocomplete: Boolean,
): ComposerPanel =
    when {
        showEmoji -> ComposerPanel.EMOJI
        hasAutocomplete -> ComposerPanel.AUTOCOMPLETE
        else -> ComposerPanel.NONE
    }

internal fun composerToolsAvailable(
    showEmojiTool: Boolean,
    showFormattingTools: Boolean,
    ircFormattingEnabled: Boolean,
): Boolean = showEmojiTool || (showFormattingTools && ircFormattingEnabled)

internal fun composerToolsRotation(reveal: Float): Float = 45f * reveal

/** The received-message choice also paints the chat composer; Default remains the secondary role. */
internal fun composerContainerColor(
    receivedBubbleColor: Color?,
    defaultColor: Color,
): Color = receivedBubbleColor ?: defaultColor

internal class ComposerSurface(
    val tint: Color,
    val fill: Color,
    val background: Color,
    val ink: Color,
)

@Composable
private fun composerTextColor(
    background: Color,
    explicitFill: Boolean,
): Color {
    val seed = readingInk(MaterialTheme.colorScheme)
    if (!LocalAdjustPaletteReadability.current && !explicitFill) return seed
    return remember(seed, background) { ensureContrast(seed, listOf(background), MESSAGE_TEXT_CONTRAST) }
}

@Composable
internal fun composerSurface(received: Color?): ComposerSurface {
    val scheme = MaterialTheme.colorScheme
    val effects = LocalSurfaceEffects.current
    val tint = composerContainerColor(received, scheme.secondaryContainer)
    val alpha = backingAlpha(effects[EffectSurface.INPUT_BAR].opacityPercent.coerceIn(0, 100) / 100f, effects.enabled)
    val fill = tint.copy(alpha = alpha)
    val background = if (alpha == 1f) fill else fill.compositeOver(scheme.background)
    val ink = composerTextColor(background, received != null)
    return remember(tint, fill, background, ink) { ComposerSurface(tint, fill, background, ink) }
}

private fun composerSelectionBackground(
    foreground: Color,
    background: Color,
    accent: Color,
): Color {
    val oppositeInk = if (foreground.luminance() < 0.5f) Color.White else Color.Black
    for (alpha in listOf(0.4f, 0.32f, 0.24f, 0.16f)) {
        val candidates =
            listOf(accent, oppositeInk)
                .distinct()
                .map { it.copy(alpha = alpha) }
                .filter { tint -> contrastRatio(foreground, tint.compositeOver(background)) >= 4.5 }
        candidates.maxByOrNull { tint -> contrastRatio(tint.compositeOver(background), background) }?.let { return it }
    }
    return Color.Transparent
}

private val AutocompleteVerticalPadding = 4.dp

internal fun autocompletePopupPosition(
    anchorBounds: IntRect,
    popupContentSize: IntSize,
    layoutDirection: LayoutDirection,
): IntOffset =
    IntOffset(
        x =
            if (layoutDirection == LayoutDirection.Ltr) {
                anchorBounds.left
            } else {
                anchorBounds.right - popupContentSize.width
            },
        y = anchorBounds.top - popupContentSize.height,
    )

private object AutocompletePopupPositionProvider : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset = autocompletePopupPosition(anchorBounds, popupContentSize, layoutDirection)
}

/**
 * The picker has two visual phases. While [OPEN], it fills the space released by the IME. While
 * [RESTORING_IME], that same space shrinks as the IME returns, so the composer row stays put.
 */
internal enum class EmojiPickerPhase { OPEN, RESTORING_IME }

internal data class EmojiPickerSession(
    val capturedImeHeightPx: Int,
    val restoresKeyboard: Boolean,
    val phase: EmojiPickerPhase = EmojiPickerPhase.OPEN,
)

internal fun openEmojiPickerSession(
    imeHeightPx: Int,
    lastVisibleImeHeightPx: Int,
    inputFocused: Boolean,
    compactPickerHeightPx: Int,
): EmojiPickerSession {
    val visibleImeHeightPx = imeHeightPx.coerceAtLeast(0)
    val rememberedImeHeightPx = lastVisibleImeHeightPx.coerceAtLeast(0)
    val replacesKeyboard = visibleImeHeightPx > 0 || inputFocused && rememberedImeHeightPx > 0
    return EmojiPickerSession(
        capturedImeHeightPx =
            when {
                replacesKeyboard -> maxOf(visibleImeHeightPx, rememberedImeHeightPx)
                else -> compactPickerHeightPx.coerceAtLeast(0)
            },
        restoresKeyboard = replacesKeyboard,
    )
}

internal fun closeEmojiPickerSession(session: EmojiPickerSession): EmojiPickerSession? = if (session.restoresKeyboard) session.copy(phase = EmojiPickerPhase.RESTORING_IME) else null

internal fun reopenEmojiPickerSession(session: EmojiPickerSession): EmojiPickerSession = session.copy(phase = EmojiPickerPhase.OPEN)

/**
 * As the consumed IME inset falls, this complementary height grows by the same amount, keeping the
 * input row stable throughout the keyboard-to-picker handoff.
 */
internal fun emojiPickerReplacementHeight(
    capturedImeHeightPx: Int,
    currentImeHeightPx: Int,
): Int = (capturedImeHeightPx.coerceAtLeast(0) - currentImeHeightPx.coerceAtLeast(0)).coerceAtLeast(0)

/**
 * The composer's ancestor consumes the navigation-bar inset before applying `imePadding()`, so only
 * the part of the keyboard above the navigation bar actually moves the input row. Sampling this in
 * the measure phase — the same phase `imePadding()` reads in — is what keeps
 * `imePadding + panel height == captured` on every frame of the IME animation.
 */
internal fun imeContentHeightPx(
    imeBottomPx: Int,
    navigationBarsBottomPx: Int,
): Int = (imeBottomPx - navigationBarsBottomPx).coerceAtLeast(0)

/**
 * Follows the animated IME inset outside composition. Heights are snapshot-backed so the restore
 * handoff can await them without depending on a recomposition that may legitimately be skipped.
 *
 * [lastVisibleImeHeightPx] deliberately tracks the last height the keyboard actually *rested* at
 * rather than the largest one ever seen: rotation, a keyboard switch or a suggestion strip all make
 * the resting height shrink, and capturing a stale maximum leaves the panel with residual height.
 */
internal class ImeInsetTracker(
    private val settledFrameCount: Int = IME_SETTLED_FRAME_COUNT,
) {
    var currentImeHeightPx by mutableIntStateOf(0)
        private set

    var lastVisibleImeHeightPx by mutableIntStateOf(0)
        private set

    /** Bumped whenever a height settles, so a restore can await the *next* settle specifically. */
    var settleGeneration by mutableIntStateOf(0)
        private set

    private var candidateHeightPx = 0
    private var stableFrames by mutableIntStateOf(settledFrameCount)

    /** True once the current height has held still long enough to count as a resting position. */
    val settled: Boolean get() = stableFrames >= settledFrameCount

    fun update(currentHeightPx: Int): Int {
        val heightPx = currentHeightPx.coerceAtLeast(0)
        currentImeHeightPx = heightPx
        if (heightPx != candidateHeightPx) {
            candidateHeightPx = heightPx
            stableFrames = 1
            return heightPx
        }
        if (stableFrames < settledFrameCount) {
            stableFrames++
            if (stableFrames == settledFrameCount) {
                if (heightPx > 0) lastVisibleImeHeightPx = heightPx
                settleGeneration++
            }
        }
        return heightPx
    }
}

private const val EMOJI_IME_RESTORE_TIMEOUT_MILLIS = 1_500L
private const val IME_RETURN_GRACE_MILLIS = 500L
private const val IME_SETTLED_FRAME_COUNT = 3
private const val IME_FOLLOW_FRAME_LIMIT = 240
private val COMPACT_EMOJI_PICKER_HEIGHT = 250.dp

private val LocalAutocompleteCanPick = staticCompositionLocalOf<(() -> Boolean)?> { null }

private data class NativeEditorSnapshot(
    val text: String,
    val selection: TextRange,
    val installRevision: Long,
)

private class CompletionCycle(
    val original: TextFieldValue,
    val candidates: List<String>,
    val emojis: List<EmojiSearchEntry>,
    val emojiDocument: IrcEditorDocument?,
    val source: Any?,
    val index: Int,
    val applied: TextFieldValue,
)

private class ComposerAutocompleteContent(
    val panel: @Composable () -> Unit,
    val canPick: () -> Boolean,
)

@Composable
internal fun Modifier.composerAutocompleteClick(onClick: () -> Unit): Modifier {
    val canPick = LocalAutocompleteCanPick.current
    return if (canPick == null) {
        clickable(onClick = onClick)
    } else if (canPick()) {
        clickable { if (canPick()) onClick() }
    } else {
        semantics { hideFromAccessibility() }
    }
}

/** Chat composer with a stable editor and separate primary send action. */
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun Composer(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    onSend: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    sendEnabled: Boolean = true,
    reply: ComposerReply? = null,
    replyVisible: Boolean = reply != null,
    replyWarning: String? = null,
    onCancelReply: () -> Unit = {},
    placeholder: String = stringResource(R.string.chat_composer_placeholder),
    showEmojiTool: Boolean = true,
    showFormattingTools: Boolean = true,
    onAttachment: (() -> Unit)? = null,
    onImageContent: ((Uri, String) -> Boolean)? = null,
    onUploadDraft: (() -> Unit)? = onAttachment,
    voiceEnabled: Boolean = false,
    voiceRecording: VoiceRecordingUi? = null,
    onVoiceHoldStart: () -> Unit = {},
    onVoiceAccessibilityStart: () -> Unit = {},
    onVoiceHoldStop: () -> Unit = {},
    onVoiceHoldCancel: () -> Unit = {},
    onVoiceLock: () -> Unit = {},
    // Test seam only. Production leaves this null so the panel samples the real window insets in the
    // measure phase, in lock-step with the ancestor `imePadding()`; a composition-phase value would
    // always trail measure by one frame of keyboard travel and resize the timeline viewport.
    imeHeightPx: Int? = null,
    // Test seams for the field inset and painted text geometry.
    onFieldPositioned: ((Rect) -> Unit)? = null,
    onFieldTextPositioned: ((Offset) -> Unit)? = null,
    autocomplete: List<String> = emptyList(),
    completionNetworkId: Long? = null,
    completionSource: Any? = null,
    onAutocompletePick: (TextFieldValue) -> Unit = onValueChange,
    keyboardShortcutsEnabled: Boolean = true,
    onKeyboardOverlayChanged: (Boolean) -> Unit = {},
    knownNicks: Set<String> = emptySet(),
    identityRules: IrcIdentityRules = IrcIdentityRules(),
    ircFormattingEnabled: Boolean = false,
    composerStyle: ComposerStyle = ComposerStyle.COMFORTABLE,
    currentNick: String? = null,
    onSchedule: (() -> Unit)? = null,
    commandContextIsChannel: Boolean? = true,
    caretTrailStyle: ComposerCaretTrailStyle? = null,
    focusOnEnter: Boolean = false,
    onCallInvite: (() -> Unit)? = null,
    dictation: ComposerDictationActions? = null,
    voiceInputMode: VoiceInputMode = VoiceInputMode.MESSAGE,
    aiTools: ComposerAiTools? = null,
    offerAiTools: Any? = null,
    leadingAction: (@Composable (restoreEditor: () -> Unit) -> Unit)? = null,
    focusRequester: FocusRequester = remember { FocusRequester() },
    sendDescription: String = stringResource(R.string.chat_composer_send),
    readOnly: Boolean = false,
    maxDraftLength: Int? = null,
    hasStagedVoice: Boolean = false,
    editorModifier: Modifier = Modifier,
) {
    val gestures = remember { VoiceGestureHost() }
    val editorDensity = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val toolsRegion = LocalComposerToolsRegion.current
    val jumpDock = LocalComposerJumpDock.current
    gestures.windowInsets = WindowInsets.safeDrawing
    gestures.headerPadding = toolsRegion
    val motionEnabled = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor != 0f
    val dictating = dictation?.active == true
    val hold = gestures.hold?.takeIf { it.mode == VoiceInputMode.MESSAGE || (dictation?.listening == true && !dictation.finishing) }
    if (gestures.hold != null && hold == null) {
        // A failure, external cancel or early finalization retires this pointer, including its up.
        SideEffect {
            gestures.hold?.armed = VoiceGestureTarget.NONE
            gestures.hold = null
        }
    }
    val pin =
        if (dictating || voiceRecording != null) {
            val reveal = remember { hold?.reveal ?: voiceReveal(motionEnabled) }
            remember(dictating, voiceRecording?.amplitudes) {
                val input = if (dictating) VoiceInputMode.DICTATION else VoiceInputMode.MESSAGE
                // Hands-free activation and switch use the still-mounted mic before this frame
                // replaces the actions. A session mounted already active anchors on placement.
                val button = gestures.button
                val initial =
                    if (hold == null && button != null && button.isAttached) {
                        gestures.anchor(button, input, editorDensity, direction, composerStyle, reveal)
                    } else {
                        hold
                    }
                VoiceDockPin(reveal, initial)
            }
        } else {
            null
        }
    val dock = hold ?: pin?.hold
    val frozen = readOnly || dictating || hold != null || voiceRecording != null
    val latestReadOnly by rememberUpdatedState(readOnly)
    val latestDictation by rememberUpdatedState(dictation)
    val latestVoiceRecording by rememberUpdatedState(voiceRecording)
    val latestMaxDraftLength by rememberUpdatedState(maxDraftLength)
    val commandAware = commandContextIsChannel != null

    // A listener installed before recomposition (e.g. a held button) must check the current phase.
    fun canEditDraft(): Boolean = !latestReadOnly && latestDictation?.active != true && latestVoiceRecording == null && gestures.hold == null

    val editorScrollState = rememberScrollState()
    val initialEditor = remember { IrcEditorDocument.fromRaw(value.text, value.selection.start, value.selection.end) }
    val textFieldState =
        rememberTextFieldState(
            initialText = initialEditor.first.text,
            initialSelection = TextRange(initialEditor.second.first, initialEditor.second.last),
        )
    var editorDocument by remember { mutableStateOf(initialEditor.first) }
    var lastEmitted by remember { mutableStateOf(value) }
    var installRevision by remember { mutableLongStateOf(0L) }
    var rawInstallation by remember {
        mutableStateOf<NativeEditorSnapshot?>(NativeEditorSnapshot(initialEditor.first.text, textFieldState.selection, installRevision))
    }
    val latestValue by rememberUpdatedState(value)
    val latestOnValueChange by rememberUpdatedState(onValueChange)
    var inputFocused by remember { mutableStateOf(false) }
    val windowInfo = LocalWindowInfo.current
    // Staging voice can remove the mic entirely. The release belongs to this editor, not
    // the availability of the next recording, nor the lifetime of the capture controls.
    val captureMotion =
        if (motionEnabled && enabled && windowInfo.isWindowFocused) {
            remember(completionNetworkId, completionSource, composerStyle, editorDensity, direction, windowInfo.containerSize) { CaptureMotion() }
        } else {
            null
        }
    val caretTrail =
        if (caretTrailStyle != null && enabled && !dictating) {
            val scope = rememberCoroutineScope()
            remember(scope, caretTrailStyle) { ComposerCaretTrail(scope, caretTrailStyle) }
        } else {
            null
        }
    val latestCaretTrail by rememberUpdatedState(caretTrail)
    if (caretTrail != null) {
        DisposableEffect(caretTrail) {
            onDispose { caretTrail.clear() }
        }
        if (!windowInfo.isWindowFocused) {
            SideEffect { caretTrail.clear() }
        }
    }
    val context = LocalContext.current
    val latestOnImageContent by rememberUpdatedState(onImageContent)
    val reportFeedback by rememberUpdatedState(LocalTransientFeedback.current)

    fun acceptsDraft(text: String): Boolean {
        val limit = latestMaxDraftLength ?: return true
        if (text.length <= limit) return true
        reportFeedback?.invoke(R.string.ai_error_input_too_long)
        return false
    }

    val imageContentModifier =
        if (onImageContent == null || !enabled) {
            Modifier
        } else {
            Modifier.contentReceiver { content ->
                // ponytail: the upload sheet accepts one file; leave additional items unconsumed.
                var accepted = false
                content.consume { item ->
                    val uri = item.uri
                    if (!canEditDraft() || accepted || uri?.scheme != "content") {
                        false
                    } else {
                        val mime =
                            try {
                                context.contentResolver.getType(uri)
                            } catch (_: Exception) {
                                reportFeedback?.invoke(R.string.upload_content_unavailable)
                                null
                            }
                        if (mime?.startsWith("image/") == true && latestOnImageContent?.invoke(uri, mime) == true) {
                            accepted = true
                            true
                        } else {
                            false
                        }
                    }
                }
            }
        }

    fun installRaw(
        next: TextFieldValue,
        userEdit: Boolean = false,
    ) {
        val (document, selection) = IrcEditorDocument.fromRaw(next.text, next.selection.start, next.selection.end)
        editorDocument = document
        lastEmitted = next
        installRevision++
        val nextSelection = TextRange(selection.first, selection.last)
        rawInstallation = NativeEditorSnapshot(document.text, nextSelection, installRevision)
        caretTrail?.installed(document.text, nextSelection)
        if (!userEdit) {
            caretTrail?.clear()
        } else if (caretTrail != null && inputFocused && windowInfo.isWindowFocused &&
            (!document.text.contentEquals(textFieldState.text) || nextSelection != textFieldState.selection)
        ) {
            caretTrail.edit(document.text, nextSelection)
        }
        textFieldState.edit {
            if (!document.text.contentEquals(textFieldState.text)) replace(0, length, document.text)
            this.selection = nextSelection
        }
    }

    // Apply composer clears before drawing, not on a later coroutine frame.
    DisposableEffect(value.text, value.selection) {
        if (value != lastEmitted) installRaw(value)
        onDispose {}
    }
    LaunchedEffect(textFieldState) {
        fun nativeSnapshot() = NativeEditorSnapshot(textFieldState.text.toString(), textFieldState.selection, installRevision)
        var previous = nativeSnapshot()
        snapshotFlow { nativeSnapshot() }.collect { current ->
            val installed = rawInstallation
            rawInstallation = null
            if (!canEditDraft()) {
                previous = current
                if (latestReadOnly && current != installed) installRaw(lastEmitted)
                return@collect
            }
            val editorChanged = current.selection != previous.selection || current.text != previous.text
            val trail = latestCaretTrail
            val userEdit =
                if (current.installRevision == previous.installRevision) {
                    editorChanged
                } else {
                    trail?.consumeInstall(current.text, current.selection) == false
                }
            if (userEdit && inputFocused && windowInfo.isWindowFocused) {
                trail?.edit(current.text, current.selection)
            }
            // An authoritative raw value can contain formatting controls invisible to the field.
            // Serializing an exact install would normalize them and echo a draft the user never edited.
            previous = current
            if (current == installed) return@collect
            var nextDocument = editorDocument
            if (current.text != nextDocument.text) nextDocument = nextDocument.replaceText(current.text)
            if (editorChanged) {
                nextDocument = nextDocument.moveCaret(current.selection.start)
            }
            val raw = nextDocument.toRawValue(current.selection.start, current.selection.end)
            if (!acceptsDraft(raw.text)) {
                installRaw(lastEmitted)
                return@collect
            }
            editorDocument = nextDocument
            val outgoing = TextFieldValue(raw.text, TextRange(raw.selectionStart, raw.selectionEnd))
            if (outgoing != lastEmitted) {
                lastEmitted = outgoing
                latestOnValueChange(outgoing)
            }
        }
    }
    val editorValue = TextFieldValue(textFieldState.text.toString(), textFieldState.selection)
    val discard =
        captureMotion?.discard?.takeIf {
            !gestures.micContact && (dock == null || dock === it.hold) && it.draft == editorValue
        }
    val hideActions = dictating || discard?.hideControls == true
    val returningAction = if (discard == null) Modifier else Modifier.graphicsLayer { alpha = discard.controlsAlpha }
    val returningPill = if (discard == null) Modifier else Modifier.graphicsLayer { alpha = discard.pillAlpha }
    val returningVoice = discard?.hold?.mode == VoiceInputMode.MESSAGE
    val returningEditor = if (returningVoice || editorValue.text.isEmpty()) returningAction else Modifier

    var emojiPickerSession by remember { mutableStateOf<EmojiPickerSession?>(null) }
    var toolsOpen by remember { mutableStateOf(false) }
    var aiOpen by remember { mutableStateOf(false) }
    var consumedOffer by remember { mutableStateOf<Any?>(null, referentialEqualityPolicy()) }
    var emojiSearchOpen by remember { mutableStateOf(false) }
    var expanded by remember(ircFormattingEnabled) { mutableStateOf(false) }
    var colorSheetVisible by remember { mutableStateOf(false) }
    var restoreFocusAfterColor by remember { mutableStateOf(false) }
    var colorSelection by remember { mutableStateOf(TextRange.Zero) }
    var selectedForeground by remember { mutableStateOf<IrcColor?>(null) }
    var selectedBackground by remember { mutableStateOf<IrcColor?>(null) }
    val plainEditorText = plainIrcText(editorValue.text)
    val hasDraftText = plainEditorText.isNotEmpty()
    val hasText = plainEditorText.isNotBlank()
    val floatingPill = composerStyle != ComposerStyle.LARGE
    val attachmentInToolbar = onAttachment != null && (composerStyle != ComposerStyle.COMFORTABLE || hasDraftText)
    val formattingToolsVisible = ircFormattingEnabled && (showFormattingTools || expanded)
    var collapsedOverflow by remember { mutableStateOf(false) }
    val expandAvailable = ircFormattingEnabled && (expanded || hasDraftText && collapsedOverflow)
    val availableAi = aiTools?.takeIf { it.hasActions && enabled && !frozen && hasText }
    val aiPage = aiOpen && availableAi != null
    if (aiOpen && !aiPage) SideEffect { aiOpen = false }
    if (offerAiTools != null && offerAiTools !== consumedOffer) {
        // Consume once, even if a dialog or a capability change temporarily removes the offer.
        // The authoritative dictation install above runs before this effect, without a new IME.
        SideEffect {
            consumedOffer = offerAiTools
            if (enabled && canEditDraft() && aiTools?.hasActions == true && textFieldState.text.isNotBlank()) aiOpen = true
        }
    }
    val toolbarHasActions =
        onCallInvite != null || attachmentInToolbar || expandAvailable || availableAi != null ||
            composerToolsAvailable(showEmojiTool, showFormattingTools || expanded, ircFormattingEnabled) ||
            composerStyle != ComposerStyle.COMFORTABLE && ircFormattingEnabled && onUploadDraft != null
    val showToolsButton = floatingPill && toolbarHasActions
    val transientToolsVisible = toolsOpen || expanded || aiPage
    val toolsSurfaceVisible = toolbarHasActions && (!floatingPill || transientToolsVisible)

    fun closeTools() {
        toolsOpen = false
        aiOpen = false
        expanded = false
    }

    fun backToTools() {
        aiOpen = false
        toolsOpen = floatingPill
    }
    // Toolbar touches can hide platform selection handles before their click callback runs. Retain
    // the latest field-owned visible range so formatting still targets the user's selection.
    var toolbarSelection by remember { mutableStateOf(editorValue.selection) }
    LaunchedEffect(editorValue.selection, inputFocused, toolsSurfaceVisible) {
        if (inputFocused || !toolsSurfaceVisible) toolbarSelection = editorValue.selection
    }
    // A persistent toolbar must also follow authoritative clears while the field is unfocused.
    LaunchedEffect(editorValue.text) { toolbarSelection = editorValue.selection }
    if (transientToolsVisible && (!enabled || frozen)) {
        SideEffect { closeTools() }
    } else if (toolsOpen && !showToolsButton) {
        SideEffect { toolsOpen = false }
    }
    val floatingTools = floatingPill && toolsSurfaceVisible && !frozen && enabled
    val toolsTarget = if (floatingTools) 1f else 0f
    val reveal =
        if (motionEnabled && showToolsButton && enabled && !frozen && emojiPickerSession == null) {
            animateFloatAsState(toolsTarget, if (floatingTools) MotdMotion.microFadeIn else MotdMotion.microFadeOut, label = "composer_tools")
        } else {
            rememberUpdatedState(toolsTarget)
        }
    val ribbon = remember(reveal) { ComposerRibbonMotion(reveal) }
    val hasRibbonInk by remember(reveal) { derivedStateOf { reveal.value > 0f } }
    val showRibbon = floatingTools || (showToolsButton && hasRibbonInk)
    val mainToolsScroll = rememberScrollState()
    val collapsedVerticalPadding =
        when (composerStyle) {
            ComposerStyle.COMFORTABLE -> 4.dp
            ComposerStyle.LARGE -> 12.dp
            ComposerStyle.COMPACT -> 2.dp
        }
    val verticalInset = if (composerStyle == ComposerStyle.COMPACT) 4.dp else 6.dp
    val receivedBubbleColor = LocalComfortableBubbleColors.current.received
    val surface = composerSurface(receivedBubbleColor)
    val composerInk = surface.ink
    val editorBackground = if (floatingPill || dictating || surface.fill.alpha == 1f) surface.background else surface.fill.compositeOver(surface.background)
    val editorInk = if (editorBackground == surface.background) composerInk else composerTextColor(editorBackground, receivedBubbleColor != null)
    val composerScheme = MaterialTheme.colorScheme
    val adjustPaletteReadability = LocalAdjustPaletteReadability.current
    val composerCursorSeed = composerScheme.primary
    val composerCursor =
        if (adjustPaletteReadability) {
            remember(composerCursorSeed, editorBackground) {
                ensureContrast(composerCursorSeed, listOf(editorBackground), MESSAGE_TEXT_CONTRAST)
            }
        } else {
            composerScheme.readableForeground(composerCursorSeed, editorBackground, minimumContrast = 3.0)
        }
    val listening = dictation?.takeIf { it.listening && !it.finishing }
    val showListeningHint =
        if (listening != null) {
            var receivedPreview by remember { mutableStateOf(false) }
            val hasPreview = listening.preview != null
            // A recognizer can retract its entire hypothesis; that does not restart this capture.
            if (hasPreview && !receivedPreview) SideEffect { receivedPreview = true }
            !hasPreview && !receivedPreview
        } else {
            false
        }
    val pillRadius = LocalInputCornerStyle.current.cornerRadius(if (floatingPill) 28.dp else 16.dp, roundedRadius = 28.dp)

    @Composable
    fun BoxScope.ComposerPill() {
        val shape = RoundedCornerShape(pillRadius)
        Spacer(
            Modifier
                .matchParentSize()
                .then(
                    if (discard != null && surface.fill.alpha < 1f) {
                        Modifier.graphicsLayer { alpha = if (discard.fraction < 1f) 0f else 1f }
                    } else {
                        returningPill
                    },
                ).then(
                    if (floatingPill) {
                        Modifier.effectSurface(EffectSurface.INPUT_BAR, surface.tint, shape)
                    } else {
                        Modifier.background(surface.fill, shape)
                    },
                ).testTag("chat_composer_pill"),
        )
    }

    val nickColors = LocalNickColors.current
    val toolAccentSeed = MaterialTheme.colorScheme.primary
    val toolBackground = surface.background
    val toolAccent =
        if (adjustPaletteReadability) {
            remember(toolAccentSeed, toolBackground) { ensureContrast(toolAccentSeed, listOf(toolBackground)) }
        } else {
            composerScheme.readableForeground(toolAccentSeed, toolBackground, minimumContrast = 3.0)
        }
    val primaryInset = if (composerStyle == ComposerStyle.COMPACT) 2.dp else 4.dp
    val primaryVerticalInset = if (floatingPill) primaryInset - 2.dp else primaryInset
    val collapsedMinimumHeight = if (floatingPill) ComposerActionSize + primaryVerticalInset * 2 else ComposerActionSize
    // Published during measure, consumed only in nickname placement: never next-frame composition.
    var editorTextLayout by remember { mutableStateOf<TextLayoutResult?>(null) }
    var editorViewportHeightPx by remember { mutableIntStateOf(0) }
    val sendTravel = LocalSendTravel.current
    val canBridgeLine =
        motionEnabled && enabled && inputFocused && windowInfo.isWindowFocused && !frozen && !transientToolsVisible && emojiPickerSession == null
    if (sendTravel != null) {
        DisposableEffect(sendTravel, completionNetworkId, completionSource, composerStyle, editorDensity, direction) {
            onDispose { sendTravel.releaseLine() }
        }
        sendTravel.SourceLineLifetime(canBridgeLine && value.text.isEmpty())
    }
    val selfNick = currentNick?.takeIf { composerStyle == ComposerStyle.COMPACT && it.isNotBlank() }
    val expandedHeight =
        (
            minOf(
                with(editorDensity) { (LocalWindowInfo.current.containerSize.height * 0.4f).toDp() },
                360.dp,
            ) - 68.dp
        ).coerceAtLeast(148.dp)

    fun selectedRange(): TextRange? {
        val allowed = if (ircFormattingEnabled) composerFormattingRange(editorValue.text, commandAware, identityRules) else null
        val selection = editorValue.selection
        val allowedEnd = allowed?.last?.plus(1) ?: return null
        return selection.takeIf {
            if (it.collapsed) it.start in allowed.first..allowedEnd else it.min >= allowed.first && it.max <= allowedEnd
        }
    }

    fun publishDocument(
        next: IrcEditorDocument,
        selection: TextRange = editorValue.selection,
    ) {
        if (!canEditDraft()) return
        val boundedSelection =
            TextRange(
                selection.start.coerceIn(0, next.text.length),
                selection.end.coerceIn(0, next.text.length),
            )
        val raw = next.toRawValue(boundedSelection.start, boundedSelection.end)
        if (!acceptsDraft(raw.text)) return
        editorDocument = next
        if (next.text != editorValue.text) {
            caretTrail?.let { trail ->
                installRevision++
                trail.installed(next.text, boundedSelection)
                if (inputFocused && windowInfo.isWindowFocused) trail.edit(next.text, boundedSelection)
            }
            textFieldState.edit {
                replace(0, length, next.text)
                this.selection = boundedSelection
            }
        }
        lastEmitted = TextFieldValue(raw.text, TextRange(raw.selectionStart, raw.selectionEnd))
        latestOnValueChange(lastEmitted)
    }

    fun applyEditorValue(next: TextFieldValue) {
        if (!canEditDraft()) return
        if (caretTrail != null) {
            if (inputFocused && windowInfo.isWindowFocused &&
                (!next.text.contentEquals(textFieldState.text) || next.selection != textFieldState.selection)
            ) {
                caretTrail.edit(next.text, next.selection)
            }
            installRevision++
            caretTrail.installed(next.text, next.selection)
        }
        textFieldState.edit {
            replace(0, length, next.text)
            selection = next.selection
        }
    }

    var imeInteractionGeneration by remember { mutableIntStateOf(0) }

    fun openColorSheet(
        currentDocument: IrcEditorDocument,
        selection: TextRange,
    ) {
        if (!canEditDraft()) return
        imeInteractionGeneration++
        val state =
            if (selection.collapsed) currentDocument.pendingState else currentDocument.states.getOrNull(selection.min) ?: currentDocument.pendingState
        colorSelection = selection
        selectedForeground = state.foreground
        selectedBackground = state.background
        colorSheetVisible = true
    }
    val emojiQuery = if (dictating) null else activeEmojiQuery(editorValue)
    val applicationContext = LocalContext.current.applicationContext
    val sequenceCatalog = LocalEmojiSequenceCatalog.current ?: remember(applicationContext) { EmojiSequenceCatalog(applicationContext) }
    var emojiDataset by remember(sequenceCatalog) { mutableStateOf<EmojiDataset?>(null) }
    LaunchedEffect(sequenceCatalog) { emojiDataset = sequenceCatalog.load() }
    val emojiSearchEntries = remember(emojiDataset) { emojiDataset?.let(::emojiSearchEntries).orEmpty() }
    val emojiSuggestions =
        remember(emojiQuery, emojiSearchEntries) {
            emojiQuery?.let { searchEmojis(emojiSearchEntries, it.query) }.orEmpty()
        }
    val keyboardOverlay = emojiPickerSession != null || transientToolsVisible || colorSheetVisible
    DisposableEffect(keyboardOverlay, onKeyboardOverlayChanged) {
        onKeyboardOverlayChanged(keyboardOverlay)
        onDispose { if (keyboardOverlay) onKeyboardOverlayChanged(false) }
    }
    val canComplete =
        keyboardShortcutsEnabled && enabled && !frozen && inputFocused && !keyboardOverlay && windowInfo.isWindowFocused &&
            textFieldState.composition == null && value.composition == null
    var cycle by remember(canComplete) { mutableStateOf<CompletionCycle?>(null) }
    var heldTabDownTime by remember(canComplete) { mutableLongStateOf(-1L) }
    if (cycle?.let { it.applied != lastEmitted || it.source !== (if (it.emojis.isEmpty()) completionSource else emojiDataset) } == true) cycle = null
    val session = cycle
    val suggestions = session?.emojis ?: emojiSuggestions
    val candidates = session?.candidates ?: autocomplete
    val hasAutocomplete = suggestions.isNotEmpty() || candidates.isNotEmpty()
    // Keep autocomplete hidden for the entire restoration handoff. Otherwise it would introduce
    // another independently-sized panel above the input row while the IME is animating.
    val visiblePanel = if (frozen) ComposerPanel.NONE else composerPanel(emojiPickerSession != null, hasAutocomplete && !transientToolsVisible)
    val focusManager = LocalFocusManager.current
    val inputModeManager = LocalInputModeManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val editorKeyboard =
        remember(keyboard) {
            keyboard?.let { controller ->
                object : SoftwareKeyboardController by controller {
                    override fun show() {
                        imeInteractionGeneration++
                        controller.show()
                    }
                }
            }
        }
    LaunchedEffect(focusOnEnter, enabled, windowInfo.isWindowFocused) {
        if (focusOnEnter && enabled && canEditDraft() && windowInfo.isWindowFocused && focusRequester.requestFocus()) {
            withFrameNanos { }
            if (canEditDraft()) keyboard?.show()
        }
    }
    // Reset on opening the next picker, not on close: measure can still see the old session
    // until recomposition and must not briefly fall back to its full captured height.
    var collapsingResidual by remember { mutableStateOf(false) }
    var pickerHidePending by remember { mutableStateOf(false) }
    val imeVisible = WindowInsets.isImeVisible
    var wasImeVisible by remember { mutableStateOf(imeVisible) }
    var imePauseGeneration by remember { mutableIntStateOf(0) }
    var acknowledgedImeInteraction by remember { mutableIntStateOf(0) }
    var imeReturning by remember { mutableStateOf(false) }
    var restoreImeOnReturn by remember { mutableStateOf(false) }
    jumpDock?.editor?.let { dockEditor ->
        val capture = frozen || gestures.micContact || discard != null
        val picker = emojiPickerSession != null
        val locksWidth = inputFocused || imeVisible || imeReturning || keyboardOverlay || capture
        SideEffect {
            dockEditor.locksWidth = locksWidth
            dockEditor.usesHeader = capture || picker
        }
        DisposableEffect(dockEditor) {
            onDispose {
                dockEditor.locksWidth = false
                dockEditor.usesHeader = false
            }
        }
    }
    val latestKeyboard by rememberUpdatedState(keyboard)
    val latestComposerEnabled by rememberUpdatedState(enabled)
    val imeScope = rememberCoroutineScope()
    LifecycleResumeEffect(Unit) {
        val settle =
            if (imeReturning) {
                imeScope.launch {
                    snapshotFlow { windowInfo.isWindowFocused }.first { it }
                    delay(IME_RETURN_GRACE_MILLIS)
                    imeReturning = false
                    if (
                        restoreImeOnReturn && canEditDraft() &&
                        !wasImeVisible && windowInfo.isWindowFocused && latestComposerEnabled && inputFocused &&
                        imeInteractionGeneration == acknowledgedImeInteraction &&
                        emojiPickerSession == null && !colorSheetVisible && !restoreFocusAfterColor
                    ) {
                        latestKeyboard?.show()
                    }
                    restoreImeOnReturn = false
                }
            } else {
                null
            }
        onPauseOrDispose {
            settle?.cancel()
            latestCaretTrail?.clear()
            imePauseGeneration++
            restoreImeOnReturn = false
            acknowledgedImeInteraction = imeInteractionGeneration
            imeReturning = true
        }
    }

    fun clearEmojiPickerSession() {
        emojiPickerSession = null
        pickerHidePending = false
    }

    LaunchedEffect(dictating) {
        if (dictating) {
            imeInteractionGeneration++
            clearEmojiPickerSession()
            colorSheetVisible = false
            restoreFocusAfterColor = false
        }
    }

    fun canDismissImeSession(): Boolean =
        windowInfo.isWindowFocused &&
            !pickerHidePending &&
            emojiPickerSession?.phase != EmojiPickerPhase.OPEN &&
            !colorSheetVisible &&
            !restoreFocusAfterColor

    LaunchedEffect(imeVisible) {
        val pauseGeneration = imePauseGeneration
        val justHidden = wasImeVisible && !imeVisible
        wasImeVisible = imeVisible
        if (imeVisible) {
            acknowledgedImeInteraction = imeInteractionGeneration
            if (windowInfo.isWindowFocused) restoreImeOnReturn = false
        }
        if (!justHidden) return@LaunchedEffect

        val canDismiss = canDismissImeSession()
        pickerHidePending = false
        if (
            !windowInfo.isWindowFocused && imeReturning && inputFocused &&
            emojiPickerSession == null && !colorSheetVisible && !restoreFocusAfterColor
        ) {
            restoreImeOnReturn = true
        }
        if (!canDismiss) return@LaunchedEffect
        if (imeReturning) {
            delay(IME_RETURN_GRACE_MILLIS)
            if (imePauseGeneration != pauseGeneration ||
                imeInteractionGeneration != acknowledgedImeInteraction ||
                !canDismissImeSession()
            ) {
                return@LaunchedEffect
            }
        }
        clearEmojiPickerSession()
        if (inputFocused) focusManager.clearFocus()
    }
    LaunchedEffect(colorSheetVisible, restoreFocusAfterColor) {
        if (!colorSheetVisible && restoreFocusAfterColor) {
            if (canEditDraft()) focusRequester.requestFocus()
            restoreFocusAfterColor = false
        }
    }
    val density = LocalDensity.current
    val readImeContentHeightPx = rememberImeContentHeightReader(imeHeightPx)
    val imeInsetTracker = remember { ImeInsetTracker() }
    val compactPickerHeightPx = with(density) { COMPACT_EMOJI_PICKER_HEIGHT.roundToPx() }
    val latestInputFocused by rememberUpdatedState(inputFocused)
    // Height the retained picker is measured at. Non-zero once the picker has been opened at least
    // once, which is also what keeps the inflated view alive between sessions.
    var pickerContentHeightPx by remember { mutableIntStateOf(0) }
    val restoringHeight = remember { Animatable(0f) }
    val closeEmojiPickerDescription = stringResource(R.string.chat_composer_emoji_close)

    // Follow the IME only while it is actually moving, and only from a coroutine: no composition
    // scope reads the animated inset, so the timeline above the composer stays skippable for the
    // whole transition instead of recomposing once per frame.
    LaunchedEffect(readImeContentHeightPx, density) {
        snapshotFlow { readImeContentHeightPx(density) }.collect { heightPx ->
            imeInsetTracker.update(heightPx)
            var frames = 0
            while (!imeInsetTracker.settled && frames++ < IME_FOLLOW_FRAME_LIMIT) {
                withFrameNanos { }
                imeInsetTracker.update(readImeContentHeightPx(density))
            }
        }
    }

    fun dismissEmojiPicker() {
        val session = emojiPickerSession ?: return
        if (session.phase == EmojiPickerPhase.OPEN) {
            if (emojiSearchOpen) {
                emojiSearchOpen = false
                if (!session.restoresKeyboard) {
                    focusManager.clearFocus()
                    keyboard?.hide()
                }
            }
            val restore = closeEmojiPickerSession(session)
            if (restore == null) clearEmojiPickerSession() else emojiPickerSession = restore
        }
    }

    fun openEmojiPicker() {
        if (!canEditDraft()) return
        imeInteractionGeneration++
        val session =
            openEmojiPickerSession(
                imeHeightPx = imeInsetTracker.currentImeHeightPx,
                lastVisibleImeHeightPx = imeInsetTracker.lastVisibleImeHeightPx,
                inputFocused = inputFocused,
                compactPickerHeightPx = compactPickerHeightPx,
            )
        // Measure the picker content once per session; the restore tail only shrinks the viewport.
        pickerContentHeightPx = session.capturedImeHeightPx
        emojiSearchOpen = false
        collapsingResidual = false
        emojiPickerSession = session
        pickerHidePending = imeVisible
        keyboard?.hide()
    }

    // Keep a slow IME's existing connection alive. Retry focus only after a complete timeout,
    // and never restart an input connection whose keyboard is already moving.
    val restoringIme = emojiPickerSession?.phase == EmojiPickerPhase.RESTORING_IME
    LaunchedEffect(restoringIme) {
        if (!restoringIme || !canEditDraft()) return@LaunchedEffect
        val session = emojiPickerSession ?: return@LaunchedEffect

        suspend fun awaitRestoreFrame(): Boolean {
            withFrameNanos { }
            return canEditDraft() && emojiPickerSession === session
        }

        restoringHeight.snapTo(session.capturedImeHeightPx.toFloat())
        if (emojiPickerSession !== session) return@LaunchedEffect
        if (!latestInputFocused) focusRequester.requestFocus()
        if (!awaitRestoreFrame()) return@LaunchedEffect
        keyboard?.show()

        suspend fun awaitRestoredHeight(): Int =
            withTimeoutOrNull(EMOJI_IME_RESTORE_TIMEOUT_MILLIS) {
                snapshotFlow { imeInsetTracker.settled to imeInsetTracker.currentImeHeightPx }
                    .first { (settled, height) -> settled && height > 0 }
                    .second
            } ?: 0
        var restoredHeightPx = awaitRestoredHeight()
        if (emojiPickerSession !== session) return@LaunchedEffect
        if (restoredHeightPx <= 0 && imeInsetTracker.currentImeHeightPx == 0) {
            focusManager.clearFocus(force = true)
            if (!awaitRestoreFrame()) return@LaunchedEffect
            focusRequester.requestFocus()
            if (!awaitRestoreFrame()) return@LaunchedEffect
            keyboard?.show()
            restoredHeightPx = awaitRestoredHeight()
            if (emojiPickerSession !== session) return@LaunchedEffect
        }
        if (restoredHeightPx <= 0) {
            pickerHidePending = false
            emojiPickerSession = reopenEmojiPickerSession(session)
            return@LaunchedEffect
        }
        // The animation is consumed in measure; no per-frame session copies or composer recomposes.
        collapsingResidual = true
        restoringHeight.animateTo(restoredHeightPx.toFloat(), tween(durationMillis = 160))
        if (emojiPickerSession === session) clearEmojiPickerSession()
    }

    fun dismissToolsPage() {
        if (aiPage) backToTools() else closeTools()
    }

    // Like the Services tray, give the floating controls Back before the IME. The
    // editor keeps its input connection throughout both levels of the tools menu.
    if (
        Build.VERSION.SDK_INT >= 33 && floatingPill && transientToolsVisible && !frozen &&
        imeVisible && !colorSheetVisible && emojiPickerSession == null && windowInfo.isWindowFocused
    ) {
        val view = LocalView.current
        val dismiss by rememberUpdatedState { dismissToolsPage() }
        DisposableEffect(view) {
            val dispatcher = view.findOnBackInvokedDispatcher()
            val callback = OnBackInvokedCallback { dismiss() }
            dispatcher?.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY, callback)
            onDispose { dispatcher?.unregisterOnBackInvokedCallback(callback) }
        }
    }

    // Dismiss transient surfaces before leaving chat.
    BackHandler(
        enabled = !frozen && (colorSheetVisible || transientToolsVisible || emojiPickerSession?.phase == EmojiPickerPhase.OPEN),
    ) {
        when {
            colorSheetVisible -> {
                colorSheetVisible = false
            }

            emojiPickerSession?.phase == EmojiPickerPhase.OPEN -> {
                dismissEmojiPicker()
            }

            transientToolsVisible -> {
                dismissToolsPage()
            }
        }
    }

    val attachmentAction =
        onAttachment?.let { attach ->
            {
                if (canEditDraft()) {
                    clearEmojiPickerSession()
                    keyboard?.hide()
                    focusManager.clearFocus(force = true)
                    attach()
                }
            }
        }
    val toggleExpandedAction: (() -> Unit)? = if (expandAvailable) ({ if (canEditDraft()) expanded = !expanded }) else null

    @Composable
    fun ToolsButton() {
        val slot = Modifier.size(ComposerActionSize).onPlaced { gestures.tools = it }
        if (hideActions) {
            Spacer(slot)
            return
        }
        IconButton(
            onClick = {
                if (!enabled || !canEditDraft()) return@IconButton
                if (transientToolsVisible) {
                    closeTools()
                } else {
                    if (emojiPickerSession?.phase == EmojiPickerPhase.OPEN) dismissEmojiPicker()
                    toolsOpen = true
                }
            },
            enabled = enabled && !frozen,
            modifier =
                slot
                    .then(returningAction)
                    .testTag("chat_composer_tools")
                    .semantics { selected = transientToolsVisible },
        ) {
            Icon(
                Icons.Filled.Add,
                contentDescription =
                    stringResource(
                        if (transientToolsVisible) R.string.chat_composer_tools_close else R.string.chat_composer_tools_open,
                    ),
                modifier = Modifier.size(20.dp).graphicsLayer { rotationZ = composerToolsRotation(reveal.value) },
                tint =
                    if (transientToolsVisible) toolAccent else composerInk,
            )
        }
    }

    val canSend = enabled && sendEnabled && (hasText || hasStagedVoice)
    val sendPrimary = canSend || onSchedule != null || if (dictation == null) !voiceEnabled else hasText
    val mode =
        when {
            dictation == null -> VoiceInputMode.MESSAGE
            !voiceEnabled -> VoiceInputMode.DICTATION
            else -> voiceInputMode
        }
    val alternate = if (voiceEnabled && dictation != null) mode.opposite else null
    val switchCapture: (() -> Unit)? =
        when (dock?.mode) {
            VoiceInputMode.MESSAGE -> dictation?.let { { it.onStart() } }
            VoiceInputMode.DICTATION -> listening?.onSwitchToVoice
            null -> null
        }

    val canSwitch = switchCapture != null || dictation?.releasingForVoice == true

    fun startMic(
        input: VoiceInputMode,
        held: Boolean,
    ): Boolean {
        if (!enabled || !canEditDraft()) return false
        clearEmojiPickerSession()
        when (input) {
            VoiceInputMode.MESSAGE -> if (held) onVoiceHoldStart() else onVoiceAccessibilityStart()
            VoiceInputMode.DICTATION -> return dictation?.onStart?.invoke() == true
        }
        return true
    }

    fun finishCapture(
        input: VoiceInputMode,
        release: VoiceGestureTarget?,
    ) {
        when (release) {
            VoiceGestureTarget.LOCK -> {
                if (input == VoiceInputMode.MESSAGE) onVoiceLock()
                return
            }

            VoiceGestureTarget.SWITCH -> {
                switchCapture?.invoke()
                return
            }

            null, VoiceGestureTarget.CANCEL -> {
                when (input) {
                    VoiceInputMode.MESSAGE -> onVoiceHoldCancel()
                    VoiceInputMode.DICTATION -> latestDictation?.onCancel?.invoke() ?: return
                }
            }

            VoiceGestureTarget.NONE -> {
                when (input) {
                    VoiceInputMode.MESSAGE -> {
                        onVoiceHoldStop()
                    }

                    VoiceInputMode.DICTATION -> {
                        val actions = latestDictation ?: return
                        // A hold can end before its first listening frame. In that case the
                        // recognizer, not the last composed phase, validates the stop.
                        if (dock != null && (!actions.listening || actions.finishing)) return
                        actions.onStop()
                    }
                }
            }
        }
        // The action owns the state change. Take a single cosmetic snapshot of the still
        // placed controls before Compose replaces them with the editor, progress or review.
        if (release == null || dock == null || captureMotion == null) return
        if (input == VoiceInputMode.MESSAGE && latestVoiceRecording == null) return
        val shell = if (release == VoiceGestureTarget.CANCEL) DiscardShoulder(dock, gestures, canSwitch, editorValue, pillRadius) else null
        val tint = if (shell != null) composerScheme.error else composerScheme.primary
        captureMotion.play(dock, shell, ensureContrast(tint, listOf(surface.background)), editorDensity, direction)
    }

    val voiceGestures =
        Modifier
            .voiceHoldGestures(
                host = gestures,
                pin = pin,
                dictating = dictating,
                enabled = enabled && windowInfo.isWindowFocused,
                mode = mode.takeUnless { dictating || voiceRecording != null || (sendPrimary && dictation == null) },
                style = composerStyle,
                motionEnabled = motionEnabled,
                canSwitch = switchCapture != null,
                onStart = { startMic(it, held = true) },
                // A local callable reference compares equal across frames. The pointer must
                // see the newly placed dock and current switch/stop actions after a hold starts.
                onFinish = { input, release -> finishCapture(input, release) },
            ).let { modifier ->
                captureMotion?.run { modifier.overlay(gestures, dock, discard) } ?: modifier
            }

    @Composable
    fun ComposerAction(
        modifier: Modifier = Modifier,
        showSend: Boolean = sendPrimary,
    ) {
        val slot = modifier.size(ComposerActionSize).then(if (showSend && dictation != null) Modifier else Modifier.onPlaced { gestures.button = it })
        if (dictating || (hideActions && showSend)) {
            Spacer(slot)
            return
        }
        val besideSend = !showSend && sendPrimary
        val schedule = if (showSend) onSchedule else null
        val active = if (showSend) canSend || schedule != null else enabled
        val other = alternate?.takeIf { !showSend && active }
        val otherDescription = other?.let { stringResource(it.description) }
        val description = if (showSend) sendDescription else stringResource(mode.description)
        val colors = IconButtonDefaults.filledIconButtonColors()
        val fill = MaterialTheme.colorScheme.primary
        val ink = MaterialTheme.colorScheme.onPrimary
        val turnDirection = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1f else -1f
        val faceTarget = if (showSend) 1f else 0f
        val face =
            if (motionEnabled && dictation == null) {
                animateFloatAsState(faceTarget, tween(MotdMotion.MicroDurationMs), label = "composer_action_turn")
            } else {
                rememberUpdatedState(faceTarget)
            }
        val paintSend by remember(face) { derivedStateOf { face.value >= 0.5f } }
        val action =
            if (showSend) {
                val interactionSource = remember { MutableInteractionSource() }
                Modifier
                    .combinedClickable(
                        interactionSource = interactionSource,
                        indication = LocalIndication.current,
                        enabled = active,
                        role = Role.Button,
                        onLongClickLabel = if (schedule != null) stringResource(R.string.scheduled_open) else null,
                        onLongClick =
                            schedule?.let { openSchedule ->
                                {
                                    if (canEditDraft()) {
                                        dismissEmojiPicker()
                                        closeTools()
                                        openSchedule()
                                    }
                                }
                            },
                        onClick = {
                            if (canEditDraft() && canSend) {
                                dismissEmojiPicker()
                                closeTools()
                                caretTrail?.clear()
                                val line = editorTextLayout
                                if (!hasStagedVoice && sendTravel != null && canBridgeLine && line != null &&
                                    line.lineCount == 1 && !line.hasVisualOverflow && editorScrollState.value == 0 &&
                                    line.layoutInput.text.text == value.text && value.text.contentEquals(textFieldState.text) &&
                                    !value.text.startsWith("/") && !containsIrcFormatting(value.text)
                                ) {
                                    sendTravel.submitLine(line, onSend)
                                } else {
                                    onSend()
                                }
                            }
                        },
                    ).pressFeedback(interactionSource, motionEnabled && canSend)
            } else if (active) {
                val interactionSource = remember { MutableInteractionSource() }
                var pressedKey by remember { mutableIntStateOf(KeyEvent.KEYCODE_UNKNOWN) }
                Modifier
                    .onFocusChanged { if (!it.isFocused) pressedKey = KeyEvent.KEYCODE_UNKNOWN }
                    .onKeyEvent {
                        val event = it.nativeKeyEvent
                        when (event.keyCode) {
                            KeyEvent.KEYCODE_DPAD_CENTER,
                            KeyEvent.KEYCODE_ENTER,
                            KeyEvent.KEYCODE_NUMPAD_ENTER,
                            KeyEvent.KEYCODE_SPACE,
                            -> {
                                when (event.action) {
                                    KeyEvent.ACTION_DOWN -> {
                                        if (event.repeatCount == 0) pressedKey = event.keyCode
                                        pressedKey == event.keyCode
                                    }

                                    KeyEvent.ACTION_UP -> {
                                        if (pressedKey != event.keyCode) return@onKeyEvent false
                                        pressedKey = KeyEvent.KEYCODE_UNKNOWN
                                        if (!event.isCanceled) startMic(mode, held = false)
                                        true
                                    }

                                    else -> {
                                        false
                                    }
                                }
                            }

                            else -> {
                                false
                            }
                        }
                    }.indication(interactionSource, LocalIndication.current)
                    .focusable(interactionSource = interactionSource)
            } else {
                Modifier
            }
        Box(
            modifier =
                slot
                    .then(if (showSend) returningAction else Modifier)
                    .testTag(if (showSend) "chat_composer_send" else "chat_composer_voice")
                    .semantics {
                        contentDescription = description
                        if (!showSend) {
                            role = Role.Button
                            if (active) onClick { startMic(mode, held = false) } else disabled()
                        }
                        if (other != null && otherDescription != null) {
                            customActions =
                                listOf(
                                    CustomAccessibilityAction(otherDescription) { startMic(other, held = false) },
                                )
                        }
                    }.clip(CircleShape)
                    .then(action)
                    .composerActionFace(
                        composerStyle,
                        when {
                            besideSend -> Color.Transparent
                            active -> fill
                            showSend -> Color.Transparent
                            else -> colors.disabledContainerColor
                        },
                    ).then(
                        if (!showSend && active) {
                            Modifier.drawBehind {
                                if (gestures.micContact) drawCircle((if (besideSend) editorInk else ink).copy(alpha = 0.18f))
                            }
                        } else {
                            Modifier
                        },
                    ),
            contentAlignment = Alignment.Center,
        ) {
            val tint =
                when {
                    besideSend && active -> editorInk
                    active -> ink
                    showSend -> composerInk.copy(alpha = 0.42f)
                    else -> colors.disabledContentColor
                }
            if (dictation != null && !paintSend) {
                ComposerMicGlyph(mode, null, tint, badgeBackground = if (besideSend) editorBackground else fill)
            } else {
                val lucideSend = paintSend && LocalUiIconSet.current == UiIconSet.LUCIDE
                val opticalX =
                    when {
                        !paintSend -> 0.dp
                        lucideSend -> (-2).dp
                        else -> 2.5.dp
                    }
                val opticalY = if (lucideSend) 2.dp else 0.dp
                Icon(
                    if (paintSend) Icons.AutoMirrored.Filled.Send else Icons.Filled.Mic,
                    contentDescription = null,
                    modifier =
                        Modifier.size(ComposerGlyphSize).graphicsLayer {
                            translationX = opticalX.toPx() * turnDirection
                            translationY = opticalY.toPx()
                            if (motionEnabled) {
                                val fraction = face.value
                                val turn = if (fraction < 0.5f) 2f * fraction else 2f * (fraction - 1f)
                                rotationY = 84f * turn * turnDirection
                                val tuck = kotlin.math.abs(turn)
                                translationY += size.height * 0.1f * tuck
                                scaleY = 1f - 0.2f * tuck
                            }
                        },
                    tint = tint,
                )
            }
        }
    }

    // Retain the actual rendered data through fade/slide exit, not just visibility.
    var retainedAutocomplete by remember { mutableStateOf<ComposerAutocompleteContent?>(null) }
    val autocompleteVisibility = remember { MutableTransitionState(false) }
    autocompleteVisibility.targetState = visiblePanel == ComposerPanel.AUTOCOMPLETE
    val autocompleteTransition = rememberTransition(autocompleteVisibility, label = "composerAutocomplete")
    val autocompleteEnabled by rememberUpdatedState(enabled)
    val latestCandidates by rememberUpdatedState(candidates)
    val latestEmojiSuggestions by rememberUpdatedState(suggestions)
    var popupMounted by remember { mutableStateOf(false) }
    val original = session?.original ?: value

    fun pick(picked: String): TextFieldValue {
        if (suggestions.isNotEmpty()) {
            val (document, selection) = IrcEditorDocument.fromRaw(original.text, original.selection.start, original.selection.end)
            val native = TextFieldValue(document.text, TextRange(selection.first, selection.last))
            val query = activeEmojiQuery(native) ?: return original
            val next = replaceEmojiQuery(native, query, picked)
            val sourceDocument = session?.emojiDocument ?: editorDocument
            val raw = sourceDocument.replaceText(next.text).toRawValue(next.selection.start, next.selection.end)
            return TextFieldValue(raw.text, TextRange(raw.selectionStart, raw.selectionEnd))
        }
        val pickedValue = applyPick(original, picked)
        if (!containsIrcFormatting(pickedValue.text)) return pickedValue
        val (document, selection) = IrcEditorDocument.fromRaw(pickedValue.text, pickedValue.selection.start, pickedValue.selection.end)
        val raw = document.toRawValue(selection.first, selection.last)
        return TextFieldValue(raw.text, TextRange(raw.selectionStart, raw.selectionEnd))
    }

    fun publishPick(result: TextFieldValue) {
        if (!canEditDraft() || !acceptsDraft(result.text)) return
        installRaw(result, userEdit = true)
        if (suggestions.isEmpty()) onAutocompletePick(result) else latestOnValueChange(result)
    }
    if (visiblePanel == ComposerPanel.AUTOCOMPLETE) {
        val panel: @Composable () -> Unit =
            if (suggestions.isNotEmpty()) {
                {
                    EmojiAutocompletePanel(
                        suggestions = suggestions,
                        onPick = { suggestion ->
                            cycle = null
                            publishPick(pick(suggestion.emoji))
                        },
                        color = surface.tint,
                        contentColor = composerTextColor(surface.tint, receivedBubbleColor != null),
                        tonalElevation = if (receivedBubbleColor == null) 3.dp else 0.dp,
                    )
                }
            } else {
                {
                    AutocompletePanel(
                        candidates = candidates,
                        isCommand = candidates.firstOrNull()?.startsWith('/') == true,
                        networkId = completionNetworkId,
                        onPick = {
                            cycle = null
                            publishPick(pick(it))
                        },
                    )
                }
            }
        val sourceEditor =
            remember(value) {
                val draft = parseIrcFormatting(value.text)
                TextFieldValue(draft.visibleText, TextRange(draft.visibleOffset(value.selection.start), draft.visibleOffset(value.selection.end)))
            }
        val canPick = {
            autocompleteVisibility.targetState && autocompleteEnabled && emojiPickerSession == null && latestValue == value && sourceEditor == editorValue &&
                editorValue.selection == textFieldState.selection && editorValue.text.contentEquals(textFieldState.text) &&
                latestEmojiSuggestions == suggestions && (suggestions.isNotEmpty() || latestCandidates == candidates)
        }
        retainedAutocomplete = ComposerAutocompleteContent(panel, canPick)
    }
    val autocompleteOpen = !autocompleteVisibility.isIdle || autocompleteVisibility.currentState
    val showLeadingAction = leadingAction != null && enabled && !frozen && !hideActions && dock == null && !keyboardOverlay && !autocompleteOpen && !hasAutocomplete
    if (!autocompleteOpen) retainedAutocomplete = null

    fun completionKey(event: KeyEvent): Boolean {
        if (!canEditDraft()) return false
        if (event.keyCode == KeyEvent.KEYCODE_TAB && event.action == KeyEvent.ACTION_UP) {
            val owned = heldTabDownTime == event.downTime
            heldTabDownTime = -1L
            return owned
        }
        if (!canComplete || textFieldState.composition != null || !textFieldState.selection.collapsed ||
            event.action != KeyEvent.ACTION_DOWN || event.flags and KeyEvent.FLAG_SOFT_KEYBOARD != 0
        ) {
            return false
        }
        if (event.keyCode == KeyEvent.KEYCODE_ESCAPE && event.repeatCount == 0 && event.hasNoModifiers() && cycle != null) {
            cycle = null
            return true
        }
        if (event.keyCode != KeyEvent.KEYCODE_TAB || !(event.hasNoModifiers() || event.hasModifiers(KeyEvent.META_SHIFT_ON))) return false
        if (event.repeatCount != 0) return heldTabDownTime == event.downTime
        heldTabDownTime = -1L
        if (popupMounted && retainedAutocomplete?.canPick?.invoke() == true) {
            val rows = if (suggestions.isNotEmpty() && session == null) suggestions.map { it.emoji } else candidates
            if (rows.isNotEmpty()) {
                val step = if (event.isShiftPressed) -1 else 1
                val previous = cycle?.index ?: if (event.isShiftPressed) 0 else -1
                val index = (previous + step + rows.size) % rows.size
                val result = pick(rows[index])
                if (result != value || rows.size > 1) {
                    heldTabDownTime = event.downTime
                    cycle =
                        if (rows.size > 1) {
                            CompletionCycle(
                                original,
                                rows,
                                suggestions,
                                session?.emojiDocument ?: editorDocument.takeIf { suggestions.isNotEmpty() },
                                if (suggestions.isEmpty()) completionSource else emojiDataset,
                                index,
                                result,
                            )
                        } else {
                            null
                        }
                    publishPick(result)
                    return true
                }
            }
        }
        inputModeManager.requestInputMode(InputMode.Keyboard)
        return focusManager.moveFocus(if (event.isShiftPressed) FocusDirection.Previous else FocusDirection.Next)
    }

    @Composable
    fun Tools(placement: Modifier) {
        ComposerToolsToolbar(
            active = enabled && !frozen && !hideActions,
            ribbon = floatingPill,
            modifier = placement,
            mainScroll = mainToolsScroll,
            value = editorValue.copy(selection = toolbarSelection),
            document = editorDocument,
            showEmoji = showEmojiTool,
            showFormatting = formattingToolsVisible,
            commandAware = commandAware,
            identityRules = identityRules,
            onEmoji = {
                closeTools()
                openEmojiPicker()
            },
            onToggle = { currentDocument, selection, style ->
                publishDocument(currentDocument.toggleStyle(selection.start, selection.end, style))
            },
            onColor = ::openColorSheet,
            onClear = { currentDocument, selection ->
                publishDocument(currentDocument.clearFormatting(selection.start, selection.end))
            },
            onMarkdown = { currentDocument, range ->
                val next = currentDocument.formatMarkdown(range.start, range.end)
                val caret = range.end + next.text.length - currentDocument.text.length
                publishDocument(next, TextRange(caret))
            },
            onUploadDraft =
                onUploadDraft?.takeIf { ircFormattingEnabled }?.let { upload ->
                    {
                        if (canEditDraft()) {
                            keyboard?.hide()
                            focusManager.clearFocus(force = true)
                            upload()
                        }
                    }
                },
            onAttachment = attachmentAction.takeIf { attachmentInToolbar },
            onCallInvite =
                onCallInvite?.let { invite ->
                    {
                        if (canEditDraft()) {
                            toolsOpen = false
                            keyboard?.hide()
                            focusManager.clearFocus(force = true)
                            invite()
                        }
                    }
                },
            onToggleExpanded = toggleExpandedAction,
            expanded = expanded,
            aiTools = availableAi,
            showAi = aiPage,
            onShowAi = { if (canEditDraft()) aiOpen = true },
            onBack = ::backToTools,
            onAiAction = { action ->
                if (aiOpen && latestComposerEnabled && canEditDraft() && textFieldState.text.isNotBlank()) {
                    aiOpen = false
                    action()
                }
            },
            contentColor = composerInk,
            accent = toolAccent,
        )
    }

    val leadingInset = if (leadingAction != null) 56.dp else 0.dp
    AutocompleteOverlayLayout(
        modifier =
            modifier
                .fillMaxWidth()
                .then(if (toolsRegion != null && floatingPill) Modifier.layoutId(ribbon) else Modifier)
                .then(voiceGestures),
        showOverlay = autocompleteOpen && !frozen && !hideActions && !transientToolsVisible,
        overlay = {
            // Candidate-count changes must not change an in-flight slide's travel distance.
            autocompleteTransition.AnimatedVisibility(
                visible = { it },
                enter =
                    fadeIn(MotdMotion.fadeIn) +
                        slideInVertically(animationSpec = MotdMotion.rowPlacement) { with(density) { 8.dp.roundToPx() } },
                exit =
                    fadeOut(MotdMotion.microFadeOut) +
                        slideOutVertically(animationSpec = MotdMotion.rowPlacement) { with(density) { 8.dp.roundToPx() } },
            ) {
                val content = retainedAutocomplete
                val active = autocompleteVisibility.targetState
                val semantics = if (active) Modifier else Modifier.semantics { hideFromAccessibility() }
                Box(Modifier.padding(horizontal = 8.dp, vertical = AutocompleteVerticalPadding).then(semantics)) {
                    if (content != null) {
                        DisposableEffect(Unit) {
                            popupMounted = true
                            onDispose { popupMounted = false }
                        }
                        val canPick = if (active) content.canPick else ({ false })
                        CompositionLocalProvider(LocalAutocompleteCanPick provides canPick, content = content.panel)
                    }
                }
            }
        },
    ) {
        val shell = discard?.hold ?: dock
        if (shell != null) {
            VoiceShoulder(
                hold = shell,
                recording = voiceRecording,
                dictation = dictation,
                held = hold != null && discard == null,
                canSwitch = discard?.canSwitch ?: canSwitch,
                surface = surface,
                cursor = composerCursor,
                motionEnabled = motionEnabled,
                discard = discard,
            )
        }
        if (!floatingPill && discard != null) {
            Spacer(
                Modifier
                    .matchParentSize()
                    .padding(start = leadingInset)
                    .then(returningPill)
                    .effectSurface(EffectSurface.INPUT_BAR, surface.tint),
            )
        }
        if (showLeadingAction && leadingAction != null) {
            val bottomInset = if (floatingPill) verticalInset + primaryVerticalInset else verticalInset
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 8.dp, bottom = bottomInset)
                    .size(ComposerActionSize)
                    .then(returningAction),
            ) {
                val restoreFocus = inputFocused
                leadingAction {
                    if (restoreFocus && !inputFocused && canEditDraft()) {
                        focusRequester.requestFocus()
                        if (imeVisible) keyboard?.show()
                    }
                }
            }
        }
        // Keep one parent across style changes. Reparenting the focused native field
        // into a Material Surface for Large would collapse its selection on disposal.
        val elevation = if (floatingPill || receivedBubbleColor != null) 0.dp else 3.dp
        CompositionLocalProvider(
            LocalContentColor provides composerInk,
            LocalAbsoluteTonalElevation provides (LocalAbsoluteTonalElevation.current + elevation),
        ) {
            Column(
                modifier =
                    Modifier
                        // Suppress the grid's hit target, not its footprint, during panels and capture.
                        .padding(start = leadingInset)
                        .fillMaxWidth()
                        .then(if (dock?.mode == VoiceInputMode.MESSAGE) Modifier.clearAndSetSemantics { }.drawWithContent { } else Modifier)
                        .then(if (floatingPill || dictating || discard != null) Modifier else Modifier.effectSurface(EffectSurface.INPUT_BAR, surface.tint))
                        .then(if (floatingPill) Modifier else Modifier.clipToBounds().semantics { isTraversalGroup = true }),
            ) {
                if (!floatingPill && !dictating) {
                    HorizontalDivider(modifier = returningPill, thickness = Dp.Hairline, color = MaterialTheme.colorScheme.outlineVariant)
                }
                val showingReply = replyVisible && reply != null
                // Start already settled on hydration and when system animations are disabled.
                val replyVisibility =
                    remember(enabled, jumpDock?.editor, showingReply.takeUnless { motionEnabled }) { MutableTransitionState(showingReply) }
                replyVisibility.targetState = showingReply
                val replyExitSize =
                    remember(showingReply) {
                        if (!showingReply && sendTravel?.releasingReply == true) MotdMotion.microSize else MotdMotion.contentSize
                    }
                AnimatedVisibility(
                    visibleState = replyVisibility,
                    modifier =
                        (if (toolsRegion != null && floatingPill) Modifier.offset { IntOffset(0, -ribbon.lift(this)) } else Modifier)
                            .reserveComposerJumpLane(jumpDock?.reveal)
                            .then(if (sendTravel == null) Modifier else Modifier.onSizeChanged { sendTravel.replyHeightPx = it.height }),
                    enter = expandVertically(animationSpec = MotdMotion.contentSize) + fadeIn(MotdMotion.fadeIn),
                    exit = shrinkVertically(animationSpec = replyExitSize) + fadeOut(MotdMotion.microFadeOut),
                ) {
                    if (sendTravel != null) {
                        DisposableEffect(sendTravel) { onDispose { sendTravel.replyHeightPx = 0 } }
                    }
                    // Retain the entire measured card only for the exit. Removing a wrapped
                    // warning before the shrink jumps the timeline and the departing bubble.
                    var lastReply by remember { mutableStateOf(reply) }
                    var lastWarning by remember { mutableStateOf(replyWarning) }
                    if (showingReply) {
                        SideEffect {
                            lastReply = reply
                            lastWarning = replyWarning
                        }
                    }
                    (if (showingReply) reply else lastReply)?.let {
                        ReplyBar(it, if (showingReply) replyWarning else lastWarning, enabled = showingReply && !dictating) {
                            if (showingReply && canEditDraft()) onCancelReply()
                        }
                    }
                }
                if (showRibbon && toolsRegion == null) Spacer(Modifier.height(ToolsRise))

                ComposerInputBand(
                    modifier = if (floatingPill) Modifier.padding(horizontal = 8.dp, vertical = verticalInset) else Modifier,
                    jumpDock = jumpDock,
                    buttonBottomInset = verticalInset + if (floatingPill) primaryVerticalInset else 0.dp,
                ) {
                    if (floatingPill && !dictating) ComposerPill()
                    if (showRibbon) {
                        ComposerRibbon(ribbon, floatingTools, surface.tint, composerInk) { Tools(it) }
                    }
                    Column {
                        if (dictating) {
                            if (dock?.geometry?.inline != true) {
                                Spacer(
                                    Modifier.layout { _, constraints ->
                                        val room = (constraints.maxHeight - collapsedMinimumHeight.roundToPx()).coerceAtLeast(0)
                                        layout(constraints.minWidth, constraints.constrainHeight(minOf(DictationRise.roundToPx(), room))) {}
                                    },
                                )
                            }
                        } else if (!floatingPill && toolsSurfaceVisible) {
                            Tools(returningAction)
                        }

                        Row(
                            modifier =
                                Modifier
                                    .testTag("chat_composer_input_row")
                                    .then(
                                        when {
                                            !floatingPill -> {
                                                Modifier.padding(horizontal = 8.dp, vertical = verticalInset)
                                            }

                                            toolsRegion != null && showToolsButton && !frozen && emojiPickerSession == null -> {
                                                Modifier.toolsHeadroom(toolsRegion, collapsedMinimumHeight)
                                            }

                                            else -> {
                                                Modifier
                                            }
                                        },
                                    ),
                            horizontalArrangement = Arrangement.spacedBy(if (composerStyle == ComposerStyle.COMPACT) 4.dp else 8.dp),
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            BoxWithConstraints(Modifier.weight(1f)) {
                                val reserveLeading = dock?.geometry?.reserveLeading == true && leadingAction == null
                                val extraActionWidth = ((dock?.geometry?.reserveTrailing ?: 0) - gestures.accessoryWidth).coerceAtLeast(0)
                                // Reserve the secondary mic by capability, not the first keystroke.
                                // A service grid and long nickname must still leave a usable caret line.
                                val nicknameMaxWidth =
                                    if (selfNick != null) {
                                        val actions = if (dictation == null) ComposerActionSize else ComposerActionSize * 2
                                        val trailing = primaryInset + actions + with(editorDensity) { extraActionWidth.toDp() }
                                        val leading =
                                            when {
                                                showToolsButton -> primaryInset + ComposerActionSize
                                                reserveLeading -> ComposerActionSize
                                                else -> 0.dp
                                            }
                                        minOf(92.dp, maxWidth * 0.30f, maxWidth - leading - trailing - 14.dp - 64.dp)
                                    } else {
                                        0.dp
                                    }
                                val showNick = nicknameMaxWidth > 0.dp
                                if (!floatingPill && !dictating) ComposerPill()
                                Row(
                                    modifier = Modifier.fillMaxWidth().onPlaced { gestures.editor = it }.testTag("chat_composer_input_area"),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    if (showToolsButton) {
                                        Box(
                                            Modifier
                                                .align(Alignment.Bottom)
                                                .padding(start = primaryInset, top = primaryVerticalInset, bottom = primaryVerticalInset),
                                        ) { ToolsButton() }
                                    } else if (reserveLeading) {
                                        Spacer(Modifier.width(ComposerActionSize))
                                    }
                                    if (showNick && selfNick != null) {
                                        Box(
                                            Modifier.padding(start = 8.dp).then(if (returningVoice) returningAction else Modifier).layout { measurable, constraints ->
                                                val nick = measurable.measure(constraints)
                                                layout(nick.width, nick.height) {
                                                    val textLayout = editorTextLayout
                                                    val paddingPx = if (expanded) 8.dp.toPx() else collapsedVerticalPadding.toPx()
                                                    val textHeight = textLayout?.size?.height?.toFloat() ?: nick.height.toFloat()
                                                    val viewport = editorViewportHeightPx.toFloat()
                                                    val visibleHeight = minOf(textHeight, (viewport - paddingPx * 2).coerceAtLeast(0f))
                                                    val top = if (expanded) paddingPx else (viewport - visibleHeight) / 2
                                                    val scroll = editorScrollState.value.toFloat()
                                                    val lineCenter =
                                                        textLayout?.let {
                                                            val line = it.getLineForVerticalPosition(scroll)
                                                            (it.getLineTop(line) + it.getLineBottom(line)) / 2 - scroll
                                                        } ?: textHeight / 2
                                                    nick.placeRelative(0, (top + lineCenter - nick.height / 2f).toInt().coerceAtLeast(0))
                                                }
                                            },
                                        ) {
                                            SenderLabel(
                                                sender = selfNick,
                                                color =
                                                    remember(selfNick, editorBackground, editorInk, nickColors, receivedBubbleColor) {
                                                        if (receivedBubbleColor == null) {
                                                            nickColors.nick(selfNick, editorInk, listOf(editorBackground), fallbackIsAuthored = true)
                                                        } else {
                                                            ensureContrast(nickColors.nick(selfNick, editorInk), listOf(editorBackground), MESSAGE_TEXT_CONTRAST)
                                                        }
                                                    },
                                                unread = false,
                                                modifier =
                                                    Modifier
                                                        .widthIn(max = nicknameMaxWidth)
                                                        .testTag("chat_composer_self_nick"),
                                            )
                                        }
                                        Spacer(Modifier.width(6.dp))
                                    }

                                    Box(
                                        Modifier
                                            .weight(1f)
                                            .then(editorModifier)
                                            .then(returningEditor)
                                            .layout { measurable, constraints ->
                                                val field = measurable.measure(constraints)
                                                editorViewportHeightPx = field.height
                                                layout(field.width, field.height) {
                                                    field.placeRelative(0, 0)
                                                    // Only sample the native styled/wrapped line and height limits
                                                    // after laying out a collapsed field. Using the expanded range
                                                    // for even one frame removes Expand and clamps the rail offset.
                                                    if (!expanded) collapsedOverflow = editorScrollState.maxValue in 1 until Int.MAX_VALUE
                                                }
                                            }.then(
                                                if (onFieldPositioned != null) Modifier.onGloballyPositioned { onFieldPositioned(it.boundsInWindow()) } else Modifier,
                                            ),
                                    ) {
                                        ComposerTextField(
                                            state = textFieldState,
                                            document = editorDocument,
                                            knownNicks = knownNicks,
                                            identityRules = identityRules,
                                            placeholder = placeholder,
                                            onFocusChanged = {
                                                inputFocused = it
                                                if (it) imeInteractionGeneration++
                                                if (!it) {
                                                    cycle = null
                                                    caretTrail?.clear()
                                                }
                                            },
                                            onFocused = { dismissEmojiPicker() },
                                            keyboard = editorKeyboard,
                                            frozen = frozen,
                                            concealed = returningVoice && hideActions,
                                            inputFocused = inputFocused,
                                            preview = if (dictating) dictation.preview else null,
                                            showListeningHint = showListeningHint,
                                            partial = listening?.provisionalText.orEmpty(),
                                            captureMotion = captureMotion,
                                            motionEnabled = motionEnabled,
                                            collapsedMinimumHeight = collapsedMinimumHeight,
                                            modifier =
                                                Modifier
                                                    .fillMaxWidth()
                                                    .onPreviewKeyEvent {
                                                        val event = it.nativeKeyEvent
                                                        if (canEditDraft()) completionKey(event) else event.keyCode != KeyEvent.KEYCODE_BACK
                                                    }.focusRequester(focusRequester)
                                                    .then(imageContentModifier),
                                            onTextPositioned = onFieldTextPositioned,
                                            contentStartPadding =
                                                when (composerStyle) {
                                                    ComposerStyle.COMFORTABLE -> if (showToolsButton) 4.dp else 16.dp
                                                    ComposerStyle.LARGE -> 12.dp
                                                    ComposerStyle.COMPACT -> if (showNick) 0.dp else 8.dp
                                                },
                                            contentEndPadding =
                                                when (composerStyle) {
                                                    ComposerStyle.COMFORTABLE -> 4.dp
                                                    ComposerStyle.LARGE -> 12.dp
                                                    ComposerStyle.COMPACT -> 8.dp
                                                },
                                            collapsedVerticalPadding = collapsedVerticalPadding,
                                            onTextLayout = { editorTextLayout = it },
                                            scrollState = editorScrollState,
                                            ircFormattingEnabled = ircFormattingEnabled,
                                            commandContextIsChannel = commandContextIsChannel,
                                            expanded = expanded,
                                            expandedHeight = expandedHeight,
                                            backgroundColor = editorBackground,
                                            contentColor = editorInk,
                                            cursorColor = if (dictation?.releasingForVoice == true) Color.Unspecified else composerCursor,
                                            caretTrail = caretTrail,
                                            onColor = {
                                                selectedRange()?.let { openColorSheet(editorDocument, it) }
                                            },
                                            onToggleStyle = { style, start, end ->
                                                publishDocument(editorDocument.toggleStyle(start, end, style))
                                            },
                                            onClearFormatting = { start, end ->
                                                publishDocument(editorDocument.clearFormatting(start, end))
                                            },
                                        )

                                        // A physical tap on the text field while the picker is open should
                                        // perform the same seamless handoff as the emoji toggle. Letting the
                                        // field receive that tap directly can make Android show the keyboard
                                        // before the complementary panel has been installed.
                                        if (!dictating && emojiPickerSession?.phase == EmojiPickerPhase.OPEN) {
                                            Box(
                                                modifier =
                                                    Modifier
                                                        .matchParentSize()
                                                        .clickable { dismissEmojiPicker() }
                                                        .semantics {
                                                            contentDescription = closeEmojiPickerDescription
                                                        },
                                            )
                                        }
                                    }

                                    val actionBand = Modifier.align(Alignment.Bottom).padding(vertical = primaryVerticalInset)
                                    if (extraActionWidth > 0) Spacer(Modifier.width(with(editorDensity) { extraActionWidth.toDp() }))
                                    // Keep the native wrapping width while inline accessories are hidden during dictation.
                                    val accessories =
                                        if (hideActions) {
                                            actionBand.width(with(editorDensity) { gestures.accessoryWidth.toDp() })
                                        } else {
                                            actionBand.then(returningAction).onSizeChanged { gestures.accessoryWidth = it.width }
                                        }
                                    Row(accessories) {
                                        if (!hideActions && !attachmentInToolbar && attachmentAction != null) {
                                            IconButton(
                                                onClick = attachmentAction,
                                                modifier = Modifier.size(48.dp).testTag("chat_composer_attachment"),
                                            ) {
                                                Icon(
                                                    Icons.Outlined.AttachFile,
                                                    contentDescription = stringResource(R.string.chat_composer_attachment),
                                                    tint = editorInk,
                                                )
                                            }
                                        }
                                    }
                                    if (sendPrimary && dictation != null) ComposerAction(actionBand, showSend = false)
                                    if (floatingPill) {
                                        ComposerAction(
                                            Modifier
                                                .align(Alignment.Bottom)
                                                .padding(end = primaryInset, top = primaryVerticalInset, bottom = primaryVerticalInset),
                                        )
                                    }
                                }
                            }

                            if (!floatingPill) ComposerAction()
                        }
                    }
                }

                EmojiPickerReplacementSurface(
                    session = emojiPickerSession.takeUnless { dictating },
                    contentHeightPx = pickerContentHeightPx,
                    searchOpen = emojiSearchOpen && emojiPickerSession?.phase == EmojiPickerPhase.OPEN,
                    onSearchOpenChange = { emojiSearchOpen = it },
                    readRestoringHeightPx = { if (collapsingResidual) restoringHeight.value.toInt() else null },
                    readImeContentHeightPx = readImeContentHeightPx,
                    onPick = { emoji -> applyEditorValue(insertAtCursor(editorValue, emoji)) },
                )
            }
        }
        if (dock != null && discard == null) {
            Box(Modifier.matchParentSize().consumeCaptureTouches())
            VoiceHoldSurface(
                hold = dock,
                recording = voiceRecording,
                dictation = dictation,
                held = hold != null,
                motionEnabled = motionEnabled,
                surface = surface.background,
                ink = composerInk,
                motion = captureMotion,
                onCancel = { finishCapture(dock.mode, VoiceGestureTarget.CANCEL) },
                onStop = { finishCapture(dock.mode, VoiceGestureTarget.NONE) },
                onSwitch = switchCapture,
                modifier = Modifier.matchParentSize(),
            )
        }
    }

    if (!dictating && ircFormattingEnabled && colorSheetVisible) {
        ComposerColorSheet(
            foreground = selectedForeground,
            background = selectedBackground,
            onForeground = { selectedForeground = it },
            onBackground = { selectedBackground = it },
            onCancel = {
                if (!canEditDraft()) return@ComposerColorSheet
                caretTrail?.let { trail ->
                    installRevision++
                    trail.installed(textFieldState.text.toString(), colorSelection)
                }
                textFieldState.edit { selection = colorSelection }
                restoreFocusAfterColor = true
                colorSheetVisible = false
            },
            onRemove = {
                publishDocument(editorDocument.applyColors(colorSelection.start, colorSelection.end, null, null), colorSelection)
                restoreFocusAfterColor = true
                colorSheetVisible = false
            },
            onApply = {
                val background = selectedBackground
                val foreground = selectedForeground ?: background?.let(::composerBackgroundForeground)
                // A single IRC color control uses one syntax for both channels.
                val useHex = foreground is IrcColor.Hex || background is IrcColor.Hex
                publishDocument(
                    editorDocument.applyColors(
                        colorSelection.start,
                        colorSelection.end,
                        if (useHex) foreground?.toComposerHex() else foreground,
                        if (useHex) background?.toComposerHex() else background,
                    ),
                    colorSelection,
                )
                restoreFocusAfterColor = true
                colorSheetVisible = false
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ComposerColorSheet(
    foreground: IrcColor?,
    background: IrcColor?,
    onForeground: (IrcColor?) -> Unit,
    onBackground: (IrcColor?) -> Unit,
    onCancel: () -> Unit,
    onRemove: () -> Unit,
    onApply: () -> Unit,
) {
    var editingBackground by remember { mutableStateOf(false) }
    val selected = if (editingBackground) background else foreground
    val onSelect = if (editingBackground) onBackground else onForeground
    val numericSelection = (selected as? IrcColor.Numeric)?.code
    val onNumericSelect: (Int) -> Unit = { onSelect(IrcColor.Numeric(it)) }
    ModalBottomSheet(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
        onDismissRequest = onCancel,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        modifier = Modifier.testTag("chat_composer_color_sheet"),
    ) {
        SheetSystemBars()
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 620.dp)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.chat_color_title), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.readableForeground(MaterialTheme.colorScheme.primary), modifier = Modifier.weight(1f))
                Button(onClick = onApply, modifier = Modifier.testTag("chat_composer_color_apply")) {
                    Text(stringResource(R.string.chat_color_apply))
                }
            }
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        onClick = { editingBackground = false },
                        colors =
                            readableTextButtonColors(
                                colors =
                                    androidx.compose.material3.ButtonDefaults.textButtonColors(
                                        containerColor = if (!editingBackground) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                                        contentColor = if (!editingBackground) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.primary,
                                    ),
                            ),
                    ) {
                        val label = stringResource(R.string.chat_color_text)
                        Text(if (editingBackground) label else stringResource(R.string.chat_color_selected, label))
                    }
                    TextButton(
                        onClick = { editingBackground = true },
                        colors =
                            readableTextButtonColors(
                                colors =
                                    androidx.compose.material3.ButtonDefaults.textButtonColors(
                                        containerColor = if (editingBackground) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                                        contentColor = if (editingBackground) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.primary,
                                    ),
                            ),
                    ) {
                        val label = stringResource(R.string.chat_color_background)
                        Text(if (editingBackground) stringResource(R.string.chat_color_selected, label) else label)
                    }
                    if (editingBackground) {
                        TextButton(onClick = { onBackground(null) }, colors = readableTextButtonColors()) { Text(stringResource(R.string.chat_color_no_background)) }
                    }
                }
                val previewBackground = background?.toComposerColor() ?: MaterialTheme.colorScheme.surfaceContainerHigh
                val previewInk =
                    if (foreground != null && background != null) {
                        IrcFormatState(foreground = foreground, background = background)
                            .toSpanStyle(container = previewBackground, revealSameColorIrcText = LocalRevealSameColorIrcText.current)
                            .color
                    } else {
                        val previewForeground =
                            (foreground ?: background?.let(::composerBackgroundForeground))?.toComposerColor()
                                ?: MaterialTheme.colorScheme.onSurface
                        ensureContrast(previewForeground, listOf(previewBackground))
                    }
                Surface(color = previewBackground, shape = MotdShapes.card) {
                    Text(
                        stringResource(R.string.chat_color_preview),
                        color = previewInk,
                        modifier = Modifier.fillMaxWidth().padding(12.dp).testTag("chat_composer_color_preview"),
                    )
                }
                Text(stringResource(R.string.chat_color_basic, 16), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.readableForeground(MaterialTheme.colorScheme.primary))
                ColorGrid(
                    colors = (0..15).toList(),
                    selected = numericSelection,
                    onSelect = onNumericSelect,
                    modifier = Modifier.height(96.dp),
                )
                ThemeColorSwatches(
                    selected = (selected as? IrcColor.Hex)?.rgb?.or(COMPOSER_OPAQUE_ALPHA),
                    onSelect = { onSelect(IrcColor.Hex(it and 0xFFFFFF)) },
                )
                Text(stringResource(R.string.chat_color_extended, 16, 98), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.readableForeground(MaterialTheme.colorScheme.primary))
                ColorGrid(
                    colors = (16..98).toList(),
                    selected = numericSelection,
                    onSelect = onNumericSelect,
                    modifier = Modifier.height(180.dp),
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                TextButton(onClick = onRemove, colors = readableTextButtonColors()) { Text(stringResource(R.string.chat_color_remove)) }
                TextButton(onClick = onCancel, colors = readableTextButtonColors()) { Text(stringResource(R.string.action_cancel)) }
            }
        }
    }
}

@Composable
private fun ColorGrid(
    colors: List<Int>,
    selected: Int?,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(8),
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items(colors, key = { it }) { code ->
            val color = composerPaletteColor(code)
            val labelColor = if (color.luminance() > 0.45f) Color.Black else Color.White
            Surface(
                modifier =
                    Modifier
                        .aspectRatio(1f)
                        .clickable { onSelect(code) }
                        .testTag("chat_color_$code")
                        .semantics { this.selected = selected == code },
                color = color,
                shape = CircleShape,
                border =
                    if (selected == code) {
                        androidx.compose.foundation.BorderStroke(3.dp, MaterialTheme.colorScheme.primary)
                    } else {
                        null
                    },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(code.toString().padStart(2, '0'), color = labelColor, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

private const val COMPOSER_OPAQUE_ALPHA = 0xFF000000.toInt()

private fun composerPaletteColor(code: Int): Color = Color(COMPOSER_OPAQUE_ALPHA or MIRC_COLORS[code])

private fun IrcColor.toComposerHex(): IrcColor.Hex =
    when (this) {
        is IrcColor.Hex -> this
        is IrcColor.Numeric -> IrcColor.Hex(MIRC_COLORS[code])
    }

private fun IrcColor.toComposerColor(): Color =
    when (this) {
        is IrcColor.Hex -> Color(COMPOSER_OPAQUE_ALPHA or rgb)
        is IrcColor.Numeric -> composerPaletteColor(code)
    }

private fun composerBackgroundForeground(background: IrcColor): IrcColor =
    when (background) {
        is IrcColor.Numeric -> IrcColor.Numeric(readableForeground(background.code))

        // The black/white WCAG contrast ratios cross at luminance 0.179.
        is IrcColor.Hex -> IrcColor.Hex(if (background.toComposerColor().luminance() >= 0.179f) 0 else 0xFFFFFF)
    }

/**
 * Hosts suggestions in a real popup immediately above the composer. A popup has its own hit-test
 * bounds, so rows remain clickable without contributing height or moving the input/timeline.
 */
@Composable
private fun AutocompleteOverlayLayout(
    modifier: Modifier = Modifier,
    showOverlay: Boolean,
    overlay: @Composable () -> Unit,
    anchor: @Composable BoxScope.() -> Unit,
) {
    var anchorWidthPx by remember { mutableIntStateOf(0) }
    var anchorTopPx by remember { mutableIntStateOf(0) }
    val safeDrawingInsets = WindowInsets.safeDrawing
    val density = LocalDensity.current
    val minHeight = with(density) { 48.dp.roundToPx() + 2 * AutocompleteVerticalPadding.roundToPx() }
    Box(
        modifier =
            modifier.onLayoutRectChanged(throttleMillis = 0, debounceMillis = 0) {
                anchorTopPx = it.positionInWindow.y
                anchorWidthPx = it.width
            },
    ) {
        anchor()
        if (
            showOverlay &&
            anchorWidthPx > 0 &&
            anchorTopPx - safeDrawingInsets.getTop(density) >= minHeight &&
            popupDisplayCanFit(minHeight)
        ) {
            Popup(
                popupPositionProvider = AutocompletePopupPositionProvider,
                properties =
                    PopupProperties(
                        focusable = false,
                        dismissOnBackPress = false,
                        dismissOnClickOutside = false,
                    ),
            ) {
                SubcomposeLayout { constraints ->
                    val maxHeight = minOf(constraints.maxHeight, anchorTopPx - safeDrawingInsets.getTop(this))
                    if (maxHeight < minHeight) {
                        layout(constraints.minWidth, constraints.minHeight) {}
                    } else {
                        val width = anchorWidthPx.coerceIn(constraints.minWidth, constraints.maxWidth)
                        val popupConstraints = constraints.copy(minWidth = width, maxWidth = width, maxHeight = maxHeight)
                        val panel = subcompose(Unit) { Box { overlay() } }.single().measure(popupConstraints)
                        layout(panel.width, panel.height) { panel.placeRelative(0, 0) }
                    }
                }
            }
        }
    }
}

@Composable
private fun popupDisplayCanFit(minHeight: Int): Boolean {
    val view = LocalView.current
    val frame = remember(view) { AndroidRect() }

    fun fits(): Boolean {
        view.getWindowVisibleDisplayFrame(frame)
        return frame.height() >= minHeight
    }

    var canFit by remember(view, minHeight) { mutableStateOf(fits()) }
    DisposableEffect(view, minHeight) {
        val observer = view.viewTreeObserver
        val listener =
            ViewTreeObserver.OnPreDrawListener {
                canFit = fits()
                true
            }
        observer.addOnPreDrawListener(listener)
        onDispose {
            val currentObserver = if (observer.isAlive) observer else view.viewTreeObserver
            if (currentObserver.isAlive) currentObserver.removeOnPreDrawListener(listener)
        }
    }
    return canFit
}

/**
 * Samples the live IME height wherever the caller needs it. The returned reader is stable, so
 * handing it to a layout keeps the read in that layout's measure phase instead of pinning the
 * animated inset to a composition scope.
 */
@Composable
private fun rememberImeContentHeightReader(overridePx: Int?): (Density) -> Int {
    val imeInsets = WindowInsets.ime
    val navigationBarsInsets = WindowInsets.navigationBars
    val latestOverridePx by rememberUpdatedState(overridePx)
    return remember(imeInsets, navigationBarsInsets) {
        { density ->
            latestOverridePx ?: imeContentHeightPx(
                imeBottomPx = imeInsets.getBottom(density),
                navigationBarsBottomPx = navigationBarsInsets.getBottom(density),
            )
        }
    }
}

@Composable
private fun EmojiPickerReplacementSurface(
    session: EmojiPickerSession?,
    contentHeightPx: Int,
    searchOpen: Boolean,
    onSearchOpenChange: (Boolean) -> Unit,
    readRestoringHeightPx: () -> Int?,
    readImeContentHeightPx: (Density) -> Int,
    onPick: (String) -> Unit,
) {
    // Stay composed after first open: category selection, scroll position and loaded metadata
    // survive keyboard handoffs and downloaded-font changes.
    if (contentHeightPx <= 0) return
    Layout(
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag("chat_composer_emoji_panel")
                .clipToBounds(),
        content = {
            // Measure the picker once at the captured keyboard height. Only the clipping viewport
            // changes during the IME animation, so the pager/grid does not relayout every frame.
            EmojiPickerPanel(
                onPick = onPick,
                searchOpen = searchOpen,
                onSearchOpenChange = onSearchOpenChange,
                modifier = Modifier.fillMaxWidth(),
            )
        },
    ) { measurables, constraints ->
        val fullHeightPx = contentHeightPx.coerceAtMost(constraints.maxHeight)
        // Measure-phase inset read: the ancestor `imePadding()` samples the very same frame, so the
        // input row never moves by one frame of keyboard travel and the timeline viewport is stable.
        val visibleHeightPx =
            if (searchOpen) {
                fullHeightPx
            } else {
                session?.let {
                    emojiPickerReplacementHeight(
                        capturedImeHeightPx =
                            if (it.phase == EmojiPickerPhase.RESTORING_IME) {
                                readRestoringHeightPx() ?: it.capturedImeHeightPx
                            } else {
                                contentHeightPx
                            },
                        currentImeHeightPx = readImeContentHeightPx(this),
                    ).coerceAtMost(fullHeightPx)
                } ?: 0
            }
        val placeable =
            measurables.single().measure(
                constraints.copy(minHeight = fullHeightPx, maxHeight = fullHeightPx),
            )
        layout(placeable.width, visibleHeightPx) {
            placeable.placeRelative(0, 0)
        }
    }
}

private fun completedCommandEnd(text: String): Int? {
    if (!text.startsWith("/") || text.startsWith("//")) return null
    val separator = text.indexOfFirst { it.isWhitespace() }
    if (separator > 1) return separator
    return text.length.takeIf { separator == -1 && COMMAND_HINTS.any { hint -> hint.equals(text, ignoreCase = true) } }
}

private fun Char.isComposerNickChar(): Boolean = isLetterOrDigit() || this in "_-[]{}\\|^`"

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BoxScope.ComposerTextField(
    state: TextFieldState,
    document: IrcEditorDocument,
    knownNicks: Set<String>,
    identityRules: IrcIdentityRules,
    placeholder: String,
    onFocusChanged: (Boolean) -> Unit,
    onFocused: () -> Unit,
    keyboard: SoftwareKeyboardController?,
    frozen: Boolean,
    concealed: Boolean,
    inputFocused: Boolean,
    preview: TextFieldValue?,
    showListeningHint: Boolean,
    partial: String,
    captureMotion: CaptureMotion?,
    motionEnabled: Boolean,
    collapsedMinimumHeight: Dp,
    onTextLayout: (TextLayoutResult) -> Unit,
    modifier: Modifier = Modifier,
    onTextPositioned: ((Offset) -> Unit)? = null,
    contentStartPadding: Dp = 4.dp,
    contentEndPadding: Dp = 4.dp,
    collapsedVerticalPadding: Dp,
    scrollState: ScrollState,
    ircFormattingEnabled: Boolean = false,
    commandContextIsChannel: Boolean?,
    expanded: Boolean = false,
    expandedHeight: Dp = 148.dp,
    onColor: () -> Unit = {},
    onToggleStyle: (IrcTextStyle, Int, Int) -> Unit = { _, _, _ -> },
    onClearFormatting: (Int, Int) -> Unit = { _, _ -> },
    backgroundColor: Color,
    contentColor: Color,
    cursorColor: Color,
    caretTrail: ComposerCaretTrail?,
) {
    fun allowedSelection(): TextRange? {
        val text = state.text.toString()
        val allowed = if (ircFormattingEnabled) composerFormattingRange(text, commandContextIsChannel != null, identityRules) else null
        val selection = state.selection
        val end = allowed?.last?.plus(1) ?: return null
        return selection.takeIf {
            if (it.collapsed) it.start in allowed.first..end else it.min >= allowed.first && it.max <= end
        }
    }

    val selection = allowedSelection()
    val hasSelection = selection?.collapsed == false
    val boldSelected = selection?.let { document.isStyleSelected(it.start, it.end, IrcTextStyle.BOLD) } == true
    val latestDocument = rememberUpdatedState(document)
    val fieldBackground = backgroundColor
    val fieldForeground = contentColor
    val selectionScheme = MaterialTheme.colorScheme
    val adjustSelectionReadability = LocalAdjustPaletteReadability.current
    val selectionColors =
        if (frozen) {
            // Handles live in separate popups, outside the editor's drawing layer.
            remember { TextSelectionColors(Color.Transparent, Color.Transparent) }
        } else if (adjustSelectionReadability) {
            remember(cursorColor, fieldBackground, fieldForeground) {
                TextSelectionColors(
                    handleColor = cursorColor,
                    backgroundColor = composerSelectionBackground(fieldForeground, fieldBackground, cursorColor),
                )
            }
        } else {
            selectionScheme.readableSelectionColors(
                background = fieldBackground,
                ink = fieldForeground,
                preferred = TextSelectionColors(cursorColor, cursorColor.copy(alpha = 0.4f)),
            )
        }
    val commandBackground = MaterialTheme.colorScheme.primary
    val commandForeground = MaterialTheme.colorScheme.onPrimary
    val commandFontSize = MaterialTheme.typography.bodyMedium.fontSize
    val nickColors = LocalNickColors.current
    val mentionColor = rememberMentionColor(knownNicks, nickColors, identityRules)
    val mentionsActive = knownNicks.isNotEmpty() && nickColors.enabled
    val text = state.text.toString()
    val prefixChip =
        if (mentionsActive && !text.startsWith("/")) {
            val end = text.indexOfFirst { !it.isComposerNickChar() }
            if (end > 0 && end < text.length && text[end] == ':') {
                mentionColor(text.substring(0, end))?.let { end + 1 to it }
            } else {
                null
            }
        } else {
            null
        }
    val commandAware = commandContextIsChannel != null
    val commandEnd = if (ircFormattingEnabled && commandAware) completedCommandEnd(text) else null
    val commandHint =
        if (!frozen && commandContextIsChannel != null && state.selection == TextRange(text.length)) {
            remainingCommandParameters(text, commandContextIsChannel)
                .map { parameter ->
                    val label = stringResource(parameter.label)
                    if (parameter.optional) "[$label]" else "<$label>"
                }.joinToString(" ")
                .takeIf { it.isNotEmpty() }
        } else {
            null
        }
    val emojiRenderer = LocalEmojiRenderer.current
    val editorTextStyle =
        MaterialTheme.typography.bodyLarge
            .copy(color = fieldForeground, textDirection = TextDirection.Content)
            .let { emojiRenderer?.textStyle(it) ?: it }
    var textLayout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val hint = if (showListeningHint) stringResource(R.string.composer_dictation_listening) else null
    val hintSelection = if (hint != null) state.selection else TextRange.Zero
    val displayed =
        preview ?: hint?.let {
            remember(text, hintSelection, it) { TextFieldValue(text, hintSelection).insertDictation(it) }
        }
    // Keep both transformations stable: replacing the transformed field or setting readOnly
    // ends the native session. Unlike an output transformation the sibling preview below
    // cannot leak unconfirmed speech to getTextBeforeCursor, surrounding text, or undo.
    val freezeInput by rememberUpdatedState(frozen)
    val inputTransformation = remember { InputTransformation { if (freezeInput) revertAllChanges() } }
    val latestEmojiRenderer = rememberUpdatedState(emojiRenderer)
    val latestMentionColor = rememberUpdatedState(mentionColor.takeIf { mentionsActive })
    val latestBackground = rememberUpdatedState(fieldBackground)
    val latestForeground = rememberUpdatedState(fieldForeground)
    val revealSameColorIrcText = LocalRevealSameColorIrcText.current
    val latestRevealSameColorIrcText = rememberUpdatedState(revealSameColorIrcText)
    val outputTransformation =
        remember(ircFormattingEnabled, commandAware, commandForeground, commandFontSize) {
            // OutputTransformation identity is part of BasicTextField's input-session state.
            // Read renderer, surface and live roster updates without replacing it.
            OutputTransformation {
                val colorMention = latestMentionColor.value
                if (ircFormattingEnabled || colorMention != null || latestEmojiRenderer.value != null) {
                    val visibleText = toString()
                    var concealed: MutableList<AnnotatedString.Range<SpanStyle>>? = null
                    if (ircFormattingEnabled) {
                        val displayed = latestDocument.value.let { if (it.text == visibleText) it else it.replaceText(visibleText) }
                        val reveal = latestRevealSameColorIrcText.value
                        displayed.runs.forEach { run ->
                            val style = run.state.toSpanStyle(latestBackground.value, latestForeground.value, revealSameColorIrcText = reveal)
                            if (!reveal && style.hasMatchingIrcColors()) {
                                val spans = concealed ?: mutableListOf<AnnotatedString.Range<SpanStyle>>().also { concealed = it }
                                spans.add(AnnotatedString.Range(style, run.start, run.end))
                            } else {
                                addStyle(style, run.start, run.end)
                            }
                        }
                        if (commandAware) {
                            completedCommandEnd(visibleText)?.let { end ->
                                addStyle(SpanStyle(color = commandForeground, fontFamily = FontFamily.Monospace, fontSize = commandFontSize), 0, end)
                            }
                        }
                    }
                    if (colorMention != null && !visibleText.startsWith("/")) {
                        var i = 0
                        while (i < visibleText.length) {
                            val start = i
                            val atMention = visibleText[i] == '@' && i + 1 < visibleText.length && visibleText[i + 1].isComposerNickChar()
                            if (atMention) i++
                            if (!visibleText[i].isComposerNickChar()) {
                                i++
                                continue
                            }
                            val nickStart = i
                            while (i < visibleText.length && visibleText[i].isComposerNickChar()) i++
                            val color = colorMention(visibleText.substring(nickStart, i)) ?: continue
                            addStyle(SpanStyle(color = color), start, i)
                        }
                    }
                    // Mention coloring must not reveal intentionally concealed IRC text.
                    concealed?.forEach { addStyle(it.item, it.start, it.end) }
                    latestEmojiRenderer.value?.addStyles(this)
                }
            }
        }
    val contextMenuModifier =
        if (frozen || expanded && ircFormattingEnabled) {
            // Do not cover the preview or expanded formatting toolbar with a selection popup.
            Modifier.filterTextContextMenuComponents { false }
        } else if (!ircFormattingEnabled) {
            Modifier
        } else {
            val resources = LocalResources.current
            Modifier.appendTextContextMenuComponents {
                if (hasSelection) {
                    separator()

                    fun styleItem(
                        style: IrcTextStyle,
                        label: Int,
                    ) {
                        item(key = "irc-${style.name}", label = resources.getString(label)) {
                            close()
                            val current = allowedSelection() ?: return@item
                            onToggleStyle(style, current.start, current.end)
                        }
                    }
                    styleItem(IrcTextStyle.BOLD, if (boldSelected) R.string.chat_format_remove_bold else R.string.chat_format_bold)
                    styleItem(IrcTextStyle.ITALIC, R.string.chat_format_italic)
                    styleItem(IrcTextStyle.UNDERLINE, R.string.chat_format_underline)
                    styleItem(IrcTextStyle.STRIKETHROUGH, R.string.chat_format_strikethrough)
                    styleItem(IrcTextStyle.MONOSPACE, R.string.chat_format_monospace)
                    item(key = "irc-color", label = resources.getString(R.string.chat_format_color)) {
                        close()
                        onColor()
                    }
                    item(key = "irc-clear", label = resources.getString(R.string.chat_format_clear)) {
                        close()
                        val current = allowedSelection() ?: return@item
                        onClearFormatting(current.start, current.end)
                    }
                }
            }
        }

    val travel = LocalSendTravel.current
    val editorPaint =
        if (displayed != null) {
            Modifier.drawWithContent { }
        } else if (travel == null || frozen || !motionEnabled) {
            Modifier
        } else {
            Modifier.drawWithContent {
                if (state.text.isNotEmpty()) return@drawWithContent drawContent()
                if (travel.coversField) return@drawWithContent
                val line = travel.sourceLine ?: return@drawWithContent drawContent()
                val inset = contentStartPadding.roundToPx().toFloat()
                val x = if (layoutDirection == LayoutDirection.Ltr) inset else size.width - inset - line.size.width
                val y = ((size.height - line.size.height) / 2).roundToInt()
                drawText(line, topLeft = Offset(x, y.toFloat()))
            }
        }
    CompositionLocalProvider(
        LocalTextSelectionColors provides selectionColors,
        LocalSoftwareKeyboardController provides keyboard,
    ) {
        BasicTextField(
            state = state,
            inputTransformation = inputTransformation,
            onKeyboardAction = { performDefaultAction -> if (!freezeInput) performDefaultAction() },
            modifier =
                modifier
                    .then(editorPaint)
                    .then(contextMenuModifier)
                    .heightIn(
                        min = if (expanded) expandedHeight else collapsedMinimumHeight,
                        max = if (expanded) expandedHeight else 148.dp,
                    ).onFocusChanged {
                        onFocusChanged(it.isFocused)
                        if (it.isFocused) onFocused()
                    }.testTag("chat_composer_field")
                    .then(
                        if (frozen || concealed) {
                            Modifier.clearAndSetSemantics { focused = inputFocused }
                        } else {
                            Modifier.semantics { commandHint?.let { stateDescription = it } }
                        },
                    ),
            textStyle = editorTextStyle,
            cursorBrush = SolidColor(cursorColor),
            keyboardOptions =
                KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = ImeAction.Default,
                ),
            lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = if (expanded) Int.MAX_VALUE else 6),
            outputTransformation = outputTransformation,
            scrollState = scrollState,
            onTextLayout = { getResult ->
                textLayout = getResult()
                textLayout?.let {
                    if (displayed == null) onTextLayout(it)
                }
            },
            decorator = { inner ->
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(
                                start = contentStartPadding,
                                end = contentEndPadding,
                                top = if (expanded) 8.dp else collapsedVerticalPadding,
                                bottom = if (expanded) 4.dp else collapsedVerticalPadding,
                            ),
                    contentAlignment = if (expanded) Alignment.TopStart else Alignment.CenterStart,
                ) {
                    if (!frozen && state.text.isEmpty()) {
                        val placeholderColor =
                            remember(fieldForeground, fieldBackground) {
                                val muted = fieldForeground.copy(alpha = fieldForeground.alpha * 0.65f).compositeOver(fieldBackground)
                                ensureContrast(muted, listOf(fieldBackground))
                            }
                        Text(
                            placeholder,
                            style = MaterialTheme.typography.bodyLarge,
                            color = placeholderColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    ComposerInlineHint(
                        hint = commandHint,
                        draft = text,
                        style = editorTextStyle,
                        readTextLayout = { textLayout },
                        readScroll = { scrollState.value },
                        modifier =
                            if (caretTrail == null) {
                                Modifier
                            } else {
                                val ink = cursorColor.toArgb()
                                Modifier.drawWithContent {
                                    drawContent()
                                    with(caretTrail) { paint(textLayout, state.selection, scrollState.value, ink) }
                                }
                            },
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .then(if (commandEnd != null) Modifier.testTag("chat_composer_command_chip") else Modifier)
                                    .then(if (prefixChip != null) Modifier.testTag("chat_composer_nick_chip") else Modifier)
                                    .drawWithCache {
                                        val end = commandEnd ?: prefixChip?.first ?: return@drawWithCache onDrawBehind {}
                                        val color = if (commandEnd != null) commandBackground else prefixChip!!.second.copy(alpha = 0.16f)
                                        val layout = textLayout?.takeIf { it.layoutInput.text.text == text } ?: return@drawWithCache onDrawBehind {}
                                        val horizontalPadding = 3.dp.toPx()
                                        val verticalPadding = 1.dp.toPx()
                                        val radius = CornerRadius(6.dp.toPx())
                                        val path = Path()
                                        // ponytail: paint behind the same editor glyphs; no second field or draft state.
                                        for (line in 0..layout.getLineForOffset(end - 1)) {
                                            val start = layout.getLineStart(line)
                                            val lineEnd = minOf(end, layout.getLineEnd(line, visibleEnd = true))
                                            if (lineEnd <= start) continue
                                            val bounds = layout.getPathForRange(start, lineEnd).getBounds()
                                            val padded = Rect(bounds.left - horizontalPadding, bounds.top - verticalPadding, bounds.right + horizontalPadding, bounds.bottom + verticalPadding)
                                            path.addRoundRect(RoundRect(padded, radius))
                                        }
                                        onDrawBehind { drawPath(path, color) }
                                    }.then(
                                        if (displayed == null && onTextPositioned != null) Modifier.onGloballyPositioned { onTextPositioned(it.positionInWindow()) } else Modifier,
                                    ),
                        ) {
                            inner()
                        }
                    }
                }
            },
        )
    }
    if (displayed != null) {
        val (projected, caret) =
            if (hint == null) {
                remember(displayed) {
                    val (document, selection) = IrcEditorDocument.fromRaw(displayed.text, displayed.selection.start, displayed.selection.end)
                    document to selection.last
                }
            } else {
                remember(displayed, document, hintSelection, text) {
                    val base = document.replaceText(text)
                    val inserted = displayed.text.length - (text.length - hintSelection.length)
                    val states =
                        buildList(displayed.text.length) {
                            addAll(base.states.subList(0, hintSelection.min))
                            repeat(inserted) { add(base.pendingState) }
                            addAll(base.states.subList(hintSelection.max, text.length))
                        }
                    base.copy(text = displayed.text, states = states) to displayed.selection.end
                }
            }
        val glint =
            when {
                hint != null -> {
                    val range = TextRange(caret - hint.length, caret)
                    val formatFill =
                        projected.states[range.start]
                            .takeIf { ircFormattingEnabled }
                            ?.toSpanStyle()
                            ?.background
                    rememberListeningGlint(range, cursorColor, formatFill?.takeUnless { it == Color.Unspecified } ?: backgroundColor, motionEnabled)
                }

                partial.isNotEmpty() -> {
                    rememberDictationGlint(partial, caret, projected, ircFormattingEnabled, backgroundColor, cursorColor, motionEnabled)
                }

                else -> {
                    null
                }
            }
        val hintDirection =
            if (hint != null) {
                val direction = textLayout?.takeIf { it.layoutInput.text.text == text }?.getParagraphDirection(hintSelection.min)
                if (direction == ResolvedTextDirection.Rtl || direction == null && LocalLayoutDirection.current == LayoutDirection.Rtl) {
                    TextDirection.Rtl
                } else {
                    TextDirection.Ltr
                }
            } else {
                null
            }
        val words =
            remember(
                projected,
                glint,
                hintDirection,
                ircFormattingEnabled,
                revealSameColorIrcText,
                mentionsActive,
                mentionColor,
                fieldForeground,
                fieldBackground,
                commandForeground,
                commandFontSize,
            ) {
                buildAnnotatedString {
                    if (mentionsActive && !projected.text.startsWith("/")) {
                        appendMentionColored(projected.text, mentionColor)
                    } else {
                        append(projected.text)
                    }
                    if (ircFormattingEnabled) {
                        projected.runs.forEach {
                            addStyle(it.state.toSpanStyle(fieldBackground, fieldForeground, revealSameColorIrcText = revealSameColorIrcText), it.start, it.end)
                        }
                        completedCommandEnd(projected.text)?.let { end ->
                            addStyle(SpanStyle(color = commandForeground, fontFamily = FontFamily.Monospace, fontSize = commandFontSize), 0, end)
                        }
                    }
                    glint?.let {
                        if (hintDirection != null) {
                            // A label in a different language must not change the draft's paragraph direction.
                            val start = projected.text.lastIndexOf('\n', it.range.start - 1) + 1
                            val end =
                                projected.text
                                    .indexOf('\n', it.range.end)
                                    .takeIf { end -> end >= 0 }
                                    ?.plus(1) ?: projected.text.length
                            addStyle(ParagraphStyle(textDirection = hintDirection), start, end)
                        }
                        addStyle(it.style, it.range.start, it.range.end)
                    }
                }
            }
        val previewScroll = rememberScrollState(remember { scrollState.value })
        var previewLayout by remember { mutableStateOf<TextLayoutResult?>(null) }
        LaunchedEffect(words.text, caret) {
            snapshotFlow {
                val layout = previewLayout?.takeIf { it.layoutInput.text.text == words.text } ?: return@snapshotFlow null
                layout.getCursorRect(caret) to previewScroll.viewportSize
            }.collect { measured ->
                val (cursor, viewport) = measured ?: return@collect
                if (viewport == 0) return@collect
                val scroll = previewScroll.value
                when {
                    cursor.bottom > scroll + viewport -> previewScroll.scrollTo(ceil(cursor.bottom).toInt() - viewport)
                    cursor.top < scroll -> previewScroll.scrollTo(cursor.top.toInt())
                }
            }
        }
        Box(
            Modifier
                .matchParentSize()
                .padding(
                    start = contentStartPadding,
                    end = contentEndPadding,
                    top = if (expanded) 8.dp else collapsedVerticalPadding,
                    bottom = if (expanded) 4.dp else collapsedVerticalPadding,
                ),
            contentAlignment = if (expanded) Alignment.TopStart else Alignment.CenterStart,
        ) {
            EmojiBasicText(
                text = words,
                style = editorTextStyle,
                modifier =
                    Modifier
                        .then(
                            if (hint != null) {
                                Modifier.testTag("composer_dictation_listening_hint").semantics { hideFromAccessibility() }
                            } else {
                                Modifier.testTag("composer_dictation_preview")
                            },
                        ).fillMaxWidth()
                        .discardSource(if (hint == null) captureMotion else null) { viewport ->
                            val layout = previewLayout?.takeIf { it.layoutInput.text.text == words.text } ?: return@discardSource null
                            spokenInk(layout, text, state.selection, caret, previewScroll.value, viewport)
                        }.verticalScroll(previewScroll, enabled = false)
                        .then(
                            if (hint != null) {
                                Modifier
                            } else {
                                Modifier.drawWithContent {
                                    drawContent()
                                    val layout = previewLayout?.takeIf { it.layoutInput.text.text == words.text } ?: return@drawWithContent
                                    val cursor = layout.getCursorRect(caret)
                                    drawLine(cursorColor, cursor.topLeft, cursor.bottomLeft, strokeWidth = 2.dp.toPx())
                                }
                            },
                        ).then(if (onTextPositioned != null) Modifier.onGloballyPositioned { onTextPositioned(it.positionInWindow()) } else Modifier),
                onTextLayout = {
                    previewLayout = it
                    glint?.laidOut(it)
                    onTextLayout(it)
                },
            )
        }
    }
    if (frozen || concealed) {
        // Do not let a tap request focus, show the IME, or begin a selection drag.
        Box(Modifier.matchParentSize().consumeCaptureTouches())
    }
}

@Composable
private fun ComposerInlineHint(
    hint: String?,
    draft: String,
    style: TextStyle,
    readTextLayout: () -> TextLayoutResult?,
    readScroll: () -> Int,
    modifier: Modifier = Modifier,
    editorContent: @Composable () -> Unit,
) {
    Layout(
        modifier = modifier,
        content = {
            editorContent()
            if (hint != null) {
                BasicText(
                    hint,
                    modifier = Modifier.testTag("chat_composer_command_hint").clearAndSetSemantics { hideFromAccessibility() },
                    style = style.copy(color = style.color.copy(alpha = style.color.alpha * 0.6f)),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
    ) { measurables, constraints ->
        val editor = measurables[0].measure(constraints)
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else editor.width
        val textLayout = if (measurables.size > 1) readTextLayout()?.takeIf { it.layoutInput.text.text == draft } else null
        if (textLayout == null || width == 0) {
            layout(width, editor.height) { editor.placeRelative(0, 0) }
        } else {
            val caret = textLayout.getCursorRect(draft.length)
            val line = textLayout.getLineForOffset(draft.length)
            val rtl = textLayout.getParagraphDirection(draft.length) == ResolvedTextDirection.Rtl
            val editorLeft = if (layoutDirection == LayoutDirection.Rtl) width - editor.width else 0
            val gap = 6.dp.roundToPx()
            val edge = editorLeft + if (rtl) caret.left.roundToInt() - gap else caret.right.roundToInt() + gap
            val available = if (rtl) edge else width - edge
            val ghost = measurables[1].measure(Constraints(maxWidth = width, maxHeight = constraints.maxHeight))
            val inline = ghost.width <= available && ghost[FirstBaseline] == ghost[LastBaseline]
            val scroll = readScroll()
            val top =
                if (inline) {
                    (textLayout.getLineBaseline(line).roundToInt() - ghost[FirstBaseline] - scroll).coerceAtLeast(0)
                } else {
                    (textLayout.getLineBottom(line).roundToInt() - scroll).coerceAtLeast(0)
                }
            val height = maxOf(editor.height, top + ghost.height).coerceAtMost(constraints.maxHeight)
            val anchor =
                when {
                    inline -> edge
                    rtl -> width
                    else -> 0
                }
            layout(width, height) {
                editor.placeRelative(0, 0)
                if (caret.bottom > scroll && caret.top < scroll + editor.height && top + ghost.height <= height) {
                    ghost.place(if (rtl) anchor - ghost.width else anchor, top)
                }
            }
        }
    }
}

fun insertAtCursor(
    value: TextFieldValue,
    insertion: String,
): TextFieldValue {
    val start = value.selection.min
    val end = value.selection.max
    val text = value.text.replaceRange(start, end, insertion)
    return TextFieldValue(text = text, selection = TextRange(start + insertion.length))
}

internal data class EmojiQuery(
    val start: Int,
    val end: Int,
    val query: String,
)

internal fun activeEmojiQuery(value: TextFieldValue): EmojiQuery? {
    if (!value.selection.collapsed) return null
    val formatted = if (containsIrcFormatting(value.text)) parseIrcFormatting(value.text) else null
    val text = formatted?.visibleText ?: value.text
    val visibleCursor = formatted?.visibleOffset(value.selection.start) ?: value.selection.start
    val tokenStart = text.lastIndexOfAny(charArrayOf(' ', '\n', '\t'), startIndex = visibleCursor - 1) + 1
    if (tokenStart >= visibleCursor || text.getOrNull(tokenStart) != ':') return null
    val query = text.substring(tokenStart + 1, visibleCursor)
    if (query.isEmpty() || query.any { !it.isLetterOrDigit() && it != '_' && it != '-' }) return null
    val rawStart = formatted?.rawToVisible?.indexOfLast { it == tokenStart }?.coerceAtLeast(0) ?: tokenStart
    return EmojiQuery(rawStart, value.selection.start, query)
}

internal fun replaceEmojiQuery(
    value: TextFieldValue,
    query: EmojiQuery,
    emoji: String,
): TextFieldValue {
    val text = value.text.replaceRange(query.start, query.end, emoji)
    return value.copy(text = text, selection = TextRange(query.start + emoji.length))
}

@Composable
private fun EmojiAutocompletePanel(
    suggestions: List<EmojiSearchEntry>,
    onPick: (EmojiSearchEntry) -> Unit,
    color: Color,
    contentColor: Color,
    tonalElevation: Dp,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().effectSurface(io.github.trevarj.motd.data.prefs.EffectSurface.MENU, color, MotdShapes.card).testTag("chat_composer_emoji_autocomplete"),
        color = Color.Transparent,
        contentColor = contentColor,
        shape = MotdShapes.card,
        tonalElevation = tonalElevation,
    ) {
        LazyColumn(Modifier.heightIn(max = 240.dp)) {
            lazyItems(suggestions, key = { it.emoji }) { suggestion ->
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .composerAutocompleteClick { onPick(suggestion) }
                            .heightIn(min = 48.dp)
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(suggestion.emoji, fontSize = 24.sp)
                    Text(
                        suggestion.name,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun ReplyBar(
    reply: ComposerReply,
    warning: String?,
    enabled: Boolean,
    onCancel: () -> Unit,
) {
    val fill = MaterialTheme.colorScheme.primaryContainer
    val nickColors = LocalNickColors.current
    val accent = nickColors.nick(reply.sender, MaterialTheme.colorScheme.primary, listOf(fill), fallbackIsAuthored = true)
    val bodyInk = readingInk(MaterialTheme.colorScheme)
    val adjustPaletteReadability = LocalAdjustPaletteReadability.current
    val bodyColor =
        remember(bodyInk, fill, adjustPaletteReadability) {
            if (adjustPaletteReadability) ensureContrast(bodyInk, listOf(fill), MESSAGE_TEXT_CONTRAST) else bodyInk
        }
    Surface(
        modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 8.dp).testTag("chat_composer_reply_bar"),
        shape = MotdShapes.card,
        color = fill,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .width(3.dp)
                    .height(36.dp)
                    .clip(CircleShape)
                    .background(accent),
            )
            Column(Modifier.weight(1f).padding(horizontal = 10.dp).revealOnChange(reply)) {
                Text(
                    stringResource(R.string.chat_composer_replying_to, reply.sender),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = accent,
                )
                Text(
                    reply.text,
                    style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Content),
                    color = bodyColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (warning != null) {
                    Row(
                        modifier = Modifier.padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(Icons.Outlined.Info, contentDescription = null, modifier = Modifier.size(14.dp), tint = bodyColor)
                        Text(
                            text = warning,
                            modifier = Modifier.testTag("chat_composer_reply_warning"),
                            style = MaterialTheme.typography.labelSmall,
                            color = bodyColor,
                        )
                    }
                }
            }
            PressIconButton(onClick = onCancel, enabled = enabled, modifier = Modifier.size(44.dp)) { face ->
                Icon(Icons.Filled.Close, stringResource(R.string.chat_composer_cancel_reply), modifier = face)
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun ComposerPreview() =
    MotdTheme {
        Composer(TextFieldValue("hello there"), {}, {}, true, onAttachment = {})
    }

@Preview(showBackground = true, widthDp = 320)
@Composable
private fun ComposerNarrowMultilinePreview() =
    MotdTheme {
        Composer(TextFieldValue("A longer draft that wraps across\nmultiple lines"), {}, {}, true, onAttachment = {})
    }

@Preview(showBackground = true)
@Composable
private fun ComposerReplyPreview() =
    MotdTheme {
        Composer(TextFieldValue(""), {}, {}, true, reply = ComposerReply("alice", "welcome to the channel!"), onAttachment = {})
    }
