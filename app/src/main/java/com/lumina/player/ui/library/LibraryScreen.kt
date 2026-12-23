package com.lumina.player.ui.library

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lumina.player.data.MusicLibrary
import com.lumina.player.data.Playlist
import com.lumina.player.data.Track
import com.lumina.player.data.TrackColors
import com.lumina.player.playback.PlayerUiState
import com.lumina.player.ui.ActionRow
import com.lumina.player.ui.ArtThumb
import com.lumina.player.ui.GlassButton
import com.lumina.player.ui.GlassSheet
import com.lumina.player.ui.GlassStyle
import com.lumina.player.ui.LIcon
import com.lumina.player.ui.LIcons
import com.lumina.player.ui.LuminaColors
import com.lumina.player.ui.NameDialog
import com.lumina.player.ui.glass
import com.lumina.player.ui.player.LyricsEditorDialog
import com.lumina.player.ui.player.PlaylistSheet
import com.lumina.player.ui.rememberApp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class LibTab(val label: String) {
    Songs("Songs"),
    Albums("Albums"),
    Artists("Artists"),
    Playlists("Playlists"),
    Favorites("Favorites"),
    Recent("Recent"),
}

private data class Detail(val kind: String, val key: String, val title: String, val subtitle: String)

private data class AlbumInfo(val key: String, val name: String, val artist: String, val tracks: List<Track>)

private val LibColors: () -> TrackColors = { TrackColors.Default }

