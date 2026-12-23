package com.lumina.player.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lumina.player.data.Track
import com.lumina.player.data.makeOnlineTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object RemoteCoverFetcher {
    private val mem = LruCache<String, ImageBitmap>(80)

    fun peek(trackId: String): ImageBitmap? = mem.get(trackId)

    private fun cacheDir(context: Context): File {
        val d = File(context.filesDir, "remote_covers")
        if (!d.exists()) d.mkdirs()
        return d
    }

    private fun diskFile(context: Context, id: String): File =
        File(cacheDir(context), id.replace('/', '_').replace(':', '_') + ".jpg")

    private fun saveBytes(context: Context, id: String, bytes: ByteArray): ImageBitmap? {
        return try {
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
            val ib = bmp.asImageBitmap()
            mem.put(id, ib)
            try { FileOutputStream(diskFile(context, id)).use { it.write(bytes) } } catch (_: Throwable) {}
            ib
        } catch (_: Throwable) { null }
    }

    private fun httpGet(urlStr: String): ByteArray? {
        return try {
            val conn = URL(urlStr).openConnection() as HttpURLConnection
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", "Mozilla/5.0")
            val res = conn.inputStream.use { it.readBytes() }
            conn.disconnect()
            res
        } catch (_: Throwable) { null }
    }

    suspend fun loadUrl(context: Context, id: String, url: String): ImageBitmap? = withContext(Dispatchers.IO) {
        mem.get(id)?.let { return@withContext it }
        val f = diskFile(context, id)
        if (f.exists()) {
            val bytes = try { f.readBytes() } catch (_: Throwable) { null }
            if (bytes != null) {
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                if (bmp != null) { mem.put(id, bmp); return@withContext bmp }
            }
        }
        val bytes = httpGet(url) ?: return@withContext null
        saveBytes(context, id, bytes)
    }

    private fun embedded(context: Context, track: Track): ImageBitmap? {
        val raw = track.uri.toString()
        if (raw.startsWith("http")) return null
        return try {
            val path = if (raw.startsWith("file://")) Uri.parse(raw).path ?: raw else raw
            val mmr = MediaMetadataRetriever()
            mmr.setDataSource(path)
            val art = mmr.embeddedPicture
            mmr.release()
            if (art != null) saveBytes(context, track.id, art) else null
        } catch (_: Throwable) { null }
    }

    private fun itunesArtUrl(title: String, artist: String): String? {
        val t = title.trim()
        val a = artist.trim()
        if (t.isEmpty()) return null
        val queries = ArrayList<String>()
        if (a.isNotEmpty() && !a.equals("Unknown artist", true) && !a.equals("Unknown", true)) {
            queries.add("$t $a")
        }
        queries.add(t)
        for (q0 in queries) {
            val q = URLEncoder.encode(q0, "UTF-8")
            val bytes = httpGet("https://itunes.apple.com/search?term=$q&media=music&entity=song&limit=1") ?: continue
            val arr = JSONObject(String(bytes, Charsets.UTF_8)).optJSONArray("results") ?: continue
            if (arr.length() == 0) continue
            val art = arr.getJSONObject(0).optString("artworkUrl100", "")
            if (art.isNotBlank()) return art.replace("100x100", "600x600")
        }
        return null
    }

    suspend fun load(context: Context, track: Track): ImageBitmap? = withContext(Dispatchers.IO) {
        mem.get(track.id)?.let { return@withContext it }
        val f = diskFile(context, track.id)
        if (f.exists()) {
            val bytes = try { f.readBytes() } catch (_: Throwable) { null }
            if (bytes != null) {
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                if (bmp != null) { mem.put(track.id, bmp); return@withContext bmp }
            }
        }
        embedded(context, track)?.let { return@withContext it }
        val artUrl = itunesArtUrl(track.title, track.artist) ?: return@withContext null
        val bytes = httpGet(artUrl) ?: return@withContext null
        saveBytes(context, track.id, bytes)
    }

    fun inject(store: Any, trackId: String, bmp: ImageBitmap) {
        try {
            for (f in store.javaClass.declaredFields) {
                f.isAccessible = true
                val v = f.get(store)
                if (v is MutableMap<*, *> && f.name.lowercase().let { it.contains("thumb") || it.contains("cover") || it.contains("cache") }) {
                    try { (v as MutableMap<Any?, Any?>)[trackId] = bmp } catch (_: Throwable) {}
                }
            }
        } catch (_: Throwable) {}
    }

    data class OnlineSong(val track: Track, val coverUrl: String)

    suspend fun fetchOnlineSongs(query: String): List<OnlineSong> = withContext(Dispatchers.IO) {
        val q = URLEncoder.encode(query, "UTF-8")
        val bytes = httpGet("https://itunes.apple.com/search?term=$q&media=music&entity=song&limit=35") ?: return@withContext emptyList()
        val arr = JSONObject(String(bytes, Charsets.UTF_8)).optJSONArray("results") ?: return@withContext emptyList()
        val out = ArrayList<OnlineSong>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val preview = o.optString("previewUrl", "")
            if (preview.isBlank()) continue
            val title = o.optString("trackName", "Unknown")
            val artist = o.optString("artistName", "Unknown")
            val album = o.optString("collectionName", "")
            val dur = o.optLong("trackTimeMillis", 30000L)
            val art = o.optString("artworkUrl100", "").replace("100x100", "600x600")
            val track = makeOnlineTrack(title, artist, album, dur, preview, art)
            out.add(OnlineSong(track, art))
        }
        out
    }
}

