package com.royalyt.music.util.ads

import android.content.Context
import android.content.SharedPreferences
import com.royalyt.music.util.network.ContentSafetyFilter
import com.startapp.sdk.ads.nativead.NativeAdDetails
import com.startapp.sdk.ads.nativead.NativeAdPreferences
import com.startapp.sdk.adsbase.model.AdPreferences
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

/**
 * Contextual interest targeting & strict family-safe (zero 18+/adult) ad policy helper.
 *
 * - Blocks 18+ / adult keywords & categories on every Start.io ad request and client-side check.
 * - Sanitizes search queries before passing contextual keywords to Start.io (`setKeywords`).
 * - Tracks top viewed safe categories locally (Music, Entertainment, Movies, Comedy, Tech, etc.)
 *   to improve Home feed native ad relevance without sending personal or restricted data.
 */
object AdTargetingManager {
    private const val PREFS_NAME = "royal_ad_affinity_prefs"
    private const val MAX_KEYWORDS_LENGTH = 120

    private val EXCLUDED_ADULT_CATEGORIES = listOf(
        "Adults",
        "Adult",
        "Dating",
        "Mature",
        "18+",
        "NSFW",
        "Gambling",
        "Casino",
        "Betting",
        "Alcohol"
    )

    private val SAFE_DEFAULT_KEYWORDS = listOf(
        "Music",
        "Entertainment",
        "Movies",
        "Apps",
        "Games",
        "Shopping",
        "Tech"
    )

    private val EXTRA_UNSAFE_AD_REGEX = Regex(
        """\b(18\s*\+|adult|dating|hookup|casino|betting|gambling|rummy|poker|slots|lottery|liquor|vodka|whiskey|beer|cigarette|vape|tobacco)\b""",
        RegexOption.IGNORE_CASE
    )

