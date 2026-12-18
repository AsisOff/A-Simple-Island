package com.liquidcrystal.app.island

import android.graphics.Bitmap
import android.media.session.PlaybackState
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.WindowInsets
import android.view.WindowManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.liquidcrystal.app.R
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.palette.graphics.Palette
import com.liquidcrystal.app.data.Prefs
import com.liquidcrystal.app.exclusion.GameVideoExclusion
import com.liquidcrystal.app.island.motion.GlassStyle
import com.liquidcrystal.app.island.motion.IslandPose
import com.liquidcrystal.app.island.motion.MotionConfig
import com.liquidcrystal.app.island.motion.OriginMorphLayout
import com.liquidcrystal.app.island.motion.OriginMotionController
import com.liquidcrystal.app.media.MediaSessionListener
import com.liquidcrystal.app.media.MediaTransport
import com.liquidcrystal.app.media.PlayerApp
import com.liquidcrystal.app.media.SessionStore
import com.liquidcrystal.app.media.TrackSnapshot
import com.liquidcrystal.app.media.selectPlayer
import com.liquidcrystal.app.ui.IslandTokens
import com.liquidcrystal.app.ui.SeekBar
import com.liquidcrystal.app.ui.rememberNowMs
import com.liquidcrystal.app.ui.NextGlyph
import com.liquidcrystal.app.ui.PauseGlyph
import com.liquidcrystal.app.ui.PlayGlyph
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private enum class IslandMode { HIDDEN, COMPACT, EXPANDED, PAUSED_GRACE }

private class TrackHolder {
    var value: TrackSnapshot? = null
}

