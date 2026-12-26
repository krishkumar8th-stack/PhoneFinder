package com.krish.phonefinder.auth

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Encrypts the session JWT with an AES-GCM key held by Android Keystore. */
class SecureTokenStore(context: Context) {
    private val preferences = context.applicationContext
        .getSharedPreferences("phone_finder_secure_session", Context.MODE_PRIVATE)

    fun save(token: String) {
        require(token.isNotBlank()) { "Token cannot be blank." }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(token.toByteArray(Charsets.UTF_8))
        val packed = cipher.iv + encrypted
        check(preferences.edit().putString(TOKEN_KEY, Base64.encodeToString(packed, Base64.NO_WRAP)).commit()) {
            "Unable to save the session securely."
        }
    }

    fun read(): String? {
        val stored = preferences.getString(TOKEN_KEY, null) ?: return null
        return runCatching {
            val packed = Base64.decode(stored, Base64.NO_WRAP)
            require(packed.size > IV_LENGTH) { "Invalid encrypted token." }
            val iv = packed.copyOfRange(0, IV_LENGTH)
            val encrypted = packed.copyOfRange(IV_LENGTH, packed.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(TAG_LENGTH_BITS, iv))
            String(cipher.doFinal(encrypted), Charsets.UTF_8)
        }.getOrElse {
            clear()
            null
        }
    }

    fun saveCachedUser(userJson: String) {
        require(userJson.isNotBlank()) { "Cached user cannot be blank." }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val packed = cipher.iv + cipher.doFinal(userJson.toByteArray(Charsets.UTF_8))
        check(preferences.edit().putString(USER_KEY, Base64.encodeToString(packed, Base64.NO_WRAP)).commit()) {
            "Unable to save the user profile securely."
        }
    }

    fun readCachedUser(): org.json.JSONObject? {
        val stored = preferences.getString(USER_KEY, null) ?: return null
        return runCatching {
            val packed = Base64.decode(stored, Base64.NO_WRAP)
            require(packed.size > IV_LENGTH) { "Invalid encrypted profile." }
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(),
                GCMParameterSpec(TAG_LENGTH_BITS, packed.copyOfRange(0, IV_LENGTH)))
            org.json.JSONObject(String(cipher.doFinal(packed.copyOfRange(IV_LENGTH, packed.size)), Charsets.UTF_8))
        }.getOrElse {
            clearCachedUser()
            null
        }
    }

    fun clearCachedUser() {
        preferences.edit().remove(USER_KEY).apply()
    }

    fun clear() {
        preferences.edit().remove(TOKEN_KEY).remove(USER_KEY).apply()
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE)
        generator.init(KeyGenParameterSpec.Builder(
            KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true).build())
        return generator.generateKey()
    }

    companion object {
        private const val ANDROID_KEY_STORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "phone_finder_session_key"
        private const val TOKEN_KEY = "encrypted_jwt"
        private const val USER_KEY = "encrypted_cached_user"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_LENGTH = 12
        private const val TAG_LENGTH_BITS = 128
    }
}