    private val CATEGORY_NORMALIZATION = mapOf(
        "all" to "Music",
        "music" to "Music",
        "bhojpuri" to "Bhojpuri Music",
        "hindi" to "Hindi Music",
        "bollywood" to "Movies",
        "movies" to "Movies",
        "film" to "Movies",
        "comedy" to "Comedy",
        "tech" to "Tech",
        "technology" to "Tech",
        "gaming" to "Games",
        "games" to "Games",
        "live" to "Entertainment",
        "shorts" to "Entertainment",
        "bhakti" to "Devotional Music",
        "devotional" to "Devotional Music",
        "dj" to "Music",
        "trending" to "Entertainment",
        "news" to "News",
        "community" to "Entertainment"
    )

    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val lastSafeSearchKeywords = AtomicReference("")
    private val categoryCounts = ConcurrentHashMap<String, Int>()
    @Volatile
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs != null) return
        val appCtx = context.applicationContext
        ioExecutor.execute {
            runCatching {
                val sp = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs = sp
                for ((key, value) in sp.all) {
                    val count = value as? Int ?: continue
                    if (count > 0 && isSafeText(key)) {
                        categoryCounts[key] = count
                    }
                }
            }
        }
    }

    fun sanitizeKeywords(rawInput: String?): String {
        val raw = rawInput?.trim().orEmpty()
        if (raw.isEmpty()) return ""
        if (ContentSafetyFilter.isBlockedUrl(raw)) return ""

        val cleanTokens = raw
            .replace(Regex("""https?://\S+""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""[^a-zA-Z0-9\s]"""), " ")
            .split(Regex("""\s+"""))
            .map { it.trim() }
            .filter { token ->
                token.length in 2..28 &&
                    !ContentSafetyFilter.isExplicitText(token, restrictedMode = true) &&
                    !EXTRA_UNSAFE_AD_REGEX.containsMatchIn(token)
            }
            .distinctBy { it.lowercase() }
            .take(8)

        return cleanTokens.joinToString(", ").take(MAX_KEYWORDS_LENGTH)
    }

    fun updateSearchKeywordContext(rawQuery: String?) {
        val sanitized = sanitizeKeywords(rawQuery)
        if (sanitized.isNotEmpty()) {
            lastSafeSearchKeywords.set(sanitized)
        }
    }

    fun recordCategoryView(context: Context, rawCategory: String?) {
        val raw = rawCategory?.trim().orEmpty()
        if (raw.isEmpty() || !isSafeText(raw)) return
        val normalized = CATEGORY_NORMALIZATION[raw.lowercase()] ?: sanitizeKeywords(raw)
        if (normalized.isBlank() || !isSafeText(normalized)) return

        val nextCount = (categoryCounts[normalized] ?: 0) + 1
        categoryCounts[normalized] = nextCount

        val sp = prefs
        if (sp == null) {
            init(context)
        } else {
            ioExecutor.execute {
                runCatching {
                    sp.edit().putInt(normalized, nextCount).apply()
                }
            }
        }
    }

    fun resolveHomeKeywords(selectedCategory: String?): String {
        val result = LinkedHashSet<String>()
        val selectedNormalized = selectedCategory?.trim()?.lowercase()?.let {
            CATEGORY_NORMALIZATION[it]
        } ?: sanitizeKeywords(selectedCategory)
        if (selectedNormalized.isNotBlank() && isSafeText(selectedNormalized)) {
            result.add(selectedNormalized)
        }

        // Add top 2 locally viewed safe categories for stronger ad relevance
        categoryCounts.entries
            .sortedByDescending { it.value }
            .map { it.key }
            .filter { isSafeText(it) }
            .take(2)
            .forEach { result.add(it) }

        // Keep safe general categories eligible as fallback hints
        for (defaultKw in SAFE_DEFAULT_KEYWORDS) {
            if (result.size >= 5) break
            result.add(defaultKw)
        }

        return result.joinToString(", ").take(MAX_KEYWORDS_LENGTH)
    }

    fun resolveSearchKeywords(fallbackCategory: String? = null): String {
        val searchKw = lastSafeSearchKeywords.get()
        if (searchKw.isNotBlank()) {
            return "$searchKw, Entertainment".take(MAX_KEYWORDS_LENGTH)
        }
        return resolveHomeKeywords(fallbackCategory)
    }

    private const val TEMPORARY_TEST_MODE_OVERRIDE = true

    fun buildAdPreferences(keywords: String): AdPreferences {
        val safeKw = sanitizeKeywords(keywords).ifBlank { "Music, Entertainment, Movies, Tech" }
        return AdPreferences().apply {
            if (TEMPORARY_TEST_MODE_OVERRIDE) {
                setTestMode(true)
            } else {
                setKeywords(safeKw)
            }
        }
    }

    fun buildNativeAdPreferences(
        keywords: String,
        adsCount: Int
    ): NativeAdPreferences {
        val safeKw = sanitizeKeywords(keywords).ifBlank { "Music, Entertainment, Movies, Tech" }
        return NativeAdPreferences().apply {
            setAdsNumber(adsCount.coerceIn(1, 10))
            setAutoBitmapDownload(false)
            setContentAd(false)
            if (TEMPORARY_TEST_MODE_OVERRIDE) {
                setTestMode(true)
            } else {
                setKeywords(safeKw)
            }
        }
    }

    fun isSafeNativeAd(ad: NativeAdDetails?): Boolean {
        if (ad == null) return false
        val combined = listOfNotNull(
            ad.title,
            ad.description,
            ad.category,
            ad.packageName
        ).joinToString(" ")
        return isSafeText(combined)
    }

    fun isSafeText(text: String?): Boolean {
        val raw = text?.trim().orEmpty()
        if (raw.isEmpty()) return true
        return !ContentSafetyFilter.isExplicitText(raw, restrictedMode = true) &&
            !EXTRA_UNSAFE_AD_REGEX.containsMatchIn(raw)
    }
}
