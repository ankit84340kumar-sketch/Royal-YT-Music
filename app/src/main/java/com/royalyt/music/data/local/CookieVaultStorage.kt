package com.royalyt.music.data.local

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware/Keystore-backed AES-256-GCM encrypted vault for optional YouTube session headers.
 */
class CookieVaultStorage(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    private val lock = Any()

    fun saveCookieHeader(rawCookieHeader: String) {
        val cleaned = rawCookieHeader.trim()
        synchronized(lock) {
            if (cleaned.isEmpty()) {
                prefs.edit().remove(KEY_ENCRYPTED_COOKIE_BLOB).apply()
                return
            }
            try {
                val secretKey = getOrCreateSecretKey()
                val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
                cipher.init(Cipher.ENCRYPT_MODE, secretKey)
                val iv = cipher.iv
                val encrypted = cipher.doFinal(cleaned.toByteArray(Charsets.UTF_8))
                val combined = ByteArray(1 + iv.size + encrypted.size)
                combined[0] = iv.size.toByte()
                System.arraycopy(iv, 0, combined, 1, iv.size)
                System.arraycopy(encrypted, 0, combined, 1 + iv.size, encrypted.size)
                val encoded = Base64.encodeToString(combined, Base64.NO_WRAP)
                prefs.edit().putString(KEY_ENCRYPTED_COOKIE_BLOB, encoded).apply()
            } catch (_: Exception) {
            }
        }
    }

    fun readCookieHeader(): String {
        synchronized(lock) {
            val encoded = prefs.getString(KEY_ENCRYPTED_COOKIE_BLOB, null).orEmpty()
            if (encoded.isBlank()) return ""
            return try {
                val combined = Base64.decode(encoded, Base64.NO_WRAP)
                if (combined.size < 14) {
                    clear()
                    return ""
                }
                val ivLen = combined[0].toInt() and 0xFF
                if (ivLen <= 0 || ivLen >= combined.size - 1) {
                    clear()
                    return ""
                }
                val iv = combined.copyOfRange(1, 1 + ivLen)
                val ciphertext = combined.copyOfRange(1 + ivLen, combined.size)
                val secretKey = getExistingSecretKey() ?: return ""
                val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
                val plaintext = cipher.doFinal(ciphertext)
                String(plaintext, Charsets.UTF_8).trim()
            } catch (_: Exception) {
                clear()
                ""
            }
        }
    }

    fun clear() {
        synchronized(lock) {
            prefs.edit().remove(KEY_ENCRYPTED_COOKIE_BLOB).apply()
        }
    }

    private fun getExistingSecretKey(): SecretKey? {
        return try {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            (ks.getEntry(KEYSTORE_ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
        } catch (_: Exception) {
            null
        }
    }

    private fun getOrCreateSecretKey(): SecretKey {
        getExistingSecretKey()?.let { return it }
        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE
        )
        val spec = KeyGenParameterSpec.Builder(
            KEYSTORE_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    companion object {
        const val PREFS_NAME = "royal_yt_encrypted_cookie_vault"
        private const val KEY_ENCRYPTED_COOKIE_BLOB = "encrypted_yt_cookie_v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEYSTORE_ALIAS = "royal_yt_cookie_aes_gcm_key_v1"
        private const val CIPHER_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
    }
}
