package com.lumina.player.data

import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp as lerpColor

/**
 * One song. [id] is the content:// URI of the audio file, which makes it unique and
 * lets us open the file directly.
 */
@Immutable
data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val dateAdded: Long = 0L,
) {
    val uri: Uri get() = Uri.parse(id)
    val albumKey: String get() = "$album\u0000$artist"
}

@Immutable
data class Playlist(
    val id: String,
    val name: String,
    val trackIds: List<String>,
)

/** What we remember between app launches so playback can continue where it stopped. */
data class Session(
    val ids: List<String>,
    val index: Int,
    val positionMs: Long,
    val source: String,
    val shuffle: Boolean,
    val original: List<String>,
)

/** Colors pulled from the album artwork. Everything on the Now Playing screen is tinted with these. */
@Immutable
data class TrackColors(
    val top: Color,
    val bottom: Color,
    val accent: Color,
    val glow: Color,
) {
    companion object {
        val Default = TrackColors(
            top = Color(0xFF1B1F4D),
            bottom = Color(0xFF080A1E),
            accent = Color(0xFF6C7BFF),
            glow = Color(0xFF4A5BFF),
        )
    }
}

fun lerpColors(a: TrackColors, b: TrackColors, f: Float): TrackColors = TrackColors(
    top = lerpColor(a.top, b.top, f),
    bottom = lerpColor(a.bottom, b.bottom, f),
    accent = lerpColor(a.accent, b.accent, f),
    glow = lerpColor(a.glow, b.glow, f),
)
