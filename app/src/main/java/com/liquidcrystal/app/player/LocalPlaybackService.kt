package com.liquidcrystal.app.player

import android.content.Intent
import com.liquidcrystal.app.data.AppLanguage
import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.liquidcrystal.app.data.Prefs
import com.liquidcrystal.app.library.LibraryRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Media3 playback service for local files. Publishes a normal media session,
 * so the island, system media controls and lock screen all see it through the
 * exact same path as Firefox / native players.
 */
class LocalPlaybackService : MediaSessionService() {

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var session: MediaSession? = null
    private var player: ExoPlayer? = null

    override fun onCreate() {
        super.onCreate()
        val prefs = Prefs.get(this)
        val exo = ExoPlayer.Builder(this).build()
        player = exo
        exo.addListener(object : Player.Listener {
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                persist(exo, prefs)
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) persist(exo, prefs)
            }
        })
        session = MediaSession.Builder(this, exo).build()
        // Restore queue (not auto-play) so reopening continues where it stopped.
        val queue = prefs.lastQueue
        if (queue.isNotEmpty() && exo.mediaItemCount == 0) {
            exo.setMediaItems(queue.map { itemFor(it) })
            exo.seekTo(prefs.lastQueueIndex.coerceIn(0, queue.lastIndex), prefs.lastQueuePositionMs)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val uris = intent?.getStringArrayListExtra(EXTRA_URIS)
        val index = intent?.getIntExtra(EXTRA_INDEX, 0) ?: 0
        val startPos = intent?.getLongExtra(EXTRA_POSITION_MS, 0L) ?: 0L
        if (!uris.isNullOrEmpty()) {
            val exo = player ?: return super.onStartCommand(intent, flags, startId)
            val start = index.coerceIn(0, uris.lastIndex)
            // Build selected item first so playback starts without scanning the whole queue.
            val selected = itemFor(uris[start])
            val before = uris.subList(0, start).map { MediaItem.Builder().setUri(Uri.parse(it)).build() }
            val after = uris.subList(start + 1, uris.size).map { MediaItem.Builder().setUri(Uri.parse(it)).build() }
            exo.setMediaItems(before + selected + after, start, startPos)
            exo.prepare()
            exo.play()
            val prefs = Prefs.get(this)
            prefs.lastQueue = uris
            prefs.lastQueueIndex = start
            prefs.lastQueuePositionMs = startPos
            // Fill metadata for the rest off the main thread; keeps playback responsive.
            serviceScope.launch(Dispatchers.IO) {
                val items = uris.mapIndexed { i, u -> if (i == start) selected else itemFor(u) }
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    val p = player ?: return@post
                    val cur = p.currentMediaItemIndex
                    val pos = p.currentPosition
                    val play = p.playWhenReady
                    if (p.mediaItemCount == items.size) {
                        p.setMediaItems(items, cur, pos)
                        p.prepare()
                        p.playWhenReady = play
                    }
                }
            }
        }
        return super.onStartCommand(intent, flags, startId)
    }

    /** MediaItem with real title/artist/album so every media surface shows the track name. */
    private fun itemFor(uriStr: String): MediaItem {
        val uri = Uri.parse(uriStr)
        val track = LibraryRepository.trackForUri(this, uriStr)
        val builder = MediaItem.Builder().setUri(uri).setMediaId(uriStr)
        if (track != null) {
            val meta = MediaMetadata.Builder()
                .setTitle(track.title)
                .setArtist(track.artist)
                .setAlbumTitle(track.album)
            if (track.durationMs > 0) meta.setDurationMs(track.durationMs) // Media3 rejects negative duration (TIME_UNSET)
            builder.setMediaMetadata(meta.build())
        }
        return builder.build()
    }

    private fun persist(exo: ExoPlayer, prefs: Prefs) {
        prefs.lastQueueIndex = exo.currentMediaItemIndex
        prefs.lastQueuePositionMs = exo.currentPosition
        prefs.lastQueue = (0 until exo.mediaItemCount).mapNotNull { i ->
            exo.getMediaItemAt(i).localConfiguration?.uri?.toString()
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val exo = player
        if (exo == null || !exo.playWhenReady) {
            stopSelf()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        serviceScope.cancel()
        session?.run { player.release(); release() }
        session = null
        player = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_URIS = "uris"
        const val EXTRA_INDEX = "index"
        const val EXTRA_POSITION_MS = "position_ms"

        fun play(context: android.content.Context, uris: List<String>, index: Int, positionMs: Long = 0L) {
            if (uris.isEmpty()) return
            val intent = Intent(context, LocalPlaybackService::class.java).apply {
                putStringArrayListExtra(EXTRA_URIS, ArrayList(uris))
                putExtra(EXTRA_INDEX, index)
                putExtra(EXTRA_POSITION_MS, positionMs)
            }
            context.startService(intent)
        }
    }
}
