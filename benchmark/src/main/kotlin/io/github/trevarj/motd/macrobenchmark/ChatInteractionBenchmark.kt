package io.github.trevarj.motd.macrobenchmark

import android.content.Intent
import android.graphics.Point
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.os.Trace
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityWindowInfo
import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.waitForStableInActiveWindow
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import kotlin.math.ceil

private const val ROOM_A = "#bench-a"
private const val ROOM_B = "#bench-b"
private const val PULSE_NICK = "benchpulse"
private const val ANCHOR_A = "chat-a ready"
private const val ANCHOR_B = "chat-b ready"
private const val TIMELINE = "chat_timeline"
private const val EDITOR = "chat_composer_field"
private const val POLL_MS = 16L
private const val TIMEOUT_MS = 15_000L
private const val LOG_TAG = "MotdChatBench"
private val editor = By.res(EDITOR)
private val chatList = By.res("screen_chat_list")
private val chatBack = By.desc("Back").hasAncestor(By.res("chat_top_app_bar"))
private val messageTag = "chat_message_.+".toPattern()
private val localMessageTag = "chat_message_\\d+".toPattern()
private val retryControls = listOf(By.res("chat_failed_retry"), By.desc("Retry"), By.text("Retry"))
private val deleteControls = listOf(By.res("chat_failed_delete"), By.desc("Delete"), By.text("Delete"))
private val newestFab = By.res("chat_scroll_to_bottom_fab")

private enum class FlightInput { STEADY, DISMISS, SCROLL }

@RunWith(AndroidJUnit4::class)
class ChatBaselineProfile {
    @get:Rule val rule = BaselineProfileRule()

    @Test
    fun firstSend() {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        device.clearFixture()
        val configurator = Configurator.getInstance()
        val idleTimeout = configurator.waitForIdleTimeout
        try {
            configurator.setWaitForIdleTimeout(1_000)
            // Seed outside collection so onboarding and the history replay aren't training journeys.
            val launch = device.executeShellCommand("am start -W -n $TARGET_PACKAGE/io.github.trevarj.motd.MainActivity")
            check(launch.lineSequence().any { it == "Status: ok" }) { "could not launch benchmark fixture: $launch" }
            onboardLocalFixture(device)
            device.openLatestRoom()
            device.prefillRoom()
            rule.collect(
                packageName = TARGET_PACKAGE,
                maxIterations = 5,
                filterPredicate = { it.substringAfter('L').startsWith("io/github/trevarj/motd/") },
            ) {
                ensureLocalFixture()
                device.openLatestRoom()
                device.selectChatLayout("Comfortable")
                device.awaitFlightConnection()
                device.click(editor)
                awaitValue("visible soft keyboard") { true.takeIf { imeIsVisible() } }
                val parent = "bench populated ${UUID.randomUUID()}"
                device.tap(device.stageSend(parent))
                val parentRow = rowWithBody(parent, By.res("chat_message_bench-live-.*".toPattern()))
                device.await(parentRow)
                device.stageReply(parent, parentRow)
                val reply = "bench flight reply ${UUID.randomUUID()}"
                device.tap(device.stageSend(reply))
                val echoed = rowWithBody(reply, By.res("chat_message_bench-live-.*".toPattern()))
                awaitValue("echoed reply with its embedded parent") {
                    device.findObject(echoed)?.findObject(By.res("chat_reply_preview"))?.takeIf {
                        it.text?.contains(parent) == true || it.hasObject(By.text(parent))
                    }
                }
                if (imeIsVisible()) device.key(KeyEvent.KEYCODE_BACK)
                awaitValue("hidden soft keyboard") { true.takeUnless { imeIsVisible() } }
                device.selectChatLayout("Compact")
                device.click(editor)
                awaitValue("visible soft keyboard") { true.takeIf { imeIsVisible() } }
                val compact = "bench flight compact ${UUID.randomUUID()}"
                device.tap(device.stageSend(compact))
                device.key(KeyEvent.KEYCODE_BACK)
                device.await(By.res("chat_message_bench-live-.*".toPattern()).hasDescendant(By.textContains(compact)))
                awaitValue("dismissed soft keyboard") { Unit.takeUnless { imeIsVisible() } }
            }
        } finally {
            configurator.setWaitForIdleTimeout(idleTimeout)
        }
    }
}

@RunWith(AndroidJUnit4::class)
class ChatInteractionBenchmark {
    @get:Rule val rule = MacrobenchmarkRule()

