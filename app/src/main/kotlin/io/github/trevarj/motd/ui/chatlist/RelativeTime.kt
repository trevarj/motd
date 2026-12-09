package io.github.trevarj.motd.ui.chatlist

import android.content.Context
import android.database.ContentObserver
import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.trevarj.motd.R
import io.github.trevarj.motd.data.prefs.TimeFormat
import io.github.trevarj.motd.ui.components.localEpochDay
import io.github.trevarj.motd.ui.components.rememberTimeDisplayZone
import io.github.trevarj.motd.ui.components.resolveIs24Hour
import io.github.trevarj.motd.ui.theme.LocalTimestampConfig
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import android.icu.text.DateFormat as IcuDateFormat
import android.icu.util.TimeZone as IcuTimeZone

// Confine each formatter to its presentation scope (SimpleDateFormat is mutable).
internal class RelativeChatTimeFormatter(
    context: Context,
    private val zone: TimeZone,
    private val format: TimeFormat,
    customPattern: String = "",
    deviceIs24Hour: Boolean = DateFormat.is24HourFormat(context),
) {
    private val locale = context.resources.configuration.locales[0]
    private val now = context.getString(R.string.relative_time_now)
    private val date = Date()
    private val minutes by lazy(LazyThreadSafetyMode.NONE) { arrayOfNulls<String>(60) }
    private val minuteFormat by lazy(LazyThreadSafetyMode.NONE) { MeasureFormat.getInstance(locale, MeasureFormat.FormatWidth.NARROW) }
    private val weekday by lazy(LazyThreadSafetyMode.NONE) { localizedDateFormat("EEE") }
    private val monthDay by lazy(LazyThreadSafetyMode.NONE) { localizedDateFormat("MMdd") }
    private val clock by lazy(LazyThreadSafetyMode.NONE) {
        val skeleton = if (resolveIs24Hour(format, deviceIs24 = deviceIs24Hour)) "Hm" else "hm"
        val custom =
            if (format == TimeFormat.CUSTOM) {
                try {
                    dateFormat(customPattern)
                } catch (_: IllegalArgumentException) {
                    null
                }
            } else {
                null
            }
        custom ?: dateFormat(DateFormat.getBestDateTimePattern(locale, skeleton))
    }

    fun format(
        timeMs: Long,
        nowMs: Long = System.currentTimeMillis(),
    ): String {
        if (format == TimeFormat.CUSTOM) {
            date.time = timeMs
            return clock.format(date)
        }
        val delta = nowMs - timeMs
        if (delta < 60_000L) return now
        if (delta < 3_600_000L) {
            val minute = (delta / 60_000L).toInt()
            return minutes[minute] ?: minuteFormat.format(Measure(minute, MeasureUnit.MINUTE)).also { minutes[minute] = it }
        }

        date.time = timeMs
        return when {
            localEpochDay(timeMs, zone) == localEpochDay(nowMs, zone) -> clock.format(date)
            delta < 7 * 86_400_000L -> weekday.format(date)
            else -> monthDay.format(date)
        }
    }

    private fun dateFormat(pattern: String): SimpleDateFormat = SimpleDateFormat(pattern, locale).apply { timeZone = zone }

    private fun localizedDateFormat(skeleton: String): IcuDateFormat = IcuDateFormat.getInstanceForSkeleton(skeleton, locale).apply { timeZone = IcuTimeZone.getTimeZone(zone.id) }
}

internal val LocalChatListTimeFormatter = compositionLocalOf<((Long) -> String)?> { null }

/** Search and chat-list times are independent of the in-chat "show timestamps" toggle. */
@Composable
internal fun rememberRelativeChatTimeFormatter(): (Long) -> String {
    val context = LocalContext.current
    val locale = LocalResources.current.configuration.locales[0]
    val zone = rememberTimeDisplayZone()
    val config = LocalTimestampConfig.current
    val deviceIs24Hour =
        if (config.format == TimeFormat.AUTO || config.format == TimeFormat.CUSTOM) {
            rememberDeviceIs24Hour(context, locale)
        } else {
            false
        }
    return remember(context, locale, zone, config.format, config.customPattern, deviceIs24Hour) {
        val formatter = RelativeChatTimeFormatter(context, zone, config.format, config.customPattern, deviceIs24Hour)
        return@remember { timeMs: Long -> formatter.format(timeMs) }
    }
}

@Composable
private fun rememberDeviceIs24Hour(
    context: Context,
    locale: Locale,
): Boolean {
    var is24Hour by remember(context, locale) { mutableStateOf(DateFormat.is24HourFormat(context)) }
    LifecycleResumeEffect(context, locale) {
        val resolver = context.contentResolver
        val observer =
            object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    is24Hour = DateFormat.is24HourFormat(context)
                }
            }
        resolver.registerContentObserver(Settings.System.getUriFor(Settings.System.TIME_12_24), false, observer)
        is24Hour = DateFormat.is24HourFormat(context)
        onPauseOrDispose { resolver.unregisterContentObserver(observer) }
    }
    return is24Hour
}
