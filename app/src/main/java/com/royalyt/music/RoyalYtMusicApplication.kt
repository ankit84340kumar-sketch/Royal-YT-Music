package com.royalyt.music

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.os.Build
import android.os.StrictMode
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import coil.request.CachePolicy
import com.royalyt.music.data.local.YouTubeAuthSessionManager
import com.royalyt.music.data.remote.LyricsAndSponsorBlockRepository
import com.royalyt.music.data.repository.AppDiagnosticLogger
import com.royalyt.music.util.permissions.NotificationChannelManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Global Application class:
 * - Installs crash diagnostics logger and debug log-only StrictMode
 * - Initializes notification channels & offline lyrics cache strictly off the Main Thread
 * - Uses standard Android system DNS with short timeouts (no custom DoH/Family DNS stalling)
 * - Tunes Coil RAM/Disk caches for low-RAM devices & smooth 120 FPS artwork rendering
 */
class RoyalYtMusicApplication : Application(), ImageLoaderFactory {

    private val appIoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG) {
            StrictMode.setThreadPolicy(
                StrictMode.ThreadPolicy.Builder()
                    .detectDiskReads()
                    .detectDiskWrites()
                    .detectNetwork()
                    .penaltyLog()
                    .build()
            )
            StrictMode.setVmPolicy(
                StrictMode.VmPolicy.Builder()
                    .detectLeakedSqlLiteObjects()
                    .detectLeakedClosableObjects()
                    .penaltyLog()
                    .build()
            )
        }
        AppDiagnosticLogger.installUncaughtExceptionHook()
        try {
            // Start.io SDK 6.0.0 removed Splash/Return ads entirely; disable auto-interstitials
            // before init so startup (Notification Permission -> What's New -> Home) stays unobstructed.
            com.startapp.sdk.adsbase.StartAppAd.disableAutoInterstitial()
            // TEMPORARY TEST MODE OVERRIDE: enabled in release builds too so device testing
            // confirms Banner, 7-item Native, and Download Interstitial placements render cleanly.
            com.startapp.sdk.adsbase.StartAppSDK.setTestAdsEnabled(true)
            android.util.Log.i("RoyalAdsDebug", "SDK Init: Initializing StartAppSDK (appId=211597300, testAds=true)")
            com.startapp.sdk.adsbase.StartAppSDK.initParams(this, "211597300")
                .setCallback {
                    com.royalyt.music.util.ads.AdManager.onSdkInitialized(this@RoyalYtMusicApplication)
                }
                .init()
        } catch (t: Throwable) {
            android.util.Log.e("RoyalAdsDebug", "SDK Init: Failed (${t.message})", t)
        }
        appIoScope.launch {
            runCatching { com.royalyt.music.util.ads.AdTargetingManager.init(this@RoyalYtMusicApplication) }
            runCatching { LyricsAndSponsorBlockRepository.initOfflineCache(this@RoyalYtMusicApplication) }
            runCatching { com.royalyt.music.data.repository.ChannelMetadataCache.init(this@RoyalYtMusicApplication) }
            runCatching { NotificationChannelManager.createAllChannels(this@RoyalYtMusicApplication) }
            runCatching { com.royalyt.music.data.CacheManager.autoTrimCacheIfNeeded(this@RoyalYtMusicApplication) }
        }
    }

    override fun newImageLoader(): ImageLoader {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val isLowRam = am?.isLowRamDevice == true || Build.VERSION.SDK_INT <= Build.VERSION_CODES.S
        val memPercent = if (isLowRam) 0.12 else 0.18
        val diskBytes = if (isLowRam) 60L * 1024L * 1024L else 96L * 1024L * 1024L
        val imageHttpClient = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()

        return ImageLoader.Builder(this)
            .okHttpClient(imageHttpClient)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(memPercent)
                    .strongReferencesEnabled(!isLowRam)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(cacheDir, "royal_yt_thumb_cache"))
                    .maxSizeBytes(diskBytes)
                    .build()
            }
            .memoryCachePolicy(CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.ENABLED)
            .networkCachePolicy(CachePolicy.ENABLED)
            .respectCacheHeaders(false)
            .allowRgb565(isLowRam)
            .allowHardware(Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !YouTubeAuthSessionManager.isSoftwareOrEmulatorGpu())
            .crossfade(false)
            .build()
    }
}

object RoyalThumbnailHelper {
    fun hdUrl(videoId: String, fallbackUrl: String): String {
        val clean = videoId.removePrefix("yt_live_").removePrefix("yt_").trim()
        if (clean.length == 11) {
            return "https://i.ytimg.com/vi/$clean/hq720.jpg"
        }
        return fallbackUrl
    }

    fun standardUrl(videoId: String, fallbackUrl: String): String {
        val clean = videoId.removePrefix("yt_live_").removePrefix("yt_").trim()
        if (clean.length == 11) {
            return "https://i.ytimg.com/vi/$clean/hqdefault.jpg"
        }
        return fallbackUrl
    }
}
