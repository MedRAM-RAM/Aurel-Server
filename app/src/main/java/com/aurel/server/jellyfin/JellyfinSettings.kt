package com.aurel.server.jellyfin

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
 * Stores the Jellyfin URL as a preference and encrypts its API key with an
 * AES-256-GCM key held by Android Keystore. The key material never leaves Keystore.
 */
class JellyfinSettings(context: Context) {
    private val prefs = context.getSharedPreferences("aurel_jellyfin", Context.MODE_PRIVATE)

    var baseUrl: String
        get() = prefs.getString(KEY_URL, "").orEmpty()
        private set(value) { prefs.edit().putString(KEY_URL, value.trim()).apply() }

    val hasApiKey: Boolean
        get() = prefs.contains(KEY_CIPHER) && prefs.contains(KEY_IV)

    @Synchronized
    fun save(url: String, apiKey: String) {
        require(url.isNotBlank()) { "Jellyfin address is required" }
        require(apiKey.isNotBlank()) { "Jellyfin API key is required" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val encrypted = cipher.doFinal(apiKey.toByteArray(Charsets.UTF_8))
        prefs.edit()
            .putString(KEY_URL, url.trim())
            .putString(KEY_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString(KEY_CIPHER, Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .apply()
    }

    @Synchronized
    fun updateUrl(url: String) {
        require(url.isNotBlank()) { "Jellyfin address is required" }
        prefs.edit().putString(KEY_URL, url.trim()).apply()
    }

    @Synchronized
    fun apiKey(): String? {
        val encoded = prefs.getString(KEY_CIPHER, null) ?: return null
        val ivText = prefs.getString(KEY_IV, null) ?: return null
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                secretKey(),
                GCMParameterSpec(128, Base64.decode(ivText, Base64.NO_WRAP)),
            )
            String(cipher.doFinal(Base64.decode(encoded, Base64.NO_WRAP)), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    @Synchronized
    fun clear() {
        prefs.edit().remove(KEY_URL).remove(KEY_IV).remove(KEY_CIPHER).apply()
        val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (store.containsAlias(KEY_ALIAS)) store.deleteEntry(KEY_ALIAS)
    }

    private fun secretKey(): SecretKey {
        val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "aurel.jellyfin.api-key.v1"
        const val KEY_URL = "base_url"
        const val KEY_IV = "api_key_iv"
        const val KEY_CIPHER = "api_key_ciphertext"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
