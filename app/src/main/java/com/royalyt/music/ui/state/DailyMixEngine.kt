package com.royalyt.music.ui.state

import com.royalyt.music.data.local.PlayHistoryEntity
import com.royalyt.music.data.local.TrackEntity
import com.royalyt.music.util.network.ContentSafetyFilter
import kotlin.math.abs

/**
 * SN7–SN10 & SN101: On-device Smart Vibe Matching, Mood/Language Ranking & Variety Engine.
 * - Matches language (Bhojpuri, Magahi, Punjabi, Haryanvi, Hindi, Marathi, English) and
 *   mood/emotion (Sad, Energetic/Attitude, Romantic, Devotional, Chill, Movie).
 * - Blends related popular artists naturally (e.g., Khesari Lal Yadav <-> Pawan Singh).
 * - Scores tracks locally from likes, full listens, replays, subscriptions, and skips (10–15s penalty).
 * - Enforces artist variety (rotates singers every 1–2 tracks instead of repeating one endlessly).
 */
object DailyMixEngine {

    private val BHOJPURI_KEYWORDS = listOf(
        "bhojpuri", "pawan singh", "khesari", "shilpi raj", "neelkamal", "magahi", "arkestra",
        "nirahua", "akansha", "ritesh pandey", "pramod premi", "arvind akela", "kallu", "gunjan singh",
        "antaras singh", "samar singh", "dinesh lal"
    )
    private val HINDI_KEYWORDS = listOf(
        "hindi", "bollywood", "arijit", "shreya", "jubin", "atif", "sonu nigam", "kumar sanu",
        "alka", "udit", "t-series", "zee music", "neha kakkar", "armaan malik", "b praak", "darshan raval"
    )
    private val PUNJABI_KEYWORDS = listOf(
        "punjabi", "diljit", "sidhu", "karan aujla", "ap dhillon", "guru randhawa", "honey singh",
        "badshah", "bhangra", "shubh", "ammy virk", "parmish", "jass manak", "harrdy sandhu"
    )
    private val HARYANVI_KEYWORDS = listOf(
        "haryanvi", "sapna choudhary", "ajay hooda", "khasa aala chahar", "masoom sharma",
        "sumit goswami", "renuka panwar", "pranjal dahiya", "raju punjabi", "gulzaar chhaniwala"
    )
    private val MARATHI_KEYWORDS = listOf(
        "marathi", "ajay atul", "lavani", "shankar mahadevan", "aditya gadhvi", "swapnil bandodkar"
    )

    private val SAD_MOOD_KEYWORDS = listOf(
        "sad", "dard", "bewafa", "judai", "toota", "roya", "alone", "heartbreak", "broken",
        "tadap", "yaad", "miss you", "emotional", "dukhi", "virah", "ansoo", "aansu"
    )
    private val ENERGETIC_MOOD_KEYWORDS = listOf(
        "dj", "party", "attitude", "system", "badmash", "mafia", "gangster", "gym", "workout",
        "bass", "dance", "bhangra", "arkestra", "nach", "dhamaka", "fire", "mashup", "swagger", "high energy"
    )
    private val ROMANTIC_MOOD_KEYWORDS = listOf(
        "love", "romantic", "ishq", "pyar", "pyaar", "mohabbat", "dil", "sanam", "jaanu",
        "jaan", "sajna", "saathiya", "mehboob", "chahat", "couple"
    )
    private val DEVOTIONAL_MOOD_KEYWORDS = listOf(
        "bhakti", "bhajan", "aarti", "chalisa", "mantra", "shiv", "shiva", "mahadev", "bholenath",
        "hanuman", "krishna", "ram", "durga", "chhath", "mata", "kanwar", "devotional"
    )
    private val MOVIE_KEYWORDS = listOf(
        "full movie", "hd movie", "bollywood movie", "bhojpuri movie", "south movie",
        "hindi dubbed", "film", "cinema", "full film"
    )

    private val RELATED_ARTIST_CLUSTERS: List<Set<String>> = listOf(
        setOf("khesari", "pawan singh", "shilpi raj", "neelkamal", "ritesh pandey", "samar singh", "pramod premi", "nirahua", "kallu"),
        setOf("arijit", "jubin", "atif", "shreya", "b praak", "darshan raval", "armaan malik", "sonu nigam"),
        setOf("sidhu", "karan aujla", "diljit", "ap dhillon", "shubh", "ammy virk", "parmish", "jass manak"),
        setOf("sapna choudhary", "ajay hooda", "khasa aala chahar", "masoom sharma", "sumit goswami", "renuka panwar", "gulzaar chhaniwala"),
        setOf("honey singh", "badshah", "raftaar", "guru randhawa", "harrdy sandhu", "mika singh")
    )

