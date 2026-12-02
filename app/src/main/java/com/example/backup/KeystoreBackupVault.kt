package com.example.backup

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface VaultCipher {
    fun encrypt(plaintext: ByteArray): Pair<ByteArray, ByteArray> // iv to ciphertext
    fun decrypt(iv: ByteArray, ciphertext: ByteArray): ByteArray
}

class AndroidKeyStoreVaultCipher(
    private val keyAlias: String = DEFAULT_KEY_ALIAS
) : VaultCipher {

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(keyAlias, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    override fun encrypt(plaintext: ByteArray): Pair<ByteArray, ByteArray> {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(plaintext)
        return cipher.iv to encrypted
    }

    override fun decrypt(iv: ByteArray, ciphertext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        val spec = GCMParameterSpec(128, iv)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), spec)
        return cipher.doFinal(ciphertext)
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val DEFAULT_KEY_ALIAS = "almamo_backup_keystore_master"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}

data class BackupVaultConfig(
    val backupAccountEmail: String = "",
    val backupFolderId: String = "",
    val hasRecoveryPassphrase: Boolean = false,
    val autoBackupEnabled: Boolean = true,
    val scheduleHour: Int = 2, // 02:00 AM default overnight
    val wifiOnly: Boolean = true,
    val retentionCount: Int = 30,
    val lastBackupAt: Long = 0L,
    val lastBackupSizeBytes: Long = 0L,
    val lastBackupFileName: String = "",
    val availableBackupsCount: Int = 0
)

@Serializable
private data class SealedVaultSecrets(
    val recoveryPassphrase: String = "",
    val cachedAccessToken: String = "",
    val accessTokenExpiresAtMillis: Long = 0L
)

/**
 * Isolated secure storage for Google Drive Backup settings and Keystore-wrapped credentials.
 * - Never writes secrets into DataStore, Room backup payloads, or logs.
 * - Uses AndroidKeyStore AES-256-GCM to seal the Admin recovery passphrase & short-lived access token
 *   locally so unattended daily WorkManager backups can run securely.
 */
