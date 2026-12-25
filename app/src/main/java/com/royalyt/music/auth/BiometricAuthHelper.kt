package com.royalyt.music.auth

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

sealed class BiometricAuthResult {
    data object Success : BiometricAuthResult()
    data class FailedRetryable(val message: String) : BiometricAuthResult()
    data class Cancelled(val message: String) : BiometricAuthResult()
    data class Error(val code: Int, val message: String, val canRetry: Boolean = true) : BiometricAuthResult()
    data class NotEnrolled(val message: String) : BiometricAuthResult()
}

data class DeviceSecurityCapability(
    val hasStrongBiometric: Boolean = false,
    val hasWeakBiometric: Boolean = false,
    val hasDeviceCredential: Boolean = false,
    val summaryLabel: String = "Fingerprint / Face / Device Password"
) {
    val isAnySupported: Boolean
        get() = hasStrongBiometric || hasWeakBiometric || hasDeviceCredential
}

object BiometricAuthHelper {

    fun inspectDeviceSecurity(context: Context): DeviceSecurityCapability {
        val manager = BiometricManager.from(context)
        val strongOk = manager.canAuthenticate(BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS
        val weakOk = manager.canAuthenticate(BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS
        val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val deviceCredOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            manager.canAuthenticate(DEVICE_CREDENTIAL) == BiometricManager.BIOMETRIC_SUCCESS
        } else {
            keyguard?.isDeviceSecure == true
        }

        val methods = buildList {
            if (strongOk) add("Fingerprint")
            if (weakOk) add("Face Unlock")
            if (deviceCredOk) add("Device Password / PIN / Pattern")
        }.distinct()

        return DeviceSecurityCapability(
            hasStrongBiometric = strongOk,
            hasWeakBiometric = weakOk,
            hasDeviceCredential = deviceCredOk,
            summaryLabel = if (methods.isEmpty()) {
                "No screen lock or biometric enrolled"
            } else {
                methods.joinToString(" • ")
            }
        )
    }

    fun authenticate(
        activity: FragmentActivity,
        title: String = "Verify Royal YT Security",
        subtitle: String = "Use Fingerprint, Face Unlock, or Device Password to continue",
        onResult: (BiometricAuthResult) -> Unit
    ) {
        val capability = inspectDeviceSecurity(activity)
        if (!capability.isAnySupported) {
            onResult(
                BiometricAuthResult.NotEnrolled(
                    "Set up a Fingerprint, Face Unlock, or Screen Lock PIN/Password in Android Settings to use biometric protection."
                )
            )
            return
        }

        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    onResult(BiometricAuthResult.Success)
                }

                override fun onAuthenticationFailed() {
                    super.onAuthenticationFailed()
                    onResult(
                        BiometricAuthResult.FailedRetryable(
                            "Fingerprint or Face did not match. Tap Retry Again."
                        )
                    )
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    when (errorCode) {
                        BiometricPrompt.ERROR_USER_CANCELED,
                        BiometricPrompt.ERROR_NEGATIVE_BUTTON,
                        BiometricPrompt.ERROR_CANCELED -> {
                            onResult(
                                BiometricAuthResult.Cancelled(
                                    "Verification cancelled. Tap Retry Again to unlock."
                                )
                            )
                        }
                        BiometricPrompt.ERROR_NO_BIOMETRICS,
                        BiometricPrompt.ERROR_NO_DEVICE_CREDENTIAL -> {
                            onResult(
                                BiometricAuthResult.NotEnrolled(
                                    errString.toString().ifBlank {
                                        "No Fingerprint, Face, or Device Password enrolled."
                                    }
                                )
                            )
                        }
                        else -> {
                            onResult(
                                BiometricAuthResult.Error(
                                    code = errorCode,
                                    message = errString.toString().ifBlank {
                                        "Biometric verification failed. Please retry."
                                    },
                                    canRetry = true
                                )
                            )
                        }
                    }
                }
            }
        )

        val builder = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val mask = when {
                capability.hasStrongBiometric && capability.hasWeakBiometric && capability.hasDeviceCredential ->
                    BIOMETRIC_STRONG or BIOMETRIC_WEAK or DEVICE_CREDENTIAL
                capability.hasStrongBiometric && capability.hasDeviceCredential ->
                    BIOMETRIC_STRONG or DEVICE_CREDENTIAL
                capability.hasWeakBiometric && capability.hasDeviceCredential ->
                    BIOMETRIC_WEAK or DEVICE_CREDENTIAL
                capability.hasDeviceCredential ->
                    DEVICE_CREDENTIAL
                capability.hasStrongBiometric ->
                    BIOMETRIC_STRONG
                else ->
                    BIOMETRIC_WEAK
            }
            builder.setAllowedAuthenticators(mask)
            if ((mask and DEVICE_CREDENTIAL) == 0) {
                builder.setNegativeButtonText("Retry Later")
            }
        } else {
            @Suppress("DEPRECATION")
            if (capability.hasDeviceCredential) {
                builder.setDeviceCredentialAllowed(true)
            } else {
                builder.setNegativeButtonText("Retry Later")
            }
        }

        try {
            prompt.authenticate(builder.build())
        } catch (e: Exception) {
            onResult(
                BiometricAuthResult.Error(
                    code = -1,
                    message = e.localizedMessage ?: "Unable to launch biometric prompt. Tap Retry Again.",
                    canRetry = true
                )
            )
        }
    }

    fun openDeviceSecuritySettings(context: Context) {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(Settings.ACTION_BIOMETRIC_ENROLL).apply {
                putExtra(
                    Settings.EXTRA_BIOMETRIC_AUTHENTICATORS_ALLOWED,
                    BIOMETRIC_STRONG or BIOMETRIC_WEAK or DEVICE_CREDENTIAL
                )
            }
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS)
        }
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            try {
                context.startActivity(
                    Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (_: Exception) {
            }
        }
    }
}
