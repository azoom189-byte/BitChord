package com.music.bitchord.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Favorite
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
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.data.model.ArtistDisplayFormatter
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.settings.PlayerQuoteMode
import com.music.bitchord.data.soundcloud.SOUNDCLOUD_TRACK_PREFIX
import com.music.bitchord.data.stats.ListeningStats
import com.music.bitchord.data.stats.ReplayPeriod
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * Event emitted when the user interacts with the active song (e.g., liking it),
 * driving the mature Liquid Glass aura pulse and contextual feedback pill.
 */
data class PlayerReactionEvent(
    val id: Long,
    val song: Song,
    val liked: Boolean,
    val sourceLabel: String,
)

/**
 * Shuffled no-repeat quote deck built from the user's custom poetry/phrases text.
 * Never repeats a line until every line in the deck has been shown once.
 */
internal object PlayerQuoteDeck {
    private var lastSourceHash: Int = 0
    private var remaining: ArrayDeque<String> = ArrayDeque()

    @Synchronized
    fun nextQuote(rawText: String): String? {
        val phrases = parseQuotes(rawText)
        if (phrases.isEmpty()) return null
        val hash = rawText.hashCode()
        if (hash != lastSourceHash || remaining.isEmpty()) {
            lastSourceHash = hash
            remaining = ArrayDeque(phrases.shuffled())
        }
        return remaining.removeFirstOrNull()
    }

    fun parseQuotes(rawText: String): List<String> {
        if (rawText.isBlank()) return emptyList()
        val result = mutableListOf<String>()
        val lines = rawText.lines().map { it.trim() }.filter { it.isNotEmpty() }
        for (line in lines) {
            if (line.length <= 140) {
                result += line
            } else {
                // Split long prose paragraphs cleanly into individual sentences
                val parts = line.split(Regex("(?<=[.!؟?؛،])\\s+"))
                    .map { it.trim() }
                    .filter { it.length >= 4 }
                if (parts.isEmpty()) result += line else result += parts
            }
        }
        return result
    }
}

/**
 * Sleek, non-childish Liquid Glass atmosphere overlay for [NowPlayingScreen]:
 * - Emits a subtle song-tinted ambient aura pulse on like/interaction.
 * - Shows a translucent glass pill carrying either the user's rotating poetry/quote
 *   or a quiet song/artist stat insight (play count + synced source badge).
 */
