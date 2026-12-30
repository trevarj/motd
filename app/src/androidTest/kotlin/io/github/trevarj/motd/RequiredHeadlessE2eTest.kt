package io.github.trevarj.motd

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.ActivityManager
import android.app.LocaleManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.LocaleList
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.assertTouchWidthIsEqualTo
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import io.github.trevarj.motd.ai.WhisperNativeAssertions
import io.github.trevarj.motd.attachment.AttachmentBackend
import io.github.trevarj.motd.attachment.AttachmentPrefsImpl
import io.github.trevarj.motd.attachment.assertVideoPipeFailureRemovesStagedInput
import io.github.trevarj.motd.attachment.forBackend
import io.github.trevarj.motd.audio.VoiceSendProgress
import io.github.trevarj.motd.audio.VoiceSendRequest
import io.github.trevarj.motd.bouncer.BouncerServCommands
import io.github.trevarj.motd.bouncer.BouncerServResult
import io.github.trevarj.motd.call.CallPrefs
import io.github.trevarj.motd.data.db.MessageEntity
import io.github.trevarj.motd.data.db.NetworkRole
import io.github.trevarj.motd.data.db.ObfsMode
import io.github.trevarj.motd.data.db.TimelineAnchor
import io.github.trevarj.motd.data.emoji.EmojiSetStore
import io.github.trevarj.motd.data.emoji.EmojiSets
import io.github.trevarj.motd.data.prefs.AppearancePrefsImpl
import io.github.trevarj.motd.data.prefs.ChatWallpaperPreset
import io.github.trevarj.motd.data.prefs.ColorThemePreset
import io.github.trevarj.motd.data.prefs.ContentPreviewPrefsImpl
import io.github.trevarj.motd.data.prefs.DataStoreSettingsRepository
import io.github.trevarj.motd.data.prefs.FoolPreferences
import io.github.trevarj.motd.data.prefs.FoolsMode
import io.github.trevarj.motd.data.prefs.MentionsPlacement
import io.github.trevarj.motd.data.prefs.PaletteChoice
import io.github.trevarj.motd.data.prefs.PaletteMode
import io.github.trevarj.motd.data.prefs.WallpaperChatChoice
import io.github.trevarj.motd.data.prefs.WallpaperChatChoiceKind
import io.github.trevarj.motd.data.prefs.WallpaperPatternLayout
import io.github.trevarj.motd.data.prefs.WallpaperPatternRefKind
import io.github.trevarj.motd.data.prefs.decodeWallpaperChatChoice
import io.github.trevarj.motd.data.prefs.paletteSelection
import io.github.trevarj.motd.e2e.BootstrappedNetwork
import io.github.trevarj.motd.e2e.BufferProbe
import io.github.trevarj.motd.e2e.ConnectionProbe
import io.github.trevarj.motd.e2e.E2eBootstrap
import io.github.trevarj.motd.e2e.E2eFailureArtifactRule
import io.github.trevarj.motd.e2e.E2eMilestoneRecorder
import io.github.trevarj.motd.e2e.FixtureIrcClient
import io.github.trevarj.motd.e2e.HistorySyncProbe
import io.github.trevarj.motd.e2e.MessageLifecycleProbe
import io.github.trevarj.motd.e2e.MessageRunProbe
import io.github.trevarj.motd.e2e.PaletteLinkFixture
import io.github.trevarj.motd.e2e.ScenarioHolder
import io.github.trevarj.motd.e2e.TimelineDiagnostics
import io.github.trevarj.motd.e2e.exerciseHostedProfileMetadata
import io.github.trevarj.motd.e2e.robots.BouncerRobot
import io.github.trevarj.motd.e2e.robots.ChatListRobot
import io.github.trevarj.motd.e2e.robots.ChatRobot
import io.github.trevarj.motd.e2e.robots.NetworksRobot
import io.github.trevarj.motd.e2e.robots.OnboardingRobot
import io.github.trevarj.motd.e2e.robots.PaletteRobot
import io.github.trevarj.motd.e2e.robots.SettingsRobot
import io.github.trevarj.motd.e2e.robots.TimelineRobot
import io.github.trevarj.motd.irc.event.IrcClientState
import io.github.trevarj.motd.irc.event.IrcEvent
import io.github.trevarj.motd.service.MotdNotifications
import io.github.trevarj.motd.service.NotificationActionService
import io.github.trevarj.motd.service.isPublishedDirectShareTarget
import io.github.trevarj.motd.ui.share.PendingShare
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.junit.runners.model.TestClass
import java.io.File

/** Marks the real-stack, isolated journeys required by the headless API34 gate. */
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
annotation class FastHeadlessE2e

/**
 * Headroom the Compose pump wait gets on top of the probe budget it hosts.
 *
 * The PROBE has to be the wait that expires. Its `AssertionError` carries `snapshots=/count=/
 * oldest=/newest=`, which is what tells a genuinely stalled product apart from a green baseline; a
 * `ComposeTimeoutException` would say only that a boolean never flipped.
 */
private const val COMPOSE_PUMP_GRACE_MS = 15_000L

/**
 * Budget for a wait on the history WINDOW reaching its terminal shape, shared by the probe and the
 * Compose pump that hosts it.
 *
 * Not named for the post-open step alone: the post-recreate newest-200 wait is the same kind of wait
 * — a directional paging restore driven by composition-scoped effects, at the same network scale —
 * and calling that budget a "post-open settle" made the second site read like a copied constant.
 */
private const val HISTORY_WINDOW_SETTLE_TIMEOUT_MS = 45_000L

@RunWith(AndroidJUnit4::class)
@FastHeadlessE2e
class RequiredHeadlessE2eTest {
    private val milestones = E2eMilestoneRecorder()
    private val scenario = ScenarioHolder()
    private val artifacts = E2eFailureArtifactRule(scenario, milestones)
    private val compose = createEmptyComposeRule()

