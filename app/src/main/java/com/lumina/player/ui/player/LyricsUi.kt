package com.lumina.player.ui.player

import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.lumina.player.data.Lyrics
import com.lumina.player.data.SyncedLine
import com.lumina.player.data.Track
import com.lumina.player.data.TrackColors
import com.lumina.player.ui.GlassStyle
import com.lumina.player.ui.LuminaColors
import com.lumina.player.ui.glass
import com.lumina.player.ui.noRippleClickable
import com.lumina.player.ui.rememberApp
import com.lumina.player.ui.verticalFade
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

private val ZeroPosition: State<Long> = mutableLongStateOf(0L)

/**
 * The lyrics of the current song and of the songs behind the card.
 * During a swipe the old lyrics slide/fade away while the new ones slide/fade in.
 */
@Composable
fun LyricsStack(
    deck: DeckState,
    positionMs: State<Long>,
    onSeek: (Long) -> Unit,
    onAddLyrics: (Track) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier) {
        val tracks = listOfNotNull(deck.backward, deck.forward, deck.current).distinctBy { it.id }
        for (t in tracks) {
            key(t.id) {
                val isCurrent = t.id == deck.current?.id
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val w = deck.width
                            val o = deck.offset
                            val a = abs((o / w).coerceIn(-1f, 1f))
                            if (t.id == deck.current?.id) {
                                translationX = o * 0.45f
                                alpha = (1f - a * 1.6f).coerceIn(0f, 1f)
                            } else {
                                val revealed = (o < 0f && t.id == deck.forward?.id) ||
                                    (o > 0f && t.id == deck.backward?.id)
                                if (revealed) {
                                    translationX = (if (o < 0f) 1f else -1f) * (1f - a) * w * 0.25f
                                    alpha = ((a - 0.35f) / 0.65f).coerceIn(0f, 1f)
                                } else {
                                    alpha = 0f
                                }
                            }
                        }
                ) {
                    LyricsPanel(
                        track = t,
                        active = isCurrent,
                        positionMs = positionMs,
                        big = false,
                        colors = { deck.colors() },
                        onSeek = onSeek,
                        onAdd = { onAddLyrics(t) },
                    )
                }
            }
        }
    }
}

/** Loads and shows the lyrics of one song. [active] = this is the song that is playing. */
@Composable
fun LyricsPanel(
    track: Track,
    active: Boolean,
    positionMs: State<Long>,
    big: Boolean,
    colors: () -> TrackColors,
    onSeek: (Long) -> Unit,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val app = rememberApp()
    val version by app.lyrics.version.collectAsState()
    val lyrics by produceState<Lyrics?>(null, track.id, version) {
        value = app.lyrics.load(track)
    }
    when (val l = lyrics) {
        null -> Spacer(modifier.fillMaxSize())
        Lyrics.None -> NoLyrics(active, big, colors, onAdd, modifier)
        is Lyrics.Plain -> PlainLyrics(l.lines, active, big, modifier)
        is Lyrics.Synced -> SyncedLyrics(l.lines, active, positionMs, big, onSeek, modifier)
    }
}

