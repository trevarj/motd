package io.github.trevarj.motd.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.ui.theme.UiIcon as Icon

internal val TimelineCardInset = 4.dp
private val TimelineCardShape = RoundedCornerShape(8.dp)

internal fun Modifier.timelineCardFrame(outline: Color): Modifier = clip(TimelineCardShape).border(1.dp, outline, TimelineCardShape)

@Composable
internal fun TimelineCardLabel(
    text: String,
    expanded: Boolean?,
    modifier: Modifier = Modifier,
    disclosureModifier: Modifier = Modifier,
    singleLine: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading?.invoke()
        EmojiText(
            text = text,
            modifier = Modifier.weight(1f).then(if (singleLine) Modifier else Modifier.wrapContentWidth(Alignment.Start)),
            style = MaterialTheme.typography.labelMedium,
            maxLines = if (singleLine) 1 else Int.MAX_VALUE,
            overflow = if (singleLine) TextOverflow.Ellipsis else TextOverflow.Clip,
            color = colors.onSurface,
        )
        if (expanded != null) {
            Icon(
                if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(16.dp).then(disclosureModifier),
            )
        }
    }
}
