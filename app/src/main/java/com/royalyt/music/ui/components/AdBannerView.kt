package com.royalyt.music.ui.components

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.royalyt.music.data.local.YouTubeAuthSessionManager
import com.royalyt.music.util.ads.AdManager
import com.royalyt.music.util.ads.AdTargetingManager
import com.startapp.sdk.ads.banner.Banner
import com.startapp.sdk.ads.banner.BannerListener

/**
 * Reusable Start.io (StartApp) Banner Ad hosted inside Jetpack Compose.
 * - Attaches BannerListener + AdPreferences (with testMode) and reports
 *   exact diagnostics to AdManager.
 * - Collapses completely to 0.dp height until an ad is received (and whenever it fails to fill)
 *   so no blank space ever remains.
 */
@Composable
fun StartIoBannerAd(
    placement: String = "bottom_banner",
    modifier: Modifier = Modifier
) {
    if (YouTubeAuthSessionManager.isSoftwareOrEmulatorGpu()) {
        return
    }
    var hasLoadedBanner by remember(placement) { mutableStateOf(false) }

    DisposableEffect(placement) {
        onDispose {
            AdManager.reportBannerDetached()
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (hasLoadedBanner) {
                    Modifier
                        .wrapContentHeight()
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                } else {
                    Modifier.height(1.dp)
                }
            )
            .testTag("startio_banner_ad"),
        contentAlignment = Alignment.Center
    ) {
        AndroidView(
            modifier = Modifier
                .fillMaxWidth()
                .wrapContentHeight(),
            factory = { context ->
                val container = FrameLayout(context).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                }
                val adView: View = try {
                    AdManager.reportBannerAttempt(placement)
                    Banner(context).apply {
                        layoutParams = FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.WRAP_CONTENT,
                            FrameLayout.LayoutParams.WRAP_CONTENT,
                            Gravity.CENTER_HORIZONTAL
                        )
                        setAdPreferences(
                            AdTargetingManager.buildAdPreferences(
                                AdTargetingManager.resolveHomeKeywords(null)
                            )
                        )
                        setBannerListener(object : BannerListener {
                            override fun onReceiveAd(view: View?) {
                                hasLoadedBanner = true
                                container.visibility = View.VISIBLE
                                AdManager.reportBannerLoaded(placement)
                            }

                            override fun onFailedToReceiveAd(view: View?) {
                                hasLoadedBanner = false
                                container.visibility = View.GONE
                                AdManager.reportBannerFailed(placement, errorMessage)
                            }

                            override fun onImpression(view: View?) = Unit
                            override fun onClick(view: View?) = Unit
                        })
                    }.also { banner ->
                        container.addView(banner)
                        banner.loadAd(320, 50)
                    }
                } catch (t: Throwable) {
                    hasLoadedBanner = false
                    container.visibility = View.GONE
                    AdManager.reportBannerFailed(placement, t.message ?: t.javaClass.simpleName)
                    View(context).apply {
                        layoutParams = FrameLayout.LayoutParams(0, 0)
                    }.also { fallback ->
                        container.addView(fallback)
                    }
                }
                container
            }
        )
    }
}