@Composable
fun IslandContent(
    prefs: Prefs,
    fallbackAccent: Color,
    onOpenMain: () -> Unit,
) {
    // Live settings: any preference write invalidates this composition (§6.1).
    prefs.changeTick.value
    val context = LocalContext.current
    LaunchedEffect(prefs.changeTick.value) {
        val need = prefs.detectGameVideo || prefs.hiddenPackages.isNotEmpty()
        if (need) GameVideoExclusion.start(context) else GameVideoExclusion.stop()
    }
    val ui by SessionStore.state.collectAsState()
    val current = ui.current
    var expanded by remember { mutableStateOf(false) }
    var selectorOpen by remember { mutableStateOf(false) }
    // Any interaction (tap or slider drag) restarts the auto-collapse timer.
    var lastInteractionNs by remember { mutableLongStateOf(0L) }
    // Touch response: tiny compression (0.99) while pressed, spring back on release.
    val pressScale = remember { Animatable(1f) }
    // Keep the last track visible while the close animation runs.
    val trackHolder = remember { TrackHolder() }
    if (current != null) trackHolder.value = current
    val shown = current ?: trackHolder.value

    // One owner for every morph property: no AnimatedContent, no per-mode
    // animatables. Interruptions are captured by the controller itself.
    val controller = remember { OriginMotionController() }

    val nowMs = rememberNowMs(current?.isPlaying == true)

    val accent = rememberAccent(shown, prefs, fallbackAccent)
    val scale = prefs.islandScale.coerceIn(0.8f, 1.3f)
    val motionScale = prefs.animationScale.coerceIn(0f, 1f)
    val fgApp by GameVideoExclusion.foreground
    val excludedByForeground = GameVideoExclusion.isExcluded(fgApp)
    LaunchedEffect(excludedByForeground) {
        if (excludedByForeground) expanded = false
    }

    // Smart states (v2.2): HIDDEN / COMPACT / EXPANDED / PAUSED_GRACE with grace periods.
    // The live session drives the state; the held track only keeps pixels on
    // screen while the close animation runs.
    val targetMode = when {
        excludedByForeground -> IslandMode.HIDDEN
        current == null -> IslandMode.HIDDEN
        current.playbackState == PlaybackState.STATE_PLAYING ->
            if (expanded || prefs.autoExpandOnPlayback) IslandMode.EXPANDED else IslandMode.COMPACT
        // Expansion is a user-interaction state, not a playback state: a paused
        // session with an open panel stays expanded; only a collapsed paused
        // session enters the grace countdown before hiding.
        current.playbackState == PlaybackState.STATE_PAUSED ->
            if (expanded) IslandMode.EXPANDED else IslandMode.PAUSED_GRACE
        current.playbackState == PlaybackState.STATE_BUFFERING -> IslandMode.COMPACT
        else -> IslandMode.HIDDEN
    }
    var mode by remember { mutableStateOf(IslandMode.HIDDEN) }
    val setMode: (IslandMode) -> Unit = { mode = it }
    // playbackState is a key: a stale buffering/paused snapshot must not fire
    // the grace timeout after the session already resumed.
    LaunchedEffect(
        targetMode,
        current?.sessionKey,
        current?.playbackState,
        prefs.pausedGraceSec,
        prefs.bufferingGraceSec,
    ) {
        setMode(targetMode)
        if (targetMode != IslandMode.EXPANDED) selectorOpen = false
        val graceMs = when (mode) {
            IslandMode.PAUSED_GRACE -> (prefs.pausedGraceSec * 1000).toLong()
            IslandMode.COMPACT ->
                if (current?.playbackState == PlaybackState.STATE_BUFFERING) (prefs.bufferingGraceSec * 1000).toLong() else 0L
            else -> 0L
        }
        if (graceMs > 0) {
            delay(graceMs)
            when {
                mode == IslandMode.PAUSED_GRACE && current?.playbackState == PlaybackState.STATE_PAUSED ->
                    setMode(IslandMode.HIDDEN)
                mode == IslandMode.COMPACT && current?.playbackState == PlaybackState.STATE_BUFFERING ->
                    setMode(IslandMode.HIDDEN)
            }
        }
    }
    LaunchedEffect(mode, prefs.autoCollapseSec, lastInteractionNs) {
        if (mode == IslandMode.EXPANDED) {
            delay((prefs.autoCollapseSec * 1000).toLong())
            if (mode == IslandMode.EXPANDED) {
                setMode(IslandMode.COMPACT)
                expanded = false
                selectorOpen = false
            }
        }
    }

    val targetPose = when (mode) {
        IslandMode.HIDDEN -> IslandPose.HIDDEN
        IslandMode.EXPANDED -> IslandPose.EXPANDED
        else -> IslandPose.COMPACT
    }
    LaunchedEffect(targetPose, motionScale <= 0f) {
        controller.animateTo(
            target = targetPose,
            config = MotionConfig(
                speed = prefs.effectiveMotionSpeed,
                damping = prefs.effectiveMotionDamping,
                motionScale = motionScale,
                useSpring = prefs.experimentalSpring,
            ),
        )
    }

    if (shown == null) return

    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    // Real available area (insets + cutout in the current rotation), not just
    // screenWidthDp: recomposed on rotation/density change without a restart.
    val area = remember(configuration) {
        val wm = context.getSystemService(WindowManager::class.java)
        val metrics = wm?.currentWindowMetrics
        val bounds = metrics?.bounds
        var left = 0
        var right = 0
        var top = 0
        var bottom = 0
        if (bounds != null && Build.VERSION.SDK_INT >= 30) {
            val insets = metrics!!.windowInsets.getInsets(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
            )
            left = insets.left; right = insets.right
            top = insets.top; bottom = insets.bottom
        } else {
            top = context.resources.getIdentifier("status_bar_height", "dimen", "android")
                .let { if (it != 0) context.resources.getDimensionPixelSize(it) else 0 }
        }
        val w = (bounds?.width() ?: (configuration.screenWidthDp * density.density).toInt()) - left - right
        val h = (bounds?.height() ?: (configuration.screenHeightDp * density.density).toInt()) - top - bottom
        Pair(w.coerceAtLeast(0), h.coerceAtLeast(0))
    }
    val sideMarginPx = with(density) { 12.dp.toPx() }
    val expandedWidthPx = minOf(
        with(density) { (IslandTokens.expandedMaxWidth * scale).toPx() },
        area.first - 2f * sideMarginPx,
    ).roundToInt().coerceAtLeast(160)
    val expandedWidth = with(density) { expandedWidthPx.toDp() }
    // The window is anchored below the safe top and grows downward; cap the
    // card so a short landscape viewport can never push it off screen.
    val maxExpandedHeightPx = (area.second - prefs.topMarginDp * density.density - sideMarginPx)
        .roundToInt().coerceAtLeast(160)
    val cameraMode = prefs.cameraIslandMode
    val glassStyle = remember(
        accent,
        prefs.crystalTransparency,
        prefs.crystalIntensity,
        prefs.reflectionIntensity,
        prefs.edgeBrightness,
        prefs.cornerRadiusDp,
        cameraMode,
        density,
    ) {
        with(density) {
            GlassStyle(
                accent = accent.toArgb(),
                transparency = prefs.crystalTransparency,
                intensity = prefs.crystalIntensity,
                reflection = prefs.reflectionIntensity,
                edge = prefs.edgeBrightness,
                expandedRadiusPx = prefs.cornerRadiusDp.dp.toPx(),
                sheenCompactPx = 18.dp.toPx(),
                sheenExpandedPx = 64.dp.toPx(),
                washHeightPx = 28.dp.toPx(),
                strokePx = 1.dp.toPx(),
                cameraMode = cameraMode,
            )
        }
    }
    val cutoutGapPx = remember(cameraMode, configuration) { if (cameraMode) cameraCutoutWidthPx(context) else 0 }
    val cutoutGapDp = with(density) { cutoutGapPx.toDp() }

    val openSelector: () -> Unit = {
        selectorOpen = true
        expanded = true
        lastInteractionNs = SystemClock.elapsedRealtimeNanos()
        if (prefs.vibrations) vibrate(context)
    }
    val touch: () -> Unit = { lastInteractionNs = SystemClock.elapsedRealtimeNanos() }

    Box(
        Modifier
            .then(if (cameraMode) Modifier.padding(bottom = 14.dp, start = 10.dp, end = 10.dp) else Modifier)
            .pointerInput(mode) {
                detectTapGestures(
                    onPress = {
                        if (motionScale > 0f) {
                            pressScale.animateTo(0.99f, tween(durationMillis = 60))
                        }
                        tryAwaitRelease()
                        pressScale.animateTo(
                            1f,
                            spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMedium),
                        )
                    },
                    // Accessible alternative to the swipe: long-press opens the picker.
                    onLongPress = {
                        if (mode == IslandMode.COMPACT || mode == IslandMode.EXPANDED) openSelector()
                    },
                    onTap = {
                        when (mode) {
                            IslandMode.HIDDEN -> onOpenMain()
                            else -> {
                                expanded = !expanded
                                if (!expanded) selectorOpen = false
                                lastInteractionNs = SystemClock.elapsedRealtimeNanos()
                                if (prefs.vibrations) vibrate(context)
                            }
                        }
                    },
                )
            }
            .pointerInput(mode) {
                // Downward swipe on the compact capsule opens the player panel.
                // COMPACT only: expanded owns horizontal seek drags and vertical scroll.
                if (mode != IslandMode.COMPACT) return@pointerInput
                val threshold = 28.dp.toPx()
                var dragged = 0f
                detectVerticalDragGestures(
                    onDragStart = { dragged = 0f },
                    onDragCancel = { dragged = 0f },
                    onDragEnd = {
                        if (dragged > threshold) openSelector()
                        dragged = 0f
                    },
                ) { change, dy ->
                    dragged += dy
                    if (dragged > 8f) change.consume() // don't consume tiny moves; keeps taps clean
                }
            },
    ) {
        Box(
            Modifier.graphicsLayer {
                scaleX = pressScale.value
                scaleY = pressScale.value
            },
        ) {
            OriginMorphLayout(
                controller = controller,
                style = glassStyle,
                expandedWidth = expandedWidth,
                maxExpandedHeightPx = maxExpandedHeightPx,
                compactContent = { CompactPill(shown, accent, prefs, scale, cutoutGapDp) },
                expandedContent = {
                    ExpandedCard(
                        current = shown,
                        alternatives = ui.alternatives,
                        players = ui.players,
                        selectedPackage = prefs.pinnedPackage,
                        selectorOpen = selectorOpen,
                        onOpenSelector = openSelector,
                        onCloseSelector = {
                            selectorOpen = false
                            lastInteractionNs = SystemClock.elapsedRealtimeNanos()
                        },
                        onPickPlayer = { picked ->
                            val hasSession = picked?.hasSession == true
                            selectPlayer(context, prefs, picked?.packageName, hasSession)
                            selectorOpen = false
                            if (picked != null && !hasSession) expanded = false
                            lastInteractionNs = SystemClock.elapsedRealtimeNanos()
                        },
                        accent = accent,
                        prefs = prefs,
                        scale = scale,
                        nowMs = nowMs,
                        onOpenMain = onOpenMain,
                        onInteraction = touch,
                        topInsetDp = if (cameraMode) with(density) { cameraCutoutHeightPx(context).toDp() } else 0.dp,
                    )
                },
            )
        }
    }
}

