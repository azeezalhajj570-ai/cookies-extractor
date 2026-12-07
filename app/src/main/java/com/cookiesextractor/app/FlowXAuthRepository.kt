package com.cookiesextractor.app

import android.content.Context
import android.util.Base64
import com.cookiesextractor.app.localadb.KeystoreIdentityEncryptor

/**
 * Persists the user's FlowX / XActions server URL, username, and Keystore-encrypted
 * JWT token. Uses applicationContext so it never retains an Activity.
 */
class FlowXAuthRepository(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val encryptor = KeystoreIdentityEncryptor()

    var serverUrl: String
        get() = prefs.getString(KEY_SERVER_URL, null)
            ?.let { FlowXClient.normalizeHttpsServerUrl(it) }
            ?: FlowXClient.DEFAULT_SERVER_URL
        set(value) {
            val normalized = FlowXClient.normalizeHttpsServerUrl(value) ?: FlowXClient.DEFAULT_SERVER_URL
            prefs.edit().putString(KEY_SERVER_URL, normalized).apply()
        }

    var username: String?
        get() = prefs.getString(KEY_USERNAME, null)?.takeIf { it.isNotBlank() }
        private set(value) = prefs.edit().putString(KEY_USERNAME, value).apply()

    fun isSignedIn(): Boolean = !readToken().isNullOrBlank()

    fun saveSession(serverUrl: String, session: FlowXClient.AuthSession) {
        val normalized = FlowXClient.normalizeHttpsServerUrl(serverUrl) ?: FlowXClient.DEFAULT_SERVER_URL
        val sealed = encryptor.seal(session.token.toByteArray(Charsets.UTF_8))
        val encoded = Base64.encodeToString(sealed, Base64.NO_WRAP)
        prefs.edit()
            .putString(KEY_SERVER_URL, normalized)
            .putString(KEY_USERNAME, session.username)
            .putString(KEY_TOKEN_ENC, encoded)
            .apply()
    }

    fun readToken(): String? {
        val encoded = prefs.getString(KEY_TOKEN_ENC, null) ?: return null
        return try {
            val sealed = Base64.decode(encoded, Base64.NO_WRAP)
            String(encryptor.open(sealed), Charsets.UTF_8).takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    fun clearSession() {
        prefs.edit()
            .remove(KEY_USERNAME)
            .remove(KEY_TOKEN_ENC)
            .apply()
    }

    private companion object {
        const val PREFS = "flowx_auth"
        const val KEY_SERVER_URL = "server_url"
        const val KEY_USERNAME = "username"
        const val KEY_TOKEN_ENC = "token_enc"
    }
}
