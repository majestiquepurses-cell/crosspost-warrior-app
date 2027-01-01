package com.example.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.vaultDataStore by preferencesDataStore(name = "cw_secure_vault")
private const val KEYSTORE_ALIAS = "crosspost_warrior_vault_key"
private const val ANDROID_KEYSTORE = "AndroidKeyStore"
private const val AES_MODE = "AES/GCM/NoPadding"
private const val TAG = "SecureTokenVault"

/**
 * Encrypts OAuth client configuration, access/refresh tokens, and PKCE state locally using
 * Android Keystore (AES-256-GCM). Secret tokens are never persisted in plaintext or Firestore.
 */
class SecureTokenVault(private val context: Context) {

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        keyStore.getKey(KEYSTORE_ALIAS, null)?.let { return it as SecretKey }

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEYSTORE_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    private fun encrypt(plaintext: String): String {
        val cipher = Cipher.getInstance(AES_MODE)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(1 + iv.size + ciphertext.size)
        combined[0] = iv.size.toByte()
        System.arraycopy(iv, 0, combined, 1, iv.size)
        System.arraycopy(ciphertext, 0, combined, 1 + iv.size, ciphertext.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): String? {
        return try {
            val combined = Base64.decode(encoded, Base64.NO_WRAP)
            val ivLen = combined[0].toInt() and 0xFF
            val iv = combined.copyOfRange(1, 1 + ivLen)
            val ciphertext = combined.copyOfRange(1 + ivLen, combined.size)
            val cipher = Cipher.getInstance(AES_MODE)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to decrypt vault entry", e)
            null
        }
    }

    suspend fun putSecret(key: String, value: String) {
        val prefKey = stringPreferencesKey("enc_$key")
        val encrypted = encrypt(value)
        context.vaultDataStore.edit { prefs ->
            prefs[prefKey] = encrypted
        }
    }

    suspend fun getSecret(key: String): String? {
        val prefKey = stringPreferencesKey("enc_$key")
        val encoded = context.vaultDataStore.data.first()[prefKey] ?: return null
        return decrypt(encoded)
    }

    suspend fun removeSecret(key: String) {
        val prefKey = stringPreferencesKey("enc_$key")
        context.vaultDataStore.edit { prefs ->
            prefs.remove(prefKey)
        }
    }

    suspend fun clearPlatformSecrets(platform: ServiceType) {
        val prefix = platform.name.lowercase()
        listOf(
            "${prefix}_access_token",
            "${prefix}_refresh_token",
            "${prefix}_page_id",
            "${prefix}_page_token",
            "${prefix}_oauth_state",
            "${prefix}_pkce_verifier"
        ).forEach { removeSecret(it) }
    }

    suspend fun saveClientConfig(platform: ServiceType, clientId: String, redirectUri: String) {
        val prefix = platform.name.lowercase()
        putSecret("${prefix}_client_id", clientId.trim())
        putSecret("${prefix}_redirect_uri", redirectUri.trim())
    }

    suspend fun getClientId(platform: ServiceType): String? =
        getSecret("${platform.name.lowercase()}_client_id")?.takeIf { it.isNotBlank() }

    suspend fun getRedirectUri(platform: ServiceType): String =
        getSecret("${platform.name.lowercase()}_redirect_uri")
            ?.takeIf { it.isNotBlank() }
            ?: "crosspostwarrior://oauth/callback/${platform.name.lowercase()}"

    suspend fun getAccessToken(platform: ServiceType): String? =
        getSecret("${platform.name.lowercase()}_access_token")?.takeIf { it.isNotBlank() }

    suspend fun saveTokens(platform: ServiceType, accessToken: String, refreshToken: String? = null) {
        val prefix = platform.name.lowercase()
        putSecret("${prefix}_access_token", accessToken.trim())
        if (!refreshToken.isNullOrBlank()) {
            putSecret("${prefix}_refresh_token", refreshToken.trim())
        }
    }

    suspend fun createAndStoreOAuthState(platform: ServiceType): String {
        val bytes = ByteArray(24)
        SecureRandom().nextBytes(bytes)
        val state = Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        putSecret("${platform.name.lowercase()}_oauth_state", state)
        return state
    }

    suspend fun validateAndConsumeOAuthState(platform: ServiceType, incomingState: String?): Boolean {
        if (incomingState.isNullOrBlank()) return false
        val key = "${platform.name.lowercase()}_oauth_state"
        val stored = getSecret(key) ?: return false
        removeSecret(key)
        return stored == incomingState
    }

    suspend fun saveBackendConfig(baseUrl: String, apiKey: String?) {
        putSecret("extractor_backend_url", baseUrl.trim().trimEnd('/'))
        if (!apiKey.isNullOrBlank()) {
            putSecret("extractor_api_key", apiKey.trim())
        }
    }

    suspend fun getBackendUrl(): String? =
        getSecret("extractor_backend_url")?.takeIf { it.isNotBlank() }

    suspend fun getBackendApiKey(): String? =
        getSecret("extractor_api_key")?.takeIf { it.isNotBlank() }

    suspend fun clearBackendConfig() {
        removeSecret("extractor_backend_url")
        removeSecret("extractor_api_key")
    }

    suspend fun saveYouTubeDataApiKey(apiKey: String) {
        if (apiKey.isBlank()) removeSecret("youtube_data_api_key")
        else putSecret("youtube_data_api_key", apiKey.trim())
    }

    suspend fun getYouTubeDataApiKey(): String? =
        getSecret("youtube_data_api_key")?.takeIf { it.isNotBlank() }

    // -----------------------------------------------------------------------
    // Generic per-integration encrypted credential storage (reuses AES-256-GCM)
    // -----------------------------------------------------------------------

    suspend fun saveIntegrationField(integrationId: String, fieldKey: String, value: String) {
        val clean = value.trim()
        val storageKey = resolveCanonicalKey(integrationId, fieldKey)
        if (clean.isBlank()) removeSecret(storageKey)
        else putSecret(storageKey, clean)
    }

    suspend fun getIntegrationField(integrationId: String, fieldKey: String): String? {
        val storageKey = resolveCanonicalKey(integrationId, fieldKey)
        return getSecret(storageKey)?.takeIf { it.isNotBlank() }
    }

    suspend fun getIntegrationFieldMask(integrationId: String, fieldKey: String): String? {
        val raw = getIntegrationField(integrationId, fieldKey) ?: return null
        return maskSecret(raw)
    }

    suspend fun removeIntegrationField(integrationId: String, fieldKey: String) {
        removeSecret(resolveCanonicalKey(integrationId, fieldKey))
    }

    suspend fun clearIntegrationFields(integrationId: String, fieldKeys: List<String>) {
        fieldKeys.forEach { removeSecret(resolveCanonicalKey(integrationId, it)) }
    }

    private fun resolveCanonicalKey(integrationId: String, fieldKey: String): String {
        val id = integrationId.lowercase()
        // Keep exact backwards compatibility with existing keys used by SocialPlatformApis & BackendExtractorClient
        return when {
            id == "youtube" && fieldKey == "api_key" -> "youtube_data_api_key"
            id == "youtube" && fieldKey == "client_id" -> "youtube_client_id"
            id == "youtube" && fieldKey == "redirect_uri" -> "youtube_redirect_uri"
            id == "youtube" && fieldKey == "access_token" -> "youtube_access_token"
            id == "youtube" && fieldKey == "refresh_token" -> "youtube_refresh_token"
            id == "facebook" && fieldKey == "app_id" -> "facebook_client_id"
            id == "facebook" && fieldKey == "redirect_uri" -> "facebook_redirect_uri"
            id == "facebook" && fieldKey == "access_token" -> "facebook_access_token"
            id == "facebook" && fieldKey == "refresh_token" -> "facebook_refresh_token"
            id == "tiktok" && fieldKey == "client_id" -> "tiktok_client_id"
            id == "tiktok" && fieldKey == "redirect_uri" -> "tiktok_redirect_uri"
            id == "tiktok" && fieldKey == "access_token" -> "tiktok_access_token"
            id == "tiktok" && fieldKey == "refresh_token" -> "tiktok_refresh_token"
            else -> "${id}_${fieldKey}"
        }
    }

    companion object {
        fun maskSecret(secret: String, visibleTail: Int = 4): String {
            val trimmed = secret.trim()
            if (trimmed.isEmpty()) return ""
            if (trimmed.length <= visibleTail) return "••••"
            val tail = trimmed.takeLast(visibleTail)
            return "••••••••$tail"
        }
    }
}