@Composable
fun LibraryScreen(
    ui: PlayerUiState,
    onOpenPlayer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val app = rememberApp()
    val player = app.player
    val scope = rememberCoroutineScope()

    val tracks by app.library.tracks.collectAsState()
    val loading by app.library.loading.collectAsState()
    val favorites by app.prefs.favorites.collectAsState()
    val recents by app.prefs.recents.collectAsState()
    val playlists by app.prefs.playlists.collectAsState()

    var tabIndex by rememberSaveable { mutableStateOf(0) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var detail by remember { mutableStateOf<Detail?>(null) }
    var hasPermission by remember { mutableStateOf(app.library.hasAudioPermission()) }
    var message by remember { mutableStateOf<String?>(null) }

    var menuTrack by remember { mutableStateOf<Track?>(null) }
    var menuVisible by remember { mutableStateOf(false) }
    var playlistTrack by remember { mutableStateOf<Track?>(null) }
    var playlistVisible by remember { mutableStateOf(false) }
    var lyricsTrack by remember { mutableStateOf<Track?>(null) }
    var newPlaylist by remember { mutableStateOf(false) }
    var renamePlaylist by remember { mutableStateOf<Playlist?>(null) }
    var playlistMenu by remember { mutableStateOf(false) }

    // ------------------------------------------------------------------ permission + picking files
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        hasPermission = app.library.hasAudioPermission()
        scope.launch { app.library.refresh() }
    }
    fun askPermission() {
        val wanted = ArrayList<String>()
        wanted.add(MusicLibrary.audioPermission())
        if (Build.VERSION.SDK_INT >= 33) wanted.add(Manifest.permission.POST_NOTIFICATIONS)
        permissionLauncher.launch(wanted.toTypedArray())
    }

    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                val n = app.library.importUris(uris)
                message = if (n > 0) "Added $n song${if (n == 1) "" else "s"}" else "Could not read those files"
            }
        }
    }

    // ask once, the first time the library is empty
    var asked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!asked && !app.library.hasAudioPermission()) {
            asked = true
            askPermission()
        }
    }
    LaunchedEffect(message) {
        if (message != null) {
            delay(2400)
            message = null
        }
    }

    // ------------------------------------------------------------------ derived lists
    val byId = remember(tracks) { tracks.associateBy { it.id } }
    val filtered = remember(tracks, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) tracks
        else tracks.filter {
            it.title.lowercase().contains(q) || it.artist.lowercase().contains(q) || it.album.lowercase().contains(q)
        }
    }
    val albums = remember(tracks) {
        tracks.groupBy { it.albumKey }
            .map { (key, list) -> AlbumInfo(key, list.first().album, list.first().artist, list) }
            .sortedBy { it.name.lowercase() }
    }
    val artists = remember(tracks) {
        tracks.groupBy { it.artist }.toList().sortedBy { it.first.lowercase() }
    }
    val favTracks = remember(favorites, byId) {
        favorites.mapNotNull { byId[it] }.sortedBy { it.title.lowercase() }
    }
    val recentTracks = remember(recents, byId) { recents.mapNotNull { byId[it] } }

    val d = detail
    val detailKind = d?.kind
    val detailKey = d?.key ?: ""
    val detailTracks: List<Track> = remember(detailKind, detailKey, tracks, playlists) {
        when (detailKind) {
            "album" -> tracks.filter { it.albumKey == detailKey }
            "artist" -> tracks.filter { it.artist == detailKey }
            "playlist" -> {
                val ids = playlists.firstOrNull { it.id == detailKey }?.trackIds ?: emptyList()
                ids.mapNotNull { byId[it] }
            }
            else -> emptyList()
        }
    }

    BackHandler(enabled = d != null) { detail = null }
    BackHandler(enabled = d == null && searching) {
        searching = false
        query = ""
    }

    fun play(list: List<Track>, index: Int, source: String) {
        player.playTracks(list, index, source)
        onOpenPlayer()
    }

    fun shuffle(list: List<Track>, source: String) {
        player.shufflePlay(list, source)
        onOpenPlayer()
    }

    // ------------------------------------------------------------------ screen
    Box(
        modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(LuminaColors.BgSoft, LuminaColors.Bg)))
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            if (d == null) {
                // ---------------------------------------------------------- header
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 22.dp, end = 16.dp, top = 14.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Lumina", color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold)
                        Text(
                            if (loading) "Scanning your music…" else "${tracks.size} songs",
                            color = Color.White.copy(alpha = 0.55f),
                            fontSize = 14.sp,
                        )
                    }
                    GlassButton(
                        onClick = {
                            searching = !searching
                            if (!searching) query = ""
                        },
                        size = 42.dp,
                        colors = LibColors,
                        active = searching,
                    ) { LIcon(LIcons.Search, iconSize = 20.dp) }
                    Spacer(Modifier.width(8.dp))
                    GlassButton(
                        onClick = { pickFiles.launch(arrayOf("audio/*")) },
                        size = 42.dp,
                        colors = LibColors,
                    ) { LIcon(LIcons.Add, iconSize = 20.dp) }
                    Spacer(Modifier.width(8.dp))
                    GlassButton(
                        onClick = { scope.launch { app.library.refresh() } },
                        size = 42.dp,
                        colors = LibColors,
                    ) { LIcon(LIcons.Refresh, iconSize = 19.dp) }
                }

                if (searching) {
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = TextStyle(color = Color.White, fontSize = 17.sp),
                        cursorBrush = SolidColor(Color.White),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 6.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White.copy(alpha = 0.09f))
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        decorationBox = { inner ->
                            Box {
                                if (query.isEmpty()) {
                                    Text("Search songs, artists, albums", color = Color.White.copy(alpha = 0.4f), fontSize = 17.sp)
                                }
                                inner()
                            }
                        },
                    )
                }

                // ---------------------------------------------------------- tabs
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(LibTab.entries) { t ->
                        val selected = t.ordinal == tabIndex
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (selected) Color.White.copy(alpha = 0.92f) else Color.White.copy(alpha = 0.10f))
                                .clickable { tabIndex = t.ordinal }
                                .padding(horizontal = 16.dp, vertical = 9.dp)
                        ) {
                            Text(
                                t.label,
                                color = if (selected) Color(0xFF10112B) else Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            } else {
                // ---------------------------------------------------------- detail header
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GlassButton(onClick = { detail = null }, size = 44.dp, colors = LibColors) {
                        LIcon(LIcons.ArrowBack, iconSize = 22.dp)
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            d.title,
                            color = Color.White,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "${detailTracks.size} songs" + if (d.subtitle.isNotEmpty()) " · ${d.subtitle}" else "",
                            color = Color.White.copy(alpha = 0.55f),
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (d.kind == "playlist") {
                        GlassButton(onClick = { playlistMenu = true }, size = 42.dp, colors = LibColors) {
                            LIcon(LIcons.MoreVert, iconSize = 20.dp)
                        }
                    }
                }
            }

            // -------------------------------------------------------------- body
            Box(Modifier.weight(1f)) {
                when {
                    d != null -> {
                        TrackList(
                            list = detailTracks,
                            ui = ui,
                            source = d.title,
                            emptyText = "Nothing here yet.\nUse the ⋮ menu on a song to add it to a playlist.",
                            onPlay = ::play,
                            onShuffle = ::shuffle,
                            onMore = { menuTrack = it; menuVisible = true },
                        )
                    }
                    tracks.isEmpty() -> {
                        EmptyLibrary(
                            hasPermission = hasPermission,
                            loading = loading,
                            onAllow = { askPermission() },
                            onPick = { pickFiles.launch(arrayOf("audio/*")) },
                            onScan = { scope.launch { app.library.refresh() } },
                        )
                    }
                    else -> when (LibTab.entries[tabIndex]) {
                        LibTab.Songs -> TrackList(
                            list = filtered,
                            ui = ui,
                            source = if (query.isBlank()) "All songs" else "Search",
                            emptyText = "No songs match \"$query\".",
                            onPlay = ::play,
                            onShuffle = ::shuffle,
                            onMore = { menuTrack = it; menuVisible = true },
                        )
                        LibTab.Albums -> CollectionList(
                            rows = albums.map { Triple(it.name, it.artist + " · ${it.tracks.size} songs", it.tracks.first()) },
                            onClick = { i ->
                                val a = albums[i]
                                detail = Detail("album", a.key, a.name, a.artist)
                            },
                        )
                        LibTab.Artists -> CollectionList(
                            rows = artists.map { (name, list) -> Triple(name, "${list.size} songs", list.first()) },
                            onClick = { i ->
                                val a = artists[i]
                                detail = Detail("artist", a.first, a.first, "")
                            },
                        )
                        LibTab.Playlists -> PlaylistList(
                            playlists = playlists,
                            byId = byId,
                            onNew = { newPlaylist = true },
                            onOpen = { p -> detail = Detail("playlist", p.id, p.name, "Playlist") },
                        )
                        LibTab.Favorites -> TrackList(
                            list = favTracks,
                            ui = ui,
                            source = "Liked songs",
                            emptyText = "Tap the heart on a song to keep it here.",
                            onPlay = ::play,
                            onShuffle = ::shuffle,
                            onMore = { menuTrack = it; menuVisible = true },
                        )
                        LibTab.Recent -> TrackList(
                            list = recentTracks,
                            ui = ui,
                            source = "Recently played",
                            emptyText = "Songs you play will show up here.",
                            onPlay = ::play,
                            onShuffle = ::shuffle,
                            onMore = { menuTrack = it; menuVisible = true },
                        )
                    }
                }
            }
        }

        // -------------------------------------------------------------- toast
        val m = message
        if (m != null) {
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 70.dp)
                    .glass(RoundedCornerShape(50), LibColors, GlassStyle.Hero)
                    .padding(horizontal = 20.dp, vertical = 12.dp)
            ) {
                Text(m, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        // -------------------------------------------------------------- song menu
        val mt = menuTrack
        GlassSheet(visible = menuVisible, onDismiss = { menuVisible = false }, colors = LibColors) {
            if (mt != null) {
                val fav = favorites.contains(mt.id)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ArtThumb(track = mt, size = 54.dp, corner = 12.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            mt.title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            mt.artist, color = Color.White.copy(alpha = 0.6f), fontSize = 14.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                ActionRow("Play next", { player.playNext(mt); menuVisible = false; message = "Playing next" }, LIcons.Next)
                ActionRow("Add to queue", { player.addToQueue(mt); menuVisible = false; message = "Added to queue" }, LIcons.Queue)
                ActionRow(
                    if (fav) "Remove from favorites" else "Add to favorites",
                    { app.prefs.toggleFavorite(mt.id); menuVisible = false },
                    if (fav) LIcons.Heart else LIcons.HeartOutline,
                )
                ActionRow("Add to playlist", { playlistTrack = mt; playlistVisible = true; menuVisible = false }, LIcons.PlaylistAdd)
                ActionRow("Add or edit lyrics", { lyricsTrack = mt; menuVisible = false }, LIcons.MusicNote)
                if (d != null && d.kind == "playlist") {
                    ActionRow(
                        "Remove from this playlist",
                        { app.prefs.removeFromPlaylist(d.key, mt.id); menuVisible = false },
                        LIcons.Delete,
                    )
                }
                Spacer(Modifier.height(14.dp))
            }
        }

        PlaylistSheet(
            visible = playlistVisible,
            onDismiss = { playlistVisible = false },
            track = playlistTrack,
            colors = LibColors,
        )

        // -------------------------------------------------------------- playlist menu (rename / delete)
        GlassSheet(visible = playlistMenu, onDismiss = { playlistMenu = false }, colors = LibColors) {
            ActionRow(
                "Rename playlist",
                {
                    playlistMenu = false
                    renamePlaylist = playlists.firstOrNull { it.id == d?.key }
                },
                LIcons.PlaylistAdd,
            )
            ActionRow(
                "Delete playlist",
                {
                    playlistMenu = false
                    d?.let { app.prefs.deletePlaylist(it.key) }
                    detail = null
                },
                LIcons.Delete,
                tint = Color(0xFFFF8A8A),
            )
            Spacer(Modifier.height(14.dp))
        }
    }

    if (newPlaylist) {
        NameDialog(
            title = "New playlist",
            confirmLabel = "Create",
            onDismiss = { newPlaylist = false },
            onConfirm = { name ->
                app.prefs.createPlaylist(name)
                newPlaylist = false
            },
        )
    }
    renamePlaylist?.let { p ->
        NameDialog(
            title = "Rename playlist",
            initial = p.name,
            onDismiss = { renamePlaylist = null },
            onConfirm = { name ->
                app.prefs.renamePlaylist(p.id, name)
                detail = detail?.copy(title = name.trim().ifEmpty { p.name })
                renamePlaylist = null
            },
        )
    }
    lyricsTrack?.let { t ->
        LyricsEditorDialog(track = t, onDismiss = { lyricsTrack = null })
    }
}

// =================================================================================================
// Lists
// =================================================================================================
@Composable
private fun TrackList(
    list: List<Track>,
    ui: PlayerUiState,
    source: String,
    emptyText: String,
    onPlay: (List<Track>, Int, String) -> Unit,
    onShuffle: (List<Track>, String) -> Unit,
    onMore: (Track) -> Unit,
) {
    if (list.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                emptyText,
                color = Color.White.copy(alpha = 0.5f),
                fontSize = 16.sp,
                modifier = Modifier.padding(horizontal = 40.dp),
            )
        }
        return
    }
    LazyColumn(contentPadding = PaddingValues(bottom = 130.dp)) {
        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PillButton("Play", LIcons.Play, filled = true, onClick = { onPlay(list, 0, source) })
                PillButton("Shuffle", LIcons.Shuffle, filled = false, onClick = { onShuffle(list, source) })
            }
        }
        items(list, key = { it.id }) { track ->
            val isCurrent = ui.current?.id == track.id
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onPlay(list, list.indexOf(track).coerceAtLeast(0), source) }
                    .padding(start = 20.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ArtThumb(track = track, size = 54.dp, corner = 12.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        track.title,
                        color = if (isCurrent) LuminaColors.Accent else Color.White,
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
                        .size(46.dp)
                        .clip(CircleShape)
                        .clickable { onMore(track) },
                    contentAlignment = Alignment.Center,
                ) {
                    LIcon(LIcons.MoreVert, tint = Color.White.copy(alpha = 0.6f), iconSize = 20.dp)
                }
            }
        }
    }
}

