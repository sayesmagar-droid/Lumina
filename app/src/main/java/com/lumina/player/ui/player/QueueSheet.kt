package com.lumina.player.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.lumina.player.data.TrackColors
import com.lumina.player.playback.PlayerUiState
import com.lumina.player.ui.ArtThumb
import com.lumina.player.ui.GlassButton
import com.lumina.player.ui.GlassSheet
import com.lumina.player.ui.LIcon
import com.lumina.player.ui.LIcons

@Composable
fun QueueSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    ui: PlayerUiState,
    colors: () -> TrackColors,
    onPlayIndex: (Int) -> Unit,
    onRemove: (Int) -> Unit,
    onMove: (Int, Int) -> Unit,
) {
    GlassSheet(visible = visible, onDismiss = onDismiss, heightFraction = 0.80f, colors = colors) {
        QueueContent(ui, colors, onDismiss, onPlayIndex, onRemove, onMove)
    }
}

@Composable
private fun ColumnScope.QueueContent(
    ui: PlayerUiState,
    colors: () -> TrackColors,
    onDismiss: () -> Unit,
    onPlayIndex: (Int) -> Unit,
    onRemove: (Int) -> Unit,
    onMove: (Int, Int) -> Unit,
) {
    val latestUi by rememberUpdatedState(ui)
    val latestMove by rememberUpdatedState(onMove)

    // A local copy of the queue lets rows follow the finger while dragging.
    // The real queue is changed once, when the finger lifts.
    var local by remember { mutableStateOf(ui.queue) }
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragDelta by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(ui.queue) {
        if (draggingId == null) local = ui.queue
    }

    val listState = rememberLazyListState()
    LaunchedEffect(Unit) {
        listState.scrollToItem((ui.index - 1).coerceAtLeast(0))
    }

    fun finishDrag() {
        val id = draggingId
        draggingId = null
        dragDelta = 0f
        if (id != null) {
            val from = latestUi.queue.indexOfFirst { it.id == id }
            val to = local.indexOfFirst { it.id == id }
            if (from >= 0 && to >= 0 && from != to) latestMove(from, to)
        }
    }

    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 18.dp, top = 4.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Queue", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            val where = if (ui.source.isBlank()) "" else " · ${ui.source}"
            Text(
                "${ui.queue.size} songs$where",
                color = Color.White.copy(alpha = 0.55f),
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        GlassButton(onClick = onDismiss, size = 40.dp, colors = colors) {
            LIcon(LIcons.Close, iconSize = 18.dp)
        }
    }

    if (local.isEmpty()) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text("Nothing in the queue yet", color = Color.White.copy(alpha = 0.55f), fontSize = 16.sp)
        }
        return
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .weight(1f)
            .fillMaxWidth(),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        itemsIndexed(local, key = { _, t -> t.id }) { _, track ->
            val dragging = draggingId == track.id
            val isCurrent = ui.current?.id == track.id
            Row(
                Modifier
                    .fillMaxWidth()
                    .then(
                        if (dragging) {
                            Modifier
                                .zIndex(1f)
                                .graphicsLayer {
                                    translationY = dragDelta
                                    scaleX = 1.02f
                                    scaleY = 1.02f
                                }
                        } else {
                            Modifier.animateItem()
                        }
                    )
                    .background(
                        when {
                            dragging -> Color.White.copy(alpha = 0.14f)
                            isCurrent -> Color.White.copy(alpha = 0.07f)
                            else -> Color.Transparent
                        }
                    )
                    .clickable {
                        val i = latestUi.queue.indexOfFirst { it.id == track.id }
                        if (i >= 0) onPlayIndex(i)
                    }
                    .padding(start = 8.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // drag handle
                Box(
                    Modifier
                        .size(40.dp)
                        .pointerInput(track.id) {
                            detectDragGestures(
                                onDragStart = {
                                    draggingId = track.id
                                    dragDelta = 0f
                                },
                                onDragEnd = { finishDrag() },
                                onDragCancel = { finishDrag() },
                                onDrag = { change, amount ->
                                    change.consume()
                                    dragDelta += amount.y
                                    val rows = listState.layoutInfo.visibleItemsInfo
                                    val me = rows.firstOrNull { it.key == track.id }
                                    if (me != null) {
                                        val center = me.offset + me.size / 2f + dragDelta
                                        val other = rows.firstOrNull {
                                            it.key != track.id && center >= it.offset && center <= it.offset + it.size
                                        }
                                        if (other != null) {
                                            val from = local.indexOfFirst { it.id == track.id }
                                            val to = local.indexOfFirst { it.id == other.key }
                                            if (from >= 0 && to >= 0 && from != to) {
                                                val moved = local.toMutableList()
                                                val item = moved.removeAt(from)
                                                moved.add(to, item)
                                                local = moved
                                                // keep the row under the finger after it changed place
                                                dragDelta += (me.offset - other.offset)
                                            }
                                        }
                                    }
                                },
                            )
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    LIcon(LIcons.DragHandle, tint = Color.White.copy(alpha = 0.45f), iconSize = 22.dp)
                }

                ArtThumb(track = track, size = 48.dp, corner = 10.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        track.title,
                        color = if (isCurrent) colors().accent.copy(alpha = 1f) else Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        track.artist,
                        color = Color.White.copy(alpha = 0.55f),
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(
                    Modifier
                        .size(44.dp)
                        .clickable {
                            val i = latestUi.queue.indexOfFirst { it.id == track.id }
                            if (i >= 0) onRemove(i)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    LIcon(LIcons.Close, tint = Color.White.copy(alpha = 0.5f), iconSize = 18.dp)
                }
            }
        }
    }
}
