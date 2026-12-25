package com.royalyt.music.util.network

import android.net.Uri
import com.royalyt.music.data.local.TrackEntity
import com.royalyt.music.data.remote.RelatedWatchTrack
import com.royalyt.music.data.remote.WatchVideoDetails
import com.royalyt.music.data.repository.ChannelSearchResult

/**
 * Safety & Restricted Mode filter enforced across search queries, suggestions,
 * URLs/deep-links, YouTube feeds, channels, watch details, playback, and downloads.
 */
object ContentSafetyFilter {

    const val NOT_FOUND_MESSAGE = "Not Found"
    const val NOT_FOUND_ERROR_MESSAGE = NOT_FOUND_MESSAGE

    @Volatile
    var isRestrictedModeEnabled: Boolean = false

    private val BLOCKED_DOMAINS = setOf(
        "pornhub.com", "xvideos.com", "xnxx.com", "xhamster.com", "redtube.com",
        "youporn.com", "tube8.com", "spankbang.com", "eporner.com", "hqporner.com",
        "beeg.com", "tnaflix.com", "vporn.com", "txxx.com", "brazzers.com",
        "bangbros.com", "realitykings.com", "onlyfans.com", "fansly.com", "chaturbate.com",
        "stripchat.com", "livejasmin.com", "camsoda.com", "cam4.com", "bongacams.com",
        "rule34.xxx", "nhentai.net", "hanime.tv", "hentaihaven.xxx", "fapello.com",
        "motherless.com", "youjizz.com", "daftsex.com", "ixxx.com", "porn.com", "sex.com"
    )

    private val EXPLICIT_REGEXES = listOf(
        Regex("""(?:^|[^a-z0-9])(18\s*\+|\+\s*18|18\s*plus|eighteen\s*plus|21\s*\+|adults?\s*only|only\s*adults?|nsfw|r18|nc-?17)(?:[^a-z0-9]|$)""", RegexOption.IGNORE_CASE),
        Regex("""\b(xxx+|porn|porno|pornography|pornstar|hentai|ecchi|doujin|ahegao|futanari|rule34|r34|erotic|erotica|softcore|hardcore|nude|nudes|nudity|naked|striptease|stripper|camgirl|camboy|camshow|onlyfans|fansly|brazzers|bangbros|pornhub|xvideos|xnxx|xhamster|redtube|youporn|spankbang|chaturbate|stripchat|livejasmin|bdsm|bondage|femdom|cuckold|hotwife|orgy|threesome|foursome|gangbang|bukkake|creampie|cumshot|deepthroat|blowjob|handjob|footjob|boobjob|titjob|rimjob|masturbat\w*|fap(?:ping)?|dildo|vibrator|fleshlight|buttplug|orgasm|squirt(?:ing)?|ejaculat\w*|milf|gilf|dilf|horny|slut\w*|whore\w*|prostitut\w*|escort\s+service|call\s*girl|blue\s*film|bf\s*video|bf\s*sexy|sextape|sex\s*tape|sex\s*video|sex\s*clip|sex\s*movie|sex\s*chat|sex\s*call|phone\s*sex|cyber\s*sex|dirty\s*talk|uncensored\s*(?:18|hot|web|video|series|reel|short)|adult\s*(?:movie|film|video|series|web\s*series|channel|content|clip|shorts?)|hot\s*mms|viral\s*mms|leaked\s*mms|mms\s*scandal|wardrobe\s*malfunction|nipple\s*slip|cameltoe|upskirt|voyeur\w*|lingerie\s*(?:try\s*on|haul)|transparent\s*(?:try\s*on|saree|dress)|see\s*through\s*(?:try\s*on|haul)|bikini\s*try\s*on|bra\s*panty|panty\s*haul|boobs?|tits|titties|pussy|vagina|penis|clitoris|clit|anal\s*sex|doggystyle|doggy\s*style)\b""", RegexOption.IGNORE_CASE),
        Regex("""\b(sex|sexy|sexes|sexual|sexuality|sexually)\b""", RegexOption.IGNORE_CASE),
        Regex("""\b(chudai|chut|lund|gaand|gand|bhosdi\w*|madarchod|behenchod|randi|randikhana|kotha|nangi|nanga|chuchi|suhagrat|kamvasna|kamasutra|savita\s*bhabhi|bhabhi\s*(?:hot|sexy|romance|devar|night|mms|video)|devar\s*bhabhi\s*(?:hot|sexy|romance)|aunty\s*(?:hot|sexy|romance)|mallu\s*(?:hot|aunty|sexy)|desi\s*(?:hot|sexy|bhabhi|mms)|ullu\s*(?:web|series|hot|bold|clip|short)|altbalaji\s*(?:hot|bold|18)|kooku\s*(?:app|web|hot)|mujra\s*(?:hot|18|nude|night)|bold\s*web\s*series|hot\s*web\s*series|romantic\s*web\s*series\s*18)\b""", RegexOption.IGNORE_CASE),
        Regex("""(पोर्न|सेक्स|सेक्सी|अश्लील|नंगी|नंगा|चुदाई|चूत|लंड|सुहागरात|कामवासना|रंडी|ब्लू\s*फिल्म)"""),
        Regex("""(age[- ]restricted|inappropriate\s+for\s+some\s+users|confirm\s+your\s+age|18\+\s+only)""", RegexOption.IGNORE_CASE)
    )