@Composable
private fun PillButton(label: String, icon: String, filled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (filled) Color.White.copy(alpha = 0.92f) else Color.White.copy(alpha = 0.12f))
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LIcon(icon, tint = if (filled) Color(0xFF10112B) else Color.White, iconSize = 18.dp)
        Spacer(Modifier.width(8.dp))
        Text(
            label,
            color = if (filled) Color(0xFF10112B) else Color.White,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/** Albums and artists: (title, subtitle, a song used for the cover). */
@Composable
private fun CollectionList(rows: List<Triple<String, String, Track>>, onClick: (Int) -> Unit) {
    LazyColumn(contentPadding = PaddingValues(bottom = 130.dp)) {
        items(rows.size) { i ->
            val (title, subtitle, cover) = rows[i]
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onClick(i) }
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ArtThumb(track = cover, size = 58.dp, corner = 14.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        title,
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        subtitle,
                        color = Color.White.copy(alpha = 0.55f),
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                LIcon(LIcons.ChevronRight, tint = Color.White.copy(alpha = 0.4f), iconSize = 22.dp)
            }
        }
    }
}

@Composable
private fun PlaylistList(
    playlists: List<Playlist>,
    byId: Map<String, Track>,
    onNew: () -> Unit,
    onOpen: (Playlist) -> Unit,
) {
    LazyColumn(contentPadding = PaddingValues(bottom = 130.dp)) {
        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onNew)
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(58.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.White.copy(alpha = 0.10f)),
                    contentAlignment = Alignment.Center,
                ) { LIcon(LIcons.Add, iconSize = 26.dp) }
                Spacer(Modifier.width(14.dp))
                Text("New playlist", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        items(playlists, key = { it.id }) { p ->
            val cover = p.trackIds.firstNotNullOfOrNull { byId[it] }
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onOpen(p) }
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (cover != null) {
                    ArtThumb(track = cover, size = 58.dp, corner = 14.dp)
                } else {
                    Box(
                        Modifier
                            .size(58.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(alpha = 0.08f)),
                        contentAlignment = Alignment.Center,
                    ) { LIcon(LIcons.Queue, tint = Color.White.copy(alpha = 0.5f), iconSize = 24.dp) }
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        p.name,
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text("${p.trackIds.size} songs", color = Color.White.copy(alpha = 0.55f), fontSize = 13.sp)
                }
                LIcon(LIcons.ChevronRight, tint = Color.White.copy(alpha = 0.4f), iconSize = 22.dp)
            }
        }
    }
}

