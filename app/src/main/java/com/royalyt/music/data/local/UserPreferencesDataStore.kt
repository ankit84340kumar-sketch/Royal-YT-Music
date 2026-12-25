package com.royalyt.music.data.local

import android.content.Context
import android.os.Build
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.royalyt.music.data.repository.CommunityPostItem
import com.royalyt.music.data.repository.CreatorVisibility
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

private val Context.userPrefsDataStore by preferencesDataStore(name = "royal_yt_user_prefs")

enum class HybridEngineMode(val id: String, val title: String, val subtitle: String) {
    NATIVE_FIRST(
        id = "NATIVE_FIRST",
        title = "Native Media3 ExoPlayer",
        subtitle = "100% Native Android streaming engine with adaptive caching and offline downloads"
    );

    companion object {
        fun fromId(@Suppress("UNUSED_PARAMETER") id: String?): HybridEngineMode = NATIVE_FIRST
    }
}

enum class ActivePlaybackEngine(val badgeLabel: String) {
    ENGINE_A_NATIVE("Native Media3")
}

enum class AppearanceMode(val id: String, val label: String) {
    LIGHT("LIGHT", "Crisp White (Default)"),
    DARK("DARK", "AMOLED Dark"),
    SYSTEM("SYSTEM", "Follow System Theme");

    companion object {
        fun fromId(id: String?): AppearanceMode = when (id?.uppercase()) {
            "DARK" -> DARK
            "SYSTEM" -> SYSTEM
            else -> LIGHT
        }
    }
}

enum class ThemeAccentColor(val id: String, val label: String) {
    BLUE("BLUE", "Royal Blue (Default)"),
    RED("RED", "Crimson Red"),
    PURPLE("PURPLE", "Neon Purple");

    companion object {
        fun fromId(id: String?): ThemeAccentColor = when (id?.uppercase()) {
            "RED" -> RED
            "PURPLE" -> PURPLE
            else -> BLUE
        }
    }
}

enum class VideoQualityPref(val id: String, val label: String, val subtitle: String) {
    AUTO("AUTO", "Auto (recommended)", "Adjusts automatically for smooth streaming"),
    HIGH("HIGH", "Higher picture quality", "Uses more data for sharper video"),
    DATA_SAVER("DATA_SAVER", "Data saver", "Lower resolution to reduce data usage");

    companion object {
        fun fromId(id: String?): VideoQualityPref = when (id?.uppercase()) {
            "HIGH" -> HIGH
            "DATA_SAVER" -> DATA_SAVER
            else -> AUTO
        }
    }
}

enum class BackgroundPlaybackMode(val id: String, val label: String) {
    ALWAYS_ON("ALWAYS_ON", "Always on"),
    HEADPHONES_OR_SPEAKERS("HEADPHONES_OR_SPEAKERS", "Headphones or external speakers"),
    OFF("OFF", "Off");

    companion object {
        fun fromId(id: String?): BackgroundPlaybackMode = when (id?.uppercase()) {
            "HEADPHONES_OR_SPEAKERS" -> HEADPHONES_OR_SPEAKERS
            "OFF" -> OFF
            else -> ALWAYS_ON
        }
    }
}

enum class PlayerMediaMode(val id: String, val label: String) {
    MP3("MP3", "Audio"),
    MP4("MP4", "Video");

    companion object {
        fun fromId(id: String?): PlayerMediaMode = when (id?.uppercase()) {
            "MP4" -> MP4
            else -> MP3
        }
    }
}

enum class AudioSoundStyle(
    val id: String,
    val label: String,
    val subtitle: String
) {
    CLEAN("CLEAN", "Normal", "Balanced studio output with crystal clarity"),
    LO_FI("LO_FI", "Lo-Fi Reverb", "Warm rolled-off highs & mellow chill atmosphere"),
    SLOW_MO("SLOW_MO", "Slow-Mo", "Smooth 0.85x tempo with deep warm reverb feel"),
    DJ_SONG("DJ_SONG", "Bass DJ", "Punchy club sub-bass & crisp dance energy"),
    IPHONE_CRISP("IPHONE_CRISP", "iPhone Crisp", "Bright crystal vocal presence & studio treble sparkle"),
    CUSTOM("CUSTOM", "Custom", "Your personalized Vocal & Bass mix");

    companion object {
        fun fromId(id: String?): AudioSoundStyle = when (id?.uppercase()) {
            "LO_FI" -> LO_FI
            "SLOW_MO" -> SLOW_MO
            "DJ_SONG" -> DJ_SONG
            "IPHONE_CRISP" -> IPHONE_CRISP
            "CUSTOM" -> CUSTOM
            else -> CLEAN
        }
    }
}

enum class DownloadFormatOption(
    val id: String,
    val label: String,
    val isVideo: Boolean,
    val badge: String,
    val targetBitrateOrHeight: Int
) {
    MP3_ULTRA_320("MP3_ULTRA_320", "Audio Studio (320 kbps)", false, "Audio 320k", 320),
    MP3_HIGH_256("MP3_HIGH_256", "Audio High (256 kbps)", false, "Audio 256k", 256),
    MP3_HIGH_160("MP3_HIGH_160", "Audio Recommended (160 kbps)", false, "Audio 160k", 160),
    MP3_STANDARD_128("MP3_STANDARD_128", "Audio Standard (128 kbps)", false, "Audio 128k", 128),
    MP3_SAVER_64("MP3_SAVER_64", "Audio Data Saver (64 kbps)", false, "Audio 64k", 64),
    MP4_1080P("MP4_1080P", "MP4 Video Full HD (1080p)", true, "1080p HD", 1080),
    MP4_720P("MP4_720P", "MP4 Video HD (720p)", true, "720p HD", 720),
    MP4_480P("MP4_480P", "MP4 Video Standard (480p)", true, "480p", 480),
    MP4_360P("MP4_360P", "MP4 Video Medium (360p)", true, "360p", 360),
    MP4_240P("MP4_240P", "MP4 Video Low Data (240p)", true, "240p", 240),
    MP4_144P("MP4_144P", "MP4 Video Ultra Saver (144p)", true, "144p", 144);

    fun estimateSizeBytes(durationSec: Int): Long {
        val safeSec = durationSec.takeIf { it > 0 } ?: 180
        val effectiveKbps = if (isVideo) {
            when (targetBitrateOrHeight) {
                1080 -> 3400
                720 -> 1950
                480 -> 1050
                360 -> 620
                240 -> 360
                else -> 210
            }
        } else {
            targetBitrateOrHeight.coerceIn(64, 320)
        }
        return ((effectiveKbps.toLong() * 1000L / 8L) * safeSec.toLong()).coerceAtLeast(512_000L)
    }

    fun formatEstimatedSize(durationSec: Int): String {
        val bytes = estimateSizeBytes(durationSec)
        val mb = bytes.toDouble() / (1024.0 * 1024.0)
        return if (mb >= 1024.0) {
            String.format(java.util.Locale.US, "~%.2f GB", mb / 1024.0)
        } else {
            String.format(java.util.Locale.US, "~%.1f MB", mb.coerceAtLeast(0.5))
        }
    }

    companion object {
        val mp3Options: List<DownloadFormatOption>
            get() = entries.filter { !it.isVideo }

        val mp4Options: List<DownloadFormatOption>
            get() = entries.filter { it.isVideo }

        fun fromId(id: String?): DownloadFormatOption = when (id?.uppercase()) {
            "MP3_ULTRA_320" -> MP3_ULTRA_320
            "MP3_HIGH_256" -> MP3_HIGH_256
            "MP3_HIGH_160" -> MP3_HIGH_160
            "MP3_STANDARD_128" -> MP3_STANDARD_128
            "MP3_SAVER_64" -> MP3_SAVER_64
            "MP4_1080P" -> MP4_1080P
            "MP4_720P" -> MP4_720P
            "MP4_480P" -> MP4_480P
            "MP4_360P" -> MP4_360P
            "MP4_240P" -> MP4_240P
            "MP4_144P" -> MP4_144P
            else -> MP3_HIGH_160
        }
    }
}

enum class CaptionSizeOption(val id: String, val label: String, val scalePercent: Int) {
    VERY_SMALL("VERY_SMALL", "Very small", 75),
    SMALL("SMALL", "Small", 90),
    NORMAL("NORMAL", "Normal", 100),
    LARGE("LARGE", "Large", 125),
    VERY_LARGE("VERY_LARGE", "Very large", 150);

    companion object {
        fun fromId(id: String?): CaptionSizeOption = when (id?.uppercase()) {
            "VERY_SMALL" -> VERY_SMALL
            "SMALL" -> SMALL
            "LARGE" -> LARGE
            "VERY_LARGE" -> VERY_LARGE
            else -> NORMAL
        }
    }
}

enum class CaptionPositionOption(val id: String, val label: String) {
    TOP("TOP", "Top"),
    MIDDLE("MIDDLE", "Middle"),
    BOTTOM("BOTTOM", "Bottom");