    @Before
    fun clearTargetData() = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).clearFixture()

    @Test
    fun warmChatSwitch() =
        profile(setup = {
            device.openChat(ROOM_A, ANCHOR_A, ANCHOR_B)
            device.backToList()
            device.openChat(ROOM_B, ANCHOR_B, ANCHOR_A)
            device.backToList()
        }) { timings ->
            val a = device.await(chatRow(ROOM_A)).visibleCenter
            timings.observe("chatListToAAnchor") {
                device.tap(a)
                device.awaitAnchor(ANCHOR_A, ANCHOR_B)
            }
            device.backToList()
            val b = device.await(chatRow(ROOM_B)).visibleCenter
            timings.observe("chatListToBAnchor") {
                device.tap(b)
                device.awaitAnchor(ANCHOR_B, ANCHOR_A)
            }
        }

    @Test
    fun firstKeyboardRise() {
        lateinit var field: Point
        profile(setup = {
            killProcess()
            ensureLocalFixture()
            device.openChat(ROOM_A, ANCHOR_A, ANCHOR_B, newest = true)
            field = device.await(By.res(EDITOR).enabled(true).focused(false)).visibleCenter
            check(!imeIsVisible()) { "cold composer must start with the keyboard hidden" }
        }) { timings ->
            val tappedAt = SystemClock.elapsedRealtimeNanos()
            timings.observe("firstKeyboardTapToComposerRise", tappedAt) {
                timings.observe("firstKeyboardTapToImeWindow", tappedAt) {
                    device.tap(field)
                    awaitValue("visible soft keyboard") { true.takeIf { imeIsVisible() } }
                }
                awaitValue("focused editor moving above the keyboard") {
                    Unit.takeIf {
                        device
                            .findObject(By.res(EDITOR).focused(true))
                            ?.visibleCenter
                            ?.y
                            ?.let { it < field.y } == true
                    }
                }
            }
        }
    }

    @Test
    fun typePlainText() =
        profile(setup = { device.prepareEditor() }) { timings ->
            var expected = ""
            for ((key, letter) in listOf(KeyEvent.KEYCODE_K to 'k', KeyEvent.KEYCODE_E to 'e', KeyEvent.KEYCODE_Y to 'y', KeyEvent.KEYCODE_S to 's')) {
                expected += letter
                timings.observe("plainKeyToEditorText") {
                    device.key(key)
                    device.await(By.res(EDITOR).text(expected))
                }
            }
        }

    @Test
    fun typeNickAutocomplete() =
        profile(setup = {
            device.prepareEditor()
            device.setText(editor, "@")
            device.key(KeyEvent.KEYCODE_MOVE_END)
        }) { timings ->
            timings.observe("nickKeysToEditorText") {
                for (key in listOf(KeyEvent.KEYCODE_B, KeyEvent.KEYCODE_E, KeyEvent.KEYCODE_N, KeyEvent.KEYCODE_C, KeyEvent.KEYCODE_H, KeyEvent.KEYCODE_A)) {
                    device.key(key)
                }
                device.await(By.res(EDITOR).text("@bencha"))
            }
            val popup = By.Window.pkg(TARGET_PACKAGE).focused(false)
            val nick = By.text("benchalice")
            val labeledRow = By.text("benchalice").clickable(true).enabled(true)
            val rowWithLabel = By.clickable(true).enabled(true).hasDescendant(nick)
            val pick =
                awaitValue("visible benchalice autocomplete suggestion") {
                    // The non-focusable Compose popup has a separate root and does not inherit activity test tags.
                    device.findWindows(popup).firstNotNullOfOrNull { window ->
                        val row =
                            if (window.hasObject(editor)) {
                                null
                            } else {
                                window.findObject(labeledRow) ?: window.findObject(rowWithLabel)
                            }
                        row?.visibleBounds?.takeUnless { it.isEmpty }?.let { Point(it.centerX(), it.centerY()) }
                    }
                }
            timings.observe("nickPickToCompletedText") {
                device.tap(pick)
                device.await(By.res(EDITOR).text("benchalice: "))
            }
        }

    @Test
    fun replaceMultilineThenEdit() =
        profile(setup = { device.prepareEditor() }) { timings ->
            val text =
                (1..12).joinToString("\n") { "Line $it: This draft has enough text to wrap at normal phone widths." } +
                    "\nEdit the final lin"
            val field = device.await(editor)
            // Accessibility ACTION_SET_TEXT, not paste, keyboard input, or clipboard latency.
            timings.observe("accessibilityReplaceToMultilineText") {
                field.text = text
                device.await(By.res(EDITOR).text(text))
            }
            device.key(KeyEvent.KEYCODE_MOVE_END, KeyEvent.META_CTRL_ON)
            timings.observe("multilineKeyToEditorText") {
                device.key(KeyEvent.KEYCODE_E)
                device.await(By.res(EDITOR).text("${text}e"))
            }
        }

    @Test
    fun scrollDuringPresenceWave() {
        val mode = InstrumentationRegistry.getArguments().getString("presenceMode") ?: "active"
        val trigger =
            when (mode) {
                "active" -> "churn"
                "quiet" -> "quiet"
                else -> error("presenceMode must be active or quiet")
            }
        val phase = "presence${mode.replaceFirstChar { it.uppercase() }}"
        var queryOpened = false
        lateinit var send: Point
        lateinit var start: BySelector
        lateinit var done: BySelector
        lateinit var viewport: Rect
        profile(setup = {
            device.openLatestRoom()
            if (!queryOpened) {
                device.tap(device.stageSend("/query $PULSE_NICK"))
                device.awaitChatTitle(PULSE_NICK)
                // /query pushes a detail onto the phone's back stack above #bench-a.
                device.click(chatBack)
                device.awaitChatTitle(ROOM_A)
            } else {
                val reset = "bench pulse reset ${UUID.randomUUID()}"
                device.tap(device.stageSend(reset))
                device.await(rowWithBody(reset, By.res("chat_message_bench-live-.*".toPattern())))
            }
            device.backToList()
            device.await(pulseBadge("offline"))
            queryOpened = true
            device.openLatestRoom()
            val token = UUID.randomUUID().toString()
            start = pulseMarker("start", token)
            done = pulseMarker("done", token)
            send = device.stageSend("bench pulse $trigger $token")
            viewport = device.await(By.res(TIMELINE)).visibleBounds
            viewport.top = maxOf(viewport.top, device.await(By.res("chat_top_app_bar")).visibleBounds.bottom)
            viewport.bottom = minOf(viewport.bottom, device.await(By.res("chat_bottom_host")).visibleBounds.top)
            check(!viewport.isEmpty && !device.hasObject(newestFab) && !imeIsVisible()) {
                "presence scroll must start at newest with an unobscured timeline"
            }
        }) { timings ->
            device.tap(send)
            device.await(start)
            val timelineRows = By.res(messageTag).hasAncestor(By.res(TIMELINE))
            val startingRows = device.findObjects(timelineRows).map { it.resourceName }.toSet()
            check(!device.hasObject(done)) { "fixture wave ended before the scroll began" }
            timings.observe("${phase}ScrollToOlderRows") {
                val x = viewport.centerX()
                val halfTravel = viewport.height() * 30 / 100
                check(device.swipe(x, viewport.centerY() - halfTravel, x, viewport.centerY() + halfTravel, 18)) {
                    "could not inject the presence scroll gesture"
                }
                device.settleWindow()
                check(device.hasObject(newestFab) && device.findObjects(timelineRows).any { it.resourceName !in startingRows }) {
                    "presence gesture did not reveal older rows"
                }
            }
            // Both traces include the same return to newest and to the list; the scroll observation
            // excludes these controls. The unique fixture marker follows the last scheduled tick.
            device.jumpToNewestIfNeeded()
            device.await(done)
            device.backToList()
            device.await(pulseBadge(if (mode == "active") "online" else "offline"))
        }
    }

    @Test
    fun openEmbeddedReplyParent() {
        lateinit var preview: Point
        val parent = "chat_message_bench-a-parent"
        val child = "chat_message_bench-a-reply"
        profile(setup = {
            device.openChat(ROOM_A, ANCHOR_A, ANCHOR_B, newest = true)
            device.await(rowWithBody("embedded reply body", By.res(child)))
            val selector = By.res("chat_reply_preview").hasAncestor(By.res(child)).clickable(true)
            preview =
                awaitValue("resolved embedded parent preview") {
                    device.findObject(selector)?.takeIf { it.text?.contains("embedded parent body") == true || it.hasObject(By.text("embedded parent body")) }
                }.visibleCenter
            check(!device.hasObject(By.res(parent))) { "fixture parent must start outside the newest viewport" }
        }) { timings ->
            timings.observe("replyPreviewTapToParentRow") {
                device.tap(preview)
                device.await(rowWithBody("embedded parent body", By.res(parent)))
            }
            device.settleWindow(requireStableScreenshot = true)
            device.await(By.res(parent))
        }
    }

    @Test
    fun sendWhileDismissingKeyboard() = flight("Two-line", FlightInput.DISMISS)

    @Test
    fun sendTwoLineSteady() = flight("Two-line", FlightInput.STEADY)

    @Test
    fun sendTwoLineScroll() = flight("Two-line", FlightInput.SCROLL)

    @Test
    fun sendCompactSteady() = flight("Compact", FlightInput.STEADY)

    @Test
    fun sendCompactDismiss() = flight("Compact", FlightInput.DISMISS)

    @Test
    fun sendCompactScroll() = flight("Compact", FlightInput.SCROLL)

    @Test
    fun sendComfortableSteady() = flight("Comfortable", FlightInput.STEADY)

    @Test
    fun sendComfortablePopulatedSteady() = populatedSend("Comfortable")

    @Test
    fun sendCompactPopulatedSteady() = populatedSend("Compact")

    @Test
    fun sendTwoLinePopulatedSteady() = populatedSend("Two-line")

    @Test
    fun firstSendComfortablePopulatedSteady() = populatedSend("Comfortable", firstInProcess = true)

    private fun populatedSend(
        layout: String,
        firstInProcess: Boolean = false,
    ) {
        val journey = "send${layout.replace("-", "")}PopulatedSteady"
        val phase = if (firstInProcess) "first${journey.replaceFirstChar { it.uppercase() }}" else journey
        lateinit var payload: String
        lateinit var body: BySelector
        lateinit var send: Point
        lateinit var rows: BySelector
        lateinit var echoed: BySelector
        var prefilled = false
        profile(setup = {
            if (!prefilled) {
                device.openLatestRoom()
                device.prefillRoom()
                device.backToList()
                prefilled = true
            }
            if (firstInProcess) {
                // Keep the populated database, not the process that replayed history or sent last time.
                killProcess()
                ensureLocalFixture()
            }
            device.openLatestRoom()
            device.selectChatLayout(layout)
            device.awaitFlightConnection()
            device.click(editor)
            awaitValue("visible soft keyboard") { true.takeIf { imeIsVisible() } }
            payload = "bench populated ${UUID.randomUUID()}"
            body = By.textContains(payload)
            rows = By.res(messageTag).hasAncestor(By.res(TIMELINE)).hasDescendant(body)
            echoed = By.res("chat_message_bench-live-.*".toPattern()).hasAncestor(By.res(TIMELINE)).hasDescendant(body)
            send = device.stageSend(payload)
            check(!device.hasObject(rows) && !device.hasObject(newestFab)) { "send must start at newest with a fresh payload" }
        }) { timings ->
            val tappedAt = SystemClock.elapsedRealtimeNanos()
            timings.observe("${phase}ToEchoedRow", tappedAt) {
                timings.observe("${phase}ToPendingBody", tappedAt) {
                    device.tap(send)
                    awaitValue("one visible pending body for $payload before fixture echo") {
                        val row = device.findObjects(rows).singleOrNull() ?: return@awaitValue null
                        val tag = row.resourceName
                        check(!tag.startsWith("chat_message_bench-live-")) { "echo arrived before pending $payload was observed" }
                        true.takeIf {
                            localMessageTag.matcher(tag).matches() &&
                                (layout == "Two-line" || row.hasObject(By.desc("Sending…"))) &&
                                row.findObject(body)?.visibleBounds?.isEmpty == false
                        }
                    }
                }
                awaitValue("visible echoed body for $payload") {
                    val bodyNode = device.findObject(echoed)?.findObject(body)
                    true.takeIf { bodyNode?.visibleBounds?.isEmpty == false }
                }
            }
            device.settleWindow()
            val row = device.findObjects(rows).singleOrNull()
            check(
                row != null && row.resourceName.startsWith("chat_message_bench-live-") &&
                    row.findObject(body)?.visibleBounds?.isEmpty == false,
            ) {
                "send must settle to one visible echoed row for $payload"
            }
            check(imeIsVisible() && !device.hasObject(newestFab)) { "send must keep the keyboard open at newest" }
        }
    }

    @Test
    fun sendComfortableDismiss() = flight("Comfortable", FlightInput.DISMISS)

    @Test
    fun sendComfortableScroll() = flight("Comfortable", FlightInput.SCROLL)

    @Test
    fun sendComfortableReplySteady() = flight("Comfortable", FlightInput.STEADY, reply = true)

    private fun flight(
        layout: String,
        input: FlightInput,
        reply: Boolean = false,
    ) {
        lateinit var payload: String
        lateinit var send: Point
        lateinit var parent: String
        lateinit var rows: BySelector
        lateinit var echoed: BySelector
        val phase = "send${layout.replace("-", "")}${if (reply) "Reply" else ""}${input.name.lowercase().replaceFirstChar { it.uppercase() }}"
        lateinit var viewport: Rect
        var startingRows = emptySet<String>()
        var previousScrollEcho: (UiDevice.() -> Unit)? = null
        var reopenForFinalCheck: (() -> UiDevice)? = null
        profile(setup = {
            device.openLatestRoom()
            previousScrollEcho?.invoke(device)
            device.selectChatLayout(layout)
            device.awaitFlightConnection()
            if (reply) {
                // Give every iteration a visible, non-nested parent even after earlier sends fill the viewport.
                parent = "bench parent ${UUID.randomUUID()}"
                device.tap(device.stageSend(parent))
                val parentRow = rowWithBody(parent, By.res("chat_message_bench-live-.*".toPattern()))
                device.await(parentRow)
                device.stageReply(parent, parentRow)
            }
            device.click(editor)
            awaitValue("visible soft keyboard") { true.takeIf { imeIsVisible() } }
            payload = "bench flight ${UUID.randomUUID().toString().take(8)} outgoing message"
            val body = By.textContains(payload) // Compact combines the sender and body in one paragraph.
            rows = By.res(messageTag).hasAncestor(By.res(TIMELINE)).hasDescendant(body)
            echoed = By.res("chat_message_bench-live-.*".toPattern()).hasAncestor(By.res(TIMELINE)).hasDescendant(body)
            if (input == FlightInput.SCROLL) {
                previousScrollEcho = {
                    await(echoed)
                    check(findObjects(rows).size == 1) { "interrupted send must leave one echoed row" }
                }
                reopenForFinalCheck = {
                    ensureLocalFixture()
                    device.openLatestRoom()
                    device
                }
            }
            send = device.stageSend(payload)
            check(!device.hasObject(newestFab)) { "flight must start at newest" }
            if (input == FlightInput.SCROLL) {
                viewport = device.await(By.res(TIMELINE)).visibleBounds
                viewport.top = maxOf(viewport.top, device.await(By.res("chat_top_app_bar")).visibleBounds.bottom)
                viewport.bottom = minOf(viewport.bottom, device.await(By.res("chat_bottom_host")).visibleBounds.top)
                check(!viewport.isEmpty) { "no unobscured timeline above the keyboard" }
                startingRows = device.findObjects(By.res(messageTag)).map { it.resourceName }.toSet()
            }
        }) { timings ->
            if (input == FlightInput.SCROLL) {
                timings.observe("${phase}ToHistory") {
                    device.tap(send)
                    val x = viewport.centerX()
                    val travel = viewport.height() * 35 / 100
                    check(device.swipe(x, viewport.centerY() - travel, x, viewport.centerY() + travel, 14))
                    device.await(newestFab)
                    // Outlast the fixture's 350 ms echo before accepting a history landing.
                    device.settleWindow(stableIntervalMs = 1_000)
                    check(device.hasObject(newestFab) && !device.hasObject(rows)) { "send pulled the reader back to newest" }
                    check(device.findObjects(By.res(messageTag)).any { it.resourceName !in startingRows }) { "gesture did not reveal older rows" }
                }
            } else {
                val observation = if (layout == "Two-line" && input == FlightInput.DISMISS) "sendAndDismissToEchoedRow" else "${phase}ToEchoedRow"
                timings.observe(observation) {
                    device.tap(send)
                    if (input == FlightInput.DISMISS) device.key(KeyEvent.KEYCODE_BACK)
                    awaitValue("expected keyboard state and echoed $payload") {
                        true.takeIf { imeIsVisible() == (input == FlightInput.STEADY) && device.hasObject(echoed) }
                    }
                }
                val row = device.findObjects(rows).singleOrNull()
                check(row?.resourceName?.startsWith("chat_message_bench-live-") == true) {
                    "send must leave one echoed row in the timeline"
                }
                if (reply) {
                    awaitValue("echoed row with its embedded parent") {
                        device.findObject(echoed)?.findObject(By.res("chat_reply_preview"))?.takeIf {
                            it.text?.contains(parent) == true || it.hasObject(By.text(parent))
                        }
                    }
                }
                check(!device.hasObject(newestFab)) { "sending moved the reader off the newest edge" }
            }
        }
        // Verify offscreen delivery on the next setup (or after the last trace), not by timing a jump to newest.
        reopenForFinalCheck?.let { previousScrollEcho?.invoke(it()) }
    }

    @Test
    fun sendToFailedControls() {
        lateinit var payload: String
        lateinit var send: Point
        profile(setup = {
            device.openLatestRoom()
            payload = failPayload()
            send = device.stageSend(payload)
        }) { timings ->
            timings.observe("sendTapToFailedControls") {
                device.tap(send)
                device.failedControl(payload, retryControls)
                device.failedControl(payload, deleteControls)
            }
        }
    }

    @Test
    fun retryFailedSend() {
        lateinit var payload: String
        lateinit var localTag: String
        lateinit var retry: Point
        lateinit var deliveredTag: String
        profile(setup = {
            device.openLatestRoom()
            payload = failPayload()
            deliveredTag = retryEchoTag(payload)
            device.failSend(payload)
            localTag = device.await(rowWithBody(payload, By.res(localMessageTag))).resourceName
            retry = device.failedControl(payload, retryControls).visibleCenter
        }) { timings ->
            timings.observe<UiObject2>("retryTapToPendingRow") {
                device.tap(retry)
                awaitValue("same local row pending after Retry") {
                    device
                        .findObjects(rowWithBody(payload))
                        .singleOrNull()
                        ?.takeIf { it.resourceName == localTag && it.hasObject(By.desc("Sending…")) }
                }
            }
            device.await(rowWithBody(payload, By.res(deliveredTag)))
            device.settleWindow()
            check(device.findObjects(rowWithBody(payload)).singleOrNull()?.resourceName == deliveredTag) {
                "retry must settle to a single promoted row for $payload"
            }
            check(!device.hasObject(newestFab)) { "retry confirmation moved a following reader off the newest edge" }
        }
    }

    @Test
    fun deleteFailedSend() {
        lateinit var survivor: String
        lateinit var payload: String
        lateinit var delete: Point
        profile(setup = {
            device.openLatestRoom()
            survivor = failPayload()
            payload = failPayload()
            device.failSend(survivor)
            device.failSend(payload)
            device.await(rowWithBody(survivor))
            delete = device.failedControl(payload, deleteControls).visibleCenter
        }) { timings ->
            val confirmButton = By.res("chat_failed_delete_confirm")
            val removed = rowWithBody(payload)
            timings.observe("deleteTapToConfirmation") {
                device.tap(delete)
                device.await(confirmButton)
            }
            device.await(removed)
            val confirm = device.await(confirmButton).visibleCenter
            timings.observe("confirmTapToRowRemoval") {
                device.tap(confirm)
                awaitValue("failed row removed after confirmation") {
                    true.takeIf {
                        device.hasObject(By.res(TIMELINE)) && !device.hasObject(confirmButton) && !device.hasObject(removed)
                    }
                }
            }
            device.settleWindow()
            check(!device.hasObject(removed)) { "deleted row reappeared after the timeline settled" }
            device.failedControl(survivor, deleteControls)
        }
    }

    private fun profile(
        setup: MacrobenchmarkScope.() -> Unit,
        measure: MacrobenchmarkScope.(Observations) -> Unit,
    ) {
        val mode = InstrumentationRegistry.getArguments().getString("compilationMode") ?: "baseline"
        val compilation =
            when (mode) {
                "baseline" -> CompilationMode.Partial(BaselineProfileMode.Require, warmupIterations = 0)
                "aot" -> CompilationMode.Full()
                else -> error("compilationMode must be baseline or aot")
            }
        val timings = Observations()
        val configurator = Configurator.getInstance()
        val idleTimeout = configurator.waitForIdleTimeout
        try {
            rule.measureRepeated(
                packageName = TARGET_PACKAGE,
                metrics = listOf(FrameTimingMetric()),
                compilationMode = compilation,
                startupMode = null,
                iterations = BenchmarkFixture.intArg("iterations", 10),
                setupBlock = {
                    configurator.setWaitForIdleTimeout(1_000)
                    ensureLocalFixture()
                    setup()
                    device.settleWindow()
                    // Do not add an accessibility-idle wait to each measured observation.
                    configurator.setWaitForIdleTimeout(0)
                },
            ) {
                measure(timings)
                device.settleWindow()
            }
        } finally {
            configurator.setWaitForIdleTimeout(idleTimeout)
        }
        timings.report(mode)
    }
}

