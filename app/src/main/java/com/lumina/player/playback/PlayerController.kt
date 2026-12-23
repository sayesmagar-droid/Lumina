package com.lumina.player.playback

import android.app.Application
import android.content.ComponentName
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.lumina.player.data.MusicLibrary
import com.lumina.player.data.Prefs
import com.lumina.player.data.Session
import com.lumina.player.data.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The UI's one and only door to playback.
 *
 *   Compose screens  <-->  PlayerController  <-->  MediaController  <-->  PlaybackService (ExoPlayer)
 *
 * It lives as long as the app process, so the screens can come and go while the music keeps playing.
 * Screens observe [state]; they never touch ExoPlayer.
 */
class PlayerController(
    private val app: Application,
    private val library: MusicLibrary,
    private val prefs: Prefs,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var controller: MediaController? = null
    private var connecting = false

    private val _state = MutableStateFlow(
        PlayerUiState(shuffle = prefs.shuffle, repeat = prefs.repeatMode, speed = prefs.speed)
    )
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    /** The order the queue had before shuffle was switched on, so we can restore it. */
    private var originalOrder: List<String> = emptyList()
    private var sourceLabel: String = ""
    private var sleepJob: Job? = null
    private var saveJob: Job? = null
    private var lastRecentId: String? = null

    // ------------------------------------------------------------------ connection
    fun connect() {
        if (controller != null || connecting) return
        connecting = true
        val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
        val future = MediaController.Builder(app, token).buildAsync()
        future.addListener({
            connecting = false
            val c = try {
                future.get()
            } catch (e: Exception) {
                null
            }
            if (c != null) {
                controller = c
                c.addListener(listener)
                scope.launch { restoreIfNeeded(c) }
            }
        }, ContextCompat.getMainExecutor(app))
    }

    private suspend fun restoreIfNeeded(c: MediaController) {
        library.ensureLoaded()
        val saved = prefs.loadSession()
        if (c.mediaItemCount > 0) {
            // The service was already playing (the app was re-opened): adopt what it has.
            if (saved != null) {
                sourceLabel = saved.source
                originalOrder = saved.original
                _state.update { it.copy(shuffle = saved.shuffle) }
            }
        } else if (saved != null) {
            val tracks = saved.ids.mapNotNull { library.trackFor(it) }
            if (tracks.isNotEmpty()) {
                val wantedId = saved.ids.getOrNull(saved.index)
                val found = tracks.indexOfFirst { it.id == wantedId }
                val startIndex = if (found >= 0) found else 0
                sourceLabel = saved.source
                originalOrder = saved.original
                c.repeatMode = prefs.repeatMode
                c.setPlaybackSpeed(prefs.speed)
                c.setMediaItems(tracks.map { toMediaItem(it) }, startIndex, saved.positionMs)
                c.prepare() // stays paused until the user presses play
                _state.update { it.copy(shuffle = saved.shuffle) }
            }
        }
        refresh(rebuildQueue = true)
        _state.update { it.copy(ready = true) }
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            refresh(rebuildQueue = events.contains(Player.EVENT_TIMELINE_CHANGED))
            if (events.containsAny(
                    Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_IS_PLAYING_CHANGED,
                    Player.EVENT_TIMELINE_CHANGED
                )
            ) {
                scheduleSave()
            }
            if (events.contains(Player.EVENT_IS_PLAYING_CHANGED) && player.isPlaying) recordRecent()
        }

        override fun onPlayerError(error: PlaybackException) {
            // A broken file should not stop the music: jump to the next song.
            val c = controller ?: return
            if (c.hasNextMediaItem()) {
                c.seekToNextMediaItem()
                c.prepare()
                c.play()
            }
        }
    }

    private fun refresh(rebuildQueue: Boolean) {
        val c = controller ?: return
        _state.update { old ->
            val queue = if (rebuildQueue) buildQueue(c) else old.queue
            val index = if (queue.isEmpty()) -1 else c.currentMediaItemIndex.coerceIn(0, queue.size - 1)
            old.copy(
                queue = queue,
                index = index,
                playWhenReady = c.playWhenReady && c.playbackState != Player.STATE_ENDED,
                isPlaying = c.isPlaying,
                repeat = c.repeatMode,
                speed = c.playbackParameters.speed,
                source = sourceLabel,
            )
        }
    }

    private fun buildQueue(c: MediaController): List<Track> {
        val n = c.mediaItemCount
        val out = ArrayList<Track>(n)
        for (i in 0 until n) {
            val item = c.getMediaItemAt(i)
            out.add(library.trackFor(item.mediaId) ?: fallbackTrack(item))
        }
        return out
    }

    private fun fallbackTrack(item: MediaItem): Track = Track(
        id = item.mediaId,
        title = item.mediaMetadata.title?.toString() ?: "Unknown title",
        artist = item.mediaMetadata.artist?.toString() ?: "Unknown artist",
        album = item.mediaMetadata.albumTitle?.toString() ?: "Unknown album",
        durationMs = 0L,
    )

    private fun toMediaItem(t: Track): MediaItem = MediaItem.Builder()
        .setMediaId(t.id)
        .setUri(t.uri)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(t.title)
                .setArtist(t.artist)
                .setAlbumTitle(t.album)
                .setArtworkUri(t.uri) // our BitmapLoader turns this into the cover for the notification
                .build()
        )
        .build()

    // ------------------------------------------------------------------ position (read by the UI every frame)
    fun positionMs(): Long = (controller?.currentPosition ?: 0L).coerceAtLeast(0L)

    fun durationMs(): Long {
        val d = controller?.duration ?: C.TIME_UNSET
        return if (d == C.TIME_UNSET || d < 0L) 0L else d
    }

    // ------------------------------------------------------------------ starting playback
    /** Replaces the queue with [tracks] and starts playing at [startIndex]. */
    fun playTracks(tracks: List<Track>, startIndex: Int, source: String) {
        val c = controller ?: return
        if (tracks.isEmpty()) return
        var list = tracks
        var start = startIndex.coerceIn(0, tracks.lastIndex)
        if (list.size > MAX_QUEUE) {
            // keep very large libraries responsive: queue a window around the tapped song
            val from = (start - 200).coerceAtLeast(0)
            val to = (from + MAX_QUEUE).coerceAtMost(list.size)
            list = list.subList(from, to)
            start -= from
        }
        originalOrder = list.map { it.id }
        var queue: List<Track> = list
        if (_state.value.shuffle) {
            val first = list[start]
            queue = listOf(first) + list.filterIndexed { i, _ -> i != start }.shuffled()
            start = 0
        }
        sourceLabel = source
        c.setMediaItems(queue.map { toMediaItem(it) }, start, C.TIME_UNSET)
        c.prepare()
        c.play()
        scheduleSave()
    }

    /** "Shuffle play": turns shuffle on and starts at a random song. */
    fun shufflePlay(tracks: List<Track>, source: String) {
        if (tracks.isEmpty()) return
        setShuffleFlag(true)
        playTracks(tracks, tracks.indices.random(), source)
    }

    // ------------------------------------------------------------------ transport
    fun togglePlay() {
        val c = controller ?: return
        if (c.mediaItemCount == 0) return
        when {
            c.playbackState == Player.STATE_ENDED -> {
                c.seekTo(0, C.TIME_UNSET)
                c.play()
            }
            c.playWhenReady -> c.pause()
            else -> {
                if (c.playbackState == Player.STATE_IDLE) c.prepare()
                c.play()
            }
        }
    }

    fun next() {
        val c = controller ?: return
        c.seekToNextMediaItem()
        c.play()
    }

    fun previous() {
        val c = controller ?: return
        c.seekToPreviousMediaItem()
        c.play()
    }

    fun seekTo(ms: Long) {
        controller?.seekTo(ms.coerceAtLeast(0L))
    }

    fun playIndex(index: Int) {
        val c = controller ?: return
        if (index !in 0 until c.mediaItemCount) return
        c.seekTo(index, C.TIME_UNSET)
        c.play()
    }

    fun toggleRepeat() {
        val c = controller ?: return
        val next = when (c.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        c.repeatMode = next
        prefs.repeatMode = next
    }

    fun setSpeed(speed: Float) {
        controller?.setPlaybackSpeed(speed)
        prefs.speed = speed
        _state.update { it.copy(speed = speed) }
    }

    // ------------------------------------------------------------------ shuffle = re-order the queue
    fun toggleShuffle() {
        val turnOn = !_state.value.shuffle
        setShuffleFlag(turnOn)
        val c = controller ?: return
        val n = c.mediaItemCount
        if (n < 2) return

        val cur = c.currentMediaItemIndex
        val items = (0 until n).map { c.getMediaItemAt(it) }
        val playing = items[cur]

        val newOrder: List<MediaItem> = if (turnOn) {
            originalOrder = items.map { it.mediaId }
            listOf(playing) + items.filterIndexed { i, _ -> i != cur }.shuffled()
        } else {
            val position = HashMap<String, Int>()
            originalOrder.forEachIndexed { i, id -> position[id] = i }
            items.sortedBy { position[it.mediaId] ?: Int.MAX_VALUE }
        }

        // Re-arrange everything around the song that is playing, without interrupting it.
        val newIndex = newOrder.indexOfFirst { it.mediaId == playing.mediaId }.coerceAtLeast(0)
        if (cur + 1 < n) c.removeMediaItems(cur + 1, n)
        if (cur > 0) c.removeMediaItems(0, cur)
        val before = newOrder.subList(0, newIndex)
        val after = newOrder.subList(newIndex + 1, newOrder.size)
        if (after.isNotEmpty()) c.addMediaItems(1, after)
        if (before.isNotEmpty()) c.addMediaItems(0, before)
        scheduleSave()
    }

    private fun setShuffleFlag(on: Boolean) {
        prefs.shuffle = on
        _state.update { it.copy(shuffle = on) }
    }

    // ------------------------------------------------------------------ queue editing
    fun playNext(track: Track) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) {
            playTracks(listOf(track), 0, "Queue")
            return
        }
        val cur = c.currentMediaItemIndex
        val existing = indexOfId(c, track.id)
        when {
            existing == cur -> return
            existing >= 0 -> c.moveMediaItem(existing, if (existing < cur) cur else cur + 1)
            else -> c.addMediaItem(cur + 1, toMediaItem(track))
        }
        scheduleSave()
    }

    fun addToQueue(track: Track) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) {
            playTracks(listOf(track), 0, "Queue")
            return
        }
        if (indexOfId(c, track.id) >= 0) return
        c.addMediaItem(toMediaItem(track))
        originalOrder = originalOrder + track.id
        scheduleSave()
    }

    fun removeAt(index: Int) {
        controller?.removeMediaItem(index)
    }

    fun moveItem(from: Int, to: Int) {
        controller?.moveMediaItem(from, to)
    }

    private fun indexOfId(c: MediaController, id: String): Int {
        for (i in 0 until c.mediaItemCount) if (c.getMediaItemAt(i).mediaId == id) return i
        return -1
    }

    // ------------------------------------------------------------------ sleep timer
    fun setSleepTimer(minutes: Int) {
        sleepJob?.cancel()
        controller?.volume = 1f
        if (minutes <= 0) {
            _state.update { it.copy(sleepEndsAtMs = 0L) }
            return
        }
        val endAt = System.currentTimeMillis() + minutes * 60_000L
        _state.update { it.copy(sleepEndsAtMs = endAt) }
        sleepJob = scope.launch {
            val fadeMs = 10_000L
            delay((endAt - fadeMs - System.currentTimeMillis()).coerceAtLeast(0L))
            // gentle fade-out over the last 10 seconds
            while (true) {
                val left = endAt - System.currentTimeMillis()
                if (left <= 0L) break
                controller?.volume = (left.toFloat() / fadeMs).coerceIn(0f, 1f)
                delay(100)
            }
            controller?.pause()
            controller?.volume = 1f
            _state.update { it.copy(sleepEndsAtMs = 0L) }
        }
    }

    // ------------------------------------------------------------------ remembering things
    fun toggleFavorite(track: Track): Boolean = prefs.toggleFavorite(track.id)

    private fun recordRecent() {
        val id = _state.value.current?.id ?: return
        if (id != lastRecentId) {
            lastRecentId = id
            prefs.pushRecent(id)
        }
    }

    private fun scheduleSave() {
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(700)
            saveNow()
        }
    }

    /** Remembers the queue and position so the next launch can continue where we stopped. */
    fun saveNow() {
        val c = controller ?: return
        val s = _state.value
        if (s.queue.isEmpty()) return
        prefs.saveSession(
            Session(
                ids = s.queue.map { it.id },
                index = s.index,
                positionMs = c.currentPosition.coerceAtLeast(0L),
                source = sourceLabel,
                shuffle = s.shuffle,
                original = originalOrder,
            )
        )
    }

    private companion object {
        const val MAX_QUEUE = 1500
    }
}
