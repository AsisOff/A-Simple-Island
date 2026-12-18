package com.liquidcrystal.app.media

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaTransportGuardTest {

    @Test
    fun firstCommandIsSent() {
        assertTrue(shouldSendCommand(null, "toggle", nowMs = 0L))
    }

    @Test
    fun repeatedCommandInsideWindowIsDropped() {
        assertFalse(shouldSendCommand("next" to 1000L, "next", nowMs = 1200L))
    }

    @Test
    fun differentCommandIsSent() {
        assertTrue(shouldSendCommand("next" to 1000L, "toggle", nowMs = 1100L))
    }

    @Test
    fun sameCommandAfterWindowIsSent() {
        assertTrue(shouldSendCommand("next" to 1000L, "next", nowMs = 1300L))
    }
}