@Composable
fun RemoteArtThumb(url: String, size: Dp, corner: Dp, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var bmp by remember(url) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(url) {
        bmp = RemoteCoverFetcher.loadUrl(context, url.hashCode().toString(), url)
    }
    Box(
        modifier.size(size).clip(RoundedCornerShape(corner)).background(Color(0x33FFFFFF)),
        contentAlignment = Alignment.Center
    ) {
        if (bmp != null) {
            Image(bitmap = bmp!!, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Text("♪", color = Color.White.copy(alpha = 0.7f), fontSize = (size.value * 0.35f).sp)
        }
    }
}

@Composable
fun ArtThumb(track: Track, size: Dp, corner: Dp, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val app = rememberApp()
    var bmp by remember(track.id) { mutableStateOf<ImageBitmap?>(RemoteCoverFetcher.peek(track.id)) }
    LaunchedEffect(track.id) {
        val loaded = RemoteCoverFetcher.load(context, track)
        if (loaded != null) {
            bmp = loaded
            RemoteCoverFetcher.inject(app.artwork, track.id, loaded)
        }
    }
    if (bmp != null) {
        Image(
            bitmap = bmp!!,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier.size(size).clip(RoundedCornerShape(corner))
        )
    } else {
        Box(modifier) { LegacyArtThumb(track = track, size = size, corner = corner) }
    }
}

@Composable
fun RemoteCoverBackdrop(track: Track?, modifier: Modifier = Modifier) {
    if (track == null) return
    val context = LocalContext.current
    var bmp by remember(track.id) { mutableStateOf<ImageBitmap?>(RemoteCoverFetcher.peek(track.id)) }
    LaunchedEffect(track.id) {
        bmp = RemoteCoverFetcher.load(context, track)
    }
    Box(modifier.fillMaxSize()) {
        if (bmp != null) {
            Image(bitmap = bmp!!, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    listOf(
                        Color(0x331E3A8A),
                        Color(0x880B1E3F),
                        Color(0xDD020617)
                    )
                )
            )
        )
    }
}

private val DISCOVER_CATS = listOf("Trending hits", "Pop", "Hip-Hop", "R&B", "Electronic", "Lo-Fi", "Rock", "Indie", "Chill")