private class Observations {
    private val samples = mutableMapOf<String, MutableList<Double>>()

    fun <T> observe(
        phase: String,
        startedAt: Long = 0L,
        action: () -> T,
    ): T {
        // Test-process trace markers are best-effort; FrameTimingMetric and presented frames come
        // from the target's Perfetto track, not these accessibility timestamps.
        Trace.beginSection("motdBench.$phase")
        val start = if (startedAt == 0L) SystemClock.elapsedRealtimeNanos() else startedAt
        try {
            val result = action()
            val elapsedMs = (SystemClock.elapsedRealtimeNanos() - start) / 1_000_000.0
            samples.getOrPut(phase) { mutableListOf() }.add(elapsedMs)
            return result
        } finally {
            Trace.endSection()
        }
    }

    fun report(mode: String) {
        val lines =
            samples.map { (phase, values) ->
                val sorted = values.sorted()
                val median = (sorted[(sorted.size - 1) / 2] + sorted[sorted.size / 2]) / 2
                val p95 = sorted[ceil(sorted.size * 0.95).toInt() - 1]
                String.format(Locale.ROOT, "%s %s semanticObservedMs: n=%d median=%.2f p95=%.2f", mode, phase, sorted.size, median, p95)
            }
        lines.forEach { Log.i(LOG_TAG, it) }
        InstrumentationRegistry.getInstrumentation().sendStatus(
            2,
            Bundle().apply { putString("stream", "\n${lines.joinToString("\n")}\n") },
        )
    }
}

