package com.royalyt.music.util.ads

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import com.royalyt.music.data.local.YouTubeAuthSessionManager
import com.royalyt.music.data.repository.AppDiagnosticLogger
import com.startapp.sdk.ads.nativead.NativeAdDetails
import com.startapp.sdk.ads.nativead.StartAppNativeAd
import com.startapp.sdk.adsbase.Ad
import com.startapp.sdk.adsbase.StartAppAd
import com.startapp.sdk.adsbase.adlisteners.AdDisplayListener
import com.startapp.sdk.adsbase.adlisteners.AdEventListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

data class AdDiagnosticsSnapshot(
    val sdkInitialized: Boolean = false,
    val testModeEnabled: Boolean = true,
    val bannerRequests: Int = 0,
    val bannerLastResult: String = "Not attached yet",
    val homeNativeRequests: Int = 0,
    val homeNativeLastResult: String = "Not requested yet",
    val searchNativeRequests: Int = 0,
    val searchNativeLastResult: String = "Not requested yet",
    val interstitialRequests: Int = 0,
    val interstitialLastResult: String = "Not requested yet"
)

/**
 * Smart Start.io SDK 6.x ad coordinator for Royal YT Music:
 * - Waits strictly for StartAppSDK init callback before issuing any ad requests.
 * - Preloads the next Interstitial safely in the background after init (2s delay)
 *   and on Download picker / after close, so Download taps open instantly.
 * - Never triggers full-screen interstitials during active background audio-only or lock-screen playback.
 * - Fetches family-safe, keyword-targeted Native Ads for Home (every 7 items) & Search (every 5 items).
 * - Captures exact Start.io response/error reasons for Banner, Native, and Interstitial placements.
 */
object AdManager {
    private const val TAG = "RoyalAdsDebug"
    private const val TEMPORARY_DIAGNOSTIC_TOASTS = true
    private const val INIT_PRELOAD_DELAY_MS = 2_000L
    private const val MIN_INTERSTITIAL_COOLDOWN_MS = 45_000L
    // TEMPORARY 15s BACKOFF OVERRIDE (normally 180_000L) for rapid real-device verification.
    private const val FAILED_LOAD_BACKOFF_MS = 15_000L
    private const val HOME_NATIVE_BATCH_SIZE = 4
    private const val SEARCH_NATIVE_BATCH_SIZE = 3

    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeDebugToast: Toast? = null
    private var appContextRef: WeakReference<Context>? = null
    private var activityRef: WeakReference<Activity>? = null

    private var preloadedInterstitial: StartAppAd? = null
    private val _sdkReady = MutableStateFlow(false)
    val sdkReady: StateFlow<Boolean> = _sdkReady.asStateFlow()

    private val _isBannerVisible = MutableStateFlow(false)
    val isBannerVisible: StateFlow<Boolean> = _isBannerVisible.asStateFlow()

    private val _diagnostics = MutableStateFlow(AdDiagnosticsSnapshot())
    val diagnostics: StateFlow<AdDiagnosticsSnapshot> = _diagnostics.asStateFlow()

    private val isInterstitialLoading = AtomicBoolean(false)
    private val lastInterstitialShownMs = AtomicLong(0L)
    private val lastInterstitialFailedMs = AtomicLong(0L)

    private val isHomeNativeLoading = AtomicBoolean(false)
    private val lastHomeNativeFailedMs = AtomicLong(0L)
    private var lastHomeKeywords: String = ""
    private val _homeNativeAds = MutableStateFlow<List<NativeAdDetails>>(emptyList())
    val homeNativeAds: StateFlow<List<NativeAdDetails>> = _homeNativeAds.asStateFlow()

    private val isSearchNativeLoading = AtomicBoolean(false)
    private val lastSearchNativeFailedMs = AtomicLong(0L)
    private var lastSearchKeywords: String = ""
    private val _searchNativeAds = MutableStateFlow<List<NativeAdDetails>>(emptyList())
    val searchNativeAds: StateFlow<List<NativeAdDetails>> = _searchNativeAds.asStateFlow()

