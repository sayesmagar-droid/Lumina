package com.lumina.player.ui.player

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.lumina.player.data.Track
import com.lumina.player.data.TrackColors
import com.lumina.player.playback.PlayerUiState
import com.lumina.player.ui.GlassButton
import com.lumina.player.ui.GlassStyle
import com.lumina.player.ui.LIcon
import com.lumina.player.ui.LIcons
import com.lumina.player.ui.LuminaColors
import com.lumina.player.ui.formatTime
import com.lumina.player.ui.glass
import com.lumina.player.ui.rememberApp
import kotlin.math.abs

private enum class Sheet { None, More, Queue, Sleep, Speed, Playlist }

/**
 * The full-screen Now Playing interface.
 *
 * Layers (back to front):  Backdrop (blurred artwork + lighting)
 *                          -> artwork cards, top bar, title pill   (swipeable area)
 *                          -> progress bar, controls, lyrics
 *                          -> sheets and the expanded lyrics view
 * Everything that moves during a swipe reads DeckState.offset, so nothing recomposes while you drag.
 */
@Composable
fun NowPlayingScreen(onClose: () -> Unit) {
    val app = rememberApp()
    val player = app.player
    val ui by player.state.collectAsState()
    val favorites by app.prefs.favorites.collectAsState()

    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val context = LocalContext.current

    // position (ms) of the song that is playing; refreshed once per frame while playing
    val positionMs = remember { mutableLongStateOf(0L) }

    val deck = remember {
        DeckState(
            scope = scope,
            artwork = app.artwork,
            haptic = { strong ->
                haptics.performHapticFeedback(
                    if (strong) HapticFeedbackType.LongPress else HapticFeedbackType.TextHandleMove
                )
            },
            onSkip = { dir ->
                // the new song starts at 0:00 (the bar must not show the old position even for one frame)
                positionMs.longValue = 0L
                if (dir == SwipeDir.Forward) player.next() else player.previous()
            },
        ).also {
            it.flingThreshold = with(density) { 520.dp.toPx() }
            it.onPlayerState(player.state.value)
        }
    }
    LaunchedEffect(ui) { deck.onPlayerState(ui) }

    LaunchedEffect(ui.isPlaying, ui.current?.id) {
        positionMs.longValue = player.positionMs()
        while (ui.isPlaying) {
            withFrameNanosCompat()
            positionMs.longValue = player.positionMs()
        }
    }
    val breath = rememberBreath(ui.isPlaying)

    var sheet by remember { mutableStateOf(Sheet.None) }
    var lyricsExpanded by remember { mutableStateOf(false) }
    var editLyricsFor by remember { mutableStateOf<Track?>(null) }

    val colors: () -> TrackColors = { deck.colors() }
    val current = ui.current
    val isFavorite = current != null && favorites.contains(current.id)

    val durationOf: (Track?) -> Long = { t ->
        when {
            t == null -> 0L
            t.durationMs > 0L -> t.durationMs
            else -> player.durationMs()
        }
    }
    val onSeek: (Long) -> Unit = { ms ->
        player.seekTo(ms)
        positionMs.longValue = ms
    }
    val onPrev: () -> Unit = {
        if (ui.neighborIndex(-1) < 0) {
            // first song: "previous" restarts it
            player.seekTo(0L)
            positionMs.longValue = 0L
        }
        deck.skip(SwipeDir.Backward)
    }
    val onNext: () -> Unit = { deck.skip(SwipeDir.Forward) }
    val openOutput: () -> Unit = {
        try {
            context.startActivity(Intent(Settings.Panel.ACTION_VOLUME))
        } catch (e: Exception) {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_SAME, AudioManager.FLAG_SHOW_UI)
        }
    }

    BackHandler(enabled = lyricsExpanded) { lyricsExpanded = false }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(LuminaColors.Bg)
    ) {
        val widthPx = constraints.maxWidth.toFloat()
        SideEffect { deck.width = widthPx }
        val artHeight = maxHeight * 0.405f

        Backdrop(deck, breath)

        Column(Modifier.fillMaxSize()) {
            // ---------------------------------------------------------------- swipeable area
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(artHeight)
                    .deckGestures(deck)
            ) {
                ArtworkStack(deck, breath, Modifier.fillMaxSize())
                // keeps the status-bar icons readable on bright covers
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(130.dp)
                        .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.42f), Color.Transparent)))
                )
                TopBar(
                    deck = deck,
                    source = ui.source.ifBlank { "Your library" },
                    onClose = onClose,
                    onMore = { sheet = Sheet.More },
                    modifier = Modifier.align(Alignment.TopCenter),
                )
                InfoPill(
                    deck = deck,
                    favorites = favorites,
                    onFavorite = { t -> player.toggleFavorite(t) },
                    onDevice = openOutput,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 10.dp),
                )
            }

            // ---------------------------------------------------------------- progress + controls
            ProgressSection(
                deck = deck,
                positionMs = positionMs,
                durationOf = durationOf,
                onSeek = onSeek,
                modifier = Modifier
                    .padding(horizontal = 22.dp)
                    .padding(top = 6.dp),
            )
            Spacer(Modifier.height(8.dp))
            Controls(
                deck = deck,
                ui = ui,
                onShuffle = player::toggleShuffle,
                onPrev = onPrev,
                onPlay = player::togglePlay,
                onNext = onNext,
                onRepeat = player::toggleRepeat,
            )

            // ---------------------------------------------------------------- lyrics
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .navigationBarsPadding()
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp)
                        .padding(top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "LYRICS",
                        color = Color.White.copy(alpha = 0.66f),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.sp,
                    )
                    Spacer(Modifier.weight(1f))
                    GlassButton(onClick = { lyricsExpanded = true }, size = 38.dp, colors = colors) {
                        LIcon(LIcons.Expand, iconSize = 16.dp)
                    }
                }
                LyricsStack(
                    deck = deck,
                    positionMs = positionMs,
                    onSeek = onSeek,
                    onAddLyrics = { editLyricsFor = it },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp),
                )
            }
        }

        // -------------------------------------------------------------------- expanded lyrics
        AnimatedVisibility(
            visible = lyricsExpanded,
            enter = fadeIn(tween(240)) + slideInVertically(tween(380, easing = FastOutSlowInEasing)) { it / 5 },
            exit = fadeOut(tween(200)) + slideOutVertically(tween(280, easing = FastOutSlowInEasing)) { it / 5 },
        ) {
            ExpandedLyrics(
                deck = deck,
                ui = ui,
                positionMs = positionMs,
                durationOf = durationOf,
                onSeek = onSeek,
                colors = colors,
                onCollapse = { lyricsExpanded = false },
                onPrev = onPrev,
                onPlay = player::togglePlay,
                onNext = onNext,
                onAddLyrics = { editLyricsFor = it },
            )
        }

        // -------------------------------------------------------------------- sheets
        MoreSheet(
            visible = sheet == Sheet.More,
            onDismiss = { sheet = Sheet.None },
            ui = ui,
            isFavorite = isFavorite,
            colors = colors,
            onFavorite = {
                if (current != null) player.toggleFavorite(current)
                sheet = Sheet.None
            },
            onLyrics = {
                sheet = Sheet.None
                editLyricsFor = current
            },
            onSleep = { sheet = Sheet.Sleep },
            onSpeed = { sheet = Sheet.Speed },
            onPlaylist = { sheet = Sheet.Playlist },
            onQueue = { sheet = Sheet.Queue },
        )
        QueueSheet(
            visible = sheet == Sheet.Queue,
            onDismiss = { sheet = Sheet.None },
            ui = ui,
            colors = colors,
            onPlayIndex = player::playIndex,
            onRemove = player::removeAt,
            onMove = player::moveItem,
        )
        SleepSheet(
            visible = sheet == Sheet.Sleep,
            onDismiss = { sheet = Sheet.None },
            ui = ui,
            colors = colors,
            onPick = { minutes ->
                player.setSleepTimer(minutes)
                sheet = Sheet.None
            },
        )
        SpeedSheet(
            visible = sheet == Sheet.Speed,
            onDismiss = { sheet = Sheet.None },
            ui = ui,
            colors = colors,
            onPick = { speed ->
                player.setSpeed(speed)
                sheet = Sheet.None
            },
        )
        PlaylistSheet(
            visible = sheet == Sheet.Playlist,
            onDismiss = { sheet = Sheet.None },
            track = current,
            colors = colors,
        )
    }

    editLyricsFor?.let { t ->
        LyricsEditorDialog(track = t, onDismiss = { editLyricsFor = null })
    }
}

