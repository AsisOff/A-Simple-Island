package com.liquidcrystal.app.rust

/** JNI entry points into rust-core. All functions are pure and cheap. */
object RustBridge {
    init {
        try {
            System.loadLibrary("liquidcrystal_core")
        } catch (t: Throwable) {
            // Host unit tests run without the .so; callers guard with `available`.
        }
    }

    @Volatile
    var available: Boolean = try {
        System.loadLibrary("liquidcrystal_core"); true
    } catch (t: Throwable) {
        false
    }
        private set

    external fun nativeFormatTime(ms: Long): String
    external fun nativeProgressPermille(positionMs: Long, durationMs: Long): Int
    external fun nativeSessionScore(state: Int, speedMilli: Int, lastUpdateAgeMs: Long): Int
    external fun nativePickBest(scores: IntArray, pinnedIndex: Int): Int
    external fun nativeDominantColor(argbPixels: IntArray): Int

    // Pure-Kotlin mirrors used only if the native lib is absent (host tests).
    fun formatTime(ms: Long): String = if (available) nativeFormatTime(ms) else fallbackTime(ms)
    fun progressPermille(pos: Long, dur: Long): Int =
        if (available) nativeProgressPermille(pos, dur) else fallbackPermille(pos, dur)
    fun sessionScore(state: Int, speedMilli: Int, ageMs: Long): Int =
        if (available) nativeSessionScore(state, speedMilli, ageMs) else fallbackScore(state, ageMs)
    fun pickBest(scores: IntArray, pinned: Int): Int =
        if (available) nativePickBest(scores, pinned) else fallbackPick(scores, pinned)
    fun dominantColor(pixels: IntArray): Int =
        if (available) nativeDominantColor(pixels) else 0xFF22D3EE.toInt()

    private fun fallbackTime(ms: Long): String {
        val t = (ms.coerceAtLeast(0)) / 1000
        val h = t / 3600; val m = (t % 3600) / 60; val s = t % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    private fun fallbackPermille(pos: Long, dur: Long): Int =
        if (dur <= 0) 0 else ((pos.coerceIn(0, dur) * 1000) / dur).toInt()

    private fun fallbackScore(state: Int, ageMs: Long): Int {
        val base = when (state) {
            3 -> 1000; 6 -> 500; 7 -> 200; 2 -> 100; 1 -> 50; else -> 0
        }
        val fresh = ((3_600_000L - ageMs.coerceIn(0, 3_600_000)) / 3_600_000L * 50).toInt()
        return base + fresh
    }

    private fun fallbackPick(scores: IntArray, pinned: Int): Int {
        if (scores.isEmpty()) return -1
        var best = 0
        for (i in 1 until scores.size) if (scores[i] > scores[best]) best = i
        return if (pinned in scores.indices && scores[pinned] >= scores[best]) pinned else best
    }
}
