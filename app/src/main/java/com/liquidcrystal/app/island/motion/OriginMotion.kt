package com.liquidcrystal.app.island.motion

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import kotlin.math.abs
import kotlin.math.sqrt

enum class IslandPose { HIDDEN, COMPACT, EXPANDED }

/** Timing configuration; read once when a transition starts. */
data class MotionConfig(
    val speed: Float,
    val damping: Float,
    val motionScale: Float,
    val useSpring: Boolean,
) {
    val safeSpeed: Float get() = speed.coerceIn(0.5f, 1.5f)
    val baseMs: Float
        get() = (400f / safeSpeed) * (1f - 0.3f * (1f - motionScale.coerceIn(0f, 1f)))
}

/**
 * Exact capsule curves from OriginOS `CapsuleAnimationUtils` (jadx), ported
 * to Compose's cubic-bezier solver with the same control points.
 * A = appear, D = disappear (close is an independent trajectory).
 */
object OriginCurves {
    // CAPSULE_ALPHA_A
    val CapsuleAlphaA: Easing = LinearEasing
    // CAPSULE_ALPHA_D (0.25, 0.03, 0.25, 1.0)
    val CapsuleAlphaD = CubicBezierEasing(0.25f, 0.03f, 0.25f, 1f)
    // CAPSULE_SCALE_A (0.39, 0.0, 0.7, 0.56)
    val CapsuleScaleA = CubicBezierEasing(0.39f, 0f, 0.7f, 0.56f)
    // CAPSULE_SCALE_D (0.33, -0.39, 0.57, 1.0) — negative y1 = anticipation
    val CapsuleScaleD = CubicBezierEasing(0.33f, -0.39f, 0.57f, 1f)
    // CONTENT_SIZE_A (0.21, 0.0, 0.3, 1.0)
    val ContentSizeA = CubicBezierEasing(0.21f, 0f, 0.3f, 1f)
    // CONTENT_SIZE_D (0.28, 0.68, 0.2, 1.0)
    val ContentSizeD = CubicBezierEasing(0.28f, 0.68f, 0.2f, 1f)
    // TRANS_X_A / TRANS_X_D (ported for fidelity; our content is centered)
    val TransXA = CubicBezierEasing(0.45f, 0f, 0.25f, 1f)
    val TransXD = CubicBezierEasing(0.28f, 0.68f, 0.2f, 1f)
    // CONTENT_ALPHA_A (0.25, 1.0, 0.25, 1.0)
    val ContentAlphaA = CubicBezierEasing(0.25f, 1f, 0.25f, 1f)
    // CONTENT_ALPHA_D (0.33, -0.39, 0.57, 1.0)
    val ContentAlphaD = CubicBezierEasing(0.33f, -0.39f, 0.57f, 1f)
    // CONTENT_SCALE_A (0.27, 0.0, 0.25, 1.0)
    val ContentScaleA = CubicBezierEasing(0.27f, 0f, 0.25f, 1f)
    // CONTENT_SCALE_D (0.44, 0.28, 0.73, 1.2)
    val ContentScaleD = CubicBezierEasing(0.44f, 0.28f, 0.73f, 1.2f)
}

/** Pure timeline sample: endpoints are exact, easing may overshoot. */
internal fun timelineValue(
    from: Float,
    to: Float,
    easing: Easing,
    elapsedMs: Float,
    delayMs: Float,
    durationMs: Float,
): Float {
    if (durationMs <= 0f) return to
    val t = ((elapsedMs - delayMs) / durationMs).coerceIn(0f, 1f)
    return from + (to - from) * easing.transform(t)
}

/**
 * Pulse envelope: attack to 1 over [attackMs], then settle back to 0 at
 * [durationMs]. The attack uses CAPSULE_SCALE_A, as the native surface
 * inflation does.
 */
internal fun pulseEnvelope(elapsedMs: Float, durationMs: Float, attackMs: Float): Float {
    if (durationMs <= 0f || elapsedMs <= 0f) return 0f
    if (elapsedMs >= durationMs) return 0f
    val attackFraction = (attackMs / durationMs).coerceIn(0.01f, 0.99f)
    val t = elapsedMs / durationMs
    return if (t < attackFraction) {
        OriginCurves.CapsuleScaleA.transform(t / attackFraction)
    } else {
        1f - OriginCurves.CapsuleScaleA.transform((t - attackFraction) / (1f - attackFraction))
    }
}

