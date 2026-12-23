package com.lumina.player.playback

import android.app.PendingIntent
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.lumina.player.LuminaApp
import com.lumina.player.MainActivity
import com.lumina.player.R
import com.lumina.player.data.ArtworkStore
import com.lumina.player.data.MusicLibrary
import com.lumina.player.data.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * The playback engine. It owns the ExoPlayer and lives in a foreground service, so music keeps
 * playing when the app is minimized or the screen is locked. The Android media notification,
 * lock-screen controls and Bluetooth/headset buttons all talk to the MediaSession created here.
 * The UI never touches ExoPlayer directly: it only talks to this session (see PlayerController).
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val app = application as LuminaApp

        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true
            )
            .setHandleAudioBecomingNoisy(true) // pause when headphones are unplugged
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()

        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        session = MediaSession.Builder(this, player)
            .setSessionActivity(openApp)
            .setBitmapLoader(ArtworkBitmapLoader(app.artwork, app.library))
            .build()

        val provider = DefaultMediaNotificationProvider.Builder(this).build()
        provider.setSmallIcon(R.drawable.ic_notification)
        setMediaNotificationProvider(provider)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        // The user swiped the app away: keep playing if music is playing, otherwise shut down.
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}

/**
 * Gives the notification and lock screen the same album cover we show in the app.
 * Our MediaItems store the song's own URI as "artwork URI"; this loader turns it into a bitmap.
 */
@OptIn(UnstableApi::class)
private class ArtworkBitmapLoader(
    private val store: ArtworkStore,
    private val library: MusicLibrary,
) : BitmapLoader {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun supportsMimeType(mimeType: String): Boolean = true

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> {
        val future = SettableFuture.create<Bitmap>()
        scope.launch {
            val bmp = try {
                BitmapFactory.decodeByteArray(data, 0, data.size)
            } catch (e: Exception) {
                null
            }
            if (bmp != null) future.set(bmp) else future.setException(IllegalArgumentException("Cannot decode artwork"))
        }
        return future
    }

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> {
        val future = SettableFuture.create<Bitmap>()
        scope.launch {
            try {
                val id = uri.toString()
                val track = library.trackFor(id) ?: Track(id, "", "", "", 0L)
                future.set(store.notificationBitmap(track))
            } catch (e: Exception) {
                future.setException(e)
            }
        }
        return future
    }
}
