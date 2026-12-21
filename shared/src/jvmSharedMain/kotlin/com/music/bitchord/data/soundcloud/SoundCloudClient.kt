package com.music.bitchord.data.soundcloud

import com.music.bitchord.data.Http
import com.music.bitchord.data.model.ArtistDisplayFormatter
import com.music.bitchord.data.model.ArtistRef
import com.music.bitchord.data.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/** Prefix for SoundCloud track IDs stored in [Song.videoId]. */
const val SOUNDCLOUD_TRACK_PREFIX = "sc:"

/** Prefix for SoundCloud playlist/collection browse IDs in the detail stack. */
const val SOUNDCLOUD_PAGE_PREFIX = "soundcloud:playlist:"

/** Pseudo-playlist ID for the signed-in user's Liked Tracks on SoundCloud. */
const val SOUNDCLOUD_LIKED_ID = "liked"

data class SoundCloudUser(
    val id: Long,
    val username: String,
    val avatarUrl: String?,
    val trackCount: Int = 0,
    val followersCount: Int = 0,
)

data class SoundCloudTrackPage(
    val tracks: List<SoundCloudTrack>,
    val nextHref: String?,
)

data class SoundCloudPlaylistPage(
    val playlists: List<SoundCloudPlaylist>,
    val nextHref: String?,
)

data class SoundCloudUserPage(
    val users: List<SoundCloudUser>,
    val nextHref: String?,
)

data class SoundCloudPlaylist(
    val id: String,
    val title: String,
    val creator: String?,
    val artworkUrl: String?,
    val trackCount: Int = 0,
)

data class SoundCloudTranscoding(
    val url: String,
    val protocol: String,
    val mimeType: String,
)

data class SoundCloudResolvedStream(
    val url: String,
    val isHls: Boolean,
    val mimeType: String,
)

data class SoundCloudTrack(
    val id: Long,
    val title: String,
    val artist: String,
    val artistId: Long?,
    val artworkUrl: String?,
    val durationMs: Long,
    val permalinkUrl: String?,
    val transcodings: List<SoundCloudTranscoding> = emptyList(),
) {
    fun toSong(): Song {
        val cleanArtist = ArtistDisplayFormatter.cleanArtistName(artist)
        val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        val durationText = if (totalSeconds > 0L) "%d:%02d".format(minutes, seconds) else null
        return Song(
            videoId = SOUNDCLOUD_TRACK_PREFIX + id,
            title = title.trim(),
            artist = cleanArtist,
            thumbnailUrl = artworkUrl,
            durationText = durationText,
            artistId = artistId?.let { "sc:artist:$it" },
            artists = listOf(ArtistRef(name = cleanArtist, browseId = artistId?.let { "sc:artist:$it" })),
        )
    }
}

/**
 * SoundCloud API v2 client for signed-in library access (Liked Tracks &
 * Playlists), public track search, and direct stream URL resolution.
 */
object SoundCloudClient {

    fun interface Auth {
        /** Returns the user's `oauth_token` cookie value, or null if signed out. */
        fun oauthToken(): String?
    }

    @Volatile
    var auth: Auth? = null

    private const val API_BASE = "https://api-v2.soundcloud.com"
    private const val WEB_HOME = "https://soundcloud.com"
    private const val MOBILE_HOME = "https://m.soundcloud.com"
    private const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/126.0.0.0 Safari/537.36"
    private const val MOBILE_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/126.0.0.0 Mobile Safari/537.36"

