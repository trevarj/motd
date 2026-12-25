package io.github.trevarj.motd.ui.settings

import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.data.prefs.UiIconSet
import io.github.trevarj.motd.service.DeliveryMode
import io.github.trevarj.motd.service.TestAlertCategory
import io.github.trevarj.motd.service.TestAlertResult
import io.github.trevarj.motd.ui.theme.MotdTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp")
class DeliverySettingsNotificationPermissionUiTest {
    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule val compose = createComposeRule()

    @Test fun persistent_socket_shows_notification_remediation_without_push_status() {
        setContent(notificationsGranted = false, iconSet = UiIconSet.LUCIDE) { error("Unexpected test alert") }

        compose.onNodeWithTag("settings_notification_permission_warning").performScrollTo().assertIsDisplayed()
        compose
            .onNodeWithText("Synchronization may continue while message and status alerts are blocked. Enable notifications in Android settings to receive alerts.")
            .assertIsDisplayed()
        compose.onAllNodesWithTag("settings_push_status_card").assertCountEquals(0)
        compose.onNodeWithTag("settings_test_alert").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("settings_fix_notifications").performScrollTo().performClick()
        compose.runOnIdle {
            val app = RuntimeEnvironment.getApplication()
            val intent = requireNotNull(shadowOf(app).nextStartedActivity)
            assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, intent.action)
            assertEquals(app.packageName, intent.getStringExtra(Settings.EXTRA_APP_PACKAGE))
        }
    }

    @Test fun hybrid_delivery_keeps_coverage_retry_and_distributor_selection_accessible() {
        val distributors = listOf(PushDistributor("test.push.first", "First distributor"), PushDistributor("test.push.second", "Second distributor"))
        var selected by mutableStateOf(distributors.first().packageName)
        var retries = 0
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                DeliverySettingsContent(
                    deliveryMode = DeliveryMode.UNIFIED_PUSH,
                    pushAvailability =
                        PushAvailability(
                            bouncerWebpush = true,
                            distributorInstalled = true,
                            distributors = distributors,
                            selectedDistributor = selected,
                            setupStatus = PushSetupStatus.PARTIAL_FALLBACK,
                            protectedNetworks = 1,
                            eligibleNetworks = 2,
                            errorCode = "ENDPOINT_EXPIRED",
                        ),
                    onBack = {},
                    onDeliveryMode = {},
                    onPostTestAlert = { error("Unexpected test alert") },
                    onSelectDistributor = { selected = it },
                    onRetryPush = { retries++ },
                )
            }
        }

        compose.onNodeWithTag("settings_unified_push_row").performScrollTo().assertIsSelected()
        compose.onNodeWithText("1 of 2 networks protected").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Status: endpoint expired").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("settings_push_retry").performScrollTo().performClick()
        compose.onNodeWithTag("settings_push_choose_distributor").performScrollTo().performClick()
        compose.onNodeWithTag("settings_push_distributor_test.push.first").assertIsSelected()
        compose.onNodeWithTag("settings_push_distributor_test.push.second").performClick()
        compose.onNodeWithText("Second distributor").performScrollTo().assertIsDisplayed()
        compose.runOnIdle { assertEquals(1, retries) }
    }

    @Test fun test_alert_waits_for_category_then_opens_blocked_mention_category_settings() {
        val posted = mutableListOf<TestAlertCategory>()
        setContent { category ->
            posted += category
            TestAlertResult.CATEGORY_BLOCKED
        }

        openTestAlert()
        compose
            .onNodeWithText("Post a local Android notification on this device. This does not check IRC, push delivery, or sound.")
            .assertIsDisplayed()
        compose.onNodeWithTag("settings_test_alert_messages").assertTextEquals("Messages").assertIsDisplayed()
        compose.runOnIdle { assertEquals(emptyList<TestAlertCategory>(), posted) }
        compose.onNodeWithTag("settings_test_alert_mentions").assertTextEquals("Mentions").performClick()

        compose
            .onNodeWithTag("settings_test_alert_result")
            .assertTextEquals("Test alert not sent. The Mentions notification category is blocked in Android settings.")
        compose.onNodeWithTag("settings_test_alert_open_settings").performClick()
        compose.runOnIdle {
            assertEquals(listOf(TestAlertCategory.MENTIONS), posted)
            val app = RuntimeEnvironment.getApplication()
            val intent = requireNotNull(shadowOf(app).nextStartedActivity)
            assertEquals(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS, intent.action)
            assertEquals(app.packageName, intent.getStringExtra(Settings.EXTRA_APP_PACKAGE))
            assertEquals(TestAlertCategory.MENTIONS.channelId, intent.getStringExtra(Settings.EXTRA_CHANNEL_ID))
        }
    }

    @Test fun test_alert_app_block_opens_app_notification_settings_even_when_snapshot_granted() {
        setContent { TestAlertResult.APP_BLOCKED }

        openTestAlert()
        compose.onNodeWithTag("settings_test_alert_messages").performClick()
        compose
            .onNodeWithTag("settings_test_alert_result")
            .assertTextEquals("Test alert not sent. Notifications for this app are blocked in Android settings.")
        compose.onNodeWithTag("settings_test_alert_open_settings").performClick()
        compose.runOnIdle {
            val app = RuntimeEnvironment.getApplication()
            val intent = requireNotNull(shadowOf(app).nextStartedActivity)
            assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, intent.action)
            assertEquals(app.packageName, intent.getStringExtra(Settings.EXTRA_APP_PACKAGE))
            assertNull(intent.getStringExtra(Settings.EXTRA_CHANNEL_ID))
        }
    }

    @Test fun test_alert_reports_unavailable_and_does_not_promise_display_after_submission() {
        setContent { category ->
            when (category) {
                TestAlertCategory.MESSAGES -> TestAlertResult.UNAVAILABLE
                TestAlertCategory.MENTIONS -> TestAlertResult.SENT
            }
        }

        openTestAlert()
        compose.onNodeWithTag("settings_test_alert_messages").performClick()
        compose
            .onNodeWithTag("settings_test_alert_result")
            .assertTextEquals("Test alert unavailable. Android could not post it, or notification access changed. Try again.")
        compose.onNodeWithTag("settings_test_alert_open_settings").assertDoesNotExist()
        compose.onNodeWithTag("settings_test_alert_dismiss").performClick()

        openTestAlert()
        compose.onNodeWithTag("settings_test_alert_mentions").performClick()
        compose
            .onNodeWithTag("settings_test_alert_result")
            .assertTextEquals("Test alert sent to Android. Check the notification shade; Android may not display it.")
        compose.onNodeWithTag("settings_test_alert_open_settings").assertDoesNotExist()
    }

    private fun openTestAlert() {
        compose.onNodeWithTag("settings_test_alert").performScrollTo().performClick()
    }

    private fun setContent(
        notificationsGranted: Boolean = true,
        iconSet: UiIconSet = UiIconSet.MATERIAL,
        onPostTestAlert: (TestAlertCategory) -> TestAlertResult,
    ) {
        compose.setContent {
            MotdTheme(dynamicColor = false, uiIconSet = iconSet) {
                DeliverySettingsContent(
                    deliveryMode = DeliveryMode.PERSISTENT_SOCKET,
                    pushAvailability = PushAvailability(notificationsGranted = notificationsGranted),
                    onBack = {},
                    onDeliveryMode = {},
                    onPostTestAlert = onPostTestAlert,
                )
            }
        }
    }
}
