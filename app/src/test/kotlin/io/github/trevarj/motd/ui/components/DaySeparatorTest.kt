package io.github.trevarj.motd.ui.components

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.R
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
class DaySeparatorTest {
    private val paris = TimeZone.getTimeZone("Europe/Paris")

    @Test fun today_is_classified_as_today() {
        val now = at("2024-03-15T11:00:00Z")
        val message = at("2024-03-15T07:00:00Z")
        assertEquals(DayLabelKind.TODAY, dayLabelKind(message, now, paris))
    }

    @Test fun previous_calendar_day_is_yesterday_across_a_25_hour_day() {
        val formatter = DayLabelFormatter(localized("fr-FR").resources, paris)
        val now = at("2024-10-27T23:30:00Z") // Monday, 00:30 in Paris
        val message = at("2024-10-26T22:15:00Z") // Sunday, 00:15 in Paris
        assertEquals(DayLabelKind.YESTERDAY, dayLabelKind(message, now, paris))
        assertEquals(localized("fr-FR").getString(R.string.chat_day_yesterday), formatter.format(message, now))
    }

    @Test fun older_dates_use_the_app_locale_and_display_zone() {
        val now = at("2024-03-15T12:00:00Z")
        val message = at("2024-03-09T23:30:00Z")
        assertEquals(DayLabelKind.DATE, dayLabelKind(message, now, paris))
        assertEquals("10 mars 2024", DayLabelFormatter(localized("fr-FR").resources, paris).format(message, now))
        assertEquals("March 10, 2024", DayLabelFormatter(localized("en-US").resources, paris).format(message, now))
        assertEquals("9 mars 2024", DayLabelFormatter(localized("fr-FR").resources, TimeZone.getTimeZone("UTC")).format(message, now))
    }

    @Test fun relative_day_labels_use_the_configured_app_resources() {
        val english = localized("en-US")
        val expanded = localized("en-XA")
        val formatter = DayLabelFormatter(expanded.resources, paris)
        val now = at("2024-03-14T23:00:00Z")
        for ((instant, resource) in listOf(
            now to R.string.chat_day_today,
            now - 1 to R.string.chat_day_yesterday,
        )) {
            val label = formatter.format(instant, now)
            assertEquals(expanded.getString(resource), label)
            assertNotEquals(english.getString(resource), label)
        }
    }

    private fun localized(tags: String): Context {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val configuration = Configuration(context.resources.configuration)
        configuration.setLocales(LocaleList.forLanguageTags(tags))
        return context.createConfigurationContext(configuration)
    }

    private fun at(instant: String): Long = Instant.parse(instant).toEpochMilli()
}