private fun vibrate(context: android.content.Context) {
    runCatching {
        val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= 31) {
            (context.getSystemService(VibratorManager::class.java))?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Vibrator::class.java)
        }
        vibrator?.vibrate(VibrationEffect.createOneShot(8, VibrationEffect.DEFAULT_AMPLITUDE))
    }
}

private fun cameraCutoutWidthPx(context: android.content.Context): Int {
    val wm = context.getSystemService(WindowManager::class.java) ?: return 0
    val rect = if (Build.VERSION.SDK_INT >= 30) {
        wm.currentWindowMetrics.windowInsets.displayCutout?.boundingRects?.firstOrNull { it.top <= 200 }
    } else {
        @Suppress("DEPRECATION") wm.defaultDisplay?.cutout?.boundingRects?.firstOrNull { it.top <= 200 }
    } ?: return 0
    return rect.width().coerceAtLeast(0)
}

private fun cameraCutoutHeightPx(context: android.content.Context): Int {
    val wm = context.getSystemService(WindowManager::class.java) ?: return 0
    val rect = if (Build.VERSION.SDK_INT >= 30) {
        wm.currentWindowMetrics.windowInsets.displayCutout?.boundingRects?.firstOrNull { it.top <= 200 }
    } else {
        @Suppress("DEPRECATION") wm.defaultDisplay?.cutout?.boundingRects?.firstOrNull { it.top <= 200 }
    } ?: return 0
    return rect.bottom.coerceAtLeast(0)
}