    companion object {
        fun fromId(id: String?): CaptionPositionOption = when (id?.uppercase()) {
            "TOP" -> TOP
            "MIDDLE" -> MIDDLE
            else -> BOTTOM
        }
    }
}

enum class AdaptiveQualityPolicy(val id: String, val label: String, val subtitle: String) {
    AUTO_ADAPTIVE(
        id = "AUTO_ADAPTIVE",
        label = "Auto Adaptive (Recommended)",
        subtitle = "High quality on Wi-Fi, 64 kbps Data Saver on metered mobile data"
    ),
    ALWAYS_DATA_SAVER(
        id = "ALWAYS_DATA_SAVER",
        label = "Always Data Saver",
        subtitle = "Conserve bandwidth with 64 kbps audio & lower resolution"
    ),
    ALWAYS_HIGH_QUALITY(
        id = "ALWAYS_HIGH_QUALITY",
        label = "Always High Quality",
        subtitle = "Maximum audio bitrate & HD video on Wi-Fi and mobile data"
    );

    companion object {
        fun fromId(id: String?): AdaptiveQualityPolicy = when (id?.uppercase()) {
            "ALWAYS_DATA_SAVER" -> ALWAYS_DATA_SAVER
            "ALWAYS_HIGH_QUALITY" -> ALWAYS_HIGH_QUALITY
            else -> AUTO_ADAPTIVE
        }
    }
}

object ActiveQualityPolicyHolder {
    @Volatile
    var policy: AdaptiveQualityPolicy = AdaptiveQualityPolicy.AUTO_ADAPTIVE
        private set

    @Volatile
    var audioOnlyOnMobileData: Boolean = false
        private set

    @Volatile
    var isWifi: Boolean = true
        private set

    @Volatile
    var isMeteredMobile: Boolean = false
        private set

    @Volatile
    var downstreamBandwidthKbps: Int = 20_000
        private set

    @Volatile
    var isSlowNetwork: Boolean = false
        private set

    @Volatile
    var downloadOverWifiOnly: Boolean = false
        private set

    @Volatile
    var alsoSaveToMediaStore: Boolean = true
        private set

    fun updatePolicy(newPolicy: AdaptiveQualityPolicy, audioOnlyOnMobile: Boolean) {
        policy = newPolicy
        audioOnlyOnMobileData = audioOnlyOnMobile
    }

    fun updateDownloadPolicies(wifiOnly: Boolean, saveToMediaStore: Boolean) {
        downloadOverWifiOnly = wifiOnly
        alsoSaveToMediaStore = saveToMediaStore
    }

    fun updateNetworkStatus(
        isWifi: Boolean,
        isMeteredMobile: Boolean,
        downstreamBandwidthKbps: Int = this.downstreamBandwidthKbps,
        isSlowNetwork: Boolean = this.isSlowNetwork
    ) {
        this.isWifi = isWifi
        this.isMeteredMobile = isMeteredMobile
        this.downstreamBandwidthKbps = downstreamBandwidthKbps
        this.isSlowNetwork = isSlowNetwork
    }

    fun resolveEffectiveAudioQuality(requested: AudioQuality): AudioQuality {
        return when (policy) {
            AdaptiveQualityPolicy.ALWAYS_DATA_SAVER -> AudioQuality.DATA_SAVER
            AdaptiveQualityPolicy.ALWAYS_HIGH_QUALITY -> AudioQuality.HIGH_QUALITY
            AdaptiveQualityPolicy.AUTO_ADAPTIVE -> {
                if (isSlowNetwork || (isMeteredMobile && !isWifi)) AudioQuality.DATA_SAVER else requested
            }
        }
    }

    fun resolveTargetBitrateKbps(requestedKbps: Int): Int {
        return when (policy) {
            AdaptiveQualityPolicy.ALWAYS_DATA_SAVER -> 64
            AdaptiveQualityPolicy.ALWAYS_HIGH_QUALITY -> requestedKbps.coerceAtLeast(160)
            AdaptiveQualityPolicy.AUTO_ADAPTIVE -> {
                if (isSlowNetwork || (isMeteredMobile && !isWifi)) 64 else requestedKbps
            }
        }
    }

    fun shouldForceAudioOnlyNow(): Boolean {
        return (audioOnlyOnMobileData && isMeteredMobile && !isWifi) ||
            (policy == AdaptiveQualityPolicy.AUTO_ADAPTIVE && isSlowNetwork)
    }

    fun shouldPreferAudioOnlyOnSlowNetworkNow(): Boolean {
        return policy != AdaptiveQualityPolicy.ALWAYS_HIGH_QUALITY &&
            (isSlowNetwork || (audioOnlyOnMobileData && isMeteredMobile && !isWifi))
    }
}

/**
 * Pure Native Session Manager (Zero android.webkit / Zero CookieManager).
 * Uses CookieVaultStorage & in-memory state cleanly.
 */
object YouTubeAuthSessionManager {

    const val CLEAN_CHROME_MOBILE_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/136.0.0.0 Mobile Safari/537.36"

    @Volatile
    var savedCookieHeader: String = ""
        private set

    @Volatile
    var isLoggedIn: Boolean = false
        private set

    private val detectedSoftwareOrEmulatorGpu: Boolean by lazy {
        val fields = listOf(
            Build.FINGERPRINT,
            Build.MODEL,
            Build.HARDWARE,
            Build.PRODUCT,
            Build.DEVICE,
            Build.BOARD,
            Build.MANUFACTURER,
            Build.BRAND
        ).joinToString(" ").lowercase()

        val markers = listOf(
            "generic", "emulator", "android sdk built for", "goldfish", "ranchu",
            "sdk_gphone", "sdk_x86", "sdk_arm", "google_sdk", "cutf", "cuttlefish",
            "vsoc", "virtio", "aosp_cf", "cf_x86", "cf_arm", "emu64", "vbox",
            "genymotion", "swiftshader", "qemu", "aosp_"
        )
        markers.any { fields.contains(it) }
    }

    fun isSoftwareOrEmulatorGpu(): Boolean = detectedSoftwareOrEmulatorGpu

    fun hasValidYouTubeAuthCookies(cookieStr: String?): Boolean {
        if (cookieStr.isNullOrBlank()) return false
        val names = parseCookieMap(cookieStr).keys
        return ("SID" in names && ("HSID" in names || "SSID" in names)) ||
            "SAPISID" in names ||
            "__Secure-3PAPISID" in names ||
            "__Secure-1PAPISID" in names ||
            "LOGIN_INFO" in names
    }

    fun updateSessionCookies(cookieStr: String) {
        val trimmed = cookieStr.trim()
        savedCookieHeader = trimmed
        isLoggedIn = hasValidYouTubeAuthCookies(trimmed)
    }

    fun syncFromSystemCookieManager(): String = savedCookieHeader

    fun clearSession() {
        savedCookieHeader = ""
        isLoggedIn = false
    }

    fun extractSapisid(cookieStr: String = savedCookieHeader): String? {
        val map = parseCookieMap(cookieStr)
        return map["SAPISID"]?.takeIf { it.isNotBlank() }
            ?: map["__Secure-3PAPISID"]?.takeIf { it.isNotBlank() }
            ?: map["__Secure-1PAPISID"]?.takeIf { it.isNotBlank() }
    }

    fun buildSapisidHashHeader(origin: String = "https://www.youtube.com"): String? {
        val sapisid = extractSapisid(savedCookieHeader) ?: return null
        val epochSec = System.currentTimeMillis() / 1000L
        val payload = "$epochSec $sapisid $origin"
        val sha1Hex = sha1Hex(payload)
        return "SAPISIDHASH ${epochSec}_$sha1Hex"
    }

    private fun parseCookieMap(cookieStr: String): Map<String, String> {
        if (cookieStr.isBlank()) return emptyMap()
        val map = LinkedHashMap<String, String>()
        cookieStr.split(";").forEach { part ->
            val idx = part.indexOf('=')
            if (idx > 0) {
                val key = part.substring(0, idx).trim()
                val value = part.substring(idx + 1).trim()
                if (key.isNotEmpty() && value.isNotEmpty()) {
                    map[key] = value
                }
            }
        }
        return map
    }

    private fun sha1Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(input.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            sb.append(String.format(java.util.Locale.US, "%02x", b))
        }
        return sb.toString()
    }
}

