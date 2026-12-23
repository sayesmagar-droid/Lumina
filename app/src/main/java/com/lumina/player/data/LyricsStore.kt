package com.lumina.player.data

class LyricsStore(private val context: android.content.Context) {
    private val cache = mutableMapOf<String, String?>()
    fun lyrics(track: Track): String? = cache.getOrPut(track.id) { null }
}
