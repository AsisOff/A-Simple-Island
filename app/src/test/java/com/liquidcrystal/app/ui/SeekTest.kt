package com.liquidcrystal.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class SeekTest {

    private fun shown(scrub: Float?, pending: Float?, pendingStamp: Long, live: Float, stamp: Long) =
        seekDisplayFraction(scrub, pending, pendingStamp, live, stamp)

    @Test
    fun draggingShowsTheFingerNotTheLivePosition() {
        assertEquals(0.30f, shown(0.30f, null, -1, 0.90f, 10), 1e-6f)
        // A position update mid-drag must not overwrite the finger.
        assertEquals(0.30f, shown(0.30f, null, -1, 0.95f, 11), 1e-6f)
    }

    @Test
    fun requestedSeekIsKeptUntilTheSessionConfirmsIt() {
        // Released at 80 %: the stale live position (20 %) must not snap back.
        assertEquals(0.80f, shown(null, 0.80f, 10, 0.20f, 10), 1e-6f)
        // A new snapshot (stamp changed) hands control back to the live value.
        assertEquals(0.85f, shown(null, 0.80f, 10, 0.85f, 11), 1e-6f)
    }

    @Test
    fun pendingClearsWhenLiveReachesTheTargetWithoutANewSnapshot() {
        // Same stamp, live position caught up: no reason to hold the target.
        assertEquals(0.80f, shown(null, 0.80f, 10, 0.795f, 11), 1e-6f)
        // Same stamp but far away (seek not applied yet): still the target.
        assertEquals(0.80f, shown(null, 0.80f, 10, 0.20f, 10), 1e-6f)
    }

    @Test
    fun valuesAreClampedToTheTrack() {
        assertEquals(1f, shown(1.5f, null, -1, 0f, 10), 1e-6f)
        assertEquals(0f, shown(-0.2f, null, -1, 0f, 10), 1e-6f)
        assertEquals(1f, shown(null, null, -1, 1.7f, 10), 1e-6f)
    }

    @Test
    fun nearTheEndIsRepresentedExactlyNotAsFullTrack() {
        assertEquals(0.98f, shown(0.98f, null, -1, 0.1f, 10), 1e-6f)
    }

    @Test
    fun noDragNoPendingFollowsLive() {
        assertEquals(0.42f, shown(null, null, -1, 0.42f, 10), 1e-6f)
    }
}