    @get:Rule
    val rules: RuleChain =
        RuleChain
            .outerRule(GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS))
            .around(artifacts)
            .around(compose)

    private fun launchBootstrapped(requiredCaps: Set<String> = emptySet()): Pair<E2eBootstrap, BootstrappedNetwork> {
        milestones.record("bootstrap_start")
        val bootstrap = E2eBootstrap.fromApplication(InstrumentationRegistry.getInstrumentation().targetContext)
        val network = runBlocking { bootstrap.connectedSojuNetwork() }
        val probe = ConnectionProbe(bootstrap.seams.connections(), milestones)
        runBlocking {
            probe.awaitReady(network.rootId, emptySet())
            probe.awaitReady(network.childId, requiredCaps)
        }
        milestones.record("activity_launch_start")
        scenario.launch()
        milestones.record("activity_launch_complete")
        return bootstrap to network
    }

    @Test
    fun onboardingTrustsEphemeralTlsAndImportsNetwork() {
        val bootstrap = E2eBootstrap.fromApplication(InstrumentationRegistry.getInstrumentation().targetContext)
        scenario.launch()
        OnboardingRobot(compose).importSoju(bootstrap.args)
        val rows =
            runBlocking {
                bootstrap.seams
                    .networks()
                    .observeNetworks()
                    .first()
            }
        val root = rows.single { it.role == NetworkRole.BOUNCER_ROOT }
        val child =
            rows.single {
                it.role == NetworkRole.BOUNCER_CHILD && it.parentId == root.id &&
                    it.name == "libera" && !it.bouncerNetId.isNullOrBlank()
            }
        runBlocking { ConnectionProbe(bootstrap.seams.connections(), milestones).awaitReady(child.id, emptySet()) }
        assertTrue(runBlocking { bootstrap.seams.certTrust().isPinned(bootstrap.args.host, bootstrap.args.port, bootstrap.args.fingerprint) })
        compose.onAllNodesWithTag("cert_trust_dialog", useUnmergedTree = true).assertCountEquals(0)
        milestones.record("onboarding_imported", "root=${root.id} child=${child.id}")
        val chats = ChatListRobot(compose)
        val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources
        chats.click("chatlist_selection_close")
        val row = "drawer_network_row_${root.id}"
        chats.awaitTag(row)
        compose.onNodeWithTag(row, useUnmergedTree = true).performTouchInput { longClick() }
        compose.onNodeWithText(resources.getString(R.string.drawer_server_messages)).performClick()
        chats.click("chat_services_grid")
        compose.onAllNodesWithTag("chat_composer_field", useUnmergedTree = true).assertCountEquals(0)
        compose.onAllNodesWithTag("chat_services_ChanServ", useUnmergedTree = true).assertCountEquals(0)
        chats.click("chat_services_bouncer")
        chats.awaitTag("network_settings_bouncer_networks")
        chats.click("settings_back")
        chats.awaitTag("chat_services_grid")
        chats.awaitTagGone("chat_services_menu")
    }

    private fun assertProfileFoolFollowsAccount(
        bootstrap: E2eBootstrap,
        probe: MessageLifecycleProbe,
        bufferId: Long,
    ) {
        val chat = ChatRobot(compose)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val toggle = "nick_sheet_fool_toggle"

        fun openProfile(
            sender: FixtureIrcClient,
            account: String,
            suffix: String,
        ) {
            val text = "foolprofile${sender.nick}$suffix"
            sender.sendMessage(bootstrap.args.channel, text)
            val row = runBlocking { probe.awaitCanonicalFromAnySender(text, bufferId) }
            assertEquals(account, row.senderAccount)
            TimelineRobot(compose).assertMessageVisible(row.tag())
            compose
                .onNode(hasText(sender.nick) and hasAnyAncestor(hasTestTag(row.tag())), useUnmergedTree = true)
                .performTouchInput { longClick() }
            chat.scrollContainerTo("nick_sheet_actions", toggle, timeoutMs = 20_000)
        }

        fun awaitAction(labelRes: Int) {
            val label = context.getString(labelRes)
            val expected = hasText(label) and hasAnyAncestor(hasTestTag(toggle))
            compose.waitUntil(20_000) {
                compose.onAllNodes(expected, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
        }

        fun dismissProfile() {
            // ModalBottomSheet owns a dialog window. Dispatching Back to the activity instead
            // can pop the chat underneath it, which also makes the sheet disappear.
            val sheet = hasTestTag("nick_sheet")
            val dismiss = SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss) and (sheet or hasAnyAncestor(sheet))
            compose.onAllNodes(dismiss, useUnmergedTree = true)[0].performSemanticsAction(SemanticsActions.Dismiss)
            chat.awaitTagGone("nick_sheet")
            chat.assertDisplayed("chat_timeline")
        }

        FixtureIrcClient.connect(bootstrap.args, registerAccount = true).use { sender ->
            val account = sender.nick
            sender.changeNick("${account}a")
            openProfile(sender, account, "before")
            awaitAction(R.string.nick_sheet_add_fool)
            chat.click(toggle)
            awaitAction(R.string.nick_sheet_remove_fool)
            dismissProfile()

            sender.changeNick("${account}b")
            openProfile(sender, account, "after")
            awaitAction(R.string.nick_sheet_remove_fool)
            chat.click(toggle)
            awaitAction(R.string.nick_sheet_add_fool)
            dismissProfile()
            milestones.record("fool_account_follows_nick_change", "buffer=$bufferId")
        }
    }

    @Test
    fun sendEchoPersistsVisibleRowAndReconnects() {
        val (bootstrap, network) =
            launchBootstrapped(
                setOf(
                    "echo-message",
                    "draft/chathistory",
                    "batch",
                    "message-tags",
                    "server-time",
                ),
            )
        val bufferId = runBlocking { BufferProbe(bootstrap.seams.buffers(), milestones).awaitJoinedChannel(network.childId, bootstrap.args.channel) }
        SettingsRobot(compose).apply {
            open()
            scrollToAndClick("settings_category_labs")
            scrollToAndClick("labs_ai")
            assertDisplayed("screen_ai_labs")
            compose.onNodeWithTag("ai_dictation_switch_row", useUnmergedTree = true).performScrollTo().assertIsOff()
            scrollToAndClick("ai_dictation_settings")
            assertDisplayed("screen_ai_dictation")
            scrollToAndClick("ai_dictation_model")
            assertDisplayed("ai_dictation_english_fast_download")
            scrollToAndClick("ai_dictation_nemotron_download")
            assertDisplayed("ai_dictation_nemotron_download_confirm")
            click("ai_dictation_nemotron_download_cancel")
            awaitTagGone("ai_dictation_nemotron_download_confirm")
            compose.onNodeWithTag("ai_dictation_switch_row", useUnmergedTree = true).performScrollTo().assertIsOff()
            click("settings_back")
            scrollToAndClick("ai_transcription_settings")
            val voiceSwitch = compose.onNodeWithTag("ai_transcription_switch_row", useUnmergedTree = true)
            voiceSwitch.performScrollTo().assertIsOff()
            scrollToAndClick("ai_transcription_model")
            awaitTag("ai_whisper_refresh")
            compose.onNodeWithTag("ai_whisper_download_ggml-tiny-q5_1.bin", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
            scrollToAndClick("ai_recommended_transcription_download")
            assertDisplayed("ai_transcription_download_confirm")
            click("ai_transcription_download_cancel")
            awaitTagGone("ai_transcription_download_confirm")
            voiceSwitch.performScrollTo().assertIsOff()
            click("settings_back")
            scrollToAndClick("ai_text_tools_settings")
            scrollToAndClick("ai_manage_styles")
            click("ai_style_add")
            replace("ai_style_name", "Warm")
            replace("ai_style_instruction", "   ")
            compose.onNodeWithTag("ai_style_save", useUnmergedTree = true).assertIsNotEnabled()
            compose.onNodeWithTag("ai_style_preview", useUnmergedTree = true).assertIsNotEnabled()
            val cancelLabel = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.action_cancel)
            compose.onNodeWithText(cancelLabel).performClick()
            awaitTagGone("ai_style_save")
            dismissChoiceSheet("ai_custom_styles")
            click("settings_back")
            assertDisplayed("screen_ai_labs")
            scrollToAndClick("ai_translation_settings")
            assertDisplayed("screen_ai_translation")
            scrollToAndClick("ai_translation_add_languages")
            scrollToAndClick("ai_translation_choice_en-es")
            assertDisplayed("ai_translation_review_download")
            click("ai_translation_review_download")
            assertDisplayed("ai_translation_confirm_download")
            click("ai_translation_confirm_download_cancel")
            awaitTagGone("ai_translation_confirm_download")
            compose.onNodeWithTag("ai_translation_enabled_row", useUnmergedTree = true).performScrollTo().assertIsOff()
            compose.onNodeWithTag("ai_translation_benchmarks", useUnmergedTree = true).performScrollTo().assertIsNotEnabled()
            click("settings_back")
            assertDisplayed("screen_ai_labs")
            click("settings_back")
            returnToRoot()
            click("settings_back")
        }
        ChatListRobot(compose).open(bufferId)
        compose.onNodeWithTag("chat_composer_field", useUnmergedTree = true).assertIsDisplayed()
        val timeline = compose.onNodeWithTag("chat_timeline")
        compose.waitUntil("entry placement exposes the interactive timeline", 20_000) {
            runCatching { timeline.assertIsDisplayed() }.isSuccess
        }
        val pillBounds =
            compose.onNodeWithTag("chat_composer_pill", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val primaryActionBounds =
            compose
                .onNode(hasTestTag("chat_composer_send") or hasTestTag("chat_composer_voice"), useUnmergedTree = true)
                .getUnclippedBoundsInRoot()
        val primaryActionHeight = primaryActionBounds.bottom - primaryActionBounds.top
        assertTrue("Primary action must meet the minimum touch height", primaryActionHeight >= 48.dp)
        assertTrue(primaryActionBounds.left >= pillBounds.left && primaryActionBounds.right <= pillBounds.right)
        assertTrue(primaryActionBounds.top >= pillBounds.top && primaryActionBounds.bottom <= pillBounds.bottom)
        val timelineBounds = timeline.getUnclippedBoundsInRoot()
        val bottomHostBounds = compose.onNodeWithTag("chat_bottom_host").getUnclippedBoundsInRoot()
        assertEquals("The real message viewport continues behind the floating input", bottomHostBounds.bottom, timelineBounds.bottom)
        assertTrue(timelineBounds.bottom > pillBounds.top)
        val chat = ChatRobot(compose)
        val channel = bootstrap.args.channel
        val connections = bootstrap.seams.connections()
        val client = checkNotNull(connections.clientFor(network.childId))
        assertTrue("Fixture channel must start joined", client.joinedChannels.value.any { it.equals(channel, ignoreCase = true) })
        assertTrue("Downstream JOIN saves the upstream-only fixture channel in Soju", runBlocking { connections.joinChannel(network.childId, channel) })
        try {
            chat.send("/part :detach")
            val detachedStatus =
                awaitWhileComposing("Soju acknowledges the PART and BouncerServ reports channel status", 20_000) {
                    withTimeout(20_000) {
                        client.joinedChannels.first { channels -> channels.none { it.equals(channel, ignoreCase = true) } }
                        bootstrap.seams.bouncerServ().execute(network.rootId, BouncerServCommands.channelStatus("libera"))
                    }
                }
            check(detachedStatus is BouncerServResult.Success) { "BouncerServ channel status failed: $detachedStatus" }
            val expectedDetached = "$channel [joined, detached]"
            assertTrue("Expected $expectedDetached in ${detachedStatus.replies}", expectedDetached in detachedStatus.replies)
        } finally {
            assertTrue("Reattach the fixture channel", runBlocking { connections.joinChannel(network.childId, channel) })
            awaitWhileComposing("Soju reattaches the fixture channel", 20_000) {
                withTimeout(20_000) {
                    client.joinedChannels.first { channels -> channels.any { it.equals(channel, ignoreCase = true) } }
                }
            }
        }
        milestones.record("channel_detached_and_reattached", "buffer=$bufferId")

        val token = "required${bootstrap.args.runId.filter(Char::isLetterOrDigit).takeLast(16)}"
        val probe = MessageLifecycleProbe(bootstrap.seams.search(), milestones)
        val canonical =
            runBlocking {
                coroutineScope {
                    val observed = async(start = CoroutineStart.UNDISPATCHED) { probe.awaitCanonical(token, bufferId) }
                    ChatRobot(compose).send(token)
                    observed.await()
                }
            }
        TimelineRobot(compose).assertMessageVisible(canonical.tag())
        val sentDescription = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.chat_sent)
        val canonicalSent = hasContentDescription(sentDescription) and hasAnyAncestor(hasTestTag(canonical.tag()))
        compose.waitUntil("canonical row renders Sent without reopening", 20_000) {
            runCatching { compose.onNode(canonicalSent, useUnmergedTree = true).assertIsDisplayed() }.isSuccess
        }
        val canonicalRow = compose.onNodeWithTag(canonical.tag(), useUnmergedTree = true)
        val messageActionsLabel = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.chat_bubble_actions)
        val longPressSurface =
            SemanticsMatcher("canonical message long-press surface") {
                it.config.contains(SemanticsActions.OnLongClick) &&
                    it.config[SemanticsActions.OnLongClick].label == messageActionsLabel
            }
        val bubble =
            compose
                .onNode(
                    hasAnyAncestor(hasTestTag(canonical.tag())) and longPressSurface,
                    useUnmergedTree = true,
                ).assertIsDisplayed()
        val rowBounds = canonicalRow.fetchSemanticsNode().boundsInRoot
        val bubbleBounds = bubble.fetchSemanticsNode().boundsInRoot
        // Hold the existing source surface, outside its independently interactive text child.
        val pressPosition = Offset(bubbleBounds.center.x, bubbleBounds.bottom - 1f) - rowBounds.topLeft
        canonicalRow.performTouchInput { longClick(pressPosition) }
        ChatRobot(compose).apply {
            click("message_action_translate")
            assertDisplayed("message_translation_picker")
            compose.onAllNodesWithTag("message_translation_local", useUnmergedTree = true).assertCountEquals(0)
            click("message_translation_cancel")
            awaitTagGone("message_translation_picker")
        }
        TimelineRobot(compose).assertMessageVisible(canonical.tag())
        compose.onNode(canonicalSent, useUnmergedTree = true).assertIsDisplayed()
        runBlocking {
            bootstrap.seams.connections().disconnect(network.childId)
            bootstrap.seams.connections().connect(network.childId)
            ConnectionProbe(bootstrap.seams.connections(), milestones).awaitReady(
                network.childId,
                setOf(
                    "echo-message",
                    "draft/chathistory",
                    "batch",
                    "message-tags",
                    "server-time",
                ),
            )
        }
        val after = runBlocking { probe.awaitCanonical(token, bufferId) }
        assertEquals(canonical.id, after.id)
        TimelineRobot(compose).assertMessageVisible(after.tag())
        compose.onNode(canonicalSent, useUnmergedTree = true).assertIsDisplayed()

        val queued = "${token}queued"
        val scheduled = "$token scheduled"
        runBlocking { bootstrap.seams.connections().disconnect(network.childId) }
        chat.send(queued)
        val pendingRow =
            runBlocking {
                withTimeout(20_000) {
                    bootstrap.seams
                        .search()
                        .search(queued, bufferId)
                        .first { results ->
                            results.hits.any { it.message.text == queued && it.message.isSelf }
                        }.hits
                        .single { it.message.text == queued && it.message.isSelf }
                        .message
                }
            }
        assertTrue(pendingRow.msgid == null && !pendingRow.failed)
        val sendingDescription = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.chat_sending)
        val queuedProgress =
            hasContentDescription(sendingDescription) and hasAnyAncestor(hasTestTag(pendingRow.tag())) and
                SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)
        compose.waitUntil("offline message shows the send spinner", 20_000) {
            runCatching { compose.onNode(queuedProgress, useUnmergedTree = true).assertIsDisplayed() }.isSuccess
        }
        compose
            .onNodeWithTag("chat_composer_field", useUnmergedTree = true)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))

        chat.replace("chat_composer_field", scheduled)
        compose.onNodeWithTag("chat_composer_send", useUnmergedTree = true).performTouchInput { longClick() }
        chat.assertDisplayed("scheduled_sheet")
        chat.click("scheduled_confirm")
        chat.awaitTagGone("scheduled_sheet")
        compose
            .onNodeWithTag("chat_composer_field", useUnmergedTree = true)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
        chat.click("scheduled_view")
        chat.assertDisplayed("scheduled_list")
        compose
            .onNode(hasText(scheduled) and hasAnyAncestor(hasTestTag("scheduled_list")), useUnmergedTree = true)
            .assertIsDisplayed()
        runBlocking {
            val pending =
                bootstrap.seams
                    .search()
                    .search(token, bufferId)
                    .first()
            assertTrue(pending.hits.none { it.message.text == scheduled })
            bootstrap.seams.connections().connect(network.childId)
        }
        val queuedEcho = runBlocking { probe.awaitCanonical(queued, bufferId) }
        assertEquals(pendingRow.id, queuedEcho.id)
        val scheduledEcho = runBlocking { probe.awaitCanonical(scheduled, bufferId) }
        scenario.scenario?.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        TimelineRobot(compose).assertMessageVisible(scheduledEcho.tag())
        TimelineRobot(compose).assertMessageVisible(queuedEcho.tag())

        runBlocking { ConnectionProbe(bootstrap.seams.connections(), milestones).awaitReady(network.childId, setOf("account-tag")) }
        assertProfileFoolFollowsAccount(bootstrap, probe, bufferId)

        scenario.scenario?.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        ChatListRobot(compose).awaitTag("chatlist_row_$bufferId")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val notificationManager = checkNotNull(context.getSystemService(NotificationManager::class.java))
        val connectionProbe = ConnectionProbe(bootstrap.seams.connections(), milestones)
        val currentClient = checkNotNull(bootstrap.seams.connections().clientFor(network.childId))
        val nick = (currentClient.state.value as IrcClientState.Ready).nick
        val mentionText = "$nick: automention$token"
        val replyToken = "autoreply$token"
        val ordinaryToken = "autoordinary$token"
        var bubbleContent: PendingIntent? = null
        FixtureIrcClient.connect(bootstrap.args).use { sender ->
            sender.sendMessage(bootstrap.args.channel, mentionText)
            sender.flushThroughServer("automention$token")
            val mention = runBlocking { probe.awaitCanonicalFromAnySender(mentionText, bufferId) }
            assertTrue(mention.hasMention)
            var postedMention: Notification? = null
            compose.waitUntil("posted channel mention for buffer=$bufferId", 20_000) {
                postedMention =
                    notificationManager.activeNotifications
                        .firstOrNull {
                            it.id == MotdNotifications.messageNotificationId(bufferId) &&
                                it.tag == "channel_mentions" &&
                                NotificationCompat.MessagingStyle
                                    .extractMessagingStyleFromNotification(it.notification)
                                    ?.messages
                                    ?.any { message -> message.text.toString() == mentionText } == true
                        }?.notification
                postedMention != null
            }
            val notification = checkNotNull(postedMention)
            assertEquals(0, notification.flags and Notification.FLAG_LOCAL_ONLY)
            assertEquals(Notification.VISIBILITY_PRIVATE, notification.visibility)
            assertTrue(checkNotNull(notification.publicVersion).extras.getCharSequence(Notification.EXTRA_TEXT) != mentionText)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                assertTrue(!notification.shortcutId.isNullOrBlank())
                val bubble = checkNotNull(NotificationCompat.BubbleMetadata.fromPlatform(notification.bubbleMetadata))
                assertTrue(!bubble.autoExpandBubble)
                assertTrue(!bubble.isNotificationSuppressed)
                val pendingIntent = checkNotNull(bubble.intent)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    assertTrue(pendingIntent.isActivity)
                    assertTrue(!pendingIntent.isImmutable)
                }
                bubbleContent = pendingIntent
            }
            val actions = checkNotNull(notification.actions)
            val replyAction = actions.single { it.semanticAction == Notification.Action.SEMANTIC_ACTION_REPLY }
            val readAction = actions.single { it.semanticAction == Notification.Action.SEMANTIC_ACTION_MARK_AS_READ }
            assertTrue(actions.indices.none { NotificationCompat.getAction(notification, it)?.showsUserInterface == true })
            assertEquals(NotificationActionService.KEY_REPLY, checkNotNull(replyAction.remoteInputs).single().resultKey)
            assertTrue(readAction.remoteInputs.isNullOrEmpty())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                assertTrue(replyAction.actionIntent.isService)
                assertTrue(!replyAction.actionIntent.isImmutable)
                assertTrue(readAction.actionIntent.isService)
                assertTrue(readAction.actionIntent.isImmutable)
                assertTrue(checkNotNull(notification.contentIntent).isActivity)
            }
            runBlocking {
                bootstrap.seams.connections().disconnect(network.childId)
                connectionProbe.awaitDisconnected(network.childId)
            }
            val fillIn = Intent()
            RemoteInput.addResultsToIntent(
                replyAction.remoteInputs,
                fillIn,
                Bundle().apply { putCharSequence(NotificationActionService.KEY_REPLY, replyToken) },
            )
            replyAction.actionIntent.send(context, 0, fillIn)
            val replied = runBlocking { probe.awaitCanonical(replyToken, bufferId) }
            assertEquals(bufferId, replied.bufferId)
            sender.flushThroughServer("autoreply$token")
            val replyRows =
                runBlocking {
                    bootstrap.seams
                        .search()
                        .search(replyToken, bufferId)
                        .first()
                        .hits
                        .map { it.message }
                        .filter { it.text == replyToken }
                }
            assertEquals(listOf(replied.id), replyRows.map { it.id })
            ChatListRobot(compose).awaitTag("chatlist_row_$bufferId")
            runBlocking { connectionProbe.awaitReady(network.childId, setOf("draft/read-marker")) }

            // Another mention would update the captured mark-read PendingIntent's boundary.
            runBlocking { awaitWallClockAfter(mention.serverTime) }
            sender.sendMessage(bootstrap.args.channel, ordinaryToken)
            sender.flushThroughServer("autoordinary$token")
            val ordinary = runBlocking { probe.awaitCanonicalFromAnySender(ordinaryToken, bufferId) }
            assertTrue(!ordinary.hasMention)
            assertTrue(mention.serverTime < ordinary.serverTime)
            readAction.actionIntent.send(context, 0, Intent())
            // Wait for the bouncer's timestamp-only echo to replace the precise local event ID.
            val markedRoom =
                runBlocking {
                    withTimeout(20_000) {
                        bootstrap.seams.buffers().observeBuffer(bufferId).first { room ->
                            room != null && room.readMarkerTime == mention.serverTime &&
                                room.localReadAnchorTime == mention.serverTime && room.localReadAnchorEventId == Long.MAX_VALUE
                        }
                    }
                }
            assertTrue(checkNotNull(checkNotNull(markedRoom).localReadAnchorTime) < ordinary.serverTime)
            ChatListRobot(compose).awaitTag("chatlist_row_$bufferId")
            milestones.record("notification_reply_and_read", "buffer=$bufferId reply=${replied.id} unread=${ordinary.id}")

            val snoozedText = "$nick: autosnooze$token"
            sender.sendMessage(bootstrap.args.channel, snoozedText)
            sender.flushThroughServer("autosnooze$token")
            val snoozed = runBlocking { probe.awaitCanonicalFromAnySender(snoozedText, bufferId) }
            val notificationId = MotdNotifications.messageNotificationId(bufferId)
            var muteAction: Notification.Action? = null
            compose.waitUntil("the unread mention offers a mute action", 20_000) {
                muteAction =
                    notificationManager.activeNotifications
                        .singleOrNull { it.id == notificationId && it.tag == "channel_mentions" }
                        ?.notification
                        ?.takeIf {
                            NotificationCompat.MessagingStyle
                                .extractMessagingStyleFromNotification(it)
                                ?.messages
                                ?.any { message -> message.text.toString() == snoozedText } == true
                        }?.actions
                        ?.singleOrNull { it.semanticAction == Notification.Action.SEMANTIC_ACTION_MUTE }
                muteAction != null
            }
            val muteIntent = checkNotNull(muteAction).actionIntent
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) assertTrue(muteIntent.isService && muteIntent.isImmutable)
            muteIntent.send(context, 0, Intent())
            compose.waitUntil("mute clears the room's notifications", 20_000) {
                notificationManager.activeNotifications.none { it.id == notificationId }
            }
            val roomAfterMute =
                runBlocking {
                    val buffers = bootstrap.seams.buffers()
                    checkNotNull(buffers.observeBuffer(bufferId).first())
                }
            assertTrue(checkNotNull(roomAfterMute.notificationMuteUntil) > System.currentTimeMillis())
            assertEquals(markedRoom.localReadAnchorTime, roomAfterMute.localReadAnchorTime)
            assertEquals(markedRoom.localReadAnchorEventId, roomAfterMute.localReadAnchorEventId)
            assertEquals(markedRoom.readMarkerTime, roomAfterMute.readMarkerTime)
            assertEquals(markedRoom.localUnreadFloorTime, roomAfterMute.localUnreadFloorTime)
            assertTrue(!markerAtLeast(roomAfterMute.localReadAnchorTime, roomAfterMute.localReadAnchorEventId, snoozed.anchor()))
            milestones.record("notification_muted_without_reading", "buffer=$bufferId event=${snoozed.id}")
        }
        val bubbleIntent = bubbleContent
        if (bubbleIntent == null) {
            ChatListRobot(compose).open(bufferId)
        } else {
            bubbleIntent.send()
            val bubbleChat = ChatRobot(compose)
            bubbleChat.awaitTag("chat_open_in_motd")
            val bubbleReply = "autobubblereply$token"
            bubbleChat.send(bubbleReply)
            val echo = runBlocking { probe.awaitCanonical(bubbleReply, bufferId) }
            bubbleChat.click("chat_open_in_motd")
            bubbleChat.awaitTagGone("chat_open_in_motd")
            TimelineRobot(compose).assertMessageVisible(echo.tag())
            milestones.record("bubble_reply_and_full_chat", "buffer=$bufferId event=${echo.id}")
        }

        WhisperNativeAssertions.assertMalformedModelsDoNotAbortOrPoisonLaterInspections()

        val fixture =
            File(
                InstrumentationRegistry.getInstrumentation().targetContext.cacheDir,
                "required-${bootstrap.args.runId}.ogg",
            )
        try {
            InstrumentationRegistry.getInstrumentation().context.assets.open("required-voice.ogg").use { source ->
                fixture.outputStream().use { target -> source.copyTo(target) }
            }
            val client = checkNotNull(bootstrap.seams.connections().clientFor(network.childId))
            val (upload, echo) =
                runBlocking {
                    coroutineScope {
                        val echoed =
                            async(start = CoroutineStart.UNDISPATCHED) {
                                client.broadcastEvents
                                    .filterIsInstance<IrcEvent.ChatMessage>()
                                    .first {
                                        it.isSelf &&
                                            it.ctx.clientTags["+trevarj.github.io/audio"] == "1"
                                    }
                            }
                        val uploaded =
                            bootstrap.seams
                                .voiceMessages()
                                .send(
                                    VoiceSendRequest(
                                        bufferId = bufferId,
                                        file = fixture,
                                        durationMs = 1_000,
                                        mimeType = "audio/ogg",
                                        extension = ".ogg",
                                        sizeBytes = fixture.length(),
                                        encrypt = false,
                                    ),
                                ).filterIsInstance<VoiceSendProgress.Complete>()
                                .first()
                        uploaded to echoed.await()
                    }
                }
            val expectedBody = "[voice 0:01 audio/ogg] ${upload.url}"
            assertEquals("1", echo.ctx.clientTags["+trevarj.github.io/audio"])
            assertEquals(expectedBody, echo.text)
            assertTrue("expires=" !in echo.text)
            val voice = runBlocking { probe.awaitCanonicalContaining("voice", upload.url, bufferId) }
            assertEquals(echo.text, voice.text)
            // A persisted row may still be waiting for composition or viewport alignment. Snapshot
            // the presented list, key map, Room, and history window on both outcomes so a timeout
            // identifies the disagreeing boundary.
            TimelineRobot(compose).assertCompactAudioPlayer(
                voice.tag(),
                voice.id,
                diagnostics =
                    TimelineDiagnostics(
                        compose = compose,
                        targetContext = InstrumentationRegistry.getInstrumentation().targetContext,
                        artifactPrefix = artifacts.artifactPrefix(),
                        milestones = milestones,
                        bufferId = bufferId,
                        probedEventId = voice.id,
                        probedMsgid = voice.msgid,
                    ),
            )
            milestones.record("filehost_audio_rendered", "buffer=$bufferId")
        } finally {
            fixture.delete()
        }
        assertSharedImageReviewReturnsToUpload(bufferId)
        val cancel = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.action_cancel)
        compose.onNodeWithText(cancel).performClick()
        ChatRobot(compose).awaitTagGone("attachment_upload")
        exerciseDirectShare(bootstrap, bufferId)
        exerciseOrderedSharedFiles(bootstrap, bufferId)
        exerciseVideoCompression(bufferId)
    }

    private fun exerciseDirectShare(
        bootstrap: E2eBootstrap,
        bufferId: Long,
    ) {
        val chat = ChatRobot(compose)
        val field = compose.onNodeWithTag("chat_composer_field", useUnmergedTree = true)
        val drafts = bootstrap.seams.composerDrafts()
        val draft = "Unsent draft"
        val shared = "directshare${bootstrap.args.runId.filter(Char::isLetterOrDigit)}"
        val empty = SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString(""))

        field.assert(empty)
        requireNotNull(scenario.scenario).onActivity { it.onBackPressedDispatcher.onBackPressed() }
        ChatListRobot(compose).awaitTag("chatlist_row_$bufferId")
        chooseDirectShareTarget(bufferId, bootstrap.args.channel, shared)
        chat.assertDisplayed("direct_share_cancel_prefill")
        compose.waitUntil("Direct Share focuses the empty composer", 10_000) {
            compose.onAllNodes(hasTestTag("chat_composer_field") and isFocused(), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        chat.assertComposerText(shared)
        val title = hasText(bootstrap.args.channel) and hasAnyAncestor(hasTestTag("chat_title"))
        compose.onNode(title, useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("direct_share_add_to_draft", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("share_picker_list").assertDoesNotExist()
        chat.replace("chat_composer_field", "$shared edited")
        chat.assertComposerText("$shared edited")
        assertEquals(null, runBlocking { drafts.loadDraft(bufferId) })
        chat.click("direct_share_cancel_prefill")
        chat.awaitTagGone("direct_share_cancel_prefill")
        field.assert(empty)
        assertEquals(null, runBlocking { drafts.loadDraft(bufferId) })
        milestones.record("direct_share_cancelled_temporary_prefill", "buffer=$bufferId")

        chat.replace("chat_composer_field", draft)
        chooseDirectShareTarget(bufferId, bootstrap.args.channel, shared)
        chat.awaitTag("direct_share_add_to_draft")
        chat.assertComposerText(draft)
        compose.onNodeWithTag("direct_share_cancel_prefill", useUnmergedTree = true).assertDoesNotExist()
        requireNotNull(scenario.scenario).onActivity { activity ->
            assertEquals(Intent.ACTION_SEND, activity.intent.action)
        }
        chat.click("direct_share_add_to_draft")
        val expected = SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("$draft $shared"))
        compose.waitUntil("Direct Share appends to the open chat's draft", 10_000) {
            compose.onAllNodes(hasTestTag("chat_composer_field") and expected, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("share_picker_list").assertDoesNotExist()
        val search = bootstrap.seams.search()
        val hits = runBlocking { search.search(shared, bufferId).first().hits }
        assertTrue(hits.isEmpty())
        chat.replace("chat_composer_field", "")
        milestones.record("direct_share_prefilled_open_chat", "buffer=$bufferId")
    }

    private fun chooseDirectShareTarget(
        bufferId: Long,
        channel: String,
        shared: String,
    ) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        compose.waitUntil("MOTD publishes the channel shortcut before opening Sharesheet", 20_000) {
            instrumentation.targetContext.isPublishedDirectShareTarget(bufferId)
        }
        val chooser = instrumentation.uiAutomation
        val accessibilityFlags = chooser.serviceInfo.flags
        chooser.serviceInfo =
            chooser.serviceInfo.apply {
                flags = accessibilityFlags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            }
        var appActive = false
        var resolverSeen = false
        var labelSeen = false
        var clickableSeen = false
        try {
            requireNotNull(scenario.scenario).onActivity { activity ->
                activity.startActivity(
                    Intent
                        .createChooser(
                            Intent(Intent.ACTION_SEND)
                                .setPackage(activity.packageName)
                                .setType("text/plain")
                                .putExtra(Intent.EXTRA_TEXT, shared),
                            null,
                        ).putExtra(Intent.EXTRA_AUTO_LAUNCH_SINGLE_CHOICE, false),
                )
            }
            compose.waitUntil("Android Sharesheet offers the channel directly", 20_000) {
                val active = chooser.rootInActiveWindow
                appActive = appActive || active?.packageName?.toString() == instrumentation.targetContext.packageName
                (sequenceOf(active) + chooser.windows.asSequence().map { it.root }).any { root ->
                    val owner = root?.packageName?.toString()
                    if (owner != "android" && owner != "com.android.intentresolver") return@any false
                    resolverSeen = true
                    clickShareTarget(root, channel) { clickable ->
                        labelSeen = true
                        clickableSeen = clickableSeen || clickable
                    }
                }
            }
        } catch (timeout: ComposeTimeoutException) {
            val lowRam = instrumentation.targetContext.getSystemService(ActivityManager::class.java).isLowRamDevice
            milestones.record(
                "direct_share_chooser_timeout",
                "resolver=$resolverSeen,label=$labelSeen,clickable=$clickableSeen,app=$appActive,low_ram=$lowRam",
            )
            throw timeout
        } finally {
            chooser.serviceInfo = chooser.serviceInfo.apply { flags = accessibilityFlags }
        }
    }

    private fun clickShareTarget(
        node: AccessibilityNodeInfo?,
        label: String,
        foundLabel: (clickable: Boolean) -> Unit,
    ): Boolean {
        if (node == null) return false
        if (node.text?.contains(label, ignoreCase = true) == true || node.contentDescription?.contains(label, ignoreCase = true) == true) {
            var target: AccessibilityNodeInfo? = node
            while (target != null && !target.isClickable) target = target.parent
            foundLabel(target != null)
            if (target?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) return true
        }
        return (0 until node.childCount).any { clickShareTarget(node.getChild(it), label, foundLabel) }
    }

    private fun assertSharedImageReviewReturnsToUpload(bufferId: Long) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "camera").apply { mkdirs() }
        val fixture = File.createTempFile("required-review-", ".png", directory)
        try {
            val bitmap = Bitmap.createBitmap(96, 54, Bitmap.Config.ARGB_8888)
            try {
                bitmap.eraseColor(Color.BLUE)
                fixture.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            } finally {
                bitmap.recycle()
            }
            val source = FileProvider.getUriForFile(context, "${context.packageName}.camera", fixture)
            checkNotNull(scenario.scenario).onActivity { activity ->
                activity.startActivity(
                    Intent(Intent.ACTION_SEND)
                        .setClass(activity, MainActivity::class.java)
                        .setType("image/png")
                        .putExtra(Intent.EXTRA_STREAM, source)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                )
            }
            val chat = ChatRobot(compose)
            chat.awaitTag("share_picker_list")
            ChatListRobot(compose).open(bufferId)
            chat.click("attachment_thumbnail")
            chat.assertDisplayed("image_viewer_image")
            chat.click("attachment_review_close")
            chat.awaitTagGone("attachment_review_dialog")
            chat.assertDisplayed("attachment_thumbnail")
            chat.assertDisplayed("attachment_upload")
            compose.onNodeWithTag("chat_composer_upload_preview", useUnmergedTree = true).assertDoesNotExist()
            milestones.record("attachment_image_review_returned", "buffer=$bufferId")
            chat.click("attachment_edit_image")
            chat.awaitTag("image_edit_cover")
            chat.click("image_edit_cover")
            chat.click("image_edit_add_cover")
            chat.click("image_edit_review")
            chat.awaitTag("image_edit_result")
            chat.click("image_edit_use_copy")
            chat.awaitTag("attachment_edited")
            chat.assertDisplayed("attachment_upload")
            chat.awaitTagGone("attachment_strip_metadata_row")
            compose.onNodeWithTag("chat_composer_upload_preview", useUnmergedTree = true).assertDoesNotExist()
            milestones.record("attachment_edited_copy_waits_for_upload", "buffer=$bufferId")
        } finally {
            fixture.delete()
        }
    }

    private fun exerciseVideoCompression(bufferId: Long) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) assertVideoPipeFailureRemovesStagedInput(context)
        val prefs = AttachmentPrefsImpl(context)
        val originalConfig = runBlocking { prefs.config.first() }
        val existingUrls = runBlocking { prefs.recentUploads.first().mapTo(HashSet()) { it.url } }
        val directory = File(context.cacheDir, "camera").apply { mkdirs() }
        val fixture = File.createTempFile("required-compression-", ".mp4", directory)
        val limit = 96L * 1024
        try {
            val assets = instrumentation.context.assets
            val original = assets.open("required-video-compression.mp4").use { it.readBytes() }
            assertTrue(original.size > limit)
            fixture.writeBytes(original)
            runBlocking {
                prefs.setConfig(originalConfig.forBackend(AttachmentBackend.SOJU_FILEHOST).copy(sizeLimitBytes = limit, stripMetadata = false))
            }
            val source = FileProvider.getUriForFile(context, "${context.packageName}.camera", fixture)
            checkNotNull(scenario.scenario).onActivity { activity ->
                activity.startActivity(
                    Intent(Intent.ACTION_SEND)
                        .setClass(activity, MainActivity::class.java)
                        .setType("video/mp4")
                        .putExtra(Intent.EXTRA_STREAM, source)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                )
            }
            val chat = ChatRobot(compose)
            chat.awaitTag("share_picker_list")
            ChatListRobot(compose).open(bufferId)
            val upload = compose.onNodeWithTag("attachment_upload", useUnmergedTree = true)
            chat.awaitTag("attachment_size_limit_error")
            upload.assertIsNotEnabled()
            chat.click("attachment_compress_to_fit")
            chat.assertDisplayed("attachment_compression_ready")
            assertTrue(runBlocking { prefs.recentUploads.first().all { it.url in existingUrls } })
            assertTrue(original.contentEquals(fixture.readBytes()))

            chat.click("attachment_compression_keep_original")
            chat.awaitTagGone("attachment_compression_ready")
            chat.awaitTag("attachment_size_limit_error")
            upload.assertIsNotEnabled()
            chat.click("attachment_compress_to_fit")
            chat.assertDisplayed("attachment_compression_ready")
            assertTrue(runBlocking { prefs.recentUploads.first().all { it.url in existingUrls } })
            chat.click("attachment_upload")
            val receipts =
                awaitWhileComposing("approved video uploaded through the isolated Soju file host", 30_000) {
                    prefs.recentUploads.first { rows -> rows.any { it.url !in existingUrls } }
                }
            val receipt = receipts.single { it.url !in existingUrls }
            assertEquals(AttachmentBackend.SOJU_FILEHOST, receipt.backend)
            assertEquals("video/mp4", receipt.mimeType)
            assertTrue(checkNotNull(receipt.sizeBytes) in 1..limit)
            assertTrue(original.contentEquals(fixture.readBytes()))
            chat.awaitTagGone("attachment_confirmation_sheet")
            val insertedLink = hasTestTag("chat_composer_field") and SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString(receipt.url))
            compose.waitUntil("uploaded URL inserted in the draft", 10_000) {
                compose.onAllNodes(insertedLink, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
            milestones.record("compressed_video_uploaded_after_approval", "size=${receipt.sizeBytes} cap=$limit")
        } finally {
            runBlocking {
                prefs.recentUploads
                    .first()
                    .filter { it.url !in existingUrls }
                    .forEach { prefs.removeUpload(it.url) }
                prefs.setConfig(originalConfig)
            }
            fixture.delete()
        }
        ChatRobot(compose).replace("chat_composer_field", "")
    }

    private fun exerciseOrderedSharedFiles(
        bootstrap: E2eBootstrap,
        bufferId: Long,
    ) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = AttachmentPrefsImpl(context)
        val original = runBlocking { prefs.config.first() }
        val previews = ContentPreviewPrefsImpl(context)
        val originalPreviews = runBlocking { previews.config.first() }
        val drafts = bootstrap.seams.composerDrafts()
        val directory = File(context.cacheDir, "camera").apply { mkdirs() }
        val fixtures = List(4) { index -> File.createTempFile("required-share-$index-", ".png", directory) }
        val chat = ChatRobot(compose)
        val field = compose.onNodeWithTag("chat_composer_field", useUnmergedTree = true)

        fun uploadBatch(
            batch: List<File>,
            draft: String,
        ): List<String> {
            val shared =
                batch.map { file ->
                    PendingShare.File(FileProvider.getUriForFile(context, "${context.packageName}.camera", file), "image/png")
                }
            requireNotNull(scenario.scenario).onActivity { it.onBackPressedDispatcher.onBackPressed() }
            val chats = ChatListRobot(compose)
            chats.awaitTag("chatlist_row_$bufferId")
            chat.awaitTagGone("chat_composer_field")
            runBlocking { drafts.saveDraft(bufferId, draft, null) }
            val pendingShares = bootstrap.seams.pendingShares()
            assertTrue("The previous upload no longer owns the batch review", pendingShares.assignAttachment(bufferId, PendingShare.Files(shared)))
            chats.open(bufferId)
            chat.awaitTag("attachment-batch-review")
            for ((index, fixture) in batch.withIndex()) {
                val row = "attachment-batch-row-$index"
                val label = context.getString(R.string.upload_batch_item, index + 1, fixture.name)
                val item = hasText(label) and hasAnyAncestor(hasTestTag(row))
                compose.waitUntil("shared file $index is reviewed in order", 10_000) {
                    compose.onAllNodes(item, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
                }
                compose.onNode(item, useUnmergedTree = true).performScrollTo().assertIsDisplayed()
            }
            val names = batch.map(File::getName)
            assertTrue(runBlocking { prefs.recentUploads.first() }.none { it.displayName in names })
            chat.click("attachment-batch-upload")
            val records =
                awaitWhileComposing("both shared files uploaded through the isolated file host", 30_000) {
                    prefs.recentUploads.first { rows -> names.all { name -> rows.any { it.displayName == name } } }
                }
            return names.map { name -> records.single { it.displayName == name }.url }
        }

        try {
            runBlocking {
                prefs.setConfig(original.forBackend(AttachmentBackend.SOJU_FILEHOST).copy(stripHostedImageMetadata = false))
                previews.setAutoLoadOnMetered(false)
                previews.setAutoLoadOnUnmetered(false)
                previews.setShowImages(true)
            }
            fixtures.zip(listOf(Color.RED, Color.BLUE, Color.GREEN, Color.YELLOW)).forEach { (file, color) ->
                val bitmap = Bitmap.createBitmap(12, 12, Bitmap.Config.ARGB_8888)
                try {
                    bitmap.eraseColor(color)
                    file.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                } finally {
                    bitmap.recycle()
                }
            }
            val token = "album${bootstrap.args.runId.filter(Char::isLetterOrDigit).takeLast(16)}"
            val caption = "$token Shared photos"
            val photos = uploadBatch(fixtures.take(2), caption)
            exercisePhotoAlbum(bootstrap, bufferId, token, caption, photos)

            val separate = fixtures.drop(2)
            val draft = "Draft kept before shared links"
            val links = uploadBatch(separate, draft)
            val separateDraft = AnnotatedString((listOf(draft) + links).joinToString("\n"))
            chat.click("attachment-batch-add-links")
            chat.awaitTagGone("attachment-batch-review")
            field.assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, separateDraft))
            milestones.record("ordered_shared_files_inserted", "buffer=$bufferId count=${links.size}")
            exerciseUploadLibrary(chat, prefs, separate.map(File::getName), links)
            field.assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, separateDraft))
        } finally {
            runBlocking {
                val names = fixtures.map(File::getName)
                prefs.recentUploads
                    .first()
                    .filter { it.displayName in names }
                    .forEach { prefs.removeUpload(it.url) }
                prefs.setConfig(original)
                previews.setShowImages(originalPreviews.showImages)
                previews.setAutoLoadOnMetered(originalPreviews.autoLoadOnMetered)
                previews.setAutoLoadOnUnmetered(originalPreviews.autoLoadOnUnmetered)
                drafts.saveDraft(bufferId, "", null)
            }
            fixtures.forEach { it.delete() }
        }
    }

    private fun exercisePhotoAlbum(
        bootstrap: E2eBootstrap,
        bufferId: Long,
        token: String,
        caption: String,
        photos: List<String>,
    ) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val chat = ChatRobot(compose)
        val timeline = TimelineRobot(compose)
        val search = bootstrap.seams.search()
        val addAlbum = "attachment-batch-add-album"
        val overviewPhoto = "photo-album-overview-photo-0"
        val position = "photo-album-viewer-position"
        val body = (listOf(caption) + photos).joinToString(" ")

        fun albumRows(): Set<Long> =
            runBlocking {
                val captionHits = search.search(token, bufferId).first().hits
                val photoHits = search.search(photos.first().substringBefore(':'), bufferId).first().hits
                (captionHits + photoHits.filter { hit -> photos.any { it in hit.message.text } })
                    .mapTo(mutableSetOf()) { it.message.id }
            }

        chat.awaitTag(addAlbum)
        val persisted = runBlocking { bootstrap.seams.composerDrafts().loadDraft(bufferId) }
        assertEquals(caption, persisted?.text)
        assertTrue("Uploading photos must not send anything", albumRows().isEmpty())

        chat.click(addAlbum)
        chat.awaitTagGone("attachment-batch-review")
        chat.assertComposerText(body)
        assertTrue("Adding an album must not send anything", albumRows().isEmpty())

        chat.click("chat_composer_send")
        val album =
            awaitWhileComposing("one album persists as the original caption and ordered URLs", 20_000) {
                MessageLifecycleProbe(search, milestones).awaitCanonical(body, bufferId, query = token)
            }
        timeline.assertMessageVisible(album.tag(), timeoutMs = 30_000)
        val inRow = hasAnyAncestor(hasTestTag(album.tag()))
        val albumCard = hasTestTag("photo-album") and inRow
        compose.waitUntil("the persisted album renders in chat", 30_000) {
            runCatching { compose.onNode(albumCard, useUnmergedTree = true).assertIsDisplayed() }.isSuccess
        }
        compose
            .onNode(hasTestTag("photo-album-overview") and inRow, useUnmergedTree = true)
            .assertIsDisplayed()
            .performClick()
        chat.assertDisplayed(overviewPhoto)
        chat.click(overviewPhoto)
        chat.assertDisplayed("photo-album-viewer")

        fun awaitPosition(index: Int) {
            val label = context.getString(R.string.photo_album_viewer_position, index, photos.size)
            val counter = hasTestTag(position) and hasText(label)
            compose.waitUntil("album viewer shows photo $index", 10_000) {
                runCatching { compose.onNode(counter, useUnmergedTree = true).assertIsDisplayed() }.isSuccess
            }
        }

        awaitPosition(1)
        chat.click("photo-album-viewer-next")
        awaitPosition(2)
        val activity = requireNotNull(scenario.scenario)
        activity.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        chat.assertDisplayed(overviewPhoto)
        activity.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        chat.awaitTagGone(overviewPhoto)
        timeline.assertMessageVisible(album.tag())
        chat.assertComposerText("")
        assertEquals("A single send must persist only one album message", setOf(album.id), albumRows())
        milestones.record("shared_photo_album_opened_and_paged", "buffer=$bufferId count=${photos.size}")
    }

    private fun exerciseUploadLibrary(
        chat: ChatRobot,
        prefs: AttachmentPrefsImpl,
        names: List<String>,
        links: List<String>,
    ) {
        val list = "attachment_source_list"
        val search = "attachment_upload_search"
        val favorites = "attachment_upload_favorites"
        val sheet = hasTestTag("attachment_source_sheet")
        val inSheet = sheet or hasAnyAncestor(sheet)
        if (!chat.isPresent("chat_composer_attachment")) chat.click("chat_composer_tools")
        chat.click("chat_composer_attachment")
        chat.awaitTag("attachment_source_sheet")
        val expand = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.Expand) and inSheet, useUnmergedTree = true)
        if (expand.fetchSemanticsNodes().isNotEmpty()) expand[0].performSemanticsAction(SemanticsActions.Expand)
        compose.onNodeWithTag("attachment_source_new").assertIsSelected()
        compose.onNodeWithTag(search).assertDoesNotExist()
        chat.click("attachment_upload_library")
        compose.onNodeWithTag("attachment_upload_library").assertIsSelected()
        chat.scrollContainerTo(list, search)
        chat.replace(search, links.last())
        chat.scrollContainerTo(list, hasText(names.last()))
        compose.onNodeWithText(names.last()).assertIsDisplayed()
        assertTrue("URL search dropped the other upload", !chat.tryScrollContainerToKey(list, links.first()))

        chat.scrollContainerTo(list, search)
        chat.replace(search, names.first().uppercase())
        chat.scrollContainerTo(list, "attachment_recent_favorite")
        compose.onNodeWithText(names.first()).assertIsDisplayed()
        chat.click("attachment_recent_favorite")
        awaitWhileComposing("favorite flag persisted for the uploaded receipt", 5_000) {
            prefs.recentUploads.first { rows -> rows.any { it.url == links.first() && it.favorite } }
        }

        chat.scrollContainerTo(list, favorites)
        chat.click(favorites)
        compose.onNodeWithTag(favorites).assertIsSelected()
        chat.scrollContainerTo(list, hasText(names.first()))
        compose.onNodeWithText(names.first()).assertIsDisplayed()
        chat.scrollContainerTo(list, search)
        chat.replace(search, links.last())
        chat.scrollContainerTo(list, "attachment_upload_empty")
        assertTrue("Favorites hid the unstarred URL match", !chat.tryScrollContainerToKey(list, links.last()))
        milestones.record("upload_library_favorite_found")
        val dismiss = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss) and inSheet, useUnmergedTree = true)
        dismiss[0].performSemanticsAction(SemanticsActions.Dismiss)
        chat.awaitTagGone("attachment_source_sheet")
    }

    @Test
    fun unreadHistoryEntersAtMarkerAndRemainsCanonical() {
        val (bootstrap, network) =
            launchBootstrapped(
                setOf("draft/chathistory", "draft/read-marker", "batch", "message-tags", "server-time"),
            )
        val connectionProbe = ConnectionProbe(bootstrap.seams.connections(), milestones)
        val bufferId =
            runBlocking {
                BufferProbe(bootstrap.seams.buffers(), milestones).awaitJoinedChannel(network.childId, bootstrap.args.channel)
            }
        val token = "unread${bootstrap.args.runId.filter(Char::isLetterOrDigit).takeLast(14)}"
        val lifecycle = MessageLifecycleProbe(bootstrap.seams.search(), milestones)
        val runProbe = MessageRunProbe(bootstrap.seams.search(), milestones)

        val marker =
            FixtureIrcClient.connect(bootstrap.args).use { fixture ->
                fixture.sendMessage(bootstrap.args.channel, "$token marker")
                fixture.flushThroughServer("${token}marker")
                runBlocking { lifecycle.awaitCanonicalFromAnySender("$token marker", bufferId) }
            }
        val markerAnchor = TimelineAnchor(marker.serverTime, marker.id, marker.timelineOrder)
        runBlocking {
            bootstrap.seams.connections().markRead(bufferId, markerAnchor)
            awaitMarkerAtLeast(bootstrap, bufferId, markerAnchor, requireRemote = true)
            bootstrap.seams.connections().disconnect(network.childId)
            connectionProbe.awaitDisconnected(network.childId)
            awaitWallClockAfter(markerAnchor.serverTime)
        }

        FixtureIrcClient.connect(bootstrap.args).use { fixture ->
            (1..260).forEach { ordinal ->
                fixture.sendMessage(bootstrap.args.channel, "$token row${ordinal.toString().padStart(3, '0')}")
                // Timestamp injectivity: the PONG barrier proves Ergo stamped this row at some T,
                // and the sleep keeps the next row from reaching the server before T + 2 ms, so
                // every fixture row lands on a distinct millisecond. Timestamp-only CHATHISTORY
                // paging (soju advertises MSGREFTYPES=timestamp; BEFORE is strictly-less-than)
                // silently skips same-millisecond peers at page boundaries, so an unpaced burst
                // (3+ rows per millisecond) makes deep paging lossy by construction — a fixture
                // artifact, not app behavior.
                fixture.flushThroughServer("${token}p$ordinal")
                Thread.sleep(2)
            }
            // Keep the seeding client joined until catch-up has fetched the newest page.
            // Otherwise its QUIT can occupy one of the 50 history slots before we reconnect.
            runBlocking {
                coroutineScope {
                    // Subscribe before reconnect: a late collector can miss the whole cycle
                    // because per-buffer status is a conflating StateFlow.
                    val historySettled =
                        async(start = CoroutineStart.UNDISPATCHED) {
                            HistorySyncProbe(bootstrap.seams.history(), milestones).awaitCycle(bufferId)
                        }
                    bootstrap.seams.connections().connect(network.childId)
                    connectionProbe.awaitReady(
                        network.childId,
                        setOf("draft/chathistory", "draft/read-marker", "batch", "message-tags", "server-time"),
                    )
                    historySettled.await()
                }
            }
        }
        // Automatic CHATHISTORY fetches one 50-event newest page of fixture messages.
        val catchUpCount = 50
        val recentWindow =
            runBlocking {
                runProbe.awaitStableRecentRows(
                    token = token,
                    bufferId = bufferId,
                    minimumCount = catchUpCount,
                    maximumCount = catchUpCount,
                    expectedNewestOrdinal = 260,
                    requiredText = "$token row260",
                    excludedText = "$token row001",
                )
            }
        val newest = recentWindow.single { it.text == "$token row260" }
        val orderedRecent = recentWindow.sortedBy { it.anchor() }
        val oldestLoaded = orderedRecent.first()
        val secondLoaded = orderedRecent[1]
        assertTrue(recentWindow.none { it.text == "$token row001" })
        assertMarkerAtLeast(bootstrap, bufferId, marker)
        val roomBeforeEntry =
            runBlocking {
                bootstrap.seams
                    .buffers()
                    .observeBuffer(bufferId)
                    .first { it != null }
            }
        assertEquals(markerAnchor.serverTime, roomBeforeEntry?.localReadAnchorTime)
        assertEquals(Long.MAX_VALUE, roomBeforeEntry?.localReadAnchorEventId)
        val listBeforeEntry =
            runBlocking {
                withTimeout(10_000) {
                    bootstrap.seams.buffers().observeChatList().first { rows ->
                        rows.singleOrNull { it.bufferId == bufferId }?.let { row ->
                            row.unreadCount == catchUpCount && row.unreadCountIncomplete
                        } == true
                    }
                }
            }
        val boundedRow = listBeforeEntry.single { it.bufferId == bufferId }
        assertEquals(catchUpCount, boundedRow.unreadCount)
        assertTrue(boundedRow.unreadCountIncomplete)

        ChatListRobot(compose).open(bufferId)
        val timeline = TimelineRobot(compose)
        timeline.assertUnreadEntry(
            oldestLoaded.tag(),
            secondLoaded.tag(),
            firstKey = oldestLoaded.id,
            diagnostics =
                TimelineDiagnostics(
                    compose = compose,
                    targetContext = InstrumentationRegistry.getInstrumentation().targetContext,
                    artifactPrefix = artifacts.artifactPrefix(),
                    milestones = milestones,
                    bufferId = bufferId,
                    probedEventId = oldestLoaded.id,
                    probedMsgid = oldestLoaded.msgid,
                ),
            expectedLabel = "$catchUpCount+ new messages",
            gapBacked = true,
        )
        compose.waitForIdle()
        assertMarkerAtLeast(bootstrap, bufferId, marker)
        // Opening the timeline is what loads across the seam, and it is the ordinary rule rather
        // than a reconnect special case: normal entry parks the first unread row at the top of the
        // viewport, that row is the one on the NEWER side of the catch-up gap, so the seam is inside
        // the same prefetch reach that makes scrolling to the END of the list append. One approach
        // fetches one quantum — HistoryGapFillCoordinator.PAGE_BUDGET (3) at the 50-row page size —
        // and then the seam has receded 150 rows, far outside SEAM_PREFETCH_DISTANCE (25), so a
        // viewport that does not move fetches nothing more. The wire is timestamp-only (soju
        // advertises MSGREFTYPES=timestamp): the catch-up gap must stay RECOVERABLE across
        // msgid-less saturated pages for the fill to run past its FIRST page at all — the regression
        // this pins.
        //
        // This step is also the negative control for the seam-prefetch signal itself. Loading has
        // exactly one demand source now, so a signal that never reports the seam — a viewport range
        // that is never derived, a debounce that never settles, a set never handed to the ViewModel
        // — leaves the window at 50 and fails here loudly rather than degrading quietly.
        //
        // An EXACT count, because the outcome is deterministic: 50 + 3 * 50 = 200. It used to be a
        // range only because two demand sources were both aiming at this interval — the seam's own
        // load and Paging's Recent APPEND — and which of them claimed a boundary first decided how
        // many of the three pages landed anything. That contention is gone structurally: Recent
        // APPEND is clamped strictly below every open gap and can no longer name an interval a gap
        // owns, and the loader no longer coalesces a gap-directed fetch with the bottom-of-timeline
        // ladder, so neither can be handed the other's page. Seam loads are serialized on one
        // collector as well, so no second seam can be loading beside this one. What pins the count
        // to ONE approach is the rule's own bound: a gap already fetched at this viewport depth is
        // refused until the reader scrolls further into history, and nothing here scrolls. A range
        // would now hide exactly the defect it was papering over.
        //
        // Search caps at 200, so verify the room's unread count as well: otherwise an extra page
        // could land and the search window would still look identical.
        //
        // Paging's own APPEND still auto-fires with no scroll — the initial source load of an
        // under-initialLoadSize store returns nextKey == null, which is unconditional Paging3
        // behavior — but it aims BELOW the oldest retained row, where this fixture has no token
        // rows, so it cannot move this count either way.
        //
        // Hosted through [awaitWhileComposing] rather than `runBlocking`, and that is not a style
        // choice: everything this step waits for is produced by composition-scoped effects, which
        // the compose rule can only run while the instrumentation thread is inside a Compose wait.
        val postOpenCount = 200
        val postOpenWindow =
            awaitWhileComposing(
                "settled post-open history window for buffer=$bufferId",
                probeTimeoutMs = HISTORY_WINDOW_SETTLE_TIMEOUT_MS,
            ) {
                val rows =
                    runProbe.awaitStableRecentRows(
                        token = token,
                        bufferId = bufferId,
                        minimumCount = postOpenCount,
                        maximumCount = postOpenCount,
                        expectedNewestOrdinal = 260,
                        // row061 is the oldest row the budgeted fill reaches, so a partially loaded
                        // window cannot settle early.
                        requiredText = "$token row061",
                        excludedText = "$token row001",
                        // The three pages are one uninterrupted cascade now, but a slow hosted emulator can
                        // still quiesce between them. A longer quiet window keeps the settle off a
                        // pre-terminal snapshot that would hand the reopen divider stale oldest-row anchors.
                        // Wall-clock, on the probe's own dispatcher, not the rule's test clock.
                        stableMs = 4_000,
                        // Pinned rather than defaulted so the probe and the Compose pump hosting it are
                        // provably the same budget; see awaitWhileComposing.
                        timeoutMs = HISTORY_WINDOW_SETTLE_TIMEOUT_MS,
                    )
                val room =
                    bootstrap.seams
                        .buffers()
                        .observeChatList()
                        .first()
                        .single { row -> row.bufferId == bufferId }
                assertEquals("Opening the room must fetch exactly one history gap quantum", postOpenCount, room.unreadCount)
                rows
            }
        // The reopen entry re-resolves against the grown island: its two oldest rows become the
        // next divider anchor.
        val orderedPostOpen = postOpenWindow.sortedBy { it.anchor() }
        val reopenOldest = orderedPostOpen.first()
        val reopenSecond = orderedPostOpen[1]

        // Reopening anchors on the grown unread window, not the backlog. The exact divider label
        // was already checked on cold entry.
        scenario.scenario?.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        ChatListRobot(compose).apply {
            awaitTag("chatlist_row_$bufferId")
            open(bufferId)
        }
        timeline.assertUnreadEntry(
            reopenOldest.tag(),
            reopenSecond.tag(),
            firstKey = reopenOldest.id,
            diagnostics =
                TimelineDiagnostics(
                    compose = compose,
                    targetContext = InstrumentationRegistry.getInstrumentation().targetContext,
                    artifactPrefix = artifacts.artifactPrefix(),
                    milestones = milestones,
                    bufferId = bufferId,
                    probedEventId = reopenOldest.id,
                    probedMsgid = reopenOldest.msgid,
                ),
            gapBacked = true,
        )
        assertMarkerAtLeast(bootstrap, bufferId, marker)
        // No search pin after the reopen: its entry lands ON the window's oldest unread row (the
        // APPEND boundary), so the boundary hint appends one more bounded page, which can saturate
        // the chat-only search surface (newest-200 cap) and become indistinguishable from deeper
        // windows there. The backfill mechanics are already pinned by the exact settle above;
        // deeper paging is verified by row001 becoming reachable plus the terminal canonicality and
        // newest-200 cap assertions below.
        //
        // Reaching row001 is now a two-step journey, and the order is the contract. The oldest
        // fixture rows are on the far side of the seam, and PAGING CANNOT FETCH THEM: Paging's
        // APPEND pages below the bottom of the timeline, never through an interior gap. What closes
        // the gap is the reader SCROLLING TOWARD IT — the reopen's entry parks on its newer row, and
        // the sweeps below approach it again — so the pair is one assertion: if scrolling toward a
        // seam no longer loads across it, the first call runs out of approaches and, failing that,
        // `scrollOlderUntil` exhausts its 48 deliberate steps. Both fail loudly.
        //
        // No tap is issued, and that is the point rather than an omission: a seam behaves like the
        // end of the list, so the divider offers a tap only when a fetch actually FAILED. A journey
        // that tapped it would be exercising the error path and calling it the ordinary one. The
        // divider's rendering, placement, states and the coordinator's quantum are covered
        // deterministically by TimelineSeamPresentationTest, ReconnectGapPresentationTest and
        // HistoryGapFillCoordinatorTest; the loading rule itself by ChatModelsTest.
        //
        // Note the ordering constraint too: this is the first step allowed to walk the timeline
        // looking for the divider, because a `performScrollToNode` miss resets to index 0 — the
        // newest row — and the viewport mark-read effect reads that as reaching the bottom. Every
        // assertion above depends on the room still having unread rows.
        timeline.awaitGapFilledByScrolling()
        timeline.scrollOlderUntil("$token row001")
        val (firstUnread, secondUnread) =
            runBlocking {
                lifecycle.awaitCanonicalFromAnySender("$token row001", bufferId) to
                    lifecycle.awaitCanonicalFromAnySender("$token row002", bufferId)
            }
        assertTrue(markerAnchor < firstUnread.anchor())
        assertTrue(firstUnread.anchor() < secondUnread.anchor())
        assertTrue(secondUnread.anchor() < newest.anchor())
        timeline.assertMessageVisible(firstUnread.tag())
        timeline.assertNotAtConversationBottom()
        val header = compose.onNodeWithTag("chat_top_app_bar", useUnmergedTree = true)
        val title = compose.onNodeWithTag("chat_title")
        val more = compose.onNodeWithTag("chat_overflow")
        val compactHeader = header.getUnclippedBoundsInRoot()
        val compactTitle = title.assertHasNoClickAction().getUnclippedBoundsInRoot()
        // Compare the informational strip with the real bar, leaving status-bar insets device-owned.
        assertEquals("Older history must keep the compact title bar", 48f, (compactTitle.bottom - compactTitle.top).value, 1f)
        assertEquals("Older history retained expanded title padding", compactTitle.bottom.value, compactHeader.bottom.value, 1f)
        val compactMore =
            more
                .assertIsDisplayed()
                .assertTouchHeightIsEqualTo(48.dp)
                .assertTouchWidthIsEqualTo(48.dp)
                .getUnclippedBoundsInRoot()
        assertTrue(
            "More must sit inside the history header, beside its title",
            compactMore.left >= compactTitle.right && compactMore.top >= compactHeader.top &&
                compactMore.right <= compactHeader.right && compactMore.bottom <= compactHeader.bottom,
        )

        timeline.scrollToBottom()
        val expandedHeader = header.getUnclippedBoundsInRoot()
        val heightChange = (expandedHeader.bottom - expandedHeader.top) - (compactHeader.bottom - compactHeader.top)
        assertEquals("Returning to actual latest must restore the bar", 16f, heightChange.value, 1f)
        val expandedMore = more.assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(
            "More must remain inside the expanded header",
            expandedMore.left >= expandedHeader.left && expandedMore.top >= expandedHeader.top &&
                expandedMore.right <= expandedHeader.right && expandedMore.bottom <= expandedHeader.bottom,
        )
        // The write this waits for is issued by the viewport mark-read effect off the rendered
        // newest anchor — both composition-scoped — so the thread that would block here is the same
        // one that has to keep frames coming. Budget matches the helper's own withTimeout.
        awaitWhileComposing(
            "room marker advanced to the newest row for buffer=$bufferId",
            probeTimeoutMs = 20_000,
        ) {
            awaitMarkerAtLeast(bootstrap, bufferId, newest.anchor())
        }
        scenario.scenario?.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        ChatListRobot(compose).apply {
            awaitTag("chatlist_row_$bufferId")
            open(bufferId)
        }
        timeline.assertNoUnreadDivider()
        timeline.assertMessage("$token row260")

        scenario.scenario?.onActivity { activity ->
            InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(
                activity,
                Intent(activity, MainActivity::class.java)
                    .setAction(MotdNotifications.ACTION_OPEN_BUFFER)
                    .putExtra(MotdNotifications.EXTRA_BUFFER_ID, bufferId)
                    .putExtra(MotdNotifications.EXTRA_JUMP_MSGID, firstUnread.msgid)
                    .putExtra(MotdNotifications.EXTRA_JUMP_TIME, firstUnread.serverTime)
                    .putExtra(MotdNotifications.EXTRA_EVENT_ID, firstUnread.id),
            )
        }
        // Entry is veiled until positioning settles, and ui-test cannot see alpha, so wait the veil
        // out first: otherwise the row assertion below is satisfied by a pane the user cannot see.
        timeline.awaitEntryVeilLifted(timeoutMs = 45_000)
        // The notification deep jump is a cold cross-activity entry: a new route, a fresh Pager
        // generation, a placeholder request at a GLOBAL index ~260 rows deep in the one unbounded
        // timeline, its materialization, and the entry scroll must all complete before the row is
        // displayed. Budget it like the suite's other navigation/network-scale waits (20-45s) rather
        // than the generic 10s component wait, which is a slow-hosted-emulator flake edge here.
        //
        // Headroom, not a fix: the app's own materialization cap is TARGET_MATERIALIZATION_TIMEOUT_MS
        // (30s), so a 30s test budget ties with the production deadline and loses by construction
        // whenever the deep jump legitimately needs its full cap. 45s leaves the app room to finish
        // and still fails loudly if it never does.
        timeline.assertMessageVisible(firstUnread.tag(), timeoutMs = 45_000)
        // The deep jump no longer builds a narrow window around its target; it parks the viewport a
        // few hundred indices into the ONE unbounded list. This asserts the app still knows that is
        // not the bottom of the conversation — the FAB is the only externally observable statement
        // of `isAtEffectiveBottom`, which is the same predicate the viewport mark-read effect gates
        // on, i.e. the gate that decides whether a room-wide MARKREAD reaches every other client.
        //
        // Scope, stated honestly because it was measured: this room holds ~265 rows and `maxSize` is
        // 500, so Paging can retain the WHOLE room and the rows below this viewport are materialized.
        // The assertion therefore pins "a deep-jump viewport is not the bottom" and NOT the
        // placeholder rule that makes that true in a room too large to retain — a deliberately
        // reverted predicate still passes here. That rule is pinned where it can actually fail, on a
        // 400-row store with real placeholders: see `BoundedIslandMarkReadTest` and `ChatModelsTest`,
        // which both do fail against the reverted predicate.
        timeline.assertNotAtConversationBottom()
        scenario.scenario?.onActivity { it.recreate() }
        // Activity recreation replays the same deep entry from scratch on the same cold budget,
        // veil included.
        timeline.awaitEntryVeilLifted(timeoutMs = 45_000)
        timeline.assertMessageVisible(firstUnread.tag(), timeoutMs = 45_000)
        // Directional paging restores older rows; search then exposes its exact newest-200 cap. The
        // restore is driven by the recreated deep-jump viewport, so it too needs the test thread
        // pumping frames rather than blocking on the result.
        awaitWhileComposing(
            "newest-200 search cap for buffer=$bufferId",
            probeTimeoutMs = HISTORY_WINDOW_SETTLE_TIMEOUT_MS,
        ) {
            runProbe.awaitRows(
                token = token,
                bufferId = bufferId,
                count = 200,
                expectedExtras = emptySet(),
                expectedNewestOrdinal = 260,
                timeoutMs = HISTORY_WINDOW_SETTLE_TIMEOUT_MS,
            )
        }
        milestones.record("notification_restore_stable", "buffer=$bufferId event=${firstUnread.id}")
    }

    private fun exerciseKeywordActivity(
        bootstrap: E2eBootstrap,
        network: BootstrappedNetwork,
        bufferId: Long,
    ) {
        val preferences = DataStoreSettingsRepository(InstrumentationRegistry.getInstrumentation().targetContext)
        val original = runBlocking { preferences.settings.first() }
        val settings = SettingsRobot(compose)
        val timeline = TimelineRobot(compose)
        val chats = ChatListRobot(compose)
        val word = "activity${bootstrap.args.runId.filter(Char::isLetterOrDigit).takeLast(12)}"
        try {
            runBlocking {
                preferences.setMentionsEnabled(true)
                preferences.setMentionsPlacement(MentionsPlacement.DRAWER)
            }
            settings.open()
            settings.chat()
            settings.scrollToAndClick("chat_settings_conversation")
            settings.scrollToAndClick("keyword_highlight_settings")
            settings.click("keyword_highlight_add")
            settings.replace("keyword_highlight_phrase", word)
            settings.click("keyword_highlight_save")
            settings.awaitTagGone("keyword_highlight_phrase")
            runBlocking { withTimeout(10_000) { preferences.settings.first { it.keywordHighlightRules.any { rule -> rule.phrase == word } } } }
            settings.click("settings_back")
            settings.click("settings_back")
            settings.returnToRoot()
            settings.click("settings_back")
            chats.awaitTag("chatlist_row_$bufferId")

            val ready = requireNotNull(bootstrap.seams.connections().clientFor(network.childId)).state.value as IrcClientState.Ready
            val keywordText = "$word report arrived"
            val mentionText = "${ready.nick}: direct mention"
            val tailText = "activity viewport tail ${bootstrap.args.runId}"
            val reactionTargetText = "$word own reaction target"
            val galleryUrl = "https://example.invalid/gallery"
            val sharedItems = "$galleryUrl.png $galleryUrl.pdf $galleryUrl"
            val probe = MessageLifecycleProbe(bootstrap.seams.search(), milestones)
            chats.open(bufferId)
            timeline.awaitTag("chat_timeline")
            timeline.awaitEntryVeilLifted()
            ChatRobot(compose).send(reactionTargetText)
            val reactionTarget = runBlocking { probe.awaitCanonical(reactionTargetText, bufferId) }
            FixtureIrcClient.connect(bootstrap.args).use { peer ->
                peer.sendMessage(bootstrap.args.channel, keywordText)
                peer.sendMessage(bootstrap.args.channel, mentionText)
                peer.sendMessage(bootstrap.args.channel, sharedItems)
                repeat(36) { index -> peer.sendMessage(bootstrap.args.channel, "Filler line $index for the normal chat viewport") }
                peer.sendMessage(bootstrap.args.channel, tailText)
                peer.flushThroughServer(word)
            }
            val keyword = runBlocking { probe.awaitCanonicalFromAnySender(keywordText, bufferId) }
            val mention = runBlocking { probe.awaitCanonicalFromAnySender(mentionText, bufferId) }
            val shared = runBlocking { probe.awaitCanonicalFromAnySender(sharedItems, bufferId) }
            val tail = runBlocking { probe.awaitCanonicalFromAnySender(tailText, bufferId) }
            if (timeline.isPresent("chat_scroll_to_bottom_fab")) timeline.scrollToBottom()
            timeline.assertMessageVisible(tail.tag())
            compose.onNodeWithTag(keyword.tag(), useUnmergedTree = true).assertIsNotDisplayed()
            compose.onNodeWithTag(reactionTarget.tag(), useUnmergedTree = true).assertIsNotDisplayed()
            awaitWhileComposing("baseline chat read through tail for buffer=$bufferId", probeTimeoutMs = 20_000) {
                awaitMarkerAtLeast(bootstrap, bufferId, tail.anchor())
            }
            exerciseStructuredSearch(bootstrap, network, keyword, word)
            exerciseConversationGallery(shared, tail)
            exerciseCallInvite(bootstrap, bufferId, probe)
            requireNotNull(scenario.scenario).onActivity { it.onBackPressedDispatcher.onBackPressed() }
            chats.awaitTag("chatlist_row_$bufferId")
            val keywordRow = "activity_row_${keyword.id}"
            val mentionRow = "activity_row_${mention.id}"
            chats.click("chatlist_selection_close")
            chats.click("drawer_open_activity")
            chats.click("activity_filter_all")
            chats.awaitTag(keywordRow)
            chats.awaitTag(mentionRow)
            chats.click("activity_filter_mentions")
            chats.awaitTag(mentionRow)
            chats.awaitTagGone(keywordRow)
            chats.click("activity_filter_keywords")
            chats.awaitTag(keywordRow)
            chats.awaitTagGone(mentionRow)
            compose.onNodeWithText(keywordText).assertIsDisplayed().performClick()
            timeline.awaitTag("chat_timeline")
            timeline.awaitEntryVeilLifted()
            timeline.assertMessageVisible(keyword.tag())
            if (timeline.isPresent("chat_scroll_to_bottom_fab")) timeline.scrollToBottom()
            timeline.assertMessageVisible(tail.tag())
            compose.onNodeWithTag(reactionTarget.tag(), useUnmergedTree = true).assertIsNotDisplayed()
            requireNotNull(scenario.scenario).onActivity { it.onBackPressedDispatcher.onBackPressed() }
            chats.awaitTag("activity_filter_keywords")
            compose.onNodeWithTag("activity_filter_keywords").assertIsSelected()
            exerciseReactionActivity(bootstrap, reactionTarget, mentionRow, keywordRow)
            requireNotNull(scenario.scenario).onActivity { it.onBackPressedDispatcher.onBackPressed() }
            chats.awaitTag("chatlist_row_$bufferId")
            runBlocking { preferences.setMentionsPlacement(MentionsPlacement.CHAT_LIST) }
            chats.click("chatlist_pinned_activity")
            chats.awaitTag("activity_filter_reactions")
            compose.onNodeWithTag("activity_filter_reactions").assertIsSelected()
            chats.click("activity_filter_menu")
            chats.awaitTag("activity_hide_bot_senders")
            compose.onNodeWithTag("activity_hide_bot_senders").assertIsOff().performClick()
            chats.awaitTagGone("activity_hide_bot_senders")
            compose.waitUntil(10_000) {
                runCatching { compose.onNodeWithTag("activity_filter_menu").assertIsSelected() }.isSuccess
            }
            chats.click("activity_filter_menu")
            chats.awaitTag("activity_hide_bot_senders")
            compose.onNodeWithTag("activity_hide_bot_senders").assertIsOn().performClick()
            chats.awaitTagGone("activity_hide_bot_senders")
            chats.click("activity_filter_all")
            chats.awaitTag(keywordRow)
            requireNotNull(scenario.scenario).onActivity { it.onBackPressedDispatcher.onBackPressed() }
            chats.awaitTag("chatlist_row_$bufferId")
            milestones.record("activity_keyword_origin_visible", "buffer=$bufferId event=${keyword.id}")
        } finally {
            runBlocking {
                preferences.setKeywordHighlightRules(original.keywordHighlightRules)
                preferences.setMentionsPlacement(original.mentionsPlacement)
                preferences.setMentionsEnabled(original.mentionsEnabled)
            }
        }
    }

    private fun exerciseReactionActivity(
        bootstrap: E2eBootstrap,
        target: MessageEntity,
        mentionRow: String,
        keywordRow: String,
    ) {
        val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources
        val chats = ChatListRobot(compose)
        val timeline = TimelineRobot(compose)
        val msgid = requireNotNull(target.msgid)
        FixtureIrcClient.connect(bootstrap.args, messageTags = true).use { peer ->
            val room = bootstrap.args.channel
            val emoji = "👍"
            val summary = resources.getString(R.string.activity_reaction_summary, peer.nick, emoji)
            val otherEmoji = "🎉"
            val retained = resources.getString(R.string.activity_reaction_summary, peer.nick, otherEmoji)

            fun awaitReaction() {
                compose.waitUntil("Live peer reaction to an own message is visible", 20_000) {
                    runCatching {
                        compose.onNodeWithText(summary).assertIsDisplayed()
                        compose.onNodeWithText(retained).assertIsDisplayed()
                    }.isSuccess
                }
            }

            peer.sendReaction(room, msgid, emoji)
            peer.sendReaction(room, msgid, otherEmoji)
            peer.flushThroughServer("activity-reaction-add")
            chats.click("activity_filter_all")
            awaitReaction()
            chats.click("activity_filter_mentions")
            chats.awaitTag(mentionRow)
            compose.onAllNodes(hasText(summary) or hasText(retained)).assertCountEquals(0)
            chats.click("activity_filter_keywords")
            chats.awaitTag(keywordRow)
            compose.onAllNodes(hasText(summary) or hasText(retained)).assertCountEquals(0)
            compose
                .onNodeWithTag("activity_filter_reactions", useUnmergedTree = true)
                .performScrollTo()
                .performClick()
            awaitReaction()
            compose.onNode(hasText(summary) and hasText(target.text)).assertIsDisplayed().performClick()
            timeline.awaitTag("chat_timeline")
            timeline.awaitEntryVeilLifted()
            timeline.assertMessageVisible(target.tag())
            requireNotNull(scenario.scenario).onActivity { it.onBackPressedDispatcher.onBackPressed() }
            awaitReaction()
            peer.sendReaction(room, msgid, emoji, remove = true)
            peer.flushThroughServer("activity-reaction-remove")
            compose.waitUntil("Removing the peer reaction clears the Activity row", 20_000) {
                compose.onAllNodes(hasText(summary)).fetchSemanticsNodes().isEmpty() &&
                    runCatching { compose.onNodeWithText(retained).assertIsDisplayed() }.isSuccess
            }
            milestones.record("activity_reaction_origin_visible", "buffer=${target.bufferId} event=${target.id}")
        }
    }

    private fun exerciseStructuredSearch(
        bootstrap: E2eBootstrap,
        network: BootstrappedNetwork,
        message: MessageEntity,
        term: String,
    ) {
        val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources
        val networks = bootstrap.seams.networks()
        val networkName = "Hosted IRC search"
        val otherText = "$term from a different fixture sender"
        FixtureIrcClient.connect(bootstrap.args).use { peer ->
            peer.sendMessage(bootstrap.args.channel, otherText)
            peer.flushThroughServer("structured-search-peer")
        }
        val other =
            runBlocking {
                MessageLifecycleProbe(bootstrap.seams.search(), milestones).awaitCanonicalFromAnySender(otherText, message.bufferId)
            }
        assertTrue(message.sender != other.sender)
        val originalName =
            runBlocking {
                val record = requireNotNull(networks.networkById(network.childId))
                networks.updateNetwork(record.copy(name = networkName))
                record.name
            }
        try {
            val search = ChatRobot(compose)
            val timeline = TimelineRobot(compose)
            val result = "search_result_${message.msgid ?: message.id}"
            compose.onNode(hasContentDescription(resources.getString(R.string.chat_search))).assertIsDisplayed().performClick()
            search.awaitTag("search_field")
            search.replace("search_field", "$term in:#elsewhere-$term")
            compose.waitUntil("A conflicting room has no local matches", 10_000) {
                runCatching {
                    compose.onNodeWithText(resources.getString(R.string.search_empty_title)).assertIsDisplayed()
                }.isSuccess
            }
            search.awaitTagGone(result)
            val query = "$term in:${bootstrap.args.channel} on:\"$networkName\" from:${message.sender} from:${other.sender}"
            search.replace("search_field", query)
            search.awaitTag("search_result_${other.msgid ?: other.id}")
            search.awaitTag(result)
            search.click(result)
            timeline.awaitTag("chat_timeline")
            timeline.awaitEntryVeilLifted()
            timeline.assertMessageVisible(message.tag())
            requireNotNull(scenario.scenario).onActivity { it.onBackPressedDispatcher.onBackPressed() }
            search.awaitTag("search_field")
            compose.onNode(hasContentDescription(resources.getString(R.string.onboarding_back))).assertIsDisplayed().performClick()
            timeline.awaitTag("chat_timeline")
            milestones.record("structured_search_origin_visible", "buffer=${message.bufferId} event=${message.id}")
        } finally {
            runBlocking {
                val record = requireNotNull(networks.networkById(network.childId))
                networks.updateNetwork(record.copy(name = originalName))
            }
        }
    }

    private fun exerciseCallInvite(
        bootstrap: E2eBootstrap,
        bufferId: Long,
        probe: MessageLifecycleProbe,
    ) {
        val chat = ChatRobot(compose)
        val timeline = TimelineRobot(compose)
        val nonce =
            bootstrap.args.runId
                .filter(Char::isLetterOrDigit)
                .takeLast(16)
        val incomingMarker = "incomingcall$nonce"
        val outgoingMarker = "outgoingcall$nonce"
        val url = "https://meet.google.com/xyz-abcd-efg"
        val message = "Call link: $url $outgoingMarker"
        val chats = ChatListRobot(compose)
        val settings = SettingsRobot(compose)
        val prefs = CallPrefs(InstrumentationRegistry.getInstrumentation().targetContext)
        val incoming = "https://meet.google.com/abc-defg-hij $incomingMarker"
        FixtureIrcClient.connect(bootstrap.args).use { peer ->
            peer.sendMessage(bootstrap.args.channel, incoming)
            peer.flushThroughServer(incomingMarker)
        }
        val incomingRow = runBlocking { probe.awaitCanonicalFromAnySender(incoming, bufferId, query = incomingMarker) }
        if (timeline.isPresent("chat_scroll_to_bottom_fab")) timeline.scrollToBottom()
        timeline.assertMessageVisible(incomingRow.tag())
        compose.onNodeWithTag("call_link_card", useUnmergedTree = true).assertDoesNotExist()
        requireNotNull(scenario.scenario).onActivity { it.onBackPressedDispatcher.onBackPressed() }
        chats.awaitTag("chatlist_row_$bufferId")
        settings.open()
        settings.scrollToAndClick("settings_category_labs")
        settings.awaitTag("labs_voice_invites")
        val labsSwitch = compose.onNodeWithTag("labs_voice_invites", useUnmergedTree = true)
        labsSwitch.performScrollTo().assertIsOff().performClick()
        runBlocking { withTimeout(10_000) { prefs.enabled.first { it } } }
        labsSwitch.assertIsOn()
        settings.click("settings_back")
        settings.returnToRoot()
        settings.click("settings_back")
        chats.open(bufferId)
        timeline.awaitTag("chat_timeline")
        timeline.awaitEntryVeilLifted()
        if (timeline.isPresent("chat_scroll_to_bottom_fab")) timeline.scrollToBottom()
        timeline.awaitTag("call_link_card")
        chat.click("chat_overflow")
        chat.click("chat_call_invite")
        chat.replace("call_invite_url", url)
        chat.scrollContainerTo("call_invite_fields", "call_invite_note")
        chat.replace("call_invite_note", outgoingMarker)
        chat.click("call_invite_cancel")
        chat.awaitTagGone("call_invite_url")
        assertTrue(
            runBlocking {
                bootstrap.seams
                    .search()
                    .search(outgoingMarker, bufferId)
                    .first()
                    .hits
                    .isEmpty()
            },
        )
        if (timeline.isPresent("chat_scroll_to_bottom_fab")) timeline.scrollToBottom()
        FixtureIrcClient.connect(bootstrap.args).use { peer ->
            chat.click("chat_overflow")
            chat.click("chat_call_invite")
            chat.replace("call_invite_url", url)
            chat.scrollContainerTo("call_invite_fields", "call_invite_note")
            chat.replace("call_invite_note", outgoingMarker)
            chat.click("call_invite_send")
            chat.awaitTagGone("call_invite_url")
            peer.awaitMessage(bootstrap.args.channel, message)
        }
        val canonical = runBlocking { probe.awaitCanonical(message, bufferId, query = outgoingMarker) }
        timeline.assertMessageVisible(canonical.tag())
        timeline.awaitTag("call_link_card")
        milestones.record("channel_call_invite_card", "buffer=$bufferId event=${canonical.id}")
        runBlocking { prefs.setEnabled(false) }
        timeline.awaitTagGone("call_link_card")
    }

    private fun exerciseConversationGallery(
        message: MessageEntity,
        tail: MessageEntity,
    ) {
        val chat = ChatRobot(compose)
        val timeline = TimelineRobot(compose)
        val source = "chat_links_jump_${message.id}"
        val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources
        compose.onNode(hasContentDescription(resources.getString(R.string.chat_search))).assertIsDisplayed().performClick()
        chat.awaitTag("search_filter")
        chat.click("search_filter")
        chat.awaitTag("search_kind_files")
        chat.click("search_kind_files")
        chat.click("search_filter_apply")
        val result = "search_result_${message.msgid ?: message.id}"
        chat.awaitTag(result)
        compose.onNodeWithTag(result).assert(hasText("gallery.pdf")).assertIsDisplayed()
        chat.click(result)
        timeline.awaitTag("chat_timeline")
        timeline.awaitEntryVeilLifted()
        timeline.assertMessageVisible(message.tag())
        requireNotNull(scenario.scenario).onActivity { it.onBackPressedDispatcher.onBackPressed() }
        chat.awaitTag("search_field")
        compose.onNode(hasContentDescription(resources.getString(R.string.onboarding_back))).assertIsDisplayed().performClick()
        timeline.awaitTag("chat_timeline")
        timeline.awaitEntryVeilLifted()
        milestones.record("file_search_origin_visible", "buffer=${message.bufferId} event=${message.id}")

        if (timeline.isPresent("chat_scroll_to_bottom_fab")) timeline.scrollToBottom()
        timeline.assertMessageVisible(tail.tag())
        compose.onNodeWithTag(message.tag(), useUnmergedTree = true).assertIsNotDisplayed()
        chat.click("chat_overflow")
        chat.awaitTag("chat_open_links")
        // Check the Labs default while the menu is already open, then use the gallery item to close it.
        compose.onNodeWithTag("chat_call_invite", useUnmergedTree = true).assertDoesNotExist()
        chat.click("chat_open_links")
        chat.awaitTag("chat_links_sheet")
        chat.awaitTagGone("chat_open_links")
        chat.awaitTag("${source}_0")
        chat.click("chat_gallery_files")
        chat.awaitTag("${source}_1")
        chat.click("chat_gallery_links")
        chat.awaitTag("${source}_2")
        chat.click("${source}_2")
        chat.awaitTagGone("chat_links_sheet")
        timeline.assertMessageVisible(message.tag())
        milestones.record("conversation_gallery_origin_visible", "buffer=${message.bufferId} event=${message.id}")
    }

    private fun exerciseSelectiveIgnore(
        bootstrap: E2eBootstrap,
        network: BootstrappedNetwork,
        bufferId: Long,
    ) {
        val chats = ChatListRobot(compose)
        val settings = SettingsRobot(compose)
        val timeline = TimelineRobot(compose)
        val buffers = bootstrap.seams.buffers()
        val probe = MessageLifecycleProbe(bootstrap.seams.search(), milestones)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val resources = context.resources
        val notifications = checkNotNull(context.getSystemService(NotificationManager::class.java))
        val ready = requireNotNull(bootstrap.seams.connections().clientFor(network.childId)).state.value as IrcClientState.Ready
        val token = "selective ignore ${bootstrap.args.runId}"

        fun mentionCardBodies(): List<String> =
            notifications.activeNotifications
                .firstOrNull { it.id == MotdNotifications.messageNotificationId(bufferId) && it.tag == "channel_mentions" }
                ?.let { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(it.notification) }
                ?.messages
                ?.map { it.text.toString() }
                .orEmpty()

        fun openTools() {
            chats.click("chatlist_selection_close")
            val networkRow = "drawer_network_row_${network.childId}"
            chats.awaitTag(networkRow)
            compose.onNodeWithTag(networkRow, useUnmergedTree = true).performTouchInput { longClick() }
            compose.onNodeWithText(resources.getString(R.string.drawer_network_settings)).performClick()
            settings.scrollToAndClick("network_settings_network_tools")
            settings.awaitTag("screen_network_tools")
        }

        fun closeTools() {
            repeat(2) { settings.click("settings_back") }
            chats.awaitTag("chatlist_row_$bufferId")
        }

        FixtureIrcClient.connect(bootstrap.args).use { peer ->
            val beforeText = "${ready.nick}: $token baseline"
            peer.sendMessage(bootstrap.args.channel, beforeText)
            peer.flushThroughServer("selective-ignore-baseline")
            val ordinary = runBlocking { probe.awaitCanonicalFromAnySender(beforeText, bufferId) }
            compose.waitUntil("fixture baseline mention posts a notification", 20_000) { beforeText in mentionCardBodies() }
            val before =
                awaitWhileComposing("baseline chat list preview", 10_000) {
                    buffers
                        .observeChatList()
                        .first { rows -> rows.any { it.bufferId == bufferId && it.lastMessageText == beforeText } }
                        .single { it.bufferId == bufferId }
                }
            openTools()
            settings.replace("network_tools_ignore_input", ordinary.sender)
            settings.scrollToAndClick("network_tools_ignore_selective")
            settings.scrollToAndClick("network_tools_ignore_unread")
            settings.scrollToAndClick("network_tools_ignore_highlights")
            settings.scrollToAndClick("network_tools_ignore_notifications")
            settings.scrollToAndClick("network_tools_add_ignore")
            val mask = "${ordinary.sender}!*@*"
            compose.waitUntil("selective rule shown for the fixture sender", 10_000) {
                compose.onAllNodes(hasText(mask)).fetchSemanticsNodes().isNotEmpty()
            }
            closeTools()
            val marker = runBlocking { requireNotNull(buffers.observeBuffer(bufferId).first()) }

            val afterText = "${ready.nick}: $token visible"
            peer.sendMessage(bootstrap.args.channel, afterText)
            peer.flushThroughServer("selective-ignore-visible")
            val suppressed = runBlocking { probe.awaitCanonicalFromAnySender(afterText, bufferId) }
            val after =
                awaitWhileComposing("selectively ignored message remains a chat list preview", 10_000) {
                    buffers
                        .observeChatList()
                        .first { rows -> rows.any { it.bufferId == bufferId && it.lastMessageText == afterText } }
                        .single { it.bufferId == bufferId }
                }
            assertEquals(before.unreadCount, after.unreadCount)
            assertEquals(before.mentionCount, after.mentionCount)
            val unchanged = runBlocking { requireNotNull(buffers.observeBuffer(bufferId).first()) }
            assertEquals(marker.localReadAnchorTime, unchanged.localReadAnchorTime)
            assertEquals(marker.localReadAnchorEventId, unchanged.localReadAnchorEventId)
            assertEquals(marker.readMarkerTime, unchanged.readMarkerTime)

            val controlText = "${ready.nick}: $token unsuppressed control"
            FixtureIrcClient.connect(bootstrap.args).use { control ->
                control.sendMessage(bootstrap.args.channel, controlText)
                control.flushThroughServer("selective-ignore-control")
            }
            compose.waitUntil("control mention still posts after the selective rule", 20_000) { controlText in mentionCardBodies() }
            assertTrue(afterText !in mentionCardBodies())

            chats.open(bufferId)
            timeline.awaitTag("chat_timeline")
            timeline.awaitEntryVeilLifted()
            if (timeline.isPresent("chat_scroll_to_bottom_fab")) timeline.scrollToBottom()
            timeline.assertMessageVisible(suppressed.tag())
            requireNotNull(scenario.scenario).onActivity { it.onBackPressedDispatcher.onBackPressed() }
            chats.awaitTag("chatlist_row_$bufferId")
            openTools()
            val delete =
                resources.getString(
                    R.string.network_tools_delete_ignore,
                    mask,
                    resources.getString(R.string.network_tools_ignore_selective_mode),
                )
            compose.onNode(hasContentDescription(delete)).performScrollTo().performClick()
            compose.waitUntil("selective rule removed from network tools", 10_000) {
                compose.onAllNodes(hasText(mask)).fetchSemanticsNodes().isEmpty()
            }
            closeTools()
            milestones.record("selective_ignore_visible_without_attention", "buffer=$bufferId event=${suppressed.id}")
        }
    }

    private fun dismissNewConversationSheet() {
        val sheet = hasTestTag("new_conversation_sheet")
        val dismiss = SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss) and (sheet or hasAnyAncestor(sheet))
        compose.onAllNodes(dismiss, useUnmergedTree = true)[0].performSemanticsAction(SemanticsActions.Dismiss)
        ChatListRobot(compose).awaitTagGone("new_conversation_sheet")
    }

    @OptIn(ExperimentalTestApi::class)
    private fun exerciseAppLanguage() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val locales = requireNotNull(context.getSystemService(LocaleManager::class.java))
        val original = locales.applicationLocales
        val originalLabel = context.getString(R.string.chatlist_new_conversation)
        val rtl = LocaleList.forLanguageTags("ar-XB")
        val rtlConfiguration = Configuration(context.resources.configuration).apply { setLocales(rtl) }
        val rtlLabel = context.createConfigurationContext(rtlConfiguration).getString(R.string.chatlist_new_conversation)
        assertTrue(rtlLabel != originalLabel)
        val fab = hasTestTag("chatlist_new_conversation")
        try {
            milestones.record("app_language_change_start")
            locales.applicationLocales = rtl
            milestones.record("app_language_wait_for_rtl")
            val localizedFab = fab and hasContentDescription(rtlLabel)
            compose.waitUntilExactlyOneExists(localizedFab, timeoutMillis = 15_000)
            compose.onNode(localizedFab).assertIsDisplayed()
            compose.onNode(localizedFab).performClick()
            compose.onNodeWithTag("new_conversation_input", useUnmergedTree = true).assertIsDisplayed()
            dismissNewConversationSheet()
        } finally {
            milestones.record("app_language_restore_start")
            locales.applicationLocales = original
            milestones.record("app_language_wait_for_original")
        }
        compose.waitUntilExactlyOneExists(fab and hasContentDescription(originalLabel), timeoutMillis = 15_000)
        milestones.record("app_language_changed_and_restored")
    }

    @Test
    fun bootstrappedNavigationSettingsAndBouncerSmoke() {
        val (bootstrap, network) = launchBootstrapped()
        exerciseAppLanguage()
        exerciseHostedProfileMetadata(compose, bootstrap, milestones) {
            requireNotNull(scenario.scenario).onActivity { it.onBackPressedDispatcher.onBackPressed() }
        }
        val roomId = runBlocking { BufferProbe(bootstrap.seams.buffers(), milestones).awaitJoinedChannel(network.childId, bootstrap.args.channel) }
        exerciseKeywordActivity(bootstrap, network, roomId)
        exerciseSelectiveIgnore(bootstrap, network, roomId)
        val settings = DataStoreSettingsRepository(InstrumentationRegistry.getInstrumentation().targetContext)
        val originalSettings = runBlocking { settings.settings.first() }
        val originalAppearance =
            runBlocking {
                AppearancePrefsImpl(InstrumentationRegistry.getInstrumentation().targetContext).config.first()
            }
        val token = "fools${bootstrap.args.runId.filter(Char::isLetterOrDigit).takeLast(16)}"
        val messages = MessageLifecycleProbe(bootstrap.seams.search(), milestones)
        FixtureIrcClient.connect(bootstrap.args).use { peer ->
            peer.sendMessage(bootstrap.args.channel, "$token hidden")
            peer.flushThroughServer("${token}hidden")
            val hidden = runBlocking { messages.awaitCanonicalFromAnySender("$token hidden", roomId) }
            runBlocking {
                settings.setFool(hidden.sender, true)
                settings.setFoolPreferences(hidden.sender, FoolPreferences(FoolsMode.HIDE))
            }
            try {
                val configured = runBlocking { settings.settings.first() }
                ChatListRobot(compose).open(roomId)
                SettingsRobot(compose).exerciseConversationBackingInheritance()
                ChatRobot(compose).send("$token ordinary")
                val ordinary = runBlocking { messages.awaitCanonical("$token ordinary", roomId) }
                TimelineRobot(compose).assertMessageVisible(ordinary.tag())
                compose.onNodeWithTag(hidden.tag(), useUnmergedTree = true).assertDoesNotExist()
                repeat(2) {
                    ChatRobot(compose).apply {
                        click("chat_overflow")
                        click("chat_toggle_fools_visibility")
                    }
                    TimelineRobot(compose).assertMessageVisible(hidden.tag())
                    compose.onNodeWithTag(ordinary.tag(), useUnmergedTree = true).assertIsDisplayed()
                    ChatRobot(compose).apply {
                        click("chat_overflow")
                        click("chat_toggle_fools_visibility")
                    }
                    compose.waitUntil("Restore removes the temporarily revealed fool", 10_000) {
                        compose.onAllNodesWithTag(hidden.tag(), useUnmergedTree = true).fetchSemanticsNodes().isEmpty()
                    }
                    compose.onNodeWithTag("chat_timeline").assertIsDisplayed()
                    compose.onNodeWithTag(ordinary.tag(), useUnmergedTree = true).assertIsDisplayed()
                }
                assertEquals(configured, runBlocking { settings.settings.first() })
                scenario.scenario?.onActivity { it.onBackPressedDispatcher.onBackPressed() }
                ChatListRobot(compose).awaitTag("chatlist_row_$roomId")
            } finally {
                runBlocking { settings.setFool(hidden.sender, false) }
            }
            peer.sendMessage(bootstrap.args.nick, "$token anchored query")
            peer.flushThroughServer("${token}anchor")
            val queryId =
                awaitWhileComposing("Fixture direct message creates a real query conversation", 20_000) {
                    withTimeout(20_000) {
                        bootstrap.seams
                            .buffers()
                            .observeChatList()
                            .first { rows ->
                                rows.any { it.networkId == network.childId && it.lastMessageText == "$token anchored query" }
                            }.single { it.networkId == network.childId && it.lastMessageText == "$token anchored query" }
                            .bufferId
                    }
                }
            val chatList = ChatListRobot(compose)
            chatList.apply {
                awaitTag("chatlist_row_$queryId")
                selectionAction(roomId, "chatlist_selection_pin")
                assertNormalPlacement(roomId, queryId)
                selectionAction(roomId, "chatlist_selection_anchor")
                selectionAction(queryId, "chatlist_selection_anchor")
                assertAnchoredOrder(roomId, queryId)
                moveAnchor(queryId, up = true)
                assertAnchoredOrder(queryId, roomId)
                moveAnchor(queryId, up = false)
                assertAnchoredOrder(roomId, queryId)
                moveAnchor(queryId, up = true)
                assertAnchoredOrder(queryId, roomId)
            }
            awaitWhileComposing("Reordered anchors reach persistent chat-list storage", 10_000) {
                withTimeout(10_000) {
                    bootstrap.seams.buffers().observeChatList().first { rows ->
                        rows
                            .filter { it.bufferId == roomId || it.bufferId == queryId }
                            .filter { it.anchorOrder != null }
                            .sortedBy { it.anchorOrder }
                            .map { it.bufferId } == listOf(queryId, roomId)
                    }
                }
            }
            val note = "$token notebook"
            chatList.apply {
                click("chatlist_more")
                click("chatlist_views_open")
                click("chatlist_view_dms_only")
                awaitTag("chatlist_views_reset_default")
                awaitTagGone("chatlist_anchored_$roomId")
                assertAnchoredOrder(queryId)
                click("chatlist_selection_close")
                click("drawer_network_row_${network.rootId}")
                assertAnchoredOrder(queryId)
                click("chatlist_more")
                click("chatlist_views_open")
                click("chatlist_views_network")
                val rootScope = "chatlist_views_network_${network.rootId}"
                awaitTag(rootScope)
                compose.onNodeWithTag(rootScope, useUnmergedTree = true).assertIsSelected()
                val childScope = "chatlist_views_network_${network.childId}"
                click(childScope)
                awaitTagGone("chatlist_views_sheet")
                assertAnchoredOrder(queryId)
                click("chatlist_more")
                click("chatlist_views_open")
                click("chatlist_views_network")
                awaitTag(childScope)
                compose.onNodeWithTag(childScope, useUnmergedTree = true).assertIsSelected()
                click("chatlist_views_network_all")
                awaitTagGone("chatlist_views_sheet")
                awaitTag("chatlist_views_reset_default")
                awaitTagGone("chatlist_anchored_$roomId")
                assertAnchoredOrder(queryId)
                click("chatlist_more")
                click("saved_messages_open")
                awaitTag("saved_messages")
                replace("chat_composer_field", note)
                click("chat_composer_send")
            }
            val savedNote = hasText(note) and hasAnyAncestor(hasTestTag("saved_messages_list"))
            compose.waitUntil("Notebook note appears", 10_000) {
                compose.onAllNodes(savedNote, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
            scenario.scenario?.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            chatList.awaitTag("chatlist_views_reset_default")
            chatList.assertAnchoredOrder(queryId)
            scenario.close()
            scenario.launch()
            chatList.apply {
                awaitTag("chatlist_anchored_$roomId")
                awaitTagGone("chatlist_views_reset_default")
                assertAnchoredOrder(queryId, roomId)
                click("chatlist_more")
                click("chatlist_views_open")
                click("chatlist_views_manage")
                click("chatlist_views_more_dms_only")
                click("chatlist_views_set_default")
                awaitTag("chatlist_views_default_dms_only")
                click("chatlist_views_back")
                click("chatlist_view_all")
                awaitTag("chatlist_views_reset_default")
                assertAnchoredOrder(queryId, roomId)
            }
            scenario.close()
            scenario.launch()
            chatList.apply {
                awaitTag("chatlist_anchored_$queryId")
                awaitTagGone("chatlist_views_reset_default")
                awaitTagGone("chatlist_anchored_$roomId")
                click("chatlist_more")
                click("saved_messages_open")
                awaitTag("saved_messages_list")
                compose.onNode(savedNote, useUnmergedTree = true).assertIsDisplayed()
                scenario.scenario?.onActivity { it.onBackPressedDispatcher.onBackPressed() }
                awaitTagGone("saved_messages")
                click("chatlist_more")
                click("chatlist_views_open")
                click("chatlist_views_manage")
                click("chatlist_views_more_all")
                click("chatlist_views_set_default")
                awaitTag("chatlist_views_default_all")
                click("chatlist_views_back")
                click("chatlist_view_dms_only")
                click("chatlist_views_reset_default")
                awaitTag("chatlist_anchored_$roomId")
                assertAnchoredOrder(queryId, roomId)
                selectionAction(roomId, "chatlist_selection_anchor")
                assertAnchoredOrder(queryId)
                selectionAction(queryId, "chatlist_selection_anchor")
                assertNormalPlacement(roomId, queryId)
                selectionAction(roomId, "chatlist_selection_pin")
            }
            milestones.record("anchored_chats_reordered_and_restored", "channel=$roomId query=$queryId")
            milestones.record("chat_view_restored_without_changing_anchors")
            milestones.record("local_notebook_note_restored_after_relaunch")
        }
        val directoryTarget = "#browse${bootstrap.args.runId.filter(Char::isLetterOrDigit).takeLast(16)}"
        val literalTarget = "##literal${bootstrap.args.runId.filter(Char::isLetterOrDigit).takeLast(16)}"
        val directory = ChatListRobot(compose)
        directory.click("chatlist_new_conversation")
        directory.replace("new_conversation_input", literalTarget)
        val messageDraft = "DirectoryDraft"
        directory.click("new_conversation_message_tab")
        directory.replace("new_conversation_input", messageDraft)
        directory.click("new_conversation_browse")
        directory.assertDisplayed("channel_list_screen")
        directory.awaitTagGone("new_conversation_sheet")
        directory.replace("channel_list_search_field", directoryTarget)
        directory.click("channel_list_search_network")
        directory.assertDisplayed("channel_list_search_empty")
        assertEquals(null, runBlocking { bootstrap.seams.buffers().joinedBufferId(network.childId, directoryTarget) })
        directory.click("channel_list_join_exact")
        ChatRobot(compose).assertDisplayed("chat_timeline")
        directory.awaitTagGone("new_conversation_sheet")
        val expectedTitle = hasText(directoryTarget) and hasAnyAncestor(hasTestTag("chat_title"))
        compose.waitUntil(15_000) { compose.onAllNodes(expectedTitle, useUnmergedTree = true).fetchSemanticsNodes().size == 1 }
        compose.onNode(expectedTitle, useUnmergedTree = true).assertIsDisplayed()
        val directoryRoom =
            runBlocking { BufferProbe(bootstrap.seams.buffers(), milestones).awaitJoinedChannel(network.childId, directoryTarget) }
        scenario.scenario?.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        directory.assertDisplayed("channel_list_screen")
        directory.awaitTagGone("new_conversation_sheet")
        scenario.scenario?.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        directory.assertDisplayed("new_conversation_sheet")
        compose.onNodeWithTag("new_conversation_message_tab", useUnmergedTree = true).assertIsSelected()
        compose.onNodeWithTag("new_conversation_input", useUnmergedTree = true).assert(
            SemanticsMatcher.expectValue(SemanticsProperties.InputText, AnnotatedString(messageDraft)),
        )
        directory.click("new_conversation_join_tab")
        compose.onNodeWithTag("new_conversation_input", useUnmergedTree = true).assert(
            SemanticsMatcher.expectValue(SemanticsProperties.InputText, AnnotatedString(literalTarget)),
        )
        dismissNewConversationSheet()
        milestones.record("directory_search_and_exact_join", "buffer=$directoryRoom")

        directory.click("chatlist_new_conversation")
        directory.awaitTag("new_conversation_input")
        val channelInput = compose.onNodeWithTag("new_conversation_input", useUnmergedTree = true)
        channelInput.assert(SemanticsMatcher.expectValue(SemanticsProperties.InputText, AnnotatedString("")))
        directory.replace("new_conversation_input", literalTarget)
        directory.click("new_conversation_submit")
        ChatRobot(compose).assertDisplayed("chat_timeline")
        directory.awaitTagGone("new_conversation_sheet")
        val literalTitle = hasText(literalTarget) and hasAnyAncestor(hasTestTag("chat_title"))
        compose.waitUntil(15_000) { compose.onAllNodes(literalTitle, useUnmergedTree = true).fetchSemanticsNodes().size == 1 }
        compose.onNode(literalTitle, useUnmergedTree = true).assertIsDisplayed()
        val literalRoom =
            runBlocking { BufferProbe(bootstrap.seams.buffers(), milestones).awaitJoinedChannel(network.childId, literalTarget) }
        assertEquals(null, runBlocking { bootstrap.seams.buffers().joinedBufferId(network.childId, literalTarget.drop(1)) })
        scenario.scenario?.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        directory.awaitTagGone("new_conversation_sheet")
        directory.click("chatlist_new_conversation")
        directory.awaitTag("new_conversation_input")
        channelInput.assert(SemanticsMatcher.expectValue(SemanticsProperties.InputText, AnnotatedString("")))
        dismissNewConversationSheet()
        milestones.record("new_conversation_literal_join", "buffer=$literalRoom")
        assertEquals(originalSettings, runBlocking { settings.settings.first() })
        assertEquals(null, runBlocking { bootstrap.seams.buffers().joinedBufferId(network.childId, "#motd") })
        val communityNetwork =
            runBlocking {
                bootstrap.seams
                    .networks()
                    .observeNetworks()
                    .first()
                    .single { it.id == network.childId }
            }
        val communityConnection =
            bootstrap.seams
                .connections()
                .connectionStates.value[network.childId] as? IrcClientState.Ready
        val advertisedIdentity = communityConnection?.isupport?.get("NETWORK")
        val communityIdentity =
            when {
                advertisedIdentity.isNullOrBlank() -> "unknown"
                advertisedIdentity.equals("Libera.Chat", ignoreCase = true) -> "libera"
                else -> "other"
            }
        milestones.record(
            "community_fixture_identity",
            "network=${network.childId} role=${communityNetwork.role.name} ready=${communityConnection != null} identity=$communityIdentity",
        )
        assertEquals(NetworkRole.BOUNCER_CHILD, communityNetwork.role)
        assertTrue("Private Community fixture must be Ready", communityConnection != null)
        assertEquals("Private Community fixture must advertise Libera identity through Soju", "libera", communityIdentity)
        val communityId =
            runBlocking {
                coroutineScope {
                    val client = requireNotNull(bootstrap.seams.connections().clientFor(network.childId))
                    val selfJoin =
                        async(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) {
                            client.broadcastEvents.filterIsInstance<IrcEvent.Joined>().first {
                                it.isSelf && it.channel.equals("#motd", ignoreCase = true)
                            }
                        }
                    SettingsRobot(compose).open()
                    compose.onNodeWithTag("settings_category_about").performScrollTo().performClick()
                    compose
                        .onNodeWithTag("about_community")
                        .performScrollTo()
                        .assertIsDisplayed()
                        .performClick()
                    awaitWhileComposing("Private fixture confirms community self-JOIN and persistence", 15_000) {
                        withTimeout(15_000) {
                            selfJoin.await()
                            BufferProbe(bootstrap.seams.buffers(), milestones).awaitJoinedChannel(network.childId, "#motd")
                        }
                    }
                }
            }
        compose.waitUntil("Community conversation opens after self-JOIN", 10_000) {
            compose.onAllNodesWithTag("chat_timeline").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(
            communityId,
            runBlocking { bootstrap.seams.buffers().joinedBufferId(network.childId, "#motd") },
        )
        ChatRobot(compose).send("$token community")
        val communityMessage =
            awaitWhileComposing("Community conversation sends to the joined fixture buffer", 20_000) {
                messages.awaitCanonical("$token community", communityId)
            }
        TimelineRobot(compose).assertMessageVisible(communityMessage.tag())
        scenario.scenario?.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        ChatListRobot(compose).awaitTag("chatlist_row_$communityId")
        exerciseDownloadedEmojiPicker(bootstrap, communityId, token)
        exerciseHostedIrcChannelLink(bootstrap, communityId, token)
        exerciseHostedPaletteLink(bootstrap, network, communityId, token)
        SettingsRobot(compose).apply {
            open()
            notifications()
            returnToRoot()
            selectBalancedHistorySync()
            reviewHistoryRetention()
            returnToRoot()
            security()
            toggleTypingPrivacy()
            returnToRoot()
            appearance()
            openAppearancePanel("theme")
        }
        PaletteRobot(compose).selectIndependentPalettesAndTrueBlack()
        val palettePrefs = AppearancePrefsImpl(InstrumentationRegistry.getInstrumentation().targetContext)
        val beforeDraftSave = runBlocking { palettePrefs.config.first() }.paletteSelection
        assertEquals(PaletteChoice(builtin = ColorThemePreset.CATPPUCCIN_MOCHA), beforeDraftSave.light)
        assertEquals(PaletteChoice(builtin = ColorThemePreset.AYU_DARK), beforeDraftSave.dark)
        assertEquals(PaletteMode.DARK, beforeDraftSave.mode)
        val savedPaletteName = "$token saved palette"
        PaletteRobot(compose).createPalette(savedPaletteName, apply = false)
        val afterDraftSave = runBlocking { palettePrefs.config.first() }
        assertEquals(beforeDraftSave, afterDraftSave.paletteSelection)
        assertTrue(afterDraftSave.customPalettes.any { it.document.name == savedPaletteName })
        val appliedPaletteName = "$token applied palette"
        PaletteRobot(compose).createPalette(appliedPaletteName, apply = true)
        val appliedPalette = runBlocking { palettePrefs.config.first() }
        val appliedId =
            appliedPalette.customPalettes
                .single { it.document.name == appliedPaletteName }
                .document.id
        assertEquals(
            beforeDraftSave.copy(dark = PaletteChoice(installedId = appliedId)),
            appliedPalette.paletteSelection,
        )
        assertEquals(
            appliedPalette.paletteSelection,
            runBlocking { AppearancePrefsImpl(InstrumentationRegistry.getInstrumentation().targetContext).config.first() }.paletteSelection,
        )
        val paletteRobot = PaletteRobot(compose)
        paletteRobot.shareInstalledPaletteToMotd(savedPaletteName, artifacts.artifactPrefix())
        val previewedPalette = runBlocking { palettePrefs.config.first() }
        assertEquals(appliedPalette.paletteSelection, previewedPalette.paletteSelection)
        assertEquals(appliedPalette.customPalettes, previewedPalette.customPalettes)
        paletteRobot.cancelSharedPreview()
        assertEquals(appliedPalette.paletteSelection, runBlocking { palettePrefs.config.first() }.paletteSelection)
        paletteRobot.shareInstalledPaletteToMotd(savedPaletteName, artifacts.artifactPrefix())
        paletteRobot.applySharedPreview()
        val importedPalette = runBlocking { palettePrefs.config.first() }
        val savedId =
            afterDraftSave.customPalettes
                .single { it.document.name == savedPaletteName }
                .document.id
        assertEquals(
            appliedPalette.paletteSelection.copy(dark = PaletteChoice(installedId = savedId)),
            importedPalette.paletteSelection,
        )
        assertEquals(appliedPalette.customPalettes, importedPalette.customPalettes)
        assertEquals(
            importedPalette.paletteSelection,
            runBlocking { AppearancePrefsImpl(InstrumentationRegistry.getInstrumentation().targetContext).config.first() }.paletteSelection,
        )
        SettingsRobot(compose).apply {
            selectThemeTextColors()
            returnToAppearance("appearance_settings_theme")
            selectIrcSprites()
        }
        exerciseHostedWallpaper(bootstrap, roomId, palettePrefs)
        SettingsRobot(compose).selectComfortableBubbleColors()
        SettingsRobot(compose).disableNicknameBackgrounds(opacityPercent = 37, blurIntensity = 63)
        exerciseSurfaceEffects()
        SettingsRobot(compose).selectSurfaceShapes()
        SettingsRobot(compose).selectLucideIcons()
        // Return from Appearance to Settings, then exercise the category and bouncer routes.
        SettingsRobot(compose).apply {
            returnToRoot()
            appearance()
            openAppearancePanel("theme")
            assertThemeTextColorsEnabled()
            returnToAppearance("appearance_settings_theme")
            restoreNicknameBackgrounds(
                expectedOpacityPercent = 37,
                originalOpacityPercent = originalAppearance.messageBackgroundOpacityPercent,
                expectedBlurIntensity = 63,
                originalBlurIntensity = originalAppearance.messageBackgroundBlur,
                originalLayout = originalSettings.layoutDensity,
            )
            assertSurfaceShapesPersistedAndRestoreDefaults()
            assertLucideIconsPersistedAndRestoreMaterial()
            returnToRoot()
            click("settings_search_action")
            replace("settings_search_field", "match text to theme")
            val themeTextResult = "settings_search_result_page_APPEARANCE_THEME_TEXT_COLORS"
            val highlightedThemeTextRow = "settings_target_highlight_THEME_TEXT_COLORS"
            click(themeTextResult)
            assertDisplayed(highlightedThemeTextRow)
            compose.onNodeWithTag(highlightedThemeTextRow, useUnmergedTree = true).assertIsOn()
            click("settings_back")
            assertDisplayed("settings_search_field")
            assertDisplayed(themeTextResult)
            returnToRoot()
            searchPresence()
            // Exercise the production picker without changing the user's saved filter.
            val savedPresence = runBlocking { settings.settings.first() }
            try {
                exerciseCustomPresence()
            } finally {
                runBlocking {
                    settings.setCustomPresenceKinds(savedPresence.customPresenceKinds)
                    settings.setPresenceMode(savedPresence.presenceMode)
                }
            }
            returnToPresenceSearch()
            returnToRoot()
            exerciseFoolSettings("motd-fool-settings-e2e")
            networks()
        }
        NetworksRobot(compose).apply {
            assertManageSojuReturnsToDirectory(network.rootId)
            openRoot(network.rootId)
        }
        BouncerRobot(compose).assertPanels()
        milestones.record("settings_bouncer_smoke", "root=${network.rootId}")
    }

    private fun exerciseHostedWallpaper(
        bootstrap: E2eBootstrap,
        roomId: Long,
        prefs: AppearancePrefsImpl,
    ) {
        val robot = SettingsRobot(compose)
        robot.selectWallpaperAndIntensity()
        val applied = runBlocking { prefs.config.first() }
        val ref = requireNotNull(applied.wallpaper.patternRef)
        assertEquals(ChatWallpaperPreset.PATTERN, applied.wallpaper.preset)
        assertEquals(WallpaperPatternRefKind.SAVED, ref.kind)
        val pattern = requireNotNull(applied.wallpaperLibrary).designs.single { it.id == ref.id }.pattern
        assertEquals(WallpaperPatternLayout.WAVES, pattern.layout)
        assertEquals(80, pattern.intensity)
        assertEquals(0xFFFFFFFF.toInt(), pattern.ink)
        assertEquals(3, requireNotNull(pattern.gradient).stops.size)
        assertTrue(pattern.icons.any { it.assetId == "builtin:four-point-spark" })
        robot.assertSavedWallpaperControls(ref.id)

        robot.selectScenicWallpaper()
        runBlocking {
            withTimeout(10_000) { prefs.config.first { it.wallpaper.preset == ChatWallpaperPreset.JAPANESE_COUNTRYSIDE } }
        }
        robot.reapplyGlobalWallpaper(ref.id)
        val globalWallpaper = runBlocking { prefs.config.first() }.wallpaper
        assertEquals(ref, globalWallpaper.patternRef)
        assertEquals(ChatWallpaperPreset.PATTERN, globalWallpaper.preset)

        robot.returnToRoot()
        robot.click("settings_back")
        val chatList = ChatListRobot(compose)
        chatList.scrollContainerTo("chatlist_rows", "chatlist_row_$roomId")
        chatList.open(roomId)
        val chat = ChatRobot(compose)
        val savedTag = "chat_wallpaper_pattern_saved_${ref.id}"
        val noneTag = "chat_wallpaper_none"

        fun assertWallpaper(
            tag: String,
            choice: WallpaperChatChoice?,
        ) {
            chat.assertDisplayed(tag)
            val room = runBlocking { requireNotNull(bootstrap.seams.buffers().buffer(roomId)) }
            val storedChoice = room.wallpaperOverrideEncoded?.let { requireNotNull(decodeWallpaperChatChoice(it)) }
            assertEquals(choice, storedChoice)
            assertEquals(globalWallpaper, runBlocking { prefs.config.first() }.wallpaper)
        }

        assertWallpaper(savedTag, null)
        robot.applyConversationWallpaper("wallpaper_saved_${ref.id}")
        assertWallpaper(savedTag, WallpaperChatChoice(WallpaperChatChoiceKind.PATTERN, ref))
        robot.applyConversationWallpaper("wallpaper_choice_none")
        assertWallpaper(noneTag, WallpaperChatChoice(WallpaperChatChoiceKind.NONE))
        chat.awaitTagGone(savedTag)
        robot.applyConversationWallpaper("wallpaper_choice_inherit")
        assertWallpaper(savedTag, null)
        chat.awaitTagGone(noneTag)

        scenario.scenario?.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        chatList.awaitTag("chatlist_row_$roomId")
        robot.open()
        robot.appearance()
    }

    /** Starts and ends on the chat list, without changing the surrounding palette/settings stack. */
    private fun exerciseDownloadedEmojiPicker(
        bootstrap: E2eBootstrap,
        bufferId: Long,
        token: String,
    ) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val appearance = AppearancePrefsImpl(context)
        val original = runBlocking { appearance.config.first() }
        val store = EmojiSetStore(context)
        val noto = requireNotNull(EmojiSets.find("noto"))
        val previouslyInstalled = runBlocking { store.installedFile(noto.id) } != null
        // Also preserve an existing invalid/missing-selection install rather than delete user data.
        val hadFile = File(context.filesDir, "emoji-sets/${noto.id}.ttf").exists()
        val settings = SettingsRobot(compose)
        val chat = ChatRobot(compose)

        fun openEmojiSettings() {
            settings.open()
            settings.appearance()
            settings.openAppearancePanel("text")
            settings.scrollToAndClick("settings_emoji_picker")
            settings.awaitTag("settings_emoji_sheet")
            settings.awaitTagGone("settings_emoji_loading")
        }

        fun leaveEmojiSettings() {
            val sheet = hasTestTag("settings_emoji_sheet")
            val dismiss = SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss) and (sheet or hasAnyAncestor(sheet))
            compose.onAllNodes(dismiss, useUnmergedTree = true)[0].performSemanticsAction(SemanticsActions.Dismiss)
            settings.awaitTagGone("settings_emoji_sheet")
            settings.returnToAppearance("appearance_settings_text")
            settings.returnToRoot()
            settings.click("settings_back")
            ChatListRobot(compose).awaitTag("chatlist_row_$bufferId")
        }

        try {
            openEmojiSettings()
            settings.scrollContainerTo("settings_emoji_options", "settings_emoji_system")
            settings.click("settings_emoji_system")
            awaitWhileComposing("Download begins from persisted System selection", 10_000) {
                withTimeout(10_000) { appearance.config.first { it.emojiSetId == EmojiSets.SYSTEM_ID } }
            }
            // Reinstall still exercises the real pinned network download when a prior run installed Noto.
            val action = if (previouslyInstalled) "reinstall" else "download"
            settings.scrollContainerTo("settings_emoji_options", "settings_emoji_${action}_noto")
            settings.click("settings_emoji_${action}_noto")
            awaitWhileComposing("Pinned 10 MB Noto download validates and persists selection", 180_000) {
                withTimeout(180_000) {
                    appearance.config.first { it.emojiSetId == noto.id }
                }
            }
            settings.awaitTagGone("settings_emoji_progress")
            settings.scrollContainerTo("settings_emoji_options", "settings_emoji_remove_noto")
            settings.assertDisplayed("settings_emoji_remove_noto")
            settings.scrollContainerTo("settings_emoji_options", "settings_emoji_noto")
            compose.onNodeWithTag("settings_emoji_noto", useUnmergedTree = true).assertIsSelected()
            compose.onAllNodesWithTag("settings_emoji_error", useUnmergedTree = true).assertCountEquals(0)
            val installed = requireNotNull(runBlocking { store.installedFile(noto.id) })
            assertEquals(noto.sizeBytes, installed.length())
            assertEquals(original.paletteSelection, runBlocking { appearance.config.first() }.paletteSelection)
            milestones.record("emoji_noto_downloaded", "bytes=${installed.length()} sha256=${noto.sha256}")
            leaveEmojiSettings()

            ChatListRobot(compose).open(bufferId)
            val prefix = "$token emoji "
            val text = prefix + "🫱🏻‍🫲🏿👩🏽‍💻"
            chat.replace("chat_composer_field", prefix)
            chat.openEmojiPicker()
            chat.openEmojiVariants("1f91d")
            milestones.record("emoji_mixed_tone_variants")
            chat.selectEmojiVariant("1faf1_1f3fb_200d_1faf2_1f3ff")
            chat.assertComposerText(prefix + "🫱🏻‍🫲🏿")
            chat.openEmojiVariants("1f469_200d_1f4bb")
            chat.selectEmojiVariant("1f469_1f3fd_200d_1f4bb")
            chat.assertComposerText(text)
            milestones.record("emoji_unicode_composed")
            // Do not use send(text): that would replace the picker-produced editor contents.
            chat.click("chat_composer_send")
            val probe = MessageLifecycleProbe(bootstrap.seams.search(), milestones)
            val sent =
                awaitWhileComposing("Picker Unicode reaches canonical IRC echo and Room", 20_000) {
                    probe.awaitCanonical(text, bufferId)
                }
            assertEquals(text, sent.text)
            TimelineRobot(compose).assertMessageVisible(sent.tag())
            milestones.record("emoji_unicode_sent_noto", "buffer=$bufferId event=${sent.id}")
            compose.waitUntil("Sending closes the emoji picker before leaving chat", 15_000) {
                runCatching {
                    compose.onNodeWithTag("chat_composer_emoji_grid", useUnmergedTree = true).assertIsDisplayed()
                }.isFailure
            }
            scenario.scenario?.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            ChatListRobot(compose).awaitTag("chatlist_row_$bufferId")

            openEmojiSettings()
            settings.scrollContainerTo("settings_emoji_options", "settings_emoji_system")
            settings.click("settings_emoji_system")
            awaitWhileComposing("System emoji selection persists", 10_000) {
                withTimeout(10_000) { appearance.config.first { it.emojiSetId == EmojiSets.SYSTEM_ID } }
            }
            compose.onNodeWithTag("settings_emoji_system", useUnmergedTree = true).assertIsSelected()
            assertTrue(runBlocking { store.installedFile(noto.id) } != null)
            leaveEmojiSettings()
            ChatListRobot(compose).open(bufferId)
            val unchanged =
                awaitWhileComposing("System font leaves canonical Unicode unchanged", 20_000) {
                    probe.awaitCanonical(text, bufferId)
                }
            assertEquals(sent.id, unchanged.id)
            assertEquals(sent.msgid, unchanged.msgid)
            assertEquals(text, unchanged.text)
            TimelineRobot(compose).assertMessageVisible(unchanged.tag())
            milestones.record("emoji_unicode_unchanged_system", "buffer=$bufferId event=${unchanged.id}")
            scenario.scenario?.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            ChatListRobot(compose).awaitTag("chatlist_row_$bufferId")
            assertEquals(original.paletteSelection, runBlocking { appearance.config.first() }.paletteSelection)
        } finally {
            if (runCatching { settings.isPresent("settings_emoji_cancel") }.getOrDefault(false)) {
                settings.click("settings_emoji_cancel")
                settings.awaitTagGone("settings_emoji_progress")
            }
            runBlocking {
                appearance.setEmojiSetId(original.emojiSetId)
                if (!hadFile) store.remove(noto.id)
            }
        }
    }

    private fun exerciseHostedIrcChannelLink(
        bootstrap: E2eBootstrap,
        bufferId: Long,
        token: String,
    ) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val host = bootstrap.args.host
        val authority = if (':' in host) "[$host]" else host
        val port = bootstrap.args.port
        val channel = "#review"
        val link = "ircs://$authority:$port/%23review"
        val prefix = "$token irc "
        val text = "$prefix$link"
        val networks = bootstrap.seams.networks()
        val before = runBlocking { networks.observeNetworks().first() }
        ChatListRobot(compose).open(bufferId)
        ChatRobot(compose).send(text)
        val message =
            awaitWhileComposing("IRC link arrives through the owning network", 20_000) {
                MessageLifecycleProbe(bootstrap.seams.search(), milestones).awaitCanonicalContaining(
                    query = "$token irc",
                    expectedSubstring = text,
                    bufferId = bufferId,
                )
            }

        fun tapIrcLink() {
            settleSourceViewport()
            TimelineRobot(compose).assertMessageVisible(message.tag())
            val body = compose.onNode(hasText(text) and hasAnyAncestor(hasTestTag(message.tag())), useUnmergedTree = true)
            val layouts = mutableListOf<TextLayoutResult>()
            body.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val point = layouts.single().getBoundingBox(prefix.length + 1).center
            body.performTouchInput { click(point) }
        }

        val title = hasText(context.getString(R.string.irc_link_title))
        val setup = hasText(context.getString(R.string.irc_link_setup))

        fun awaitSetup() {
            compose.waitUntil("IRC review identifies an unmatched endpoint", 10_000) {
                compose.onAllNodes(setup).fetchSemanticsNodes().size == 1
            }
        }

        tapIrcLink()
        awaitSetup()
        compose.onNode(title).assertIsDisplayed()
        compose.onNode(hasText(channel)).assertIsDisplayed()
        compose.onNode(setup).assertIsDisplayed()
        compose.onNode(hasText(context.getString(R.string.action_cancel))).performClick()
        compose.onAllNodes(title).assertCountEquals(0)
        assertEquals(before, runBlocking { networks.observeNetworks().first() })

        tapIrcLink()
        awaitSetup()
        compose.onNode(setup).performClick()
        compose
            .onNodeWithTag("network_host_field", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString(host)))
        compose
            .onNodeWithTag("network_port_field", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString(port.toString())))
        assertEquals(before, runBlocking { networks.observeNetworks().first() })
        scenario.scenario?.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithTag("chat_timeline").assertIsDisplayed()
        scenario.scenario?.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        ChatListRobot(compose).awaitTag("chatlist_row_$bufferId")
        milestones.record("irc_link_review_cancelled_and_setup_prefilled", "buffer=$bufferId")
    }

    private fun settleSourceViewport() {
        val activityScenario = requireNotNull(scenario.scenario)
        compose.waitUntil("Source timeline window regains focus", 5_000) {
            var focused = false
            activityScenario.onActivity { activity -> focused = activity.hasWindowFocus() }
            focused
        }
        activityScenario.onActivity { activity ->
            WindowCompat.getInsetsController(activity.window, activity.window.decorView).hide(WindowInsetsCompat.Type.ime())
        }
        compose.waitUntil("Source timeline IME insets are hidden", 5_000) {
            var hidden = false
            activityScenario.onActivity { activity ->
                val insets = ViewCompat.getRootWindowInsets(activity.window.decorView)
                hidden =
                    insets != null &&
                    !insets.isVisible(WindowInsetsCompat.Type.ime()) &&
                    insets.getInsets(WindowInsetsCompat.Type.ime()).bottom == 0
            }
            hidden
        }
        compose.waitForIdle()
    }

    private fun exerciseHostedPaletteLink(
        bootstrap: E2eBootstrap,
        network: BootstrappedNetwork,
        bufferId: Long,
        token: String,
    ) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val previews = ContentPreviewPrefsImpl(context)
        val appearance = AppearancePrefsImpl(context)
        val originalPreviews = runBlocking { previews.config.first() }
        val root =
            runBlocking {
                bootstrap.seams
                    .networks()
                    .observeNetworks()
                    .first()
                    .single { it.id == network.rootId }
            }
        PaletteLinkFixture(instrumentation.context).use { fixture ->
            val priorPin = runBlocking { bootstrap.seams.certTrust().pinnedFor(fixture.host, root.port) }
            try {
                runBlocking {
                    previews.setAutoLoadOnMetered(false)
                    previews.setAutoLoadOnUnmetered(false)
                    previews.setShowImages(false)
                    previews.setShowLinkPreviews(true)
                }
                ChatListRobot(compose).open(bufferId)
                val text = "$token palette ${fixture.url}"
                ChatRobot(compose).send(text)
                val message =
                    awaitWhileComposing("Palette URL arrives through the owning IRC network", 20_000) {
                        MessageLifecycleProbe(bootstrap.seams.search(), milestones).awaitCanonicalContaining(
                            query = "$token palette",
                            expectedSubstring = text,
                            bufferId = bufferId,
                        )
                    }
                TimelineRobot(compose).assertMessageVisible(message.tag())
                val robot = PaletteRobot(compose)
                robot.awaitTag("link_preview_awaiting")
                fixture.assertRequests(0)
                runBlocking {
                    bootstrap.seams.connections().disconnect(network.childId)
                    bootstrap.seams.connections().disconnect(network.rootId)
                    bootstrap.seams.certTrust().pin(fixture.host, root.port, fixture.fingerprint)
                    bootstrap.seams.networks().updateNetwork(
                        root.copy(host = fixture.host, obfsMode = ObfsMode.SOCKS5, proxyHost = "127.0.0.1", proxyPort = fixture.port),
                    )
                }
                val before = runBlocking { appearance.config.first() }
                robot.loadLinkedPalette()
                fixture.assertRequests(1)
                assertEquals(before, runBlocking { appearance.config.first() })
                val draft = "$token original composer"
                robot.replace("chat_composer_field", draft)

                settleSourceViewport()
                val cardTop = compose.onNodeWithTag("link_preview_palette", useUnmergedTree = true).getUnclippedBoundsInRoot().top

                fun assertSourceRestored() {
                    settleSourceViewport()
                    compose.onNodeWithTag("chat_composer_field", useUnmergedTree = true).assertTextEquals(draft)
                    compose.onNodeWithTag(message.tag(), useUnmergedTree = true).assertIsDisplayed()
                    assertEquals(
                        "Palette preview preserves the source timeline position",
                        cardTop.value,
                        compose
                            .onNodeWithTag("link_preview_palette", useUnmergedTree = true)
                            .getUnclippedBoundsInRoot()
                            .top.value,
                        1f,
                    )
                    fixture.assertRequests(1)
                }
                robot.openLinkedPreview()
                assertEquals(before, runBlocking { appearance.config.first() })
                fixture.assertRequests(1)
                robot.closeLinkedPreview(apply = false)
                assertSourceRestored()
                assertEquals(before, runBlocking { appearance.config.first() })
                robot.openLinkedPreview()
                assertEquals(before, runBlocking { appearance.config.first() })
                robot.closeLinkedPreview(apply = true)
                assertSourceRestored()
                val applied = runBlocking { appearance.config.first() }
                assertEquals(
                    before.paletteSelection.copy(light = PaletteChoice(installedId = fixture.document.id)),
                    applied.paletteSelection,
                )
                val installed = applied.customPalettes.single { it.document.id == fixture.document.id }
                assertEquals(fixture.document, installed.document)
                assertEquals(fixture.url, installed.sourceLink)
                assertEquals(null, installed.catalogId)
                assertEquals(null, installed.catalogRevision)
                assertEquals(before.customPalettes.size + 1, applied.customPalettes.size)
                robot.replace("chat_composer_field", "")
                scenario.scenario?.onActivity { it.onBackPressedDispatcher.onBackPressed() }
                ChatListRobot(compose).awaitTag("chatlist_row_$bufferId")
                milestones.record("palette_link_preview_applied", "buffer=$bufferId requests=1")
            } finally {
                runBlocking {
                    bootstrap.seams.networks().updateNetwork(root)
                    if (priorPin == null) {
                        bootstrap.seams.certTrust().unpin(fixture.host, root.port)
                    } else {
                        bootstrap.seams.certTrust().pin(fixture.host, root.port, priorPin)
                    }
                    previews.setShowImages(originalPreviews.showImages)
                    previews.setShowLinkPreviews(originalPreviews.showLinkPreviews)
                    previews.setAutoLoadOnMetered(originalPreviews.autoLoadOnMetered)
                    previews.setAutoLoadOnUnmetered(originalPreviews.autoLoadOnUnmetered)
                    val connections = bootstrap.seams.connections()
                    val probe = ConnectionProbe(connections, milestones)
                    connections.connect(network.rootId)
                    probe.awaitReady(network.rootId, emptySet())
                    connections.connect(network.childId)
                    probe.awaitReady(network.childId, emptySet())
                }
            }
        }
    }

    private fun exerciseSurfaceEffects() {
        val prefs = AppearancePrefsImpl(InstrumentationRegistry.getInstrumentation().targetContext)
        val original = runBlocking { prefs.config.first() }
        val robot = SettingsRobot(compose)

        fun open() {
            robot.scrollToAndClick("settings_surface_effects")
            robot.assertDisplayed("surface_effects_page")
        }

        fun master() {
            compose.onNodeWithTag("surface_effects_page").performScrollToNode(hasTestTag("surface_effects_master_row"))
            compose.onNodeWithTag("surface_effects_master_row").performClick()
        }
        try {
            runBlocking {
                prefs.setLinkGlobalOpacity(false)
                prefs.setLinkGlobalBlur(false)
            }
            open()
            compose.onNodeWithTag("surface_effects_page").performScrollToNode(hasTestTag("surface_chat_header_opacity"))
            compose.onNodeWithTag("surface_chat_header_opacity").performSemanticsAction(SemanticsActions.SetProgress) { it(37f) }
            compose.onNodeWithTag("surface_chat_header_blur").performSemanticsAction(SemanticsActions.SetProgress) { it(63f) }
            val expected =
                original.surfaceEffects.copy(
                    surfaces =
                        original.surfaceEffects.surfaces + (
                            io.github.trevarj.motd.data.prefs.EffectSurface.CHAT_HEADER to
                                io.github.trevarj.motd.data.prefs
                                    .SurfaceEffect(37, 63)
                        ),
                )
            compose.waitUntil("surface values persisted", 5_000) { runBlocking { prefs.config.first().surfaceEffects } == expected }
            master()
            compose.waitUntil("master persisted without changing controls", 5_000) { runBlocking { prefs.config.first().surfaceEffects } == expected.copy(enabled = !expected.enabled) }
            master()
            compose.waitUntil("master restores saved effects", 5_000) { runBlocking { prefs.config.first().surfaceEffects } == expected }
            scenario.scenario?.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            robot.assertDisplayed("settings_surface_effects")
            open()
            assertEquals(expected, runBlocking { prefs.config.first().surfaceEffects })
            compose.onNodeWithTag("surface_effects_page").performScrollToNode(hasTestTag("surface_effects_link_opacity_row"))
            compose.onNodeWithTag("surface_effects_link_opacity_row").performClick()
            compose.waitUntil("opacity link persisted without changing values", 5_000) {
                runBlocking { prefs.config.first().let { it.linkGlobalOpacity && it.surfaceEffects == expected } }
            }
            compose.onNodeWithTag("surface_effects_page").performScrollToNode(hasTestTag("settings_message_background_opacity"))
            compose.onNodeWithTag("settings_message_background_opacity").performSemanticsAction(SemanticsActions.SetProgress) { it(42f) }
            compose.waitUntil("all opacity controls linked independently", 5_000) {
                runBlocking {
                    prefs.config.first().let { config ->
                        config.messageBackgroundOpacityPercent == 42 &&
                            io.github.trevarj.motd.data.prefs.EffectSurface.entries
                                .all { config.surfaceEffects[it].opacityPercent == 42 && config.surfaceEffects[it].blurPercent == expected[it].blurPercent }
                    }
                }
            }
            compose.onNodeWithTag("surface_effects_page").performScrollToNode(hasTestTag("surface_effects_link_blur_row"))
            compose.onNodeWithTag("surface_effects_link_blur_row").performClick()
            compose.waitUntil("blur link also persisted without synchronizing", 5_000) {
                runBlocking {
                    prefs.config.first().let { config ->
                        config.linkGlobalBlur && config.linkGlobalOpacity &&
                            io.github.trevarj.motd.data.prefs.EffectSurface.entries
                                .all { config.surfaceEffects[it].blurPercent == expected[it].blurPercent }
                    }
                }
            }
            compose.onNodeWithTag("surface_effects_page").performScrollToNode(hasTestTag("surface_input_bar_blur"))
            compose.onNodeWithTag("surface_input_bar_blur").performSemanticsAction(SemanticsActions.SetProgress) { it(29f) }
            compose.waitUntil("all blur controls linked independently", 5_000) {
                runBlocking {
                    prefs.config.first().let { config ->
                        config.messageBackgroundBlur == 29 && config.messageBackgroundOpacityPercent == 42 &&
                            io.github.trevarj.motd.data.prefs.EffectSurface.entries
                                .all {
                                    config.surfaceEffects[it] ==
                                        io.github.trevarj.motd.data.prefs
                                            .SurfaceEffect(42, 29)
                                }
                    }
                }
            }
            scenario.scenario?.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            robot.assertDisplayed("settings_surface_effects")
            open()
            assertEquals(true, runBlocking { prefs.config.first().linkGlobalOpacity })
            assertEquals(true, runBlocking { prefs.config.first().linkGlobalBlur })
            robot.returnToAppearance("settings_surface_effects")
        } finally {
            runBlocking { prefs.restoreGlobalEffects(original) }
        }
    }

    private suspend fun awaitMarkerAtLeast(
        bootstrap: E2eBootstrap,
        bufferId: Long,
        expected: TimelineAnchor,
        requireRemote: Boolean = false,
    ) {
        withTimeout(20_000) {
            bootstrap.seams.buffers().observeBuffer(bufferId).first { room ->
                room != null && markerAtLeast(room.localReadAnchorTime, room.localReadAnchorEventId, expected) &&
                    (!requireRemote || (room.readMarkerTime ?: Long.MIN_VALUE) >= expected.serverTime)
            }
        }
    }

    private fun assertMarkerAtLeast(
        bootstrap: E2eBootstrap,
        bufferId: Long,
        marker: io.github.trevarj.motd.data.db.MessageEntity,
    ) {
        val room =
            runBlocking {
                bootstrap.seams
                    .buffers()
                    .observeBuffer(bufferId)
                    .first { it != null }
            }
        assertTrue(markerAtLeast(room?.localReadAnchorTime, room?.localReadAnchorEventId, marker.anchor()))
    }

    private fun markerAtLeast(
        time: Long?,
        eventId: Long?,
        expected: TimelineAnchor,
    ): Boolean =
        time != null && eventId != null &&
            (time > expected.serverTime || (time == expected.serverTime && eventId >= expected.eventId))

    /**
     * Runs a readiness probe off the instrumentation thread while that thread keeps Compose running.
     *
     * `createEmptyComposeRule()` (androidx.compose.ui.test.junit4.v2) is not a passive observer of
     * the app. Constructing it swaps the process-wide `WindowRecomposerPolicy` factory, so the
     * ACTIVITY UNDER TEST composes on the rule's `TestMonotonicFrameClock` over a
     * `StandardTestDispatcher` rather than on the Choreographer. That scheduler only advances while
     * the instrumentation thread is inside a Compose/Espresso wait: `waitUntil` calls
     * `MainTestClock.runCurrent()` and `advanceTimeByFrame()` once per 10 ms iteration, and
     * `waitForIdle()` pumps until the app is idle and then stops.
     *
     * A bare `runBlocking { probe }` therefore parks the ONLY thread that can advance the app's
     * frames, and every composition-scoped continuation queued after the last Compose wait is
     * stranded for the whole wait: the entry-settle chain (its top-alignment loop suspends in
     * `withFrameNanos` and has no timeout), the seam demand effect (its debounce is VIRTUAL time),
     * the Paging generation watchers. Service-side work keeps running on real dispatchers —
     * connections, `EventProcessor`, Room — so a probe reading Room still watches rows land while
     * the UI that was supposed to ask for them cannot execute a line. That asymmetry is also why it
     * fails intermittently: it turns on whether the app happened to be parked on a real-time link at
     * the instant the last Compose wait called it idle.
     *
     * So the probe runs on a real dispatcher and the test thread sits in `waitUntil`, producing
     * frames until the probe finishes. This weakens NOTHING:
     *  * the probe is unchanged, and its assertion is still the one that decides the outcome;
     *  * its quiet window and budget stay WALL-CLOCK — `debounce` resolves against the collector's
     *    delay, which is [Dispatchers.Default] here and was `runBlocking`'s event loop before, never
     *    a `TestCoroutineScheduler`;
     *  * [COMPOSE_PUMP_GRACE_MS] keeps the pump strictly longer than the probe, so a real product
     *    stall still fails inside the probe with its snapshot counts intact;
     *  * the condition polls a [kotlinx.coroutines.Deferred] and touches no node, so — unlike a
     *    `performScrollToNode` poll (see `BaseRobot.scrollContainerTo`) — the wait cannot move the
     *    viewport whose demand is the thing under test.
     *
     * Do NOT simplify this back into `runBlocking { … }`. It reads as an equivalent wait and is not.
     */
    private fun <T> awaitWhileComposing(
        description: String,
        probeTimeoutMs: Long,
        probe: suspend () -> T,
    ): T {
        val probeScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        val probed = probeScope.async { probe() }
        return try {
            compose.waitUntil(description, probeTimeoutMs + COMPOSE_PUMP_GRACE_MS) { probed.isCompleted }
            // Completed either way by now, so this rethrows the probe's own AssertionError unchanged.
            runBlocking { probed.await() }
        } finally {
            probeScope.cancel()
        }
    }

    private suspend fun awaitWallClockAfter(serverTime: Long) {
        // IRC read markers are timestamp-only and therefore include every message in the same
        // millisecond. Keep the fixture's unread burst outside that intentionally inclusive tie.
        withTimeout(5_000) {
            while (System.currentTimeMillis() <= serverTime) delay(1)
        }
    }

    private fun io.github.trevarj.motd.data.db.MessageEntity.anchor(): TimelineAnchor = TimelineAnchor(serverTime, id, timelineOrder)

    private fun io.github.trevarj.motd.data.db.MessageEntity.tag(): String = "chat_message_${msgid ?: id}"

    companion object {
        /**
         * The four journeys share one hermetic soju/ergo stack and one channel, so their execution
         * order is load-bearing rather than incidental: `unreadHistory…` seeds ~260 backlog rows
         * that `sendEcho…` then sends and pages against, and the deep-jump steps depend on that
         * depth existing. JUnit's default sorter orders methods by name hashCode, so renaming,
         * adding, or removing a journey silently permutes the sequence and quietly changes what
         * every later journey runs against — the kind of change that surfaces as an unexplained
         * required-gate flake rather than a failing assertion.
         *
         * Per-journey channel isolation would be the stronger fix, but the fixture stack pre-joins
         * a single channel (`FixtureArgs.channel`, also used directly by `FixtureIrcClient`), so
         * deriving a channel per journey would mean new join plumbing on both the app seam and the
         * harness. Pinning the order is the least invasive change that still removes the silent
         * breakage: any permutation fails here, once, with an explicit message.
         */
        private val JOURNEY_ORDER =
            listOf(
                "unreadHistoryEntersAtMarkerAndRemainsCanonical",
                "bootstrappedNavigationSettingsAndBouncerSmoke",
                "sendEchoPersistsVisibleRowAndReconnects",
                "onboardingTrustsEphemeralTlsAndImportsNetwork",
            )

        /** `TestClass` applies the same sorter `BlockJUnit4ClassRunner.computeTestMethods` uses. */
        @BeforeClass
        @JvmStatic
        fun pinJourneyOrder() {
            val actual =
                TestClass(RequiredHeadlessE2eTest::class.java)
                    .getAnnotatedMethods(Test::class.java)
                    .map { it.name }
            assertEquals(
                "required E2E journey order changed: these journeys share one channel and the " +
                    "later ones depend on the backlog the earlier ones seed. Re-pin JOURNEY_ORDER " +
                    "only after confirming the new sequence still satisfies those dependencies.",
                JOURNEY_ORDER,
                actual,
            )
        }
    }
}
