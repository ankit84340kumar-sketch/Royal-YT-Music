package com.royalyt.music.ui.state

import com.royalyt.music.data.local.ListeningEventEntity
import com.royalyt.music.data.local.TrackEntity
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object HomeFeedCatalogs {

    val homeCategories = listOf(
        "All",
        "Music",
        "Hindi",
        "Bhojpuri",
        "Tamil",
        "Videos",
        "Shorts",
        "Live",
        "Playlists",
        "Community",
        "DJ Mix",
        "Lo-fi",
        "Trending",
        "Podcasts",
        "Movies"
    )

    private val genericSafeModifiers = listOf(
        "official audio", "new release", "superhit", "latest hits", "HD",
        "jukebox", "nonstop", "melody", "classic", "evergreen",
        "trending", "viral", "acoustic", "full song", "playlist",
        "2025", "2024", "2023", "top hits", "collection",
        "special", "love songs", "sad songs", "party mix", "chartbuster"
    )

    private val bhojpuriSafeModifiers = listOf(
        "bhojpuri song", "bhojpuri hit", "bhojpuri official", "bhojpuri new",
        "bhojpuri dj", "bhojpuri sad", "bhojpuri romantic", "bhojpuri superhit",
        "bhojpuri nonstop", "bhojpuri arkestra", "bhojpuri lokgeet", "bhojpuri audio",
        "pawan singh bhojpuri", "khesari lal bhojpuri", "shilpi raj bhojpuri",
        "neelkamal singh bhojpuri", "ritesh pandey bhojpuri", "pramod premi bhojpuri",
        "arvind akela kallu bhojpuri", "ankush raja bhojpuri", "bhojpuri 2025", "bhojpuri 2024"
    )

    private val hindiSafeModifiers = listOf(
        "hindi song", "bollywood hit", "hindi official audio", "hindi romantic",
        "hindi sad song", "hindi party", "hindi unplugged", "hindi jukebox",
        "arijit singh hindi", "jubin nautiyal hindi", "shreya ghoshal hindi",
        "atif aslam hindi", "vishal mishra hindi", "90s hindi evergreen",
        "hindi indie", "hindi lo-fi", "hindi duet", "hindi chartbuster",
        "bollywood 2025", "bollywood 2024", "hindi melody", "hindi classic"
    )

    private val tamilSafeModifiers = listOf(
        "tamil song", "kollywood hit", "tamil official audio", "tamil melody",
        "tamil romantic", "tamil sad song", "tamil kuthu", "tamil jukebox",
        "anirudh tamil", "ar rahman tamil", "yuvan shankar raja tamil",
        "harris jayaraj tamil", "gv prakash tamil", "sid sriram tamil",
        "90s tamil ilaiyaraaja", "spb tamil evergreen", "tamil indie",
        "tamil mass bgm", "tamil 2025", "tamil 2024", "tamil gaana", "tamil unplugged"
    )

    fun isStrictLockedCategory(category: String): Boolean = when (category) {
        "Bhojpuri", "Hindi", "Tamil", "DJ Mix", "Lo-fi", "Podcasts", "Movies", "Live", "LIVE" -> true
        else -> false
    }

    private fun allQueryPoolsForCategory(category: String): List<Pair<String, String>> {
        val raw = when (category) {
            "Bhojpuri" -> listOf(
                "Top Bhojpuri Hit Songs Official Audio" to "Bhojpuri",
                "Latest Bhojpuri Trending Songs Pawan Singh Khesari Lal" to "Bhojpuri",
                "New Bhojpuri Superhit Songs Shilpi Raj Neelkamal" to "Bhojpuri",
                "Bhojpuri Romantic Melody Love Songs" to "Bhojpuri",
                "Bhojpuri Sad Dard Bhare Geet Official" to "Bhojpuri",
                "Bhojpuri DJ Remix Hit Songs Nonstop" to "Bhojpuri",
                "Bhojpuri Lokgeet & Folk Hits Official" to "Bhojpuri",
                "Khesari Lal Yadav Best Hit Songs Jukebox" to "Bhojpuri",
                "Pawan Singh Superhit Bhojpuri Songs Audio" to "Bhojpuri",
                "Ritesh Pandey & Pramod Premi Bhojpuri Hits" to "Bhojpuri",
                "Arvind Akela Kallu & Ankush Raja Bhojpuri Songs" to "Bhojpuri",
                "Bhojpuri Arkestra & Stage Dance Hits" to "Bhojpuri",
                "Evergreen Old Bhojpuri Classic Songs" to "Bhojpuri",
                "Bhojpuri Bewafai Sad Songs Collection" to "Bhojpuri",
                "Trending Magahi & Bhojpuri New Releases" to "Bhojpuri",
                "Bhojpuri Bhakti & Devi Geet Official" to "Bhojpuri"
            )
            "Hindi" -> listOf(
                "Top Hindi Trending Songs Official Audio" to "Hindi",
                "Latest Bollywood Romantic & Party Hit Songs" to "Hindi",
                "Arijit Singh Jubin Nautiyal Top Hindi Songs" to "Hindi",
                "Atif Aslam Shreya Ghoshal Classic Hindi Hits" to "Hindi",
                "New Hindi Indie & Bollywood Unplugged Songs" to "Hindi",
                "Top 20 Bollywood Chartbusters Jukebox" to "Hindi",
                "Heartbreak Sad Hindi Songs Collection" to "Hindi",
                "Vishal Mishra Darshan Raval Hindi Hits" to "Hindi",
                "Evergreen 90s Bollywood Love Songs" to "Hindi",
                "Classic Kumar Sanu Alka Yagnik Hindi Hits" to "Hindi",
                "Udit Narayan Sonu Nigam Romantic Hindi Songs" to "Hindi",
                "Late Night Hindi Acoustic Love Jukebox" to "Hindi",
                "New Bollywood Dance Party Hit Songs" to "Hindi",
                "Superhit Hindi Duet Love Story Songs" to "Hindi",
                "Trending Hindi Reels Viral Songs Official" to "Hindi",
                "Soulful Hindi Qawwali & Sufi Songs" to "Hindi"
            )
            "Tamil" -> listOf(
                "Latest Tamil Hit Songs Official Audio" to "Tamil",
                "Trending Kollywood Superhit Tamil Songs" to "Tamil",
                "Anirudh Ravichander Top Tamil Hit Songs" to "Tamil",
                "A R Rahman Evergreen Tamil Melody Songs" to "Tamil",
                "Yuvan Shankar Raja Best Tamil Songs Jukebox" to "Tamil",
                "Harris Jayaraj Classic Tamil Love Songs" to "Tamil",
                "Sid Sriram Soulful Tamil Romantic Songs" to "Tamil",
                "GV Prakash & D Imman Tamil Hit Songs" to "Tamil",
                "Ilaiyaraaja 80s 90s Evergreen Tamil Songs" to "Tamil",
                "SPB & Janaki Classic Tamil Duet Hits" to "Tamil",
                "Tamil Sad Heartbreak Love Failure Songs" to "Tamil",
                "Tamil Mass Kuthu Party Dance Songs" to "Tamil",
                "New Tamil Indie & Folk Viral Hits" to "Tamil",
                "Best Tamil Night Drive Melody Jukebox" to "Tamil",
                "Latest Tamil Movie Video Songs Official" to "Tamil",
                "Tamil Acoustic Unplugged Cover Songs" to "Tamil"
            )
            "Music" -> listOf(
                "Top Hindi Trending Songs Official Audio" to "Music",
                "Latest Bollywood Superhit Songs 2025" to "Music",
                "Top Punjabi Hit Songs Official Audio" to "Music",
                "Latest Tamil Hit Songs Official Audio" to "Music",
                "New Bhojpuri Hit Songs Official Audio" to "Music",
                "Global Top Pop Hits Official Audio" to "Music",
                "New Indian Pop Releases Official Audio" to "Music",
                "Romantic Acoustic Hits Jukebox" to "Music",
                "Trending Coke Studio Indie India" to "Music",
                "Viral South Indian Mass Hit Songs" to "Music",
                "Best Indian Hip Hop & Rap Hits" to "Music",
                "Viral Global Dance & Synth Pop Hits" to "Music"
            )
            "DJ Mix" -> listOf(
                "Hindi DJ Remix Nonstop Party Mix" to "DJ Mix",
                "Bollywood Bass Boosted Club DJ Mix" to "DJ Mix",
                "Punjabi Bhangra DJ Bass Mix Songs" to "DJ Mix",
                "Hard Bass Vibration DJ Remix Songs" to "DJ Mix",
                "Nonstop Festival EDM & Bollywood Mashup" to "DJ Mix",
                "Car Bass Test Extreme Remix Songs" to "DJ Mix",
                "Bhojpuri DJ Remix Nonstop Dance Mix" to "DJ Mix",
                "Tamil Kuthu DJ Bass Remix Mix" to "DJ Mix"
            )
            "Lo-fi" -> listOf(
                "Hindi Slowed Reverb Lo-Fi Chill Songs" to "Lo-fi",
                "Lo-Fi Beats Study Chill Concentration" to "Lo-fi",
                "Midnight Bollywood Lo-Fi Remix Jukebox" to "Lo-fi",
                "Rainy Night Indian Lofi Mix Slowed Reverb" to "Lo-fi",
                "Aesthetic Instrumental Chill Beats" to "Lo-fi",
                "Deep Focus Ambient Guitar & Lo-Fi Songs" to "Lo-fi",
                "Late Night Acoustic Slowed Reverb Mix" to "Lo-fi",
                "Tamil Melody Lo-Fi Slowed Reverb" to "Lo-fi"
            )
            "Live", "LIVE" -> listOf(
                "24/7 Lofi Chill Beats Live Radio Stream" to "Live",
                "Hindi Music 24/7 Live Radio Stream" to "Live",
                "Live Study & Ambient Focus Stream" to "Live",
                "Bollywood Classic 24/7 Live Stream" to "Live",
                "Tamil Melody 24/7 Live Radio Stream" to "Live"
            )
            "Videos" -> listOf(
                "Trending Full HD Music Videos India" to "Videos",
                "Latest Official Video Releases 2025" to "Videos",
                "Top Viral Video Songs HD" to "Videos",
                "New Bollywood Official Music Videos" to "Videos",
                "New Tamil Official Video Songs" to "Videos",
                "New Bhojpuri Official Video Songs" to "Videos"
            )
            "Shorts" -> listOf(
                "Viral Trending Music Shorts India" to "Shorts",
                "Best Song Clips YouTube Shorts" to "Shorts",
                "Short Acoustic Covers & Beats" to "Shorts",
                "Trending Music Status Shorts" to "Shorts"
            )
            "Playlists" -> listOf(
                "Nonstop Hindi Hits Full Jukebox Playlist" to "Playlists",
                "Best Driving Songs Full Playlist Audio" to "Playlists",
                "Relaxing Night Vibes Music Mix" to "Playlists",
                "Evergreen Love Songs Full Jukebox" to "Playlists",
                "Tamil Superhit Nonstop Jukebox Playlist" to "Playlists",
                "Bhojpuri Hit Songs Nonstop Jukebox" to "Playlists"
            )
            "Community" -> listOf(
                "Top Trending Music Artists Official Updates" to "Community",
                "New Music Releases Announcements India" to "Community"
            )
            "Trending" -> listOf(
                "Trending Music Videos India Today" to "Trending",
                "Top Viral YouTube Songs India" to "Trending",
                "Global Top Trending Songs Official" to "Trending",
                "Most Viewed Music Videos This Week" to "Trending",
                "Reels Viral Trending Songs India" to "Trending",
                "Top Charting New Releases Official" to "Trending",
                "Trending Songs YouTube Music India" to "Trending",
                "Top 50 Most Played Songs India" to "Trending"
            )
            "Podcasts" -> listOf(
                "Best Hindi Tech & Motivation Podcasts" to "Podcasts",
                "Popular Audio Podcasts India Full Episode" to "Podcasts",
                "English Science & Business Podcasts" to "Podcasts",
                "Top Mystery Storytelling Audio Podcasts Hindi" to "Podcasts",
                "Developer & Startup Founder Interview Podcast" to "Podcasts",
                "Indian History & Crime Audio Podcast" to "Podcasts"
            )
            "Movies" -> listOf(
                "Latest Hindi & South Indian Full Movies HD" to "Movies",
                "Bollywood Official Trailers & Soundtrack" to "Movies",
                "Superhit Action & Comedy Full Movies" to "Movies",
                "Hindi Dubbed South Blockbuster Full Movie" to "Movies",
                "Tamil Superhit Full Movies HD" to "Movies"
            )
            else -> listOf(
                "Latest Hindi Songs Official Audio" to "Hindi",
                "Trending Bollywood Superhit Songs" to "Hindi",
                "Romantic Hindi Love Songs Hits" to "Hindi",
                "New Bhojpuri Hit Songs Official" to "Bhojpuri",
                "Latest Tamil Hit Songs Official Audio" to "Tamil",
                "Top Punjabi Hit Songs Official Audio" to "Music",
                "Lo-Fi Chill Bollywood Beats" to "Lo-fi",
                "Fresh New Music Releases India" to "Music",
                "Heartbreak Sad Hindi Songs Collection" to "Hindi",
                "Arijit Singh Vishal Mishra Hits" to "Hindi",
                "Latest Bhojpuri Trending Songs Pawan Singh" to "Bhojpuri",
                "Anirudh Ravichander Tamil Hit Songs" to "Tamil",
                "Best Punjabi Drive Time Songs" to "Music",
                "English Pop Viral Hits Official" to "Music",
                "Trending Coke Studio Indie India" to "Music",
                "Top Bhojpuri Melody Romantic Songs" to "Bhojpuri",
                "Nonstop DJ Bass Party Remix" to "DJ Mix",
                "Evergreen 90s Bollywood Love Songs" to "Hindi",
                "A R Rahman Evergreen Tamil Melody" to "Tamil",
                "Viral South Indian Mass Hit Songs" to "Music",
                "Shilpi Raj Khesari Lal New Songs" to "Bhojpuri",
                "New Bollywood Dance Party Songs" to "Hindi",
                "Soulful Acoustic Unplugged Hindi" to "Lo-fi",
                "Top Trending Reels Songs India" to "Trending",
                "Late Night Romantic Hindi Jukebox" to "Hindi",
                "Haryanvi & Punjabi Chartbuster Hits" to "Music",
                "Yuvan Shankar Raja Tamil Hits" to "Tamil",
                "New Bhojpuri Sad Dard Bhare Geet" to "Bhojpuri",
                "Best Indian Hip Hop & Rap Hits" to "Music",
                "Viral Global Pop Dance Anthems" to "Music",
                "Classic Kumar Sanu Alka Yagnik Hits" to "Hindi",
                "Midnight Study Rain Lo-Fi Mix" to "Lo-fi"
            )
        }
        return raw.distinctBy { it.first }
    }

    private fun safeModifiersForCategory(category: String): List<String> = when (category) {
        "Bhojpuri" -> bhojpuriSafeModifiers
        "Hindi" -> hindiSafeModifiers
        "Tamil" -> tamilSafeModifiers
        else -> genericSafeModifiers
    }

    /**
     * Picks a fresh randomized set of queries STRICTLY locked inside [category].
     * Never mixes unrelated languages into Bhojpuri / Hindi / Tamil / strict categories.
     */
    fun queriesForCategory(
        category: String,
        refreshSeed: Int = 0,
        preferredCategoryScores: Map<String, Int> = emptyMap(),
        preferredArtistScores: Map<String, Int> = emptyMap(),
        excludeQueries: Set<String> = emptySet()
    ): List<Pair<String, String>> {
        val fullPool = allQueryPoolsForCategory(category)
        val rng = java.util.Random((refreshSeed.toLong() * 31_337L) xor System.nanoTime())
        val unshown = fullPool.filterNot { it.first in excludeQueries }.ifEmpty { fullPool }
        val shuffled = (unshown.shuffled(rng) + fullPool.filter { it.first in excludeQueries }.shuffled(rng))
            .distinctBy { it.first }

        // Only personalize on broad "All" / "Music" feeds — NEVER pollute locked languages (Bhojpuri/Hindi/Tamil)
        val personalized = if ((category == "All" || category == "Music") && preferredArtistScores.isNotEmpty()) {
            val topCat = preferredCategoryScores.entries
                .filter { !it.key.equals("All", true) && !it.key.equals("LIVE", true) }
                .maxByOrNull { it.value }
                ?.key
            val topArtist = preferredArtistScores.entries
                .maxByOrNull { it.value }
                ?.key
            buildList {
                if (!topArtist.isNullOrBlank()) {
                    val artistVariants = listOf(
                        "$topArtist Latest Hits Official",
                        "$topArtist Romantic & Best Songs",
                        "$topArtist Top Mix Audio"
                    )
                    add(artistVariants[rng.nextInt(artistVariants.size)] to (topCat ?: "For You"))
                }
            }
        } else {
            emptyList()
        }

        val targetCount = if (category == "All") 5 else 4
        return (personalized + shuffled).distinctBy { it.first }.take(targetCount)
    }

    /**
     * Generates an endless sequence of unique, category-locked query variants for infinite scroll.
     * Strictly guarantees Bhojpuri stays Bhojpuri, Hindi stays Hindi, Tamil stays Tamil, etc.
     */
    fun nextPaginationQueryForCategory(
        category: String,
        rotationIndex: Int,
        seed: Int
    ): Pair<String, String> {
        val pool = allQueryPoolsForCategory(category)
        val modifiers = safeModifiersForCategory(category)
        val safeIdx = kotlin.math.abs(rotationIndex)
        val base = pool[(safeIdx + kotlin.math.abs(seed)) % pool.size]
        val modifierCycle = safeIdx / pool.size
        val query = if (modifierCycle == 0) {
            base.first
        } else {
            val mod = modifiers[(safeIdx + kotlin.math.abs(seed / 3)) % modifiers.size]
            if (base.first.contains(mod, ignoreCase = true)) {
                "${base.first} vol ${modifierCycle + 1}"
            } else {
                "${base.first} $mod"
            }
        }
        return query to base.second
    }

    fun formatDuration(seconds: Int): String {
        if (seconds == 0) return "LIVE"
        if (seconds < 0) return ""
        val hrs = seconds / 3600
        val mins = (seconds % 3600) / 60
        val secs = seconds % 60
        return if (hrs > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hrs, mins, secs)
        } else {
            String.format(Locale.US, "%d:%02d", mins, secs)
        }
    }

    /**
     * SN1–SN3: Formats duration badges honestly:
     * - Active live streams -> "LIVE"
     * - Unknown non-live duration (<= 0) -> "" (hide badge until ExoPlayer reads real metadata)
     * - >= 1 hour -> H:MM:SS
     * - < 1 hour -> M:SS
     */
    fun formatDurationBadge(seconds: Int, isLive: Boolean): String {
        if (isLive) return "LIVE"
        if (seconds <= 0) return ""
        val hrs = seconds / 3600
        val mins = (seconds % 3600) / 60
        val secs = seconds % 60
        return if (hrs > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hrs, mins, secs)
        } else {
            String.format(Locale.US, "%d:%02d", mins, secs)
        }
    }

    fun formatMillis(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L).toInt()
        val hrs = totalSec / 3600
        val mins = (totalSec % 3600) / 60
        val secs = totalSec % 60
        return if (hrs > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hrs, mins, secs)
        } else {
            String.format(Locale.US, "%d:%02d", mins, secs)
        }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 MB"
        val mb = bytes.toDouble() / (1024.0 * 1024.0)
        return when {
            mb >= 1024.0 -> String.format(Locale.US, "%.2f GB", mb / 1024.0)
            mb >= 10.0 -> String.format(Locale.US, "%.1f MB", mb)
            mb >= 0.1 -> String.format(Locale.US, "%.2f MB", mb)
            else -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
        }
    }

    fun formatStorageBytesExact(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val kb = bytes.toDouble() / 1024.0
        val mb = kb / 1024.0
        val gb = mb / 1024.0
        return when {
            gb >= 1.0 -> String.format(Locale.US, "%.2f GB", gb)
            mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
            kb >= 1.0 -> String.format(Locale.US, "%.0f KB", kb)
            else -> "$bytes B"
        }
    }

    fun formatRelativeTime(timestampMs: Long): String {
        if (timestampMs <= 0L) return ""
        val diff = (System.currentTimeMillis() - timestampMs).coerceAtLeast(0L)
        val mins = diff / 60_000L
        val hours = diff / 3_600_000L
        val days = diff / 86_400_000L
        return when {
            mins < 1 -> "Just now"
            mins < 60 -> "${mins}m ago"
            hours < 24 -> "${hours}h ago"
            days < 7 -> "${days}d ago"
            else -> SimpleDateFormat("MMM d", Locale.US).format(Date(timestampMs))
        }
    }

    fun formatFriendlyHistoryTimestamp(timestampMs: Long): String {
        if (timestampMs <= 0L) return ""
        val targetCal = Calendar.getInstance().apply { timeInMillis = timestampMs }
        val todayCal = Calendar.getInstance()
        val yesterdayCal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
        val timeText = SimpleDateFormat("h:mm a", Locale.US).format(Date(timestampMs))
        val isSameDay = targetCal.get(Calendar.YEAR) == todayCal.get(Calendar.YEAR) &&
            targetCal.get(Calendar.DAY_OF_YEAR) == todayCal.get(Calendar.DAY_OF_YEAR)
        val isYesterday = targetCal.get(Calendar.YEAR) == yesterdayCal.get(Calendar.YEAR) &&
            targetCal.get(Calendar.DAY_OF_YEAR) == yesterdayCal.get(Calendar.DAY_OF_YEAR)
        return when {
            isSameDay -> "Today, $timeText"
            isYesterday -> "Yesterday, $timeText"
            else -> "${SimpleDateFormat("MMM d", Locale.US).format(Date(timestampMs))}, $timeText"
        }
    }
}

