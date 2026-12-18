package io.github.trevarj.motd.ui.chatlist

import androidx.annotation.DrawableRes
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import io.github.trevarj.motd.R
import kotlin.math.roundToInt

internal enum class SeasonalPlate(
    @DrawableRes val sheet: Int,
    val columns: Int,
    val frames: Int,
    val still: Int,
    val origin: IntOffset,
    val size: IntSize,
) {
    BAT(R.drawable.seasonal_bat, 8, 58, 32, IntOffset(-20, -22), IntSize(66, 26)),
    HAT(R.drawable.seasonal_hat, 7, 42, 16, IntOffset(-12, -22), IntSize(36, 28)),
    SPARKLER(R.drawable.seasonal_sparkler, 8, 96, 50, IntOffset(-8, -22), IntSize(48, 26)),
    PASCHA(R.drawable.seasonal_pascha, 15, 75, 30, IntOffset(-7, -24), IntSize(14, 26)),
}

@Composable
internal fun rememberSeasonalArt(plate: SeasonalPlate): SeasonalWordmarkArt {
    val image = ImageBitmap.imageResource(plate.sheet)
    val colors = MaterialTheme.colorScheme
    return remember(image, plate, colors) {
        val dark = colors.surface.luminance() < 0.36f
        val filter = if (dark) null else ColorFilter.tint(lerp(Color.White, colors.onSurface, 0.2f), BlendMode.Modulate)
        SeasonalWordmarkArt(image, plate, filter)
    }
}

internal class SeasonalWordmarkArt(
    private val image: ImageBitmap,
    private val plate: SeasonalPlate,
    private val filter: ColorFilter?,
) {
    private val rows = (plate.frames + plate.columns - 1) / plate.columns
    private val cell = IntSize(image.width / plate.columns, image.height / rows)

    fun draw(
        scope: DrawScope,
        anchor: Offset,
        unit: Float,
        elapsedMillis: Float?,
        verticalUnit: Float = unit,
    ) {
        val frame =
            when {
                elapsedMillis == null -> 0
                elapsedMillis.isInfinite() -> plate.still
                else -> (elapsedMillis * .06f).roundToInt().let { if (it >= plate.frames - 1) 0 else it }
            }
        scope.withTransform({
            translate(anchor.x, anchor.y)
            scale(unit, verticalUnit, Offset.Zero)
        }) {
            drawImage(
                image = image,
                srcOffset = IntOffset(frame % plate.columns * cell.width, frame / plate.columns * cell.height),
                srcSize = cell,
                dstOffset = plate.origin,
                dstSize = plate.size,
                colorFilter = filter,
            )
        }
    }
}
