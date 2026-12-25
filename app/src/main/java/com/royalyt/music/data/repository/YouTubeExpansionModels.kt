package com.royalyt.music.data.repository

import com.royalyt.music.data.local.*
import com.royalyt.music.data.remote.*
import com.royalyt.music.data.repository.*
import com.royalyt.music.util.network.ContentSafetyFilter
import com.royalyt.music.util.network.NetworkMonitor
import com.royalyt.music.util.permissions.NotificationChannelManager

/**
 * SN-25: YouTube-style Search Result Type Filters.
 */
enum class SearchFilterType(val label: String) {
    ALL("All"),
    AUDIO("Audio"),
    VIDEOS("Videos"),
    SHORTS("Shorts"),
    LIVE("Live"),
    PLAYLISTS("Playlists"),
    CHANNELS("Channels")
}

enum class SearchDurationFilter(val label: String) {
    ANY("Any Length"),
    SHORT("Under 4 min"),
    LONG("Over 20 min")
}

/**
 * SN-16: Native YouTube Channel Profile Tabs.
 */
enum class ChannelProfileTab(val label: String) {
    HOME("Home"),
    POPULAR("Popular"),
    VIDEOS("Videos"),
    SHORTS("Shorts"),
    LIVE("Live"),
    PLAYLISTS("Playlists"),
    POSTS("Community"),
    ABOUT("About")
}

/**
 * SN-23: Dedicated Explore & Trending Hub Tabs.
 */
enum class ExploreTrendingTab(val label: String, val searchQuery: String) {
    NOW_TRENDING("Now Trending", "Trending India videos songs today"),
    MUSIC("Music", "Top Trending Music Videos Official Audio India"),
    MOVIES("Movies", "Latest Full Movies Hindi South Indian HD"),
    LIVE("Live", "24/7 Live Classes News Music Radio Stream"),
    STUDY("Study & Tech", "Complete Course Lecture Tutorial Coding UPSC JEE NEET"),
    GAMING("Gaming", "Top Gaming Live Stream Gameplay India")
}

/**
 * SN-10 & SN-12: Structured parser for any YouTube URL (watch, shorts, live, youtu.be, playlist, channel).
 */
sealed class ParsedYouTubeLink {
    data class Video(
        val videoId: String,
        val isShort: Boolean = false,
        val isLive: Boolean = false
    ) : ParsedYouTubeLink()

    data class Playlist(
        val playlistId: String,
        val rawUrl: String
    ) : ParsedYouTubeLink()

    data class Channel(
        val channelHandleOrName: String
    ) : ParsedYouTubeLink()
}

object YouTubeLinkParser {
    private val videoIdPattern = Regex(
        """(?:youtube\.com/watch\?[^#\s]*v=|youtu\.be/|youtube\.com/shorts/|youtube\.com/live/|youtube\.com/embed/|music\.youtube\.com/watch\?[^#\s]*v=)([A-Za-z0-9_-]{11})""",
        RegexOption.IGNORE_CASE
    )
    private val playlistPattern = Regex(
        """[?&]list=([A-Za-z0-9_-]{10,})""",
        RegexOption.IGNORE_CASE
    )
    private val channelPattern = Regex(
        """youtube\.com/(?:@([A-Za-z0-9._-]+)|c/([A-Za-z0-9._-]+)|channel/([A-Za-z0-9_-]+)|user/([A-Za-z0-9._-]+))""",
        RegexOption.IGNORE_CASE
    )
    private val bareVideoIdPattern = Regex("""^[A-Za-z0-9_-]{11}$""")

    fun parse(rawInput: String): ParsedYouTubeLink? {
        val text = rawInput.trim()
        if (text.isEmpty()) return null

        // Check bare 11-char videoId
        if (bareVideoIdPattern.matches(text)) {
            return ParsedYouTubeLink.Video(videoId = text)
        }

        // Check pure playlist URL (when no videoId is present, or explicitly /playlist)
        val playlistMatch = playlistPattern.find(text)
        val videoMatch = videoIdPattern.find(text)
        if (playlistMatch != null && (text.contains("/playlist", ignoreCase = true) || videoMatch == null)) {
            return ParsedYouTubeLink.Playlist(
                playlistId = playlistMatch.groupValues[1],
                rawUrl = text
            )
        }

        if (videoMatch != null) {
            val vid = videoMatch.groupValues[1]
            val isShort = text.contains("/shorts/", ignoreCase = true)
            val isLive = text.contains("/live/", ignoreCase = true)
            return ParsedYouTubeLink.Video(
                videoId = vid,
                isShort = isShort,
                isLive = isLive
            )
        }

        val chanMatch = channelPattern.find(text)
        if (chanMatch != null) {
            val handle = (1..4).firstNotNullOfOrNull { idx ->
                chanMatch.groupValues.getOrNull(idx)?.takeIf { it.isNotBlank() }
            }
            if (!handle.isNullOrBlank()) {
                return ParsedYouTubeLink.Channel(channelHandleOrName = handle)
            }
        }

        return null
    }
}

