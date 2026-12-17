package io.github.trevarj.motd.ui.chat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.Spellcheck
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupProperties
import io.github.trevarj.motd.R
import io.github.trevarj.motd.ui.components.EffectDropdownMenu as DropdownMenu

internal enum class DictationDraftTool(
    val label: Int,
) {
    Translate(R.string.ai_text_translate),
    Fix(R.string.ai_text_correct),
    Rewrite(R.string.ai_text_rewrite),
}

internal class DictationDraftToolSettings(
    val translationEnabled: Boolean,
    val showAfterDictation: Boolean,
    val lastUsed: DictationDraftTool?,
    val onToolUsed: (DictationDraftTool) -> Unit,
    val onOpenTool: (DictationDraftTool) -> Unit,
) {
    fun isAvailable(
        tool: DictationDraftTool,
        textToolsEnabled: Boolean,
    ): Boolean =
        when (tool) {
            DictationDraftTool.Translate -> translationEnabled
            DictationDraftTool.Fix, DictationDraftTool.Rewrite -> textToolsEnabled
        }

    fun primary(textToolsEnabled: Boolean): DictationDraftTool? =
        if (showAfterDictation) {
            lastUsed?.takeIf { isAvailable(it, textToolsEnabled) }
                ?: DictationDraftTool.entries.firstOrNull { isAvailable(it, textToolsEnabled) }
        } else {
            null
        }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DictationDraftTools(
    primary: DictationDraftTool,
    settings: DictationDraftToolSettings,
    textToolsEnabled: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }

    fun select(tool: DictationDraftTool) {
        onDismiss()
        settings.onToolUsed(tool)
        settings.onOpenTool(tool)
    }

    // A non-focusable menu leaves both focus and input ownership with the composer.
    BackHandler(enabled = expanded && !WindowInsets.isImeVisible) { expanded = false }
    val colors = MaterialTheme.colorScheme
    Box(modifier.padding(horizontal = 8.dp).widthIn(max = 240.dp)) {
        Surface(
            modifier = Modifier.matchParentSize().padding(vertical = 6.dp),
            shape = CircleShape,
            color = colors.secondaryContainer,
            shadowElevation = 2.dp,
            content = {},
        )
        CompositionLocalProvider(LocalContentColor provides colors.onSecondaryContainer) {
            Row(Modifier.clip(CircleShape), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    modifier =
                        Modifier
                            .weight(1f, fill = false)
                            .widthIn(min = 48.dp)
                            .heightIn(min = 48.dp)
                            .testTag("dictation_tools_primary")
                            .clickable(role = Role.Button) { select(primary) }
                            .padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DraftToolIcon(primary)
                    Text(stringResource(primary.label), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(Modifier.width(1.dp).height(18.dp).background(colors.onSecondaryContainer.copy(alpha = 0.3f)))
                Box(
                    modifier =
                        Modifier
                            .size(48.dp)
                            .testTag("dictation_tools_overflow")
                            .clickable(role = Role.Button) { expanded = !expanded },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.ExpandMore, stringResource(R.string.composer_dictation_more_tools))
                }
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            properties = PopupProperties(focusable = false),
        ) {
            var hasAlternate = false
            for (tool in DictationDraftTool.entries) {
                if (tool == primary || !settings.isAvailable(tool, textToolsEnabled)) continue
                hasAlternate = true
                DropdownMenuItem(
                    text = { Text(stringResource(tool.label)) },
                    onClick = { select(tool) },
                    leadingIcon = { DraftToolIcon(tool) },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("dictation_tools_${tool.name}"),
                )
            }
            if (hasAlternate) HorizontalDivider()
            DropdownMenuItem(
                text = { Text(stringResource(R.string.composer_dictation_dismiss_tools)) },
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp).testTag("dictation_tools_dismiss"),
            )
        }
    }
}

@Composable
private fun DraftToolIcon(tool: DictationDraftTool) {
    Icon(
        when (tool) {
            DictationDraftTool.Translate -> Icons.Outlined.Translate
            DictationDraftTool.Fix -> Icons.Outlined.Spellcheck
            DictationDraftTool.Rewrite -> Icons.Outlined.Style
        },
        contentDescription = null,
        modifier = Modifier.size(18.dp),
    )
}
