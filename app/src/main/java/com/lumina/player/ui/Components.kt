package com.lumina.player.ui
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.DrawStyle
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lumina.player.LuminaApp
import com.lumina.player.data.Track
import com.lumina.player.data.TrackColors
import java.util.Locale

@Composable
fun rememberApp(): LuminaApp = LocalContext.current.applicationContext as LuminaApp

fun formatTime(ms: Long): String {
    val total = (ms.coerceAtLeast(0L)) / 1000L
    return String.format(Locale.US, "%d:%02d", total / 60L, total % 60L)
}

@Composable
fun Modifier.noRippleClickable(enabled: Boolean = true, onClick: () -> Unit): Modifier =
    this.clickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
        enabled = enabled,
        onClick = onClick,
    )

// ---------------------------------------------------------------------------------------------
// Glass look
// ---------------------------------------------------------------------------------------------

enum class GlassStyle { Button, Accent, Hero, Pill, Panel }

/**
 * Frosted-glass panel: a translucent tinted fill plus a bright rim light.
 * [colors] is a lambda so the tint can change every frame (during a swipe) without recomposing.
 */
fun Modifier.glass(
    shape: Shape,
    colors: () -> TrackColors,
    style: GlassStyle = GlassStyle.Button,
    active: Boolean = false,
): Modifier = this.drawBehind {
    val c = colors()
    val outline = shape.createOutline(size, layoutDirection, this)
    when (style) {
        GlassStyle.Button -> {
            drawOutline(outline, Color.Black.copy(alpha = 0.10f))
            drawOutline(
                outline,
                Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = if (active) 0.28f else 0.14f),
                        c.accent.copy(alpha = if (active) 0.46f else 0.30f),
                    )
                )
            )
        }
        GlassStyle.Accent -> {
            drawOutline(
                outline,
                Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.30f), c.accent.copy(alpha = 0.62f)))
            )
        }
        GlassStyle.Hero -> {
            drawOutline(outline, Color.Black.copy(alpha = 0.12f))
            drawOutline(
                outline,
                Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.22f), c.accent.copy(alpha = 0.58f)))
            )
        }
        GlassStyle.Pill -> {
            drawOutline(outline, Color.Black.copy(alpha = 0.26f))
            drawOutline(
                outline,
                Brush.horizontalGradient(
                    listOf(
                        Color.White.copy(alpha = 0.10f),
                        c.accent.copy(alpha = 0.18f),
                        c.accent.copy(alpha = 0.64f),
                    )
                )
            )
        }
        GlassStyle.Panel -> {
            drawOutline(outline, Brush.verticalGradient(listOf(c.top.copy(alpha = 0.97f), c.bottom.copy(alpha = 0.99f))))
        }
    }
    // rim light
    drawOutline(
        outline,
        Brush.linearGradient(
            listOf(
                Color.White.copy(alpha = 0.60f),
                Color.White.copy(alpha = 0.05f),
                Color.White.copy(alpha = 0.30f),
            ),
            start = Offset.Zero,
            end = Offset(size.width, size.height),
        ),
        style = Stroke(width = 1.2.dp.toPx()),
    )
}

@Composable
fun GlassButton(
    onClick: () -> Unit,
    size: Dp,
    colors: () -> TrackColors,
    modifier: Modifier = Modifier,
    style: GlassStyle = GlassStyle.Button,
    active: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale = animateFloatAsState(
        targetValue = if (pressed) 0.9f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 600f),
        label = "press",
    )
    Box(
        modifier = modifier
            .size(size)
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            }
            .glass(CircleShape, colors, style, active)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

/** Fades the top and/or bottom edge of a scrolling area into transparency. */
fun Modifier.verticalFade(top: Dp, bottom: Dp): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val h = size.height
        val t = (top.toPx() / h).coerceIn(0f, 0.5f)
        val b = (bottom.toPx() / h).coerceIn(0f, 0.5f)
        drawRect(
            brush = Brush.verticalGradient(
                0f to Color.Transparent,
                t to Color.Black,
                (1f - b) to Color.Black,
                1f to Color.Transparent,
            ),
            blendMode = BlendMode.DstIn,
        )
    }

// ---------------------------------------------------------------------------------------------
// Thumbnails
// ---------------------------------------------------------------------------------------------

