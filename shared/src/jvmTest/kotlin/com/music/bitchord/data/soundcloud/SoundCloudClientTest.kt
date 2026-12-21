package com.music.bitchord.data.soundcloud

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class SoundCloudClientTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun parsesTrackAndConvertsToSong() {
        val raw = """
            {
              "id": 123456789,
              "title": "Desert Wind",
              "duration": 215000,
              "artwork_url": "https://i1.sndcdn.com/artworks-abc-large.jpg",
              "permalink_url": "https://soundcloud.com/artist/desert-wind",
              "user": { "id": 999, "username": "Artist - Official" },
              "media": {
                "transcodings": [
                  { "url": "https://api-v2.soundcloud.com/media/hls", "format": { "protocol": "hls", "mime_type": "audio/mpeg" } },
                  { "url": "https://api-v2.soundcloud.com/media/prog", "format": { "protocol": "progressive", "mime_type": "audio/mpeg" } }
                ]
              }
            }
        """.trimIndent()

        val track = SoundCloudClient.parseTrack(json.parseToJsonElement(raw).jsonObject)
        assertNotNull(track)
        assertEquals(123456789L, track.id)
        assertEquals("https://i1.sndcdn.com/artworks-abc-t500x500.jpg", track.artworkUrl)

        val picked = SoundCloudClient.pickBestTranscoding(track.transcodings)
        assertEquals("progressive", picked?.protocol)

        val song = track.toSong()
        assertEquals("sc:123456789", song.videoId)
        assertEquals("Artist", song.artist)
        assertEquals("3:35", song.durationText)
    }
}
