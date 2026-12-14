package io.github.trevarj.motd.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class WaveformScrubberTest {
    @Test
    fun `voice speed cycles through compact player options`() {
        assertEquals(1.5f, nextVoiceSpeed(1f))
        assertEquals(2f, nextVoiceSpeed(1.5f))
        assertEquals(1f, nextVoiceSpeed(2f))
    }
}
