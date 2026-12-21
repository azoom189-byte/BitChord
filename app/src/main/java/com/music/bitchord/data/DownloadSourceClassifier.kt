package com.music.bitchord.data

import com.music.bitchord.data.model.ArtistDisplayFormatter
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.soundcloud.SOUNDCLOUD_TRACK_PREFIX

/** Browse ID prefix for per-source downloaded tracks pages (`local:source:<id>`). */
const val SOURCE_DOWNLOADS_PREFIX = "local:source:"

enum class DownloadSource(val id: String) {
    YOUTUBE("youtube"),
    SOUNDCLOUD("soundcloud"),
    SPOTIFY("spotify"),
    LOCAL("local"),
    OTHER("other"),
    ;

    val browseId: String get() = SOURCE_DOWNLOADS_PREFIX + id

    companion object {
        fun fromBrowseId(browseId: String): DownloadSource? {
            if (!browseId.startsWith(SOURCE_DOWNLOADS_PREFIX)) return null
            val key = browseId.removePrefix(SOURCE_DOWNLOADS_PREFIX)
            return entries.firstOrNull { it.id == key }
        }
    }
}

/**
 * Classifies downloaded tracks by their originating music platform so the
 * Sources Hub tab can show per-app downloads cleanly.
 */
object DownloadSourceClassifier {

    fun sourceOf(song: Song): DownloadSource {
        val id = song.videoId
        return when {
            id.startsWith(SOUNDCLOUD_TRACK_PREFIX) ||
                song.artistId?.startsWith("sc:") == true -> DownloadSource.SOUNDCLOUD
            id.startsWith("spotify:") -> DownloadSource.SPOTIFY
            id.startsWith("local:") -> DownloadSource.LOCAL
            id.startsWith("jiosaavn:") ||
                id.startsWith("saavn:") ||
                id.startsWith("addon:") ||
                id.startsWith("module:") ||
                id.contains(":") -> DownloadSource.OTHER
            else -> DownloadSource.YOUTUBE
        }
    }

    fun filterBySource(songs: List<Song>, source: DownloadSource): List<Song> =
        songs
            .filter { sourceOf(it) == source }
            .sortedWith { a, b -> ArtistDisplayFormatter.naturalCompare(a.title, b.title) }

    fun countsBySource(downloadedSongs: List<Song>, localSongsCount: Int): Map<DownloadSource, Int> {
        val grouped = downloadedSongs.groupingBy(::sourceOf).eachCount()
        return mapOf(
            DownloadSource.YOUTUBE to (grouped[DownloadSource.YOUTUBE] ?: 0),
            DownloadSource.SOUNDCLOUD to (grouped[DownloadSource.SOUNDCLOUD] ?: 0),
            DownloadSource.SPOTIFY to (grouped[DownloadSource.SPOTIFY] ?: 0),
            DownloadSource.LOCAL to localSongsCount,
            DownloadSource.OTHER to (grouped[DownloadSource.OTHER] ?: 0),
        )
    }
}