data class UserAppPrefs(
    val youtubeCookieHeader: String = "",
    val isYouTubeLoggedIn: Boolean = false,
    val hybridEngineMode: HybridEngineMode = HybridEngineMode.NATIVE_FIRST,
    val appearanceMode: AppearanceMode = AppearanceMode.LIGHT,
    val doubleTapSeekSeconds: Int = 15,
    val restrictedMode: Boolean = false,
    val breakReminderEnabled: Boolean = false,
    val breakReminderMinutes: Int = 60,
    val mobileQualityPref: VideoQualityPref = VideoQualityPref.AUTO,
    val wifiQualityPref: VideoQualityPref = VideoQualityPref.AUTO,
    val backgroundPlaybackMode: BackgroundPlaybackMode = BackgroundPlaybackMode.ALWAYS_ON,
    val defaultPlayerMode: PlayerMediaMode = PlayerMediaMode.MP3,
    val downloadFormat: DownloadFormatOption = DownloadFormatOption.MP3_HIGH_160,
    val downloadOverWifiOnly: Boolean = false,
    val alsoSaveToMediaStore: Boolean = true,
    val pauseWatchHistory: Boolean = false,
    val pauseSearchHistory: Boolean = false,
    val captionsEnabled: Boolean = false,
    val captionSize: CaptionSizeOption = CaptionSizeOption.NORMAL,
    val captionPosition: CaptionPositionOption = CaptionPositionOption.BOTTOM,
    val captionColorHex: Long = 0xFFFFFFFFL,
    val captionFontSizeSp: Float = 16f,
    val crossfadeSeconds: Int = 0,
    val sponsorBlockEnabled: Boolean = true,
    val sponsorBlockCategories: Set<String> = DEFAULT_SPONSOR_BLOCK_CATEGORIES,
    val adaptiveQualityPolicy: AdaptiveQualityPolicy = AdaptiveQualityPolicy.AUTO_ADAPTIVE,
    val audioOnlyOnMobileData: Boolean = false,
    val bluetoothAutoResumeEnabled: Boolean = true,
    val subscribedChannels: Set<String> = emptySet(),
    val dislikedVideoIds: Set<String> = emptySet(),
    val lastPlayedTrackId: String = "",
    val lastPlayedTrackTitle: String = "",
    val lastPlayedTrackArtist: String = "",
    val lastPlayedTrackThumb: String = "",
    val lastPlayedPositionMs: Long = 0L,
    val lastPlayedMediaMode: PlayerMediaMode = PlayerMediaMode.MP3,
    val lastQueueTracks: List<TrackEntity> = emptyList(),
    val lastPlaybackSpeed: Float = 1.0f,
    val hasCompletedGlassOnboarding: Boolean = true,
    val hasShownSmartPermissionSheet: Boolean = true,
    val biometricLockEnabled: Boolean = false,
    val verifiedWebEmail: String = "",
    val verifiedWebDisplayName: String = "",
    val verifiedWebHandle: String = "",
    val verifiedWebAvatarUrl: String = "",
    val guestCategoryAffinity: Map<String, Int> = emptyMap(),
    val guestRecentTopics: List<String> = emptyList(),
    val playWeightCategoryScores: Map<String, Int> = emptyMap(),
    val playWeightArtistScores: Map<String, Int> = emptyMap(),
    val playWeightTagScores: Map<String, Int> = emptyMap(),
    val persistedCreatorTracks: List<TrackEntity> = emptyList(),
    val persistedCreatorPosts: List<CommunityPostItem> = emptyList(),
    val pollVoteSelectionMap: Map<String, Int> = emptyMap(),
    val volumeBoostPercent: Int = 100,
    val toneVocalLevel: Int = 0,
    val musicBassLevel: Int = 0,
    val audioSoundStyle: AudioSoundStyle = AudioSoundStyle.CLEAN,
    val skipSilenceEnabled: Boolean = false,
    val themeAccentColor: ThemeAccentColor = ThemeAccentColor.BLUE,
    val reportedVideoIds: Set<String> = emptySet(),
    val lastBackupEpochMs: Long = 0L,
    val autoResumeAfterCall: Boolean = true,
    val pauseOnOtherAppAudio: Boolean = true,
    val playMusicDuringCall: Boolean = false,
    val playDuringCallAutoStop5Min: Boolean = true,
    val hasPromptedBatteryOptimization: Boolean = false,
    val recentlyShownHomeIds: List<String> = emptyList(),
    val lastHomeFeedSeed: Int = 0
) {
    companion object {
        val DEFAULT_SPONSOR_BLOCK_CATEGORIES = setOf(
            "sponsor",
            "selfpromo",
            "intro",
            "outro",
            "music_offtopic"
        )
    }
}

class UserPreferencesRepository(private val context: Context) {

    companion object {
        private val KEY_YT_AUTH_COOKIES = stringPreferencesKey("youtube_auth_cookies")
        private val KEY_HYBRID_ENGINE_MODE = stringPreferencesKey("hybrid_engine_mode")
        private val KEY_APPEARANCE_MODE = stringPreferencesKey("appearance_mode")
        private val KEY_DOUBLE_TAP_SEEK = intPreferencesKey("double_tap_seek_seconds")
        private val KEY_RESTRICTED_MODE = booleanPreferencesKey("restricted_mode")
        private val KEY_BREAK_REMINDER_ENABLED = booleanPreferencesKey("break_reminder_enabled")
        private val KEY_BREAK_REMINDER_MINUTES = intPreferencesKey("break_reminder_minutes")
        private val KEY_MOBILE_QUALITY = stringPreferencesKey("mobile_quality_pref")
        private val KEY_WIFI_QUALITY = stringPreferencesKey("wifi_quality_pref")
        private val KEY_BG_PLAYBACK_MODE = stringPreferencesKey("bg_playback_mode")
        private val KEY_DEFAULT_PLAYER_MODE = stringPreferencesKey("default_player_mode")
        private val KEY_DOWNLOAD_FORMAT = stringPreferencesKey("download_format")
        private val KEY_DOWNLOAD_WIFI_ONLY = booleanPreferencesKey("download_wifi_only")
        private val KEY_ALSO_SAVE_MEDIA_STORE = booleanPreferencesKey("also_save_to_mediastore")
        private val KEY_PAUSE_WATCH_HISTORY = booleanPreferencesKey("pause_watch_history")
        private val KEY_PAUSE_SEARCH_HISTORY = booleanPreferencesKey("pause_search_history")
        private val KEY_CAPTIONS_ENABLED = booleanPreferencesKey("captions_enabled")
        private val KEY_CAPTION_SIZE = stringPreferencesKey("caption_size")
        private val KEY_CAPTION_POSITION = stringPreferencesKey("caption_position")
        private val KEY_CAPTION_COLOR_HEX = longPreferencesKey("caption_color_hex")
        private val KEY_CAPTION_FONT_SIZE_SP = floatPreferencesKey("caption_font_size_sp")
        private val KEY_CROSSFADE_SECONDS = intPreferencesKey("crossfade_seconds")
        private val KEY_SPONSOR_BLOCK_ENABLED = booleanPreferencesKey("sponsor_block_enabled")
        private val KEY_SPONSOR_BLOCK_CATEGORIES = stringSetPreferencesKey("sponsor_block_categories")
        private val KEY_ADAPTIVE_QUALITY_POLICY = stringPreferencesKey("adaptive_quality_policy")
        private val KEY_AUDIO_ONLY_MOBILE_DATA = booleanPreferencesKey("audio_only_on_mobile_data")
        private val KEY_BLUETOOTH_AUTO_RESUME = booleanPreferencesKey("bluetooth_auto_resume_enabled")
        private val KEY_SUBSCRIBED_CHANNELS = stringSetPreferencesKey("subscribed_channels")
        private val KEY_DISLIKED_VIDEO_IDS = stringSetPreferencesKey("disliked_video_ids")
        private val KEY_LAST_TRACK_ID = stringPreferencesKey("last_played_track_id")
        private val KEY_LAST_TRACK_TITLE = stringPreferencesKey("last_played_track_title")
        private val KEY_LAST_TRACK_ARTIST = stringPreferencesKey("last_played_track_artist")
        private val KEY_LAST_TRACK_THUMB = stringPreferencesKey("last_played_track_thumb")
        private val KEY_LAST_POSITION_MS = longPreferencesKey("last_played_position_ms")
        private val KEY_LAST_MEDIA_MODE = stringPreferencesKey("last_played_media_mode")
        private val KEY_LAST_QUEUE_JSON = stringPreferencesKey("last_played_queue_json")
        private val KEY_LAST_PLAYBACK_SPEED = floatPreferencesKey("last_playback_speed")
        private val KEY_COMPLETED_GLASS_ONBOARDING = booleanPreferencesKey("completed_glass_onboarding")
        private val KEY_SHOWN_PERMISSION_SHEET = booleanPreferencesKey("shown_smart_permission_sheet")
        private val KEY_BIOMETRIC_LOCK_ENABLED = booleanPreferencesKey("biometric_lock_enabled")
        private val KEY_VERIFIED_WEB_EMAIL = stringPreferencesKey("verified_web_email")
        private val KEY_VERIFIED_WEB_NAME = stringPreferencesKey("verified_web_display_name")
        private val KEY_VERIFIED_WEB_HANDLE = stringPreferencesKey("verified_web_handle")
        private val KEY_VERIFIED_WEB_AVATAR = stringPreferencesKey("verified_web_avatar")
        private val KEY_GUEST_CATEGORY_AFFINITY = stringPreferencesKey("guest_category_affinity")
        private val KEY_GUEST_RECENT_TOPICS = stringPreferencesKey("guest_recent_topics")
        private val KEY_PLAY_WEIGHT_CATEGORIES = stringPreferencesKey("play_weight_category_scores")
        private val KEY_PLAY_WEIGHT_ARTISTS = stringPreferencesKey("play_weight_artist_scores")
        private val KEY_PLAY_WEIGHT_TAGS = stringPreferencesKey("play_weight_tag_scores")
        private val KEY_CREATOR_TRACKS_JSON = stringPreferencesKey("creator_uploaded_tracks_json")
        private val KEY_CREATOR_POSTS_JSON = stringPreferencesKey("creator_community_posts_json")
        private val KEY_POLL_VOTES_JSON = stringPreferencesKey("community_poll_votes_json")
        private val KEY_VOLUME_BOOST_PERCENT = intPreferencesKey("ios_volume_boost_percent")
        private val KEY_TONE_VOCAL_LEVEL = intPreferencesKey("ios_tone_vocal_level")
        private val KEY_MUSIC_BASS_LEVEL = intPreferencesKey("ios_music_bass_level")
        private val KEY_AUDIO_SOUND_STYLE = stringPreferencesKey("ios_audio_sound_style")
        private val KEY_SKIP_SILENCE_ENABLED = booleanPreferencesKey("skip_silence_enabled")
        private val KEY_THEME_ACCENT_COLOR = stringPreferencesKey("theme_accent_color")
        private val KEY_REPORTED_VIDEO_IDS = stringSetPreferencesKey("reported_video_ids")
        private val KEY_LAST_BACKUP_AT_MS = longPreferencesKey("last_backup_epoch_ms")
        private val KEY_AUTO_RESUME_AFTER_CALL = booleanPreferencesKey("auto_resume_after_call")
        private val KEY_PAUSE_ON_OTHER_APP_AUDIO = booleanPreferencesKey("pause_on_other_app_audio")
        private val KEY_PLAY_MUSIC_DURING_CALL = booleanPreferencesKey("play_music_during_call")
        private val KEY_PLAY_DURING_CALL_AUTO_STOP_5M = booleanPreferencesKey("play_during_call_auto_stop_5m")
        private val KEY_PROMPTED_BATTERY_OPT = booleanPreferencesKey("prompted_battery_optimization")
        private val KEY_RECENTLY_SHOWN_HOME_IDS = stringPreferencesKey("recently_shown_home_video_ids")
        private val KEY_LAST_HOME_FEED_SEED = intPreferencesKey("last_home_feed_seed")
    }