private fun UiDevice.clearFixture() {
    val result = executeShellCommand("pm clear $TARGET_PACKAGE").trim()
    check(result == "Success") { "pm clear $TARGET_PACKAGE failed: $result" }
    if (Build.VERSION.SDK_INT >= 33) executeShellCommand("pm grant $TARGET_PACKAGE android.permission.POST_NOTIFICATIONS")
}

private fun MacrobenchmarkScope.ensureLocalFixture() {
    if (Build.VERSION.SDK_INT >= 33) device.executeShellCommand("pm grant $TARGET_PACKAGE android.permission.POST_NOTIFICATIONS")
    startActivityAndWait { it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK) }
    onboardLocalFixture(device)
}

private fun onboardLocalFixture(device: UiDevice) {
    with(device) {
        val forward = By.res("onboarding_forward_button").enabled(true)
        val needsOnboarding =
            awaitValue("onboarding or the chat list") {
                when {
                    hasObject(chatList) -> false
                    hasObject(forward) -> true
                    else -> null
                }
            }
        if (needsOnboarding) {
            click(forward)
            click(By.res("onboarding_choice_network"))
            click(forward)
            setText(By.res("network_host_field"), "127.0.0.1")
            await(By.res("network_host_field").text("127.0.0.1"))
            click(By.checkable(true).checked(true))
            // Toggling TLS rewrites the port. Observe that update before setting the fixture port.
            await(By.res("network_port_field").text("6667"))
            setText(By.res("network_port_field"), "17668")
            await(By.res("network_port_field").text("17668"))
            setText(By.res("network_nick_field"), "motdbench")
            awaitValue("populated plaintext loopback fixture form") {
                true.takeIf {
                    hasObject(By.res("network_nick_field").text("motdbench")) &&
                        hasObject(By.res("network_port_field").text("17668")) &&
                        hasObject(By.res("network_host_field").text("127.0.0.1")) &&
                        hasObject(By.checkable(true).checked(false))
                }
            }
            click(forward)
            await(By.text("Authentication"))
            click(forward)
            click(By.text("Connect anyway"))
            try {
                await(By.text("Connected as motdbench"))
            } catch (error: IllegalStateException) {
                val labels = listOf("Failed", "Registering…", "Connecting…", "Starting…")
                val state = labels.firstOrNull { hasObject(By.text(it)) } ?: "no fixture status"
                throw IllegalStateException("loopback onboarding did not register motdbench: $state", error)
            }
            tap(onboardingForward("Next"))
            tap(onboardingForward("Finish"))
            await(chatList)
            joinChat(ROOM_A, ANCHOR_A, ANCHOR_B)
            joinChat(ROOM_B, ANCHOR_B, ANCHOR_A)
        }
        await(chatRow(ROOM_A))
        await(chatRow(ROOM_B))
    }
}

