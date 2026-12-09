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

    private fun localized(tags: String): Context {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val configuration = Configuration(context.resources.configuration)
        configuration.setLocales(LocaleList.forLanguageTags(tags))
        return context.createConfigurationContext(configuration)
    }
}
