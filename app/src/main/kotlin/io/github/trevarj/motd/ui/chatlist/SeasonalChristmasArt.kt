package io.github.trevarj.motd.ui.chatlist

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.LayoutDirection
import io.github.trevarj.motd.R
import kotlin.math.PI
import kotlin.math.sin

@Composable
internal fun rememberSeasonalSnow(): SeasonalSnow {
    val image = ImageBitmap.imageResource(R.drawable.seasonal_crystal)
    val colors = MaterialTheme.colorScheme
    return remember(image, colors) {
        val dark = colors.surface.luminance() < 0.36f
        val filter = if (dark) null else ColorFilter.tint(lerp(colors.onSurfaceVariant, colors.primary, .45f), BlendMode.Modulate)
        SeasonalSnow(image, filter)
    }
}

private val plumeSpread = floatArrayOf(67f, 25f, 47f, 12f)
private val plumeLift = floatArrayOf(10f, 0f, 6f, -6f)

internal class SeasonalSnow(
    private val crystal: ImageBitmap,
    private val filter: ColorFilter?,
) {
    private val corner = Offset(-crystal.width / 2f, -crystal.height / 2f)

    fun draw(
        scope: DrawScope,
        pom: Offset,
        elapsedMillis: Float,
    ) = with(scope) {
        val ms = if (elapsedMillis.isInfinite()) 720f else elapsedMillis
        val direction = if (layoutDirection == LayoutDirection.Rtl) -1f else 1f
        for (i in plumeSpread.indices) {
            val t = (ms - 209 - i * 39) / (1170 - i * 53)
            if (t <= 0f || t >= 1f) continue
            val x = pom.x + direction * density * plumeSpread[i] * t * (2f - t)
            val y = pom.y + (size.height + density - pom.y) * t * t - density * plumeLift[i] * sin(PI * t).toFloat()
            flake(x, y, .95f - .08f * i, t, i)
        }
        for (i in 0 until 15) {
            val t = (ms - 258 - (i * 143) % 345) / (892 + (i * 83) % 187)
            if (t <= 0f || t >= 1f) continue
            val drift = if (i % 2 == 0) -8f else 8f
            val x = (i + .5f) * size.width / 15 + drift * density * sin(2 * PI * t).toFloat()
            val y = (size.height + 8f * density) * t - 4f * density
            flake(if (direction > 0) x else size.width - x, y, .49f + .11f * (i % 4), t, i)
        }
    }

    private fun DrawScope.flake(
        x: Float,
        y: Float,
        scale: Float,
        progress: Float,
        index: Int,
    ) {
        val unit = density * scale * 10f / crystal.width
        withTransform({
            translate(x, y)
            scale(unit, unit, Offset.Zero)
            rotate((if (index % 2 == 0) 62f else -78f) * progress, Offset.Zero)
        }) {
            drawImage(crystal, topLeft = corner, alpha = minOf(progress * 8f, .88f, 4f * (1f - progress)), colorFilter = filter)
        }
    }
}