    fun onSdkInitialized(context: Context? = null) {
        context?.applicationContext?.let { appContextRef = WeakReference(it) }
        _sdkReady.value = true
        _diagnostics.update { it.copy(sdkInitialized = true, testModeEnabled = true) }
        if (YouTubeAuthSessionManager.isSoftwareOrEmulatorGpu()) {
            val msg = "Emulator detected: ads skipped here (active on real device)"
            _diagnostics.update {
                it.copy(
                    bannerLastResult = msg,
                    homeNativeLastResult = msg,
                    searchNativeLastResult = msg,
                    interstitialLastResult = msg
                )
            }
            Log.i(TAG, "SDK Init: Ready ($msg)")
            return
        }
        emitDebugStatus(appContextRef?.get(), "SDK Init: Ready")
        mainHandler.postDelayed({
            val ctx = appContextRef?.get() ?: activityRef?.get()?.applicationContext ?: return@postDelayed
            preloadInterstitialIfAllowed(ctx)
        }, INIT_PRELOAD_DELAY_MS)
    }

    fun reportBannerAttempt(placement: String) {
        _diagnostics.update {
            it.copy(
                bannerRequests = it.bannerRequests + 1,
                bannerLastResult = "Requesting ($placement)..."
            )
        }
        Log.i(TAG, "Banner: Loading ($placement)")
    }

    fun reportBannerLoaded(placement: String) {
        _isBannerVisible.value = true
        _diagnostics.update {
            it.copy(bannerLastResult = "LOADED ($placement)")
        }
        emitDebugStatus(appContextRef?.get(), "Banner: Loaded ($placement)")
    }

    fun reportBannerFailed(placement: String, errorMessage: String?) {
        _isBannerVisible.value = false
        val reason = errorMessage?.takeIf { it.isNotBlank() } ?: "No fill from Start.io server"
        _diagnostics.update {
            it.copy(bannerLastResult = "FAILED ($placement): $reason")
        }
        emitDebugStatus(appContextRef?.get(), "Banner: Failed ($reason)", isError = true)
        AppDiagnosticLogger.recordError("StartIoBanner", "Banner failed ($placement)", reason)
    }

    fun reportBannerDetached() {
        _isBannerVisible.value = false
    }

    fun prepareInterstitialForDownload(context: Context) {
        val appCtx = context.applicationContext
        appContextRef = WeakReference(appCtx)
        preloadInterstitialIfAllowed(appCtx)
    }

    fun registerActivity(activity: Activity) {
        activityRef = WeakReference(activity)
        appContextRef = WeakReference(activity.applicationContext)
    }

    fun clearActivity(activity: Activity) {
        if (activityRef?.get() === activity) {
            activityRef = null
        }
    }

    fun onDownloadTapped(
        isForeground: Boolean,
        isAudioOnlyActive: Boolean
    ) {
        if (!isForeground) {
            _diagnostics.update { it.copy(interstitialLastResult = "Skipped: app not in foreground") }
            return
        }
        if (isAudioOnlyActive) {
            _diagnostics.update { it.copy(interstitialLastResult = "Skipped: background audio-only protection") }
            return
        }
        showInterstitialIfAllowed()
    }