@Composable
private fun rememberAccent(current: TrackSnapshot?, prefs: Prefs, fallback: Color): Color {
    val art = current?.artwork
    val accent by produceState(
        initialValue = fallback,
        art,
        prefs.adaptToArtwork,
        fallback,
    ) {
        value = withContext(Dispatchers.Default) { accentFor(art, prefs, fallback) }
    }
    return accent
}

private fun accentFor(art: Bitmap?, prefs: Prefs, fallback: Color): Color {
    if (!prefs.adaptToArtwork || art == null) return fallback
    // Dynamic colors from the artwork: AndroidX Palette picks a coherent
    // vibrant/muted combination; the accent is the vibrant color.
    val palette = runCatching { Palette.generate(art) }.getOrNull()
    val vibrant = palette?.vibrantSwatch
    return if (vibrant != null) Color(vibrant.rgb) else fallback
}

@Composable
private fun CompactPill(current: TrackSnapshot, accent: Color, prefs: Prefs, scale: Float, cutoutGapDp: Dp = 0.dp) {
    val screenMax = (LocalConfiguration.current.screenWidthDp - 20).dp
    Row(
        Modifier
            .widthIn(min = IslandTokens.compactMinWidth * scale, max = screenMax)
            .padding(horizontal = (12 * scale).dp, vertical = (6 * scale).dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ArtThumb(current.artwork, accent, IslandTokens.compactArtSize * scale)
        Spacer(Modifier.width(8.dp))
        if (cutoutGapDp > 0.dp) {
            Text(
                current.title.ifBlank { stringResource(R.string.unknown_title) },
                color = Color.White, fontSize = (13 * scale).sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = (64 * scale).dp),
            )
            Spacer(Modifier.width(cutoutGapDp + 10.dp))
            Equalizer(current.isPlaying, prefs.animationScale > 0f, accent)
            Spacer(Modifier.width(4.dp))
            if (current.isPlaying) PauseGlyph((16 * scale).dp, Color.White) else PlayGlyph((16 * scale).dp, Color.White)
        } else {
            Text(
                current.title.ifBlank { stringResource(R.string.unknown_title) },
                color = Color.White, fontSize = (13 * scale).sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = (110 * scale).dp),
            )
            Spacer(Modifier.width(6.dp))
            Equalizer(current.isPlaying, prefs.animationScale > 0f, accent)
            Spacer(Modifier.width(4.dp))
            if (current.isPlaying) PauseGlyph((16 * scale).dp, Color.White) else PlayGlyph((16 * scale).dp, Color.White)
        }
    }
}

