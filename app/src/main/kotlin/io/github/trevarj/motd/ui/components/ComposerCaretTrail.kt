package io.github.trevarj.motd.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.data.prefs.ComposerCaretTrailStyle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.floor
import kotlin.math.round

internal class ComposerCaretTrail(
    private val scope: CoroutineScope,
    style: ComposerCaretTrailStyle = ComposerCaretTrailStyle.TORPEDO,
    private val nowNanos: () -> Long = System::nanoTime,
) {
    private val durationScale = scope.coroutineContext[MotionDurationScale]
    private val followsCaret = style == ComposerCaretTrailStyle.CLASSIC || style == ComposerCaretTrailStyle.MOTION_BLUR
    private val effect by lazy(LazyThreadSafetyMode.NONE) {
        if (followsCaret) ComposerCaretMotion(style) else ComposerCaretParticles(style)
    }
    private var emitting = false
    private var frame by mutableLongStateOf(0L)
    private var activeAt = 0L
    private var lastEmission = 0L
    private var pendingAt = 0L
    private var pendingText: String? = null
    private var pendingOffset = 0
    private var activeText: String? = null
    private var activeOffset = 0
    private var installedText: String? = null
    private var installedSelection = TextRange.Zero
    private var painted = false
    private var lastCaret: Rect? = null
    private var viewport = Size.Unspecified
    private var previousScroll = 0
    private var previousDensity = 0f
    private var previousFontScale = 0f
    private var ticker: Job? = null

    fun installed(
        text: String,
        selection: TextRange,
    ) {
        installedText = text
        installedSelection = selection
    }

    fun consumeInstall(
        text: String,
        selection: TextRange,
    ): Boolean? {
        val installed = installedText ?: return null
        installedText = null
        return installed == text && installedSelection == selection
    }

    fun edit(
        text: String,
        selection: TextRange,
    ) {
        if (!selection.collapsed || durationScale?.scaleFactor == 0f) {
            clear()
            return
        }
        pendingText = text
        pendingOffset = selection.start
        pendingAt = nowNanos()
        if (ticker?.isActive == true) return
        ticker =
            scope.launch {
                while (pendingText != null || activeText != null) {
                    withFrameNanos {
                        val now = nowNanos()
                        pendingText?.let {
                            activeText = it
                            activeOffset = pendingOffset
                            pendingText = null
                            activeAt = pendingAt
                            painted = false
                        }
                        val start = if (painted) lastEmission else activeAt
                        if (durationScale?.scaleFactor == 0f || painted && !emitting || now - start >= lifetime()) {
                            activeText = null
                            clearEffects()
                        }
                        frame = now
                    }
                }
            }
    }

    fun clear() {
        ticker?.cancel()
        ticker = null
        pendingText = null
        activeText = null
        lastCaret = null
        clearEffects()
        frame = 0L
    }

    private fun clearEffects() {
        if (emitting) effect.clear()
        emitting = false
    }

    fun DrawScope.paint(
        layout: TextLayoutResult?,
        selection: TextRange,
        scroll: Int,
        ink: Int,
    ) {
        val now = frame
        if (layout == null || !selection.collapsed || durationScale?.scaleFactor == 0f) return
        if (selection.start > layout.layoutInput.text.length) return
        val editorLeft = if (layoutDirection == LayoutDirection.Ltr) 0f else size.width - layout.size.width
        val caret = cursorBounds(layout, selection.start).translate(editorLeft, -scroll.toFloat())
        val text = activeText
        val measuredText = layout.layoutInput.text.text
        val adopt = text != null && !painted && activeOffset == selection.start && text == measuredText
        val queued = pendingText != null && pendingOffset == selection.start && pendingText == measuredText
        val ownedMove = adopt || queued
        val scaleChanged = density != previousDensity || fontScale != previousFontScale
        if (viewport != size || scroll != previousScroll || scaleChanged || (!ownedMove && painted && caret != lastCaret)) {
            clearEffects()
            lastCaret =
                if (ownedMove && !scaleChanged && size.width == viewport.width) {
                    lastCaret?.translate(0f, (previousScroll - scroll).toFloat())
                } else {
                    caret
                }
            viewport = size
            previousScroll = scroll
            previousDensity = density
            previousFontScale = fontScale
        }
        if (text == null) {
            if (pendingText == null) lastCaret = caret
            return
        }
        if (adopt) {
            val previous = lastCaret
            if (previous != null && followsCaret && (previous.bottom <= caret.top || caret.bottom <= previous.top)) {
                clearEffects()
            } else if (previous != null) {
                val delta = caret.center - previous.center
                val distance = delta.getDistance()
                if (distance.isFinite() && distance >= 0.75f) {
                    val fontSize = layout.layoutInput.style.fontSize
                    val em =
                        maxOf(if (fontSize.isSp) fontSize.toPx() else 0f, previous.height, caret.height)
                            .coerceIn(9.dp.toPx(), 48.dp.toPx())
                    lastEmission = activeAt
                    effect.emit(previous, caret, distance, em, lastEmission, lifetime().toFloat())
                    emitting = true
                }
            }
            lastCaret = caret
            painted = true
        }
        if (!emitting) return
        val canvas = drawContext.canvas.nativeCanvas
        clipRect {
            clipRect(caret.left, caret.top, caret.right, caret.bottom, ClipOp.Difference) {
                effect.draw(canvas, now, lifetime().toFloat(), ink)
            }
        }
    }

    private fun DrawScope.cursorBounds(
        layout: TextLayoutResult,
        offset: Int,
    ): Rect {
        val raw = layout.getCursorRect(offset)
        val width = floor(2.dp.toPx()).coerceAtLeast(1f)
        val halfWidth = width / 2f
        val center =
            (if (layout.layoutInput.layoutDirection == LayoutDirection.Ltr) raw.left + halfWidth else raw.right - halfWidth)
                .coerceAtMost(layout.size.width - halfWidth)
                .coerceAtLeast(halfWidth)
        val aligned = if (width.toInt() % 2 == 1) floor(center) + 0.5f else round(center)
        return Rect(aligned - halfWidth, raw.top, aligned + halfWidth, raw.bottom)
    }

    private fun lifetime(): Long = (effect.frameCount * (1_000_000_000f / 60) * (durationScale?.scaleFactor ?: 1f)).toLong().coerceAtLeast(1L)
}

internal sealed interface ComposerCaretEffect {
    val frameCount: Int

    fun emit(
        previous: Rect,
        target: Rect,
        distance: Float,
        em: Float,
        born: Long,
        span: Float,
    )

    fun draw(
        canvas: Canvas,
        now: Long,
        span: Float,
        ink: Int,
    )

    fun clear()
}

internal fun ComposerCaretTrailStyle.caretAsset(extension: String) = checkNotNull(ComposerCaretTrail::class.java.getResourceAsStream("/caret/${name.lowercase()}.$extension"))

internal fun ComposerCaretTrailStyle.caretBitmap(): Bitmap = caretAsset("webp").use { checkNotNull(BitmapFactory.decodeStream(it)) }
