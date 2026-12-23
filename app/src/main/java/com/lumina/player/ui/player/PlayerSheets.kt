package com.lumina.player.ui.player

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lumina.player.data.Track
import com.lumina.player.data.TrackColors
import com.lumina.player.playback.PlayerUiState
import com.lumina.player.ui.ActionRow
import com.lumina.player.ui.ArtThumb
import com.lumina.player.ui.GlassSheet
import com.lumina.player.ui.LIcons
import com.lumina.player.ui.NameDialog
import com.lumina.player.ui.rememberApp
import kotlin.math.abs

fun speedLabel(speed: Float): String =
    if (abs(speed - 1f) < 0.01f) "Normal" else "${trimmed(speed)}×"

private fun trimmed(v: Float): String {
    val s = String.format(java.util.Locale.US, "%.2f", v).trimEnd('0').trimEnd('.')
    return s.ifEmpty { "1" }
}

/** The "..." menu of the Now Playing screen. */
@Composable
fun MoreSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    ui: PlayerUiState,
    isFavorite: Boolean,
    colors: () -> TrackColors,
    onFavorite: () -> Unit,
    onLyrics: () -> Unit,
    onSleep: () -> Unit,
    onSpeed: () -> Unit,
    onPlaylist: () -> Unit,
    onQueue: () -> Unit,
) {
    GlassSheet(visible = visible, onDismiss = onDismiss, colors = colors) {
        val track = ui.current
        if (track != null) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ArtThumb(track = track, size = 54.dp, corner = 12.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        track.title,
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        track.artist,
                        color = Color.White.copy(alpha = 0.6f),
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
        }
        ActionRow("Queue", onQueue, LIcons.Queue, trailing = "${ui.queue.size} songs")
        ActionRow(
            label = if (isFavorite) "Remove from favorites" else "Add to favorites",
            onClick = onFavorite,
            icon = if (isFavorite) LIcons.Heart else LIcons.HeartOutline,
        )
        ActionRow("Add to playlist", onPlaylist, LIcons.PlaylistAdd)
        ActionRow("Add or edit lyrics", onLyrics, LIcons.MusicNote)
        ActionRow(
            label = "Sleep timer",
            onClick = onSleep,
            icon = LIcons.Moon,
            trailing = if (ui.sleepEndsAtMs > 0L) {
                val min = ((ui.sleepEndsAtMs - System.currentTimeMillis()) / 60_000L + 1L).coerceAtLeast(1L)
                "$min min left"
            } else {
                "Off"
            },
        )
        ActionRow("Playback speed", onSpeed, LIcons.Speed, trailing = speedLabel(ui.speed))
        Spacer(Modifier.height(14.dp))
    }
}

@Composable
fun SleepSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    ui: PlayerUiState,
    colors: () -> TrackColors,
    onPick: (Int) -> Unit,
) {
    GlassSheet(visible = visible, onDismiss = onDismiss, colors = colors) {
        Text(
            "Sleep timer",
            color = Color.White,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 6.dp),
        )
        Text(
            "The music fades out and pauses by itself.",
            color = Color.White.copy(alpha = 0.55f),
            fontSize = 14.sp,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp),
        )
        if (ui.sleepEndsAtMs > 0L) {
            val min = ((ui.sleepEndsAtMs - System.currentTimeMillis()) / 60_000L + 1L).coerceAtLeast(1L)
            ActionRow("Turn off timer ($min min left)", { onPick(0) }, LIcons.Close)
        }
        for (m in listOf(15, 30, 45, 60, 90)) {
            ActionRow("$m minutes", { onPick(m) }, LIcons.Moon)
        }
        Spacer(Modifier.height(14.dp))
    }
}

@Composable
fun SpeedSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    ui: PlayerUiState,
    colors: () -> TrackColors,
    onPick: (Float) -> Unit,
) {
    GlassSheet(visible = visible, onDismiss = onDismiss, colors = colors) {
        Text(
            "Playback speed",
            color = Color.White,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp),
        )
        for (s in listOf(0.75f, 0.9f, 1.0f, 1.1f, 1.25f, 1.5f, 2.0f)) {
            val selected = abs(ui.speed - s) < 0.01f
            ActionRow(
                label = speedLabel(s),
                onClick = { onPick(s) },
                icon = if (selected) LIcons.Check else null,
                reserveIconSpace = true,
            )
        }
        Spacer(Modifier.height(14.dp))
    }
}

@Composable
fun PlaylistSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    track: Track?,
    colors: () -> TrackColors,
) {
    val app = rememberApp()
    val playlists by app.prefs.playlists.collectAsState()
    var creating by remember { mutableStateOf(false) }

    GlassSheet(visible = visible, onDismiss = onDismiss, colors = colors) {
        Text(
            "Add to playlist",
            color = Color.White,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp),
        )
        ActionRow("New playlist", { creating = true }, LIcons.Add)
        Column(
            Modifier
                .heightIn(max = 340.dp)
                .verticalScroll(rememberScrollState())
        ) {
            for (p in playlists) {
                val has = track != null && p.trackIds.contains(track.id)
                ActionRow(
                    label = p.name,
                    onClick = {
                        if (track != null && !has) app.prefs.addToPlaylist(p.id, track.id)
                        onDismiss()
                    },
                    icon = if (has) LIcons.Check else LIcons.PlaylistAdd,
                    trailing = "${p.trackIds.size}",
                )
            }
        }
        if (playlists.isEmpty()) {
            Text(
                "You have no playlists yet.",
                color = Color.White.copy(alpha = 0.5f),
                fontSize = 14.sp,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
        }
        Spacer(Modifier.height(14.dp))
    }

    if (creating) {
        NameDialog(
            title = "New playlist",
            confirmLabel = "Create",
            onDismiss = { creating = false },
            onConfirm = { name ->
                if (track != null) app.prefs.createPlaylist(name, track.id) else app.prefs.createPlaylist(name)
                creating = false
                onDismiss()
            },
        )
    }
}