/**
 * SN-19: Clickable timestamp chapter marker parsed from YouTube descriptions (e.g. "01:24 Chorus", "1:05:10 Chapter 4").
 */
data class VideoChapterMarker(
    val timestampSec: Int,
    val timestampLabel: String,
    val title: String
)

object VideoChapterParser {
    private val linePattern = Regex("""(?m)^\s*(?:(\d{1,2}):)?(\d{1,2}):(\d{2})\s*[-–—|:.]?\s*(.+)$""")

    fun extractChapters(description: String): List<VideoChapterMarker> {
        if (description.isBlank()) return emptyList()
        val results = mutableListOf<VideoChapterMarker>()
        val seenSec = HashSet<Int>()
        for (match in linePattern.findAll(description)) {
            val hours = match.groupValues[1].toIntOrNull() ?: 0
            val mins = match.groupValues[2].toIntOrNull() ?: 0
            val secs = match.groupValues[3].toIntOrNull() ?: 0
            if (secs >= 60 || (hours > 0 && mins >= 60)) continue
            val totalSec = hours * 3600 + mins * 60 + secs
            val rawLabel = if (hours > 0) {
                String.format(java.util.Locale.US, "%d:%02d:%02d", hours, mins, secs)
            } else {
                String.format(java.util.Locale.US, "%d:%02d", mins, secs)
            }
            val title = match.groupValues[4].trim().take(80)
            if (title.isNotBlank() && seenSec.add(totalSec)) {
                results.add(
                    VideoChapterMarker(
                        timestampSec = totalSec,
                        timestampLabel = rawLabel,
                        title = title
                    )
                )
            }
            if (results.size >= 40) break
        }
        return results
    }
}

/**
 * SN-9: Verified Google & YouTube Account Profile (no fake or hardcoded accounts).
 */
data class GmailAccountProfile(
    val uid: String = "",
    val email: String = "",
    val displayName: String = "",
    val channelHandle: String = "",
    val photoUrl: String = "",
    val subscriberCountText: String = "Verified Google Account",
    val avatarColorHex: Long = 0xFFFF0033,
    val isFirebaseVerified: Boolean = false,
    val isWebSessionVerified: Boolean = false,
    val isSignedIn: Boolean = false
)

enum class CreatorVisibility(val label: String) {
    PUBLIC("Public"),
    UNLISTED("Unlisted"),
    PRIVATE("Private")
}

/**
 * Live YouTube Channel search result returned alongside videos when searching creators or channels.
 */
data class ChannelSearchResult(
    val channelId: String,
    val channelName: String,
    val handle: String = "",
    val avatarUrl: String = "",
    val subscriberCountText: String = "",
    val videoCountText: String = "",
    val description: String = "",
    val isVerified: Boolean = false
)

/**
 * SN-10 & SN-12: Community Post item displayed in Channel Community tab & Home/Subscriptions.
 */
data class CommunityPostItem(
    val id: String,
    val authorName: String,
    val authorHandle: String,
    val authorEmail: String = "",
    val timeAgoText: String,
    val contentText: String,
    val imageUrl: String = "",
    val imageUrls: List<String> = if (imageUrl.isNotBlank()) listOf(imageUrl) else emptyList(),
    val hashtags: List<String> = emptyList(),
    val visibility: CreatorVisibility = CreatorVisibility.PUBLIC,
    val pollOptions: List<String> = emptyList(),
    val pollVoteCounts: List<Int> = if (pollOptions.isNotEmpty()) {
        pollOptions.map { 0 }
    } else {
        emptyList()
    },
    val selectedPollOptionIndex: Int? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
    val likeCount: Int = 0,
    val isLiked: Boolean = false,
    val commentCount: Int = 0
)

/**
 * SN-11 & SN-44: Interactive user-authored comments & replies with Top/Newest sorting.
 */
enum class CommentSortMode(val label: String) {
    TOP("Top"),
    NEWEST("Newest")
}

data class UserPostedComment(
    val id: String,
    val videoId: String,
    val authorName: String,
    val authorEmail: String,
    val text: String,
    val createdAtMs: Long = System.currentTimeMillis(),
    val likeCount: Int = 1,
    val isLiked: Boolean = true,
    val parentCommentId: String? = null
)

/**
 * SN-5: Top Header Notification Bell item.
 */
data class AppNotificationItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val timeAgo: String,
    val channelName: String,
    val videoId: String? = null,
    val isUnread: Boolean = true
)

/**
 * SN-17: Subscribe Notification Bell Level options (All, Personalized, None).
 */
enum class ChannelNotificationLevel(val label: String) {
    ALL("All"),
    PERSONALIZED("Personalized"),
    NONE("None")
}

/**
 * SN-37: Reversible "Not Interested" / "Don't Recommend Channel" action for Undo support.
 */
sealed class UndoDismissAction {
    data class HiddenTrack(val track: TrackEntity) : UndoDismissAction()
    data class HiddenChannel(val channelName: String) : UndoDismissAction()
}

