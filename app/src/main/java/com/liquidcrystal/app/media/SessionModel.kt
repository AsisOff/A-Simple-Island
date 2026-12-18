package com.liquidcrystal.app.media

import android.graphics.Bitmap
import android.media.session.PlaybackState
import com.liquidcrystal.app.rust.RustBridge
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Immutable snapshot of one media session, published to island + main UI. */
data class TrackSnapshot(
    val sessionKey: String = "",
    val packageName: String = "",
    val appLabel: String = "",
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val durationMs: Long = -1,
    val lastPositionMs: Long = 0,
    val lastPositionUpdateElapsedMs: Long = 0,
    val playbackState: Int = PlaybackState.STATE_NONE,
    val playbackSpeed: Float = 0f,
    val actions: Long = 0,
    val artwork: Bitmap? = null,
    val hasArtwork: Boolean = false,
) {
    val isPlaying: Boolean get() = playbackState == PlaybackState.STATE_PLAYING
    val isBuffering: Boolean get() = playbackState == PlaybackState.STATE_BUFFERING

    fun positionAt(nowElapsedMs: Long): Long {
        if (lastPositionUpdateElapsedMs <= 0L) return lastPositionMs
        var pos = lastPositionMs
        if (isPlaying && playbackSpeed > 0f) {
            val delta = ((nowElapsedMs - lastPositionUpdateElapsedMs).coerceAtLeast(0) * playbackSpeed).toLong()
            pos += delta
        }
        if (durationMs > 0) pos = pos.coerceIn(0, durationMs)
        return pos.coerceAtLeast(0)
    }

    val canPlay: Boolean get() = actions and PlaybackState.ACTION_PLAY != 0L
    val canPause: Boolean get() = actions and PlaybackState.ACTION_PAUSE != 0L
    val canSkipNext: Boolean get() = actions and PlaybackState.ACTION_SKIP_TO_NEXT != 0L
    val canSkipPrevious: Boolean get() = actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS != 0L
    val canSeek: Boolean get() = actions and PlaybackState.ACTION_SEEK_TO != 0L
    val canPlayPause: Boolean get() = canPlay || canPause
}

/** One selectable player app: installed media app and/or live session owner. */
data class PlayerApp(
    val packageName: String,
    val label: String,
    val icon: Bitmap? = null,
    val hasSession: Boolean = false,
)

data class IslandUiState(
    val current: TrackSnapshot? = null,
    val alternatives: List<TrackSnapshot> = emptyList(),
    val lastSeenPackages: List<String> = emptyList(),
    val players: List<PlayerApp> = emptyList(),
)

/**
 * Whether a discovered session should be shown/selectable.
 *
 * ASI's own LocalPlaybackService session exists while idle (STATE_NONE): it is
 * only a player when the app is actually playing its own content. External
 * sessions that are stopped/erroring are not "active" either.
 */
internal fun isDisplayableSession(pkg: String, ownPackage: String, state: Int): Boolean {
    if (state == PlaybackState.STATE_NONE || state == PlaybackState.STATE_STOPPED || state == PlaybackState.STATE_ERROR) {
        return false
    }
    if (pkg == ownPackage) {
        return state == PlaybackState.STATE_PLAYING ||
            state == PlaybackState.STATE_PAUSED ||
            state == PlaybackState.STATE_BUFFERING ||
            state == PlaybackState.STATE_CONNECTING
    }
    return true
}

/**
 * Index into [packages]/[scores] of the session to display.
 *
 * A manual selection ([pinned]) is strict: only that package's sessions
 * compete, and a missing session means "none" (-1). Falling back to another
 * app here would silently hijack the user's choice.
 */
internal fun pickSession(packages: List<String>, scores: IntArray, pinned: String): Int {
    if (packages.isEmpty() || scores.size != packages.size) return -1
    if (pinned.isBlank()) return RustBridge.pickBest(scores, -1)
    val candidates = packages.indices.filter { packages[it] == pinned }
    if (candidates.isEmpty()) return -1
    val sub = IntArray(candidates.size) { scores[candidates[it]] }
    val best = RustBridge.pickBest(sub, -1)
    return if (best in sub.indices) candidates[best] else candidates.first()
}

/**
 * Whether a transport command should be sent: a repeated command within
 * [windowMs] is an accidental double tap on a slow player, not intent.
 * Seeks are always sent (each is an intentional drag release).
 */
internal fun shouldSendCommand(last: Pair<String, Long>?, command: String, nowMs: Long, windowMs: Long = 250L): Boolean =
    command == "seek" || last == null || last.first != command || nowMs - last.second >= windowMs

/** Process-wide holder patched by the NotificationListenerService. */
object SessionStore {
    private val _state = MutableStateFlow(IslandUiState())
    val state: StateFlow<IslandUiState> = _state.asStateFlow()

    fun publish(value: IslandUiState) {
        _state.value = value
    }
}
