package com.royalyt.music.service.playback

import android.content.Context
import android.media.MediaRouter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class CastRouteInfo(
    val routeId: String,
    val name: String,
    val description: String,
    val isActive: Boolean
)

/**
 * SN106: Lightweight Google Cast / TV route discovery bridge built on native Android MediaRouter
 * without requiring unconfigured Cast SDK Gradle dependencies.
 * Exposes ready-to-bind hooks for smart TVs, Chromecast-compatible receivers, and wireless speakers.
 */
object CastMediaBridge {

    private val _availableRoutes = MutableStateFlow<List<CastRouteInfo>>(emptyList())
    val availableRoutes: StateFlow<List<CastRouteInfo>> = _availableRoutes.asStateFlow()

    private val _activeRouteName = MutableStateFlow<String?>(null)
    val activeRouteName: StateFlow<String?> = _activeRouteName.asStateFlow()

    fun refreshRoutes(context: Context): List<CastRouteInfo> {
        return runCatching {
            val router = context.getSystemService(Context.MEDIA_ROUTER_SERVICE) as? MediaRouter
                ?: return emptyList()
            val selected = router.getSelectedRoute(MediaRouter.ROUTE_TYPE_LIVE_AUDIO or MediaRouter.ROUTE_TYPE_LIVE_VIDEO)
            val routes = mutableListOf<CastRouteInfo>()
            for (i in 0 until router.routeCount) {
                val info = router.getRouteAt(i) ?: continue
                val name = info.getName(context)?.toString()?.trim().orEmpty()
                if (name.isBlank()) continue
                val isSelected = selected != null && selected.name == info.name
                routes.add(
                    CastRouteInfo(
                        routeId = "route_${i}_${name.hashCode()}",
                        name = name,
                        description = info.description?.toString().orEmpty(),
                        isActive = isSelected
                    )
                )
            }
            _availableRoutes.value = routes
            _activeRouteName.value = routes.firstOrNull { it.isActive }?.name
            routes
        }.getOrDefault(emptyList())
    }
}
