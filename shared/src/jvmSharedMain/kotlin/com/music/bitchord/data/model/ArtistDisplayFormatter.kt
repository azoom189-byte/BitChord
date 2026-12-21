package com.music.bitchord.data.model

import java.text.Collator
import java.text.Normalizer
import java.util.Locale

/**
 * Cleans noisy artist names from YouTube/SoundCloud/local tags, normalizes
 * Arabic and Latin variants for duplicate-free grouping, and provides natural
 * numeric + locale-aware sorting for library lists.
 */
object ArtistDisplayFormatter {

    private val ZERO_WIDTH = Regex("[\\u200B-\\u200F\\uFEFF]")
    private val ARABIC_DIACRITICS = Regex("[\\u0610-\\u061A\\u064B-\\u065F\\u0670\\u06D6-\\u06ED\\u0640]")
    private val COMBINING_MARKS = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val MULTI_SPACE = Regex("\\s+")

    /** Trailing noise commonly appended to channel/uploader names. */
    private val TRAILING_NOISE = listOf(
        Regex("\\s*[-–—|]\\s*topic\\s*$", RegexOption.IGNORE_CASE),
        Regex("\\s*\\(official(\\s+(audio|video|music|channel|artist))?\\)\\s*$", RegexOption.IGNORE_CASE),
        Regex("\\s*\\[official(\\s+(audio|video|music|channel|artist))?\\]\\s*$", RegexOption.IGNORE_CASE),
        Regex("\\s*[-–—|]\\s*official(\\s+(audio|video|music|channel))?\\s*$", RegexOption.IGNORE_CASE),
        Regex("\\s+official\\s+(channel|music|audio|video)\\s*$", RegexOption.IGNORE_CASE),
        Regex("(?<=\\S)vevo\\s*$", RegexOption.IGNORE_CASE),
    )

    /** Collaboration markers used to extract the lead artist for grouping. */
    private val COLLAB_SPLIT = Regex(
        "\\s+(?:feat\\.?|ft\\.?|featuring|with|x|×|&|and|مع|و)\\s+|\\s*[,،;]\\s*",
        RegexOption.IGNORE_CASE,
    )

    private val UNKNOWN_NAMES = setOf(
        "", "<unknown>", "unknown", "unknown artist", "various", "none", "null",
    )

    private val NATURAL_TOKEN = Regex("(\\d+|\\D+)")

    /**
     * Returns a clean, human-readable artist name with channel suffixes
     * (`- Topic`, `VEVO`, `(Official)`) and stray whitespace stripped.
     */
    fun cleanArtistName(raw: String?): String {
        if (raw.isNullOrBlank()) return "Unknown Artist"
        var cleaned = raw
            .replace(ZERO_WIDTH, "")
            .replace(MULTI_SPACE, " ")
            .trim()

        if (cleaned.lowercase(Locale.ROOT) in UNKNOWN_NAMES) return "Unknown Artist"

        var changed = true
        while (changed) {
            changed = false
            for (pattern in TRAILING_NOISE) {
                val next = cleaned.replace(pattern, "").trim()
                if (next != cleaned && next.isNotBlank()) {
                    cleaned = next
                    changed = true
                }
            }
        }

        cleaned = cleaned.trimEnd('-', '–', '—', '|', ',', '،').trim()
        return cleaned.ifBlank { "Unknown Artist" }
    }

    /**
     * Extracts the primary/lead artist for clean grouping so collaborations
     * like `"Amr Diab feat. X"` group under `"Amr Diab"` instead of creating
     * a separate artist entry for every collaboration.
     */
    fun primaryArtistName(raw: String?): String {
        val cleaned = cleanArtistName(raw)
        if (cleaned == "Unknown Artist") return cleaned
        val lead = COLLAB_SPLIT.split(cleaned, limit = 2).firstOrNull()?.trim()
        return if (!lead.isNullOrBlank()) lead else cleaned
    }

    /**
     * Canonical grouping key that folds case, Latin accents, and common Arabic
     * orthographic variants (أ/إ/آ -> ا, ة -> ه, ى -> ي, diacritics & tatweel)
     * so visually identical artist names merge into a single group.
     */
    fun artistGroupKey(raw: String?): String {
        val lead = primaryArtistName(raw)
        val noDiacritics = Normalizer.normalize(lead, Normalizer.Form.NFD)
            .replace(COMBINING_MARKS, "")
            .replace(ARABIC_DIACRITICS, "")
        val foldedArabic = buildString(noDiacritics.length) {
            for (ch in noDiacritics) {
                when (ch) {
                    'أ', 'إ', 'آ', 'ٱ' -> append('ا')
                    'ة' -> append('ه')
                    'ى' -> append('ي')
                    'ؤ' -> append('و')
                    'ئ' -> append('ي')
                    else -> append(ch)
                }
            }
        }
        return foldedArabic
            .lowercase(Locale.ROOT)
            .replace(MULTI_SPACE, " ")
            .trim()
    }

    /**
     * Picks the best display title from a set of raw artist strings belonging
     * to the same group (prefers cleaned names without noise, then shorter
     * non-blank names).
     */
    fun preferredDisplayName(rawNames: Iterable<String>): String {
        val candidates = rawNames.map { primaryArtistName(it) }.filter { it.isNotBlank() }
        if (candidates.isEmpty()) return "Unknown Artist"
        return candidates
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key.length })
            .first()
            .key
    }

    /**
     * Natural numeric + locale-aware comparator:
     * - `"Track 2"` sorts before `"Track 10"`
     * - Arabic variants and Latin accents sort consistently across locales.
     */
    fun naturalCompare(a: String, b: String, locale: Locale = Locale.getDefault()): Int {
        val collator = Collator.getInstance(locale).apply { strength = Collator.PRIMARY }
        val tokensA = NATURAL_TOKEN.findAll(a.trim()).map { it.value }.toList()
        val tokensB = NATURAL_TOKEN.findAll(b.trim()).map { it.value }.toList()
        val count = minOf(tokensA.size, tokensB.size)
        for (i in 0 until count) {
            val ta = tokensA[i]
            val tb = tokensB[i]
            val numA = ta.toBigIntegerOrNull()
            val numB = tb.toBigIntegerOrNull()
            val cmp = if (numA != null && numB != null) {
                numA.compareTo(numB)
            } else {
                collator.compare(ta, tb)
            }
            if (cmp != 0) return cmp
        }
        return tokensA.size.compareTo(tokensB.size)
    }
}