/**
 * One owner for every morph property. All channels are advanced by a single
 * frame loop; there are no competing animatables/timers. A new transition
 * captures the current channel values, so interruptions never snap.
 */
@Stable
class OriginMotionController {
    /** Surface opacity (0 hidden .. 1 visible). */
    var alpha by mutableFloatStateOf(0f)
        private set

    /** Capsule size presence: 0 -> 1 in the first ~50 ms when appearing. */
    var appear by mutableFloatStateOf(0f)
        private set

    /** Compact (0) -> expanded (1) geometry; may overshoot on close. */
    var expansion by mutableFloatStateOf(0f)
        private set

    /** Expanded content reveal (0 -> 1); may overshoot on close. */
    var reveal by mutableFloatStateOf(0f)
        private set

    /** Extra surface scale for the initial 1.5x inflation (0..0.5). */
    var pulse by mutableFloatStateOf(0f)
        private set

    // Spring experiment velocities (captured on interruption).
    private var alphaVelocity = 0f
    private var appearVelocity = 0f
    private var expansionVelocity = 0f
    private var revealVelocity = 0f

    suspend fun animateTo(target: IslandPose, config: MotionConfig) {
        val targetAlpha = if (target == IslandPose.HIDDEN) 0f else 1f
        val targetAppear = if (target == IslandPose.HIDDEN) 0f else 1f
        val targetExpansion = if (target == IslandPose.EXPANDED) 1f else 0f
        val targetReveal = if (target == IslandPose.EXPANDED) 1f else 0f

        if (config.motionScale <= 0f) {
            alpha = targetAlpha
            appear = targetAppear
            expansion = targetExpansion
            reveal = targetReveal
            pulse = 0f
            alphaVelocity = 0f
            appearVelocity = 0f
            expansionVelocity = 0f
            revealVelocity = 0f
            return
        }

        val settled = abs(alpha - targetAlpha) < 1e-4f &&
            abs(appear - targetAppear) < 1e-4f &&
            abs(expansion - targetExpansion) < 1e-4f &&
            abs(reveal - targetReveal) < 1e-4f &&
            pulse < 1e-3f
        if (settled) return

        if (config.useSpring) {
            animateSpring(targetAlpha, targetAppear, targetExpansion, targetReveal, config)
        } else {
            animateCurves(targetAlpha, targetAppear, targetExpansion, targetReveal, config)
        }
    }

