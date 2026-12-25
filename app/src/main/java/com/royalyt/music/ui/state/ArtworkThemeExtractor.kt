package com.royalyt.music.ui.state

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Collections

/**
 * SN48: Dynamic Artwork Color Extraction on Dispatchers.Default with bounded LRU cache.
 * Computes an adaptive rich backdrop color from track thumbnails without palette jitter.
 */
object ArtworkThemeExtractor {

    private val colorCache: MutableMap<String, Color> = Collections.synchronizedMap(
        object : LinkedHashMap<String, Color>(40, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Color>?): Boolean {
                return size > 40
            }
        }
    )

    suspend fun extractDominantColor(
        context: Context,
        imageUrl: String,
        fallbackColor: Color = Color(0xFF280D16)
    ): Color {
        val key = imageUrl.trim()
        if (key.isBlank()) return fallbackColor
        colorCache[key]?.let { return it }

        return withContext(Dispatchers.Default) {
            val extracted = runCatching {
                val request = ImageRequest.Builder(context)
                    .data(key)
                    .size(48)
                    .allowHardware(false)
                    .build()
                val result = context.imageLoader.execute(request) as? SuccessResult
                val bitmap = (result?.drawable as? BitmapDrawable)?.bitmap ?: return@runCatching fallbackColor
                computeRichAccentColor(bitmap, fallbackColor)
            }.getOrDefault(fallbackColor)

            colorCache[key] = extracted
            extracted
        }
    }

    private fun computeRichAccentColor(bitmap: Bitmap, fallback: Color): Color {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return fallback

        var weightedR = 0.0
        var weightedG = 0.0
        var weightedB = 0.0
        var totalWeight = 0.0

        val stepX = (w / 12).coerceAtLeast(1)
        val stepY = (h / 12).coerceAtLeast(1)
        val hsv = FloatArray(3)

        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                val px = bitmap.getPixel(x, y)
                val alpha = (px ushr 24) and 0xFF
                if (alpha > 180) {
                    android.graphics.Color.colorToHSV(px, hsv)
                    val sat = hsv[1]
                    val value = hsv[2]
                    // Prefer saturated mid-tone pixels over pure black/white borders
                    if (value in 0.14f..0.90f) {
                        val weight = 0.35 + (sat * 2.4)
                        weightedR += ((px ushr 16) and 0xFF) * weight
                        weightedG += ((px ushr 8) and 0xFF) * weight
                        weightedB += (px and 0xFF) * weight
                        totalWeight += weight
                    }
                }
                x += stepX
            }
            y += stepY
        }

        if (totalWeight <= 0.0) return fallback
        val avgR = (weightedR / totalWeight).toInt().coerceIn(0, 255)
        val avgG = (weightedG / totalWeight).toInt().coerceIn(0, 255)
        val avgB = (weightedB / totalWeight).toInt().coerceIn(0, 255)

        val avgColor = android.graphics.Color.rgb(avgR, avgG, avgB)
        android.graphics.Color.colorToHSV(avgColor, hsv)
        // Clamp brightness/saturation so dark player overlay stays legible and refined
        hsv[1] = (hsv[1] * 1.15f).coerceIn(0.28f, 0.85f)
        hsv[2] = hsv[2].coerceIn(0.22f, 0.46f)
        val tuned = android.graphics.Color.HSVToColor(hsv)
        return Color(tuned)
    }

    fun blendWithSurface(accent: Color, base: Color, ratio: Float = 0.65f): Color {
        val t = ratio.coerceIn(0f, 1f)
        val inv = 1f - t
        return Color(
            red = accent.red * t + base.red * inv,
            green = accent.green * t + base.green * inv,
            blue = accent.blue * t + base.blue * inv,
            alpha = 1f
        )
    }

    fun toArgbInt(color: Color): Int = color.toArgb()
}
