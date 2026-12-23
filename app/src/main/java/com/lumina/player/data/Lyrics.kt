package com.lumina.player.data

import android.content.Context
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

@Immutable
data class SyncedLine(val timeMs: Long, val text: String)

sealed interface Lyrics {
    /** Nothing saved for this song. */
    object None : Lyrics

    /** Plain text, no timestamps. */
    class Plain(val lines: List<String>) : Lyrics

    /** LRC lyrics: every line has a time, so we can follow along with playback. */
    class Synced(val lines: List<SyncedLine>) : Lyrics
}

/** Reads the common ".lrc" format:  [01:23.45]some line  (and also plain text). */
object LrcParser {
    private val timeTag = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
    private val wordTag = Regex("""<\d{1,3}:\d{1,2}(?:[.:]\d{1,3})?>""")
    private val metaTag = Regex("""^\[([A-Za-z]+):(.*)]$""")

    fun parse(text: String): Lyrics {
        var offset = 0L
        val timed = ArrayList<SyncedLine>()
        val plain = ArrayList<String>()

        for (raw in text.lines()) {
            val line = raw.trim()
            if (line.isEmpty()) {
                plain.add("")
                continue
            }
            val tags = timeTag.findAll(line).toList()
            if (tags.isEmpty()) {
                val meta = metaTag.matchEntire(line)
                if (meta != null) {
                    // [ar:Artist] [ti:Title] [offset:+200] ...
                    if (meta.groupValues[1].equals("offset", ignoreCase = true)) {
                        offset = meta.groupValues[2].trim().toLongOrNull() ?: 0L
                    }
                    continue
                }
                plain.add(wordTag.replace(line, "").trim())
                continue
            }
            val body = wordTag.replace(line.substring(tags.last().range.last + 1), "").trim()
            for (t in tags) {
                val minutes = t.groupValues[1].toLong()
                val seconds = t.groupValues[2].toLong()
                val frac = t.groupValues[3]
                val millis = when (frac.length) {
                    0 -> 0L
                    1 -> frac.toLong() * 100
                    2 -> frac.toLong() * 10
                    else -> frac.take(3).toLong()
                }
                timed.add(SyncedLine(minutes * 60_000L + seconds * 1000L + millis - offset, body))
            }
        }

        val synced = timed.filter { it.text.isNotEmpty() }.sortedBy { it.timeMs }
        if (synced.isNotEmpty()) return Lyrics.Synced(synced)

        val cleaned = ArrayList<String>()
        for (l in plain) {
            // collapse runs of blank lines
            if (l.isEmpty() && (cleaned.isEmpty() || cleaned.last().isEmpty())) continue
            cleaned.add(l)
        }
        while (cleaned.isNotEmpty() && cleaned.last().isEmpty()) cleaned.removeAt(cleaned.size - 1)
        return if (cleaned.isEmpty()) Lyrics.None else Lyrics.Plain(cleaned)
    }
}

/** Lyrics the user loaded or pasted. They live in the app's private folder on the phone. */
class LyricsStore(context: Context) {
    private val dir = File(context.applicationContext.filesDir, "lyrics").apply { mkdirs() }
    private val cache = ConcurrentHashMap<String, Lyrics>()

    private val _version = MutableStateFlow(0)
    /** Goes up every time lyrics are saved or removed, so screens know to reload. */
    val version: StateFlow<Int> = _version.asStateFlow()

    suspend fun load(track: Track): Lyrics {
        cache[track.id]?.let { return it }
        return withContext(Dispatchers.IO) {
            val f = fileFor(track)
            val result = if (f.exists()) {
                try {
                    LrcParser.parse(f.readText())
                } catch (e: Exception) {
                    Lyrics.None
                }
            } else {
                Lyrics.None
            }
            cache[track.id] = result
            result
        }
    }

    /** Returns the saved raw text (for the editor). */
    suspend fun rawText(track: Track): String = withContext(Dispatchers.IO) {
        val f = fileFor(track)
        if (f.exists()) {
            try {
                f.readText()
            } catch (e: Exception) {
                ""
            }
        } else {
            ""
        }
    }

    suspend fun save(track: Track, text: String) {
        withContext(Dispatchers.IO) {
            val f = fileFor(track)
            if (text.isBlank()) {
                f.delete()
            } else {
                f.writeText(text)
            }
            cache.remove(track.id)
        }
        _version.value = _version.value + 1
    }

    private fun fileFor(track: Track): File {
        val digest = MessageDigest.getInstance("SHA-1").digest(track.id.toByteArray())
        val name = digest.joinToString("") { "%02x".format(it) }
        return File(dir, "$name.txt")
    }
}