    private suspend fun animateCurves(
        targetAlpha: Float,
        targetAppear: Float,
        targetExpansion: Float,
        targetReveal: Float,
        config: MotionConfig,
    ) {
        val startAlpha = alpha
        val startAppear = appear
        val startExpansion = expansion
        val startReveal = reveal
        val startPulse = pulse
        val speed = config.safeSpeed
        val base = config.baseMs

        val openingAlpha = targetAlpha > startAlpha
        val openingAppear = targetAppear > startAppear
        val openingExpansion = targetExpansion > startExpansion
        val openingReveal = targetReveal > startReveal

        val alphaMs = base
        val appearMs = if (openingAppear) 50f / speed else 300f / speed
        val expansionDelay = if (openingExpansion) 0f else 17f / speed
        val expansionMs = if (openingExpansion) base else 383f / speed
        val revealMs = base

        // A fresh appear gets the 1.5x inflation; an interrupted or closing
        // object only settles any pulse that is already in flight.
        val freshPulse = startPulse < 0.05f && startAlpha < 0.1f && startAppear < 0.1f &&
            targetAlpha > 0.5f && targetAppear > 0.5f
        val pulseAmplitude = if (freshPulse) 0.5f * config.motionScale else 0f
        val pulseMs = if (freshPulse) 260f / speed else 140f / speed

        val alphaEasing = if (openingAlpha) OriginCurves.CapsuleAlphaA else OriginCurves.CapsuleAlphaD
        val appearEasing = if (openingAppear) OriginCurves.CapsuleScaleA else OriginCurves.CapsuleAlphaD
        val expansionEasing = if (openingExpansion) OriginCurves.ContentSizeA else OriginCurves.CapsuleScaleD
        val revealEasing = if (openingReveal) OriginCurves.ContentScaleA else OriginCurves.CapsuleScaleD

        val totalMs = maxOf(
            alphaMs,
            appearMs,
            expansionDelay + expansionMs,
            revealMs,
            pulseMs,
        )

        alphaVelocity = 0f
        appearVelocity = 0f
        expansionVelocity = 0f
        revealVelocity = 0f

        val startNs = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val elapsed = (now - startNs) / 1_000_000f
            alpha = timelineValue(startAlpha, targetAlpha, alphaEasing, elapsed, 0f, alphaMs)
            appear = timelineValue(startAppear, targetAppear, appearEasing, elapsed, 0f, appearMs)
            expansion = timelineValue(
                startExpansion, targetExpansion, expansionEasing, elapsed, expansionDelay, expansionMs,
            )
            reveal = timelineValue(startReveal, targetReveal, revealEasing, elapsed, 0f, revealMs)
            val attackMs = 50f / speed
            val bump = if (pulseAmplitude > 0f) {
                pulseEnvelope(elapsed, pulseMs, attackMs) * pulseAmplitude
            } else 0f
            val decay = startPulse * (1f - (elapsed / pulseMs).coerceIn(0f, 1f))
            pulse = (decay + bump).coerceAtLeast(0f)
            if (elapsed >= totalMs) break
        }

        alpha = targetAlpha
        appear = targetAppear
        expansion = targetExpansion
        reveal = targetReveal
        pulse = 0f
        alphaVelocity = 0f
        appearVelocity = 0f
        expansionVelocity = 0f
        revealVelocity = 0f
    }

    private suspend fun animateSpring(
        targetAlpha: Float,
        targetAppear: Float,
        targetExpansion: Float,
        targetReveal: Float,
        config: MotionConfig,
    ) {
        val stiffness = 420f
        val omega = sqrt(stiffness)
        val damping = 2f * config.damping.coerceIn(0.80f, 1f) * omega

        var a = alpha
        var s = appear
        var e = expansion
        var r = reveal
        var va = alphaVelocity
        var vs = appearVelocity
        var ve = expansionVelocity
        var vr = revealVelocity

        var lastNs = withFrameNanos { it }
        var elapsed = 0f
        while (elapsed < 2.5f) {
            val now = withFrameNanos { it }
            val dt = ((now - lastNs) / 1_000_000_000f).coerceIn(0f, 0.032f)
            lastNs = now
            elapsed += dt

            va += (stiffness * (targetAlpha - a) - damping * va) * dt
            vs += (stiffness * (targetAppear - s) - damping * vs) * dt
            ve += (stiffness * (targetExpansion - e) - damping * ve) * dt
            vr += (stiffness * (targetReveal - r) - damping * vr) * dt
            a += va * dt
            s += vs * dt
            e += ve * dt
            r += vr * dt

            alpha = a
            appear = s.coerceIn(0f, 1.15f)
            expansion = e.coerceIn(-0.05f, 1.25f)
            reveal = r.coerceIn(-0.05f, 1.25f)
            pulse = 0f
            alphaVelocity = va
            appearVelocity = vs
            expansionVelocity = ve
            revealVelocity = vr

            val done = abs(targetAlpha - a) < 0.0015f && abs(va) < 0.01f &&
                abs(targetAppear - s) < 0.0015f && abs(vs) < 0.01f &&
                abs(targetExpansion - e) < 0.0015f && abs(ve) < 0.01f &&
                abs(targetReveal - r) < 0.0015f && abs(vr) < 0.01f
            if (done) break
        }

        alpha = targetAlpha
        appear = targetAppear
        expansion = targetExpansion
        reveal = targetReveal
        pulse = 0f
        alphaVelocity = 0f
        appearVelocity = 0f
        expansionVelocity = 0f
        revealVelocity = 0f
    }
}
