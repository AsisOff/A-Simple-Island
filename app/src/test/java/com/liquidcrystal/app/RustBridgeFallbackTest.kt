package com.liquidcrystal.app

import com.liquidcrystal.app.rust.RustBridge
import org.junit.Assert.assertEquals
import org.junit.Test

class RustBridgeFallbackTest {
    @Test fun timeFormats() {
        assertEquals("0:00", RustBridge.formatTime(0))
        assertEquals("1:05", RustBridge.formatTime(65_000))
        assertEquals("1:01:01", RustBridge.formatTime(3_661_000))
    }

    @Test fun permilleClamps() {
        assertEquals(500, RustBridge.progressPermille(500, 1000))
        assertEquals(1000, RustBridge.progressPermille(2000, 1000))
        assertEquals(0, RustBridge.progressPermille(10, -1))
    }

    @Test fun playingBeatsPaused() {
        val scores = intArrayOf(
            RustBridge.sessionScore(2, 0, 0),
            RustBridge.sessionScore(3, 1000, 0),
        )
        assertEquals(1, RustBridge.pickBest(scores, -1))
    }
}
