/*
 * Adapted from ApiKeyCipher.kt in giejay/Immich-Android-TV (GPL-3.0),
 * https://github.com/giejay/Immich-Android-TV - see NOTICE.md.
 */
package app.immichtv.core.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts small secrets (the Immich access token) with an AES-GCM key that never leaves the
 * AndroidKeyStore. Neither function throws: a broken keystore degrades to a tagged plaintext
 * fallback (and self-heals on the next save) and undecryptable input degrades to "logged out".
 */
object TokenCipher {
    private const val TAG = "TokenCipher"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "immichtv_session_key"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_LENGTH_BITS = 128
    private const val GCM_IV_LENGTH_BYTES = 12
    private const val VERSION_PREFIX = "v1:"
    private const val PLAINTEXT_FALLBACK_PREFIX = "plain:"

    fun encrypt(plaintext: String): String {
        if (plaintext.isEmpty()) return ""
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, getOrCreateKey()) }
            val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
            VERSION_PREFIX + Base64.encodeToString(cipher.iv + ciphertext, Base64.NO_WRAP)
        } catch (e: Exception) {
            Log.e(TAG, "Keystore unavailable, storing the token unencrypted for now", e)
            PLAINTEXT_FALLBACK_PREFIX + plaintext
        }
    }

    fun decrypt(stored: String): String = when {
        stored.isEmpty() -> ""
        stored.startsWith(PLAINTEXT_FALLBACK_PREFIX) -> stored.removePrefix(PLAINTEXT_FALLBACK_PREFIX)
        stored.startsWith(VERSION_PREFIX) -> decryptV1(stored.removePrefix(VERSION_PREFIX))
        else -> ""
    }

    private fun decryptV1(base64: String): String {
        // A missing key (keystore wiped or restored elsewhere) is an expected, silent logout.
        val key = getExistingKey() ?: return ""
        val combined = try {
            Base64.decode(base64, Base64.NO_WRAP)
        } catch (e: IllegalArgumentException) {
            return ""
        }
        if (combined.size <= GCM_IV_LENGTH_BYTES) return ""
        return try {
            val iv = combined.copyOfRange(0, GCM_IV_LENGTH_BYTES)
            val encrypted = combined.copyOfRange(GCM_IV_LENGTH_BYTES, combined.size)
            val cipher = Cipher.getInstance(TRANSFORMATION).apply {
                init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
            }
            String(cipher.doFinal(encrypted), Charsets.UTF_8)
        } catch (e: Exception) {
            Log.e(TAG, "Could not decrypt the stored token; treating as logged out", e)
            ""
        }
    }

    @Synchronized
    private fun getExistingKey(): SecretKey? {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return keyStore.getKey(KEY_ALIAS, null) as? SecretKey
    }

    @Synchronized
    private fun getOrCreateKey(): SecretKey = getExistingKey() ?: run {
        val spec = KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            .apply { init(spec) }
            .generateKey()
    }
}
