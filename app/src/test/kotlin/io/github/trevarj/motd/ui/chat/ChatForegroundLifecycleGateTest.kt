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
}
