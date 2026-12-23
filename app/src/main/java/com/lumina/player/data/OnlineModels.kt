package com.lumina.player.data

fun makeOnlineTrack(title: String, artist: String, album: String, durationMs: Long, uri: String, coverUri: String): Track {
    return Track(
        id = "online_${title.hashCode()}_${artist.hashCode()}",
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs,
        dateAdded = 0L,
    )
}