    fun ensureHomeNativeAds(context: Context, selectedCategory: String) {
        val appCtx = context.applicationContext
        appContextRef = WeakReference(appCtx)
        if (YouTubeAuthSessionManager.isSoftwareOrEmulatorGpu()) {
            _diagnostics.update {
                it.copy(homeNativeLastResult = "Skipped on emulator (active on real device)")
            }
            return
        }
        if (!_sdkReady.value) {
            _diagnostics.update { it.copy(homeNativeLastResult = "Waiting for StartAppSDK init") }
            return
        }
        if (!isNetworkConnected(appCtx)) {
            _diagnostics.update { it.copy(homeNativeLastResult = "Skipped: no validated internet") }
            return
        }

        val keywords = AdTargetingManager.resolveHomeKeywords(selectedCategory)
        val now = System.currentTimeMillis()
        val lastFail = lastHomeNativeFailedMs.get()
        if (lastFail != 0L && now - lastFail < FAILED_LOAD_BACKOFF_MS) return

        val hasAds = _homeNativeAds.value.isNotEmpty()
        if (hasAds && keywords == lastHomeKeywords) return
        if (!isHomeNativeLoading.compareAndSet(false, true)) return

        lastHomeKeywords = keywords
        _diagnostics.update {
            it.copy(
                homeNativeRequests = it.homeNativeRequests + 1,
                homeNativeLastResult = "Requesting ($keywords)..."
            )
        }
        emitDebugStatus(appCtx, "Native Ad: Loading (Home)")

        try {
            val adContext = activityRef?.get() ?: appCtx
            val nativeAd = StartAppNativeAd(adContext)
            val prefs = AdTargetingManager.buildNativeAdPreferences(
                keywords = keywords,
                adsCount = HOME_NATIVE_BATCH_SIZE
            )
            nativeAd.loadAd(prefs, object : AdEventListener {
                override fun onReceiveAd(p0: Ad) {
                    isHomeNativeLoading.set(false)
                    lastHomeNativeFailedMs.set(0L)
                    val rawAds = runCatching { nativeAd.nativeAds.orEmpty() }.getOrDefault(emptyList())
                    val safeList = rawAds.filter { AdTargetingManager.isSafeNativeAd(it) }
                    if (safeList.isNotEmpty()) {
                        _homeNativeAds.value = safeList
                        _diagnostics.update {
                            it.copy(homeNativeLastResult = "LOADED (${safeList.size} ads)")
                        }
                        emitDebugStatus(appCtx, "Native Ad: Loaded (${safeList.size})")
                    } else {
                        val reason = p0.errorMessage?.takeIf { it.isNotBlank() }
                            ?: if (rawAds.isEmpty()) "0 ads returned (No fill)" else "Filtered by safety check"
                        lastHomeNativeFailedMs.set(System.currentTimeMillis())
                        _diagnostics.update {
                            it.copy(homeNativeLastResult = "EMPTY: $reason")
                        }
                        emitDebugStatus(appCtx, "Native Ad: Failed ($reason)", isError = true)
                        AppDiagnosticLogger.recordError("StartIoNative", "Home Native empty", reason)
                    }
                }

                override fun onFailedToReceiveAd(p0: Ad?) {
                    isHomeNativeLoading.set(false)
                    lastHomeNativeFailedMs.set(System.currentTimeMillis())
                    val reason = p0?.errorMessage?.takeIf { it.isNotBlank() } ?: "No fill from Start.io server"
                    _diagnostics.update {
                        it.copy(homeNativeLastResult = "FAILED: $reason")
                    }
                    emitDebugStatus(appCtx, "Native Ad: Failed ($reason)", isError = true)
                    AppDiagnosticLogger.recordError("StartIoNative", "Home Native failed", reason)
                }
            })
        } catch (t: Throwable) {
            isHomeNativeLoading.set(false)
            lastHomeNativeFailedMs.set(System.currentTimeMillis())
            val reason = t.message ?: t.javaClass.simpleName
            _diagnostics.update { it.copy(homeNativeLastResult = "EXCEPTION: $reason") }
            emitDebugStatus(appCtx, "Native Ad: Failed ($reason)", isError = true)
            AppDiagnosticLogger.recordError("StartIoNative", "Home Native exception", reason, t)
        }
    }

