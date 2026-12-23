package com.lumina.player

import android.app.Application
import com.lumina.player.data.ArtworkStore
import com.lumina.player.data.LyricsStore
import com.lumina.player.data.MusicLibrary
import com.lumina.player.data.Prefs
import com.lumina.player.playback.PlayerController

/**
 * Creates the long-lived objects once. The playback service and the screens share them,
 * which is what lets the music keep playing while the UI comes and goes.
 */
class LuminaApp : Application() {
    lateinit var prefs: Prefs
        private set
    lateinit var library: MusicLibrary
        private set
    lateinit var artwork: ArtworkStore
        private set
    lateinit var lyrics: LyricsStore
        private set
    lateinit var player: PlayerController
        private set

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        library = MusicLibrary(this, prefs)
        artwork = ArtworkStore(this)
        lyrics = LyricsStore(this)
        player = PlayerController(this, library, prefs)
    }
}
