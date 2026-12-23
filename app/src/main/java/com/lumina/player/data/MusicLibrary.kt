package com.lumina.player.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Finds the music on the phone.
 *  1. Everything Android's media database (MediaStore) knows about  -> needs the audio permission.
 *  2. Files the user picked by hand with the file picker             -> no permission needed.
 */
class MusicLibrary(
    private val context: Context,
    private val prefs: Prefs,
) {
    private val _tracks = MutableStateFlow<List<Track>>(emptyList())
    val tracks: StateFlow<List<Track>> = _tracks.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    private val lock = Mutex()

    @Volatile
    private var loaded = false

    @Volatile
    private var index: Map<String, Track> = emptyMap()

    fun trackFor(id: String): Track? = index[id]

    fun hasAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, audioPermission()) == PackageManager.PERMISSION_GRANTED

    /** Loads the library once (does nothing if it is already loaded). */
    suspend fun ensureLoaded() {
        if (!loaded) refresh()
    }

    /** Scans again. Safe to call from anywhere. */
    suspend fun refresh() {
        lock.withLock {
            withContext(Dispatchers.IO) {
                _loading.value = true
                try {
                    val scanned = if (hasAudioPermission()) {
                        try {
                            queryMediaStore()
                        } catch (e: Exception) {
                            emptyList()
                        }
                    } else {
                        emptyList()
                    }
                    val seen = HashSet<String>()
                    val merged = (scanned + prefs.imported.value)
                        .filter { seen.add(it.id) }
                        .sortedBy { it.title.lowercase() }
                    index = merged.associateBy { it.id }
                    _tracks.value = merged
                    loaded = true
                } finally {
                    _loading.value = false
                }
            }
        }
    }

    /** Adds files chosen with the system file picker. Returns how many songs were added. */
    suspend fun importUris(uris: List<Uri>): Int {
        val added = withContext(Dispatchers.IO) {
            val list = ArrayList<Track>()
            for (uri in uris) {
                try {
                    context.contentResolver.takePersistableUriPermission(
                        uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (e: Exception) {
                    // some providers do not allow persisting access; the song still plays this session
                }
                readTrack(uri)?.let { list.add(it) }
            }
            prefs.addImported(list)
            list.size
        }
        refresh()
        return added
    }

    // ------------------------------------------------------------------ MediaStore
    private fun queryMediaStore(): List<Track> {
        val out = ArrayList<Track>()
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATE_ADDED,
        )
        // Only real music (no ringtones / notification sounds) and nothing shorter than 30 seconds
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= 30000"

        // (sorting is done in Kotlin afterwards, which works on every Android version)
        context.contentResolver.query(collection, projection, selection, null, null)?.use { c ->
            val idCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val durCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val addedCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
            while (c.moveToNext()) {
                val uri = ContentUris.withAppendedId(collection, c.getLong(idCol))
                out.add(
                    Track(
                        id = uri.toString(),
                        title = clean(c.getString(titleCol), "Unknown title"),
                        artist = clean(c.getString(artistCol), "Unknown artist"),
                        album = clean(c.getString(albumCol), "Unknown album"),
                        durationMs = c.getLong(durCol),
                        dateAdded = c.getLong(addedCol),
                    )
                )
            }
        }
        return out
    }

    // ------------------------------------------------------------------ files picked by hand
    private fun readTrack(uri: Uri): Track? {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(context, uri)
            val fileName = displayName(uri)
            Track(
                id = uri.toString(),
                title = clean(mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE), fileName),
                artist = clean(mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST), "Unknown artist"),
                album = clean(mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM), "Unknown album"),
                durationMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L,
                dateAdded = System.currentTimeMillis() / 1000L,
            )
        } catch (e: Exception) {
            null
        } finally {
            try {
                mmr.release()
            } catch (e: Exception) {
                // ignore
            }
        }
    }

    private fun displayName(uri: Uri): String {
        try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val name = c.getString(0)
                    if (!name.isNullOrBlank()) return name.substringBeforeLast('.')
                }
            }
        } catch (e: Exception) {
            // fall through
        }
        return "Unknown title"
    }

    private fun clean(value: String?, fallback: String): String =
        if (value.isNullOrBlank() || value == "<unknown>") fallback else value.trim()

    companion object {
        fun audioPermission(): String =
            if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
            else Manifest.permission.READ_EXTERNAL_STORAGE
    }
}
