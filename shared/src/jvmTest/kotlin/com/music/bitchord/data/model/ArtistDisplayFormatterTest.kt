package com.music.bitchord.data.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ArtistDisplayFormatterTest {

    @Test
    fun cleansNoisyChannelSuffixes() {
        assertEquals("Amr Diab", ArtistDisplayFormatter.cleanArtistName("Amr Diab - Topic"))
        assertEquals("Adele", ArtistDisplayFormatter.cleanArtistName("AdeleVEVO"))
        assertEquals("Fairuz", ArtistDisplayFormatter.cleanArtistName("Fairuz (Official Audio)"))
        assertEquals("Unknown Artist", ArtistDisplayFormatter.cleanArtistName("<unknown>"))
    }

    @Test
    fun foldsArabicAndLatinVariantsForGrouping() {
        val k1 = ArtistDisplayFormatter.artistGroupKey("أحمد سعد - Topic")
        val k2 = ArtistDisplayFormatter.artistGroupKey("احمد سعد")
        val k3 = ArtistDisplayFormatter.artistGroupKey("أحمد سعد feat. روبي")
        assertEquals(k1, k2)
        assertEquals(k1, k3)
    }

    @Test
    fun naturalSortOrdersNumbersProperly() {
        val list = listOf("Track 10", "Track 2", "Track 1", "Track 20")
        val sorted = list.sortedWith { a, b -> ArtistDisplayFormatter.naturalCompare(a, b) }
        assertEquals(listOf("Track 1", "Track 2", "Track 10", "Track 20"), sorted)
    }

    @Test
    fun preferredDisplayNamePicksMostFrequentCleanName() {
        val chosen = ArtistDisplayFormatter.preferredDisplayName(
            listOf("Amr Diab - Topic", "Amr Diab", "Amr Diab feat. Someone"),
        )
        assertEquals("Amr Diab", chosen)
    }
}
