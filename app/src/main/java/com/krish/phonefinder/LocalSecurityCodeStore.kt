package com.krish.phonefinder

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.ByteBuffer
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec

/**
 * Stores only a salted PBKDF2 verifier, encrypted with an Android Keystore AES key.
 * The recovery code itself is never persisted.
 */
object LocalSecurityCodeStore {
    private const val PREFS = "phone_finder_local_security"
    private const val KEY_VERIFIER = "encrypted_verifier"
    private const val KEY_ALIAS = "phone_finder_local_code_key"
    private const val ITERATIONS = 120_000
    private const val SALT_BYTES = 16
    private const val HASH_BYTES = 32
    private const val GCM_TAG_BITS = 128

    @Synchronized
    fun save(context: Context, code: String) {
        require(code.length in 6..12 && code.all { it.isLetterOrDigit() }) {
            "Security code must be 6–12 alphanumeric characters"
        }
        val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
        val hash = derive(code, salt)
        val payload = ByteBuffer.allocate(SALT_BYTES + HASH_BYTES)
            .put(salt)
            .put(hash)
            .array()

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(payload)
        val packed = ByteBuffer.allocate(4 + cipher.iv.size + encrypted.size)
            .putInt(cipher.iv.size)
            .put(cipher.iv)
            .put(encrypted)
            .array()

        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_VERIFIER, Base64.encodeToString(packed, Base64.NO_WRAP))
            .apply()
    }

    @Synchronized
    fun verify(context: Context, code: String): Boolean {
        if (code.length !in 6..12 || !code.all { it.isLetterOrDigit() }) return false
        val encoded = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_VERIFIER, null) ?: return false

        return runCatching {
            val packed = Base64.decode(encoded, Base64.NO_WRAP)
            val buffer = ByteBuffer.wrap(packed)
            val ivSize = buffer.int
            require(ivSize in 12..16 && buffer.remaining() > ivSize)
            val iv = ByteArray(ivSize).also(buffer::get)
            val encrypted = ByteArray(buffer.remaining()).also(buffer::get)

            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            val payload = ByteBuffer.wrap(cipher.doFinal(encrypted))
            require(payload.remaining() == SALT_BYTES + HASH_BYTES)
            val salt = ByteArray(SALT_BYTES).also(payload::get)
            val expected = ByteArray(HASH_BYTES).also(payload::get)
            MessageDigest.isEqual(expected, derive(code, salt))
        }.getOrDefault(false)
    }

    fun isConfigured(context: Context): Boolean =
        !context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_VERIFIER, null).isNullOrBlank()

    private fun derive(code: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(code.toCharArray(), salt, ITERATIONS, HASH_BYTES * 8)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }

        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            "AndroidKeyStore"
        )
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }
}
