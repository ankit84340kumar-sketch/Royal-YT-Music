package com.royalyt.music.data.remote

import com.royalyt.music.data.local.*
import com.royalyt.music.data.remote.*
import com.royalyt.music.data.repository.*
import com.royalyt.music.util.network.ContentSafetyFilter
import com.royalyt.music.util.network.NetworkMonitor
import com.royalyt.music.util.permissions.NotificationChannelManager

import org.json.JSONObject

data class InnerTubeClientSpec(
    val clientName: String,
    val clientNameNumber: String,
    val clientVersion: String,
    val userAgent: String,
    val acceptsWebAuth: Boolean,
    val isEmbedded: Boolean = false
)

/**
 * Centralized InnerTube client specs and User-Agent mapping for YouTube extraction.
 */
object YouTubeClientConfig {
    const val NEWPIPE_VERSION_LABEL = "NewPipe v0.27.1"
    const val NEWPIPE_CLIENT_TAG = "NewPipe-v0.27.1"

    const val DEFAULT_STREAM_USER_AGENT =
        YouTubeAuthSessionManager.CLEAN_CHROME_MOBILE_USER_AGENT
    const val ANDROID_STREAM_USER_AGENT =
        "com.google.android.youtube/21.08.35 (Linux; U; Android 15; en_US) gzip"
    const val ANDROID_VR_USER_AGENT =
        "com.google.android.apps.youtube.vr.oculus/1.71.26 (Linux; U; Android 14; eureka-user Build/UP1A.231005.007) gzip"
    const val IOS_STREAM_USER_AGENT =
        "com.google.ios.youtube/21.08.3 (iPhone17,2; U; CPU iOS 18_6 like Mac OS X; en_US)"
    const val TV_EMBEDDED_USER_AGENT =
        "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version"
    const val WEB_EMBEDDED_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/136.0.0.0 Safari/537.36"
    const val WEB_DESKTOP_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:137.0) Gecko/20100101 Firefox/137.0"
    const val WEB_SEARCH_CLIENT_VERSION = "2.20260301.01.00"

    val INNERTUBE_PLAYER_CLIENTS: List<InnerTubeClientSpec> = listOf(
        InnerTubeClientSpec(
            clientName = "ANDROID_VR",
            clientNameNumber = "28",
            clientVersion = "1.71.26",
            userAgent = ANDROID_VR_USER_AGENT,
            acceptsWebAuth = false
        ),
        InnerTubeClientSpec(
            clientName = "IOS",
            clientNameNumber = "5",
            clientVersion = "21.08.3",
            userAgent = IOS_STREAM_USER_AGENT,
            acceptsWebAuth = false
        ),
        InnerTubeClientSpec(
            clientName = "TVHTML5",
            clientNameNumber = "7",
            clientVersion = "7.20260301.16.00",
            userAgent = TV_EMBEDDED_USER_AGENT,
            acceptsWebAuth = true
        ),
        InnerTubeClientSpec(
            clientName = "ANDROID",
            clientNameNumber = "3",
            clientVersion = "21.08.35",
            userAgent = ANDROID_STREAM_USER_AGENT,
            acceptsWebAuth = false
        ),
        InnerTubeClientSpec(
            clientName = "TVHTML5_SIMPLY_EMBEDDED_PLAYER",
            clientNameNumber = "85",
            clientVersion = "2.0",
            userAgent = TV_EMBEDDED_USER_AGENT,
            acceptsWebAuth = true,
            isEmbedded = true
        ),
        InnerTubeClientSpec(
            clientName = "WEB_EMBEDDED_PLAYER",
            clientNameNumber = "56",
            clientVersion = "1.20260301.01.00",
            userAgent = WEB_EMBEDDED_USER_AGENT,
            acceptsWebAuth = true,
            isEmbedded = true
        ),
        InnerTubeClientSpec(
            clientName = "WEB_REMIX",
            clientNameNumber = "67",
            clientVersion = "1.20260301.01.00",
            userAgent = WEB_DESKTOP_USER_AGENT,
            acceptsWebAuth = true
        ),
        InnerTubeClientSpec(
            clientName = "MWEB",
            clientNameNumber = "2",
            clientVersion = "2.20260301.01.00",
            userAgent = DEFAULT_STREAM_USER_AGENT,
            acceptsWebAuth = true
        )
    )

    fun isMobileClientStreamUrl(streamUrl: String): Boolean {
        val upper = streamUrl.uppercase()
        return upper.contains("C=ANDROID_VR") ||
            upper.contains("C=IOS") ||
            upper.contains("C=ANDROID_MUSIC") ||
            upper.contains("C=ANDROID&") ||
            upper.endsWith("C=ANDROID")
    }

    fun resolveMatchedUserAgentForStreamUrl(streamUrl: String, fallbackUserAgent: String): String {
        val upper = streamUrl.uppercase()
        return when {
            upper.contains("C=MWEB") -> DEFAULT_STREAM_USER_AGENT
            upper.contains("C=ANDROID_VR") -> ANDROID_VR_USER_AGENT
            upper.contains("C=IOS") -> IOS_STREAM_USER_AGENT
            upper.contains("C=TVHTML5") -> TV_EMBEDDED_USER_AGENT
            upper.contains("C=WEB_EMBEDDED") -> WEB_EMBEDDED_USER_AGENT
            upper.contains("C=WEB_REMIX") -> WEB_DESKTOP_USER_AGENT
            upper.contains("C=ANDROID_MUSIC") || upper.contains("C=ANDROID") -> ANDROID_STREAM_USER_AGENT
            upper.contains("C=WEB") -> WEB_DESKTOP_USER_AGENT
            else -> fallbackUserAgent
        }
    }

    fun buildClientContextJson(spec: InnerTubeClientSpec, visitorData: String? = null): JSONObject {
        return JSONObject().apply {
            put("clientName", spec.clientName)
            put("clientVersion", spec.clientVersion)
            put("hl", "en")
            put("gl", "IN")
            if (!visitorData.isNullOrBlank()) {
                put("visitorData", visitorData)
            }
            when (spec.clientName) {
                "ANDROID_VR" -> {
                    put("androidSdkVersion", 34)
                    put("deviceMake", "Oculus")
                    put("deviceModel", "Quest 3")
                    put("osName", "Android")
                    put("osVersion", "14")
                }
                "ANDROID" -> {
                    put("androidSdkVersion", 35)
                    put("osName", "Android")
                    put("osVersion", "15")
                }
                "IOS" -> {
                    put("deviceMake", "Apple")
                    put("deviceModel", "iPhone17,2")
                    put("osName", "iPhone")
                    put("osVersion", "18.6.0.22G84")
                }
                "TVHTML5" -> {
                    put("platform", "TV")
                    put("clientFormFactor", "LARGE_FORM_FACTOR")
                }
                "TVHTML5_SIMPLY_EMBEDDED_PLAYER" -> {
                    put("platform", "TV")
                    put("clientScreen", "EMBED")
                }
                "WEB_EMBEDDED_PLAYER" -> {
                    put("platform", "DESKTOP")
                    put("clientScreen", "EMBED")
                }
                "WEB_REMIX" -> {
                    put("platform", "DESKTOP")
                }
                else -> {
                    put("platform", "MOBILE")
                }
            }
        }
    }
}
