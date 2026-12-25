package com.royalyt.music.data.remote

import java.util.Locale

/**
 * Pure JSON text, duration, count, and playlist-URL parsing helpers extracted from
 * YouTubeInnerTubeExtractor to keep extractor networking clean and modular (SN2).
 */
internal object YouTubeTextAndUrlHelpers {

    fun unescapeJsonText(raw: String): String {
        return raw
            .replace("\\n", "\n")
            .replace("\\r", "")
            .replace("\\t", " ")
            .replace("\\u0026", "&")
            .replace("\\u003c", "<")
            .replace("\\u003e", ">")
            .replace("\\\"", "\"")
            .replace("\\\\", "\\")
    }

    fun formatCompactNumber(value: Long): String {
        return when {
            value >= 1_000_000_000L -> String.format(Locale.US, "%.1fB", value / 1_000_000_000.0).replace(".0B", "B")
            value >= 1_000_000L -> String.format(Locale.US, "%.1fM", value / 1_000_000.0).replace(".0M", "M")
            value >= 1_000L -> String.format(Locale.US, "%.1fK", value / 1_000.0).replace(".0K", "K")
            else -> value.toString()
        }
    }

    fun formatCompactViewCount(viewCount: Long): String {
        if (viewCount <= 0L) return ""
        return when {
            viewCount >= 1_000_000_000L -> String.format(Locale.US, "%.1fB views", viewCount / 1_000_000_000.0)
            viewCount >= 1_000_000L -> String.format(Locale.US, "%.1fM views", viewCount / 1_000_000.0)
            viewCount >= 1_000L -> String.format(Locale.US, "%.0fK views", viewCount / 1_000.0)
            else -> "$viewCount views"
        }
    }

    fun parseDurationText(text: String): Int {
        val parts = text.trim().split(":").mapNotNull { it.toIntOrNull() }
        val seconds = when (parts.size) {
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            2 -> parts[0] * 60 + parts[1]
            1 -> parts[0]
            else -> return -1
        }
        return if (seconds > 0) seconds else -1
    }

    private val simpleDurationRegex = Regex(""""simpleText":"([0-9]{1,2}:[0-9]{2}(?::[0-9]{2})?)"""")
    private val runsDurationRegex = Regex(""""runs":\[\{"text":"([0-9]{1,2}:[0-9]{2}(?::[0-9]{2})?)"""")
    private val lengthSecondsRegex = Regex(""""lengthSeconds":"([0-9]{1,6})"""")

    /**
     * SN7–SN9: Robustly extracts real video duration (in seconds) from an InnerTube JSON window.
     * Handles nested `accessibility` objects inside `lengthText` and `thumbnailOverlayTimeStatusRenderer`,
     * as well as raw numeric `lengthSeconds`. Returns -1 when absent (never returns a fake default).
     */
    fun extractDurationSecondsFromWindow(window: String): Int {
        // 1) Primary: "lengthText":{ ... "simpleText":"2:17:47" } or "runs":[{"text":"3:45"}]
        val lengthIdx = window.indexOf("\"lengthText\"")
        if (lengthIdx >= 0) {
            val slice = window.substring(lengthIdx, minOf(window.length, lengthIdx + 420))
            val matchText = simpleDurationRegex.find(slice)?.groupValues?.getOrNull(1)
                ?: runsDurationRegex.find(slice)?.groupValues?.getOrNull(1)
            if (!matchText.isNullOrBlank()) {
                val parsed = parseDurationText(matchText)
                if (parsed > 0) return parsed
            }
        }

        // 2) Secondary: "thumbnailOverlayTimeStatusRenderer":{"text":{ ... "simpleText":"12:08" }}
        val overlayIdx = window.indexOf("\"thumbnailOverlayTimeStatusRenderer\"")
        if (overlayIdx >= 0) {
            val slice = window.substring(overlayIdx, minOf(window.length, overlayIdx + 420))
            val matchText = simpleDurationRegex.find(slice)?.groupValues?.getOrNull(1)
                ?: runsDurationRegex.find(slice)?.groupValues?.getOrNull(1)
            if (!matchText.isNullOrBlank()) {
                val parsed = parseDurationText(matchText)
                if (parsed > 0) return parsed
            }
        }

        // 3) Tertiary: raw numeric "lengthSeconds":"225"
        val secVal = lengthSecondsRegex.find(window)?.groupValues?.getOrNull(1)?.toIntOrNull()
        if (secVal != null && secVal > 0) return secVal

        return -1
    }

    fun extractPlaylistId(rawInput: String): String? {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return null
        val listParam = Regex("""[?&]list=([A-Za-z0-9_-]{10,64})""").find(trimmed)?.groupValues?.getOrNull(1)
        if (!listParam.isNullOrBlank()) return listParam
        if (Regex("""^[A-Za-z0-9_-]{12,64}$""").matches(trimmed)) {
            return trimmed
        }
        return null
    }

    fun extractPlaylistVideoIdFromUrl(url: String?): String? {
        if (url.isNullOrBlank()) return null
        return Regex("""(?:v=|/shorts/|youtu\.be/|/embed/)([A-Za-z0-9_-]{11})""")
            .find(url)
            ?.groupValues
            ?.getOrNull(1)
    }
}