@Composable
private fun ExpandedCard(
    current: TrackSnapshot,
    alternatives: List<TrackSnapshot>,
    players: List<PlayerApp>,
    selectedPackage: String,
    selectorOpen: Boolean,
    onOpenSelector: () -> Unit,
    onCloseSelector: () -> Unit,
    onPickPlayer: (PlayerApp?) -> Unit,
    accent: Color,
    prefs: Prefs,
    scale: Float,
    nowMs: Long,
    onOpenMain: () -> Unit,
    onInteraction: () -> Unit,
    topInsetDp: Dp = 0.dp,
) {
    val context = LocalContext.current

    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
    ) {
        if (topInsetDp > 0.dp) Spacer(Modifier.height(topInsetDp))
        if (selectorOpen) {
            PlayerPicker(players, selectedPackage, accent, onCloseSelector, onPickPlayer)
            return@Column
        }
        // Header (track identity animates on track change)
        Row(verticalAlignment = Alignment.CenterVertically) {
            ArtThumb(current.artwork, accent, IslandTokens.expandedArtSize * scale)
            Spacer(Modifier.width(12.dp))
            AnimatedContent(
                targetState = Triple(current.title, current.artist, current.album),
                transitionSpec = {
                    val fadeSpec = spring<Float>(dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow)
                    val offsetSpec = spring<androidx.compose.ui.unit.IntOffset>(dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow)
                    (fadeIn(fadeSpec) + slideInVertically(offsetSpec) { it / 3 })
                        .togetherWith(fadeOut(fadeSpec) + slideOutVertically(offsetSpec) { -it / 3 })
                },
                modifier = Modifier.weight(1f),
                label = "track-change",
            ) { (title, artist, album) ->
                Column {
                    Text(
                        title.ifBlank { stringResource(R.string.unknown_title) },
                        color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    if (artist.isNotBlank()) {
                        Text(artist, color = Color.White.copy(alpha = 0.88f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(
                        listOf(album, current.appLabel.ifBlank { current.packageName })
                            .filter { it.isNotBlank() }.joinToString(" · "),
                        color = Color.White.copy(alpha = 0.68f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Equalizer(current.isPlaying, prefs.animationScale > 0f, accent)
        }

        // Seek: fraction of the duration; the finger wins while dragging and
        // the requested position is kept until the session confirms it.
        SeekBar(
            current = current,
            nowMs = nowMs,
            textColor = Color.White,
            onUserInteraction = onInteraction,
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = accent,
                inactiveTrackColor = Color.White.copy(alpha = 0.35f),
                disabledThumbColor = Color.White.copy(alpha = 0.4f),
                disabledActiveTrackColor = Color.White.copy(alpha = 0.4f),
                disabledInactiveTrackColor = Color.White.copy(alpha = 0.2f),
            ),
        )

        // Transport
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val dimmed = Color.White.copy(alpha = 0.45f)
            PressIconButton(onClick = { MediaTransport.previous(current) }, enabled = current.canSkipPrevious) {
                NextGlyph(30.dp, if (current.canSkipPrevious) Color.White else dimmed, previous = true)
            }
            PressIconButton(onClick = { MediaTransport.togglePlayPause(current) }, enabled = current.canPlayPause) {
                Box(
                    Modifier
                        .size(62.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = if (current.canPlayPause) 0.22f else 0.10f))
                        .border(1.dp, Color.White.copy(alpha = 0.45f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (current.isPlaying) PauseGlyph(30.dp, Color.White) else PlayGlyph(30.dp, Color.White)
                }
            }
            PressIconButton(onClick = { MediaTransport.next(current) }, enabled = current.canSkipNext) {
                NextGlyph(30.dp, if (current.canSkipNext) Color.White else dimmed)
            }
        }

        if (alternatives.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                alternatives.forEach { alt ->
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.28f))
                            .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(50))
                            .clickable {
                                prefs.pinnedPackage = alt.packageName
                                MediaSessionListener.instance?.refreshNow()
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(
                            alt.appLabel.ifBlank { alt.packageName },
                            color = Color.White, fontSize = 12.sp, maxLines = 1,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                stringResource(R.string.island_open_source_app),
                color = Color.White.copy(alpha = 0.92f), fontSize = 12.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable(role = Role.Button) {
                        val intent = context.packageManager.getLaunchIntentForPackage(current.packageName)
                        if (intent != null) {
                            intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                            runCatching { context.startActivity(intent) }.onFailure { onOpenMain() }
                        } else onOpenMain()
                    }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
            Spacer(Modifier.weight(1f))
            Text(
                stringResource(R.string.choose_player),
                color = Color.White.copy(alpha = 0.92f), fontSize = 12.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable(role = Role.Button) { onOpenSelector() }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun PlayerPicker(
    players: List<PlayerApp>,
    selectedPackage: String,
    accent: Color,
    onClose: () -> Unit,
    onPick: (PlayerApp?) -> Unit,
) {
    val closeLabel = stringResource(R.string.close)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(
            stringResource(R.string.players_title),
            color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onClose, modifier = Modifier.semantics { contentDescription = closeLabel }) {
            Text("×", color = Color.White, fontSize = 22.sp)
        }
    }
    PickerRow(
        icon = null,
        glyph = "↺",
        label = stringResource(R.string.player_auto),
        active = false,
        selected = selectedPackage.isBlank(),
        accent = accent,
        onClick = { onPick(null) },
    )
    Spacer(Modifier.height(6.dp))
    players.forEach { player ->
        PickerRow(
            icon = player.icon,
            glyph = null,
            label = player.label,
            active = player.hasSession,
            selected = player.packageName == selectedPackage,
            accent = accent,
            onClick = { onPick(player) },
        )
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
private fun PickerRow(
    icon: Bitmap?,
    glyph: String?,
    label: String,
    active: Boolean,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.07f))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(30.dp).clip(RoundedCornerShape(9.dp)).background(Color.White.copy(alpha = 0.10f)),
            contentAlignment = Alignment.Center,
        ) {
            if (icon != null) {
                Image(
                    icon.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(30.dp),
                )
            } else {
                Text(glyph ?: "♪", color = Color.White, fontSize = 15.sp)
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                label,
                color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (active) {
                Text(stringResource(R.string.player_active), color = accent, fontSize = 10.sp)
            }
        }
        if (selected) Text("✓", color = Color.White, fontSize = 15.sp)
    }
}

@Composable
private fun PressIconButton(
    onClick: () -> Unit,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.9f else 1f,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium),
        label = "press-scale",
    )
    IconButton(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interaction,
        modifier = Modifier.graphicsLayer { scaleX = scale; scaleY = scale },
    ) {
        content()
    }
}

@Composable
private fun ArtThumb(artwork: Bitmap?, accent: Color, size: Dp) {
    // Crossfade artwork so track changes feel like liquid swapping content.
    Crossfade(
        targetState = artwork,
        animationSpec = spring<Float>(dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow),
        label = "art",
    ) { art ->
        Box(
            Modifier
                .size(size)
                .clip(RoundedCornerShape(30))
                .background(Color.White.copy(alpha = 0.10f))
                .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(30)),
            contentAlignment = Alignment.Center,
        ) {
            if (art != null) {
                Image(art.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(size))
            } else {
                Text("♪", color = Color.White, fontSize = (size.value * 0.5f).sp)
            }
        }
    }
}

@Composable
private fun Equalizer(playing: Boolean, animate: Boolean, accent: Color) {
    // The infinite transition exists only while playing: no timer keeps
    // redrawing the overlay when the session is paused or idle.
    if (playing && animate) {
        val transition = rememberInfiniteTransition(label = "eq")
        val phase = transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1100, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "eq-phase",
        )
        Canvas(Modifier.size(width = 16.dp, height = 16.dp)) {
            val t = phase.value // draw-phase read: no recomposition per frame
            for (i in 0 until 4) {
                val s = kotlin.math.sin((t + i * 0.18f) * 2f * Math.PI.toFloat())
                val h = 0.35f + 0.65f * kotlin.math.abs(s)
                drawRoundRect(
                    color = accent.copy(alpha = 0.9f),
                    topLeft = Offset(i * 5.dp.toPx(), size.height - (4 + 12 * h).dp.toPx()),
                    size = Size(3.dp.toPx(), (4 + 12 * h).dp.toPx()),
                    cornerRadius = CornerRadius(2.dp.toPx()),
                )
            }
        }
    } else {
        Canvas(Modifier.size(width = 16.dp, height = 16.dp)) {
            for (i in 0 until 4) {
                val h = 0.5f
                drawRoundRect(
                    color = accent.copy(alpha = 0.9f),
                    topLeft = Offset(i * 5.dp.toPx(), size.height - (4 + 12 * h).dp.toPx()),
                    size = Size(3.dp.toPx(), (4 + 12 * h).dp.toPx()),
                    cornerRadius = CornerRadius(2.dp.toPx()),
                )
            }
        }
    }
}