private fun UiDevice.onboardingForward(label: String): Point =
    awaitValue("enabled onboarding $label") {
        val forward = By.res("onboarding_forward_button").enabled(true)
        val button =
            findObject(forward.hasDescendant(By.text(label)))
                ?: findObject(By.res("onboarding_forward_button").enabled(true).text(label))
        button?.visibleCenter
    }

private fun chatRow(room: String) = By.res("chatlist_row_\\d+".toPattern()).hasDescendant(By.text(room))

private fun pulseBadge(state: String) = By.res("chatlist_presence_$state").hasAncestor(chatRow(PULSE_NICK))

private fun pulseMarker(
    phase: String,
    token: String,
) = rowWithBody("bench pulse $phase $token", By.res("chat_message_bench-pulse-$phase-$token"))

private fun timelineText(text: String) = By.text(text).hasAncestor(By.res(TIMELINE))

private fun rowWithBody(
    text: String,
    selector: BySelector = By.res(messageTag),
): BySelector = selector.hasAncestor(By.res(TIMELINE)).hasDescendant(By.text(text))

private fun UiDevice.awaitAnchor(
    own: String,
    other: String,
) {
    awaitValue("$own in the timeline without stale $other or the entry veil") {
        true.takeIf { hasObject(timelineText(own)) && !hasObject(timelineText(other)) && !hasObject(By.res("chat_entry_veil")) }
    }
}