class KeystoreBackupVault(
    context: Context,
    private val vaultCipher: VaultCipher = AndroidKeyStoreVaultCipher()
) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val json = Json { ignoreUnknownKeys = true }

    private val _config = MutableStateFlow(readPublicConfig())
    val config: StateFlow<BackupVaultConfig> = _config.asStateFlow()

    fun currentConfig(): BackupVaultConfig = _config.value

    fun setBackupAccount(email: String, folderId: String = "") {
        prefs.edit()
            .putString(KEY_BACKUP_EMAIL, email.trim())
            .apply {
                if (folderId.isNotBlank()) putString(KEY_FOLDER_ID, folderId.trim())
                else remove(KEY_FOLDER_ID)
            }
            .apply()
        clearCachedAccessToken()
        refreshFlow()
    }

    fun setBackupFolderId(folderId: String) {
        prefs.edit().putString(KEY_FOLDER_ID, folderId.trim()).apply()
        refreshFlow()
    }

    fun clearBackupAccount() {
        prefs.edit()
            .remove(KEY_BACKUP_EMAIL)
            .remove(KEY_FOLDER_ID)
            .apply()
        clearCachedAccessToken()
        refreshFlow()
    }

    fun updateScheduleSettings(
        autoBackupEnabled: Boolean,
        scheduleHour: Int,
        wifiOnly: Boolean,
        retentionCount: Int = 30
    ) {
        prefs.edit()
            .putBoolean(KEY_AUTO_ENABLED, autoBackupEnabled)
            .putInt(KEY_SCHEDULE_HOUR, scheduleHour.coerceIn(0, 23))
            .putBoolean(KEY_WIFI_ONLY, wifiOnly)
            .putInt(KEY_RETENTION_COUNT, retentionCount.coerceIn(5, 90))
            .apply()
        refreshFlow()
    }

    fun recordSuccessfulBackup(
        timestampMillis: Long,
        sizeBytes: Long,
        fileName: String,
        availableBackupsCount: Int? = null
    ) {
        prefs.edit().apply {
            putLong(KEY_LAST_BACKUP_AT, timestampMillis)
            putLong(KEY_LAST_BACKUP_SIZE, sizeBytes)
            putString(KEY_LAST_BACKUP_NAME, fileName)
            if (availableBackupsCount != null) {
                putInt(KEY_AVAILABLE_COUNT, availableBackupsCount.coerceAtLeast(0))
            }
        }.apply()
        refreshFlow()
    }

    fun updateAvailableBackupsCount(count: Int) {
        prefs.edit().putInt(KEY_AVAILABLE_COUNT, count.coerceAtLeast(0)).apply()
        refreshFlow()
    }

    fun saveRecoveryPassphrase(passphrase: String) {
        require(passphrase.length >= 6) { "عبارة الاسترداد يجب أن تكون 6 أحرف على الأقل" }
        val current = readSealedSecrets()
        writeSealedSecrets(current.copy(recoveryPassphrase = passphrase))
        prefs.edit().putBoolean(KEY_HAS_PASSPHRASE, true).apply()
        refreshFlow()
    }

    fun getRecoveryPassphrase(): String? {
        return readSealedSecrets().recoveryPassphrase.takeIf { it.isNotBlank() }
    }

    fun cacheAccessToken(token: String, expiresAtMillis: Long) {
        val current = readSealedSecrets()
        writeSealedSecrets(
            current.copy(
                cachedAccessToken = token,
                accessTokenExpiresAtMillis = expiresAtMillis
            )
        )
    }

    fun getValidCachedAccessToken(nowMillis: Long = System.currentTimeMillis()): String? {
        val secrets = readSealedSecrets()
        if (secrets.cachedAccessToken.isBlank()) return null
        // Require at least 2 minutes margin before expiry
        return if (secrets.accessTokenExpiresAtMillis > nowMillis + 120_000L) {
            secrets.cachedAccessToken
        } else {
            null
        }
    }

    fun clearCachedAccessToken() {
        val current = readSealedSecrets()
        writeSealedSecrets(current.copy(cachedAccessToken = "", accessTokenExpiresAtMillis = 0L))
    }

    /**
     * Exposes raw private prefs keys ONLY for unit-test assertions verifying no plaintext secret leaks.
     */
    internal fun rawStoredKeyValuesForVerification(): Map<String, *> = prefs.all

    private fun readSealedSecrets(): SealedVaultSecrets {
        val ivB64 = prefs.getString(KEY_SEALED_IV, null) ?: return SealedVaultSecrets()
        val dataB64 = prefs.getString(KEY_SEALED_DATA, null) ?: return SealedVaultSecrets()
        return runCatching {
            val iv = Base64.decode(ivB64, Base64.NO_WRAP)
            val cipherBytes = Base64.decode(dataB64, Base64.NO_WRAP)
            val plainJson = vaultCipher.decrypt(iv, cipherBytes).toString(Charsets.UTF_8)
            json.decodeFromString<SealedVaultSecrets>(plainJson)
        }.getOrDefault(SealedVaultSecrets())
    }

    private fun writeSealedSecrets(secrets: SealedVaultSecrets) {
        val raw = json.encodeToString(secrets).toByteArray(Charsets.UTF_8)
        val (iv, cipherBytes) = vaultCipher.encrypt(raw)
        prefs.edit()
            .putString(KEY_SEALED_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
            .putString(KEY_SEALED_DATA, Base64.encodeToString(cipherBytes, Base64.NO_WRAP))
            .apply()
    }

    private fun readPublicConfig(): BackupVaultConfig {
        return BackupVaultConfig(
            backupAccountEmail = prefs.getString(KEY_BACKUP_EMAIL, "").orEmpty(),
            backupFolderId = prefs.getString(KEY_FOLDER_ID, "").orEmpty(),
            hasRecoveryPassphrase = prefs.getBoolean(KEY_HAS_PASSPHRASE, false),
            autoBackupEnabled = prefs.getBoolean(KEY_AUTO_ENABLED, true),
            scheduleHour = prefs.getInt(KEY_SCHEDULE_HOUR, 2).coerceIn(0, 23),
            wifiOnly = prefs.getBoolean(KEY_WIFI_ONLY, true),
            retentionCount = prefs.getInt(KEY_RETENTION_COUNT, 30).coerceIn(5, 90),
            lastBackupAt = prefs.getLong(KEY_LAST_BACKUP_AT, 0L),
            lastBackupSizeBytes = prefs.getLong(KEY_LAST_BACKUP_SIZE, 0L),
            lastBackupFileName = prefs.getString(KEY_LAST_BACKUP_NAME, "").orEmpty(),
            availableBackupsCount = prefs.getInt(KEY_AVAILABLE_COUNT, 0)
        )
    }

    private fun refreshFlow() {
        _config.value = readPublicConfig()
    }

    companion object {
        private const val PREFS_NAME = "almamo_secure_backup_vault"
        private const val KEY_BACKUP_EMAIL = "backup_account_email"
        private const val KEY_FOLDER_ID = "backup_folder_id"
        private const val KEY_HAS_PASSPHRASE = "has_recovery_passphrase"
        private const val KEY_AUTO_ENABLED = "auto_backup_enabled"
        private const val KEY_SCHEDULE_HOUR = "backup_schedule_hour"
        private const val KEY_WIFI_ONLY = "backup_wifi_only"
        private const val KEY_RETENTION_COUNT = "backup_retention_count"
        private const val KEY_LAST_BACKUP_AT = "last_backup_at"
        private const val KEY_LAST_BACKUP_SIZE = "last_backup_size_bytes"
        private const val KEY_LAST_BACKUP_NAME = "last_backup_file_name"
        private const val KEY_AVAILABLE_COUNT = "available_backups_count"
        private const val KEY_SEALED_IV = "sealed_secrets_iv"
        private const val KEY_SEALED_DATA = "sealed_secrets_blob"
    }
}
