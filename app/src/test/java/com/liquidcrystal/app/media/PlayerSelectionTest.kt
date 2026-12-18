package com.liquidcrystal.app.media

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerSelectionTest {

    @Test
    fun manualSelectionBeatsHigherScore() {
        // scores: app A playing (1000), app B paused (100) but manually chosen
        val pkgs = listOf("a.app", "b.app")
        val scores = intArrayOf(1000, 100)
        assertEquals(1, pickSession(pkgs, scores, pinned = "b.app"))
    }

    @Test
    fun manualSelectionWithoutSessionDoesNotFallBack() {
        // Pinned app has no live session: must not silently switch to another app.
        val pkgs = listOf("a.app")
        val scores = intArrayOf(1000)
        assertEquals(-1, pickSession(pkgs, scores, pinned = "missing.app"))
    }

    @Test
    fun automaticPicksHighestScore() {
        val pkgs = listOf("a.app", "b.app", "c.app")
        val scores = intArrayOf(100, 1000, 500)
        assertEquals(1, pickSession(pkgs, scores, pinned = ""))
    }

    @Test
    fun pinnedPicksBestAmongItsOwnSessions() {
        val pkgs = listOf("a.app", "b.app", "b.app")
        val scores = intArrayOf(1000, 100, 900)
        assertEquals(2, pickSession(pkgs, scores, pinned = "b.app"))
    }

    @Test
    fun emptyInputsReturnNone() {
        assertEquals(-1, pickSession(emptyList(), IntArray(0), pinned = ""))
        assertEquals(-1, pickSession(emptyList(), IntArray(0), pinned = "a.app"))
        assertEquals(-1, pickSession(listOf("a.app"), intArrayOf(), pinned = ""))
    }

    @Test
    fun ownIdleSessionIsExcluded() {
        // Media3 publishes the own session while idle: not a player yet.
        assertEquals(
            false,
            isDisplayableSession("com.aspil", "com.aspil", android.media.session.PlaybackState.STATE_NONE),
        )
    }

    @Test
    fun ownContentIsDisplayedWhilePlayingOrPaused() {
        val playing = android.media.session.PlaybackState.STATE_PLAYING
        val paused = android.media.session.PlaybackState.STATE_PAUSED
        assertEquals(true, isDisplayableSession("com.aspil", "com.aspil", playing))
        assertEquals(true, isDisplayableSession("com.aspil", "com.aspil", paused))
    }

    @Test
    fun ownStoppedSessionIsExcluded() {
        assertEquals(
            false,
            isDisplayableSession("com.aspil", "com.aspil", android.media.session.PlaybackState.STATE_STOPPED),
        )
    }

    @Test
    fun externalSessionsAreDisplayedUnlessDead() {
        val paused = android.media.session.PlaybackState.STATE_PAUSED
        val stopped = android.media.session.PlaybackState.STATE_STOPPED
        val none = android.media.session.PlaybackState.STATE_NONE
        assertEquals(true, isDisplayableSession("com.metrolist.music", "com.aspil", paused))
        assertEquals(false, isDisplayableSession("com.metrolist.music", "com.aspil", stopped))
        assertEquals(false, isDisplayableSession("com.metrolist.music", "com.aspil", none))
    }
}
