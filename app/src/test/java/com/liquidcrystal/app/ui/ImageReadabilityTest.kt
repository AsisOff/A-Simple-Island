package com.liquidcrystal.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageReadabilityTest {

    @Test
    fun bandsSeparateBrightAndDarkHalves() {
        val dark = 0xFF000000.toInt()
        val light = 0xFFFFFFFF.toInt()
        // 2x4 image, top half black, bottom half white.
        val pixels = intArrayOf(dark, dark, dark, dark, light, light, light, light)
        val bands = bandLuminance(pixels, 2, 4, 2)
        assertEquals(0f, bands[0], 1e-4f)
        assertEquals(1f, bands[1], 1e-4f)
    }

    @Test
    fun percentileIsNotDilutedByTheMean() {
        // 7 black pixels + 3 white ones: the median is still black, p80 sees white.
        val pixels = IntArray(10) { if (it >= 7) 0xFFFFFFFF.toInt() else 0xFF000000.toInt() }
        assertEquals(0f, bandLuminance(pixels, 10, 1, 1, percentile = 0.5f)[0], 1e-4f)
        assertEquals(1f, bandLuminance(pixels, 10, 1, 1, percentile = 0.8f)[0], 1e-4f)
    }

    @Test
    fun opacityAndDarkenCompositeIntoEffectiveLuma() {
        assertEquals(0.9f, effectiveImageLuma(0.9f, 1f, 0f, 0.03f), 1e-4f)
        assertEquals(0.03f, effectiveImageLuma(0.9f, 0f, 0f, 0.03f), 1e-4f)
        assertEquals(0.45f, effectiveImageLuma(0.9f, 1f, 0.5f, 0.03f), 1e-4f)
    }

    @Test
    fun readableBandsNeedNoScrim() {
        // Dark photo under light-on-dark text.
        assertEquals(0f, requiredScrimAlpha(0.05f, 0.95f, 0.02f), 1e-4f)
    }

    @Test
    fun scrimBringsTextToTheContrastTarget() {
        val combos = listOf(
            Triple(0.9f, 0.95f, 0.02f), // bright photo, dark theme
            Triple(0.5f, 0.95f, 0.02f), // mid photo, dark theme
            Triple(0.1f, 0.05f, 0.95f), // dark photo, light theme
            Triple(0.6f, 0.05f, 0.95f), // mid-bright photo, light theme
        )
        for ((band, text, scrim) in combos) {
            val a = requiredScrimAlpha(band, text, scrim)
            assertTrue("expected a scrim for band=$band", a > 0f)
            val backdrop = band + (scrim - band) * a
            val shownText = 0.9f * text + 0.1f * backdrop
            assertTrue(
                "contrast for band=$band alpha=$a",
                contrastRatio(shownText, backdrop) >= 4.5f - 1e-3f,
            )
        }
    }

    @Test
    fun scrimIsBoundedWhenTheTargetIsUnreachable() {
        assertEquals(0.92f, requiredScrimAlpha(1f, 1f, 1f), 1e-4f)
    }
}
