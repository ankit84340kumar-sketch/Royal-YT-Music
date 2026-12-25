package com.royalyt.music.ui.player

/**
 * Lightweight video color grading state shared between FullScreenPlayerSheet
 * and the modular DisplaySettingsSheet under `ui/player/menu/`.
 */
data class VideoColorGrading(
    val brightness: Float = 0f,     // -0.4f .. +0.4f
    val contrast: Float = 1f,       // 0.6f .. 1.6f
    val saturation: Float = 1f,     // 0.0f .. 1.8f
    val movieMode: Boolean = false
)
