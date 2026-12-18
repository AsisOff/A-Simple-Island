package com.liquidcrystal.app.exclusion

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.liquidcrystal.app.data.Prefs
import androidx.compose.runtime.mutableStateOf

/**
 * Opt-in detection of the foreground app via UsageStatsManager, used to hide
 * the island while a game or video app is on top.
 *
 * The feature is off until the user enables "Detectar apps de juego/video"
 * (pref `detectGameVideo`). The user must also grant usage access
 * (Settings.ACTION_USAGE_ACCESS_SETTINGS); queries without the permission
 * silently yield null (feature degrades to off, never crashes).
 *
 * Excluded packages: the manual list (prefs.hiddenPackages) plus any
 * foreground package whose application category is GAME or VIDEO.
 */
object GameVideoExclusion {

    private const val POLL_NORMAL_MS = 3000L
    private const val POLL_SUPPRESSED_MS = 1500L
    private const val WINDOW_MS = 60_000L
    private const val EXIT_CONFIRM_MS = 1500L

    @Volatile
    private var context: Context? = null

    private var prefs: Prefs? = null
    private val handler = Handler(Looper.getMainLooper())
    private var polling = false
    private var suppressedPkg: String? = null
    private var exitSeenAtMs: Long = 0L

    // Compose snapshot state so IslandContent recomposes on changes.
    val foreground = mutableStateOf<String?>(null)

    fun start(c: Context) {
        context = c.applicationContext
        prefs = Prefs.get(c)
        if (polling) {
            refresh()
            return
        }
        polling = true
        handler.post(pollRunnable)
    }

    fun stop() {
        polling = false
        handler.removeCallbacksAndMessages(null)
        suppressedPkg = null
        exitSeenAtMs = 0L
        foreground.value = null
    }

    private val pollRunnable = object : Runnable {
        override fun run() {
            if (!polling) return
            refresh()
            val delay = if (suppressedPkg != null) POLL_SUPPRESSED_MS else POLL_NORMAL_MS
            handler.postDelayed(this, delay)
        }
    }

    /** Most recently active package (UsageEvents first, then UsageStats fallback). */
    private fun refresh() {
        val ctx = context ?: return
        val p = prefs ?: Prefs.get(ctx).also { prefs = it }
        val needForeground = p.detectGameVideo || p.hiddenPackages.isNotEmpty()
        if (!needForeground) {
            stop()
            return
        }
        val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: run {
            clearSuppressionIfUnsafe()
            return
        }
        val now = System.currentTimeMillis()
        val fg = foregroundPackage(usm, now)
        foreground.value = fg

        if (isExcluded(fg, ctx, p)) {
            suppressedPkg = fg
            exitSeenAtMs = 0L
            return
        }

        // If a game was suppressing us, clear only after we see a non-excluded foreground
        // (or after a short confirmation) so internal transitions don't flicker.
        val was = suppressedPkg
        if (was != null) {
            val nonGameForeground = fg != null
            if (exitSeenAtMs == 0L) exitSeenAtMs = SystemClock.elapsedRealtime()
            val confirmed = SystemClock.elapsedRealtime() - exitSeenAtMs >= EXIT_CONFIRM_MS
            if (nonGameForeground && confirmed) {
                suppressedPkg = null
                exitSeenAtMs = 0L
            } else if (!nonGameForeground && confirmed) {
                // No readable foreground (permission/data gap): don't keep island hidden forever.
                suppressedPkg = null
                exitSeenAtMs = 0L
            }
        }
    }

    private fun foregroundPackage(usm: UsageStatsManager, now: Long): String? {
        // Prefer event transitions: more accurate for "game left foreground".
        try {
            val events = usm.queryEvents(now - WINDOW_MS, now)
            val event = UsageEvents.Event()
            var lastPkg: String? = null
            var lastTs = Long.MIN_VALUE
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val t = event.eventType
                val isForeground = t == UsageEvents.Event.ACTIVITY_RESUMED ||
                    t == UsageEvents.Event.MOVE_TO_FOREGROUND
                val isBackground = t == UsageEvents.Event.ACTIVITY_PAUSED ||
                    t == UsageEvents.Event.ACTIVITY_STOPPED ||
                    t == UsageEvents.Event.MOVE_TO_BACKGROUND
                if (isForeground && event.timeStamp >= lastTs) {
                    lastTs = event.timeStamp
                    lastPkg = event.packageName
                } else if (isBackground && event.timeStamp >= lastTs && event.packageName == lastPkg) {
                    // Only clear when the current foreground app went to background.
                    lastTs = event.timeStamp
                    lastPkg = null
                }
            }
            if (lastPkg != null) return lastPkg
        } catch (_: SecurityException) {
            return null
        } catch (_: Throwable) {
            // Fall back below.
        }

        // Fallback: aggregated stats (coarser, can be stale).
        return try {
            val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_BEST, now - WINDOW_MS, now)
            stats?.maxByOrNull { it.lastTimeUsed }?.packageName
        } catch (_: SecurityException) {
            null
        } catch (_: Throwable) {
            null
        }
    }

    private fun clearSuppressionIfUnsafe() {
        suppressedPkg = null
        exitSeenAtMs = 0L
        foreground.value = null
    }

    /** True if [pkg] must hide the island: manual list or GAME/VIDEO category. */
    fun isExcluded(pkg: String?): Boolean {
        val ctx = context ?: return false
        val p = prefs ?: Prefs.get(ctx)
        return isExcluded(pkg, ctx, p)
    }

    private fun isExcluded(pkg: String?, ctx: Context, p: Prefs): Boolean {
        if (pkg == null) return false
        if (pkg == ctx.packageName) return false
        if (pkg in p.hiddenPackages) return true
        return p.detectGameVideo && isGameOrVideo(pkg, ctx)
    }

    private fun isGameOrVideo(pkg: String, ctx: Context): Boolean {
        return try {
            val info = ctx.packageManager.getApplicationInfo(pkg, 0)
            @Suppress("DEPRECATION")
            val legacyGame = (info.flags and ApplicationInfo.FLAG_IS_GAME) != 0
            val cat = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) info.category else ApplicationInfo.CATEGORY_UNDEFINED
            legacyGame || cat == ApplicationInfo.CATEGORY_GAME || cat == ApplicationInfo.CATEGORY_VIDEO
        } catch (_: Throwable) {
            false
        }
    }
}