/** Waits for the next screen frame. Cheap, and it pauses by itself while the app is in the background. */
private suspend fun withFrameNanosCompat() {
    androidx.compose.runtime.withFrameNanos { }
}

// =============================================================================================
// Top bar:  [v]   Playing from / LIKED SONGS   [...]
// =============================================================================================
@Composable
private fun TopBar(
    deck: DeckState,
    source: String,
    onClose: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors: () -> TrackColors = { deck.colors() }
    Row(
        modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlassButton(onClick = onClose, size = 50.dp, colors = colors) {
            LIcon(LIcons.ChevronDown, iconSize = 28.dp)
        }
        Column(
            Modifier.weight(1f),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Playing from", color = Color.White.copy(alpha = 0.72f), fontSize = 13.sp)
            Text(
                source.uppercase(),
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        GlassButton(onClick = onMore, size = 50.dp, colors = colors, style = GlassStyle.Accent) {
            LIcon(LIcons.MoreHoriz, iconSize = 26.dp)
        }
    }
}

// =============================================================================================
// Glass pill with title, artist, output button and heart
// =============================================================================================
@Composable
private fun InfoPill(
    deck: DeckState,
    favorites: Set<String>,
    onFavorite: (Track) -> Unit,
    onDevice: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors: () -> TrackColors = { deck.colors() }
    Box(
        modifier
            .padding(horizontal = 22.dp)
            .fillMaxWidth()
            .height(70.dp)
            .glass(RoundedCornerShape(35.dp), colors, GlassStyle.Pill)
    ) {
        TitleStack(
            deck,
            Modifier
                .align(Alignment.CenterStart)
                .padding(start = 24.dp, end = 124.dp)
                .clipToBounds(),
        )
        Row(
            Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlassButton(onClick = onDevice, size = 48.dp, colors = colors) {
                LIcon(LIcons.Device, iconSize = 22.dp)
            }
            HeartButton(deck, favorites, onFavorite)
        }
    }
}

@Composable
private fun HeartButton(deck: DeckState, favorites: Set<String>, onFavorite: (Track) -> Unit) {
    // halfway through a swipe the heart already shows the state of the song that is arriving
    val shown by remember {
        derivedStateOf {
            if (abs(deck.offset) > deck.width * 0.5f) deck.incoming() ?: deck.current else deck.current
        }
    }
    val isFav = shown?.let { favorites.contains(it.id) } == true

    val scale = remember { Animatable(1f) }
    val firstRun = remember { booleanArrayOf(true) }
    LaunchedEffect(isFav) {
        if (firstRun[0]) {
            firstRun[0] = false
            return@LaunchedEffect
        }
        if (isFav) {
            scale.snapTo(0.55f)
            scale.animateTo(1f, spring(dampingRatio = 0.32f, stiffness = 520f))
        } else {
            scale.snapTo(0.82f)
            scale.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = 500f))
        }
    }
    GlassButton(
        onClick = { shown?.let(onFavorite) },
        size = 48.dp,
        colors = { deck.colors() },
        active = isFav,
    ) {
        LIcon(
            path = if (isFav) LIcons.Heart else LIcons.HeartOutline,
            tint = if (isFav) LuminaColors.Heart else Color.White,
            iconSize = 22.dp,
            modifier = Modifier.graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            },
        )
    }
}

