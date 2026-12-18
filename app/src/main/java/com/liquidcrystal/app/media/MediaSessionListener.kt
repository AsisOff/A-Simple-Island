package com.liquidcrystal.app.media

import android.content.ComponentName
import com.liquidcrystal.app.data.AppLanguage
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.util.LruCache
import androidx.core.graphics.drawable.toBitmap
import com.liquidcrystal.app.data.Prefs
import com.liquidcrystal.app.rust.RustBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Discovers other apps' media sessions. Event-driven only:
 * [MediaSessionManager.OnActiveSessionsChangedListener] + per-controller
 * callbacks. No polling loop anywhere in this file.
 */
class MediaSessionListener : NotificationListenerService() {

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val holders = LinkedHashMap<String, Holder>()
    private val artByUri = object : LruCache<String, Bitmap>(8 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }
    private val labelCache = HashMap<String, String>()
    private val iconCache = object : LruCache<String, Bitmap>(24) {}
    // Installed media apps (MediaBrowserService / audio VIEW handlers), loaded once.
    @Volatile private var mediaApps: List<String> = emptyList()
    private var manager: MediaSessionManager? = null
    private var prefs: Prefs? = null
    private val sessionsChangedListener = MediaSessionManager.OnActiveSessionsChangedListener {
        refreshSessions()
    }

    private inner class Holder(val controller: MediaController) {
        var metadata: MediaMetadata? = controller.metadata
        var playback: PlaybackState? = controller.playbackState
        var destroyed = false

        val callback = object : MediaController.Callback() {
            override fun onMetadataChanged(metadata: MediaMetadata?) {
                this@Holder.metadata = metadata; publish()
            }

            override fun onPlaybackStateChanged(state: PlaybackState?) {
                this@Holder.playback = state; publish()
            }

            override fun onSessionDestroyed() {
                destroyed = true
                holders.remove(key())
                publish()
            }
        }

        fun key(): String = controller.packageName + "|" + controller.sessionToken.hashCode()
    }

