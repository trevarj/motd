package io.github.trevarj.motd.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Composable
internal fun MotionFrame(
    @DrawableRes sheet: Int,
    columns: Int,
    background: Color,
    accent: Color,
    modifier: Modifier,
    mirrorInRtl: Boolean = false,
    frame: () -> Int,
) {
    val atlas = ImageBitmap.imageResource(sheet)
    val edge = atlas.width / columns
    val filter =
        remember(background, accent) {
            if (background.luminance() > 0.4f) ColorFilter.tint(lerp(Color.White, accent, 0.52f), BlendMode.Modulate) else null
        }
    Spacer(
        modifier.drawBehind {
            val index = frame()
            val side = (edge / 4f).dp.roundToPx()
            scale(if (mirrorInRtl && layoutDirection == LayoutDirection.Rtl) -1f else 1f, 1f) {
                drawImage(
                    image = atlas,
                    srcOffset = IntOffset(index % columns * edge, index / columns * edge),
                    srcSize = IntSize(edge, edge),
                    dstOffset = IntOffset(((size.width - side) / 2f).roundToInt(), ((size.height - side) / 2f).roundToInt()),
                    dstSize = IntSize(side, side),
                    colorFilter = filter,
                )
            }
        },
    )
}
