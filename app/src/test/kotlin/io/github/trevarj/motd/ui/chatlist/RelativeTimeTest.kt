package io.github.trevarj.motd.ui.chatlist

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.R
import io.github.trevarj.motd.data.prefs.TimeFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class RelativeTimeTest {
    private val utc = TimeZone.getTimeZone("UTC")
    private val now = at("2024-03-15T18:30:00Z")
    private val english = localized("en-US")

    @Test fun `under a minute reads now`() {
        val formatter = RelativeChatTimeFormatter(english, utc, TimeFormat.H24)
        assertEquals("now", formatter.format(now - 59_999, now))
    }

    @Test fun `under an hour reads compact minutes`() {
        val formatter = RelativeChatTimeFormatter(english, utc, TimeFormat.H24)
        assertEquals("1m", formatter.format(now - 60_000, now))
        assertEquals("59m", formatter.format(now - 3_599_999, now))
        assertEquals("17:30", formatter.format(now - 3_600_000, now))
    }

    @Test fun `explicit hour cycles preserve morning noon midnight and afternoon`() {
        val twentyFour = RelativeChatTimeFormatter(english, utc, TimeFormat.H24)
        val twelve = RelativeChatTimeFormatter(english, utc, TimeFormat.H12)
        assertEquals("09:05", twentyFour.format(at("2024-03-15T09:05:00Z"), now))
        assertEquals("14:32", twentyFour.format(at("2024-03-15T14:32:00Z"), now))
        for ((instant, expected) in listOf(
            "2024-03-15T00:00:00Z" to "12:00 AM",
            "2024-03-15T09:05:00Z" to "9:05 AM",
            "2024-03-15T12:00:00Z" to "12:00 PM",
            "2024-03-15T14:32:00Z" to "2:32 PM",
        )) {
            assertEquals(expected, twelve.format(at(instant), now).normalizeSpaces())
        }
    }

    @Test fun `French labels follow the local midnight and seven day boundary`() {
        val french = localized("fr-FR")
        val paris = RelativeChatTimeFormatter(french, TimeZone.getTimeZone("Europe/Paris"), TimeFormat.H24)
        val inUtc = RelativeChatTimeFormatter(french, utc, TimeFormat.H24)
        val message = at("2024-03-13T21:59:00Z")
        val midnightInParis = at("2024-03-13T23:00:00Z")

        assertEquals("22:59", paris.format(message, midnightInParis - 1))
        assertEquals("mer.", paris.format(message, midnightInParis))
        assertEquals("21:59", inUtc.format(message, midnightInParis))
        assertEquals("mer.", paris.format(message, message + 7 * 86_400_000 - 1))
        assertEquals("13/03", paris.format(message, message + 7 * 86_400_000))
        assertEquals("5min", paris.format(now - 5 * 60_000, now).normalizeSpaces().replace(" ", ""))
    }

    @Test fun `now uses the configured app resources`() {
        val expanded = localized("en-XA")
        val formatter = RelativeChatTimeFormatter(expanded, utc, TimeFormat.H24)
        val text = formatter.format(now, now)
        assertEquals(expanded.getString(R.string.relative_time_now), text)
        assertNotEquals(english.getString(R.string.relative_time_now), text)
    }

    @Test fun `auto follows device setting and custom bypasses relative branches`() {
        val resolver = english.contentResolver
        val original = Settings.System.getString(resolver, Settings.System.TIME_12_24)
        val afternoon = at("2024-03-15T14:32:00Z")
        try {
            Settings.System.putString(resolver, Settings.System.TIME_12_24, "12")
            assertEquals("2:32 PM", RelativeChatTimeFormatter(english, utc, TimeFormat.AUTO).format(afternoon, now).normalizeSpaces())
            Settings.System.putString(resolver, Settings.System.TIME_12_24, "24")
            assertEquals("14:32", RelativeChatTimeFormatter(english, utc, TimeFormat.AUTO).format(afternoon, now))
            assertEquals("14.32", RelativeChatTimeFormatter(english, utc, TimeFormat.CUSTOM, "HH.mm").format(afternoon, afternoon))
            assertEquals("14:32", RelativeChatTimeFormatter(english, utc, TimeFormat.CUSTOM, "'").format(afternoon, afternoon))
        } finally {
            Settings.System.putString(resolver, Settings.System.TIME_12_24, original)
        }
    }

    private fun localized(tags: String): Context {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val configuration = Configuration(context.resources.configuration)
        configuration.setLocales(LocaleList.forLanguageTags(tags))
        return context.createConfigurationContext(configuration)
    }

    private fun at(instant: String): Long = Instant.parse(instant).toEpochMilli()

    private fun String.normalizeSpaces(): String = replace('\u202f', ' ').replace('\u00a0', ' ')
}
