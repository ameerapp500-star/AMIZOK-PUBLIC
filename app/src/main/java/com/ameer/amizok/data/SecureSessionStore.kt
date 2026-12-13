package com.ameer.amizok.data

import android.content.Context
import android.util.Base64
import java.io.IOException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties

/**
 * Stores the AMIZOK session token encrypted with a non-exportable Android Keystore key.
 * Migrates the legacy plaintext token once, then removes the old preference entry.
 */
internal class SecureSessionStore(context: Context) {
    private val appContext = context.applicationContext
    private val securePrefs = appContext.getSharedPreferences(SECURE_PREFS, Context.MODE_PRIVATE)
    private val legacyPrefs = appContext.getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE)

    @Synchronized
    fun getToken(): String? {
        val encrypted = securePrefs.getString(TOKEN_VALUE, null)
        val ivText = securePrefs.getString(TOKEN_IV, null)
        if (!encrypted.isNullOrBlank() && !ivText.isNullOrBlank()) {
            return try {
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(
                    Cipher.DECRYPT_MODE,
                    getOrCreateKey(),
                    GCMParameterSpec(TAG_LENGTH_BITS, Base64.decode(ivText, Base64.NO_WRAP))
                )
                String(cipher.doFinal(Base64.decode(encrypted, Base64.NO_WRAP)), Charsets.UTF_8)
                    .takeIf { it.isNotBlank() }
            } catch (_: Exception) {
                clear()
                null
            }
        }
        return migrateLegacyToken()
    }

    @Synchronized
    fun setToken(token: String) {
        require(token.isNotBlank()) { "Session token must not be blank." }
        try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val encrypted = Base64.encodeToString(cipher.doFinal(token.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
            val iv = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
            if (!securePrefs.edit().putString(TOKEN_VALUE, encrypted).putString(TOKEN_IV, iv).commit()) {
                throw IOException("Unable to persist the encrypted AMIZOK session.")
            }
            legacyPrefs.edit().remove(LEGACY_TOKEN).apply()
        } catch (error: Exception) {
            throw IOException("تعذر حفظ جلسة AMIZOK بشكل آمن. سجّل الدخول مرة ثانية.", error)
        }
    }

    @Synchronized
    fun clear() {
        securePrefs.edit().remove(TOKEN_VALUE).remove(TOKEN_IV).commit()
        legacyPrefs.edit().remove(LEGACY_TOKEN).apply()
    }

    private fun migrateLegacyToken(): String? {
        val legacy = legacyPrefs.getString(LEGACY_TOKEN, null)?.takeIf { it.isNotBlank() } ?: return null
        return try {
            setToken(legacy)
            legacy
        } catch (_: Exception) {
            null
        }
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private companion object {
        const val SECURE_PREFS = "amizok_secure_session"
        const val LEGACY_PREFS = "amizok_session"
        const val LEGACY_TOKEN = "token"
        const val TOKEN_VALUE = "token_ciphertext"
        const val TOKEN_IV = "token_iv"
        const val KEY_ALIAS = "amizok.session.aes.v1"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val TAG_LENGTH_BITS = 128
    }
}