@Composable
private fun NoLyrics(
    active: Boolean,
    big: Boolean,
    colors: () -> TrackColors,
    onAdd: () -> Unit,
    modifier: Modifier,
) {
    Column(
        modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            "No lyrics for this song yet",
            color = Color.White.copy(alpha = 0.55f),
            fontSize = if (big) 20.sp else 17.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(14.dp))
        Box(
            Modifier
                .glass(RoundedCornerShape(50), colors, GlassStyle.Button)
                .noRippleClickable(enabled = active, onClick = onAdd)
                .padding(horizontal = 22.dp, vertical = 11.dp)
        ) {
            Text("Add lyrics", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun PlainLyrics(lines: List<String>, active: Boolean, big: Boolean, modifier: Modifier) {
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .verticalFade(16.dp, 64.dp),
        userScrollEnabled = active,
        contentPadding = PaddingValues(top = 12.dp, bottom = 140.dp),
    ) {
        items(lines.size) { i ->
            val text = lines[i]
            if (text.isEmpty()) {
                Spacer(Modifier.height(16.dp))
            } else {
                Text(
                    text,
                    color = Color.White.copy(alpha = 0.92f),
                    fontSize = if (big) 26.sp else 21.sp,
                    lineHeight = if (big) 33.sp else 27.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(vertical = 5.dp),
                )
            }
        }
    }
}

@Composable
private fun SyncedLyrics(
    lines: List<SyncedLine>,
    active: Boolean,
    positionMs: State<Long>,
    big: Boolean,
    onSeek: (Long) -> Unit,
    modifier: Modifier,
) {
    val pos = if (active) positionMs else ZeroPosition
    val listState = rememberLazyListState()

    // index of the line being sung right now (changes only a few times per minute)
    val activeIndex by remember(lines, active) {
        derivedStateOf { if (active) indexAt(lines, pos.value + 150L) else -1 }
    }

    // if the user scrolls by hand, leave them alone for a few seconds
    val dragged by listState.interactionSource.collectIsDraggedAsState()
    var pauseUntil by remember { mutableLongStateOf(0L) }
    LaunchedEffect(dragged) {
        if (dragged) pauseUntil = SystemClock.uptimeMillis() + 3500L
    }
    LaunchedEffect(activeIndex, active) {
        if (!active || activeIndex < 0) return@LaunchedEffect
        if (SystemClock.uptimeMillis() < pauseUntil) return@LaunchedEffect
        val viewport = listState.layoutInfo.viewportSize.height
        listState.animateScrollToItem(activeIndex, scrollOffset = -(viewport * 0.22f).toInt())
    }

    LazyColumn(
        state = listState,
        userScrollEnabled = active,
        modifier = modifier
            .fillMaxSize()
            .verticalFade(20.dp, 72.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 160.dp),
    ) {
        itemsIndexed(lines) { i, line ->
            LyricLine(
                text = line.text,
                isActive = i == activeIndex,
                fractionProvider = { lineFraction(lines, i, pos.value) },
                big = big,
                onClick = { onSeek(line.timeMs) },
            )
        }
    }
}

/** Binary search: the last line whose time is <= [t], or -1 before the first line. */
private fun indexAt(lines: List<SyncedLine>, t: Long): Int {
    var lo = 0
    var hi = lines.size - 1
    var ans = -1
    while (lo <= hi) {
        val mid = (lo + hi) ushr 1
        if (lines[mid].timeMs <= t) {
            ans = mid
            lo = mid + 1
        } else {
            hi = mid - 1
        }
    }
    return ans
}

/** How far through line [i] we are (0..1). Used to light up the words one by one. */
private fun lineFraction(lines: List<SyncedLine>, i: Int, pos: Long): Float {
    val start = lines[i].timeMs
    val end = if (i + 1 < lines.size) lines[i + 1].timeMs else start + 4000L
    val span = (end - start).coerceAtLeast(500L)
    return ((pos - start).toFloat() / (span * 0.85f)).coerceIn(0f, 1f)
}

@Composable
private fun LyricLine(
    text: String,
    isActive: Boolean,
    fractionProvider: () -> Float,
    big: Boolean,
    onClick: () -> Unit,
) {
    val words = remember(text) { text.split(' ').filter { it.isNotEmpty() } }
    val scale = animateFloatAsState(
        targetValue = if (isActive) 1f else 0.94f,
        animationSpec = tween(280),
        label = "lineScale",
    )
    val fontSize = if (big) 28.sp else 24.sp
    Box(
        Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
                transformOrigin = TransformOrigin(0f, 0.5f)
            }
            .noRippleClickable(onClick = onClick)
            .padding(vertical = 7.dp)
    ) {
        if (isActive) {
            // words light up one by one while the line is sung, like the reference design
            val lit by remember(words) {
                derivedStateOf { (fractionProvider() * words.size + 0.35f).toInt().coerceIn(0, words.size) }
            }
            Text(
                text = buildAnnotatedString {
                    words.forEachIndexed { index, word ->
                        withStyle(
                            SpanStyle(color = if (index < lit) Color.White else Color.White.copy(alpha = 0.50f))
                        ) {
                            append(word)
                            if (index < words.lastIndex) append(' ')
                        }
                    }
                },
                fontSize = fontSize,
                lineHeight = fontSize * 1.2f,
                fontWeight = FontWeight.Bold,
            )
        } else {
            Text(
                text = text,
                color = Color.White.copy(alpha = 0.38f),
                fontSize = fontSize,
                lineHeight = fontSize * 1.2f,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

// =============================================================================================
// Editor: paste lyrics or load a .lrc / .txt file you own
// =============================================================================================
@Composable
fun LyricsEditorDialog(track: Track, onDismiss: () -> Unit) {
    val app = rememberApp()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var text by remember { mutableStateOf("") }

    LaunchedEffect(track.id) { text = app.lyrics.rawText(track) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val loaded = withContext(Dispatchers.IO) {
                    try {
                        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    } catch (e: Exception) {
                        null
                    }
                }
                if (loaded != null) text = loaded
            }
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(LuminaColors.Panel)
                .padding(20.dp)
        ) {
            Text("Lyrics", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(
                track.title,
                color = Color.White.copy(alpha = 0.6f),
                fontSize = 14.sp,
                maxLines = 1,
            )
            Spacer(Modifier.height(14.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(230.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.White.copy(alpha = 0.07f))
                    .padding(12.dp)
            ) {
                BasicTextField(
                    value = text,
                    onValueChange = { text = it },
                    textStyle = TextStyle(color = Color.White, fontSize = 15.sp, lineHeight = 21.sp),
                    cursorBrush = SolidColor(Color.White),
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    decorationBox = { inner ->
                        Box {
                            if (text.isEmpty()) {
                                Text(
                                    "Paste lyrics here.\nPlain text works, and so do .lrc lyrics with [mm:ss.xx] time stamps (they will follow the music).",
                                    color = Color.White.copy(alpha = 0.4f),
                                    fontSize = 14.sp,
                                )
                            }
                            inner()
                        }
                    },
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { picker.launch(arrayOf("*/*")) }) { Text("Open file…") }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("Cancel") }
                TextButton(onClick = {
                    scope.launch {
                        app.lyrics.save(track, text)
                        onDismiss()
                    }
                }) { Text("Save") }
            }
        }
    }
}
