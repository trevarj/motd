package io.github.trevarj.motd.ui.components

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Resources
import android.icu.text.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.trevarj.motd.R
import io.github.trevarj.motd.ui.theme.MotdTheme
import java.util.Calendar
import java.util.Date
import java.util.TimeZone
import io.github.trevarj.motd.ui.components.EmojiText as Text

internal enum class DayLabelKind { TODAY, YESTERDAY, DATE }

/**
 * Localized day-separator chip built from a timestamp: resolves Today/Yesterday from string
 * resources and otherwise a long local date. Prefer this over [DaySeparator] with a
 * pre-formatted [String] so the label follows the app's resource locale.
 */
@Composable
fun DaySeparator(
    timeMs: Long,
    modifier: Modifier = Modifier,
) {
    val formatter = LocalDayLabelFormatter.current ?: rememberDayLabelFormatter()
    DaySeparator(label = formatter.format(timeMs), modifier = modifier)
}

/** Centered date chip separating days in the message list. [label] is a pre-formatted day string. */
@Composable
fun DaySeparator(
    label: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HorizontalDivider(
            modifier = Modifier.weight(1f).clearAndSetSemantics {},
            thickness = Dp.Hairline,
            color = MaterialTheme.colorScheme.outlineVariant,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier =
                Modifier
                    .padding(horizontal = 8.dp)
                    .background(
                        MaterialTheme.colorScheme.primaryContainer,
                        RoundedCornerShape(50),
                    ).padding(horizontal = 14.dp, vertical = 6.dp),
        )
        HorizontalDivider(
            modifier = Modifier.weight(1f).clearAndSetSemantics {},
            thickness = Dp.Hairline,
            color = MaterialTheme.colorScheme.outlineVariant,
        )
    }
}

/** "New messages" divider rendered at the read-marker boundary. */
@Composable
fun NewMessagesDivider(
    label: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HorizontalDivider(
            modifier = Modifier.weight(1f).clearAndSetSemantics {},
            thickness = Dp.Hairline,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier =
                Modifier
                    .padding(horizontal = 8.dp)
                    .background(
                        MaterialTheme.colorScheme.primaryContainer,
                        RoundedCornerShape(50),
                    ).padding(horizontal = 14.dp, vertical = 6.dp),
        )
        HorizontalDivider(
            modifier = Modifier.weight(1f).clearAndSetSemantics {},
            thickness = Dp.Hairline,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

/** Local date at this instant, including the offset in effect across DST transitions. */
internal fun localEpochDay(
    time: Long,
    zone: TimeZone,
): Long = Math.floorDiv(time, DAY_MS) + Math.floorDiv(Math.floorMod(time, DAY_MS) + zone.getOffset(time), DAY_MS)

private const val DAY_MS = 86_400_000L

internal class DayLabelFormatter(
    resources: Resources,
    val zone: TimeZone,
) {
    private val today = resources.getString(R.string.chat_day_today)
    private val yesterday = resources.getString(R.string.chat_day_yesterday)
    private val locale = resources.configuration.locales[0]
    private val date = Date()
    private val dateFormat by lazy(LazyThreadSafetyMode.NONE) {
        DateFormat.getDateInstance(DateFormat.LONG, locale).apply {
            timeZone =
                android.icu.util.TimeZone
                    .getTimeZone(zone.id)
        }
    }

    fun format(
        timeMs: Long,
        nowMs: Long = System.currentTimeMillis(),
    ): String =
        when (dayLabelKind(timeMs, nowMs, zone)) {
            DayLabelKind.TODAY -> {
                today
            }

            DayLabelKind.YESTERDAY -> {
                yesterday
            }

            DayLabelKind.DATE -> {
                date.time = timeMs
                dateFormat.format(date)
            }
        }
}

internal fun dayLabelKind(
    timeMs: Long,
    nowMs: Long,
    zone: TimeZone,
): DayLabelKind =
    when (localEpochDay(nowMs, zone) - localEpochDay(timeMs, zone)) {
        0L -> DayLabelKind.TODAY
        1L -> DayLabelKind.YESTERDAY
        else -> DayLabelKind.DATE
    }

internal val LocalDayLabelFormatter = compositionLocalOf<DayLabelFormatter?> { null }

@Composable
internal fun rememberDayLabelFormatter(): DayLabelFormatter {
    val resources = LocalResources.current
    val locale = resources.configuration.locales[0]
    val zone = rememberTimeDisplayZone()
    return remember(resources, locale, zone) { DayLabelFormatter(resources, zone) }
}

@Composable
internal fun rememberTimeDisplayZone(): TimeZone {
    val context = LocalContext.current
    var zone by remember(context) { mutableStateOf(TimeZone.getDefault()) }
    LifecycleResumeEffect(context) {
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(
                    context: Context,
                    intent: Intent,
                ) {
                    zone = TimeZone.getDefault()
                }
            }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(Intent.ACTION_TIMEZONE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
        zone = TimeZone.getDefault()
        onPauseOrDispose { context.unregisterReceiver(receiver) }
    }
    return zone
}

/** Local-midnight epoch ms for the day containing [timeMs] (used to group by day). */
fun dayStart(timeMs: Long): Long {
    val cal = Calendar.getInstance()
    cal.timeInMillis = timeMs
    cal.set(Calendar.HOUR_OF_DAY, 0)
    cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    return cal.timeInMillis
}

@Preview
@Composable
private fun DaySeparatorPreview() {
    MotdTheme {
        DaySeparator(label = stringResource(R.string.chat_day_today))
    }
}
