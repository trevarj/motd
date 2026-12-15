package io.github.trevarj.motd.ui.chat

import androidx.lifecycle.Lifecycle
import io.github.trevarj.motd.di.ForegroundBufferTrackerImpl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatForegroundLifecycleGateTest {
    @Test
    fun homeAndResume_clearThenRestoreForegroundState() {
        val transitions = mutableListOf<String>()
        val gate =
            ChatForegroundLifecycleGate(
                onResume = { transitions += "resume" },
                onPause = { transitions += "pause" },
            )

        gate.onEvent(Lifecycle.Event.ON_RESUME)
        gate.onEvent(Lifecycle.Event.ON_PAUSE)
        gate.onEvent(Lifecycle.Event.ON_STOP)
        gate.onEvent(Lifecycle.Event.ON_RESUME)
        gate.dispose()

        assertEquals(listOf("resume", "pause", "resume", "pause"), transitions)
    }

    @Test
    fun latePauseFromTheSameRoomDoesNotClearTheBubbleOwner() {
        val tracker = ForegroundBufferTrackerImpl()
        val main = Any()
        val bubble = Any()

        tracker.set(main, 7L)
        tracker.set(bubble, 7L)
        tracker.set(main, null)

        assertEquals(7L, tracker.foregroundBufferId.value)
        assertFalse(tracker.isOwner(main))
        assertTrue(tracker.isOwner(bubble))

        tracker.set(bubble, null)

        assertNull(tracker.foregroundBufferId.value)
    }

    @Test
    fun coldOpenDoesNotAdvertiseVisibilityAndRetiresWhenChatTakesForeground() {
        val tracker = ForegroundBufferTrackerImpl()
        val activity = Any()
        val chat = Any()

        tracker.setHistoryOpenTarget(activity, 7L)

        assertEquals(7L, tracker.historyOpenTargetId)
        assertNull(tracker.foregroundBufferId.value)

        tracker.set(chat, 8L)

        assertEquals(8L, tracker.foregroundBufferId.value)
        assertNull(tracker.historyOpenTargetId)
    }

    @Test
    fun staleActivityClearCannotRetireNewerColdOpen() {
        val tracker = ForegroundBufferTrackerImpl()
        val oldActivity = Any()
        val newActivity = Any()
        val bubble = Any()

        tracker.set(bubble, 4L)
        tracker.setHistoryOpenTarget(oldActivity, 7L)
        tracker.setHistoryOpenTarget(newActivity, 8L)
        tracker.setHistoryOpenTarget(oldActivity, null)
        tracker.set(bubble, 4L)

        assertEquals(4L, tracker.foregroundBufferId.value)
        assertEquals(8L, tracker.historyOpenTargetId)

        tracker.setHistoryOpenTarget(newActivity, null)

        assertEquals(4L, tracker.foregroundBufferId.value)
        assertNull(tracker.historyOpenTargetId)
    }
}
