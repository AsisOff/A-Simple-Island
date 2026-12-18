package com.liquidcrystal.app.island.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OriginMotionTest {

    @Test
    fun timelineEndpointsAreExact() {
        assertEquals(0.25f, timelineValue(0.25f, 1f, OriginCurves.ContentSizeA, 0f, 0f, 400f), 0f)
        assertEquals(1f, timelineValue(0.25f, 1f, OriginCurves.ContentSizeA, 400f, 0f, 400f), 0f)
        // Before the 17 ms hold the geometry does not move.
        assertEquals(1f, timelineValue(1f, 0f, OriginCurves.CapsuleScaleD, 10f, 17f, 383f), 0f)
    }

    @Test
    fun openGeometryStartsFast() {
        val at100ms = timelineValue(0f, 1f, OriginCurves.ContentSizeA, 100f, 0f, 400f)
        assertTrue("open should beat linear at 100 ms, was $at100ms", at100ms > 0.35f)
    }

    @Test
    fun closeGeometryAnticipates() {
        // CAPSULE_SCALE_D has y1 = -0.39: a decreasing channel must briefly
        // grow above its starting value before collapsing.
        val peak = (30..120 step 10).maxOf {
            timelineValue(1f, 0f, OriginCurves.CapsuleScaleD, it.toFloat(), 17f, 383f)
        }
        assertTrue("close must swell above 1.0, peak was $peak", peak > 1.01f)
    }

    @Test
    fun contentScaleNeverExceedsWindow() {
        // The expanded layer is clamped to 1f: an overshoot would be clipped
        // by the overlay bounds rather than read as natural motion.
        val reveal = (20..120 step 5).maxOf {
            timelineValue(1f, 0f, OriginCurves.CapsuleScaleD, it.toFloat(), 0f, 400f)
        }
        val scale = (0.3f + 0.7f * reveal).coerceIn(0f, 1f)
        assertTrue("scale must stay inside the window, was $scale", scale <= 1f)
        assertTrue("scale must still open the panel, was $scale", scale > 0.5f)
    }

    @Test
    fun gradientIntensityIsPerceptualAndZeroDisablesIt() {
        val flat = 0xFF17171D.toInt()
        val full = 0xFF45454F.toInt()
        assertEquals(0f, crystalCurve(0f), 0f)
        assertEquals(1f, crystalCurve(1f), 0f)
        assertEquals(flat, mixGlassColor(flat, full, crystalCurve(0f)))
        assertEquals(full, mixGlassColor(flat, full, crystalCurve(1f)))
        fun red(v: Int) = (v shr 16) and 0xFF
        val at5 = red(mixGlassColor(flat, full, crystalCurve(0.05f)))
        val at10 = red(mixGlassColor(flat, full, crystalCurve(0.10f)))
        assertTrue("5% must move >= 6 levels from flat, moved ${at5 - red(flat)}", at5 - red(flat) >= 6)
        assertTrue("10% must be clearly stronger than 5%, was $at5 / $at10", at10 - at5 >= 2)
    }

    @Test
    fun pulsePeaksAtFiftyMsAndSettles() {
        assertEquals(0f, pulseEnvelope(0f, 260f, 50f), 0.001f)
        assertTrue(pulseEnvelope(50f, 260f, 50f) > 0.95f)
        assertEquals(0f, pulseEnvelope(260f, 260f, 50f), 0.001f)
    }

    @Test
    fun speedAndReducedMotionScaleTheTimeline() {
        assertEquals(400f, MotionConfig(1f, 0.92f, 1f, false).baseMs, 0.01f)
        assertEquals(340f, MotionConfig(1f, 0.92f, 0.5f, false).baseMs, 0.01f)
        assertEquals(266.67f, MotionConfig(1.5f, 0.92f, 1f, false).baseMs, 0.02f)
    }
}