private fun UiDevice.joinChat(
    room: String,
    own: String,
    other: String,
) {
    click(By.res("chatlist_new_conversation"))
    val input =
        awaitValue("channel input") {
            findObject(By.res("new_conversation_input").enabled(true)) ?: findObject(By.clazz("android.widget.EditText").enabled(true))
        }
    input.text = room
    val submit =
        awaitValue("enabled Join channel submit button") {
            findObject(By.res("new_conversation_submit").enabled(true))
                ?: findObjects(By.text("Join channel").enabled(true)).maxByOrNull { it.visibleCenter.y }
        }
    tap(submit.visibleCenter)
    val needsJump =
        awaitValue("$own or the return-to-newest action after entry") {
            when {
                hasObject(By.res("chat_entry_veil")) -> null
                hasObject(timelineText(own)) -> false
                hasObject(newestFab) -> true
                else -> null
            }
        }
    if (needsJump) jumpToNewestIfNeeded()
    awaitAnchor(own, other)
    backToList()
}

private fun UiDevice.openChat(
    room: String,
    own: String,
    other: String,
    newest: Boolean = false,
) {
    click(chatRow(room))
    if (newest) {
        awaitValue("anchor or return-to-newest action") {
            true.takeIf { hasObject(timelineText(own)) || hasObject(newestFab) }
        }
        jumpToNewestIfNeeded()
    }
    awaitAnchor(own, other)
}

