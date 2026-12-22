package com.music.bitchord.ui.tv.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.session.MediaController
import coil3.compose.AsyncImage
import com.music.bitchord.auth.SoundCloudLoginScreen
import com.music.bitchord.data.model.BrowseType
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.soundcloud.SOUNDCLOUD_PAGE_PREFIX
import com.music.bitchord.data.soundcloud.SOUNDCLOUD_TRACK_PREFIX
import com.music.bitchord.data.soundcloud.SoundCloudClient
import com.music.bitchord.data.soundcloud.SoundCloudPlaylist
import com.music.bitchord.data.soundcloud.SoundCloudUser
import com.music.bitchord.data.stats.ListeningStats
import com.music.bitchord.data.stats.ReplayPeriod
import com.music.bitchord.download.Downloads
import com.music.bitchord.playback.playSongs
import com.music.bitchord.ui.tv.TvOpenDetail
import com.music.bitchord.ui.tv.components.TvChromePinned
import com.music.bitchord.ui.tv.components.TvListRow
import com.music.bitchord.ui.tv.theme.TvDimensions
import com.music.bitchord.ui.tv.theme.TvGlass
import com.music.bitchord.ui.tv.theme.TvType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class TvScTab(val label: String) {
    TRACKS("Tracks"),
    PLAYLISTS("Playlists"),
    ARTISTS("Artists"),
}

/**
 * Android TV (Mi TV) SoundCloud hub: D-pad navigable infinite search across
 * Tracks, Playlists, and Artists, plus signed-in Liked Tracks, Playlists,
 * direct SoundCloud downloads, and listening stats by source.
 */
