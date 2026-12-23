package com.lumina.player.ui.player

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.Player
import com.lumina.player.data.ArtworkBundle
import com.lumina.player.data.ArtworkStore
import com.lumina.player.data.Track
import com.lumina.player.data.TrackColors
import com.lumina.player.data.lerpColors
import com.lumina.player.playback.PlayerUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.exp

/** Forward = swipe LEFT = next song.  Backward = swipe RIGHT = previous song. */
enum class SwipeDir { Forward, Backward }

/**
 * The single source of truth for the "physical card" interaction.
 *
 * One number, [offset] (pixels, negative = card moved left), drives EVERYTHING that moves:
 * the artwork cards, the title/artist text, the lyrics, the background colors and the progress bar.
 * Those layers read [offset] inside draw/graphicsLayer blocks, so a swipe never recomposes the screen.
 *
 * Flow of a swipe:
 *   finger down/drag  ->  [dragStart] / [dragBy]       (offset follows the finger, with rubber-band resistance)
 *   finger up         ->  [dragEnd]                    (decides: commit or cancel)
 *   commit            ->  spring to +-width, then swap the cards in ONE state change, THEN tell the player to skip
 *   cancel            ->  spring back to 0, song unchanged
 *
 * When the player changes song by itself (notification button, song ended, tap in the queue)
 * the same animation is played, see [onPlayerState].
 */