object StatsAggregator {
    fun buildSummary(
        events: List<ListeningEventEntity>,
        trackLookup: Map<String, TrackEntity>
    ): ListeningStatsSummary {
        if (events.isEmpty()) return ListeningStatsSummary()

        val totalSec = events.sumOf { it.durationPlayedSec.coerceAtLeast(0) }
        val artistMinutes = LinkedHashMap<String, Int>()
        val trackPlays = LinkedHashMap<String, Pair<TrackEntity, Int>>()

        events.forEach { ev ->
            val artist = ev.artist.trim().ifBlank { "YouTube Creator" }
            artistMinutes[artist] = (artistMinutes[artist] ?: 0) + ev.durationPlayedSec

            val track = trackLookup[ev.trackId] ?: TrackEntity(
                id = ev.trackId,
                youtubeVideoId = ev.youtubeVideoId,
                title = ev.title,
                artist = artist,
                album = "",
                durationSec = ev.durationPlayedSec,
                thumbnailUrl = ev.thumbnailUrl,
                remoteAudioUrl = if (ev.youtubeVideoId.isNotBlank()) "yt_stream://${ev.youtubeVideoId}" else ""
            )
            val prevCount = trackPlays[ev.trackId]?.second ?: 0
            trackPlays[ev.trackId] = track to (prevCount + 1)
        }

        val dayFormat = SimpleDateFormat("EEE", Locale.US)
        val cal = Calendar.getInstance()
        val dailyMap = LinkedHashMap<String, Int>()
        for (offset in 6 downTo 0) {
            val c = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -offset) }
            dailyMap[dayFormat.format(c.time)] = 0
        }
        val sevenDaysAgoMs = System.currentTimeMillis() - (7L * 86_400_000L)
        events.filter { it.playedAt >= sevenDaysAgoMs }.forEach { ev ->
            cal.timeInMillis = ev.playedAt
            val label = dayFormat.format(cal.time)
            if (dailyMap.containsKey(label)) {
                dailyMap[label] = (dailyMap[label] ?: 0) + ev.durationPlayedSec
            }
        }

        return ListeningStatsSummary(
            totalMinutesPlayed = (totalSec / 60).coerceAtLeast(if (totalSec > 0) 1 else 0),
            totalPlays = events.size,
            topArtists = artistMinutes.entries
                .sortedByDescending { it.value }
                .take(5)
                .map { it.key to (it.value / 60).coerceAtLeast(1) },
            topTracks = trackPlays.values
                .sortedByDescending { it.second }
                .take(5),
            dailyMinutesLast7Days = dailyMap.entries.map { it.key to (it.value / 60) }
        )
    }
}
