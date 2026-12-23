package com.lumina.player.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lumina.player.data.Track
import com.lumina.player.data.TrackColors
import com.lumina.player.playback.PlayerUiState
import com.lumina.player.ui.library.LibraryScreen
import com.lumina.player.ui.player.NowPlayingScreen
import kotlinx.coroutines.delay

@Composable
fun LuminaRoot() {
    val app = rememberApp()
    val context = LocalContext.current
    val ui by app.player.state.collectAsState()

    var showPlayer by rememberSaveable { mutableStateOf(false) }
    var showDiscover by rememberSaveable { mutableStateOf(false) }
    var decided by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) { app.player.connect() }

    // Fetch real cover art & inject into artwork store whenever current track changes
    LaunchedEffect(ui.current?.id) {
        val cur = ui.current ?: return@LaunchedEffect
        val bmp = RemoteCoverFetcher.load(context, cur)
        if (bmp != null) RemoteCoverFetcher.inject(app.artwork, cur.id, bmp)
    }

    LaunchedEffect(ui.ready) {
        if (ui.ready && !decided) {
            decided = true
            showPlayer = ui.current != null
        }
    }
    LaunchedEffect(Unit) {
        delay(2500)
        if (!decided) decided = true
    }
    LaunchedEffect(ui.current == null) {
        if (ui.current == null) showPlayer = false
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(LuminaColors.Bg)
            .drawBehind {
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(LuminaColors.NeonCyan.copy(alpha = 0.32f), Color.Transparent),
                        center = Offset(size.width * 0.2f, size.height * 0.15f),
                        radius = size.width * 1.15f
                    )
                )
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(Color(0xFF1D4ED8).copy(alpha = 0.42f), Color.Transparent),
                        center = Offset(size.width * 0.85f, size.height * 0.55f),
                        radius = size.width * 1.25f
                    )
                )
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(LuminaColors.NeonViolet.copy(alpha = 0.28f), Color.Transparent),
                        center = Offset(size.width * 0.5f, size.height * 0.95f),
                        radius = size.width
                    )
                )
            }
    ) {
        if (decided) {
            LibraryScreen(ui = ui, onOpenPlayer = { showPlayer = true })

            val track = ui.current
            if (track != null && !showPlayer) {
                AnimatedVisibility(
                    visible = !showDiscover,
                    modifier = Modifier.align(Alignment.BottomCenter),
                    enter = slideInVertically(tween(320, easing = FastOutSlowInEasing)) { it } + fadeIn(tween(240)),
                    exit = slideOutVertically(tween(260, easing = FastOutSlowInEasing)) { it } + fadeOut(tween(200)),
                ) {
                    MiniPlayer(ui = ui, track = track, onOpen = { showPlayer = true })
                }
            }

            // Floating blue glass Discover button
            if (!showPlayer && !showDiscover) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .padding(end = 16.dp, bottom = 92.dp)
                ) {
                    GlassButton(
                        onClick = { showDiscover = true },
                        size = 54.dp,
                        colors = { TrackColors.Default },
                        style = GlassStyle.Accent,
                    ) {
                        Text("✦", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        BackHandler(enabled = showDiscover) { showDiscover = false }
        BackHandler(enabled = showPlayer && !showDiscover) { showPlayer = false }

        AnimatedVisibility(
            visible = showDiscover,
            enter = slideInVertically(tween(360, easing = FastOutSlowInEasing)) { it } + fadeIn(tween(240)),
            exit = slideOutVertically(tween(300, easing = FastOutSlowInEasing)) { it } + fadeOut(tween(220)),
        ) {
            DiscoverScreen(onClose = { showDiscover = false }, onPlayed = { showDiscover = false; showPlayer = true })
        }

        AnimatedVisibility(
            visible = showPlayer && ui.current != null && !showDiscover,
            enter = slideInVertically(tween(460, easing = FastOutSlowInEasing)) { it } + fadeIn(tween(300)),
            exit = slideOutVertically(tween(340, easing = FastOutSlowInEasing)) { it } + fadeOut(tween(260)),
        ) {
            Box(Modifier.fillMaxSize()) {
                RemoteCoverBackdrop(track = ui.current)
                NowPlayingScreen(onClose = { showPlayer = false })
            }
        }
    }
}

@Composable
private fun MiniPlayer(
    ui: PlayerUiState,
    track: Track,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val app = rememberApp()
    val colors by produceState(TrackColors.Default, track.id) {
        value = app.artwork.get(track).colors
    }
    val shape = RoundedCornerShape(33.dp)
    Row(
        modifier
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .fillMaxWidth()
            .height(66.dp)
            .glass(shape, { colors }, GlassStyle.Pill)
            .clip(shape)
            .clickable(onClick = onOpen)
            .padding(start = 9.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ArtThumb(track = track, size = 48.dp, corner = 24.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                track.title,
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                track.artist,
                color = Color.White.copy(alpha = 0.72f),
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        GlassButton(
            onClick = { app.player.togglePlay() },
            size = 46.dp,
            colors = { colors },
            style = GlassStyle.Accent,
        ) {
            Crossfade(targetState = ui.playWhenReady, animationSpec = tween(160), label = "miniPlayPause") { playing ->
                LIcon(if (playing) LIcons.Pause else LIcons.Play, iconSize = 22.dp)
            }
        }
    }
}
