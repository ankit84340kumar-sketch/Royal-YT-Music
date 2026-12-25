package com.royalyt.music.data.repository

import com.royalyt.music.data.local.TrackEntity

/**
 * Starter catalog seed extracted from MusicRepository for modular maintainability (SN2).
 */
internal object StarterCatalogData {

    fun buildVerifiedYouTubeAndAudioCatalog(): List<TrackEntity> = listOf(
        TrackEntity(
            id = "yt_BddP6PYo2gs",
            youtubeVideoId = "BddP6PYo2gs",
            title = "Kesariya - Brahmastra",
            artist = "Arijit Singh, Pritam",
            album = "Brahmastra",
            durationSec = 268,
            thumbnailUrl = "https://i.ytimg.com/vi/BddP6PYo2gs/hqdefault.jpg",
            remoteAudioUrl = "yt_stream://BddP6PYo2gs",
            category = "Hindi",
            bitrateKbps = 320,
            isFavorite = true
        ),
        TrackEntity(
            id = "yt_IJq0yyWug1k",
            youtubeVideoId = "IJq0yyWug1k",
            title = "Tum Hi Ho - Aashiqui 2",
            artist = "Arijit Singh, Mithoon",
            album = "Aashiqui 2",
            durationSec = 262,
            thumbnailUrl = "https://i.ytimg.com/vi/IJq0yyWug1k/hqdefault.jpg",
            remoteAudioUrl = "yt_stream://IJq0yyWug1k",
            category = "Hindi",
            bitrateKbps = 320,
            isFavorite = true
        ),
        TrackEntity(
            id = "yt_RLzC55ai0eo",
            youtubeVideoId = "RLzC55ai0eo",
            title = "Heeriye (Official Audio)",
            artist = "Jasleen Royal, Arijit Singh",
            album = "Heeriye",
            durationSec = 199,
            thumbnailUrl = "https://i.ytimg.com/vi/RLzC55ai0eo/hqdefault.jpg",
            remoteAudioUrl = "yt_stream://RLzC55ai0eo",
            category = "Hindi",
            bitrateKbps = 320
        ),
        TrackEntity(
            id = "yt_dCmp56tSSmA",
            youtubeVideoId = "dCmp56tSSmA",
            title = "Lover - Official Audio",
            artist = "Diljit Dosanjh",
            album = "MoonChild Era",
            durationSec = 190,
            thumbnailUrl = "https://i.ytimg.com/vi/dCmp56tSSmA/hqdefault.jpg",
            remoteAudioUrl = "yt_stream://dCmp56tSSmA",
            category = "Punjabi",
            bitrateKbps = 320
        ),
        TrackEntity(
            id = "yt_cl0a3i2wFcc",
            youtubeVideoId = "cl0a3i2wFcc",
            title = "G.O.A.T. (Official Audio)",
            artist = "Diljit Dosanjh",
            album = "G.O.A.T.",
            durationSec = 224,
            thumbnailUrl = "https://i.ytimg.com/vi/cl0a3i2wFcc/hqdefault.jpg",
            remoteAudioUrl = "yt_stream://cl0a3i2wFcc",
            category = "Punjabi",
            bitrateKbps = 320
        ),
        TrackEntity(
            id = "yt_kw4tT7SCmaY",
            youtubeVideoId = "kw4tT7SCmaY",
            title = "Afreen Afreen - Coke Studio",
            artist = "Rahat Fateh Ali Khan, Momina Mustehsan",
            album = "Coke Studio Season 9",
            durationSec = 405,
            thumbnailUrl = "https://i.ytimg.com/vi/kw4tT7SCmaY/hqdefault.jpg",
            remoteAudioUrl = "yt_stream://kw4tT7SCmaY",
            category = "Urdu",
            bitrateKbps = 320
        ),
        TrackEntity(
            id = "yt_5Eqb_-j3FDA",
            youtubeVideoId = "5Eqb_-j3FDA",
            title = "Pasoori - Coke Studio",
            artist = "Ali Sethi, Shae Gill",
            album = "Coke Studio Season 14",
            durationSec = 276,
            thumbnailUrl = "https://i.ytimg.com/vi/5Eqb_-j3FDA/hqdefault.jpg",
            remoteAudioUrl = "yt_stream://5Eqb_-j3FDA",
            category = "Urdu",
            bitrateKbps = 320
        )
    )
}