    fun ensureSearchNativeAds(context: Context, rawQuery: String) {
        val appCtx = context.applicationContext
        appContextRef = WeakReference(appCtx)
        if (YouTubeAuthSessionManager.isSoftwareOrEmulatorGpu()) {
            _diagnostics.update {
                it.copy(searchNativeLastResult = "Skipped on emulator (active on real device)")
            }
            return
        }
        if (!_sdkReady.value) {
            _diagnostics.update { it.copy(searchNativeLastResult = "Waiting for StartAppSDK init") }
            return
        }
        if (!isNetworkConnected(appCtx)) {
            _diagnostics.update { it.copy(searchNativeLastResult = "Skipped: no validated internet") }
            return
        }

        AdTargetingManager.updateSearchKeywordContext(rawQuery)
        val keywords = AdTargetingManager.resolveSearchKeywords()
        val now = System.currentTimeMillis()
        val lastFail = lastSearchNativeFailedMs.get()
        if (lastFail != 0L && now - lastFail < FAILED_LOAD_BACKOFF_MS) return

        val hasAds = _searchNativeAds.value.isNotEmpty()
        if (hasAds && keywords == lastSearchKeywords) return
        if (!isSearchNativeLoading.compareAndSet(false, true)) return

        lastSearchKeywords = keywords
        _diagnostics.update {
            it.copy(
                searchNativeRequests = it.searchNativeRequests + 1,
                searchNativeLastResult = "Requesting ($keywords)..."
            )
        }
        emitDebugStatus(appCtx, "Native Ad: Loading (Search)")

        try {
            val adContext = activityRef?.get() ?: appCtx
            val nativeAd = StartAppNativeAd(adContext)
            val prefs = AdTargetingManager.buildNativeAdPreferences(
                keywords = keywords,
                adsCount = SEARCH_NATIVE_BATCH_SIZE
            )
            nativeAd.loadAd(prefs, object : AdEventListener {
                override fun onReceiveAd(p0: Ad) {
                    isSearchNativeLoading.set(false)
                    lastSearchNativeFailedMs.set(0L)
                    val rawAds = runCatching { nativeAd.nativeAds.orEmpty() }.getOrDefault(emptyList())
                    val safeList = rawAds.filter { AdTargetingManager.isSafeNativeAd(it) }
                    if (safeList.isNotEmpty()) {
                        _searchNativeAds.value = safeList
                        _diagnostics.update {
                            it.copy(searchNativeLastResult = "LOADED (${safeList.size} ads)")
                        }
                        emitDebugStatus(appCtx, "Native Ad: Loaded (${safeList.size})")
                    } else {
                        val reason = p0.errorMessage?.takeIf { it.isNotBlank() }
                            ?: if (rawAds.isEmpty()) "0 ads returned (No fill)" else "Filtered by safety check"
                        lastSearchNativeFailedMs.set(System.currentTimeMillis())
                        _diagnostics.update {
                            it.copy(searchNativeLastResult = "EMPTY: $reason")
                        }
                        emitDebugStatus(appCtx, "Native Ad: Failed ($reason)", isError = true)
                        AppDiagnosticLogger.recordError("StartIoNative", "Search Native empty", reason)
                    }
                }

                override fun onFailedToReceiveAd(p0: Ad?) {
                    isSearchNativeLoading.set(false)
                    lastSearchNativeFailedMs.set(System.currentTimeMillis())
                    val reason = p0?.errorMessage?.takeIf { it.isNotBlank() } ?: "No fill from Start.io server"
                    _diagnostics.update {
                        it.copy(searchNativeLastResult = "FAILED: $reason")
                    }
                    emitDebugStatus(appCtx, "Native Ad: Failed ($reason)", isError = true)
                    AppDiagnosticLogger.recordError("StartIoNative", "Search Native failed", reason)
                }
            })
        } catch (t: Throwable) {
            isSearchNativeLoading.set(false)
            lastSearchNativeFailedMs.set(System.currentTimeMillis())
            val reason = t.message ?: t.javaClass.simpleName
            _diagnostics.update { it.copy(searchNativeLastResult = "EXCEPTION: $reason") }
            emitDebugStatus(appCtx, "Native Ad: Failed ($reason)", isError = true)
            AppDiagnosticLogger.recordError("StartIoNative", "Search Native exception", reason, t)
        }
    }