// =================================================================================================
// First-run / empty states
// =================================================================================================
@Composable
private fun EmptyLibrary(
    hasPermission: Boolean,
    loading: Boolean,
    onAllow: () -> Unit,
    onPick: () -> Unit,
    onScan: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier
                .size(96.dp)
                .glass(CircleShape, LibColors, GlassStyle.Hero),
            contentAlignment = Alignment.Center,
        ) { LIcon(LIcons.MusicNote, iconSize = 44.dp) }
        Spacer(Modifier.height(26.dp))
        Text(
            if (loading) "Looking for your music…"
            else if (hasPermission) "No music found yet"
            else "Let Lumina find your music",
            color = Color.White,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            if (hasPermission) "Songs stored on this phone appear here automatically. You can also pick files by hand."
            else "Allow access to audio files so Lumina can list the songs on this phone. Nothing ever leaves your device.",
            color = Color.White.copy(alpha = 0.6f),
            fontSize = 15.sp,
            lineHeight = 21.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Spacer(Modifier.height(28.dp))
        if (!hasPermission) {
            PillButton("Allow access to music", LIcons.MusicNote, filled = true, onClick = onAllow)
            Spacer(Modifier.height(12.dp))
        } else {
            PillButton("Scan again", LIcons.Refresh, filled = true, onClick = onScan)
            Spacer(Modifier.height(12.dp))
        }
        PillButton("Choose song files", LIcons.Add, filled = false, onClick = onPick)
    }
}
