package com.lumina.player.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Tiny local database built on SharedPreferences + JSON.
 * Everything is exposed as StateFlow so the UI updates by itself.
 */
class Prefs(context: Context) {

    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("lumina_prefs", Context.MODE_PRIVATE)

    // ------------------------------------------------------------------ favorites
    private val _favorites = MutableStateFlow(readList(K_FAVORITES).toSet())
    val favorites: StateFlow<Set<String>> = _favorites.asStateFlow()

    /** Returns true when the song is a favorite after the call. */
    fun toggleFavorite(id: String): Boolean {
        val set = _favorites.value.toMutableSet()
        val nowFavorite = if (set.contains(id)) {
            set.remove(id)
            false
        } else {
            set.add(id)
            true
        }
        _favorites.value = set
        writeList(K_FAVORITES, set.toList())
        return nowFavorite
    }

    // ------------------------------------------------------------------ recently played
    private val _recents = MutableStateFlow(readList(K_RECENTS))
    val recents: StateFlow<List<String>> = _recents.asStateFlow()

    fun pushRecent(id: String) {
        val list = ArrayList(_recents.value)
        list.remove(id)
        list.add(0, id)
        while (list.size > MAX_RECENTS) list.removeAt(list.size - 1)
        _recents.value = list
        writeList(K_RECENTS, list)
    }

    // ------------------------------------------------------------------ songs added with the file picker
    private val _imported = MutableStateFlow(readTracks(K_IMPORTED))
    val imported: StateFlow<List<Track>> = _imported.asStateFlow()

    fun addImported(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        val map = LinkedHashMap<String, Track>()
        _imported.value.forEach { map[it.id] = it }
        tracks.forEach { map[it.id] = it }
        val list = map.values.toList()
        _imported.value = list
        writeTracks(K_IMPORTED, list)
    }

    // ------------------------------------------------------------------ playlists
    private val _playlists = MutableStateFlow(readPlaylists())
    val playlists: StateFlow<List<Playlist>> = _playlists.asStateFlow()

    fun createPlaylist(name: String, firstTrackId: String? = null): String {
        val id = UUID.randomUUID().toString()
        val tracks = if (firstTrackId != null) listOf(firstTrackId) else emptyList()
        savePlaylists(_playlists.value + Playlist(id, name.trim().ifEmpty { "New playlist" }, tracks))
        return id
    }

    fun renamePlaylist(id: String, name: String) {
        savePlaylists(_playlists.value.map { if (it.id == id) it.copy(name = name.trim().ifEmpty { it.name }) else it })
    }

    fun deletePlaylist(id: String) {
        savePlaylists(_playlists.value.filter { it.id != id })
    }

    fun addToPlaylist(playlistId: String, trackId: String) {
        savePlaylists(_playlists.value.map {
            if (it.id == playlistId && !it.trackIds.contains(trackId)) it.copy(trackIds = it.trackIds + trackId) else it
        })
    }

    fun removeFromPlaylist(playlistId: String, trackId: String) {
        savePlaylists(_playlists.value.map {
            if (it.id == playlistId) it.copy(trackIds = it.trackIds.filter { id -> id != trackId }) else it
        })
    }

    private fun savePlaylists(list: List<Playlist>) {
        _playlists.value = list
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("name", p.name)
                    .put("tracks", JSONArray(p.trackIds))
            )
        }
        sp.edit().putString(K_PLAYLISTS, arr.toString()).apply()
    }

    private fun readPlaylists(): List<Playlist> {
        val s = sp.getString(K_PLAYLISTS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(s)
            List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                val ids = o.optJSONArray("tracks")
                Playlist(
                    id = o.getString("id"),
                    name = o.optString("name", "Playlist"),
                    trackIds = if (ids == null) emptyList() else List(ids.length()) { ids.getString(it) },
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    // ------------------------------------------------------------------ last playback session
    fun saveSession(s: Session) {
        val o = JSONObject()
            .put("ids", JSONArray(s.ids))
            .put("index", s.index)
            .put("pos", s.positionMs)
            .put("source", s.source)
            .put("shuffle", s.shuffle)
            .put("original", JSONArray(s.original))
        sp.edit().putString(K_SESSION, o.toString()).apply()
    }

    fun loadSession(): Session? {
        val s = sp.getString(K_SESSION, null) ?: return null
        return try {
            val o = JSONObject(s)
            val ids = o.getJSONArray("ids")
            val orig = o.optJSONArray("original")
            Session(
                ids = List(ids.length()) { ids.getString(it) },
                index = o.optInt("index", 0),
                positionMs = o.optLong("pos", 0L),
                source = o.optString("source", ""),
                shuffle = o.optBoolean("shuffle", false),
                original = if (orig == null) emptyList() else List(orig.length()) { orig.getString(it) },
            )
        } catch (e: Exception) {
            null
        }
    }

    // ------------------------------------------------------------------ simple settings
    var shuffle: Boolean
        get() = sp.getBoolean("shuffle", false)
        set(value) = sp.edit().putBoolean("shuffle", value).apply()

    var repeatMode: Int
        get() = sp.getInt("repeat", 0)
        set(value) = sp.edit().putInt("repeat", value).apply()

    var speed: Float
        get() = sp.getFloat("speed", 1f)
        set(value) = sp.edit().putFloat("speed", value).apply()

    // ------------------------------------------------------------------ helpers
    private fun readList(key: String): List<String> {
        val s = sp.getString(key, null) ?: return emptyList()
        return try {
            val arr = JSONArray(s)
            List(arr.length()) { arr.getString(it) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun writeList(key: String, list: List<String>) {
        sp.edit().putString(key, JSONArray(list).toString()).apply()
    }

    private fun writeTracks(key: String, list: List<Track>) {
        val arr = JSONArray()
        list.forEach { t ->
            arr.put(
                JSONObject()
                    .put("id", t.id)
                    .put("title", t.title)
                    .put("artist", t.artist)
                    .put("album", t.album)
                    .put("dur", t.durationMs)
                    .put("added", t.dateAdded)
            )
        }
        sp.edit().putString(key, arr.toString()).apply()
    }

    private fun readTracks(key: String): List<Track> {
        val s = sp.getString(key, null) ?: return emptyList()
        return try {
            val arr = JSONArray(s)
            List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                Track(
                    id = o.getString("id"),
                    title = o.optString("title", "Unknown title"),
                    artist = o.optString("artist", "Unknown artist"),
                    album = o.optString("album", "Unknown album"),
                    durationMs = o.optLong("dur", 0L),
                    dateAdded = o.optLong("added", 0L),
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private companion object {
        const val K_FAVORITES = "favorites"
        const val K_RECENTS = "recents"
        const val K_IMPORTED = "imported"
        const val K_PLAYLISTS = "playlists"
        const val K_SESSION = "session"
        const val MAX_RECENTS = 60
    }
}