@Composable
fun TvSoundCloudScreen(
    mediaController: MediaController?,
    onNavigateToDetail: TvOpenDetail,
    onNavigateToNowPlaying: () -> Unit,
    modifier: Modifier = Modifier,
) {
    TvChromePinned()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val oauthToken by AppSettings.soundcloudOauthToken.collectAsState()

    var playlists by remember { mutableStateOf<List<SoundCloudPlaylist>>(emptyList()) }
    var loadingLibrary by remember { mutableStateOf(false) }
    var libraryError by remember { mutableStateOf<String?>(null) }

    var searchQuery by remember { mutableStateOf("") }
    var activeTab by remember { mutableStateOf(TvScTab.TRACKS) }
    var trackResults by remember { mutableStateOf<List<Song>>(emptyList()) }
    var playlistResults by remember { mutableStateOf<List<SoundCloudPlaylist>>(emptyList()) }
    var artistResults by remember { mutableStateOf<List<SoundCloudUser>>(emptyList()) }
    var nextHref by remember { mutableStateOf<String?>(null) }
    var searching by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }

    var showWebLogin by remember { mutableStateOf(false) }
    var showTokenDialog by remember { mutableStateOf(false) }

    var totalMinutes by remember { mutableStateOf(0L) }
    var totalPlays by remember { mutableStateOf(0) }
    var scPlays by remember { mutableStateOf(0) }
    var ytPlays by remember { mutableStateOf(0) }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            val summary = runCatching { ListeningStats.summary(ReplayPeriod.ALL_TIME) }.getOrNull()
            if (summary != null) {
                totalMinutes = summary.totalMs / 60_000L
                totalPlays = summary.totalPlays
                scPlays = summary.songs.filter { it.song.videoId.startsWith(SOUNDCLOUD_TRACK_PREFIX) }.sumOf { it.plays }
                ytPlays = summary.songs.filterNot {
                    it.song.videoId.startsWith(SOUNDCLOUD_TRACK_PREFIX) || it.song.videoId.startsWith("local:")
                }.sumOf { it.plays }
            }
        }
    }

    suspend fun performSearch(query: String, tab: TvScTab, appendHref: String? = null) {
        val q = query.trim()
        if (q.isEmpty() && appendHref == null) {
            trackResults = emptyList()
            playlistResults = emptyList()
            artistResults = emptyList()
            nextHref = null
            searchError = null
            return
        }
        if (appendHref == null) {
            searching = true
            searchError = null
        } else {
            loadingMore = true
        }
        when (tab) {
            TvScTab.TRACKS -> {
                runCatching { SoundCloudClient.searchTracksPage(q, limit = 50, nextHref = appendHref) }
                    .onSuccess { page ->
                        val mapped = page.tracks.map { it.toSong() }
                        trackResults = if (appendHref == null) mapped else (trackResults + mapped).distinctBy { it.videoId }
                        nextHref = page.nextHref
                    }
                    .onFailure { searchError = it.message }
            }
            TvScTab.PLAYLISTS -> {
                runCatching { SoundCloudClient.searchPlaylistsPage(q, limit = 30, nextHref = appendHref) }
                    .onSuccess { page ->
                        playlistResults = if (appendHref == null) page.playlists else (playlistResults + page.playlists).distinctBy { it.id }
                        nextHref = page.nextHref
                    }
                    .onFailure { searchError = it.message }
            }
            TvScTab.ARTISTS -> {
                runCatching { SoundCloudClient.searchUsersPage(q, limit = 30, nextHref = appendHref) }
                    .onSuccess { page ->
                        artistResults = if (appendHref == null) page.users else (artistResults + page.users).distinctBy { it.id }
                        nextHref = page.nextHref
                    }
                    .onFailure { searchError = it.message }
            }
        }
        searching = false
        loadingMore = false
    }

    LaunchedEffect(searchQuery, activeTab) {
        if (searchQuery.isBlank()) {
            trackResults = emptyList()
            playlistResults = emptyList()
            artistResults = emptyList()
            nextHref = null
            searchError = null
            return@LaunchedEffect
        }
        delay(450)
        performSearch(searchQuery, activeTab, appendHref = null)
    }

    LaunchedEffect(oauthToken) {
        if (oauthToken.isBlank()) {
            playlists = emptyList()
            libraryError = null
            return@LaunchedEffect
        }
        loadingLibrary = true
        libraryError = null
        runCatching { SoundCloudClient.playlists() }
            .onSuccess { playlists = it }
            .onFailure { libraryError = it.message }
        loadingLibrary = false
    }

    if (showWebLogin) {
        SoundCloudLoginScreen(
            onBack = { showWebLogin = false },
            onSignedIn = { token ->
                AppSettings.setSoundcloudOauthToken(token)
                showWebLogin = false
                Toast.makeText(context, "تم تسجيل الدخول في SoundCloud", Toast.LENGTH_SHORT).show()
            },
        )
        return
    }

    val isSearchActive = searchQuery.isNotBlank()
    val listState = rememberLazyListState()

    // Automatic infinite scrolling as the user navigates down with the TV remote
    LaunchedEffect(listState, isSearchActive, activeTab, searchQuery) {
        if (!isSearchActive) return@LaunchedEffect
        snapshotFlow {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            val total = info.totalItemsCount
            total > 0 && lastVisible >= total - 6
        }
            .distinctUntilChanged()
            .filter { it }
            .collect {
                val next = nextHref
                if (!searching && !loadingMore && !next.isNullOrBlank()) {
                    performSearch(searchQuery, activeTab, appendHref = next)
                }
            }
    }

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .padding(top = TvDimensions.ContentTop),
        contentPadding = PaddingValues(horizontal = 42.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Cloud,
                        contentDescription = null,
                        tint = Color(0xFFFF6D00),
                        modifier = Modifier.size(32.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = "SoundCloud",
                        style = TvType.LargeTitle,
                        color = TvGlass.TextPrimary,
                    )
                }

                if (totalPlays > 0) {
                    val hours = totalMinutes / 60L
                    val mins = totalMinutes % 60L
                    val timeLabel = if (hours > 0) "${hours}h ${mins}m" else "${mins}m"
                    Text(
                        text = "استماعك: $timeLabel · SoundCloud: $scPlays · YouTube: $ytPlays",
                        style = TvType.Caption,
                        color = TvGlass.TextSecondary,
                    )
                }
            }
        }

        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text("ابحث في كامل SoundCloud (مقاطع، قوائم، فنانين)...") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    scope.launch { performSearch(searchQuery, activeTab) }
                }),
                shape = RoundedCornerShape(14.dp),
            )
        }

        if (isSearchActive) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (tab in TvScTab.entries) {
                        TvScPillButton(
                            label = tab.label,
                            selected = activeTab == tab,
                            onClick = { activeTab = tab },
                        )
                    }
                    TvScPillButton(
                        label = "مسح البحث",
                        selected = false,
                        onClick = { searchQuery = "" },
                    )
                }
            }

            if (searching) {
                item {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
            }

            searchError?.let { err ->
                item {
                    Text(text = err, style = TvType.Body, color = TvGlass.Destructive)
                }
            }

            when (activeTab) {
                TvScTab.TRACKS -> {
                    items(trackResults, key = { it.videoId }) { song ->
                        TvScMediaRow(
                            title = song.title,
                            subtitle = listOfNotNull(song.artist, song.durationText).joinToString(" • "),
                            imageUrl = song.thumbnailUrl,
                            circular = false,
                            onClick = {
                                val index = trackResults.indexOfFirst { it.videoId == song.videoId }.coerceAtLeast(0)
                                scope.launch { mediaController?.playSongs(trackResults, index) }
                                onNavigateToNowPlaying()
                            },
                            onDownload = {
                                Downloads.enqueue(context, song)
                                Toast.makeText(context, "بدأ تنزيل: ${song.title}", Toast.LENGTH_SHORT).show()
                            },
                        )
                    }
                }
                TvScTab.PLAYLISTS -> {
                    items(playlistResults, key = { "pl:${it.id}" }) { pl ->
                        val sub = listOfNotNull(
                            pl.creator?.takeIf { it.isNotBlank() },
                            pl.trackCount.takeIf { it > 0 }?.toString(),
                        ).joinToString(" • ")
                        TvScMediaRow(
                            title = pl.title,
                            subtitle = sub,
                            imageUrl = pl.artworkUrl,
                            circular = false,
                            onClick = {
                                onNavigateToDetail(
                                    SOUNDCLOUD_PAGE_PREFIX + pl.id,
                                    pl.title,
                                    pl.creator ?: "SoundCloud",
                                    pl.artworkUrl,
                                    BrowseType.PLAYLIST,
                                )
                            },
                        )
                    }
                }
                TvScTab.ARTISTS -> {
                    items(artistResults, key = { "u:${it.id}" }) { user ->
                        TvScMediaRow(
                            title = user.username,
                            subtitle = if (user.trackCount > 0) "${user.trackCount} tracks" else "SoundCloud Artist",
                            imageUrl = user.avatarUrl,
                            circular = true,
                            onClick = {
                                onNavigateToDetail(
                                    "${SOUNDCLOUD_PAGE_PREFIX}user:${user.id}",
                                    user.username,
                                    "SoundCloud",
                                    user.avatarUrl,
                                    BrowseType.PLAYLIST,
                                )
                            },
                        )
                    }
                }
            }

            val currentNext = nextHref
            if (!searching && !currentNext.isNullOrBlank()) {
                item(key = "tv_sc_next_$currentNext") {
                    LaunchedEffect(currentNext) {
                        if (!loadingMore) {
                            performSearch(searchQuery, activeTab, appendHref = currentNext)
                        }
                    }
                    Box(Modifier.fillMaxWidth().padding(14.dp), contentAlignment = Alignment.Center) {
                        if (loadingMore) {
                            CircularProgressIndicator(modifier = Modifier.size(26.dp))
                        }
                    }
                }
            }
        } else {
            if (oauthToken.isBlank()) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TvScPillButton(
                            label = "تسجيل الدخول في SoundCloud",
                            selected = true,
                            onClick = { showWebLogin = true },
                        )
                        TvScPillButton(
                            label = "إدخال Token يدوياً",
                            selected = false,
                            onClick = { showTokenDialog = true },
                        )
                    }
                }
                item {
                    Text(
                        text = "يمكنك البحث والتشغيل مباشرة بدون تسجيل دخول، أو تسجيل الدخول لعرض لايكاتك وقوائمك.",
                        style = TvType.Body,
                        color = TvGlass.TextSecondary,
                    )
                }
            } else {
                if (loadingLibrary) {
                    item {
                        Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                }
                libraryError?.let { err ->
                    item {
                        Text(text = err, style = TvType.Body, color = TvGlass.Destructive)
                    }
                }
                items(playlists, key = { it.id }) { pl ->
                    val sub = listOfNotNull(
                        pl.creator?.takeIf { it.isNotBlank() },
                        pl.trackCount.takeIf { it > 0 }?.toString(),
                    ).joinToString(" • ")
                    TvScMediaRow(
                        title = pl.title,
                        subtitle = sub,
                        imageUrl = pl.artworkUrl,
                        circular = false,
                        onClick = {
                            onNavigateToDetail(
                                SOUNDCLOUD_PAGE_PREFIX + pl.id,
                                pl.title,
                                pl.creator ?: "SoundCloud",
                                pl.artworkUrl,
                                BrowseType.PLAYLIST,
                            )
                        },
                    )
                }
            }
        }
    }

    if (showTokenDialog) {
        var tokenInput by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showTokenDialog = false },
            title = { Text("SoundCloud OAuth Token") },
            text = {
                OutlinedTextField(
                    value = tokenInput,
                    onValueChange = { tokenInput = it },
                    singleLine = true,
                    placeholder = { Text("الصق oauth_token هنا") },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val cleaned = tokenInput.trim()
                    if (cleaned.isNotEmpty()) {
                        AppSettings.setSoundcloudOauthToken(cleaned)
                        Toast.makeText(context, "تم ربط حساب SoundCloud", Toast.LENGTH_SHORT).show()
                    }
                    showTokenDialog = false
                }) { Text("حفظ") }
            },
            dismissButton = {
                TextButton(onClick = { showTokenDialog = false }) { Text("إلغاء") }
            },
        )
    }
}

