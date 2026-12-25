package com.royalyt.music.ui.components

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import com.royalyt.music.util.ads.AdTargetingManager
import com.startapp.sdk.ads.nativead.NativeAdDetails

/**
 * YouTube-style Start.io Native Ad Card that seamlessly blends with dark and light feeds.
 * - Includes large 4:3 media preview, advertiser icon, title, short description,
 *   clear "Sponsored" badge, and crisp CTA button (Install / Learn more).
 * - Uses Start.io native view registration overlay for genuine impression & click tracking.
 * - Collapses completely (0.dp) if null or blocked by the family-safe filter.
 */
@Composable
fun StartIoNativeAdCard(
    nativeAd: NativeAdDetails?,
    isDarkTheme: Boolean = false,
    edgeToEdge: Boolean = false,
    slotTag: String = "native_ad_card",
    modifier: Modifier = Modifier
) {
    if (nativeAd == null || !AdTargetingManager.isSafeNativeAd(nativeAd)) return

    val context = LocalContext.current
    val titleText = remember(nativeAd) { nativeAd.title.orEmpty().trim() }
    val descriptionText = remember(nativeAd) { nativeAd.description.orEmpty().trim() }
    val ctaText = remember(nativeAd) {
        nativeAd.callToAction?.trim()?.takeIf { it.isNotEmpty() }
            ?: if (nativeAd.isApp) "Install" else "Learn more"
    }
    val mainImageUrl = remember(nativeAd) {
        nativeAd.imageUrl?.takeIf { it.isNotBlank() }
            ?: nativeAd.secondaryImageUrl?.takeIf { it.isNotBlank() }
    }
    val iconUrl = remember(nativeAd) {
        nativeAd.secondaryImageUrl?.takeIf { it.isNotBlank() }
            ?: nativeAd.imageUrl?.takeIf { it.isNotBlank() }
    }

    var registeredView by remember(nativeAd) { mutableStateOf<View?>(null) }

    DisposableEffect(nativeAd, registeredView) {
        onDispose {
            runCatching { nativeAd.unregisterView() }
        }
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(slotTag),
        shape = if (edgeToEdge) RoundedCornerShape(0.dp) else RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // 4:3 Media Preview so Sponsored ads stand out from 16:9 video thumbnails
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(4f / 3f)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    if (!mainImageUrl.isNullOrBlank()) {
                        val req = remember(context, mainImageUrl) {
                            ImageRequest.Builder(context)
                                .data(mainImageUrl)
                                .size(640, 480)
                                .precision(Precision.INEXACT)
                                .crossfade(false)
                                .build()
                        }
                        AsyncImage(
                            model = req,
                            contentDescription = titleText.ifBlank { "Sponsored ad" },
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    }
                    if (isDarkTheme) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.10f))
                        )
                    }

                    // Crisp "Sponsored" pill badge at bottom-left of media
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(10.dp),
                        shape = RoundedCornerShape(6.dp),
                        color = Color.Black.copy(alpha = 0.78f)
                    ) {
                        Text(
                            text = "Sponsored",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFFAD141),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }

                // Bottom metadata row matching YouTubeFeedVideoCard rhythm
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!iconUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = iconUrl,
                            contentDescription = "Advertiser icon",
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Public,
                                contentDescription = "Sponsored",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = titleText.ifBlank { "Sponsored" },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (descriptionText.isNotEmpty()) {
                            Text(
                                text = descriptionText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.height(1.dp))
                        Text(
                            text = "Sponsored" + (nativeAd.category?.takeIf { it.isNotBlank() && AdTargetingManager.isSafeText(it) }?.let { " • $it" } ?: ""),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(modifier = Modifier.width(10.dp))

                    Button(
                        onClick = { registeredView?.performClick() },
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier.height(48.dp)
                    ) {
                        Text(
                            text = ctaText,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                }
            }

            // Full-card native overlay registered with Start.io for real impression + click tracking
            AndroidView(
                modifier = Modifier.matchParentSize(),
                factory = { ctx ->
                    FrameLayout(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        isClickable = true
                        isFocusable = false
                        contentDescription = "$titleText - Sponsored"
                        registeredView = this
                        runCatching {
                            nativeAd.registerViewForInteraction(this)
                        }
                    }
                },
                update = { view ->
                    registeredView = view
                }
            )
        }
    }
}