@Composable
fun DiscoverScreen(onClose: () -> Unit, onPlayed: () -> Unit = onClose) {
    val context = LocalContext.current
    val app = rememberApp()
    val prefs = remember { context.getSharedPreferences("online_favs", Context.MODE_PRIVATE) }
    var favs by remember { mutableStateOf(prefs.getStringSet("ids", emptySet()) ?: emptySet()) }
    var cat by remember { mutableStateOf(DISCOVER_CATS[0]) }
    var query by remember { mutableStateOf("") }
    var songs by remember { mutableStateOf<List<RemoteCoverFetcher.OnlineSong>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }

    LaunchedEffect(cat, query) {
        loading = true
        songs = RemoteCoverFetcher.fetchOnlineSongs(if (query.isBlank()) cat else query)
        loading = false
    }

    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(listOf(Color(0xFF0B1E3F), Color(0xFF040914), Color(0xFF02040A)))
        )
    ) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(40.dp).clip(RoundedCornerShape(20.dp))
                        .background(Color(0x44A8CDFF)).clickable { onClose() },
                    contentAlignment = Alignment.Center
                ) { Text("‹", color = Color.White, fontSize = 26.sp) }
                Spacer(Modifier.width(10.dp))
                Text("Discover", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))

            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
                    .background(Color(0x55A8CDFF)).padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                if (query.isEmpty()) Text("Search endless music…", color = Color.White.copy(alpha = 0.55f), fontSize = 14.sp)
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                    cursorBrush = SolidColor(LuminaColors.Accent),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(Modifier.height(10.dp))

            LazyRow(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                items(DISCOVER_CATS) { c ->
                    val sel = c == cat && query.isBlank()
                    Box(
                        Modifier.clip(RoundedCornerShape(18.dp))
                            .background(if (sel) Color(0xFF4DA6FF) else Color(0x333B82F6))
                            .clickable { query = ""; cat = c }
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Text(c, color = Color.White, fontSize = 13.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))

            if (loading) {
                Text("Loading blue glass shelves…", color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp)
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(songs.withIndex().toList()) { pair ->
                        val idx = pair.index
                        val s = pair.value
                        val fav = favs.contains(s.track.id)
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 6.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color(0x223B82F6))
                                .clickable {
                                    playOnApp(app, songs.map { it.track }, idx, "Discover · $cat")
                                    onPlayed()
                                }
                                .padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RemoteArtThumb(url = s.coverUrl, size = 54.dp, corner = 12.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(s.track.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(s.track.artist, color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Box(
                                Modifier.size(40.dp).clickable {
                                    val next = if (fav) favs - s.track.id else favs + s.track.id
                                    favs = next
                                    prefs.edit().putStringSet("ids", next).apply()
                                },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(if (fav) "♥" else "♡", color = if (fav) LuminaColors.Heart else Color.White.copy(alpha = 0.75f), fontSize = 24.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun playOnApp(app: Any, list: List<Track>, index: Int, source: String) {
    val controller = try {
        app.javaClass.getMethod("getPlayer").invoke(app)
    } catch (_: Throwable) {
        try {
            val f = app.javaClass.getDeclaredField("player")
            f.isAccessible = true
            f.get(app)
        } catch (_: Throwable) { null }
    } ?: return

    val methods = controller.javaClass.methods

    methods.firstOrNull {
        it.parameterTypes.size == 3 &&
            List::class.java.isAssignableFrom(it.parameterTypes[0]) &&
            (it.parameterTypes[1] == Int::class.javaPrimitiveType || it.parameterTypes[1] == Integer::class.java) &&
            it.parameterTypes[2] == String::class.java
    }?.let {
        try { it.invoke(controller, list, index, source); return } catch (_: Throwable) {}
    }

    methods.firstOrNull {
        it.parameterTypes.size == 2 &&
            List::class.java.isAssignableFrom(it.parameterTypes[0]) &&
            (it.parameterTypes[1] == Int::class.javaPrimitiveType || it.parameterTypes[1] == Integer::class.java)
    }?.let {
        try { it.invoke(controller, list, index); return } catch (_: Throwable) {}
    }

    val track = list.getOrNull(index) ?: return
    methods.firstOrNull {
        it.parameterTypes.size == 1 && it.parameterTypes[0].isAssignableFrom(Track::class.java)
    }?.let {
        try { it.invoke(controller, track) } catch (_: Throwable) {}
    }
}