// =============================================================================================
// Progress bar + time labels. They slide towards "0:00" while you swipe to another song.
// =============================================================================================
@Composable
private fun ProgressSection(
    deck: DeckState,
    positionMs: State<Long>,
    durationOf: (Track?) -> Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    var scrub by remember { mutableStateOf<Float?>(null) }

    val elapsedSec by remember {
        derivedStateOf {
            val dur = durationOf(deck.current)
            val pos = scrub?.let { (it * dur).toLong() } ?: positionMs.value
            (pos * (1f - abs(deck.progress()))).toLong() / 1000L
        }
    }
    val remainingSec by remember {
        derivedStateOf {
            val dur = durationOf(deck.current)
            val pos = scrub?.let { (it * dur).toLong() } ?: positionMs.value
            val remaining = (dur - pos).coerceAtLeast(0L)
            val t = abs(deck.progress())
            val incoming = deck.incoming()
            val target = if (incoming != null) durationOf(incoming) else remaining
            (remaining + (target - remaining) * t).toLong() / 1000L
        }
    }

    Column(modifier) {
        ScrubBar(
            fraction = {
                val dur = durationOf(deck.current)
                val base = scrub ?: if (dur > 0L) (positionMs.value.toFloat() / dur).coerceIn(0f, 1f) else 0f
                base * (1f - abs(deck.progress()))
            },
            colors = { deck.colors() },
            scrubbing = scrub != null,
            onScrub = { scrub = it },
            onScrubEnd = { f ->
                val dur = durationOf(deck.current)
                scrub = null
                if (dur > 0L) onSeek((f * dur).toLong())
            },
        )
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(formatTime(elapsedSec * 1000L), color = Color.White.copy(alpha = 0.62f), fontSize = 14.sp)
            Text("-" + formatTime(remainingSec * 1000L), color = Color.White.copy(alpha = 0.62f), fontSize = 14.sp)
        }
    }
}

