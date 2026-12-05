package com.cookiesextractor.app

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
 * Stores the configurable XFlow Odoo endpoint URL and the per-device Bearer API token.
 * The API token is encrypted with an AES-256-GCM key that never leaves Android Keystore.
 */
class OdooConnectRepository(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getEndpointUrl(): String =
        prefs.getString(KEY_ENDPOINT_URL, null)?.takeIf { it.isNotBlank() } ?: DEFAULT_ENDPOINT_URL

    fun saveEndpointUrl(url: String) {
        prefs.edit().putString(KEY_ENDPOINT_URL, url.trim()).apply()
    }

    fun hasToken(): Boolean = !prefs.getString(KEY_TOKEN_CIPHERTEXT, null).isNullOrBlank()

    fun saveToken(rawToken: String) {
        val trimmed = rawToken.trim()
        if (trimmed.isEmpty()) {
            prefs.edit().remove(KEY_TOKEN_CIPHERTEXT).apply()
            return
        }
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.ENCRYPT_MODE, keyOrCreate())
        val sealed = cipher.iv + cipher.doFinal(trimmed.toByteArray(Charsets.UTF_8))
        val encoded = Base64.encodeToString(sealed, Base64.NO_WRAP)
        prefs.edit().putString(KEY_TOKEN_CIPHERTEXT, encoded).apply()
    }

    fun loadToken(): String? {
        val encoded = prefs.getString(KEY_TOKEN_CIPHERTEXT, null) ?: return null
        return try {
            val sealed = Base64.decode(encoded, Base64.NO_WRAP)
            if (sealed.size <= IV_LENGTH) return null
            val iv = sealed.copyOfRange(0, IV_LENGTH)
            val body = sealed.copyOfRange(IV_LENGTH, sealed.size)
            val secret = keyOrNull() ?: return null
            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, secret, GCMParameterSpec(TAG_BITS, iv))
            String(cipher.doFinal(body), Charsets.UTF_8).takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    @Synchronized
    private fun keyOrCreate(): SecretKey {
        keyOrNull()?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    @Synchronized
    private fun keyOrNull(): SecretKey? {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return ks.getKey(KEY_ALIAS, null) as? SecretKey
    }

    companion object {
        const val DEFAULT_ENDPOINT_URL = "https://azeez-tech.com/api/xflow/v1/connect"
        private const val PREFS_NAME = "xflow_odoo_connect"
        private const val KEY_ENDPOINT_URL = "endpoint_url"
        private const val KEY_TOKEN_CIPHERTEXT = "token_ciphertext"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "xflow_odoo_connect_token"
        private const val TRANSFORM = "AES/GCM/NoPadding"
        private const val IV_LENGTH = 12
        private const val TAG_BITS = 128

        fun isValidHttpsUrl(url: String): Boolean {
            val trimmed = url.trim()
            return trimmed.startsWith("https://", ignoreCase = true) && trimmed.length > "https://".length
        }
    }
}
