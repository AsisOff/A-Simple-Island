package com.liquidcrystal.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppearanceTest {

    @Test
    fun pureBlackKeepsExactBlackBackground() {
        val s = crystalScheme(null, 0xFF22D3EE.toInt(), dark = true, pureBlack = true)
        assertEquals(0xFF000000.toInt(), s.background)
    }

    @Test
    fun withoutSeedsTheManualAccentIsUsed() {
        val manual = 0xFF22D3EE.toInt()
        val s = crystalScheme(null, manual, dark = true, pureBlack = false)
        assertEquals(readableAccent(manual, true), s.primary)
        assertEquals(0xFF0A0A0C.toInt(), s.background)
    }

    @Test
    fun darkAccentIsLiftedOnDarkBackground() {
        val accent = 0xFF101020.toInt()
        val fixed = readableAccent(accent, true)
        assertTrue("luma ${luma(fixed)}", luma(fixed) >= 0.45f - 1e-3f)
        assertTrue(luma(fixed) > luma(accent))
    }

    @Test
    fun onPrimaryContrastsWithPrimary() {
        intArrayOf(0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0xFF22D3EE.toInt(), 0xFFFF00FF.toInt())
            .forEach { seed ->
                val s = crystalScheme(intArrayOf(seed), seed, dark = true, pureBlack = false)
                val lighter = maxOf(luma(s.primary), luma(s.onPrimary))
                val darker = minOf(luma(s.primary), luma(s.onPrimary))
                assertTrue("contrast for seed $seed: $lighter / $darker", (lighter + 0.05f) / (darker + 0.05f) >= 4f)
            }
    }

    @Test
    fun schemeTintsSurfacesAndKeepsTextReadable() {
        val s = crystalScheme(intArrayOf(0xFFB03030.toInt()), 0, dark = true, pureBlack = false)
        assertNotEquals(0xFF141419.toInt(), s.surface)
        assertTrue(luma(s.onSurface) > 0.8f)
        assertTrue(luma(s.background) < 0.1f)
    }
}