private fun UiDevice.openLatestRoom() {
    click(chatRow(ROOM_A))
    // Earlier iterations leave real rows in the timeline and can push the original seed offscreen.
    awaitChatTitle(ROOM_A)
    awaitValue("fixture timeline after entry") {
        true.takeIf { hasObject(By.res(TIMELINE)) && !hasObject(By.res("chat_entry_veil")) }
    }
    jumpToNewestIfNeeded()
}

private fun UiDevice.awaitChatTitle(title: String) {
    awaitValue("$title chat title") {
        findObject(By.res("chat_title").text(title)) ?: findObject(By.text(title).hasAncestor(By.res("chat_title")))
    }
}

private fun UiDevice.jumpToNewestIfNeeded() {
    findObject(newestFab)?.longClick() ?: return
    awaitValue("newest edge after the bottom jump") { true.takeUnless { hasObject(newestFab) } }
}

private fun UiDevice.backToList() {
    click(chatBack)
    awaitValue("chat list after leaving the timeline") { true.takeIf { hasObject(chatList) && !hasObject(By.res(TIMELINE)) } }
}

private fun imeIsVisible(): Boolean {
    val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
    return automation.windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
}

private fun UiDevice.prepareEditor() {
    openChat(ROOM_A, ANCHOR_A, ANCHOR_B, newest = true)
    click(editor)
    awaitValue("focused editor and visible soft keyboard") { true.takeIf { hasObject(By.res(EDITOR).focused(true)) && imeIsVisible() } }
    await(editor).text = ""
}