@Composable
fun PlayerAtmosphereOverlay(
    song: Song,
    isPlaying: Boolean,
    reactionEvent: PlayerReactionEvent?,
    modifier: Modifier = Modifier,
) {
    val reactionsEnabled by AppSettings.playerReactionsEnabled.collectAsStateWithLifecycle()
    val quoteMode by AppSettings.playerQuoteMode.collectAsStateWithLifecycle()
    val customQuotesRaw by AppSettings.playerCustomQuotes.collectAsStateWithLifecycle()

    var visible by remember { mutableStateOf(false) }
    var activeQuote by remember { mutableStateOf<String?>(null) }
    var activeCaption by remember { mutableStateOf<String?>(null) }
    var isLikeBadge by remember { mutableStateOf(false) }
    var triggerToken by remember { mutableStateOf(0L) }

    val auraAlpha = remember { Animatable(0f) }

    // Derive a rich, mature accent hue deterministically from the song + artist
    val accentColor = remember(song.videoId, song.artist) {
        val palette = listOf(
            Color(0xFFE07A5F), // warm terracotta
            Color(0xFF6B9AC4), // deep slate blue
            Color(0xFFB5838D), // muted rose
            Color(0xFF81B29A), // sage emerald
            Color(0xFFD4A373), // warm gold sand
            Color(0xFF9B89B3), // twilight lavender
        )
        val key = "${song.artist}:${song.title}".hashCode()
        palette[abs(key) % palette.size]
    }

    suspend fun buildSongInsight(target: Song): String? = withContext(Dispatchers.IO) {
        val cleanArtist = ArtistDisplayFormatter.cleanArtistName(target.artist)
        val month = runCatching { ListeningStats.summary(ReplayPeriod.THIS_MONTH) }.getOrNull()
        val allTime = runCatching { ListeningStats.summary(ReplayPeriod.ALL_TIME) }.getOrNull()

        val songPlaysAll = allTime?.songs?.firstOrNull { it.song.videoId == target.videoId }?.plays ?: 0
        val artistPlaysMonth = month?.artists?.firstOrNull {
            ArtistDisplayFormatter.artistGroupKey(it.title) == ArtistDisplayFormatter.artistGroupKey(cleanArtist)
        }?.plays ?: 0
        val topRank = month?.songs?.indexOfFirst { it.song.videoId == target.videoId }?.takeIf { it in 0..4 }

        when {
            topRank != null -> "من أكثر 5 أغاني سمعتها هذا الشهر · $cleanArtist"
            artistPlaysMonth >= 3 -> "الاستماع رقم $artistPlaysMonth لـ $cleanArtist هذا الشهر"
            songPlaysAll >= 2 -> "شغّلتها $songPlaysAll مرات في مكتبتك"
            target.videoId.startsWith(SOUNDCLOUD_TRACK_PREFIX) -> "SoundCloud · $cleanArtist"
            else -> null
        }
    }

    // 1. Trigger on song change when EVERY_SONG mode is active
    LaunchedEffect(song.videoId, quoteMode, reactionsEnabled) {
        if (!reactionsEnabled && quoteMode == PlayerQuoteMode.OFF) {
            visible = false
            return@LaunchedEffect
        }
        if (quoteMode == PlayerQuoteMode.EVERY_SONG || quoteMode == PlayerQuoteMode.PERIODIC) {
            val quote = PlayerQuoteDeck.nextQuote(customQuotesRaw)
            val insight = if (reactionsEnabled) buildSongInsight(song) else null
            if (quote != null || insight != null) {
                activeQuote = quote
                activeCaption = insight
                isLikeBadge = false
                triggerToken = System.nanoTime()
                visible = true
            }
        }
    }

    // 2. Periodic gentle rotation while playing
    LaunchedEffect(song.videoId, isPlaying, quoteMode, customQuotesRaw) {
        if (quoteMode != PlayerQuoteMode.PERIODIC || !isPlaying) return@LaunchedEffect
        while (true) {
            delay(45_000L)
            val quote = PlayerQuoteDeck.nextQuote(customQuotesRaw) ?: continue
            val insight = if (reactionsEnabled) buildSongInsight(song) else null
            activeQuote = quote
            activeCaption = insight
            isLikeBadge = false
            triggerToken = System.nanoTime()
            visible = true
        }
    }

    // 3. Trigger ambient aura pulse + contextual pill on Like / interaction
    LaunchedEffect(reactionEvent?.id) {
        val event = reactionEvent ?: return@LaunchedEffect
        if (!reactionsEnabled && quoteMode == PlayerQuoteMode.OFF) return@LaunchedEffect

        val insight = if (reactionsEnabled) buildSongInsight(event.song) else null
        val likeText = if (event.liked) {
            "حُفظ في إعجابات ${event.sourceLabel}"
        } else {
            "أُزيل من إعجابات ${event.sourceLabel}"
        }
        val quote = if (quoteMode != PlayerQuoteMode.OFF) {
            PlayerQuoteDeck.nextQuote(customQuotesRaw)
        } else {
            null
        }

        activeQuote = quote
        activeCaption = listOfNotNull(likeText, insight).joinToString(" · ")
        isLikeBadge = event.liked
        triggerToken = System.nanoTime()
        visible = true

        if (reactionsEnabled) {
            auraAlpha.snapTo(0f)
            auraAlpha.animateTo(0.45f, tween(260, easing = FastOutSlowInEasing))
            auraAlpha.animateTo(0f, tween(950, easing = FastOutSlowInEasing))
        }
    }

    // Auto-dismiss after 6 seconds
    LaunchedEffect(triggerToken) {
        if (triggerToken == 0L || !visible) return@LaunchedEffect
        delay(6_000L)
        visible = false
    }

    Box(modifier = modifier.fillMaxSize()) {
        // Subtle ambient edge glow pulse on like/interaction (never obstructs touches)
        if (auraAlpha.value > 0.005f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                accentColor.copy(alpha = auraAlpha.value * 0.55f),
                                Color.Transparent,
                                Color.Transparent,
                                accentColor.copy(alpha = auraAlpha.value * 0.35f),
                            ),
                        ),
                    ),
            )
        }

        AnimatedVisibility(
            visible = visible && (!activeQuote.isNullOrBlank() || !activeCaption.isNullOrBlank()),
            enter = fadeIn(tween(340)) + slideInVertically(tween(340)) { -it / 2 },
            exit = fadeOut(tween(420)) + slideOutVertically(tween(340)) { -it / 2 },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 56.dp, start = 20.dp, end = 20.dp),
        ) {
            val shape = RoundedCornerShape(22.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(Color(0xCC121318))
                    .border(
                        width = 0.8.dp,
                        brush = Brush.horizontalGradient(
                            listOf(
                                accentColor.copy(alpha = 0.55f),
                                Color.White.copy(alpha = 0.18f),
                                accentColor.copy(alpha = 0.35f),
                            ),
                        ),
                        shape = shape,
                    )
                    .clickable {
                        // Tap to smoothly cycle to another quote or dismiss
                        val next = if (quoteMode != PlayerQuoteMode.OFF) {
                            PlayerQuoteDeck.nextQuote(customQuotesRaw)
                        } else {
                            null
                        }
                        if (next != null && next != activeQuote) {
                            activeQuote = next
                            triggerToken = System.nanoTime()
                        } else {
                            visible = false
                        }
                    }
                    .padding(horizontal = 16.dp, vertical = 11.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                activeQuote?.takeIf { it.isNotBlank() }?.let { quote ->
                    Text(
                        text = "«$quote»",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontStyle = FontStyle.Italic,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = Color.White.copy(alpha = 0.94f),
                        textAlign = TextAlign.Center,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                activeCaption?.takeIf { it.isNotBlank() }?.let { caption ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(accentColor.copy(alpha = 0.25f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (isLikeBadge) Icons.Rounded.Favorite else Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(11.dp),
                            )
                        }
                        Text(
                            text = caption,
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.72f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