    private val SCRIPT_SRC_REGEX = Regex("""https://[^"'\s]*sndcdn\.com/assets/[^"'\s]+\.js""")
    private val CLIENT_ID_PATTERNS = listOf(
        Regex("""["']?client_id["']?\s*[:=]\s*["']([a-zA-Z0-9]{28,36})["']"""),
        Regex("""client_id=([a-zA-Z0-9]{28,36})"""),
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val clientIdMutex = Mutex()

    @Volatile
    private var cachedClientId: String? = null

    /** Fetches the signed-in user's profile (`/me`). */
    suspend fun me(): SoundCloudUser = withContext(Dispatchers.IO) {
        val token = requireToken()
        val obj = apiGet("/me", oauthToken = token).jsonObject
        SoundCloudUser(
            id = obj["id"]?.jsonPrimitive?.longOrNull
                ?: throw IOException("SoundCloud profile response missing user id"),
            username = obj["username"]?.jsonPrimitive?.contentOrNull
                ?: obj["full_name"]?.jsonPrimitive?.contentOrNull
                ?: "SoundCloud",
            avatarUrl = upgradeArtwork(obj["avatar_url"]?.jsonPrimitive?.contentOrNull),
        )
    }

    /**
     * Returns the signed-in user's Liked Tracks pseudo-playlist followed by
     * their created/liked playlists.
     */
    suspend fun playlists(): List<SoundCloudPlaylist> = withContext(Dispatchers.IO) {
        val token = requireToken()
        val user = me()
        val obj = apiGet(
            path = "/users/${user.id}/playlists_without_albums",
            params = mapOf("limit" to "50"),
            oauthToken = token,
        ).jsonObject
        val collection = obj["collection"]?.jsonArray ?: JsonArray(emptyList())
        val items = collection.mapNotNull { elem ->
            val pl = elem as? JsonObject ?: return@mapNotNull null
            val id = pl["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val title = pl["title"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val creator = pl["user"]?.jsonObject?.get("username")?.jsonPrimitive?.contentOrNull
            val artwork = upgradeArtwork(
                pl["artwork_url"]?.jsonPrimitive?.contentOrNull
                    ?: pl["tracks"]?.jsonArray?.firstOrNull()?.jsonObject?.get("artwork_url")?.jsonPrimitive?.contentOrNull,
            )
            val count = pl["track_count"]?.jsonPrimitive?.intOrNull ?: 0
            SoundCloudPlaylist(
                id = id,
                title = title,
                creator = creator?.let { ArtistDisplayFormatter.cleanArtistName(it) },
                artworkUrl = artwork,
                trackCount = count,
            )
        }
        val liked = SoundCloudPlaylist(
            id = SOUNDCLOUD_LIKED_ID,
            title = "Liked Tracks",
            creator = user.username,
            artworkUrl = user.avatarUrl,
            trackCount = 0,
        )
        listOf(liked) + items
    }

    /**
     * Fetches tracks for either [SOUNDCLOUD_LIKED_ID] or a specific playlist ID,
     * emitting progressive updates via [onPage].
     */
    suspend fun tracks(
        playlistId: String,
        onPage: (List<SoundCloudTrack>) -> Unit = {},
    ): List<SoundCloudTrack> = withContext(Dispatchers.IO) {
        when {
            playlistId == SOUNDCLOUD_LIKED_ID -> likedTracks(onPage)
            playlistId.startsWith("user:") -> userTracks(playlistId.removePrefix("user:"), onPage)
            else -> playlistTracks(playlistId, onPage)
        }
    }

    private suspend fun userTracks(
        userId: String,
        onPage: (List<SoundCloudTrack>) -> Unit,
    ): List<SoundCloudTrack> {
        val token = auth?.oauthToken()?.takeIf { it.isNotBlank() }
        val collected = mutableListOf<SoundCloudTrack>()
        var nextHref: String? = null
        var pages = 0
        while (pages < 25) {
            val obj = if (nextHref == null) {
                apiGet(
                    path = "/users/$userId/tracks",
                    params = mapOf("limit" to "50", "linked_partitioning" to "1"),
                    oauthToken = token,
                ).jsonObject
            } else {
                apiGetUrl(nextHref, oauthToken = token).jsonObject
            }
            val collection = obj["collection"]?.jsonArray ?: break
            val parsed = collection.mapNotNull { (it as? JsonObject)?.let(::parseTrack) }
            collected += parsed
            onPage(collected.toList())
            nextHref = obj["next_href"]?.jsonPrimitive?.contentOrNull
            if (nextHref.isNullOrBlank() || parsed.isEmpty()) break
            pages++
        }
        return collected
    }

    private suspend fun likedTracks(onPage: (List<SoundCloudTrack>) -> Unit): List<SoundCloudTrack> {
        val token = requireToken()
        val user = me()
        val collected = mutableListOf<SoundCloudTrack>()
        var nextHref: String? = null
        var pages = 0

        while (pages < 25) {
            val obj = if (nextHref == null) {
                apiGet(
                    path = "/users/${user.id}/track_likes",
                    params = mapOf("limit" to "50", "linked_partitioning" to "1"),
                    oauthToken = token,
                ).jsonObject
            } else {
                apiGetUrl(nextHref, oauthToken = token).jsonObject
            }
            val collection = obj["collection"]?.jsonArray ?: break
            val parsed = collection.mapNotNull { elem ->
                val trackObj = (elem as? JsonObject)?.get("track") as? JsonObject ?: return@mapNotNull null
                parseTrack(trackObj)
            }
            collected += parsed
            onPage(collected.toList())
            nextHref = obj["next_href"]?.jsonPrimitive?.contentOrNull
            if (nextHref.isNullOrBlank() || parsed.isEmpty()) break
            pages++
        }
        return collected
    }

    private suspend fun playlistTracks(
        playlistId: String,
        onPage: (List<SoundCloudTrack>) -> Unit,
    ): List<SoundCloudTrack> {
        val token = auth?.oauthToken()?.takeIf { it.isNotBlank() }
        val obj = apiGet("/playlists/$playlistId", oauthToken = token).jsonObject
        val rawTracks = obj["tracks"]?.jsonArray ?: return emptyList()

        val complete = mutableMapOf<Long, SoundCloudTrack>()
        val orderedIds = mutableListOf<Long>()
        val missingIds = mutableListOf<Long>()

        for (elem in rawTracks) {
            val item = elem as? JsonObject ?: continue
            val id = item["id"]?.jsonPrimitive?.longOrNull ?: continue
            orderedIds += id
            val full = parseTrack(item)
            if (full != null) {
                complete[id] = full
            } else {
                missingIds += id
            }
        }

        // SoundCloud returns stub track objects (id only) after the first ~5 tracks
        // in a playlist; hydrate them in batches of 50.
        for (chunk in missingIds.chunked(50)) {
            val batch = apiGet(
                path = "/tracks",
                params = mapOf("ids" to chunk.joinToString(",")),
                oauthToken = token,
            ).jsonArray
            for (elem in batch) {
                val track = (elem as? JsonObject)?.let(::parseTrack) ?: continue
                complete[track.id] = track
            }
            onPage(orderedIds.mapNotNull { complete[it] })
        }

        val finalList = orderedIds.mapNotNull { complete[it] }
        onPage(finalList)
        return finalList
    }

    /**
     * Likes or unlikes a SoundCloud track directly on the signed-in user's account
     * so changes appear in the official SoundCloud app's Liked Tracks.
     */
    suspend fun setTrackLike(trackId: String, liked: Boolean) = withContext(Dispatchers.IO) {
        val token = requireToken()
        val user = me()
        var clientId = ensureClientId(forceRefresh = false)
        repeat(2) { attempt ->
            val url = "$API_BASE/users/${user.id}/track_likes/$trackId".toHttpUrl().newBuilder()
                .addQueryParameter("client_id", clientId)
                .build()
            val reqBuilder = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
                .header("Authorization", "OAuth $token")
            if (liked) {
                reqBuilder.put(ByteArray(0).toRequestBody(null))
            } else {
                reqBuilder.delete()
            }
            Http.client.newCall(reqBuilder.build()).execute().use { resp ->
                if ((resp.code == 401 || resp.code == 403) && attempt == 0) {
                    clientId = ensureClientId(forceRefresh = true)
                    return@repeat
                }
                if (!resp.isSuccessful && resp.code != 404) {
                    throw IOException("SoundCloud like failed (HTTP ${resp.code})")
                }
                return@withContext
            }
        }
        throw IOException("SoundCloud like authentication failed")
    }

    /** Returns `sc:<id>` keys for tracks currently liked by the signed-in SoundCloud user. */
    suspend fun likedTrackIds(): Set<String> = withContext(Dispatchers.IO) {
        val token = auth?.oauthToken()?.takeIf { it.isNotBlank() } ?: return@withContext emptySet()
        val user = me()
        val obj = apiGet(
            path = "/users/${user.id}/track_likes/ids",
            params = mapOf("limit" to "200", "linked_partitioning" to "1"),
            oauthToken = token,
        ).jsonObject
        val collection = obj["collection"]?.jsonArray ?: return@withContext emptySet()
        collection.mapNotNull { elem ->
            elem.jsonPrimitive.longOrNull?.let { "$SOUNDCLOUD_TRACK_PREFIX$it" }
        }.toSet()
    }

    /** Searches public SoundCloud tracks (works signed-in or signed-out). */
    suspend fun searchTracks(query: String, limit: Int = 50): List<SoundCloudTrack> =
        searchTracksPage(query, limit = limit).tracks

    /** Paginated SoundCloud track search (pass [nextHref] to load more pages). */
    suspend fun searchTracksPage(
        query: String,
        limit: Int = 50,
        nextHref: String? = null,
    ): SoundCloudTrackPage = withContext(Dispatchers.IO) {
        val token = auth?.oauthToken()?.takeIf { it.isNotBlank() }
        val obj = if (!nextHref.isNullOrBlank()) {
            apiGetUrl(nextHref, oauthToken = token).jsonObject
        } else {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) return@withContext SoundCloudTrackPage(emptyList(), null)
            apiGet(
                path = "/search/tracks",
                params = mapOf(
                    "q" to trimmed,
                    "limit" to limit.coerceIn(1, 50).toString(),
                    "linked_partitioning" to "1",
                ),
                oauthToken = token,
            ).jsonObject
        }
        val collection = obj["collection"]?.jsonArray ?: return@withContext SoundCloudTrackPage(emptyList(), null)
        val tracks = collection.mapNotNull { (it as? JsonObject)?.let(::parseTrack) }
        val next = obj["next_href"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        SoundCloudTrackPage(tracks = tracks, nextHref = next)
    }

    /** Paginated SoundCloud playlist search. */
    suspend fun searchPlaylistsPage(
        query: String,
        limit: Int = 30,
        nextHref: String? = null,
    ): SoundCloudPlaylistPage = withContext(Dispatchers.IO) {
        val token = auth?.oauthToken()?.takeIf { it.isNotBlank() }
        val obj = if (!nextHref.isNullOrBlank()) {
            apiGetUrl(nextHref, oauthToken = token).jsonObject
        } else {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) return@withContext SoundCloudPlaylistPage(emptyList(), null)
            apiGet(
                path = "/search/playlists",
                params = mapOf(
                    "q" to trimmed,
                    "limit" to limit.coerceIn(1, 50).toString(),
                    "linked_partitioning" to "1",
                ),
                oauthToken = token,
            ).jsonObject
        }
        val collection = obj["collection"]?.jsonArray ?: return@withContext SoundCloudPlaylistPage(emptyList(), null)
        val items = collection.mapNotNull { elem ->
            val pl = elem as? JsonObject ?: return@mapNotNull null
            val id = pl["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val title = pl["title"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val creator = pl["user"]?.jsonObject?.get("username")?.jsonPrimitive?.contentOrNull
            val artwork = upgradeArtwork(
                pl["artwork_url"]?.jsonPrimitive?.contentOrNull
                    ?: pl["tracks"]?.jsonArray?.firstOrNull()?.jsonObject?.get("artwork_url")?.jsonPrimitive?.contentOrNull,
            )
            val count = pl["track_count"]?.jsonPrimitive?.intOrNull ?: 0
            SoundCloudPlaylist(
                id = id,
                title = title,
                creator = creator?.let { ArtistDisplayFormatter.cleanArtistName(it) },
                artworkUrl = artwork,
                trackCount = count,
            )
        }
        val next = obj["next_href"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        SoundCloudPlaylistPage(playlists = items, nextHref = next)
    }

    /** Paginated SoundCloud artist/user search. */
    suspend fun searchUsersPage(
        query: String,
        limit: Int = 30,
        nextHref: String? = null,
    ): SoundCloudUserPage = withContext(Dispatchers.IO) {
        val token = auth?.oauthToken()?.takeIf { it.isNotBlank() }
        val obj = if (!nextHref.isNullOrBlank()) {
            apiGetUrl(nextHref, oauthToken = token).jsonObject
        } else {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) return@withContext SoundCloudUserPage(emptyList(), null)
            apiGet(
                path = "/search/users",
                params = mapOf(
                    "q" to trimmed,
                    "limit" to limit.coerceIn(1, 50).toString(),
                    "linked_partitioning" to "1",
                ),
                oauthToken = token,
            ).jsonObject
        }
        val collection = obj["collection"]?.jsonArray ?: return@withContext SoundCloudUserPage(emptyList(), null)
        val users = collection.mapNotNull { elem ->
            val u = elem as? JsonObject ?: return@mapNotNull null
            val id = u["id"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null
            val name = u["username"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            SoundCloudUser(
                id = id,
                username = ArtistDisplayFormatter.cleanArtistName(name),
                avatarUrl = upgradeArtwork(u["avatar_url"]?.jsonPrimitive?.contentOrNull),
                trackCount = u["track_count"]?.jsonPrimitive?.intOrNull ?: 0,
                followersCount = u["followers_count"]?.jsonPrimitive?.intOrNull ?: 0,
            )
        }
        val next = obj["next_href"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        SoundCloudUserPage(users = users, nextHref = next)
    }

    /**
     * Resolves a directly streamable CDN URL for [trackId] (numeric ID without `sc:`).
     * Prefers progressive MP3/OGG streams for fast ExoPlayer playback, falling back to HLS.
     */
    suspend fun resolveStreamUrl(trackId: String): String = withContext(Dispatchers.IO) {
        val token = auth?.oauthToken()?.takeIf { it.isNotBlank() }
        val trackObj = apiGet("/tracks/$trackId", oauthToken = token).jsonObject
        val track = parseTrack(trackObj)
            ?: throw IOException("SoundCloud track $trackId could not be parsed")

        val chosen = pickBestTranscoding(track.transcodings)
            ?: throw IOException("No playable SoundCloud stream found for track $trackId")

        val resolvedObj = apiGetUrl(chosen.url, oauthToken = token).jsonObject
        resolvedObj["url"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: throw IOException("SoundCloud transcoding endpoint returned no stream URL")
    }

    /**
     * Resolves a stream URL with protocol/mime metadata for offline downloading.
     * Prefers progressive MP3/audio first, then HLS MP3, then any playable HLS stream.
     */
    suspend fun resolveDownloadStream(trackId: String): SoundCloudResolvedStream = withContext(Dispatchers.IO) {
        val token = auth?.oauthToken()?.takeIf { it.isNotBlank() }
        val trackObj = apiGet("/tracks/$trackId", oauthToken = token).jsonObject
        val track = parseTrack(trackObj)
            ?: throw IOException("SoundCloud track $trackId could not be parsed")

        val chosen = pickBestDownloadTranscoding(track.transcodings)
            ?: throw IOException("No downloadable SoundCloud stream found for track $trackId")

        val resolvedObj = apiGetUrl(chosen.url, oauthToken = token).jsonObject
        val streamUrl = resolvedObj["url"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: throw IOException("SoundCloud transcoding endpoint returned no stream URL")

        SoundCloudResolvedStream(
            url = streamUrl,
            isHls = chosen.protocol.equals("hls", ignoreCase = true),
            mimeType = chosen.mimeType,
        )
    }

    internal fun pickBestDownloadTranscoding(transcodings: List<SoundCloudTranscoding>): SoundCloudTranscoding? {
        if (transcodings.isEmpty()) return null
        return transcodings.firstOrNull { it.protocol == "progressive" && it.mimeType.contains("mpeg", ignoreCase = true) }
            ?: transcodings.firstOrNull { it.protocol == "progressive" }
            ?: transcodings.firstOrNull { it.protocol == "hls" && it.mimeType.contains("mpeg", ignoreCase = true) }
            ?: transcodings.firstOrNull { it.protocol == "hls" }
            ?: transcodings.first()
    }

    internal fun pickBestTranscoding(transcodings: List<SoundCloudTranscoding>): SoundCloudTranscoding? {
        if (transcodings.isEmpty()) return null
        return transcodings.firstOrNull { it.protocol == "progressive" && it.mimeType.contains("mpeg", ignoreCase = true) }
            ?: transcodings.firstOrNull { it.protocol == "progressive" }
            ?: transcodings.firstOrNull { it.protocol == "hls" && it.mimeType.contains("ogg", ignoreCase = true) }
            ?: transcodings.firstOrNull { it.protocol == "hls" }
            ?: transcodings.first()
    }

    internal fun parseTrack(obj: JsonObject): SoundCloudTrack? {
        val id = obj["id"]?.jsonPrimitive?.longOrNull ?: return null
        val title = obj["title"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
        val userObj = obj["user"] as? JsonObject
        val artist = userObj?.get("username")?.jsonPrimitive?.contentOrNull
            ?: obj["publisher_metadata"]?.jsonObject?.get("artist")?.jsonPrimitive?.contentOrNull
            ?: "Unknown Artist"
        val artistId = userObj?.get("id")?.jsonPrimitive?.longOrNull
        val rawArtwork = obj["artwork_url"]?.jsonPrimitive?.contentOrNull
            ?: userObj?.get("avatar_url")?.jsonPrimitive?.contentOrNull
        val durationMs = obj["duration"]?.jsonPrimitive?.longOrNull
            ?: obj["full_duration"]?.jsonPrimitive?.longOrNull
            ?: 0L
        val permalink = obj["permalink_url"]?.jsonPrimitive?.contentOrNull
        val transcodings = obj["media"]?.jsonObject?.get("transcodings")?.jsonArray
            ?.mapNotNull { elem ->
                val tc = elem as? JsonObject ?: return@mapNotNull null
                val url = tc["url"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val format = tc["format"] as? JsonObject
                val protocol = format?.get("protocol")?.jsonPrimitive?.contentOrNull.orEmpty()
                val mimeType = format?.get("mime_type")?.jsonPrimitive?.contentOrNull.orEmpty()
                SoundCloudTranscoding(url = url, protocol = protocol, mimeType = mimeType)
            }.orEmpty()

        return SoundCloudTrack(
            id = id,
            title = title,
            artist = artist,
            artistId = artistId,
            artworkUrl = upgradeArtwork(rawArtwork),
            durationMs = durationMs,
            permalinkUrl = permalink,
            transcodings = transcodings,
        )
    }

    internal fun upgradeArtwork(url: String?): String? =
        url?.replace("-large.", "-t500x500.")?.replace("-t200x200.", "-t500x500.")

    private fun requireToken(): String =
        auth?.oauthToken()?.takeIf { it.isNotBlank() }
            ?: throw IOException("Not signed in to SoundCloud")

    private suspend fun apiGet(
        path: String,
        params: Map<String, String> = emptyMap(),
        oauthToken: String? = null,
    ) = apiGetUrl(
        url = buildString {
            append(API_BASE)
            append(path)
        },
        extraParams = params,
        oauthToken = oauthToken,
    )

    private suspend fun apiGetUrl(
        url: String,
        extraParams: Map<String, String> = emptyMap(),
        oauthToken: String? = null,
    ): kotlinx.serialization.json.JsonElement {
        var clientId = ensureClientId(forceRefresh = false)
        repeat(2) { attempt ->
            val urlBuilder = url.toHttpUrl().newBuilder()
            if (url.toHttpUrl().queryParameter("client_id") == null) {
                urlBuilder.addQueryParameter("client_id", clientId)
            }
            for ((k, v) in extraParams) {
                urlBuilder.addQueryParameter(k, v)
            }
            val reqBuilder = Request.Builder()
                .url(urlBuilder.build())
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
            if (!oauthToken.isNullOrBlank()) {
                reqBuilder.header("Authorization", "OAuth $oauthToken")
            }
            Http.client.newCall(reqBuilder.build()).execute().use { resp ->
                if ((resp.code == 401 || resp.code == 403) && attempt == 0) {
                    clientId = ensureClientId(forceRefresh = true)
                    return@repeat
                }
                if (!resp.isSuccessful) {
                    throw IOException("SoundCloud API error HTTP ${resp.code}")
                }
                val body = resp.body?.string().orEmpty()
                return json.parseToJsonElement(body)
            }
        }
        throw IOException("SoundCloud API authentication failed")
    }

    private suspend fun ensureClientId(forceRefresh: Boolean): String {
        if (!forceRefresh) {
            cachedClientId?.let { return it }
        }
        return clientIdMutex.withLock {
            if (!forceRefresh) {
                cachedClientId?.let { return@withLock it }
            }
            val discovered = discoverClientId()
            cachedClientId = discovered
            discovered
        }
    }

    private fun findClientIdInText(text: String): String? {
        for (pattern in CLIENT_ID_PATTERNS) {
            val match = pattern.find(text)?.groupValues?.getOrNull(1)
            if (!match.isNullOrBlank()) return match
        }
        return null
    }

    private fun discoverClientId(): String {
        val targets = listOf(
            WEB_HOME to USER_AGENT,
            MOBILE_HOME to MOBILE_USER_AGENT,
        )
        for ((homeUrl, ua) in targets) {
            val html = runCatching {
                val homeReq = Request.Builder()
                    .url(homeUrl)
                    .header("User-Agent", ua)
                    .header("Accept", "text/html,application/xhtml+xml")
                    .build()
                Http.client.newCall(homeReq).execute().use { resp ->
                    if (!resp.isSuccessful) return@use ""
                    resp.body?.string().orEmpty()
                }
            }.getOrDefault("")
            if (html.isEmpty()) continue

            findClientIdInText(html)?.let { return it }

            val scripts = SCRIPT_SRC_REGEX.findAll(html)
                .map { it.value }
                .distinct()
                .toList()
                .asReversed()
            for (scriptUrl in scripts.take(20)) {
                val js = runCatching {
                    val jsReq = Request.Builder()
                        .url(scriptUrl)
                        .header("User-Agent", ua)
                        .build()
                    Http.client.newCall(jsReq).execute().use { resp ->
                        if (!resp.isSuccessful) return@use ""
                        resp.body?.string().orEmpty()
                    }
                }.getOrDefault("")
                findClientIdInText(js)?.let { return it }
            }
        }
        throw IOException("Could not discover SoundCloud client_id")
    }
}
