package com.example.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.example.model.AiProvider
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores end-user-entered API keys (Groq / Gemini) locally in app-private storage,
 * encrypted with an AES-256-GCM key backed by Android Keystore.
 * Plaintext keys are never written to disk, backups, or logs.
 */
class SecureApiKeyStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun saveSettings(
        activeProvider: AiProvider,
        groqKey: String,
        groqModel: String,
        geminiKey: String,
        geminiModel: String
    ) {
        prefs.edit()
            .putString(KEY_ACTIVE_PROVIDER, activeProvider.id)
            .putString(KEY_GROQ_SECRET, encrypt(groqKey.trim()))
            .putString(KEY_GROQ_MODEL, groqModel.trim())
            .putString(KEY_GEMINI_SECRET, encrypt(geminiKey.trim()))
            .putString(KEY_GEMINI_MODEL, geminiModel.trim())
            .apply()
    }

    fun saveProvider(provider: AiProvider) {
        prefs.edit().putString(KEY_ACTIVE_PROVIDER, provider.id).apply()
    }

    fun saveGroq(key: String, model: String) {
        prefs.edit()
            .putString(KEY_GROQ_SECRET, encrypt(key.trim()))
            .putString(KEY_GROQ_MODEL, model.trim())
            .apply()
    }

    fun saveGemini(key: String, model: String) {
        prefs.edit()
            .putString(KEY_GEMINI_SECRET, encrypt(key.trim()))
            .putString(KEY_GEMINI_MODEL, model.trim())
            .apply()
    }

    fun clearGroqKey() {
        prefs.edit()
            .remove(KEY_GROQ_SECRET)
            .remove(KEY_GROQ_MODEL)
            .apply()
    }

    fun clearGeminiKey() {
        prefs.edit()
            .remove(KEY_GEMINI_SECRET)
            .remove(KEY_GEMINI_MODEL)
            .apply()
    }

    fun loadActiveProvider(): AiProvider =
        AiProvider.fromId(prefs.getString(KEY_ACTIVE_PROVIDER, AiProvider.OFFLINE.id))

    fun loadGroqKey(): String = decrypt(prefs.getString(KEY_GROQ_SECRET, null))
    fun loadGroqModel(): String = prefs.getString(KEY_GROQ_MODEL, "").orEmpty()

    fun loadGeminiKey(): String = decrypt(prefs.getString(KEY_GEMINI_SECRET, null))
    fun loadGeminiModel(): String = prefs.getString(KEY_GEMINI_MODEL, "").orEmpty()

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun encrypt(plainText: String): String {
        if (plainText.isEmpty()) return ""
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val iv = cipher.iv
            val cipherBytes = cipher.doFinal(plainText.toByteArray(StandardCharsets.UTF_8))
            val combined = ByteArray(1 + iv.size + cipherBytes.size)
            combined[0] = iv.size.toByte()
            System.arraycopy(iv, 0, combined, 1, iv.size)
            System.arraycopy(cipherBytes, 0, combined, 1 + iv.size, cipherBytes.size)
            Base64.encodeToString(combined, Base64.NO_WRAP)
        } catch (_: Exception) {
            ""
        }
    }

    private fun decrypt(encoded: String?): String {
        if (encoded.isNullOrBlank()) return ""
        return try {
            val combined = Base64.decode(encoded, Base64.NO_WRAP)
            if (combined.size < 2) return ""
            val ivLen = combined[0].toInt() and 0xFF
            if (combined.size <= 1 + ivLen) return ""
            val iv = combined.copyOfRange(1, 1 + ivLen)
            val cipherBytes = combined.copyOfRange(1 + ivLen, combined.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(cipherBytes), StandardCharsets.UTF_8)
        } catch (_: Exception) {
            ""
        }
    }

    private companion object {
        const val PREFS_NAME = "meshforge_ai_vault"
        const val KEY_ALIAS = "meshforge_api_vault_aes256"
        const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"

        const val KEY_ACTIVE_PROVIDER = "active_provider"
        const val KEY_GROQ_SECRET = "groq_api_key_enc"
        const val KEY_GROQ_MODEL = "groq_model_id"
        const val KEY_GEMINI_SECRET = "gemini_api_key_enc"
        const val KEY_GEMINI_MODEL = "gemini_model_id"
    }
}