    fun generateDailyMix(
        allTracks: List<TrackEntity>,
        playHistory: List<PlayHistoryEntity>,
        reportedVideoIds: Set<String> = emptySet(),
        dislikedVideoIds: Set<String> = emptySet(),
        artistAffinityScores: Map<String, Int> = emptyMap(),
        categoryAffinityScores: Map<String, Int> = emptyMap(),
        subscribedChannels: Set<String> = emptySet(),
        maxItems: Int = 14,
        sessionSeed: Int = 0
    ): List<TrackEntity> {
        val safeTracks = ContentSafetyFilter.filterTracks(allTracks)
            .filterNot {
                it.id in reportedVideoIds ||
                    it.youtubeVideoId in reportedVideoIds ||
                    it.id in dislikedVideoIds ||
                    it.youtubeVideoId in dislikedVideoIds
            }
        if (safeTracks.isEmpty()) return emptyList()

        val historyArtistCounts = mutableMapOf<String, Int>()
        val languageWeights = mutableMapOf(
            "Bhojpuri" to 1, "Hindi" to 1, "Punjabi" to 0, "Haryanvi" to 0, "Marathi" to 0, "English" to 0
        )
        val moodWeights = mutableMapOf<String, Int>()
        val subscribedLower = subscribedChannels.map { it.trim().lowercase() }.toSet()

        for (entry in playHistory.take(150)) {
            val artistKey = entry.artist.trim().lowercase()
            if (artistKey.isNotBlank()) {
                historyArtistCounts[artistKey] = (historyArtistCounts[artistKey] ?: 0) + 2
            }
            detectLanguage(entry.title, entry.artist, "")?.let {
                languageWeights[it] = (languageWeights[it] ?: 0) + 2
            }
            detectMood(entry.title, entry.artist, "")?.let {
                moodWeights[it] = (moodWeights[it] ?: 0) + 2
            }
        }

        for ((cat, score) in categoryAffinityScores) {
            if (score > 0) {
                val lower = cat.lowercase()
                when {
                    lower.contains("bhojpuri") || lower.contains("magahi") -> languageWeights["Bhojpuri"] = (languageWeights["Bhojpuri"] ?: 0) + score
                    lower.contains("hindi") -> languageWeights["Hindi"] = (languageWeights["Hindi"] ?: 0) + score
                    lower.contains("punjabi") -> languageWeights["Punjabi"] = (languageWeights["Punjabi"] ?: 0) + score
                    lower.contains("haryanvi") -> languageWeights["Haryanvi"] = (languageWeights["Haryanvi"] ?: 0) + score
                    lower.contains("marathi") -> languageWeights["Marathi"] = (languageWeights["Marathi"] ?: 0) + score
                }
            }
        }

        val nowMs = System.currentTimeMillis()
        val daySeed = (nowMs / 86_400_000L).toInt()

        val scored = safeTracks
            .distinctBy { it.youtubeVideoId.ifBlank { it.id } }
            .map { track ->
                val artistKey = track.artist.trim().lowercase()
                val detectedLang = detectLanguage(track.title, track.artist, track.category)
                val detectedMood = detectMood(track.title, track.artist, track.category)

                var score = 0
                // SN8: Engagement scoring (replays, likes, offline saves, subscriptions)
                score += track.playCount.coerceAtMost(25) * 6
                if (track.isFavorite) score += 28
                if (track.isDownloaded) score += 8
                if (subscribedLower.any { sub -> sub.isNotBlank() && artistKey.contains(sub) }) score += 18

                // Official / original bonus (SN16)
                if (isOfficialOriginal(track.title, track.artist)) score += 10

                // Artist & related cluster affinity
                score += (historyArtistCounts[artistKey] ?: 0) * 4
                score += (artistAffinityScores[artistKey] ?: 0) * 3

                // Language & mood affinity (SN7)
                if (detectedLang != null) score += (languageWeights[detectedLang] ?: 0) * 3
                if (detectedMood != null) score += (moodWeights[detectedMood] ?: 0) * 3
                score += (categoryAffinityScores[track.category] ?: 0) * 2

                // SN8: Skip penalty for tracks abandoned within 10–15 seconds
                if (track.playCount <= 1 && track.durationSec > 45 && track.lastPositionSec in 1..15) {
                    score -= 22
                }

                // Session-fresh rotation jitter so every cold start & refresh rotates cover art & tracklist
                val rotationKey = daySeed * 31 + sessionSeed * 97
                val freshJitter = abs((track.id.hashCode() xor rotationKey)) % 34
                score += freshJitter

                track to score
            }
            .sortedByDescending { it.second }
            .map { it.first }

        return applyArtistVariety(scored, maxItems = maxItems, maxConsecutivePerArtist = 2)
    }

