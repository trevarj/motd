package io.github.trevarj.motd.ui.components

import android.graphics.Color
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.data.prefs.AvatarStyle
import io.github.trevarj.motd.data.prefs.ColorThemePreset
import io.github.trevarj.motd.ui.theme.LocalNickColors
import io.github.trevarj.motd.ui.theme.MotdTheme
import io.github.trevarj.motd.ui.theme.identityRamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ChannelLogoBadgeTest {
    @get:Rule val composeRule = createComposeRule()

    @Test
    fun channel_logos_require_a_verified_network_and_exact_wire_target() {
        composeRule.setContent {
            MotdTheme(dynamicColor = false, avatarStyle = AvatarStyle.IRC_SPRITE) {
                Column {
                    CompositionLocalProvider(LocalLiberaLogoNetworks provides setOf(LIBERA_NETWORK_ID)) {
                        Row {
                            Avatar("#MOTD", isChannel = true, networkId = LIBERA_NETWORK_ID, modifier = Modifier.testTag("motd_exact"))
                            Avatar(
                                name = "Debian on Libera",
                                channelTarget = "#DEBIAN",
                                isChannel = true,
                                networkId = LIBERA_NETWORK_ID,
                                modifier = Modifier.testTag("debian_exact"),
                            )
                        }
                        Row {
                            Avatar("#debian", channelTarget = "#debian-logo-test", isChannel = true, networkId = LIBERA_NETWORK_ID)
                            Avatar("#notdebian", isChannel = true, networkId = LIBERA_NETWORK_ID)
                            Avatar("##debian", isChannel = true, networkId = LIBERA_NETWORK_ID)
                            Avatar("#motd-help", isChannel = true, networkId = LIBERA_NETWORK_ID)
                            Avatar("#notmotd", isChannel = true, networkId = LIBERA_NETWORK_ID)
                        }
                        Row {
                            Avatar("#motd", isChannel = true, networkId = 8L)
                            Avatar("#debian", isChannel = true, networkId = 8L)
                            Avatar("#motd", isChannel = true)
                            Avatar("#debian", isChannel = true)
                        }
                    }
                    Row {
                        Avatar("#motd", isChannel = true, networkId = LIBERA_NETWORK_ID)
                        Avatar("#debian", isChannel = true, networkId = LIBERA_NETWORK_ID)
                        Avatar("#kotlin", isChannel = true)
                    }
                }
            }
        }

        composeRule
            .onNodeWithTag("motd_channel_logo", useUnmergedTree = true)
            .assert(hasAnyAncestor(hasTestTag("motd_exact")))
            .assertIsDisplayed()
        composeRule
            .onNodeWithTag("curated_channel_logo", useUnmergedTree = true)
            .assert(hasAnyAncestor(hasTestTag("debian_exact")))
            .assertIsDisplayed()
        composeRule.onAllNodesWithText("#", useUnmergedTree = true).assertCountEquals(12)
    }

    @Test
    @Config(qualifiers = "mdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun motd_badge_preserves_theme_background_highlight_and_ceramic_shading() {
        val expectedBackgrounds = mutableMapOf<ColorThemePreset, Int>()
        val expectedBorders = mutableMapOf<ColorThemePreset, Int>()
        val themes = listOf(ColorThemePreset.LIGHT, ColorThemePreset.DARK)
        composeRule.setContent {
            Row {
                for (theme in themes) {
                    MotdTheme(themePreset = theme, dynamicColor = false, syncSystemBars = false) {
                        val background = LocalNickColors.current.avatar("#motd")
                        expectedBackgrounds[theme] = background.toArgb()
                        expectedBorders[theme] =
                            identityRamp(background)
                                .highlight
                                .copy(alpha = 0.9f)
                                .compositeOver(background)
                                .toArgb()
                        Surface(modifier = Modifier.padding(12.dp)) {
                            CompositionLocalProvider(LocalLiberaLogoNetworks provides setOf(LIBERA_NETWORK_ID)) {
                                Avatar(
                                    name = "#motd",
                                    isChannel = true,
                                    networkId = LIBERA_NETWORK_ID,
                                    modifier = Modifier.testTag("motd_badge_$theme"),
                                )
                            }
                        }
                    }
                }
            }
        }

        for (theme in themes) {
            // Capture the actual Avatar, not a reimplementation of its drawing.
            val avatar = composeRule.onNodeWithTag("motd_badge_$theme").captureToImage().asAndroidBitmap()
            assertEquals(expectedBackgrounds.getValue(theme), avatar.getPixel(2, avatar.height / 2))
            val border = avatar.getPixel(avatar.width / 2, 0)
            val expected = expectedBorders.getValue(theme)
            assertTrue("theme highlight red", kotlin.math.abs(Color.red(border) - Color.red(expected)) <= 3)
            assertTrue("theme highlight green", kotlin.math.abs(Color.green(border) - Color.green(expected)) <= 3)
            assertTrue("theme highlight blue", kotlin.math.abs(Color.blue(border) - Color.blue(expected)) <= 3)
        }
        for (index in themes.indices) {
            val mark = composeRule.onAllNodesWithTag("motd_channel_logo")[index].captureToImage().asAndroidBitmap()
            val ceramicTones =
                List(mark.width * mark.height) { pixel -> mark.getPixel(pixel % mark.width, pixel / mark.width) }
                    .filter { Color.red(it) == Color.green(it) && Color.red(it) == Color.blue(it) }
                    .map(Color::red)
                    .toSet()
            assertTrue("actual #motd mark retains ceramic nuance", ceramicTones.size > 8)
            assertTrue("actual #motd mark is not flat tint", ceramicTones.max() - ceramicTones.min() > 15)
        }
    }

    private companion object {
        const val LIBERA_NETWORK_ID = 7L
    }
}