    private val cookieVault = CookieVaultStorage(context)
    private val cookieVaultVersion = MutableStateFlow(0L)
    private val migrationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var legacyMigrationScheduled = false

    val userPrefsFlow: Flow<UserAppPrefs> = combine(
        context.userPrefsDataStore.data,
        cookieVaultVersion
    ) { prefs, _ ->
        val legacyPlainCookies = prefs[KEY_YT_AUTH_COOKIES].orEmpty().trim()
        if (legacyPlainCookies.isNotBlank()) {
            cookieVault.saveCookieHeader(legacyPlainCookies)
            if (!legacyMigrationScheduled) {
                legacyMigrationScheduled = true
                migrationScope.launch {
                    runCatching {
                        context.userPrefsDataStore.edit { mutable ->
                            mutable.remove(KEY_YT_AUTH_COOKIES)
                        }
                    }
                }
            }
        }
        val cookies = cookieVault.readCookieHeader().ifBlank { legacyPlainCookies }
        if (cookies.isNotBlank()) {
            YouTubeAuthSessionManager.updateSessionCookies(cookies)
        }
        val loggedIn = YouTubeAuthSessionManager.hasValidYouTubeAuthCookies(cookies)
        val appearanceMode = AppearanceMode.fromId(prefs[KEY_APPEARANCE_MODE])
        val adaptivePolicy = AdaptiveQualityPolicy.fromId(prefs[KEY_ADAPTIVE_QUALITY_POLICY])
        val audioOnlyMobile = prefs[KEY_AUDIO_ONLY_MOBILE_DATA] ?: false
        val wifiOnly = prefs[KEY_DOWNLOAD_WIFI_ONLY] ?: false
        val saveToMediaStore = prefs[KEY_ALSO_SAVE_MEDIA_STORE] ?: true
        ActiveQualityPolicyHolder.updatePolicy(adaptivePolicy, audioOnlyMobile)
        ActiveQualityPolicyHolder.updateDownloadPolicies(wifiOnly, saveToMediaStore)

        UserAppPrefs(
            youtubeCookieHeader = cookies,
            isYouTubeLoggedIn = loggedIn,
            hybridEngineMode = HybridEngineMode.NATIVE_FIRST,
            appearanceMode = appearanceMode,
            doubleTapSeekSeconds = (prefs[KEY_DOUBLE_TAP_SEEK] ?: 15).coerceIn(5, 60),
            restrictedMode = prefs[KEY_RESTRICTED_MODE] ?: false,
            breakReminderEnabled = prefs[KEY_BREAK_REMINDER_ENABLED] ?: false,
            breakReminderMinutes = (prefs[KEY_BREAK_REMINDER_MINUTES] ?: 60).coerceIn(15, 180),
            mobileQualityPref = VideoQualityPref.fromId(prefs[KEY_MOBILE_QUALITY]),
            wifiQualityPref = VideoQualityPref.fromId(prefs[KEY_WIFI_QUALITY]),
            backgroundPlaybackMode = BackgroundPlaybackMode.fromId(prefs[KEY_BG_PLAYBACK_MODE]),
            defaultPlayerMode = PlayerMediaMode.fromId(prefs[KEY_DEFAULT_PLAYER_MODE]),
            downloadFormat = DownloadFormatOption.fromId(prefs[KEY_DOWNLOAD_FORMAT]),
            downloadOverWifiOnly = wifiOnly,
            alsoSaveToMediaStore = saveToMediaStore,
            pauseWatchHistory = prefs[KEY_PAUSE_WATCH_HISTORY] ?: false,
            pauseSearchHistory = prefs[KEY_PAUSE_SEARCH_HISTORY] ?: false,
            captionsEnabled = prefs[KEY_CAPTIONS_ENABLED] ?: false,
            captionSize = CaptionSizeOption.fromId(prefs[KEY_CAPTION_SIZE]),
            captionPosition = CaptionPositionOption.fromId(prefs[KEY_CAPTION_POSITION]),
            captionColorHex = prefs[KEY_CAPTION_COLOR_HEX] ?: 0xFFFFFFFFL,
            captionFontSizeSp = (prefs[KEY_CAPTION_FONT_SIZE_SP] ?: 16f).coerceIn(11f, 26f),
            crossfadeSeconds = (prefs[KEY_CROSSFADE_SECONDS] ?: 0).coerceIn(0, 12),
            sponsorBlockEnabled = prefs[KEY_SPONSOR_BLOCK_ENABLED] ?: true,
            sponsorBlockCategories = prefs[KEY_SPONSOR_BLOCK_CATEGORIES]
                ?: UserAppPrefs.DEFAULT_SPONSOR_BLOCK_CATEGORIES,
            adaptiveQualityPolicy = adaptivePolicy,
            audioOnlyOnMobileData = audioOnlyMobile,
            bluetoothAutoResumeEnabled = prefs[KEY_BLUETOOTH_AUTO_RESUME] ?: true,
            subscribedChannels = prefs[KEY_SUBSCRIBED_CHANNELS] ?: emptySet(),
            dislikedVideoIds = prefs[KEY_DISLIKED_VIDEO_IDS] ?: emptySet(),
            lastPlayedTrackId = prefs[KEY_LAST_TRACK_ID].orEmpty(),
            lastPlayedTrackTitle = prefs[KEY_LAST_TRACK_TITLE].orEmpty(),
            lastPlayedTrackArtist = prefs[KEY_LAST_TRACK_ARTIST].orEmpty(),
            lastPlayedTrackThumb = prefs[KEY_LAST_TRACK_THUMB].orEmpty(),
            lastPlayedPositionMs = prefs[KEY_LAST_POSITION_MS] ?: 0L,
            lastPlayedMediaMode = PlayerMediaMode.fromId(prefs[KEY_LAST_MEDIA_MODE]),
            lastQueueTracks = parseTracksJson(prefs[KEY_LAST_QUEUE_JSON]),
            lastPlaybackSpeed = (prefs[KEY_LAST_PLAYBACK_SPEED] ?: 1.0f).coerceIn(0.5f, 2.0f),
            hasCompletedGlassOnboarding = prefs[KEY_COMPLETED_GLASS_ONBOARDING] ?: true,
            hasShownSmartPermissionSheet = prefs[KEY_SHOWN_PERMISSION_SHEET] ?: true,
            biometricLockEnabled = prefs[KEY_BIOMETRIC_LOCK_ENABLED] ?: false,
            verifiedWebEmail = prefs[KEY_VERIFIED_WEB_EMAIL].orEmpty(),
            verifiedWebDisplayName = prefs[KEY_VERIFIED_WEB_NAME].orEmpty(),
            verifiedWebHandle = prefs[KEY_VERIFIED_WEB_HANDLE].orEmpty(),
            verifiedWebAvatarUrl = prefs[KEY_VERIFIED_WEB_AVATAR].orEmpty(),
            guestCategoryAffinity = parseAffinityJson(prefs[KEY_GUEST_CATEGORY_AFFINITY]),
            guestRecentTopics = parseTopicsJson(prefs[KEY_GUEST_RECENT_TOPICS]),
            playWeightCategoryScores = parseAffinityJson(prefs[KEY_PLAY_WEIGHT_CATEGORIES]),
            playWeightArtistScores = parseAffinityJson(prefs[KEY_PLAY_WEIGHT_ARTISTS]),
            playWeightTagScores = parseAffinityJson(prefs[KEY_PLAY_WEIGHT_TAGS]),
            persistedCreatorTracks = parseTracksJson(prefs[KEY_CREATOR_TRACKS_JSON]),
            persistedCreatorPosts = parseCreatorPostsJson(prefs[KEY_CREATOR_POSTS_JSON]),
            pollVoteSelectionMap = parsePollVotesJson(prefs[KEY_POLL_VOTES_JSON]),
            volumeBoostPercent = (prefs[KEY_VOLUME_BOOST_PERCENT] ?: 100).coerceIn(0, 300),
            toneVocalLevel = (prefs[KEY_TONE_VOCAL_LEVEL] ?: 0).coerceIn(-10, 10),
            musicBassLevel = (prefs[KEY_MUSIC_BASS_LEVEL] ?: 0).coerceIn(-10, 10),
            audioSoundStyle = AudioSoundStyle.fromId(prefs[KEY_AUDIO_SOUND_STYLE]),
            skipSilenceEnabled = prefs[KEY_SKIP_SILENCE_ENABLED] ?: false,
            themeAccentColor = ThemeAccentColor.fromId(prefs[KEY_THEME_ACCENT_COLOR]),
            reportedVideoIds = prefs[KEY_REPORTED_VIDEO_IDS] ?: emptySet(),
            lastBackupEpochMs = prefs[KEY_LAST_BACKUP_AT_MS] ?: 0L,
            autoResumeAfterCall = prefs[KEY_AUTO_RESUME_AFTER_CALL] ?: true,
            pauseOnOtherAppAudio = prefs[KEY_PAUSE_ON_OTHER_APP_AUDIO] ?: true,
            playMusicDuringCall = prefs[KEY_PLAY_MUSIC_DURING_CALL] ?: false,
            playDuringCallAutoStop5Min = prefs[KEY_PLAY_DURING_CALL_AUTO_STOP_5M] ?: true,
            hasPromptedBatteryOptimization = prefs[KEY_PROMPTED_BATTERY_OPT] ?: false,
            recentlyShownHomeIds = parseTopicsJson(prefs[KEY_RECENTLY_SHOWN_HOME_IDS]),
            lastHomeFeedSeed = prefs[KEY_LAST_HOME_FEED_SEED] ?: 0
        )
    }

