package com.lumina.player.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lumina.player.data.Track
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

// =============================================================================================
// "Breathing": a very slow 0..1..0 loop that only runs while music plays. It drives the subtle
// zoom/drift of the artwork and the background.
// =============================================================================================
@Composable
fun rememberBreath(playing: Boolean): State<Float> {
    val anim = remember { Animatable(0f) }
    LaunchedEffect(playing) {
        if (playing) {
            while (true) {
                anim.animateTo(1f, tween(9000, easing = FastOutSlowInEasing))
                anim.animateTo(0f, tween(9000, easing = FastOutSlowInEasing))
            }
        }
    }
    return remember { anim.asState() }
}

// =============================================================================================
// Gestures
// =============================================================================================

/**
 * Horizontal drag that feeds the deck. The card follows the finger 1:1 from the very first pixel
 * (the touch-slop distance is added back so there is no lag), and the release speed is measured
 * so a quick flick counts as a swipe too.
 */
fun Modifier.deckGestures(deck: DeckState): Modifier = pointerInput(deck) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val tracker = VelocityTracker()
        tracker.addPosition(down.uptimeMillis, down.position)
        val first = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
        if (first != null && deck.dragStart()) {
            tracker.addPosition(first.uptimeMillis, first.position)
            deck.dragBy(first.position.x - down.position.x)
            val completed = horizontalDrag(first.id) { change ->
                tracker.addPosition(change.uptimeMillis, change.position)
                deck.dragBy(change.positionChange().x)
                change.consume()
            }
            val vx = if (completed) tracker.calculateVelocity().x else 0f
            deck.dragEnd(vx)
        }
    }
}

// =============================================================================================
// Background: blurred artwork + color lighting. Cross-fades with the swipe.
// =============================================================================================
@Composable
fun Backdrop(deck: DeckState, breath: State<Float>, modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxSize()) {
        val c = deck.colors()
        drawRect(c.bottom)

        val t = deck.progress()
        val cur = deck.current?.let { deck.bundles[it.id] }
        val inc = deck.incoming()?.let { deck.bundles[it.id] }

        val drift = breath.value
        scale(1.25f + 0.06f * drift, pivot = center) {
            translate(left = (drift - 0.5f) * size.width * 0.04f) {
                if (cur != null) drawCover(cur.blur, 1f)
                if (inc != null) drawCover(inc.blur, abs(t))
            }
        }

        // darken for legibility, strongest at the bottom
        drawRect(
            Brush.verticalGradient(
                0f to Color.Black.copy(alpha = 0.28f),
                0.28f to c.top.copy(alpha = 0.10f),
                0.60f to c.bottom.copy(alpha = 0.55f),
                1f to c.bottom.copy(alpha = 0.95f),
            )
        )
        // soft colored glows, like the artwork is lighting the screen
        drawRect(
            Brush.radialGradient(
                listOf(c.glow.copy(alpha = 0.34f), Color.Transparent),
                center = Offset(size.width * 0.02f, size.height * 0.50f),
                radius = size.width * 0.95f,
            )
        )
        drawRect(
            Brush.radialGradient(
                listOf(c.accent.copy(alpha = 0.22f), Color.Transparent),
                center = Offset(size.width * 0.85f, size.height * 0.78f),
                radius = size.width * 0.90f,
            )
        )
    }
}

/** Fills the screen with [img] (cropping the overflow). */
private fun DrawScope.drawCover(img: ImageBitmap, alpha: Float) {
    val s = max(size.width / img.width, size.height / img.height)
    val dw = (img.width * s).roundToInt()
    val dh = (img.height * s).roundToInt()
    drawImage(
        image = img,
        dstOffset = IntOffset(((size.width - dw) / 2f).roundToInt(), ((size.height - dh) / 2f).roundToInt()),
        dstSize = IntSize(dw, dh),
        alpha = alpha,
        filterQuality = FilterQuality.Medium,
    )
}

// =============================================================================================
// Artwork cards
// =============================================================================================
@Composable
fun ArtworkStack(deck: DeckState, breath: State<Float>, modifier: Modifier = Modifier) {
    Box(modifier) {
        // back to front: the card on top (the current song) is drawn last
        val tracks = listOfNotNull(deck.backward, deck.forward, deck.current).distinctBy { it.id }
        for (t in tracks) {
            key(t.id) { ArtCard(t, deck, breath) }
        }
        EdgeShadow(deck)
    }
}