    /**
     * SN7–SN10: Generates a smart Mix playlist anchored to [seedTrack]'s exact language,
     * mood/emotion, and related artist cluster, rotating singers every 1–2 tracks.
     */
    fun generateSmartMixForTrack(
        seedTrack: TrackEntity,
        candidateTracks: List<TrackEntity>,
        playHistory: List<PlayHistoryEntity> = emptyList(),
        dislikedVideoIds: Set<String> = emptySet(),
        reportedVideoIds: Set<String> = emptySet(),
        subscribedChannels: Set<String> = emptySet(),
        artistAffinityScores: Map<String, Int> = emptyMap(),
        maxItems: Int = Int.MAX_VALUE
    ): List<TrackEntity> {
        val seedVid = seedTrack.youtubeVideoId.ifBlank { seedTrack.id }
        val seedLang = detectLanguage(seedTrack.title, seedTrack.artist, seedTrack.category)
        val seedMood = detectMood(seedTrack.title, seedTrack.artist, seedTrack.category)
        val seedArtistLower = seedTrack.artist.trim().lowercase()
        val seedCluster = RELATED_ARTIST_CLUSTERS.firstOrNull { cluster ->
            cluster.any { seedArtistLower.contains(it) }
        }
        val subscribedLower = subscribedChannels.map { it.trim().lowercase() }.toSet()
        val historyCountByArtist = playHistory.take(100)
            .map { it.artist.trim().lowercase() }
            .filter { it.isNotBlank() }
            .groupingBy { it }
            .eachCount()

        val scored = ContentSafetyFilter.filterTracks(candidateTracks)
            .distinctBy { it.youtubeVideoId.ifBlank { it.id } }
            .filterNot { candidate ->
                val cid = candidate.youtubeVideoId.ifBlank { candidate.id }
                cid == seedVid ||
                    candidate.id in reportedVideoIds ||
                    candidate.youtubeVideoId in reportedVideoIds ||
                    candidate.id in dislikedVideoIds ||
                    candidate.youtubeVideoId in dislikedVideoIds
            }
            .map { track ->
                val candLang = detectLanguage(track.title, track.artist, track.category)
                val candMood = detectMood(track.title, track.artist, track.category)
                val candArtist = track.artist.trim().lowercase()

                var score = 0

                // Language vibe match (strongest anchor)
                if (seedLang != null && candLang == seedLang) score += 45
                else if (seedLang != null && candLang != null && candLang != seedLang) score -= 18

                // Mood / emotion vibe match (sad->sad, energetic->energetic, etc.)
                if (seedMood != null && candMood == seedMood) score += 35

                // Same artist or related popular artist cluster (e.g., Khesari <-> Pawan Singh)
                val inSameCluster = seedCluster?.any { candArtist.contains(it) } == true
                when {
                    candArtist.isNotBlank() && candArtist == seedArtistLower -> score += 26
                    inSameCluster -> score += 30
                }

                // Category match
                if (seedTrack.category.isNotBlank() && track.category.equals(seedTrack.category, ignoreCase = true)) {
                    score += 15
                }

                // Local engagement signals (SN8)
                if (track.isFavorite) score += 22
                score += track.playCount.coerceAtMost(20) * 4
                score += (historyCountByArtist[candArtist] ?: 0) * 3
                score += (artistAffinityScores[candArtist] ?: 0) * 2
                if (subscribedLower.any { sub -> sub.isNotBlank() && candArtist.contains(sub) }) score += 14

                // Official / original bonus (SN16)
                if (isOfficialOriginal(track.title, track.artist)) score += 8

                // Skip penalty (10–15s skip)
                if (track.playCount <= 1 && track.durationSec > 45 && track.lastPositionSec in 1..15) {
                    score -= 28
                }

                track to score
            }
            .sortedByDescending { it.second }
            .map { it.first }

        return applyArtistVariety(
            ranked = scored,
            seedArtist = seedTrack.artist,
            maxItems = maxItems,
            maxConsecutivePerArtist = 1
        )
    }

