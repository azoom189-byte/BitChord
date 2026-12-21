package com.music.bitchord.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.R
import com.music.bitchord.data.DownloadSource
import com.music.bitchord.data.DownloadSourceClassifier
import com.music.bitchord.data.LocalMediaRepository
import com.music.bitchord.data.soundcloud.SOUNDCLOUD_TRACK_PREFIX
import com.music.bitchord.data.stats.ListeningStats
import com.music.bitchord.data.stats.ReplayPeriod
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.music.bitchord.download.Downloads
import com.music.bitchord.ui.haptics.Haptic
import com.music.bitchord.ui.haptics.rememberHaptics

private data class SourceTileSpec(
    val source: DownloadSource,
    val titleRes: Int,
    val icon: ImageVector,
    val accentTop: Color,
    val accentBottom: Color,
)

private val SOURCE_TILES = listOf(
    SourceTileSpec(
        source = DownloadSource.YOUTUBE,
        titleRes = R.string.source_youtube_music,
        icon = Icons.Rounded.PlayCircle,
        accentTop = Color(0xFFE53935),
        accentBottom = Color(0xFF8E1B1B),
    ),
    SourceTileSpec(
        source = DownloadSource.SOUNDCLOUD,
        titleRes = R.string.soundcloud,
        icon = Icons.Rounded.Cloud,
        accentTop = Color(0xFFFF6D00),
        accentBottom = Color(0xFFB33E00),
    ),
    SourceTileSpec(
        source = DownloadSource.SPOTIFY,
        titleRes = R.string.spotify,
        icon = Icons.Rounded.GraphicEq,
        accentTop = Color(0xFF1DB954),
        accentBottom = Color(0xFF0E6E30),
    ),
    SourceTileSpec(
        source = DownloadSource.LOCAL,
        titleRes = R.string.local_music,
        icon = Icons.Rounded.Folder,
        accentTop = Color(0xFF3B82F6),
        accentBottom = Color(0xFF1D4ED8),
    ),
    SourceTileSpec(
        source = DownloadSource.OTHER,
        titleRes = R.string.source_other_addons,
        icon = Icons.Rounded.Extension,
        accentTop = Color(0xFF8B5CF6),
        accentBottom = Color(0xFF5B21B6),
    ),
)

/**
 * Bottom-bar Sources Hub: presents each music source as a square Apple-Music-style
 * tile with BitChord's spring press motion and haptics. Tapping a tile opens the
 * native DetailScreen filtered to the tracks downloaded from that specific source.
 */
@Composable
fun SourcesHubScreen(
    listState: LazyListState,
    onOpenSourceDownloads: (source: DownloadSource, title: String) -> Unit,
    onOpenSoundCloudOnline: () -> Unit,
    onOpenSpotifyOnline: () -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val savedDownloads by Downloads.saved.collectAsStateWithLifecycle()
    var totalMinutes by remember { mutableStateOf(0L) }
    var scPlays by remember { mutableStateOf(0) }
    var ytPlays by remember { mutableStateOf(0) }
    var totalPlays by remember { mutableStateOf(0) }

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
    var counts by remember { mutableStateOf<Map<DownloadSource, Int>>(emptyMap()) }

    LaunchedEffect(savedDownloads) {
        val downloadedSongs = runCatching { Downloads.getDownloadedSongs(context) }.getOrDefault(emptyList())
        val localCount = if (LocalMediaRepository.hasStoragePermission(context)) {
            runCatching { LocalMediaRepository.getLocalMusic(context).size }.getOrDefault(0)
        } else {
            0
        }
        counts = DownloadSourceClassifier.countsBySource(downloadedSongs, localCount)
    }

    val rows = remember { SOURCE_TILES.chunked(2) }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 4.dp)) {
                Text(
                    text = stringResource(R.string.sources_hub_title),
                    style = MaterialTheme.typography.displayLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.sources_hub_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (totalPlays > 0) {
            item {
                val hours = totalMinutes / 60L
                val mins = totalMinutes % 60L
                val timeLabel = if (hours > 0) "${hours}h ${mins}m" else "${mins}m"
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                        .border(
                            width = 0.8.dp,
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                            shape = RoundedCornerShape(18.dp),
                        )
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "إحصائيات استماعك · $timeLabel",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "إجمالي التشغيل: $totalPlays · SoundCloud: $scPlays · YouTube Music: $ytPlays",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        items(rows.size) { rowIndex ->
            val pair = rows[rowIndex]
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                for (tile in pair) {
                    val title = stringResource(tile.titleRes)
                    val count = counts[tile.source] ?: 0
                    SourceSquareTile(
                        title = title,
                        countLabel = if (count == 1) {
                            stringResource(R.string.source_track_singular)
                        } else {
                            stringResource(R.string.source_track_plural, count)
                        },
                        icon = tile.icon,
                        accentTop = tile.accentTop,
                        accentBottom = tile.accentBottom,
                        onClick = {
                            haptics.play(Haptic.Select)
                            onOpenSourceDownloads(tile.source, title)
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
                // Center the lone last tile nicely when count is odd
                if (pair.size == 1) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.sources_online_section),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    QuickOnlineChip(
                        label = stringResource(R.string.soundcloud),
                        icon = Icons.Rounded.Cloud,
                        tint = Color(0xFFFF6D00),
                        onClick = {
                            haptics.play(Haptic.Select)
                            onOpenSoundCloudOnline()
                        },
                        modifier = Modifier.weight(1f),
                    )
                    QuickOnlineChip(
                        label = stringResource(R.string.spotify),
                        icon = Icons.Rounded.GraphicEq,
                        tint = Color(0xFF1DB954),
                        onClick = {
                            haptics.play(Haptic.Select)
                            onOpenSpotifyOnline()
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun SourceSquareTile(
    title: String,
    countLabel: String,
    icon: ImageVector,
    accentTop: Color,
    accentBottom: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 500f),
        label = "sourceTileScale",
    )
    val shape = RoundedCornerShape(22.dp)

    Box(
        modifier = modifier
            .aspectRatio(1f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(Brush.linearGradient(listOf(accentTop, accentBottom)))
            .border(1.dp, Color.White.copy(alpha = 0.16f), shape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .padding(16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.2f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(30.dp),
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = countLabel,
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.85f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun QuickOnlineChip(
    label: String,
    icon: ImageVector,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