@Composable
private fun ArtCard(track: Track, deck: DeckState, breath: State<Float>) {
    val bundle = deck.bundles[track.id]
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                val o = deck.offset
                val a = abs((o / deck.width).coerceIn(-1f, 1f))
                if (track.id == deck.current?.id) {
                    // the card the finger is holding: follows the finger, shrinks a little, rounds its corners
                    translationX = o
                    val s = 1f - 0.07f * a
                    scaleX = s
                    scaleY = s
                    alpha = 1f - 0.30f * a * a
                    val r = (a * 5f).coerceAtMost(1f) * 28.dp.toPx()
                    if (r > 0.5f) {
                        shape = RoundedCornerShape(r)
                        clip = true
                    }
                } else {
                    val revealed = (o < 0f && track.id == deck.forward?.id) ||
                        (o > 0f && track.id == deck.backward?.id)
                    if (revealed) {
                        // the card waiting behind: grows to full size as it arrives in the middle
                        val s = 0.90f + 0.10f * a
                        scaleX = s
                        scaleY = s
                        alpha = 0.40f + 0.60f * a
                    } else {
                        alpha = 0f
                    }
                }
                compositingStrategy = CompositingStrategy.Offscreen
            }
            .drawWithContent {
                drawContent()
                // the bottom of the cover melts into the blurred background
                drawRect(
                    Brush.verticalGradient(
                        0f to Color.Black,
                        0.72f to Color.Black,
                        1f to Color.Transparent,
                    ),
                    blendMode = BlendMode.DstIn,
                )
            }
    ) {
        if (bundle != null) {
            Image(
                bitmap = bundle.art,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.Medium,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        // extremely slow breathing zoom + drift while the song plays
                        val b = breath.value
                        val s = 1.02f + 0.035f * b
                        scaleX = s
                        scaleY = s
                        translationX = (b - 0.5f) * 14f
                    }
            )
        } else {
            Spacer(
                Modifier
                    .fillMaxSize()
                    .background(Color(0xFF101226))
            )
        }
    }
}

/** A soft shadow falling from the moving card onto the card behind it. */
@Composable
private fun EdgeShadow(deck: DeckState) {
    Canvas(Modifier.fillMaxSize()) {
        val o = deck.offset
        if (abs(o) < 2f) return@Canvas
        val a = abs((o / deck.width).coerceIn(-1f, 1f))
        val half = size.width * (1f - 0.07f * a) / 2f
        val spread = 46.dp.toPx()
        val alpha = 0.40f * (1f - a * 0.5f)
        if (o < 0f) {
            val edge = size.width / 2f + o + half // right edge of the card that is leaving to the left
            drawRect(
                brush = Brush.horizontalGradient(
                    listOf(Color.Black.copy(alpha = alpha), Color.Transparent),
                    startX = edge,
                    endX = edge + spread,
                ),
                topLeft = Offset(edge, 0f),
                size = Size(spread, size.height),
            )
        } else {
            val edge = size.width / 2f + o - half // left edge of the card that is leaving to the right
            drawRect(
                brush = Brush.horizontalGradient(
                    listOf(Color.Transparent, Color.Black.copy(alpha = alpha)),
                    startX = edge - spread,
                    endX = edge,
                ),
                topLeft = Offset(edge - spread, 0f),
                size = Size(spread, size.height),
            )
        }
    }
}

// =============================================================================================
// Title + artist. The text of the current song slides away with the card, the next one slides in.
// =============================================================================================
@Composable
fun TitleStack(deck: DeckState, modifier: Modifier = Modifier) {
    Box(modifier) {
        val tracks = listOfNotNull(deck.backward, deck.forward, deck.current).distinctBy { it.id }
        for (t in tracks) {
            key(t.id) { TitleBlock(t, deck) }
        }
    }
}

@Composable
private fun TitleBlock(track: Track, deck: DeckState) {
    Column(
        Modifier
            .fillMaxWidth()
            .graphicsLayer {
                val w = deck.width
                val o = deck.offset
                val a = abs((o / w).coerceIn(-1f, 1f))
                if (track.id == deck.current?.id) {
                    translationX = o * 0.55f
                    alpha = (1f - a * 1.7f).coerceIn(0f, 1f)
                } else {
                    val revealed = (o < 0f && track.id == deck.forward?.id) ||
                        (o > 0f && track.id == deck.backward?.id)
                    if (revealed) {
                        translationX = (if (o < 0f) 1f else -1f) * (1f - a) * w * 0.32f
                        alpha = ((a - 0.30f) / 0.70f).coerceIn(0f, 1f)
                    } else {
                        alpha = 0f
                    }
                }
            }
    ) {
        Text(
            text = track.title,
            color = Color.White,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.3).sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = track.artist,
            color = Color.White.copy(alpha = 0.70f),
            fontSize = 15.sp,
            fontWeight = FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