    private fun emitDebugStatus(context: Context?, message: String, isError: Boolean = false) {
        if (isError) {
            Log.w(TAG, message)
        } else {
            Log.i(TAG, message)
        }
        if (!TEMPORARY_DIAGNOSTIC_TOASTS) return
        val toastCtx = context?.applicationContext ?: appContextRef?.get() ?: return
        mainHandler.post {
            runCatching {
                activeDebugToast?.cancel()
                activeDebugToast = Toast.makeText(toastCtx, "Ads: $message", Toast.LENGTH_SHORT).also {
                    it.show()
                }
            }
        }
    }

    fun buildDiagnosticsSummary(): String {
        val d = _diagnostics.value
        return buildString {
            appendLine("Start.io SDK Initialized: ${d.sdkInitialized} | TestMode: ${d.testModeEnabled}")
            appendLine("Banner (reqs=${d.bannerRequests}): ${d.bannerLastResult}")
            appendLine("Home Native (reqs=${d.homeNativeRequests}): ${d.homeNativeLastResult}")
            appendLine("Search Native (reqs=${d.searchNativeRequests}): ${d.searchNativeLastResult}")
            appendLine("Interstitial (reqs=${d.interstitialRequests}): ${d.interstitialLastResult}")
        }.trimEnd()
    }

    private fun isDeviceLocked(context: Context): Boolean {
        return try {
            val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            km?.isKeyguardLocked == true
        } catch (_: Throwable) {
            false
        }
    }

