package com.lumina.player.data
import androidx.compose.ui.graphics.asAndroidBitmap

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.media.MediaMetadataRetriever
import android.util.LruCache
import android.util.Size
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.Random
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.roundToInt

/** Everything the Now Playing screen needs to know about one cover. Built once, then cached. */
@Immutable
class ArtworkBundle(
    val art: ImageBitmap,
    val blur: ImageBitmap,
    val colors: TrackColors,
    val bitmap: Bitmap,
)

/**
 * Loads album covers off the main thread, keeps them in a memory cache, and pre-computes
 * a blurred copy + a color palette for the dynamic background.
 * Songs without a cover get a generated gradient so the screen always looks good.
 */
class ArtworkStore(private val context: Context) {

    private val resolver = context.contentResolver
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gate = Semaphore(3)
    private val inflight = ConcurrentHashMap<String, Deferred<ArtworkBundle>>()

    private val bundles = object : LruCache<String, ArtworkBundle>(40 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ArtworkBundle): Int = value.bitmap.byteCount + 64 * 1024
    }

    private val thumbs = object : LruCache<String, ImageBitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 4
    }

    // ------------------------------------------------------------------ public API
    private suspend fun remoteArt(track: Track): Bitmap? {
        return try {
            com.lumina.player.ui.RemoteCoverFetcher.load(context, track)?.asAndroidBitmap()
        } catch (_: Throwable) { null }
    }

    fun peek(track: Track): ArtworkBundle? = bundles.get(track.id)

    fun peekThumb(track: Track): ImageBitmap? = thumbs.get(track.id)

    /** Full artwork bundle. Never throws; falls back to a generated cover. */
    suspend fun get(track: Track): ArtworkBundle {
        bundles.get(track.id)?.let { return it }
        val job = inflight.getOrPut(track.id) {
            scope.async {
                gate.withPermit { buildSafe(track) }.also { bundles.put(track.id, it) }
            }.also { d -> d.invokeOnCompletion { inflight.remove(track.id) } }
        }
        return job.await()
    }

    /** Small cover for lists. */
    suspend fun thumb(track: Track): ImageBitmap {
        thumbs.get(track.id)?.let { return it }
        bundles.get(track.id)?.let { return it.art }
        return withContext(Dispatchers.IO) {
            gate.withPermit {
                val decoded = try {
                    decodeSmall(track) ?: remoteArt(track)
                } catch (t: Throwable) {
                    null
                }
                val img = (decoded ?: placeholder(track, 160)).asImageBitmap()
                thumbs.put(track.id, img)
                img
            }
        }
    }

    /** Cover for the notification / lock screen (max 512 px). */
    suspend fun notificationBitmap(track: Track): Bitmap {
        val b = get(track).bitmap
        val m = max(b.width, b.height)
        if (m <= 512) return b
        val s = 512f / m
        return Bitmap.createScaledBitmap(
            b,
            (b.width * s).roundToInt().coerceAtLeast(1),
            (b.height * s).roundToInt().coerceAtLeast(1),
            true
        )
    }

    // ------------------------------------------------------------------ building a bundle
    private fun buildSafe(track: Track): ArtworkBundle = try {
        build(track)
    } catch (t: Throwable) {
        val art = placeholder(track, 256)
        ArtworkBundle(art.asImageBitmap(), art.asImageBitmap(), TrackColors.Default, art)
    }

    private fun build(track: Track): ArtworkBundle {
        val decoded = try {
            decodeArtwork(track, 1024)
        } catch (t: Throwable) {
            null
        }
        val art = decoded ?: placeholder(track, 768)
        val small = Bitmap.createScaledBitmap(art, 56, 56, true)
        val colors = try {
            extractColors(small)
        } catch (t: Throwable) {
            TrackColors.Default
        }
        val blurred = boxBlur(small, radius = 4, passes = 2)
        return ArtworkBundle(art.asImageBitmap(), blurred.asImageBitmap(), colors, art)
    }

    private fun decodeArtwork(track: Track, target: Int): Bitmap? {
        // 1) picture embedded in the file (works for every kind of URI)
        embeddedPicture(track)?.let { bytes ->
            decodeSampled(bytes, target)?.let { return ensureSoftware(it) }
        }
        // 2) Android's own thumbnail (album art file in the folder, cached art, ...)
        return try {
            ensureSoftware(resolver.loadThumbnail(track.uri, Size(target, target), null))
        } catch (e: Exception) {
            null
        }
    }

    private fun decodeSmall(track: Track): Bitmap? {
        try {
            return ensureSoftware(resolver.loadThumbnail(track.uri, Size(160, 160), null))
        } catch (e: Exception) {
            // fall through to the embedded picture
        }
        val bytes = embeddedPicture(track) ?: return null
        return decodeSampled(bytes, 160)?.let { ensureSoftware(it) }
    }

    private fun embeddedPicture(track: Track): ByteArray? {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(context, track.uri)
            mmr.embeddedPicture
        } catch (e: Exception) {
            null
        } finally {
            try {
                mmr.release()
            } catch (e: Exception) {
                // ignore
            }
        }
    }

    private fun decodeSampled(bytes: ByteArray, target: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= target && bounds.outHeight / (sample * 2) >= target) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        val longest = max(bmp.width, bmp.height)
        if (longest <= target) return bmp
        val s = target.toFloat() / longest
        val scaled = Bitmap.createScaledBitmap(
            bmp,
            (bmp.width * s).roundToInt().coerceAtLeast(1),
            (bmp.height * s).roundToInt().coerceAtLeast(1),
            true
        )
        if (scaled !== bmp) bmp.recycle()
        return scaled
    }

    private fun ensureSoftware(bmp: Bitmap): Bitmap =
        if (bmp.config == Bitmap.Config.HARDWARE) bmp.copy(Bitmap.Config.ARGB_8888, false) else bmp

    // ------------------------------------------------------------------ colors
    private fun extractColors(small: Bitmap): TrackColors {
        val p = Palette.from(small).maximumColorCount(12).generate()
        val vibrant = p.vibrantSwatch ?: p.lightVibrantSwatch ?: p.dominantSwatch ?: p.mutedSwatch
        val dark = p.darkVibrantSwatch ?: p.darkMutedSwatch ?: p.dominantSwatch ?: vibrant
        val vibRgb = vibrant?.rgb ?: 0xFF4A5BFF.toInt()
        val darkRgb = dark?.rgb ?: vibRgb
        return TrackColors(
            top = tone(darkRgb, 0.35f, 0.85f, 0.13f, 0.24f),
            bottom = tone(darkRgb, 0.30f, 0.80f, 0.045f, 0.10f),
            accent = tone(vibRgb, 0.45f, 0.95f, 0.52f, 0.68f),
            glow = tone(vibRgb, 0.50f, 1.00f, 0.40f, 0.58f),
        )
    }

    /** Clamps saturation/lightness of a color so it always works as UI tint. Grays stay gray. */
    private fun tone(argb: Int, sMin: Float, sMax: Float, lMin: Float, lMax: Float): Color {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(argb, hsl)
        if (hsl[1] >= 0.12f) hsl[1] = hsl[1].coerceIn(sMin, sMax)
        hsl[2] = hsl[2].coerceIn(lMin, lMax)
        return Color(ColorUtils.HSLToColor(hsl))
    }

    // ------------------------------------------------------------------ blur (tiny bitmap, so it is instant)
    private fun boxBlur(src: Bitmap, radius: Int, passes: Int): Bitmap {
        val w = src.width
        val h = src.height
        val a = IntArray(w * h)
        src.getPixels(a, 0, w, 0, 0, w, h)
        val b = IntArray(w * h)
        repeat(passes) {
            blurLines(a, b, w, h, radius, true)
            blurLines(b, a, w, h, radius, false)
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(a, 0, w, 0, 0, w, h)
        return out
    }

    private fun blurLines(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
        val lines = if (horizontal) h else w
        val len = if (horizontal) w else h
        val div = 2 * r + 1
        for (line in 0 until lines) {
            var sr = 0
            var sg = 0
            var sb = 0
            for (i in -r..r) {
                val px = src[pos(line, i.coerceIn(0, len - 1), w, horizontal)]
                sr += (px shr 16) and 0xFF
                sg += (px shr 8) and 0xFF
                sb += px and 0xFF
            }
            for (i in 0 until len) {
                dst[pos(line, i, w, horizontal)] =
                    (0xFF shl 24) or ((sr / div) shl 16) or ((sg / div) shl 8) or (sb / div)
                val add = src[pos(line, (i + r + 1).coerceAtMost(len - 1), w, horizontal)]
                val rem = src[pos(line, (i - r).coerceAtLeast(0), w, horizontal)]
                sr += ((add shr 16) and 0xFF) - ((rem shr 16) and 0xFF)
                sg += ((add shr 8) and 0xFF) - ((rem shr 8) and 0xFF)
                sb += (add and 0xFF) - (rem and 0xFF)
            }
        }
    }

    private fun pos(line: Int, i: Int, w: Int, horizontal: Boolean): Int =
        if (horizontal) line * w + i else i * w + line

    // ------------------------------------------------------------------ generated cover
    private fun placeholder(track: Track, size: Int): Bitmap {
        val rnd = Random((track.album + track.artist).hashCode().toLong())
        val h1 = rnd.nextFloat() * 360f
        val h2 = (h1 + 40f + rnd.nextFloat() * 70f) % 360f
        val c1 = ColorUtils.HSLToColor(floatArrayOf(h1, 0.62f, 0.42f))
        val c2 = ColorUtils.HSLToColor(floatArrayOf(h2, 0.72f, 0.18f))
        val s = size.toFloat()

        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        paint.shader = LinearGradient(0f, 0f, s, s, c1, c2, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, s, s, paint)

        paint.shader = RadialGradient(
            s * 0.25f, s * 0.2f, s * 0.7f,
            android.graphics.Color.argb(95, 255, 255, 255), android.graphics.Color.TRANSPARENT,
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, s, s, paint)

        // a simple "vinyl record" symbol
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.color = android.graphics.Color.argb(150, 255, 255, 255)
        paint.strokeWidth = s * 0.035f
        canvas.drawCircle(s / 2f, s / 2f, s * 0.24f, paint)
        paint.strokeWidth = s * 0.012f
        paint.color = android.graphics.Color.argb(110, 255, 255, 255)
        canvas.drawCircle(s / 2f, s / 2f, s * 0.16f, paint)
        paint.style = Paint.Style.FILL
        paint.color = android.graphics.Color.argb(190, 255, 255, 255)
        canvas.drawCircle(s / 2f, s / 2f, s * 0.045f, paint)
        return bmp
    }
}