    /**
     * SN10: Rotates related artists so the same singer never repeats endlessly in a row.
     */
    fun applyArtistVariety(
        ranked: List<TrackEntity>,
        seedArtist: String = "",
        maxItems: Int = Int.MAX_VALUE,
        maxConsecutivePerArtist: Int = 2
    ): List<TrackEntity> {
        if (ranked.size <= 2) return ranked.take(maxItems)
        val remaining = ranked.toMutableList()
        val targetCapacity = if (maxItems == Int.MAX_VALUE) ranked.size else maxItems.coerceAtMost(ranked.size)
        val result = ArrayList<TrackEntity>(targetCapacity)
        var lastArtist = seedArtist.trim().lowercase()
        var consecutiveCount = if (lastArtist.isNotBlank()) 1 else 0

        while (remaining.isNotEmpty() && result.size < targetCapacity) {
            val pickIndex = remaining.indexOfFirst { cand ->
                val artist = cand.artist.trim().lowercase()
                artist.isBlank() || artist != lastArtist || consecutiveCount < maxConsecutivePerArtist
            }.takeIf { it >= 0 } ?: 0

            val chosen = remaining.removeAt(pickIndex)
            val chosenArtist = chosen.artist.trim().lowercase()
            if (chosenArtist.isNotBlank() && chosenArtist == lastArtist) {
                consecutiveCount++
            } else {
                lastArtist = chosenArtist
                consecutiveCount = 1
            }
            result.add(chosen)
        }
        return result
    }

    fun resolveTrackVibeLabel(track: TrackEntity): String {
        val lang = detectLanguage(track.title, track.artist, track.category)
        val mood = detectMood(track.title, track.artist, track.category)
        return when {
            lang != null && mood != null -> "$lang • $mood Vibe Mix"
            lang != null -> "$lang Smart Radio Mix"
            mood != null -> "$mood Mood Mix"
            else -> "Smart Mood & Artist Mix"
        }
    }

    fun resolveMixSubtitle(
        mixTracks: List<TrackEntity>,
        playHistory: List<PlayHistoryEntity>
    ): String {
        val topArtist = playHistory
            .map { it.artist.trim() }
            .filter { it.isNotBlank() && !it.equals("YouTube Music", ignoreCase = true) }
            .groupingBy { it }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key

        val topLang = mixTracks
            .mapNotNull { detectLanguage(it.title, it.artist, it.category) }
            .groupingBy { it }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key

        return when {
            topArtist != null && topLang != null -> "Made for you • $topLang & $topArtist"
            topArtist != null -> "Made for you • $topArtist & more"
            topLang != null -> "Made for you • Fresh $topLang picks"
            else -> "Personalized daily blend from your listening habits"
        }
    }

    fun detectLanguage(title: String, artist: String, category: String): String? {
        val text = "$title $artist $category".lowercase()
        return when {
            BHOJPURI_KEYWORDS.any { text.contains(it) } -> "Bhojpuri"
            HARYANVI_KEYWORDS.any { text.contains(it) } -> "Haryanvi"
            PUNJABI_KEYWORDS.any { text.contains(it) } -> "Punjabi"
            MARATHI_KEYWORDS.any { text.contains(it) } -> "Marathi"
            HINDI_KEYWORDS.any { text.contains(it) } -> "Hindi"
            else -> null
        }
    }

    fun detectMood(title: String, artist: String, category: String): String? {
        val text = "$title $artist $category".lowercase()
        return when {
            MOVIE_KEYWORDS.any { text.contains(it) } -> "Movies"
            DEVOTIONAL_MOOD_KEYWORDS.any { text.contains(it) } -> "Devotional"
            SAD_MOOD_KEYWORDS.any { text.contains(it) } -> "Sad"
            ENERGETIC_MOOD_KEYWORDS.any { text.contains(it) } -> "Energetic"
            ROMANTIC_MOOD_KEYWORDS.any { text.contains(it) } -> "Romantic"
            else -> null
        }
    }

    fun isOfficialOriginal(title: String, artist: String): Boolean {
        val t = title.lowercase()
        val a = artist.lowercase()
        val hasOfficialSignal = t.contains("official") || a.contains("official") ||
            a.contains("t-series") || a.contains("yrf") || a.contains("zee music") ||
            a.contains("sony music") || a.contains("saregama") || a.contains("wave music") ||
            a.contains("tips") || a.contains("speed records") || a.contains("vevo")
        val looksLikeReupload = t.contains("slowed") || t.contains("reverb") ||
            t.contains("8d audio") || t.contains("whatsapp status") || t.contains("status video")
        return hasOfficialSignal && !looksLikeReupload
    }
}