    private val RESTRICTED_EXTRA_TOKENS = setOf(
        "explicit", "uncensored", "profanity", "gore", "violent", "violence",
        "drug", "drugs", "weed", "marijuana", "alcohol", "drunk"
    )

    private val EXTRA_SILENT_ADULT_REGEX = Regex(
        """\b(onlyfan|camsite|fapello|erome|jav\s*hd|jav\s*uncensored|stepmom|stepsis|stepbro|hentai\s*video|nsfw\s*clips?|18\+\s*songs?|hot\s*bhojpuri\s*18|bhojpuri\s*sexy|hindi\s*sexy|adult\s*jokes?\s*18|xxx\s*songs?|dirty\s*songs?\s*18)\b""",
        RegexOption.IGNORE_CASE
    )

    val SAFE_FALLBACK_QUERIES = listOf(
        "Latest Hindi Trending Songs Official Audio",
        "Superhit Bhojpuri Songs Official Audio",
        "Bollywood Romantic Hits Official"
    )

    fun safeFallbackMusicQuery(seed: Int = 0): String =
        SAFE_FALLBACK_QUERIES[kotlin.math.abs(seed) % SAFE_FALLBACK_QUERIES.size]

    fun isExplicitText(text: String?, restrictedMode: Boolean = isRestrictedModeEnabled): Boolean {
        val raw = text?.trim().orEmpty()
        if (raw.isEmpty()) return false
        val normalized = raw
            .replace('_', ' ')
            .replace('-', ' ')
            .replace('.', ' ')
        if (EXPLICIT_REGEXES.any { it.containsMatchIn(raw) || it.containsMatchIn(normalized) } ||
            EXTRA_SILENT_ADULT_REGEX.containsMatchIn(raw) ||
            EXTRA_SILENT_ADULT_REGEX.containsMatchIn(normalized)
        ) {
            return true
        }
        if (restrictedMode) {
            val lower = normalized.lowercase()
            if (RESTRICTED_EXTRA_TOKENS.any { tok -> Regex("""\b${Regex.escape(tok)}\b""").containsMatchIn(lower) }) {
                return true
            }
        }
        return false
    }

    fun isBlockedText(text: String?): Boolean = isExplicitText(text, isRestrictedModeEnabled)

    fun isSearchQueryAllowed(query: String, restrictedMode: Boolean = isRestrictedModeEnabled): Boolean {
        return !isBlockedUrl(query) && !isExplicitText(query, restrictedMode)
    }