    fun refreshNow() {
        scope.launch {
            mediaApps = loadMediaApps()
            publish()
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        prefs = Prefs.get(this)
        manager = getSystemService(MediaSessionManager::class.java)
        refreshSessions(firstAttach = true)
        scope.launch {
            mediaApps = loadMediaApps()
            publish()
        }
        try {
            manager?.addOnActiveSessionsChangedListener(
                sessionsChangedListener,
                ComponentName(this, MediaSessionListener::class.java),
                android.os.Handler(mainLooper),
            )
        } catch (_: SecurityException) {
            // Listener permission not granted yet; UI explains how to enable it.
        }
    }

    override fun onListenerDisconnected() {
        if (instance === this) instance = null
        holders.values.toList().forEach {
            runCatching { it.controller.unregisterCallback(it.callback) }
        }
        holders.clear()
        MediaTransport.update(emptyMap())
        SessionStore.publish(IslandUiState())
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        runCatching { manager?.removeOnActiveSessionsChangedListener(sessionsChangedListener) }
        MediaTransport.update(emptyMap())
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: android.service.notification.StatusBarNotification?) {
        // Intentionally empty: session callbacks already cover media changes.
    }

    @Synchronized
    private fun refreshSessions(firstAttach: Boolean = false) {
        val mgr = manager ?: return
        val component = ComponentName(this, MediaSessionListener::class.java)
        val controllers: List<MediaController> = try {
            mgr.getActiveSessions(component) ?: emptyList()
        } catch (_: SecurityException) {
            emptyList()
        } catch (_: Throwable) {
            emptyList()
        }
        val seen = HashSet<String>()
        for (c in controllers) {
            val key = c.packageName + "|" + c.sessionToken.hashCode()
            seen += key
            if (!holders.containsKey(key)) {
                val h = Holder(c)
                holders[key] = h
                runCatching { c.registerCallback(h.callback, android.os.Handler(mainLooper)) }
                    .onFailure { holders.remove(key) }
            }
        }
        val stale = holders.keys.filter { it !in seen }
        stale.forEach { k ->
            val h = holders.remove(k)
            if (h != null) runCatching { h.controller.unregisterCallback(h.callback) }
        }
        publish()
    }

    @Synchronized
    private fun publish() {
        MediaTransport.update(holders.mapValues { it.value.controller })
        val p = prefs ?: Prefs.get(this).also { prefs = it }
        val hidden = p.hiddenPackages
        val live = holders.values.filter {
            !it.destroyed && isDisplayableSession(
                it.controller.packageName,
                packageName,
                it.playback?.state ?: PlaybackState.STATE_NONE,
            )
        }
        val livePkgs = live.map { it.controller.packageName }.toSet()
        val players = buildPlayers(hidden, livePkgs)
        if (live.isEmpty()) {
            SessionStore.publish(
                IslandUiState(
                    lastSeenPackages = SessionStore.state.value.lastSeenPackages,
                    players = players,
                )
            )
            return
        }
        val now = SystemClock.elapsedRealtime()
        val scores = IntArray(live.size) { i ->
            val st = live[i].playback
            RustBridge.sessionScore(
                state = st?.state ?: PlaybackState.STATE_NONE,
                speedMilli = ((st?.playbackSpeed ?: 0f) * 1000).toInt(),
                ageMs = if (st == null || st.lastPositionUpdateTime <= 0) 3_600_000
                else (now - st.lastPositionUpdateTime).coerceAtLeast(0),
            )
        }
        val visibleIdx = live.indices.filter { live[it].controller.packageName !in hidden }
        val pickInVisible = if (visibleIdx.isEmpty()) -1 else {
            val visPackages = visibleIdx.map { live[it].controller.packageName }
            val visScores = IntArray(visibleIdx.size) { scores[visibleIdx[it]] }
            val chosen = pickSession(visPackages, visScores, p.pinnedPackage)
            if (chosen in visScores.indices) visibleIdx[chosen] else -1
        }
        val snapshots = live.map { snapshotOf(it) }
        val current = if (pickInVisible >= 0) snapshots[pickInVisible] else null
        val alternatives = snapshots.filterIndexed { idx, s ->
            s.sessionKey != current?.sessionKey && s.packageName !in hidden
        }
        val seenPkgs = (SessionStore.state.value.lastSeenPackages +
            snapshots.map { it.packageName }).distinct()
        SessionStore.publish(
            IslandUiState(
                current = current,
                alternatives = alternatives,
                lastSeenPackages = seenPkgs,
                players = players,
            )
        )
    }

    /** App catalog + icons. Active sessions first, then alphabetical. */
    private fun buildPlayers(hidden: Set<String>, livePkgs: Set<String>): List<PlayerApp> {
        val out = ArrayList<PlayerApp>()
        for (pkg in livePkgs) if (pkg !in hidden) out += playerApp(pkg, hasSession = true)
        for (pkg in mediaApps) {
            if (pkg !in livePkgs && pkg !in hidden) out += playerApp(pkg, hasSession = false)
        }
        return out.sortedWith(compareByDescending<PlayerApp> { it.hasSession }.thenBy { it.label.lowercase() })
    }

    private fun playerApp(pkg: String, hasSession: Boolean): PlayerApp {
        val pm = packageManager
        val label = labelCache.getOrPut(pkg) {
            try {
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            } catch (_: Throwable) {
                pkg
            }
        }
        val icon = iconCache.get(pkg) ?: runCatching {
            val bmp = pm.getApplicationIcon(pkg).toBitmap()
            downscale(bmp, 96).also { iconCache.put(pkg, it) }
        }.getOrNull()
        return PlayerApp(pkg, label, icon, hasSession)
    }

    /** Public-API discovery: APP_MUSIC, media browser services, audio VIEW handlers, manual picks. */
    private fun loadMediaApps(): List<String> {
        val pm = packageManager
        val out = LinkedHashSet<String>()
        fun add(pkgs: List<String>) {
            for (pkg in pkgs) {
                if (pkg == packageName) continue
                if (pm.getLaunchIntentForPackage(pkg) != null) out += pkg
            }
        }
        runCatching {
            add(
                pm.queryIntentActivities(
                    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MUSIC),
                    PackageManager.MATCH_ALL,
                ).mapNotNull { it.activityInfo?.packageName }
            )
        }
        runCatching {
            add(
                pm.queryIntentServices(
                    Intent("android.media.browse.MediaBrowserService"),
                    PackageManager.MATCH_ALL,
                ).mapNotNull { it.serviceInfo?.packageName }
            )
        }
        runCatching {
            add(
                pm.queryIntentActivities(
                    Intent(Intent.ACTION_VIEW).setDataAndType(android.net.Uri.EMPTY, "audio/*"),
                    PackageManager.MATCH_DEFAULT_ONLY,
                ).mapNotNull { it.activityInfo?.packageName }
            )
        }
        runCatching { add(Prefs.get(this).manualPlayerPackages.toList()) }
        runCatching { val p = Prefs.get(this).pinnedPackage; if (p.isNotEmpty()) add(listOf(p)) }
        return out.sorted()
    }

