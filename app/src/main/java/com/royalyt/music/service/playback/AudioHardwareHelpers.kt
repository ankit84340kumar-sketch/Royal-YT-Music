package com.royalyt.music.service.playback

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat

/**
 * Audio routing, wake lock, Wi-Fi lock, and vector-to-bitmap utilities extracted
 * from AudioPlaybackService to keep the service focused on playback lifecycle (SN2).
 */
internal object AudioHardwareHelpers {

    fun isTrustedExternalAudioDevice(dev: AudioDeviceInfo): Boolean {
        val usb = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && dev.type == AudioDeviceInfo.TYPE_USB_HEADSET
        val ble = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && dev.type == AudioDeviceInfo.TYPE_BLE_HEADSET
        return dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
            dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
            dev.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
            dev.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
            usb || ble
    }

    fun hasExternalAudioOutputConnected(audioManager: AudioManager?): Boolean = runCatching {
        audioManager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.any {
            isTrustedExternalAudioDevice(it) ||
                it.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                it.type == AudioDeviceInfo.TYPE_HDMI
        } == true
    }.getOrDefault(false)

    fun createCpuWakeLock(context: Context): PowerManager.WakeLock? = runCatching {
        (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "RoyalYTMusic::AudioCpuWakeLock")
            ?.apply { setReferenceCounted(false) }
    }.getOrNull()

    @Suppress("DEPRECATION")
    fun createWifiLock(context: Context): WifiManager.WifiLock? = runCatching {
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            WifiManager.WIFI_MODE_FULL_LOW_LATENCY
        } else {
            WifiManager.WIFI_MODE_FULL_HIGH_PERF
        }
        wm?.createWifiLock(mode, "RoyalYTMusic::AudioWifiLock")?.apply { setReferenceCounted(false) }
    }.getOrNull()

    fun renderVectorToBitmap(context: Context, drawableId: Int, width: Int, height: Int): Bitmap? = runCatching {
        val d = ContextCompat.getDrawable(context, drawableId) ?: return null
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { bmp ->
            val canvas = Canvas(bmp)
            d.setBounds(0, 0, canvas.width, canvas.height)
            d.draw(canvas)
        }
    }.getOrNull()
}
