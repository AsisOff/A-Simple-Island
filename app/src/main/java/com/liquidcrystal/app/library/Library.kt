package com.liquidcrystal.app.library

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import android.util.LruCache
import com.liquidcrystal.app.R
import com.liquidcrystal.app.data.Prefs
import com.liquidcrystal.app.media.MediaSessionListener
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class AudioTrack(
    val uri: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val trackNumber: Int = 0,
)

object ArtworkCache {
    private val cache = object : LruCache<String, Bitmap>(6 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    suspend fun load(context: Context, uriStr: String): Bitmap? = withContext(Dispatchers.IO) {
        cache.get(uriStr)?.let { return@withContext it }
        val bmp = loadEmbedded(context, Uri.parse(uriStr)) ?: return@withContext null
        cache.put(uriStr, bmp)
        bmp
    }

    private fun loadEmbedded(context: Context, uri: Uri): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val bytes = retriever.embeddedPicture ?: return null
            val full = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
            MediaSessionListener.downscale(full, 256)
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    fun clear() = cache.evictAll()
}

object LibraryRepository {

    /** MediaStore audio scan. Caller must hold READ_MEDIA_AUDIO on API 33+. */
    fun loadMediaStore(context: Context): List<AudioTrack> {
        val tracks = ArrayList<AudioTrack>()
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.TRACK,
        )
        val sort = "${MediaStore.Audio.Media.TITLE} ASC"
        try {
            context.contentResolver.query(collection, projection, null, null, sort)?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistIdx = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST)
                val albumIdx = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM)
                val durIdx = cursor.getColumnIndex(MediaStore.Audio.Media.DURATION)
                val trackIdx = cursor.getColumnIndex(MediaStore.Audio.Media.TRACK)
                while (cursor.moveToNext()) {
                    val uri = ContentUris.withAppendedId(collection, cursor.getLong(idIdx))
                    tracks += AudioTrack(
                        uri = uri.toString(),
                        title = cursor.getString(titleIdx).orEmpty().ifBlank { uri.lastPathSegment ?: context.getString(R.string.unknown_title) },
                        artist = if (artistIdx >= 0) cursor.getString(artistIdx).orEmpty() else "",
                        album = if (albumIdx >= 0) cursor.getString(albumIdx).orEmpty() else "",
                        durationMs = if (durIdx >= 0) cursor.getLong(durIdx) else 0,
                        trackNumber = if (trackIdx >= 0) cursor.getInt(trackIdx) else 0,
                    )
                }
            }
        } catch (_: Throwable) {
            // Permission missing or empty store: SAF import still works.
        }
        return tracks
    }

    /** Metadata for SAF-imported files, read on demand (no full scan). */
    fun trackForUri(context: Context, uriStr: String): AudioTrack? {
        val uri = Uri.parse(uriStr)
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val name = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?: uri.lastPathSegment?.substringAfterLast('/') ?: context.getString(R.string.unknown_title)
            AudioTrack(
                uri = uriStr,
                title = name,
                artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST).orEmpty(),
                album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM).orEmpty(),
                durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull() ?: 0,
                trackNumber = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)
                    ?.toIntOrNull() ?: 0,
            )
        } catch (_: Throwable) {
            AudioTrack(uriStr, uri.lastPathSegment ?: uriStr, "", "", 0)
        } finally {
            runCatching { retriever.release() }
        }
    }
}

fun Prefs.favoritesToggle(uri: String) {
    val next = favoriteUris.toMutableSet()
    if (!next.add(uri)) next.remove(uri)
    favoriteUris = next
}