@Composable
private fun ScrubBar(
    fraction: () -> Float,
    colors: () -> TrackColors,
    scrubbing: Boolean,
    onScrub: (Float) -> Unit,
    onScrubEnd: (Float) -> Unit,
) {
    val thumbScale = animateFloatAsState(
        targetValue = if (scrubbing) 1.14f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 500f),
        label = "thumb",
    )
    val latestScrub by rememberUpdatedState(onScrub)
    val latestEnd by rememberUpdatedState(onScrubEnd)

    Box(
        Modifier
            .fillMaxWidth()
            .height(46.dp)
            .pointerInput(Unit) {
                val thumbW = 36.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val usable = (size.width - thumbW).coerceAtLeast(1f)
                    fun fractionAt(x: Float): Float = ((x - thumbW / 2f) / usable).coerceIn(0f, 1f)
                    var last = fractionAt(down.position.x)
                    latestScrub(last)
                    down.consume()
                    horizontalDrag(down.id) { change ->
                        last = fractionAt(change.position.x)
                        latestScrub(last)
                        change.consume()
                    }
                    latestEnd(last)
                }
            }
            .drawBehind {
                val c = colors()
                val f = fraction().coerceIn(0f, 1f)
                val cy = size.height / 2f
                val trackH = 5.dp.toPx()
                val thumbW = 36.dp.toPx()
                val thumbH = 24.dp.toPx()
                val x = thumbW / 2f + (size.width - thumbW) * f

                // groove
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.20f),
                    topLeft = Offset(0f, cy - trackH / 2f),
                    size = Size(size.width, trackH),
                    cornerRadius = CornerRadius(trackH / 2f),
                )
                // played part
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        listOf(c.accent.copy(alpha = 0.90f), Color.White),
                        startX = 0f,
                        endX = x.coerceAtLeast(1f),
                    ),
                    topLeft = Offset(0f, cy - trackH / 2f),
                    size = Size(x, trackH),
                    cornerRadius = CornerRadius(trackH / 2f),
                )
                // glass thumb
                val s = thumbScale.value
                val w = thumbW * s
                val h = thumbH * s
                val tl = Offset(x - w / 2f, cy - h / 2f)
                drawRoundRect(
                    color = Color.Black.copy(alpha = 0.18f),
                    topLeft = Offset(tl.x, tl.y + 2.dp.toPx()),
                    size = Size(w, h),
                    cornerRadius = CornerRadius(h / 2f),
                )
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.60f), c.accent.copy(alpha = 0.55f)),
                        startY = tl.y,
                        endY = tl.y + h,
                    ),
                    topLeft = tl,
                    size = Size(w, h),
                    cornerRadius = CornerRadius(h / 2f),
                )
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.70f),
                    topLeft = tl,
                    size = Size(w, h),
                    cornerRadius = CornerRadius(h / 2f),
                    style = Stroke(width = 1.2.dp.toPx()),
                )
                drawCircle(
                    color = Color.White,
                    radius = 3.2.dp.toPx() * s,
                    center = Offset(x - w * 0.12f, cy),
                )
            }
    )
}

