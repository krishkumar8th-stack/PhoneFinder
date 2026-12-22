package com.krish.phonefinder

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec
import java.security.MessageDigest

/**
 * Stores the local app PIN encrypted with an Android Keystore AES-GCM key.
 * No PIN or biometric template is stored in plaintext.
 */
internal class LocalSecurityAuth(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("phone_finder_local_security", Context.MODE_PRIVATE)
    private val alias = "phone_finder_local_pin_key"

    val pinEnabled: Boolean get() = prefs.getBoolean("pin_enabled", false)
    val fingerprintEnabled: Boolean get() = prefs.getBoolean("fingerprint_enabled", false)
    val hasPin: Boolean get() = prefs.contains("pin_ciphertext") && prefs.contains("pin_iv")
    val setupPromptDismissed: Boolean get() = prefs.getBoolean("security_setup_prompt_dismissed", false)

    fun dismissSetupPrompt() {
        prefs.edit().putBoolean("security_setup_prompt_dismissed", true).apply()
    }

    fun setPin(pin: String) {
        require(pin.matches(Regex("\\d{6}"))) { "PIN must contain exactly 6 digits." }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(pin.toByteArray(Charsets.UTF_8))
        prefs.edit()
            .putString("pin_ciphertext", android.util.Base64.encodeToString(encrypted, android.util.Base64.NO_WRAP))
            .putString("pin_iv", android.util.Base64.encodeToString(cipher.iv, android.util.Base64.NO_WRAP))
            .putBoolean("pin_enabled", true)
            .apply()
    }

    fun verifyPin(pin: String): Boolean {
        if (!hasPin || pin.length != 6) return false
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            val iv = android.util.Base64.decode(prefs.getString("pin_iv", ""), android.util.Base64.NO_WRAP)
            val encrypted = android.util.Base64.decode(prefs.getString("pin_ciphertext", ""), android.util.Base64.NO_WRAP)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            val stored = cipher.doFinal(encrypted)
            MessageDigest.isEqual(stored, pin.toByteArray(Charsets.UTF_8))
        } catch (_: Exception) {
            false
        }
    }

    fun setPinEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("pin_enabled", enabled).apply()
    }

    fun setFingerprintEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("fingerprint_enabled", enabled).apply()
    }

    private fun getOrCreateKey(): javax.crypto.SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(alias, null) as? javax.crypto.SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }
}