@Composable
fun rememberThumb(track: Track): ImageBitmap? {
    val store = rememberApp().artwork
    val initial = remember(track.id) { store.peekThumb(track) ?: store.peek(track)?.art }
    val state = produceState<ImageBitmap?>(initialValue = initial, key1 = track.id) {
        if (value == null) value = store.thumb(track)
    }
    return state.value
}

@Composable
fun ArtThumb(
    track: Track,
    size: Dp,
    modifier: Modifier = Modifier,
    corner: Dp = 12.dp,
) {
    val img = rememberThumb(track)
    Box(
        modifier
            .size(size)
            .clip(RoundedCornerShape(corner))
            .background(Color(0xFF1A1C3A))
    ) {
        if (img != null) {
            Image(
                bitmap = img,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Bottom sheet
// ---------------------------------------------------------------------------------------------

/**
 * A bottom sheet that slides up over the screen. Fill the whole parent with it:
 * it draws its own dimmed background and closes on back / outside tap.
 */
@Composable
fun GlassSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    heightFraction: Float? = null,
    colors: () -> TrackColors = { TrackColors.Default },
    content: @Composable ColumnScope.() -> Unit,
) {
    BackHandler(enabled = visible, onBack = onDismiss)
    val shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)
    Box(modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(220)),
            exit = fadeOut(tween(200)),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.55f))
                    .noRippleClickable(onClick = onDismiss)
            )
        }
        AnimatedVisibility(
            visible = visible,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(spring(dampingRatio = 0.86f, stiffness = 420f)) { it },
            exit = slideOutVertically(tween(220, easing = FastOutSlowInEasing)) { it },
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .then(if (heightFraction != null) Modifier.fillMaxHeight(heightFraction) else Modifier)
                    .glass(shape, colors, GlassStyle.Panel)
                    .clip(shape)
                    .noRippleClickable { /* swallow taps so they do not reach the dim background */ }
                    .navigationBarsPadding()
            ) {
                Box(
                    Modifier
                        .padding(top = 10.dp, bottom = 8.dp)
                        .size(width = 38.dp, height = 4.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.28f))
                        .align(Alignment.CenterHorizontally)
                )
                content()
            }
        }
    }
}

@Composable
fun ActionRow(
    label: String,
    onClick: () -> Unit,
    icon: String? = null,
    trailing: String? = null,
    tint: Color = Color.White,
    reserveIconSpace: Boolean = false,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            LIcon(icon, tint = tint.copy(alpha = 0.92f), iconSize = 22.dp)
            Spacer(Modifier.width(18.dp))
        } else if (reserveIconSpace) {
            Spacer(Modifier.width(40.dp))
        }
        Text(
            label,
            color = tint,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f),
        )
        if (trailing != null) {
            Text(trailing, color = Color.White.copy(alpha = 0.55f), fontSize = 14.sp)
        }
    }
}



fun DrawScope.drawOutline(
    outline: Outline,
    color: Color,
    alpha: Float = 1f,
    style: DrawStyle = Fill,
    colorFilter: ColorFilter? = null,
    blendMode: BlendMode = DrawScope.DefaultBlendMode
) {
    val c = color.copy(alpha = alpha)
    when (outline) {
        is Outline.Rectangle -> drawRect(c, Offset(outline.rect.left, outline.rect.top), Size(outline.rect.width, outline.rect.height))
        is Outline.Rounded -> drawRoundRect(c, Offset(outline.roundRect.left, outline.roundRect.top), Size(outline.roundRect.width, outline.roundRect.height), CornerRadius(outline.roundRect.topLeftCornerRadius.x, outline.roundRect.topLeftCornerRadius.y))
        is Outline.Generic -> drawPath(outline.path, c)
    }
}

fun DrawScope.drawOutline(
    outline: Outline,
    brush: Brush,
    alpha: Float = 1f,
    style: DrawStyle = Fill,
    colorFilter: ColorFilter? = null,
    blendMode: BlendMode = DrawScope.DefaultBlendMode
) {
    val b = brush
    when (outline) {
        is Outline.Rectangle -> drawRect(b, Offset(outline.rect.left, outline.rect.top), Size(outline.rect.width, outline.rect.height))
        is Outline.Rounded -> drawRoundRect(b, Offset(outline.roundRect.left, outline.roundRect.top), Size(outline.roundRect.width, outline.roundRect.height), CornerRadius(outline.roundRect.topLeftCornerRadius.x, outline.roundRect.topLeftCornerRadius.y))
        is Outline.Generic -> drawPath(outline.path, b)
    }
}