// =============================================================================================
// Shuffle  |<  PLAY  >|  Repeat
// =============================================================================================
@Composable
private fun Controls(
    deck: DeckState,
    ui: PlayerUiState,
    onShuffle: () -> Unit,
    onPrev: () -> Unit,
    onPlay: () -> Unit,
    onNext: () -> Unit,
    onRepeat: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors: () -> TrackColors = { deck.colors() }
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 22.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlassButton(onClick = onShuffle, size = 47.dp, colors = colors, active = ui.shuffle) {
            LIcon(
                LIcons.Shuffle,
                tint = if (ui.shuffle) Color.White else Color.White.copy(alpha = 0.66f),
                iconSize = 21.dp,
            )
        }
        GlassButton(onClick = onPrev, size = 66.dp, colors = colors) {
            LIcon(LIcons.Previous, iconSize = 28.dp)
        }
        GlassButton(onClick = onPlay, size = 88.dp, colors = colors, style = GlassStyle.Hero) {
            Crossfade(targetState = ui.playWhenReady, animationSpec = tween(160), label = "playPause") { playing ->
                LIcon(if (playing) LIcons.Pause else LIcons.Play, iconSize = 40.dp)
            }
        }
        GlassButton(onClick = onNext, size = 66.dp, colors = colors) {
            LIcon(LIcons.Next, iconSize = 28.dp)
        }
        GlassButton(onClick = onRepeat, size = 47.dp, colors = colors, active = ui.repeat != Player.REPEAT_MODE_OFF) {
            LIcon(
                if (ui.repeat == Player.REPEAT_MODE_ONE) LIcons.RepeatOne else LIcons.Repeat,
                tint = if (ui.repeat != Player.REPEAT_MODE_OFF) Color.White else Color.White.copy(alpha = 0.66f),
                iconSize = 21.dp,
            )
        }
    }
}

// =============================================================================================
// Full-screen lyrics
// =============================================================================================
@Composable
private fun ExpandedLyrics(
    deck: DeckState,
    ui: PlayerUiState,
    positionMs: State<Long>,
    durationOf: (Track?) -> Long,
    onSeek: (Long) -> Unit,
    colors: () -> TrackColors,
    onCollapse: () -> Unit,
    onPrev: () -> Unit,
    onPlay: () -> Unit,
    onNext: () -> Unit,
    onAddLyrics: (Track) -> Unit,
) {
    val track = ui.current
    Column(
        Modifier
            .fillMaxSize()
            .drawBehind {
                val c = colors()
                drawRect(Brush.verticalGradient(listOf(c.top, c.bottom)))
            }
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    track?.title ?: "",
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    track?.artist ?: "",
                    color = Color.White.copy(alpha = 0.66f),
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            GlassButton(onClick = onCollapse, size = 44.dp, colors = colors) {
                LIcon(LIcons.Collapse, iconSize = 18.dp)
            }
        }

        if (track != null) {
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
            ) {
                androidx.compose.runtime.key(track.id) {
                    LyricsPanel(
                        track = track,
                        active = true,
                        positionMs = positionMs,
                        big = true,
                        colors = colors,
                        onSeek = onSeek,
                        onAdd = { onAddLyrics(track) },
                    )
                }
            }
        } else {
            Spacer(Modifier.weight(1f))
        }

        ProgressSection(
            deck = deck,
            positionMs = positionMs,
            durationOf = durationOf,
            onSeek = onSeek,
            modifier = Modifier.padding(horizontal = 24.dp),
        )
        Spacer(Modifier.height(6.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .padding(bottom = 18.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlassButton(onClick = onPrev, size = 56.dp, colors = colors) {
                LIcon(LIcons.Previous, iconSize = 24.dp)
            }
            Spacer(Modifier.padding(horizontal = 12.dp))
            GlassButton(onClick = onPlay, size = 72.dp, colors = colors, style = GlassStyle.Hero) {
                Crossfade(targetState = ui.playWhenReady, animationSpec = tween(160), label = "expandedPlayPause") { playing ->
                    LIcon(if (playing) LIcons.Pause else LIcons.Play, iconSize = 32.dp)
                }
            }
            Spacer(Modifier.padding(horizontal = 12.dp))
            GlassButton(onClick = onNext, size = 56.dp, colors = colors) {
                LIcon(LIcons.Next, iconSize = 24.dp)
            }
        }
    }
}
