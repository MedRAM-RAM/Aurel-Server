package com.aurel.server.transmission

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** App-private Transmission endpoint settings; password ciphertext is protected by Android Keystore. */
class TransmissionSettings(context: Context) {
    private val prefs = context.getSharedPreferences("aurel_transmission", Context.MODE_PRIVATE)

    val endpoint: String get() = prefs.getString(KEY_ENDPOINT, "http://127.0.0.1:9091/transmission/rpc").orEmpty()
    val username: String get() = prefs.getString(KEY_USERNAME, "").orEmpty()
    val hasPassword: Boolean get() = prefs.contains(KEY_CIPHER) && prefs.contains(KEY_IV)

    @Synchronized
    fun save(endpoint: String, username: String, enteredPassword: String) {
        require(endpoint.isNotBlank()) { "Transmission RPC address is required" }
        val editor = prefs.edit()
            .putString(KEY_ENDPOINT, endpoint.trim())
            .putString(KEY_USERNAME, username)
        if (enteredPassword.isNotEmpty()) {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey())
            val encrypted = cipher.doFinal(enteredPassword.toByteArray(Charsets.UTF_8))
            editor.putString(KEY_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
                .putString(KEY_CIPHER, Base64.encodeToString(encrypted, Base64.NO_WRAP))
        }
        editor.apply()
    }

    @Synchronized
    fun password(): String {
        val encoded = prefs.getString(KEY_CIPHER, null) ?: return ""
        val ivText = prefs.getString(KEY_IV, null) ?: return ""
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, Base64.decode(ivText, Base64.NO_WRAP)))
            String(cipher.doFinal(Base64.decode(encoded, Base64.NO_WRAP)), Charsets.UTF_8)
        } catch (_: Exception) { "" }
    }

    @Synchronized
    fun clearPassword() {
        prefs.edit().remove(KEY_IV).remove(KEY_CIPHER).apply()
        val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (store.containsAlias(KEY_ALIAS)) store.deleteEntry(KEY_ALIAS)
    }

    private fun secretKey(): SecretKey {
        val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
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
        const val KEY_ALIAS = "aurel.transmission.password.v1"
        const val KEY_ENDPOINT = "rpc_endpoint"
        const val KEY_USERNAME = "rpc_username"
        const val KEY_IV = "password_iv"
        const val KEY_CIPHER = "password_ciphertext"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