    private fun isNetworkConnected(context: Context): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        } catch (_: Throwable) {
            false
        }
    }

    private fun preloadInterstitialIfAllowed(context: Context) {
        if (YouTubeAuthSessionManager.isSoftwareOrEmulatorGpu()) {
            _diagnostics.update {
                it.copy(interstitialLastResult = "Skipped on emulator (active on real device)")
            }
            return
        }
        if (!_sdkReady.value) return
        val appCtx = context.applicationContext
        if (!isNetworkConnected(appCtx)) {
            _diagnostics.update { it.copy(interstitialLastResult = "Skipped preload: no validated internet") }
            return
        }

        val now = System.currentTimeMillis()
        val lastFail = lastInterstitialFailedMs.get()
        if (lastFail != 0L && now - lastFail < FAILED_LOAD_BACKOFF_MS) return

        val existing = preloadedInterstitial
        if (existing != null) {
            val ready = try {
                existing.isReady
            } catch (_: Throwable) {
                false
            }
            if (ready) return
        }
        if (!isInterstitialLoading.compareAndSet(false, true)) return

        _diagnostics.update {
            it.copy(
                interstitialRequests = it.interstitialRequests + 1,
                interstitialLastResult = "Preloading..."
            )
        }
        emitDebugStatus(appCtx, "Interstitial: Loading")

        try {
            val adContext = activityRef?.get() ?: appCtx
            val ad = StartAppAd(adContext)
            val prefs = AdTargetingManager.buildAdPreferences(
                keywords = AdTargetingManager.resolveHomeKeywords(null)
            )
            preloadedInterstitial = ad
            ad.loadAd(prefs, object : AdEventListener {
                override fun onReceiveAd(p0: Ad) {
                    isInterstitialLoading.set(false)
                    lastInterstitialFailedMs.set(0L)
                    _diagnostics.update { it.copy(interstitialLastResult = "READY (preloaded)") }
                    emitDebugStatus(appCtx, "Interstitial: Loaded")
                }

                override fun onFailedToReceiveAd(p0: Ad?) {
                    isInterstitialLoading.set(false)
                    preloadedInterstitial = null
                    lastInterstitialFailedMs.set(System.currentTimeMillis())
                    val reason = p0?.errorMessage?.takeIf { it.isNotBlank() } ?: "No fill from Start.io server"
                    _diagnostics.update { it.copy(interstitialLastResult = "FAILED: $reason") }
                    emitDebugStatus(appCtx, "Interstitial: Failed ($reason)", isError = true)
                    AppDiagnosticLogger.recordError("StartIoInterstitial", "Interstitial failed", reason)
                }
            })
        } catch (t: Throwable) {
            isInterstitialLoading.set(false)
            preloadedInterstitial = null
            lastInterstitialFailedMs.set(System.currentTimeMillis())
            val reason = t.message ?: t.javaClass.simpleName
            _diagnostics.update { it.copy(interstitialLastResult = "EXCEPTION: $reason") }
            emitDebugStatus(appCtx, "Interstitial: Failed ($reason)", isError = true)
            AppDiagnosticLogger.recordError("StartIoInterstitial", "Interstitial exception", reason, t)
        }
    }

    private fun showInterstitialIfAllowed() {
        if (YouTubeAuthSessionManager.isSoftwareOrEmulatorGpu()) return
        val activity = activityRef?.get() ?: run {
            _diagnostics.update { it.copy(interstitialLastResult = "Skipped show: no resumed Activity") }
            return
        }
        if (!_sdkReady.value || activity.isFinishing || activity.isDestroyed) return
        if (isDeviceLocked(activity)) {
            _diagnostics.update { it.copy(interstitialLastResult = "Skipped show: lock-screen active") }
            return
        }

        val appCtx = activity.applicationContext
        val now = System.currentTimeMillis()
        val lastShown = lastInterstitialShownMs.get()
        if (lastShown != 0L && now - lastShown < MIN_INTERSTITIAL_COOLDOWN_MS) {
            _diagnostics.update { it.copy(interstitialLastResult = "Cooldown active (${(MIN_INTERSTITIAL_COOLDOWN_MS - (now - lastShown)) / 1000}s left)") }
            return
        }

        val ad = preloadedInterstitial
        val isReady = try {
            ad != null && ad.isReady
        } catch (_: Throwable) {
            false
        }
        if (!isReady || ad == null) {
            _diagnostics.update { it.copy(interstitialLastResult = "Not ready on tap -> triggering preload") }
            preloadInterstitialIfAllowed(appCtx)
            return
        }

        if (!lastInterstitialShownMs.compareAndSet(lastShown, now)) {
            return
        }

        activity.runOnUiThread {
            if (activity.isFinishing || activity.isDestroyed || isDeviceLocked(activity)) {
                return@runOnUiThread
            }
            try {
                ad.showAd(object : AdDisplayListener {
                    override fun adHidden(p0: Ad?) {
                        _diagnostics.update { it.copy(interstitialLastResult = "Displayed & closed") }
                        preloadedInterstitial = null
                        preloadInterstitialIfAllowed(appCtx)
                    }

                    override fun adDisplayed(p0: Ad?) {
                        _diagnostics.update { it.copy(interstitialLastResult = "DISPLAYED") }
                    }

                    override fun adClicked(p0: Ad?) = Unit

                    override fun adNotDisplayed(p0: Ad?) {
                        val reason = p0?.notDisplayedReason?.name
                            ?: p0?.errorMessage
                            ?: "NotDisplayedReason unknown"
                        _diagnostics.update { it.copy(interstitialLastResult = "NOT DISPLAYED: $reason") }
                        emitDebugStatus(appCtx, "Interstitial: Failed ($reason)", isError = true)
                        AppDiagnosticLogger.recordError("StartIoInterstitial", "Ad not displayed", reason)
                        preloadedInterstitial = null
                        preloadInterstitialIfAllowed(appCtx)
                    }
                })
            } catch (t: Throwable) {
                val reason = t.message ?: t.javaClass.simpleName
                _diagnostics.update { it.copy(interstitialLastResult = "SHOW EXCEPTION: $reason") }
                preloadedInterstitial = null
                preloadInterstitialIfAllowed(appCtx)
            }
        }
    }
}