    private fun snapshotOf(holder: Holder): TrackSnapshot {
        val c = holder.controller
        val md = holder.metadata
        val pb = holder.playback
        val pkg = c.packageName
        val label = labelCache.getOrPut(pkg) {
            try {
                packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
            } catch (_: Throwable) {
                pkg
            }
        }
        val artwork = artworkFor(md)
        return TrackSnapshot(
            sessionKey = holder.key(),
            packageName = pkg,
            appLabel = label,
            title = md?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
                .ifBlank { md?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE).orEmpty() },
            artist = md?.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty()
                .ifBlank { md?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST).orEmpty() }
                .ifBlank { md?.getString(MediaMetadata.METADATA_KEY_AUTHOR).orEmpty() },
            album = md?.getString(MediaMetadata.METADATA_KEY_ALBUM).orEmpty(),
            durationMs = md?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: -1,
            // getPosition() is the framework-extrapolated position; re-base it
            // at snapshot time so our own extrapolation doesn't double-count.
            lastPositionMs = pb?.position ?: 0,
            lastPositionUpdateElapsedMs = SystemClock.elapsedRealtime(),
            playbackState = pb?.state ?: PlaybackState.STATE_NONE,
            playbackSpeed = pb?.playbackSpeed ?: 0f,
            actions = pb?.actions ?: 0,
            artwork = artwork,
            hasArtwork = artwork != null,
        )
    }

    private fun artworkFor(md: MediaMetadata?): Bitmap? {
        if (md == null) return null
        val bmp = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: md.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        if (bmp != null) return downscale(bmp, 256)
        val uriStr = md.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI)
            ?: md.getString(MediaMetadata.METADATA_KEY_ART_URI)
            ?: return null
        artByUri.get(uriStr)?.let { return it }
        // Decode off the callback thread; the next metadata/playback event re-publishes with art.
        scope.launch {
            val decoded = decodeUriSampled(uriStr, 256)
            if (decoded != null) {
                artByUri.put(uriStr, decoded)
                publish()
            }
        }
        return null
    }

    private fun decodeUriSampled(uriStr: String, maxPx: Int): Bitmap? {
        val uri = try {
            android.net.Uri.parse(uriStr)
        } catch (_: Throwable) {
            return null
        }
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= maxPx && bounds.outHeight / (sample * 2) >= maxPx) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            bmp?.let { downscale(it, maxPx) }
        } catch (_: Throwable) {
            null
        }
    }

    companion object {
        @Volatile var instance: MediaSessionListener? = null
            private set

        fun component(context: Context): ComponentName =
            ComponentName(context, MediaSessionListener::class.java)

        fun downscale(src: Bitmap, maxPx: Int): Bitmap {
            val w = src.width; val h = src.height
            if (w <= 0 || h <= 0) return src
            val maxDim = maxOf(w, h)
            if (maxDim <= maxPx) return src
            val scale = maxPx.toFloat() / maxDim
            return Bitmap.createScaledBitmap(src, (w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1), true)
        }
    }
}

/** Transport facade used by island + main UI. Routes to the current snapshot's controller. */
object MediaTransport {
    // Held by the listener through SessionStore snapshots is not enough to send
    // commands; the listener registers controllers in this registry.
    @Volatile var controllers: Map<String, MediaController> = emptyMap()
        private set
    private val lastSent = HashMap<String, Pair<String, Long>>()

    internal fun update(map: Map<String, MediaController>) {
        controllers = map
        lastSent.keys.retainAll(map.keys)
    }

    private fun controllerFor(snapshot: TrackSnapshot?): MediaController? =
        snapshot?.let { controllers[it.sessionKey] }

    private fun send(
        snapshot: TrackSnapshot?,
        command: String,
        action: (MediaController.TransportControls) -> Unit,
    ) {
        val s = snapshot ?: return
        val tc = controllerFor(s)?.transportControls ?: return
        val now = SystemClock.elapsedRealtime()
        if (!shouldSendCommand(lastSent[s.sessionKey], command, now)) return
        lastSent[s.sessionKey] = command to now
        action(tc)
    }

    fun togglePlayPause(snapshot: TrackSnapshot?) {
        val s = snapshot ?: return
        // Buffering is not playing: pause is the meaningful action there.
        send(s, "toggle") { if (s.isPlaying || s.isBuffering) it.pause() else it.play() }
    }

    fun playPause(snapshot: TrackSnapshot?) = togglePlayPause(snapshot)
    fun next(snapshot: TrackSnapshot?) = send(snapshot, "next") { it.skipToNext() }
    fun previous(snapshot: TrackSnapshot?) = send(snapshot, "prev") { it.skipToPrevious() }
    fun seekTo(snapshot: TrackSnapshot?, positionMs: Long) = send(snapshot, "seek") { it.seekTo(positionMs) }
}