@Composable
private fun TvScPillButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val bg = when {
        focused -> TvGlass.Platter
        selected -> TvGlass.FillSelected
        else -> TvGlass.Fill
    }
    val fg = if (focused) TvGlass.OnPlatter else TvGlass.TextPrimary
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(bg)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 9.dp),
    ) {
        Text(text = label, style = TvType.Tab, color = fg)
    }
}

@Composable
private fun TvScMediaRow(
    title: String,
    subtitle: String,
    imageUrl: String?,
    circular: Boolean,
    onClick: () -> Unit,
    onDownload: (() -> Unit)? = null,
) {
    val rowInteraction = remember { MutableInteractionSource() }
    val rowFocused by rowInteraction.collectIsFocusedAsState()
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(14.dp))
                .background(if (rowFocused) TvGlass.Platter else TvGlass.Fill)
                .border(
                    width = if (rowFocused) 1.5.dp else 0.5.dp,
                    color = if (rowFocused) Color.White else TvGlass.Hairline,
                    shape = RoundedCornerShape(14.dp),
                )
                .clickable(interactionSource = rowInteraction, indication = null, onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            AsyncImage(
                model = imageUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(48.dp)
                    .clip(if (circular) CircleShape else RoundedCornerShape(10.dp))
                    .background(TvGlass.Placeholder),
            )
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = TvType.Headline,
                    color = if (rowFocused) TvGlass.OnPlatter else TvGlass.TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = TvType.Caption,
                        color = if (rowFocused) TvGlass.OnPlatterSecondary else TvGlass.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (onDownload != null) {
            val dlInteraction = remember { MutableInteractionSource() }
            val dlFocused by dlInteraction.collectIsFocusedAsState()
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(if (dlFocused) TvGlass.Platter else TvGlass.Fill)
                    .clickable(interactionSource = dlInteraction, indication = null, onClick = onDownload),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Download,
                    contentDescription = "Download",
                    tint = if (dlFocused) TvGlass.OnPlatter else TvGlass.TextPrimary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