private fun UiDevice.selectChatLayout(layout: String) {
    val effective = By.res("chat_layout_effective_${layout.lowercase().replace('-', '_')}")
    if (!hasObject(effective)) {
        click(By.res("chat_overflow"))
        click(By.res("chat_layout_menu"))
        click(By.text(layout))
        key(KeyEvent.KEYCODE_BACK)
        await(effective)
    }
}

private fun UiDevice.awaitFlightConnection() {
    val connecting = By.text("Connecting…|Registering…|Disconnected".toPattern()).hasAncestor(By.res("chat_top_app_bar"))
    awaitValue("connection ready") { true.takeUnless { hasObject(connecting) } }
}

private fun UiDevice.prefillRoom() {
    selectChatLayout("Comfortable")
    awaitFlightConnection()
    val marker = "bench populate ${UUID.randomUUID()}"
    val markerRow = rowWithBody(marker, By.res("chat_message_bench-prefill-\\d+-\\d+-\\d+".toPattern()))
    tap(stageSend(marker))
    val tag = awaitValue("retained history prefill echo", timeoutMs = 90_000L) { findObject(markerRow)?.resourceName }
    Log.i(LOG_TAG, "Retained fixture prefill acknowledged: $tag")
}

private fun UiDevice.stageReply(
    parent: String,
    parentRow: BySelector,
) {
    settleWindow()
    // Stay clear of system edges and travel beyond the resisted 56dp reply threshold.
    val bounds = await(parentRow).visibleBounds
    val y = await(timelineText(parent)).visibleCenter.y
    check(swipe(bounds.left + bounds.width() / 4, y, bounds.right - bounds.width() / 8, y, 18)) { "could not inject the reply gesture" }
    await(By.desc("Cancel reply"))
}

private fun UiDevice.stageSend(payload: String): Point {
    setText(editor, payload)
    settleWindow()
    val send = By.res("chat_composer_send").enabled(true)
    return awaitValue("settled Send button") { findObject(send)?.visibleCenter }
}

private fun UiDevice.failSend(payload: String) {
    tap(stageSend(payload))
    failedControl(payload, deleteControls)
}

private fun UiDevice.failedControl(
    payload: String,
    selectors: List<BySelector>,
): UiObject2 =
    awaitValue("failed control $selectors for $payload") {
        val body = findObject(timelineText(payload)) ?: return@awaitValue null
        val bottom = body.visibleBounds.bottom
        // Failure actions are siblings, not children of the message-tagged bubble. The unique
        // payload is newest; take the nearest enabled failure action below that body.
        val timeline = findObject(By.res(TIMELINE)) ?: return@awaitValue null
        selectors.firstNotNullOfOrNull { selector ->
            timeline
                .findObjects(selector)
                .filter { it.isEnabled && it.visibleCenter.y >= bottom }
                .minByOrNull { it.visibleCenter.y }
        }
    }

private fun failPayload() = "0 bench fail ${UUID.randomUUID().toString().take(8)}"

private fun retryEchoTag(payload: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray(Charsets.UTF_8))
    return "chat_message_bench-retry-${digest.take(8).joinToString("") { "%02x".format(it) }}"
}

private fun UiDevice.settleWindow(
    requireStableScreenshot: Boolean = false,
    stableIntervalMs: Long = 200,
) {
    val stable =
        waitForStableInActiveWindow(
            stableTimeoutMs = 3_000,
            stableIntervalMs = stableIntervalMs,
            stablePollIntervalMs = 50,
            requireStableScreenshot = requireStableScreenshot,
        )
    check(!stable.isTimeout) { "accessibility window did not settle" }
}

private fun UiDevice.key(
    code: Int,
    meta: Int = 0,
) {
    check(pressKeyCode(code, meta)) { "could not inject key $code" }
}

private fun UiDevice.tap(point: Point) {
    check(click(point.x, point.y)) { "could not inject tap at $point" }
}

private fun UiDevice.click(selector: BySelector) = tap(awaitValue(selector.toString()) { findObject(selector)?.visibleCenter })

private fun UiDevice.setText(
    selector: BySelector,
    text: String,
) {
    awaitValue(selector.toString()) {
        findObject(selector)?.let {
            it.text = text
        }
    }
}

private fun UiDevice.await(selector: BySelector): UiObject2 = awaitValue(selector.toString()) { findObject(selector) }

private inline fun <T : Any> awaitValue(
    description: String,
    timeoutMs: Long = TIMEOUT_MS,
    find: () -> T?,
): T {
    val deadline = SystemClock.uptimeMillis() + timeoutMs
    do {
        try {
            find()?.let { return it }
        } catch (_: StaleObjectException) {
            // Compose replaced a node during observation; re-query the window on the next poll.
        }
        SystemClock.sleep(POLL_MS)
    } while (SystemClock.uptimeMillis() < deadline)
    error("Timed out waiting for $description; this is a UI observation, not a frame-present timeout")
}
