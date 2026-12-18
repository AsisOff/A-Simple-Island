package com.liquidcrystal.app.ui

import android.os.SystemClock
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderColors
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.liquidcrystal.app.media.MediaTransport
import com.liquidcrystal.app.media.TrackSnapshot
import com.liquidcrystal.app.rust.RustBridge
import kotlinx.coroutines.delay
import kotlin.math.abs

/**
 * Position clock: extrapolates between session snapshots while playing and
 * stops ticking when paused. Shared by the app and the island so both advance
 * at the same rate without waking the device more than necessary.
 */
@Composable
fun rememberNowMs(playing: Boolean, periodMs: Long = 200): Long {
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(playing, periodMs) {
        while (playing) {
            now = SystemClock.elapsedRealtime()
            delay(periodMs)
        }
        now = SystemClock.elapsedRealtime()
    }
    return now
}

/**
 * Fraction the seek bar must display.
 *
 * While dragging the finger wins. Right after a seek the requested fraction is
 * kept until the session confirms it: a new snapshot (its update stamp
 * changes) or the live position reaching the target. The live position is the
 * playback position, never the buffered position.
 */
internal fun seekDisplayFraction(
    scrub: Float?,
    pending: Float?,
    pendingStamp: Long,
    live: Float,
    stamp: Long,
): Float {
    if (scrub != null) return scrub.coerceIn(0f, 1f)
    if (pending != null && (pendingStamp == stamp || abs(live - pending) <= 0.01f)) {
        return pending.coerceIn(0f, 1f)
    }
    return live.coerceIn(0f, 1f)
}

/**
 * Seek row shared by the app player card and the island panel: position text,
 * slider and duration. The slider value is always a 0..1 fraction of the
 * duration, so the thumb can never be clamped to the end while dragging.
 */
@Composable
fun SeekBar(
    current: TrackSnapshot,
    nowMs: Long,
    modifier: Modifier = Modifier,
    textColor: Color = MaterialTheme.colorScheme.onSurface,
    colors: SliderColors = SliderDefaults.colors(),
    onUserInteraction: (() -> Unit)? = null,
) {
    val duration = current.durationMs
    val position = current.positionAt(nowMs)
    val live = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    var scrub by remember(current.sessionKey) { mutableStateOf<Float?>(null) }
    var pending by remember(current.sessionKey) { mutableStateOf<Float?>(null) }
    var pendingStamp by remember(current.sessionKey) { mutableLongStateOf(Long.MIN_VALUE) }
    val shown = seekDisplayFraction(scrub, pending, pendingStamp, live, current.lastPositionUpdateElapsedMs)
    val shownPosition = if (duration > 0) (shown * duration).toLong() else position

    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(RustBridge.formatTime(shownPosition), color = textColor, fontSize = 12.sp)
        Slider(
            value = shown,
            onValueChange = {
                if (scrub == null) onUserInteraction?.invoke()
                scrub = it
            },
            onValueChangeFinished = {
                val target = scrub
                if (target != null && duration > 0) {
                    MediaTransport.seekTo(current, (target * duration).toLong())
                    pending = target
                    pendingStamp = current.lastPositionUpdateElapsedMs
                }
                scrub = null
                onUserInteraction?.invoke()
            },
            enabled = current.canSeek && duration > 0,
            colors = colors,
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
        )
        Text(
            if (duration > 0) RustBridge.formatTime(duration) else "--:--",
            color = textColor, fontSize = 12.sp,
        )
    }
}