    fun isBlockedQuery(query: String?): Boolean {
        val q = query?.trim().orEmpty()
        if (q.isEmpty()) return false
        if (isBlockedUrl(q)) return true
        return isBlockedText(q)
    }

    fun isBlockedUrl(url: String?): Boolean {
        val raw = url?.trim().orEmpty()
        if (raw.isEmpty()) return false
        val lower = raw.lowercase()
        val parsed = runCatching { Uri.parse(raw) }.getOrNull()
        val host = parsed?.host?.lowercase()?.removePrefix("www.")?.removePrefix("m.").orEmpty()
        if (host.isNotEmpty() && BLOCKED_DOMAINS.any { domain -> host == domain || host.endsWith(".$domain") }) {
            return true
        }
        if (BLOCKED_DOMAINS.any { lower.contains(it) }) {
            return true
        }
        val decoded = runCatching { Uri.decode(raw) }.getOrDefault(raw)
        return isBlockedText(decoded)
    }

    fun isBlockedTrack(track: TrackEntity?, restrictedMode: Boolean = isRestrictedModeEnabled): Boolean {
        if (track == null) return false
        if (track.isLocal && !restrictedMode) return false
        return isExplicitText(track.title, restrictedMode) ||
            isExplicitText(track.artist, restrictedMode) ||
            isExplicitText(track.album, restrictedMode) ||
            isExplicitText(track.category, restrictedMode) ||
            isBlockedUrl(track.remoteAudioUrl)
    }

    fun isTrackBlocked(track: TrackEntity?): Boolean = isBlockedTrack(track, isRestrictedModeEnabled)

    fun isTrackSafe(track: TrackEntity, restrictedMode: Boolean = isRestrictedModeEnabled): Boolean =
        !isBlockedTrack(track, restrictedMode)

    fun isMetadataBlocked(
        title: String? = null,
        artist: String? = null,
        description: String? = null
    ): Boolean = isBlockedText(title) || isBlockedText(artist) || isBlockedText(description)

    fun isPlayabilityAgeRestricted(status: String?, reason: String?): Boolean {
        val combined = "${status.orEmpty()} ${reason.orEmpty()}".trim()
        if (combined.isEmpty()) return false
        val upper = combined.uppercase()
        if (upper.contains("AGE_CHECK") ||
            upper.contains("AGE_RESTRICT") ||
            upper.contains("AGE_VERIFICATION") ||
            (upper.contains("RESTRICTED") && upper.contains("18"))
        ) {
            return true
        }
        return isBlockedText(combined)
    }

    fun isBlockedChannel(channel: ChannelSearchResult?, restrictedMode: Boolean = isRestrictedModeEnabled): Boolean {
        if (channel == null) return false
        return isExplicitText(channel.channelName, restrictedMode) ||
            isExplicitText(channel.handle, restrictedMode) ||
            isExplicitText(channel.description, restrictedMode)
    }

    fun isBlockedWatchDetails(details: WatchVideoDetails?): Boolean {
        if (details == null) return false
        if (isBlockedText(details.title) ||
            isBlockedText(details.channelName) ||
            isBlockedText(details.descriptionText)
        ) {
            return true
        }
        return details.hashtags.any { isBlockedText(it) }
    }

    fun filterTracks(
        tracks: List<TrackEntity>,
        restrictedMode: Boolean = isRestrictedModeEnabled
    ): List<TrackEntity> = tracks.filterNot { isBlockedTrack(it, restrictedMode) }

    fun filterChannels(
        channels: List<ChannelSearchResult>,
        restrictedMode: Boolean = isRestrictedModeEnabled
    ): List<ChannelSearchResult> = channels.filterNot { isBlockedChannel(it, restrictedMode) }

    fun filterRelatedTracks(items: List<RelatedWatchTrack>): List<RelatedWatchTrack> =
        items.filterNot { isBlockedTrack(it.track, isRestrictedModeEnabled) }
}
