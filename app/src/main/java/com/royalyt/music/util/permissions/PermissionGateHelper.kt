package com.royalyt.music.util.permissions

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/**
 * Single-permission & runtime permission helper compliant with Android 6–15+ and Google Play guidelines:
 * - Launch-blocking `POST_NOTIFICATIONS` check on Android 13+ (SN27)
 * - Scoped local media read permissions (`READ_MEDIA_AUDIO` + `READ_MEDIA_VIDEO` on API 33+, `READ_EXTERNAL_STORAGE` <= API 32)
 * - On-demand `RECORD_AUDIO` for voice search
 * - App Settings deep-link helper for permanent denials
 * - Background playback lifecycle markers for system-kill detection
 */
object PermissionGateHelper {

    private const val PREFS_NAME = "royal_yt_permission_state"
    private const val PREFS_LIFECYCLE = "royal_yt_service_lifecycle"
    private const val KEY_PERM_DENIED_PREFIX = "perm_denied_"
    private const val KEY_BG_ACTIVE_WHILE_PLAYING = "bg_playback_active_while_playing"
    private const val KEY_BG_KILLED_BY_SYSTEM = "bg_playback_killed_by_system"
    private const val KEY_BG_KILLED_AT_MS = "bg_playback_killed_at_ms"
    private const val KEY_DISMISSED_BATTERY_DIALOG = "dismissed_battery_dialog"

    fun findActivity(context: Context): Activity? {
        var current: Context? = context
        while (current is ContextWrapper) {
            if (current is Activity) return current
            current = current.baseContext
        }
        return null
    }

    fun isPermissionGranted(context: Context, permission: String): Boolean {
        return ContextCompat.checkSelfPermission(context, permission) ==
            PackageManager.PERMISSION_GRANTED
    }

    fun requiresNotificationPermission(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    fun isNotificationPermissionGranted(context: Context): Boolean {
        val systemEnabled = runCatching {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }.getOrDefault(true)
        if (!systemEnabled) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return isPermissionGranted(context, Manifest.permission.POST_NOTIFICATIONS)
        }
        return true
    }

    fun getLocalMediaPermissions(): Array<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(
                Manifest.permission.READ_MEDIA_AUDIO,
                Manifest.permission.READ_MEDIA_VIDEO
            )
        } else {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    fun hasLocalMediaPermission(context: Context): Boolean {
        return getLocalMediaPermissions().any { perm -> isPermissionGranted(context, perm) }
    }

    fun hasAllLocalMediaPermissions(context: Context): Boolean {
        return getLocalMediaPermissions().all { perm -> isPermissionGranted(context, perm) }
    }

    fun hasRecordAudioPermission(context: Context): Boolean {
        return isPermissionGranted(context, Manifest.permission.RECORD_AUDIO)
    }

    fun needsLegacyWriteStoragePermission(context: Context): Boolean {
        return Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            !isPermissionGranted(context, Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }

    fun markAskedPermission(context: Context, key: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean("asked_$key", true)
            .apply()
    }

    fun hasAskedPermission(context: Context, key: String): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean("asked_$key", false)
    }

    fun isPermanentlyDenied(context: Context, permission: String, hasRequestedBefore: Boolean = hasAskedPermission(context, permission)): Boolean {
        if (!hasRequestedBefore) return false
        if (isPermissionGranted(context, permission)) return false
        val activity = findActivity(context)
        val permanentlyDenied = if (activity != null) {
            !ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)
        } else {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_PERM_DENIED_PREFIX + permission, false)
        }
        if (permanentlyDenied) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_PERM_DENIED_PREFIX + permission, true)
                .apply()
        }
        return permanentlyDenied
    }

    fun recordPermissionResult(context: Context, permission: String, granted: Boolean): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (granted) {
            prefs.edit()
                .putBoolean("asked_$permission", true)
                .putBoolean(KEY_PERM_DENIED_PREFIX + permission, false)
                .apply()
            return false
        }
        prefs.edit().putBoolean("asked_$permission", true).apply()
        val activity = findActivity(context)
        val permanentlyDenied = activity != null &&
            !ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)
        prefs.edit().putBoolean(KEY_PERM_DENIED_PREFIX + permission, permanentlyDenied).apply()
        return permanentlyDenied
    }

    fun openAppSettings(context: Context): Boolean {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * SN3: Opens the app's system notification settings directly on Android 8+,
     * falling back safely to app details settings.
     */
    fun openNotificationSettings(context: Context): Boolean {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            Intent("android.settings.APP_NOTIFICATION_SETTINGS").apply {
                putExtra("app_package", context.packageName)
                putExtra("app_uid", context.applicationInfo.uid)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        return try {
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            openAppSettings(context)
        }
    }

    fun canDrawOverlays(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(context)
        } else {
            true
        }
    }

    fun requestOverlayPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
        return try {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            openAppSettings(context)
        }
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    @SuppressLint("BatteryLife")
    fun requestIgnoreBatteryOptimizations(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
        return try {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            openAppSettings(context)
        }
    }

    fun setBackgroundPlaybackArmed(context: Context, armed: Boolean) {
        context.getSharedPreferences(PREFS_LIFECYCLE, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_BG_ACTIVE_WHILE_PLAYING, armed)
            .apply()
    }

    fun markBackgroundPlaybackKilledBySystem(context: Context) {
        context.getSharedPreferences(PREFS_LIFECYCLE, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_BG_KILLED_BY_SYSTEM, true)
            .putLong(KEY_BG_KILLED_AT_MS, System.currentTimeMillis())
            .putBoolean(KEY_BG_ACTIVE_WHILE_PLAYING, false)
            .apply()
    }

    fun clearBackgroundPlaybackKillMarkers(context: Context) {
        context.getSharedPreferences(PREFS_LIFECYCLE, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_BG_ACTIVE_WHILE_PLAYING, false)
            .putBoolean(KEY_BG_KILLED_BY_SYSTEM, false)
            .remove(KEY_BG_KILLED_AT_MS)
            .apply()
    }

    fun consumeBackgroundPlaybackSystemKill(
        context: Context,
        isPlaybackCurrentlyRunning: Boolean
    ): Boolean {
        val prefs = context.getSharedPreferences(PREFS_LIFECYCLE, Context.MODE_PRIVATE)
        val explicitKill = prefs.getBoolean(KEY_BG_KILLED_BY_SYSTEM, false)
        val uncleanBgStop = prefs.getBoolean(KEY_BG_ACTIVE_WHILE_PLAYING, false) &&
            !isPlaybackCurrentlyRunning
        if (explicitKill || uncleanBgStop) {
            clearBackgroundPlaybackKillMarkers(context)
            return true
        }
        return false
    }

    fun dismissBatteryDialog(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_DISMISSED_BATTERY_DIALOG, true)
            .apply()
    }

    fun wasBatteryDialogDismissed(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_DISMISSED_BATTERY_DIALOG, false)
    }
}