@Stable
class DeckState(
    private val scope: CoroutineScope,
    private val artwork: ArtworkStore,
    private val haptic: (strong: Boolean) -> Unit,
    private val onSkip: (SwipeDir) -> Unit,
) {
    /** Width of the screen in pixels. */
    var width by mutableFloatStateOf(1080f)

    /** Fling speed (px/s) that counts as "flicked". */
    var flingThreshold: Float = 1500f

    /** Horizontal position of the top card in pixels. Negative = moved left. */
    var offset by mutableFloatStateOf(0f)
        private set

    /** The song in the middle. */
    var current by mutableStateOf<Track?>(null)
        private set

    /** The song waiting behind the card, revealed by swiping left. */
    var forward by mutableStateOf<Track?>(null)
        private set

    /** The song waiting behind the card, revealed by swiping right. */
    var backward by mutableStateOf<Track?>(null)
        private set

    /** Covers + colors for the three songs above (shared by all layers). */
    val bundles = mutableStateMapOf<String, ArtworkBundle>()

    private enum class Kind { None, Cancel, Commit, External }

    private var kind = Kind.None
    private var job: Job? = null
    private var dragging = false
    private var raw = 0f
    private var armed = false
    private var pending: SwipeDir? = null

    /** Newest state we act on (we move it forward ourselves right after a swipe). */
    private var latest = PlayerUiState()

    /** Newest state exactly as the player reported it. */
    private var lastReal = PlayerUiState()

    /** After a swipe we wait until the player confirms it is on this song. */
    private var expectedId: String? = null

    // ------------------------------------------------------------------ read by the layers
    /** -1 (fully left) .. +1 (fully right). */
    fun progress(): Float = (offset / width).coerceIn(-1f, 1f)

    /** Colors of the current song, blended towards the song that is being revealed. */
    fun colors(): TrackColors {
        val base = current?.let { bundles[it.id]?.colors } ?: TrackColors.Default
        val t = progress()
        if (t == 0f) return base
        val incoming = (if (t < 0f) forward else backward)?.let { bundles[it.id]?.colors } ?: return base
        return lerpColors(base, incoming, abs(t))
    }

    /** The song currently being revealed (or null when the card is at rest). */
    fun incoming(): Track? {
        val o = offset
        return when {
            o < 0f -> forward
            o > 0f -> backward
            else -> null
        }
    }

    // ------------------------------------------------------------------ player -> deck
    fun onPlayerState(ui: PlayerUiState) {
        lastReal = ui
        val exp = expectedId
        if (exp != null) {
            if (ui.current?.id != exp) return // an older update, still waiting for the skip we sent
            expectedId = null
        }
        latest = ui
        if (isIdle()) reconcile()
    }

    private fun isIdle() = !dragging && kind != Kind.Commit && kind != Kind.External

    private fun reconcile() {
        val ui = latest
        val target = ui.current
        if (target == null) {
            setDeck(null, null, null)
            return
        }
        val cur = current
        if (cur == null || cur.id == target.id) {
            setDeck(target, ui.trackAt(ui.neighborIndex(1)), ui.trackAt(ui.neighborIndex(-1)))
            return
        }
        // The player moved to another song on its own: play the same swipe animation.
        startExternal(directionOf(ui, cur), target)
    }

    private fun directionOf(ui: PlayerUiState, from: Track): SwipeDir {
        val q = ui.queue
        val fromIndex = q.indexOfFirst { it.id == from.id }
        val toIndex = ui.index
        if (fromIndex < 0) return SwipeDir.Forward
        val n = q.size
        if (ui.repeat == Player.REPEAT_MODE_ALL && n > 2) {
            if (fromIndex == n - 1 && toIndex == 0) return SwipeDir.Forward
            if (fromIndex == 0 && toIndex == n - 1) return SwipeDir.Backward
        }
        return if (toIndex >= fromIndex) SwipeDir.Forward else SwipeDir.Backward
    }

    private fun startExternal(dir: SwipeDir, target: Track) {
        job?.cancel()
        kind = Kind.External
        if (dir == SwipeDir.Forward) forward = target else backward = target
        loadBundles()
        val goal = if (dir == SwipeDir.Forward) -width else width
        job = scope.launch {
            animate(
                initialValue = offset,
                targetValue = goal,
                initialVelocity = 0f,
                animationSpec = spring(dampingRatio = 0.9f, stiffness = 380f, visibilityThreshold = 0.5f),
            ) { value, _ -> offset = value }

            val ui = latest
            val ni = ui.index
            setDeck(
                ui.trackAt(ni) ?: target,
                ui.trackAt(ui.neighborIndex(1, ni)),
                ui.trackAt(ui.neighborIndex(-1, ni)),
            )
            offset = 0f
            raw = 0f
            kind = Kind.None
            job = null
            runPending()
        }
    }

    // ------------------------------------------------------------------ finger -> deck
    /** Returns false when a swipe cannot start right now (the previous one is still finishing). */
    fun dragStart(): Boolean {
        if (current == null) return false
        if (kind == Kind.Commit || kind == Kind.External) return false
        job?.cancel() // the user can catch a card that is springing back
        job = null
        kind = Kind.None
        dragging = true
        raw = offset
        armed = abs(offset) > width * COMMIT_FRACTION
        return true
    }

    fun dragBy(dx: Float) {
        if (!dragging) return
        raw += dx
        offset = rubber(raw)
        val crossed = abs(offset) > width * COMMIT_FRACTION
        if (crossed != armed) {
            armed = crossed
            haptic(false) // light tick when the swipe becomes "enough" (and when it stops being)
        }
    }

    fun dragEnd(velocity: Float) {
        if (!dragging) return
        dragging = false
        val byOffset = when {
            offset <= -width * COMMIT_FRACTION -> SwipeDir.Forward
            offset >= width * COMMIT_FRACTION -> SwipeDir.Backward
            else -> null
        }
        val byFling = if (abs(velocity) > flingThreshold) {
            if (velocity < 0f) SwipeDir.Forward else SwipeDir.Backward
        } else {
            null
        }
        val sameSide = abs(offset) < width * 0.04f || (offset < 0f) == (velocity < 0f)
        val dir = if (byFling != null && sameSide) byFling else byOffset
        if (dir != null && canGo(dir)) commit(dir, velocity) else cancel(velocity)
    }

    /** 1:1 with the finger in the normal range, then growing resistance; never leaves the screen. */
    private fun rubber(value: Float): Float {
        val negative = value < 0f
        val dir = if (negative) SwipeDir.Forward else SwipeDir.Backward
        val hasNeighbor = canGo(dir)
        val a = abs(value)
        val soft = if (hasNeighbor) width * 0.80f else 0f
        val max = if (hasNeighbor) width else width * 0.16f
        val shown = if (a <= soft) {
            a
        } else {
            val room = max - soft
            soft + room * (1f - exp(-(a - soft) / (room * 1.6f)))
        }
        return if (negative) -shown else shown
    }

    private fun canGo(dir: SwipeDir): Boolean =
        latest.neighborIndex(if (dir == SwipeDir.Forward) 1 else -1) >= 0

    // ------------------------------------------------------------------ buttons
    /** Next / Previous button: plays exactly the same animation as a finished swipe. */
    fun skip(dir: SwipeDir) {
        if (dragging) return
        if (kind == Kind.Commit || kind == Kind.External) {
            pending = dir // remember one extra tap, run it when the current animation ends
            return
        }
        skipNow(dir)
    }

    private fun skipNow(dir: SwipeDir) {
        if (canGo(dir)) commit(dir, 0f) else nudge(dir)
    }

    private fun runPending() {
        val p = pending ?: return
        pending = null
        skipNow(p)
    }

    // ------------------------------------------------------------------ the three animations
    /** Swipe completed: slide the old card out, the new one in, then really change the song. */
    private fun commit(dir: SwipeDir, velocity: Float) {
        val ui = latest
        val ni = ui.neighborIndex(if (dir == SwipeDir.Forward) 1 else -1)
        val target = ui.trackAt(ni)
        if (target == null) {
            cancel(velocity)
            return
        }
        job?.cancel()
        kind = Kind.Commit
        if (dir == SwipeDir.Forward) forward = target else backward = target
        loadBundles()
        val goal = if (dir == SwipeDir.Forward) -width else width
        job = scope.launch {
            animate(
                initialValue = offset,
                targetValue = goal,
                initialVelocity = velocity,
                animationSpec = spring(dampingRatio = 0.92f, stiffness = 420f, visibilityThreshold = 0.5f),
            ) { value, _ -> offset = value }

            // Swap everything in one go: the incoming card (already full size, in the middle)
            // becomes the current card and the offset returns to 0. Nothing visibly changes.
            setDeck(
                target,
                ui.trackAt(ui.neighborIndex(1, ni)),
                ui.trackAt(ui.neighborIndex(-1, ni)),
            )
            offset = 0f
            raw = 0f
            latest = ui.copy(index = ni)
            expectedId = target.id
            kind = Kind.None
            job = null

            haptic(true)
            onSkip(dir) // NOW the music really changes
            confirmLater(target.id)
            runPending()
        }
    }

    /** Swipe was too short: spring back, nothing changes. */
    private fun cancel(velocity: Float) {
        job?.cancel()
        kind = Kind.Cancel
        job = scope.launch {
            animate(
                initialValue = offset,
                targetValue = 0f,
                initialVelocity = velocity,
                animationSpec = spring(dampingRatio = 0.74f, stiffness = 420f, visibilityThreshold = 0.5f),
            ) { value, _ -> offset = value }
            raw = 0f
            kind = Kind.None
            job = null
            runPending()
            if (isIdle() && expectedId == null) reconcile()
        }
    }

    /** A little bounce when there is no song in that direction. */
    private fun nudge(dir: SwipeDir) {
        job?.cancel()
        kind = Kind.Cancel
        offset = (if (dir == SwipeDir.Forward) -1f else 1f) * 44f
        job = scope.launch {
            animate(
                initialValue = offset,
                targetValue = 0f,
                initialVelocity = 0f,
                animationSpec = spring(dampingRatio = 0.5f, stiffness = 520f, visibilityThreshold = 0.5f),
            ) { value, _ -> offset = value }
            raw = 0f
            kind = Kind.None
            job = null
            runPending()
        }
    }

    /** Safety net: if the player never confirms the skip, fall back to what it really says. */
    private fun confirmLater(id: String) {
        scope.launch {
            delay(1500)
            if (expectedId == id) {
                expectedId = null
                latest = lastReal
                if (isIdle()) reconcile()
            }
        }
    }

    // ------------------------------------------------------------------ bookkeeping
    private fun setDeck(c: Track?, f: Track?, b: Track?) {
        current = c
        forward = f
        backward = b
        loadBundles()
    }

    private fun loadBundles() {
        val wanted = listOfNotNull(current, forward, backward)
        for (t in wanted) {
            if (bundles[t.id] != null) continue
            val cached = artwork.peek(t)
            if (cached != null) {
                bundles[t.id] = cached
            } else {
                scope.launch { bundles[t.id] = artwork.get(t) }
            }
        }
        if (bundles.size > 8) {
            val keep = wanted.map { it.id }.toSet()
            val drop = bundles.keys.filter { it !in keep }
            drop.forEach { bundles.remove(it) }
        }
    }

    companion object {
        /** Fraction of the screen width the card must travel to count as a swipe. */
        const val COMMIT_FRACTION = 0.30f
    }
}