    private fun parseTracksJson(raw: String?): List<TrackEntity> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = ArrayList<TrackEntity>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id").trim()
                val title = o.optString("title").trim()
                if (id.isEmpty() || title.isEmpty()) continue
                val vid = o.optString("youtubeVideoId").trim()
                list.add(
                    TrackEntity(
                        id = id,
                        youtubeVideoId = vid,
                        title = title,
                        artist = o.optString("artist", "YouTube Music"),
                        album = o.optString("album", ""),
                        durationSec = o.optInt("durationSec", 0),
                        thumbnailUrl = o.optString("thumbnailUrl", ""),
                        remoteAudioUrl = o.optString("remoteAudioUrl", ""),
                        localFilePath = o.optString("localFilePath").takeIf { it.isNotBlank() },
                        isDownloaded = o.optBoolean("isDownloaded", false),
                        downloadedFolderName = o.optString("downloadedFolderName").takeIf { it.isNotBlank() },
                        fileSizeBytes = o.optLong("fileSizeBytes", 0L),
                        downloadedMediaType = o.optString("downloadedMediaType", "Audio 160k"),
                        category = o.optString("category", "Music"),
                        bitrateKbps = o.optInt("bitrateKbps", 256),
                        downloadedAt = o.optLong("downloadedAt", 0L),
                        mediaStoreUri = o.optString("mediaStoreUri").takeIf { it.isNotBlank() },
                        viewCountText = o.optString("viewCountText", ""),
                        publishedAgeText = o.optString("publishedAgeText", "")
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun serializeTracksJson(tracks: List<TrackEntity>, limit: Int = 40): String {
        val arr = JSONArray()
        tracks.take(limit).forEach { t ->
            arr.put(
                JSONObject().apply {
                    put("id", t.id)
                    put("youtubeVideoId", t.youtubeVideoId)
                    put("title", t.title)
                    put("artist", t.artist)
                    put("album", t.album)
                    put("durationSec", t.durationSec)
                    put("thumbnailUrl", t.thumbnailUrl)
                    put("remoteAudioUrl", t.remoteAudioUrl)
                    put("localFilePath", t.localFilePath.orEmpty())
                    put("isDownloaded", t.isDownloaded)
                    put("downloadedFolderName", t.downloadedFolderName.orEmpty())
                    put("fileSizeBytes", t.fileSizeBytes)
                    put("downloadedMediaType", t.downloadedMediaType)
                    put("category", t.category)
                    put("bitrateKbps", t.bitrateKbps)
                    put("downloadedAt", t.downloadedAt)
                    put("mediaStoreUri", t.mediaStoreUri.orEmpty())
                    put("viewCountText", t.viewCountText)
                    put("publishedAgeText", t.publishedAgeText)
                }
            )
        }
        return arr.toString()
    }

    private fun parseCreatorPostsJson(raw: String?): List<CommunityPostItem> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = ArrayList<CommunityPostItem>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id").trim()
                if (id.isEmpty()) continue
                val imagesArr = o.optJSONArray("imageUrls")
                val imageUrls = if (imagesArr != null) {
                    (0 until imagesArr.length()).mapNotNull { imagesArr.optString(it).takeIf { s -> s.isNotBlank() } }
                } else emptyList()
                val tagsArr = o.optJSONArray("hashtags")
                val tags = if (tagsArr != null) {
                    (0 until tagsArr.length()).mapNotNull { tagsArr.optString(it).takeIf { s -> s.isNotBlank() } }
                } else emptyList()
                val optsArr = o.optJSONArray("pollOptions")
                val pollOpts = if (optsArr != null) {
                    (0 until optsArr.length()).mapNotNull { optsArr.optString(it).takeIf { s -> s.isNotBlank() } }
                } else emptyList()
                val countsArr = o.optJSONArray("pollVoteCounts")
                val pollCounts = if (countsArr != null) {
                    (0 until countsArr.length()).map { countsArr.optInt(it, 0) }
                } else pollOpts.map { 0 }
                val vis = CreatorVisibility.entries.firstOrNull {
                    it.name.equals(o.optString("visibility"), ignoreCase = true)
                } ?: CreatorVisibility.PUBLIC
                val selIdx = if (o.has("selectedPollOptionIndex") && !o.isNull("selectedPollOptionIndex")) {
                    o.optInt("selectedPollOptionIndex")
                } else null
                list.add(
                    CommunityPostItem(
                        id = id,
                        authorName = o.optString("authorName", "Creator"),
                        authorHandle = o.optString("authorHandle", "@creator"),
                        authorEmail = o.optString("authorEmail", ""),
                        timeAgoText = o.optString("timeAgoText", "Just now"),
                        contentText = o.optString("contentText", ""),
                        imageUrl = o.optString("imageUrl", imageUrls.firstOrNull().orEmpty()),
                        imageUrls = imageUrls,
                        hashtags = tags,
                        visibility = vis,
                        pollOptions = pollOpts,
                        pollVoteCounts = if (pollCounts.size == pollOpts.size) pollCounts else pollOpts.map { 0 },
                        selectedPollOptionIndex = selIdx,
                        createdAtMs = o.optLong("createdAtMs", System.currentTimeMillis()),
                        likeCount = o.optInt("likeCount", 0),
                        isLiked = o.optBoolean("isLiked", false),
                        commentCount = o.optInt("commentCount", 0)
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parsePollVotesJson(raw: String?): Map<String, Int> {
        if (raw.isNullOrBlank()) return emptyMap()
        return try {
            val obj = JSONObject(raw)
            val result = LinkedHashMap<String, Int>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                result[k] = obj.optInt(k, -1)
            }
            result.filterValues { it >= 0 }
        } catch (_: Exception) {
            emptyMap()
        }
    }

    suspend fun saveCreatorTracks(tracks: List<TrackEntity>) {
        val json = serializeTracksJson(tracks, 40)
        context.userPrefsDataStore.edit { prefs -> prefs[KEY_CREATOR_TRACKS_JSON] = json }
    }

    suspend fun saveCreatorCommunityPosts(posts: List<CommunityPostItem>) {
        val arr = JSONArray()
        posts.take(50).forEach { p ->
            arr.put(
                JSONObject().apply {
                    put("id", p.id)
                    put("authorName", p.authorName)
                    put("authorHandle", p.authorHandle)
                    put("authorEmail", p.authorEmail)
                    put("timeAgoText", p.timeAgoText)
                    put("contentText", p.contentText)
                    put("imageUrl", p.imageUrl)
                    put("imageUrls", JSONArray(p.imageUrls))
                    put("hashtags", JSONArray(p.hashtags))
                    put("visibility", p.visibility.name)
                    put("pollOptions", JSONArray(p.pollOptions))
                    put("pollVoteCounts", JSONArray(p.pollVoteCounts))
                    put("selectedPollOptionIndex", p.selectedPollOptionIndex ?: JSONObject.NULL)
                    put("createdAtMs", p.createdAtMs)
                    put("likeCount", p.likeCount)
                    put("isLiked", p.isLiked)
                    put("commentCount", p.commentCount)
                }
            )
        }
        context.userPrefsDataStore.edit { prefs -> prefs[KEY_CREATOR_POSTS_JSON] = arr.toString() }
    }

    suspend fun savePollVote(postId: String, optionIndex: Int) {
        context.userPrefsDataStore.edit { prefs ->
            val current = parsePollVotesJson(prefs[KEY_POLL_VOTES_JSON]).toMutableMap()
            current[postId] = optionIndex
            val obj = JSONObject()
            for ((k, v) in current) obj.put(k, v)
            prefs[KEY_POLL_VOTES_JSON] = obj.toString()
        }
    }

    private fun parseAffinityJson(raw: String?): Map<String, Int> {
        if (raw.isNullOrBlank()) return emptyMap()
        return try {
            val obj = JSONObject(raw)
            val result = LinkedHashMap<String, Int>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next().trim()
                val v = obj.optInt(k, 0)
                if (k.isNotEmpty() && v > 0) result[k] = v
            }
            result
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private fun parseTopicsJson(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = ArrayList<String>(arr.length())
            for (i in 0 until arr.length()) {
                val item = arr.optString(i, "").trim()
                if (item.isNotEmpty()) list.add(item)
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun recordGuestTopicInterest(category: String, artist: String, title: String) {
        val normalizedCat = normalizeInterestCategory(category, title)
        val cleanArtist = artist.trim()
            .takeIf { it.length >= 2 && !it.equals("YouTube", ignoreCase = true) && !it.equals("YouTube Audio", ignoreCase = true) }
        context.userPrefsDataStore.edit { prefs ->
            val map = parseAffinityJson(prefs[KEY_GUEST_CATEGORY_AFFINITY]).toMutableMap()
            if (normalizedCat.isNotBlank()) map[normalizedCat] = (map[normalizedCat] ?: 0) + 1
            val jsonObj = JSONObject()
            for ((k, v) in map.entries.sortedByDescending { it.value }.take(12)) jsonObj.put(k, v.coerceAtMost(500))
            prefs[KEY_GUEST_CATEGORY_AFFINITY] = jsonObj.toString()
            if (!cleanArtist.isNullOrBlank()) {
                val existingTopics = parseTopicsJson(prefs[KEY_GUEST_RECENT_TOPICS])
                val updatedTopics = (listOf(cleanArtist) + existingTopics.filterNot {
                    it.equals(cleanArtist, ignoreCase = true)
                }).take(15)
                val arr = JSONArray()
                updatedTopics.forEach { arr.put(it) }
                prefs[KEY_GUEST_RECENT_TOPICS] = arr.toString()
            }
        }
    }

    private fun normalizeInterestCategory(category: String, title: String): String {
        val cat = category.trim()
        val lowerTitle = title.lowercase()
        val lowerCat = cat.lowercase()
        return when {
            lowerCat.contains("comedy") || lowerTitle.contains("comedy") -> "Comedy"
            lowerCat.contains("movie") || lowerTitle.contains("full movie") -> "Movies"
            lowerCat.contains("short") || lowerTitle.contains("#shorts") -> "Shorts"
            lowerCat.contains("study") || lowerTitle.contains("lecture") -> "Study"
            lowerCat.contains("gaming") || lowerTitle.contains("gameplay") -> "Gaming"
            lowerCat.contains("podcast") || lowerTitle.contains("podcast") -> "Podcasts"
            lowerCat.contains("live") -> "LIVE"
            lowerCat.contains("video") || lowerTitle.contains("vlog") -> "Videos"
            cat.isNotBlank() && !cat.equals("All", ignoreCase = true) -> cat
            else -> "Songs"
        }
    }

    suspend fun recordPlayWeight(category: String, artist: String, title: String, weightIncrement: Int = 2) {
        val step = weightIncrement.coerceIn(1, 10)
        val normalizedCat = normalizeInterestCategory(category, title)
        val cleanArtist = artist.trim().substringBefore(",").trim().takeIf {
            it.length >= 2 && !it.equals("YouTube", ignoreCase = true) && !it.equals("YouTube Audio", ignoreCase = true)
        }
        val stopWords = setOf(
            "official", "audio", "video", "song", "songs", "full", "lyrics", "music",
            "hindi", "english", "with", "from", "feat", "remix", "latest", "new", "best", "hits", "live"
        )
        val titleTags = title.lowercase()
            .replace(Regex("[^a-z0-9# ]"), " ")
            .split(Regex("\\s+"))
            .map { it.trim('#') }
            .filter { it.length >= 4 && it !in stopWords }
            .distinct()
            .take(5)

        fun serializeTopScores(map: Map<String, Int>, limit: Int): String {
            val jsonObj = JSONObject()
            for ((k, v) in map.entries.sortedByDescending { it.value }.take(limit)) jsonObj.put(k, v.coerceAtMost(2000))
            return jsonObj.toString()
        }

        context.userPrefsDataStore.edit { prefs ->
            val catMap = parseAffinityJson(prefs[KEY_PLAY_WEIGHT_CATEGORIES]).toMutableMap()
            if (normalizedCat.isNotBlank()) {
                catMap[normalizedCat] = (catMap[normalizedCat] ?: 0) + step
                prefs[KEY_PLAY_WEIGHT_CATEGORIES] = serializeTopScores(catMap, 16)
            }
            if (!cleanArtist.isNullOrBlank()) {
                val artistMap = parseAffinityJson(prefs[KEY_PLAY_WEIGHT_ARTISTS]).toMutableMap()
                artistMap[cleanArtist] = (artistMap[cleanArtist] ?: 0) + step
                prefs[KEY_PLAY_WEIGHT_ARTISTS] = serializeTopScores(artistMap, 24)
            }
            if (titleTags.isNotEmpty()) {
                val tagMap = parseAffinityJson(prefs[KEY_PLAY_WEIGHT_TAGS]).toMutableMap()
                for (tag in titleTags) tagMap[tag] = (tagMap[tag] ?: 0) + 1
                prefs[KEY_PLAY_WEIGHT_TAGS] = serializeTopScores(tagMap, 30)
            }
        }
    }

    suspend fun saveYouTubeAuthCookies(
        cookieHeader: String,
        verifiedEmail: String = "",
        verifiedName: String = "",
        verifiedHandle: String = "",
        verifiedAvatarUrl: String = ""
    ) {
        val cleanedCookies = cookieHeader.trim()
        YouTubeAuthSessionManager.updateSessionCookies(cleanedCookies)
        cookieVault.saveCookieHeader(cleanedCookies)
        context.userPrefsDataStore.edit { prefs ->
            prefs.remove(KEY_YT_AUTH_COOKIES)
            if (verifiedEmail.isNotBlank()) prefs[KEY_VERIFIED_WEB_EMAIL] = verifiedEmail.trim()
            if (verifiedName.isNotBlank()) prefs[KEY_VERIFIED_WEB_NAME] = verifiedName.trim()
            if (verifiedHandle.isNotBlank()) prefs[KEY_VERIFIED_WEB_HANDLE] = verifiedHandle.trim()
            if (verifiedAvatarUrl.isNotBlank()) prefs[KEY_VERIFIED_WEB_AVATAR] = verifiedAvatarUrl.trim()
        }
        cookieVaultVersion.value += 1L
    }

    suspend fun clearYouTubeAuthCookies() {
        YouTubeAuthSessionManager.clearSession()
        cookieVault.clear()
        context.userPrefsDataStore.edit { prefs ->
            prefs.remove(KEY_YT_AUTH_COOKIES)
            prefs.remove(KEY_VERIFIED_WEB_EMAIL)
            prefs.remove(KEY_VERIFIED_WEB_NAME)
            prefs.remove(KEY_VERIFIED_WEB_HANDLE)
            prefs.remove(KEY_VERIFIED_WEB_AVATAR)
        }
        cookieVaultVersion.value += 1L
    }

    suspend fun saveBiometricLockEnabled(enabled: Boolean) {
        context.userPrefsDataStore.edit { it[KEY_BIOMETRIC_LOCK_ENABLED] = enabled }
    }

    suspend fun saveHybridEngineMode(mode: HybridEngineMode) {
        context.userPrefsDataStore.edit { it[KEY_HYBRID_ENGINE_MODE] = mode.id }
    }

    suspend fun saveAppearanceMode(mode: AppearanceMode) {
        context.userPrefsDataStore.edit { it[KEY_APPEARANCE_MODE] = mode.id }
    }

    suspend fun saveDoubleTapSeekSeconds(seconds: Int) {
        context.userPrefsDataStore.edit { it[KEY_DOUBLE_TAP_SEEK] = seconds.coerceIn(5, 60) }
    }

    suspend fun saveRestrictedMode(enabled: Boolean) {
        context.userPrefsDataStore.edit { it[KEY_RESTRICTED_MODE] = enabled }
    }

    suspend fun saveBreakReminder(enabled: Boolean, minutes: Int) {
        context.userPrefsDataStore.edit {
            it[KEY_BREAK_REMINDER_ENABLED] = enabled
            it[KEY_BREAK_REMINDER_MINUTES] = minutes.coerceIn(15, 180)
        }
    }

    suspend fun saveMobileQualityPref(pref: VideoQualityPref) {
        context.userPrefsDataStore.edit { it[KEY_MOBILE_QUALITY] = pref.id }
    }

    suspend fun saveWifiQualityPref(pref: VideoQualityPref) {
        context.userPrefsDataStore.edit { it[KEY_WIFI_QUALITY] = pref.id }
    }

    suspend fun saveBackgroundPlaybackMode(mode: BackgroundPlaybackMode) {
        context.userPrefsDataStore.edit { it[KEY_BG_PLAYBACK_MODE] = mode.id }
    }

    suspend fun saveDefaultPlayerMode(mode: PlayerMediaMode) {
        context.userPrefsDataStore.edit { it[KEY_DEFAULT_PLAYER_MODE] = mode.id }
    }

    suspend fun saveDownloadFormat(option: DownloadFormatOption) {
        context.userPrefsDataStore.edit { it[KEY_DOWNLOAD_FORMAT] = option.id }
    }

    suspend fun saveDownloadOverWifiOnly(enabled: Boolean) {
        ActiveQualityPolicyHolder.updateDownloadPolicies(enabled, ActiveQualityPolicyHolder.alsoSaveToMediaStore)
        context.userPrefsDataStore.edit { it[KEY_DOWNLOAD_WIFI_ONLY] = enabled }
    }

    suspend fun saveAlsoSaveToMediaStore(enabled: Boolean) {
        ActiveQualityPolicyHolder.updateDownloadPolicies(ActiveQualityPolicyHolder.downloadOverWifiOnly, enabled)
        context.userPrefsDataStore.edit { it[KEY_ALSO_SAVE_MEDIA_STORE] = enabled }
    }

    suspend fun savePauseWatchHistory(paused: Boolean) {
        context.userPrefsDataStore.edit { it[KEY_PAUSE_WATCH_HISTORY] = paused }
    }

    suspend fun savePauseSearchHistory(paused: Boolean) {
        context.userPrefsDataStore.edit { it[KEY_PAUSE_SEARCH_HISTORY] = paused }
    }

    suspend fun saveCaptionsEnabled(enabled: Boolean) {
        context.userPrefsDataStore.edit { it[KEY_CAPTIONS_ENABLED] = enabled }
    }

    suspend fun saveCaptionSize(size: CaptionSizeOption) {
        context.userPrefsDataStore.edit { it[KEY_CAPTION_SIZE] = size.id }
    }

    suspend fun saveCaptionPosition(position: CaptionPositionOption) {
        context.userPrefsDataStore.edit { it[KEY_CAPTION_POSITION] = position.id }
    }

    suspend fun saveCaptionColorHex(colorHex: Long) {
        context.userPrefsDataStore.edit { it[KEY_CAPTION_COLOR_HEX] = colorHex }
    }

    suspend fun saveCaptionFontSizeSp(fontSizeSp: Float) {
        context.userPrefsDataStore.edit { it[KEY_CAPTION_FONT_SIZE_SP] = fontSizeSp.coerceIn(11f, 26f) }
    }

    suspend fun toggleSubscribedChannel(channelKey: String): Boolean {
        val clean = channelKey.trim()
        if (clean.isEmpty()) return false
        var nowSubscribed = false
        context.userPrefsDataStore.edit { prefs ->
            val current = prefs[KEY_SUBSCRIBED_CHANNELS]?.toMutableSet() ?: mutableSetOf()
            nowSubscribed = if (current.contains(clean)) {
                current.remove(clean)
                false
            } else {
                current.add(clean)
                true
            }
            prefs[KEY_SUBSCRIBED_CHANNELS] = current
        }
        return nowSubscribed
    }

    suspend fun mergeSubscribedChannels(channelKeys: Collection<String>) {
        val cleaned = channelKeys.map { it.trim() }.filter { it.isNotEmpty() }
        if (cleaned.isEmpty()) return
        context.userPrefsDataStore.edit { prefs ->
            val current = prefs[KEY_SUBSCRIBED_CHANNELS]?.toMutableSet() ?: mutableSetOf()
            if (current.addAll(cleaned)) prefs[KEY_SUBSCRIBED_CHANNELS] = current
        }
    }

    suspend fun setVideoDisliked(videoId: String, disliked: Boolean) {
        val clean = videoId.trim()
        if (clean.isEmpty()) return
        context.userPrefsDataStore.edit { prefs ->
            val current = prefs[KEY_DISLIKED_VIDEO_IDS]?.toMutableSet() ?: mutableSetOf()
            if (disliked) current.add(clean) else current.remove(clean)
            prefs[KEY_DISLIKED_VIDEO_IDS] = current
        }
    }

    suspend fun saveCrossfadeSeconds(seconds: Int) {
        context.userPrefsDataStore.edit { it[KEY_CROSSFADE_SECONDS] = seconds.coerceIn(0, 12) }
    }

    suspend fun saveSponsorBlockEnabled(enabled: Boolean) {
        context.userPrefsDataStore.edit { it[KEY_SPONSOR_BLOCK_ENABLED] = enabled }
    }

    suspend fun saveSponsorBlockCategories(categories: Set<String>) {
        context.userPrefsDataStore.edit { it[KEY_SPONSOR_BLOCK_CATEGORIES] = categories }
    }

    suspend fun saveAdaptiveQualityPolicy(policy: AdaptiveQualityPolicy) {
        ActiveQualityPolicyHolder.updatePolicy(policy, ActiveQualityPolicyHolder.audioOnlyOnMobileData)
        context.userPrefsDataStore.edit { it[KEY_ADAPTIVE_QUALITY_POLICY] = policy.id }
    }

    suspend fun saveAudioOnlyOnMobileData(enabled: Boolean) {
        ActiveQualityPolicyHolder.updatePolicy(ActiveQualityPolicyHolder.policy, enabled)
        context.userPrefsDataStore.edit { it[KEY_AUDIO_ONLY_MOBILE_DATA] = enabled }
    }

    suspend fun saveBluetoothAutoResumeEnabled(enabled: Boolean) {
        context.userPrefsDataStore.edit { it[KEY_BLUETOOTH_AUTO_RESUME] = enabled }
    }

    suspend fun saveLastPlayedSession(
        trackId: String,
        title: String,
        artist: String,
        thumbUrl: String,
        positionMs: Long,
        mediaMode: PlayerMediaMode? = null,
        queueTracks: List<TrackEntity>? = null,
        playbackSpeed: Float? = null
    ) {
        val queueJson = queueTracks?.let { serializeTracksJson(it, 30) }
        context.userPrefsDataStore.edit { prefs ->
            prefs[KEY_LAST_TRACK_ID] = trackId
            prefs[KEY_LAST_TRACK_TITLE] = title
            prefs[KEY_LAST_TRACK_ARTIST] = artist
            prefs[KEY_LAST_TRACK_THUMB] = thumbUrl
            prefs[KEY_LAST_POSITION_MS] = positionMs.coerceAtLeast(0L)
            if (mediaMode != null) prefs[KEY_LAST_MEDIA_MODE] = mediaMode.id
            if (queueJson != null) prefs[KEY_LAST_QUEUE_JSON] = queueJson
            if (playbackSpeed != null) prefs[KEY_LAST_PLAYBACK_SPEED] = playbackSpeed.coerceIn(0.5f, 2.0f)
        }
    }

    suspend fun clearLastPlayedSession() {
        context.userPrefsDataStore.edit { prefs ->
            prefs.remove(KEY_LAST_TRACK_ID)
            prefs.remove(KEY_LAST_TRACK_TITLE)
            prefs.remove(KEY_LAST_TRACK_ARTIST)
            prefs.remove(KEY_LAST_TRACK_THUMB)
            prefs.remove(KEY_LAST_POSITION_MS)
            prefs.remove(KEY_LAST_MEDIA_MODE)
            prefs.remove(KEY_LAST_QUEUE_JSON)
        }
    }

    suspend fun markGlassOnboardingCompleted() {
        context.userPrefsDataStore.edit { it[KEY_COMPLETED_GLASS_ONBOARDING] = true }
    }

    suspend fun markSmartPermissionSheetShown() {
        context.userPrefsDataStore.edit { it[KEY_SHOWN_PERMISSION_SHEET] = true }
    }

    suspend fun restorePreferencesSnapshot(snapshot: UserAppPrefs) {
        ActiveQualityPolicyHolder.updatePolicy(snapshot.adaptiveQualityPolicy, snapshot.audioOnlyOnMobileData)
        context.userPrefsDataStore.edit { prefs ->
            prefs[KEY_APPEARANCE_MODE] = snapshot.appearanceMode.id
            prefs[KEY_DOUBLE_TAP_SEEK] = snapshot.doubleTapSeekSeconds.coerceIn(5, 60)
            prefs[KEY_RESTRICTED_MODE] = snapshot.restrictedMode
            prefs[KEY_BREAK_REMINDER_ENABLED] = snapshot.breakReminderEnabled
            prefs[KEY_BREAK_REMINDER_MINUTES] = snapshot.breakReminderMinutes.coerceIn(15, 180)
            prefs[KEY_MOBILE_QUALITY] = snapshot.mobileQualityPref.id
            prefs[KEY_WIFI_QUALITY] = snapshot.wifiQualityPref.id
            prefs[KEY_BG_PLAYBACK_MODE] = snapshot.backgroundPlaybackMode.id
            prefs[KEY_DEFAULT_PLAYER_MODE] = snapshot.defaultPlayerMode.id
            prefs[KEY_DOWNLOAD_FORMAT] = snapshot.downloadFormat.id
            prefs[KEY_DOWNLOAD_WIFI_ONLY] = snapshot.downloadOverWifiOnly
            prefs[KEY_PAUSE_WATCH_HISTORY] = snapshot.pauseWatchHistory
            prefs[KEY_PAUSE_SEARCH_HISTORY] = snapshot.pauseSearchHistory
            prefs[KEY_CAPTIONS_ENABLED] = snapshot.captionsEnabled
            prefs[KEY_CAPTION_SIZE] = snapshot.captionSize.id
            prefs[KEY_CAPTION_POSITION] = snapshot.captionPosition.id
            prefs[KEY_CAPTION_COLOR_HEX] = snapshot.captionColorHex
            prefs[KEY_CAPTION_FONT_SIZE_SP] = snapshot.captionFontSizeSp.coerceIn(11f, 26f)
            prefs[KEY_CROSSFADE_SECONDS] = snapshot.crossfadeSeconds.coerceIn(0, 12)
            prefs[KEY_SPONSOR_BLOCK_ENABLED] = snapshot.sponsorBlockEnabled
            prefs[KEY_SPONSOR_BLOCK_CATEGORIES] = snapshot.sponsorBlockCategories
            prefs[KEY_ADAPTIVE_QUALITY_POLICY] = snapshot.adaptiveQualityPolicy.id
            prefs[KEY_AUDIO_ONLY_MOBILE_DATA] = snapshot.audioOnlyOnMobileData
            prefs[KEY_BLUETOOTH_AUTO_RESUME] = snapshot.bluetoothAutoResumeEnabled
            if (snapshot.subscribedChannels.isNotEmpty()) {
                prefs[KEY_SUBSCRIBED_CHANNELS] = (prefs[KEY_SUBSCRIBED_CHANNELS] ?: emptySet()) + snapshot.subscribedChannels
            }
            if (snapshot.dislikedVideoIds.isNotEmpty()) {
                prefs[KEY_DISLIKED_VIDEO_IDS] = (prefs[KEY_DISLIKED_VIDEO_IDS] ?: emptySet()) + snapshot.dislikedVideoIds
            }
            prefs[KEY_VOLUME_BOOST_PERCENT] = snapshot.volumeBoostPercent.coerceIn(0, 300)
            prefs[KEY_TONE_VOCAL_LEVEL] = snapshot.toneVocalLevel.coerceIn(-10, 10)
            prefs[KEY_MUSIC_BASS_LEVEL] = snapshot.musicBassLevel.coerceIn(-10, 10)
            prefs[KEY_AUDIO_SOUND_STYLE] = snapshot.audioSoundStyle.id
            prefs[KEY_SKIP_SILENCE_ENABLED] = snapshot.skipSilenceEnabled
        }
    }

    suspend fun saveSkipSilenceEnabled(enabled: Boolean) {
        context.userPrefsDataStore.edit { it[KEY_SKIP_SILENCE_ENABLED] = enabled }
    }

    suspend fun saveIosAudioProfile(
        volumeBoostPercent: Int,
        toneVocalLevel: Int,
        musicBassLevel: Int,
        soundStyle: AudioSoundStyle
    ) {
        context.userPrefsDataStore.edit { prefs ->
            prefs[KEY_VOLUME_BOOST_PERCENT] = volumeBoostPercent.coerceIn(0, 300)
            prefs[KEY_TONE_VOCAL_LEVEL] = toneVocalLevel.coerceIn(-10, 10)
            prefs[KEY_MUSIC_BASS_LEVEL] = musicBassLevel.coerceIn(-10, 10)
            prefs[KEY_AUDIO_SOUND_STYLE] = soundStyle.id
        }
    }

    suspend fun saveThemeAccentColor(accentColor: ThemeAccentColor) {
        context.userPrefsDataStore.edit { prefs ->
            prefs[KEY_THEME_ACCENT_COLOR] = accentColor.id
        }
    }

    suspend fun addReportedVideoId(videoId: String) {
        val clean = videoId.removePrefix("yt_live_").removePrefix("yt_").trim()
        if (clean.isEmpty()) return
        context.userPrefsDataStore.edit { prefs ->
            val current = prefs[KEY_REPORTED_VIDEO_IDS]?.toMutableSet() ?: mutableSetOf()
            current.add(clean)
            prefs[KEY_REPORTED_VIDEO_IDS] = current
        }
    }

    suspend fun markBackupExportedNow() {
        context.userPrefsDataStore.edit { prefs ->
            prefs[KEY_LAST_BACKUP_AT_MS] = System.currentTimeMillis()
        }
    }

    suspend fun saveAutoResumeAfterCall(enabled: Boolean) {
        context.userPrefsDataStore.edit { it[KEY_AUTO_RESUME_AFTER_CALL] = enabled }
    }

    suspend fun savePauseOnOtherAppAudio(enabled: Boolean) {
        context.userPrefsDataStore.edit { it[KEY_PAUSE_ON_OTHER_APP_AUDIO] = enabled }
    }

    suspend fun savePlayMusicDuringCall(enabled: Boolean) {
        context.userPrefsDataStore.edit { it[KEY_PLAY_MUSIC_DURING_CALL] = enabled }
    }

    suspend fun savePlayDuringCallAutoStop5Min(enabled: Boolean) {
        context.userPrefsDataStore.edit { it[KEY_PLAY_DURING_CALL_AUTO_STOP_5M] = enabled }
    }

    suspend fun markBatteryOptimizationPrompted() {
        context.userPrefsDataStore.edit { it[KEY_PROMPTED_BATTERY_OPT] = true }
    }

    /**
     * SN4 & SN5: Maintains a circular list of the last 30 videoIds shown at the top
     * of the Home feed so consecutive cold starts & refreshes surface fresh content.
     */
    suspend fun recordRecentlyShownHomeVideoIds(newIds: List<String>, maxCount: Int = 30) {
        val cleaned = newIds
            .map { it.removePrefix("yt_live_").removePrefix("yt_").trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        if (cleaned.isEmpty()) return
        context.userPrefsDataStore.edit { prefs ->
            val existing = parseTopicsJson(prefs[KEY_RECENTLY_SHOWN_HOME_IDS])
            val merged = (cleaned + existing.filterNot { it in cleaned }).take(maxCount.coerceIn(10, 40))
            val arr = JSONArray()
            merged.forEach { arr.put(it) }
            prefs[KEY_RECENTLY_SHOWN_HOME_IDS] = arr.toString()
        }
    }

    suspend fun readRecentlyShownHomeIdsSnapshot(): List<String> {
        var result = emptyList<String>()
        runCatching {
            context.userPrefsDataStore.edit { prefs ->
                result = parseTopicsJson(prefs[KEY_RECENTLY_SHOWN_HOME_IDS])
            }
        }
        return result
    }

    suspend fun readAndAdvanceHomeFeedSeed(nextSeed: Int): Pair<Int, List<String>> {
        var prevSeed = 0
        var recent = emptyList<String>()
        runCatching {
            context.userPrefsDataStore.edit { prefs ->
                prevSeed = prefs[KEY_LAST_HOME_FEED_SEED] ?: 0
                recent = parseTopicsJson(prefs[KEY_RECENTLY_SHOWN_HOME_IDS])
                val effective = if (nextSeed == prevSeed) nextSeed + 17 else nextSeed
                prefs[KEY_LAST_HOME_FEED_SEED] = effective
            }
        }
        val resolvedSeed = if (nextSeed == prevSeed) nextSeed + 17 else nextSeed
        return resolvedSeed to recent
    }
}
