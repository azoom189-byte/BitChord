package com.music.bitchord.ui.screens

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.music.bitchord.R
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.soundcloud.SoundCloudClient
import com.music.bitchord.data.soundcloud.SoundCloudPlaylist
import com.music.bitchord.data.soundcloud.SoundCloudUser
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

private enum class SoundCloudSearchTab(val label: String) {
    TRACKS("Tracks"),
    PLAYLISTS("Playlists"),
    ARTISTS("Artists"),
}

/**
 * SoundCloud hub screen: full live-debounced paginated search across Tracks,
 * Playlists, and Artists (works signed-in or signed-out) plus the signed-in
 * account's Liked Tracks and playlists.
 */
@Composable
fun SoundCloudLibraryScreen(
    onOpenPlaylist: (SoundCloudPlaylist) -> Unit,
    onPlayTrack: (Song, List<Song>) -> Unit,
    onOpenLogin: () -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val oauthToken by AppSettings.soundcloudOauthToken.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var playlists by remember { mutableStateOf<List<SoundCloudPlaylist>>(emptyList()) }
    var loadingLibrary by remember { mutableStateOf(false) }
    var libraryError by remember { mutableStateOf<String?>(null) }

    var searchQuery by remember { mutableStateOf("") }
    var activeTab by remember { mutableStateOf(SoundCloudSearchTab.TRACKS) }

    var trackResults by remember { mutableStateOf<List<Song>>(emptyList()) }
    var playlistResults by remember { mutableStateOf<List<SoundCloudPlaylist>>(emptyList()) }
    var artistResults by remember { mutableStateOf<List<SoundCloudUser>>(emptyList()) }
    var nextHref by remember { mutableStateOf<String?>(null) }

    var searching by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }

    suspend fun performSearch(query: String, tab: SoundCloudSearchTab, appendHref: String? = null) {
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
            SoundCloudSearchTab.TRACKS -> {
                runCatching { SoundCloudClient.searchTracksPage(q, limit = 50, nextHref = appendHref) }
                    .onSuccess { page ->
                        val mapped = page.tracks.map { it.toSong() }
                        trackResults = if (appendHref == null) mapped else (trackResults + mapped).distinctBy { it.videoId }
                        nextHref = page.nextHref
                    }
                    .onFailure { searchError = it.message }
            }
            SoundCloudSearchTab.PLAYLISTS -> {
                runCatching { SoundCloudClient.searchPlaylistsPage(q, limit = 30, nextHref = appendHref) }
                    .onSuccess { page ->
                        playlistResults = if (appendHref == null) page.playlists else (playlistResults + page.playlists).distinctBy { it.id }
                        nextHref = page.nextHref
                    }
                    .onFailure { searchError = it.message }
            }
            SoundCloudSearchTab.ARTISTS -> {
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

    // Live search with debounce as the user types or switches tabs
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

    val isSearchActive = searchQuery.isNotBlank()
    val listState = rememberLazyListState()

    // Infinite scroll: automatically fetch the next SoundCloud page as the user approaches the bottom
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
        modifier = modifier.fillMaxSize(),
        contentPadding = contentPadding,
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 12.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Cloud,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.size(36.dp),
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.soundcloud),
                    style = MaterialTheme.typography.displayLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }
        }

        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                singleLine = true,
                placeholder = { Text(stringResource(R.string.soundcloud_search_hint)) },
                leadingIcon = {
                    IconButton(onClick = { scope.launch { performSearch(searchQuery, activeTab) } }) {
                        Icon(Icons.Rounded.Search, contentDescription = null)
                    }
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = {
                            searchQuery = ""
                            trackResults = emptyList()
                            playlistResults = emptyList()
                            artistResults = emptyList()
                            nextHref = null
                            searchError = null
                        }) {
                            Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.close))
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    scope.launch { performSearch(searchQuery, activeTab) }
                }),
                shape = RoundedCornerShape(14.dp),
            )
        }

        if (isSearchActive) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (tab in SoundCloudSearchTab.entries) {
                        FilterChip(
                            selected = activeTab == tab,
                            onClick = { activeTab = tab },
                            label = { Text(tab.label) },
                        )
                    }
                }
            }

            if (searching) {
                item {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
            }

            searchError?.let { msg ->
                item {
                    Text(
                        text = msg,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    )
                }
            }

            when (activeTab) {
                SoundCloudSearchTab.TRACKS -> {
                    items(trackResults, key = { it.videoId }) { song ->
                        SoundCloudRow(
                            title = song.title,
                            subtitle = listOfNotNull(song.artist, song.durationText).joinToString(" • "),
                            imageUrl = song.thumbnailUrl,
                            circular = false,
                            onClick = { onPlayTrack(song, trackResults) },
                        )
                    }
                }
                SoundCloudSearchTab.PLAYLISTS -> {
                    items(playlistResults, key = { "pl:${it.id}" }) { pl ->
                        val sub = buildString {
                            pl.creator?.takeIf { it.isNotBlank() }?.let { append(it) }
                            if (pl.trackCount > 0) {
                                if (isNotEmpty()) append(" • ")
                                append("${pl.trackCount}")
                            }
                        }
                        SoundCloudRow(
                            title = pl.title,
                            subtitle = sub,
                            imageUrl = pl.artworkUrl,
                            circular = false,
                            onClick = { onOpenPlaylist(pl) },
                        )
                    }
                }
                SoundCloudSearchTab.ARTISTS -> {
                    items(artistResults, key = { "u:${it.id}" }) { user ->
                        val sub = if (user.trackCount > 0) "${user.trackCount} tracks" else ""
                        SoundCloudRow(
                            title = user.username,
                            subtitle = sub,
                            imageUrl = user.avatarUrl,
                            circular = true,
                            onClick = {
                                onOpenPlaylist(
                                    SoundCloudPlaylist(
                                        id = "user:${user.id}",
                                        title = user.username,
                                        creator = "SoundCloud",
                                        artworkUrl = user.avatarUrl,
                                        trackCount = user.trackCount,
                                    ),
                                )
                            },
                        )
                    }
                }
            }

            val currentNext = nextHref
            if (!searching && !currentNext.isNullOrBlank()) {
                item(key = "sc_next_$currentNext") {
                    LaunchedEffect(currentNext) {
                        if (!loadingMore) {
                            performSearch(searchQuery, activeTab, appendHref = currentNext)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (loadingMore) {
                            CircularProgressIndicator(modifier = Modifier.size(26.dp))
                        } else {
                            OutlinedButton(onClick = {
                                scope.launch { performSearch(searchQuery, activeTab, appendHref = currentNext) }
                            }) {
                                Text("Load more")
                            }
                        }
                    }
                }
            }
        } else {
            if (oauthToken.isBlank()) {
                item {
                    Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                        Text(
                            text = stringResource(R.string.soundcloud_connect_subtitle),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(14.dp))
                        Button(onClick = onOpenLogin) {
                            Text(stringResource(R.string.soundcloud_sign_in))
                        }
                    }
                }
            } else {
                if (loadingLibrary) {
                    item {
                        Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                }
                libraryError?.let { message ->
                    item {
                        Text(
                            text = message,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                        )
                    }
                }
                items(playlists, key = { it.id }) { item ->
                    val subtitle = buildString {
                        item.creator?.takeIf { it.isNotBlank() }?.let { append(it) }
                        if (item.trackCount > 0) {
                            if (isNotEmpty()) append(" • ")
                            append("${item.trackCount}")
                        }
                    }
                    SoundCloudRow(
                        title = item.title,
                        subtitle = subtitle,
                        imageUrl = item.artworkUrl,
                        circular = false,
                        onClick = { onOpenPlaylist(item) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SoundCloudRow(
    title: String,
    subtitle: String,
    imageUrl: String?,
    circular: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        AsyncImage(
            model = imageUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(56.dp)
                .clip(if (circular) CircleShape else RoundedCornerShape(10.dp)),
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
