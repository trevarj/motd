package io.github.trevarj.motd

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import android.view.View
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class LocalizationResourceTest {
    @Test fun debugPseudolocalesExpandAndMirrorAppStrings() {
        val english = localized("en-US").getString(R.string.chatlist_new_conversation)
        val expanded = localized("en-XA").getString(R.string.chatlist_new_conversation)
        val rtl = localized("ar-XB")
        assertTrue(expanded.length > english.length)
        assertEquals(View.LAYOUT_DIRECTION_RTL, rtl.resources.configuration.layoutDirection)
        assertNotEquals(english, rtl.getString(R.string.chatlist_new_conversation))
    }

    @Test
    @Config(sdk = [26, 34])
    fun regionalLanguagesResolveCatalogsAndOnlyUnsupportedLanguagesFallBack() {
        fun newConversation(tags: String) = localized(tags).getString(R.string.chatlist_new_conversation)

        val english = newConversation("en-US")
        val regionalLocales =
            listOf(
                "fr-CA",
                "id-ID",
                "zh-CN",
                "zh-TW",
                "sr-RS",
                "sr-Latn-RS",
                "ar-EG",
                "ur-PK",
                "bs-BA",
                "da-DK",
                "fa-IR",
                "fi-FI",
                "fil-PH",
                "he-IL",
                "ja-JP",
                "ko-KR",
                "mk-MK",
                "nb-NO",
                "sl-SI",
                "th-TH",
                "tr-TR",
                "vi-VN",
            )
        for (locale in regionalLocales) {
            assertNotEquals(locale, english, newConversation(locale))
        }
        assertNotEquals(newConversation("zh-CN"), newConversation("zh-TW"))
        assertNotEquals(newConversation("sr-RS"), newConversation("sr-Latn-RS"))
        assertEquals(english, newConversation("is-IS"))
    }

    @Test fun rtlLocalesMirrorTheInterfaceAndArabicDistinguishesDualAndFew() {
        val arabic = localized("ar").resources
        for (tag in listOf("ar-EG", "fa-IR", "he-IL", "ur-PK")) {
            assertEquals(tag, View.LAYOUT_DIRECTION_RTL, localized(tag).resources.configuration.layoutDirection)
        }
        assertNotEquals(
            arabic.getQuantityText(R.plurals.network_activity_issue_count, 2),
            arabic.getQuantityText(R.plurals.network_activity_issue_count, 3),
        )
    }

    private fun localized(tags: String): Context {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val configuration = Configuration(context.resources.configuration)
        configuration.setLocales(LocaleList.forLanguageTags(tags))
        return context.createConfigurationContext(configuration)
    }
}
