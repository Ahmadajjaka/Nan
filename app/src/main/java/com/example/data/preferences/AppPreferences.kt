package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.AppThemePalette
import com.example.domain.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.security.MessageDigest
import java.security.SecureRandom

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "almamo_prefs")

data class PrinterConfig(
    val mode: String = "A4_PDF", // THERMAL_WIFI, THERMAL_BT, THERMAL_USB, A4_PDF
    val paperWidthMm: Int = 80, // 58 or 80
    val wifiIp: String = "192.168.1.100",
    val wifiPort: Int = 9100,
    val bluetoothAddress: String = "",
    val bluetoothName: String = ""
)

class AppPreferences(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val THEME_PALETTE = stringPreferencesKey("theme_palette")
        val PIN_HASH = stringPreferencesKey("pin_hash")
        val BIOMETRIC_ENABLED = booleanPreferencesKey("biometric_enabled")
        val BIOMETRIC_ADMIN_READY = booleanPreferencesKey("biometric_admin_ready")
        val BIOMETRIC_PASSWORD_FALLBACK = booleanPreferencesKey("biometric_password_fallback")
        val LOCK_ON_BACKGROUND = booleanPreferencesKey("lock_on_background")
        val ADMIN_PASSWORD_CONFIGURED = booleanPreferencesKey("admin_password_configured")
        val INVOICE_COUNTER = intPreferencesKey("invoice_counter")
        val PRINTER_MODE = stringPreferencesKey("printer_mode")
        val PAPER_WIDTH_MM = intPreferencesKey("paper_width_mm")
        val PRINTER_WIFI_IP = stringPreferencesKey("printer_wifi_ip")
        val PRINTER_WIFI_PORT = intPreferencesKey("printer_wifi_port")
        val PRINTER_BT_ADDRESS = stringPreferencesKey("printer_bt_address")
        val PRINTER_BT_NAME = stringPreferencesKey("printer_bt_name")
        val LAST_BACKUP_AT = longPreferencesKey("last_backup_at")
        val LAST_SYNC_AT = longPreferencesKey("last_sync_at")

        // SQLite-First & Optional Firebase Controls
        val FIREBASE_ENABLED = booleanPreferencesKey("firebase_enabled")
        val CLOUD_LAST_ERROR = stringPreferencesKey("cloud_last_error")
        val FIRESTORE_MIGRATED_AT = longPreferencesKey("firestore_migrated_at")
        val ACTIVE_LOCAL_USER_ID = stringPreferencesKey("active_local_user_id")

        // Local SAF Backup Settings
        val LOCAL_SAF_TREE_URI = stringPreferencesKey("local_saf_tree_uri")
        val LOCAL_SAF_FOLDER_LABEL = stringPreferencesKey("local_saf_folder_label")
        val AUTO_LOCAL_BACKUP_ENABLED = booleanPreferencesKey("auto_local_backup_enabled")
        val LOCAL_BACKUP_FREQUENCY = stringPreferencesKey("local_backup_frequency") // DAILY | WEEKLY
        val LOCAL_BACKUP_RETENTION = intPreferencesKey("local_backup_retention")
        val BACKUP_ON_EXIT = booleanPreferencesKey("backup_on_exit")
        val LAST_LOCAL_BACKUP_AT = longPreferencesKey("last_local_backup_at")
        val LAST_LOCAL_BACKUP_FILE = stringPreferencesKey("last_local_backup_file")
        val LAST_LOCAL_BACKUP_ERROR = stringPreferencesKey("last_local_backup_error")
        val LOCAL_DATA_DIRTY_FOR_EXIT_BACKUP = booleanPreferencesKey("local_data_dirty_for_exit_backup")

        // Local Offline AI Voice Engine Settings
        val ACTIVE_LOCAL_VOICE_MODEL_ID = stringPreferencesKey("active_local_voice_model_id")
        val VOICE_AUTO_EXECUTE_ENABLED = booleanPreferencesKey("voice_auto_execute_enabled")
    }

    val themeMode: Flow<ThemeMode> = context.dataStore.data.map { prefs ->
        val raw = prefs[Keys.THEME_MODE]
        ThemeMode.entries.firstOrNull { it.name == raw } ?: ThemeMode.LIGHT
    }

    val themePalette: Flow<AppThemePalette> = context.dataStore.data.map { prefs ->
        val raw = prefs[Keys.THEME_PALETTE]
        if (raw != null) {
            AppThemePalette.fromString(raw)
        } else {
            when (prefs[Keys.THEME_MODE]) {
                ThemeMode.DARK.name -> AppThemePalette.MIDNIGHT_CARBON
                else -> AppThemePalette.DAYLIGHT_SLATE
            }
        }
    }

    val hasPinLock: Flow<Boolean> = context.dataStore.data.map { prefs ->
        !prefs[Keys.PIN_HASH].isNullOrBlank()
    }

    val biometricEnabled: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[Keys.BIOMETRIC_ENABLED] ?: false
    }

    val biometricAdminReady: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[Keys.BIOMETRIC_ADMIN_READY] ?: false
    }

    val biometricPasswordFallbackEnabled: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[Keys.BIOMETRIC_PASSWORD_FALLBACK] ?: true
    }

    val lockOnBackground: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[Keys.LOCK_ON_BACKGROUND] ?: false
    }

    val adminPasswordConfigured: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[Keys.ADMIN_PASSWORD_CONFIGURED] ?: !prefs[Keys.PIN_HASH].isNullOrBlank()
    }

    val printerConfig: Flow<PrinterConfig> = context.dataStore.data.map { prefs ->
        PrinterConfig(
            mode = prefs[Keys.PRINTER_MODE] ?: "A4_PDF",
            paperWidthMm = prefs[Keys.PAPER_WIDTH_MM] ?: 80,
            wifiIp = prefs[Keys.PRINTER_WIFI_IP] ?: "192.168.1.100",
            wifiPort = prefs[Keys.PRINTER_WIFI_PORT] ?: 9100,
            bluetoothAddress = prefs[Keys.PRINTER_BT_ADDRESS] ?: "",
            bluetoothName = prefs[Keys.PRINTER_BT_NAME] ?: ""
        )
    }

    val lastBackupAt: Flow<Long> = context.dataStore.data.map { it[Keys.LAST_BACKUP_AT] ?: 0L }
    val lastSyncAt: Flow<Long> = context.dataStore.data.map { it[Keys.LAST_SYNC_AT] ?: 0L }

    // Default OFF per SQLite-first architecture
    val firebaseEnabled: Flow<Boolean> = context.dataStore.data.map { it[Keys.FIREBASE_ENABLED] ?: false }
    val cloudLastError: Flow<String> = context.dataStore.data.map { it[Keys.CLOUD_LAST_ERROR] ?: "" }
    val firestoreMigratedAt: Flow<Long> = context.dataStore.data.map { it[Keys.FIRESTORE_MIGRATED_AT] ?: 0L }
    val activeLocalUserId: Flow<String> = context.dataStore.data.map {
        it[Keys.ACTIVE_LOCAL_USER_ID]?.takeIf { uid -> uid.isNotBlank() } ?: "local_admin"
    }

    val localSafTreeUri: Flow<String> = context.dataStore.data.map { it[Keys.LOCAL_SAF_TREE_URI] ?: "" }
    val localSafFolderLabel: Flow<String> = context.dataStore.data.map { it[Keys.LOCAL_SAF_FOLDER_LABEL] ?: "" }
    val autoLocalBackupEnabled: Flow<Boolean> = context.dataStore.data.map { it[Keys.AUTO_LOCAL_BACKUP_ENABLED] ?: true }
    val localBackupFrequency: Flow<String> = context.dataStore.data.map { it[Keys.LOCAL_BACKUP_FREQUENCY] ?: "DAILY" }
    val localBackupRetention: Flow<Int> = context.dataStore.data.map { (it[Keys.LOCAL_BACKUP_RETENTION] ?: 14).coerceIn(1, 100) }
    val backupOnExit: Flow<Boolean> = context.dataStore.data.map { it[Keys.BACKUP_ON_EXIT] ?: true }
    val lastLocalBackupAt: Flow<Long> = context.dataStore.data.map { it[Keys.LAST_LOCAL_BACKUP_AT] ?: 0L }
    val lastLocalBackupFile: Flow<String> = context.dataStore.data.map { it[Keys.LAST_LOCAL_BACKUP_FILE] ?: "" }
    val lastLocalBackupError: Flow<String> = context.dataStore.data.map { it[Keys.LAST_LOCAL_BACKUP_ERROR] ?: "" }
    val localDataDirtyForExitBackup: Flow<Boolean> = context.dataStore.data.map { it[Keys.LOCAL_DATA_DIRTY_FOR_EXIT_BACKUP] ?: false }
    val activeLocalVoiceModelId: Flow<String> = context.dataStore.data.map { it[Keys.ACTIVE_LOCAL_VOICE_MODEL_ID] ?: "" }
    val voiceAutoExecuteEnabled: Flow<Boolean> = context.dataStore.data.map { it[Keys.VOICE_AUTO_EXECUTE_ENABLED] ?: true }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = mode.name
            prefs[Keys.THEME_PALETTE] = when (mode) {
                ThemeMode.DARK -> AppThemePalette.MIDNIGHT_CARBON.name
                ThemeMode.LIGHT -> AppThemePalette.DAYLIGHT_SLATE.name
                ThemeMode.SYSTEM -> AppThemePalette.SYSTEM_AUTO.name
            }
        }
    }

    suspend fun setThemePalette(palette: AppThemePalette) {
        context.dataStore.edit { prefs ->
            prefs[Keys.THEME_PALETTE] = palette.name
            prefs[Keys.THEME_MODE] = when (palette) {
                AppThemePalette.MIDNIGHT_CARBON -> ThemeMode.DARK.name
                AppThemePalette.SYSTEM_AUTO -> ThemeMode.SYSTEM.name
                else -> ThemeMode.LIGHT.name
            }
        }
    }

    suspend fun setPin(pin: String?) {
        context.dataStore.edit { prefs ->
            if (pin.isNullOrBlank()) {
                prefs.remove(Keys.PIN_HASH)
                prefs[Keys.BIOMETRIC_ENABLED] = false
                prefs[Keys.BIOMETRIC_ADMIN_READY] = false
                prefs[Keys.ADMIN_PASSWORD_CONFIGURED] = false
            } else {
                prefs[Keys.PIN_HASH] = hashPin(pin)
                prefs[Keys.ADMIN_PASSWORD_CONFIGURED] = true
            }
        }
    }

    suspend fun saveAdminPassword(rawPassword: String, enableBiometric: Boolean) {
        val clean = rawPassword.trim()
        context.dataStore.edit { prefs ->
            prefs[Keys.PIN_HASH] = hashPin(clean)
            prefs[Keys.ADMIN_PASSWORD_CONFIGURED] = true
            prefs[Keys.BIOMETRIC_ENABLED] = enableBiometric
            if (enableBiometric) {
                prefs[Keys.BIOMETRIC_ADMIN_READY] = true
            }
        }
    }

    suspend fun enrollAdminBiometricWithSealedSecret() {
        context.dataStore.edit { prefs ->
            if (prefs[Keys.PIN_HASH].isNullOrBlank()) {
                val randomBytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
                val token = randomBytes.joinToString("") { "%02x".format(it) }
                prefs[Keys.PIN_HASH] = hashPin(token)
            }
            prefs[Keys.ADMIN_PASSWORD_CONFIGURED] = true
            prefs[Keys.BIOMETRIC_ENABLED] = true
            prefs[Keys.BIOMETRIC_ADMIN_READY] = true
        }
    }

    suspend fun verifyPin(pin: String): Boolean {
        val stored = context.dataStore.data.first()[Keys.PIN_HASH] ?: return true
        return stored == hashPin(pin.trim())
    }

    suspend fun verifyAdminPasswordStrict(password: String): Boolean {
        val stored = context.dataStore.data.first()[Keys.PIN_HASH] ?: return false
        return stored == hashPin(password.trim())
    }

    suspend fun setBiometricEnabled(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.BIOMETRIC_ENABLED] = enabled
            if (enabled) prefs[Keys.BIOMETRIC_ADMIN_READY] = true
        }
    }

    suspend fun setBiometricPasswordFallback(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.BIOMETRIC_PASSWORD_FALLBACK] = enabled
        }
    }

    suspend fun setLockOnBackground(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.LOCK_ON_BACKGROUND] = enabled
        }
    }

    suspend fun nextInvoiceNumber(devicePrefix: String): String {
        var nextNum = 1
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.INVOICE_COUNTER] ?: 0
            nextNum = current + 1
            prefs[Keys.INVOICE_COUNTER] = nextNum
        }
        val cleanPrefix = devicePrefix.ifBlank { "A" }
        return "$cleanPrefix-${nextNum.toString().padStart(4, '0')}"
    }

    suspend fun resetInvoiceCounter() {
        context.dataStore.edit { prefs ->
            prefs[Keys.INVOICE_COUNTER] = 0
        }
    }

    suspend fun updatePrinterConfig(config: PrinterConfig) {
        context.dataStore.edit { prefs ->
            prefs[Keys.PRINTER_MODE] = config.mode
            prefs[Keys.PAPER_WIDTH_MM] = config.paperWidthMm
            prefs[Keys.PRINTER_WIFI_IP] = config.wifiIp
            prefs[Keys.PRINTER_WIFI_PORT] = config.wifiPort
            prefs[Keys.PRINTER_BT_ADDRESS] = config.bluetoothAddress
            prefs[Keys.PRINTER_BT_NAME] = config.bluetoothName
        }
    }

    suspend fun recordBackupTime(timeMillis: Long = System.currentTimeMillis()) {
        context.dataStore.edit { it[Keys.LAST_BACKUP_AT] = timeMillis }
    }

    suspend fun recordSyncTime(timeMillis: Long = System.currentTimeMillis()) {
        context.dataStore.edit { it[Keys.LAST_SYNC_AT] = timeMillis }
    }

    suspend fun setFirebaseEnabled(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.FIREBASE_ENABLED] = enabled
            if (!enabled) {
                prefs[Keys.CLOUD_LAST_ERROR] = ""
            }
        }
    }

    suspend fun setCloudLastError(error: String) {
        context.dataStore.edit { it[Keys.CLOUD_LAST_ERROR] = error.take(400) }
    }

    suspend fun setFirestoreMigratedAt(timestampMillis: Long = System.currentTimeMillis()) {
        context.dataStore.edit { it[Keys.FIRESTORE_MIGRATED_AT] = timestampMillis }
    }

    suspend fun setActiveLocalUserId(userId: String) {
        context.dataStore.edit { it[Keys.ACTIVE_LOCAL_USER_ID] = userId.ifBlank { "local_admin" } }
    }

    suspend fun setLocalSafFolder(treeUri: String, label: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.LOCAL_SAF_TREE_URI] = treeUri
            prefs[Keys.LOCAL_SAF_FOLDER_LABEL] = label
        }
    }

    suspend fun updateLocalBackupSchedule(
        autoEnabled: Boolean,
        frequency: String,
        retentionCount: Int,
        backupOnExit: Boolean
    ) {
        context.dataStore.edit { prefs ->
            prefs[Keys.AUTO_LOCAL_BACKUP_ENABLED] = autoEnabled
            prefs[Keys.LOCAL_BACKUP_FREQUENCY] = if (frequency == "WEEKLY") "WEEKLY" else "DAILY"
            prefs[Keys.LOCAL_BACKUP_RETENTION] = retentionCount.coerceIn(1, 100)
            prefs[Keys.BACKUP_ON_EXIT] = backupOnExit
        }
    }

    suspend fun recordLocalBackupSuccess(fileName: String, timestampMillis: Long = System.currentTimeMillis()) {
        context.dataStore.edit { prefs ->
            prefs[Keys.LAST_LOCAL_BACKUP_AT] = timestampMillis
            prefs[Keys.LAST_LOCAL_BACKUP_FILE] = fileName
            prefs[Keys.LAST_LOCAL_BACKUP_ERROR] = ""
            prefs[Keys.LOCAL_DATA_DIRTY_FOR_EXIT_BACKUP] = false
        }
    }

    suspend fun recordLocalBackupFailure(errorMessage: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.LAST_LOCAL_BACKUP_ERROR] = errorMessage.take(400)
        }
    }

    suspend fun markLocalDataDirty(dirty: Boolean = true) {
        context.dataStore.edit { prefs ->
            prefs[Keys.LOCAL_DATA_DIRTY_FOR_EXIT_BACKUP] = dirty
        }
    }

    suspend fun setActiveLocalVoiceModelId(modelId: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.ACTIVE_LOCAL_VOICE_MODEL_ID] = modelId
        }
    }

    suspend fun setVoiceAutoExecuteEnabled(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.VOICE_AUTO_EXECUTE_ENABLED] = enabled
        }
    }

    fun hashPin(pin: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest("almamo:$pin".toByteArray())
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
