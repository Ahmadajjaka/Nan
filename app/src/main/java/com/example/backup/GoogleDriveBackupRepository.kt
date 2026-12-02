package com.example.backup

import android.content.Context
import androidx.room.withTransaction
import com.example.data.local.*
import com.example.data.preferences.AppPreferences
import com.example.data.remote.AuthManager
import com.example.data.remote.FirestoreSyncRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.zip.GZIPOutputStream

enum class BackupStage(val labelAr: String) {
    IDLE("جاهز"),
    PACKAGING("جاري تجميع وضغط البيانات المحاسبية..."),
    ENCRYPTING("جاري التشفير AES-256-GCM..."),
    UPLOADING("جاري الرفع المشفر إلى Google Drive..."),
    VERIFYING("جاري التحقق من السلامة وترتيب النسخ..."),
    DOWNLOADING("جاري تنزيل النسخة المشفرة..."),
    RESTORING("جاري الاستعادة الذرية الآمنة...")
}

data class RestorePreview(
    val driveFile: DriveBackupFile,
    val stagedEncryptedFile: File,
    val header: EncryptedBackupHeader,
    val manifest: BackupManifest,
    val payload: FullAccountingBackupPayload
)

/**
 * Orchestrates encrypted Google Drive backups, Admin authorization enforcement, atomic restores,
 * pre-restore local safety snapshots, and WorkManager scheduling coordination.
 */
class GoogleDriveBackupRepository(
    private val context: Context,
    private val dbProvider: () -> AlMamoDatabase,
    private val preferences: AppPreferences,
    private val authManager: AuthManager,
    private val syncRepository: FirestoreSyncRepository,
    val vault: KeystoreBackupVault,
    val driveAuth: GoogleDriveAuthHelper,
    val driveApi: GoogleDriveApiClient,
    val cryptoEngine: BackupCryptoEngine = BackupCryptoEngine()
) {
    constructor(
        context: Context,
        database: AlMamoDatabase,
        preferences: AppPreferences,
        authManager: AuthManager,
        syncRepository: FirestoreSyncRepository,
        vault: KeystoreBackupVault,
        driveAuth: GoogleDriveAuthHelper,
        driveApi: GoogleDriveApiClient,
        cryptoEngine: BackupCryptoEngine = BackupCryptoEngine()
    ) : this(
        context = context,
        dbProvider = { database },
        preferences = preferences,
        authManager = authManager,
        syncRepository = syncRepository,
        vault = vault,
        driveAuth = driveAuth,
        driveApi = driveApi,
        cryptoEngine = cryptoEngine
    )

    private val database: AlMamoDatabase get() = dbProvider()
    private val dao: AlMamoDao get() = database.dao()
    private val backupMutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }

    private val _stage = MutableStateFlow(BackupStage.IDLE)
    val stage: StateFlow<BackupStage> = _stage.asStateFlow()

    val vaultConfig: StateFlow<BackupVaultConfig> = vault.config

    fun observeBackupLogs(): Flow<List<BackupOperationLogEntity>> = dao.observeBackupLogs()

    /**
     * Enforces Admin-only permission before any backup configuration, upload, or restore.
     * Supports both Firebase-authenticated Admins and offline-first local SQLite Admins.
     */
    suspend fun assertAdminAuthorized(): Result<StoreMemberEntity> {
        val firebaseUser = authManager.currentUser
        if (firebaseUser != null) {
            val member = dao.getMember(firebaseUser.uid)
            val isBootstrapAdmin = firebaseUser.email.equals(
                FirestoreSyncRepository.BOOTSTRAP_ADMIN_EMAIL,
                ignoreCase = true
            ) && firebaseUser.isEmailVerified
            return if (member?.role == "admin" || isBootstrapAdmin) {
                Result.success(
                    member ?: StoreMemberEntity(
                        id = firebaseUser.uid,
                        storeOwnerUid = firebaseUser.uid,
                        email = firebaseUser.email.orEmpty(),
                        displayName = firebaseUser.displayName ?: "أحمد نوار المامو",
                        role = "admin",
                        active = true,
                        devicePrefix = "A",
                        canCreateSale = true,
                        canViewCostPrice = true,
                        canViewProfit = true,
                        canEditPrices = true,
                        canDeleteInvoice = true,
                        canViewReports = true
                    )
                )
            } else {
                Result.failure(SecurityException("إدارة النسخ الاحتياطي السحابي مخصصة لمدير المتجر فقط"))
            }
        }

        val activeLocalId = preferences.activeLocalUserId.first().ifBlank { AlMamoDatabase.DEFAULT_LOCAL_ADMIN_ID }
        val activeLocalMember = dao.getMember(activeLocalId)
        if (activeLocalMember != null && !activeLocalMember.deleted && activeLocalMember.active) {
            return if (activeLocalMember.role == "admin") {
                Result.success(activeLocalMember)
            } else {
                Result.failure(SecurityException("إدارة النسخ الاحتياطي السحابي مخصصة لمدير المتجر فقط"))
            }
        }

        if (activeLocalId == AlMamoDatabase.DEFAULT_LOCAL_ADMIN_ID) {
            val defaultAdmin = dao.getMember(AlMamoDatabase.DEFAULT_LOCAL_ADMIN_ID)
            if (defaultAdmin != null && !defaultAdmin.deleted && defaultAdmin.active && defaultAdmin.role == "admin") {
                return Result.success(defaultAdmin)
            }
        }

        return Result.failure(SecurityException("يجب تسجيل الدخول أولاً"))
    }

    /**
     * Captures a sanitized snapshot of all 15 accounting entities (zero passwords, tokens, PINs, or API keys).
     */
    suspend fun buildSanitizedAccountingPayload(): FullAccountingBackupPayload = withContext(Dispatchers.IO) {
        val rawSettings = dao.getSettings()
        val sanitizedMembers = dao.getAllMembersList().map { it.copy(inviteCode = "") }
        FullAccountingBackupPayload(
            formatVersion = BackupCryptoEngine.FORMAT_VERSION,
            exportedAt = System.currentTimeMillis(),
            storeId = FirestoreSyncRepository.STORE_ID,
            settings = rawSettings,
            members = sanitizedMembers,
            categories = dao.getAllCategoriesList(),
            products = dao.getAllProductsList(),
            exchangeRates = dao.getAllExchangeRatesList(),
            customers = dao.getAllCustomersList(),
            suppliers = dao.getAllSuppliersList(),
            invoices = dao.getAllInvoicesList(),
            invoiceItems = dao.getAllInvoiceItemsList(),
            stockMovements = dao.getAllStockMovementsList(),
            payments = dao.getAllPaymentsList(),
            debts = dao.getAllDebtsList(),
            expenses = dao.getAllExpensesList(),
            dailySummaries = dao.getAllDailySummariesList(),
            monthlySummaries = dao.getAllMonthlySummariesList(),
            auditLogs = dao.getAllAuditLogsList()
        )
    }

    suspend fun performEncryptedCloudBackup(
        triggerSource: String = "MANUAL",
        overridePassphrase: String? = null
    ): Result<BackupOperationLogEntity> = withContext(Dispatchers.IO) {
        if (!backupMutex.tryLock()) {
            return@withContext Result.failure(IllegalStateException("توجد عملية نسخ احتياطي جارية حالياً"))
        }
        val stagingDir = File(context.cacheDir, "drive_backup_staging").apply { mkdirs() }
        val zipFile = File(stagingDir, "staging_${UUID.randomUUID()}.zip")
        val encFile = File(stagingDir, "staging_${UUID.randomUUID()}.almamo.enc")
        val config = vault.currentConfig()
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val targetFileName = "almamo_backup_${stamp}${GoogleDriveApiClient.BACKUP_FILE_EXTENSION}"

        try {
            assertAdminAuthorized().getOrThrow()

            val backupEmail = config.backupAccountEmail.trim()
            require(backupEmail.isNotBlank()) { "لم يتم ربط حساب Google Drive للنسخ الاحتياطي بعد" }

            val passphrase = overridePassphrase?.takeIf { it.isNotBlank() }
                ?: vault.getRecoveryPassphrase()
                ?: throw IllegalStateException("يرجى إعداد عبارة استرداد التشفير أولاً")

            _stage.value = BackupStage.PACKAGING
            val payload = buildSanitizedAccountingPayload()
            val zipResult = cryptoEngine.packagePayloadToZip(payload, zipFile)

            _stage.value = BackupStage.ENCRYPTING
            val header = cryptoEngine.encryptZipArchive(zipResult, passphrase, encFile)

            val accessToken = driveAuth.getValidAccessToken(backupEmail).getOrThrow()

            _stage.value = BackupStage.UPLOADING
            val folderId = driveApi.ensureBackupFolder(accessToken).getOrElse { err ->
                if (err is DriveHttpException && err.statusCode == 401) {
                    vault.clearCachedAccessToken()
                }
                throw err
            }
            if (folderId != config.backupFolderId) {
                vault.setBackupFolderId(folderId)
            }

            val uploaded = driveApi.uploadEncryptedBackup(
                accessToken = accessToken,
                folderId = folderId,
                fileName = targetFileName,
                encryptedFile = encFile,
                cipherSha256 = header.cipherSha256,
                formatVersion = header.formatVersion,
                totalRecords = header.totalRecords
            ).getOrElse { err ->
                if (err is DriveHttpException && err.statusCode == 401) {
                    vault.clearCachedAccessToken()
                }
                throw err
            }

            _stage.value = BackupStage.VERIFYING
            // Only prune old backups AFTER verified upload succeeds
            val (_, remainingCount) = driveApi.pruneOldBackups(
                accessToken = accessToken,
                folderId = folderId,
                keepCount = config.retentionCount
            ).getOrDefault(0 to (config.availableBackupsCount + 1))

            val now = System.currentTimeMillis()
            val logEntry = BackupOperationLogEntity(
                id = UUID.randomUUID().toString(),
                operationType = "BACKUP",
                triggerSource = triggerSource,
                status = "SUCCESS",
                fileName = uploaded.name,
                driveFileId = uploaded.id,
                sizeBytes = uploaded.sizeBytes,
                checksumSha256 = header.cipherSha256,
                backupAccountEmail = backupEmail,
                formatVersion = header.formatVersion,
                summary = "نسخة مشفرة ناجحة (${header.totalRecords} سجل • ${payload.invoices.size} فاتورة • ${payload.products.size} صنف)",
                createdAt = now
            )

            dao.insertBackupLog(logEntry)
            vault.recordSuccessfulBackup(
                timestampMillis = now,
                sizeBytes = uploaded.sizeBytes,
                fileName = uploaded.name,
                availableBackupsCount = remainingCount
            )
            preferences.recordBackupTime(now)

            // Non-secret Admin metadata & log sync to Firestore
            runCatching {
                syncRepository.saveAdminBackupConfigMetadata(
                    backupAccountEmail = backupEmail,
                    backupFolderId = folderId,
                    autoBackupEnabled = config.autoBackupEnabled,
                    scheduleHour = config.scheduleHour,
                    wifiOnly = config.wifiOnly,
                    retentionCount = config.retentionCount,
                    lastBackupAt = now,
                    lastBackupSizeBytes = uploaded.sizeBytes
                )
                syncRepository.pushAdminBackupOperationLog(logEntry)
            }

            Result.success(logEntry)
        } catch (e: Exception) {
            val failLog = BackupOperationLogEntity(
                id = UUID.randomUUID().toString(),
                operationType = "BACKUP",
                triggerSource = triggerSource,
                status = "FAILED",
                fileName = targetFileName,
                backupAccountEmail = config.backupAccountEmail,
                summary = "تعذّر إتمام النسخة الاحتياطية السحابية",
                errorMessage = e.localizedMessage ?: "خطأ غير معروف",
                createdAt = System.currentTimeMillis()
            )
            runCatching { dao.insertBackupLog(failLog) }
            runCatching { syncRepository.pushAdminBackupOperationLog(failLog) }
            Result.failure(e)
        } finally {
            _stage.value = BackupStage.IDLE
            zipFile.delete()
            encFile.delete()
            backupMutex.unlock()
        }
    }

    suspend fun fetchRemoteBackups(): Result<List<DriveBackupFile>> = withContext(Dispatchers.IO) {
        runCatching {
            assertAdminAuthorized().getOrThrow()
            val config = vault.currentConfig()
            val email = config.backupAccountEmail.trim()
            require(email.isNotBlank()) { "يرجى ربط حساب Google Drive للنسخ الاحتياطي أولاً" }
            val accessToken = driveAuth.getValidAccessToken(email).getOrThrow()
            val folderId = driveApi.ensureBackupFolder(accessToken).getOrThrow()
            vault.setBackupFolderId(folderId)
            val list = driveApi.listBackups(accessToken, folderId).getOrThrow()
            vault.updateAvailableBackupsCount(list.size)
            list
        }
    }

    suspend fun downloadAndVerifyForRestore(
        driveFile: DriveBackupFile,
        passphrase: String
    ): Result<RestorePreview> = withContext(Dispatchers.IO) {
        if (!backupMutex.tryLock()) {
            return@withContext Result.failure(IllegalStateException("توجد عملية نسخ أو استعادة جارية حالياً"))
        }
        try {
            assertAdminAuthorized().getOrThrow()
            val email = vault.currentConfig().backupAccountEmail.trim()
            require(email.isNotBlank()) { "حساب Google Drive غير مرتبط" }
            val accessToken = driveAuth.getValidAccessToken(email).getOrThrow()

            _stage.value = BackupStage.DOWNLOADING
            val restoreDir = File(context.cacheDir, "drive_restore_staging").apply { mkdirs() }
            restoreDir.listFiles()?.forEach { it.delete() }
            val stagedFile = File(restoreDir, driveFile.name)

            driveApi.downloadBackup(accessToken, driveFile.id, stagedFile).getOrThrow()

            _stage.value = BackupStage.VERIFYING
            val decrypted = cryptoEngine.decryptAndVerifyArchive(stagedFile, passphrase)
            if (driveFile.sha256FromMeta.isNotBlank() &&
                !driveFile.sha256FromMeta.equals(decrypted.header.cipherSha256, ignoreCase = true)
            ) {
                throw IllegalStateException("تحذير سلامة: بصمة الملف لا تطابق بيانات Google Drive")
            }

            Result.success(
                RestorePreview(
                    driveFile = driveFile,
                    stagedEncryptedFile = stagedFile,
                    header = decrypted.header,
                    manifest = decrypted.manifest,
                    payload = decrypted.payload
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            _stage.value = BackupStage.IDLE
            backupMutex.unlock()
        }
    }

    /**
     * Executes a pre-restore local safety snapshot, then atomically replaces accounting tables
     * inside a single Room database transaction so partial corruption is impossible.
     */
    suspend fun executeAtomicRestore(preview: RestorePreview): Result<Int> = withContext(Dispatchers.IO) {
        if (!backupMutex.tryLock()) {
            return@withContext Result.failure(IllegalStateException("توجد عملية جارية حالياً"))
        }
        try {
            val adminMember = assertAdminAuthorized().getOrThrow()
            _stage.value = BackupStage.RESTORING

            // 1. Pre-restore local safety snapshot (compressed GZIP) before touching live Room tables
            createLocalSafetySnapshot()

            val payload = preview.payload
            val now = System.currentTimeMillis()
            var restoredTotal = 0

            // 2. Atomic Room Transaction replacement guarded by dbWriteGateMutex
            AlMamoDatabase.dbWriteGateMutex.withLock {
                database.withTransaction {
                dao.clearCategories()
                dao.clearProducts()
                dao.clearStockMovements()
                dao.clearExchangeRates()
                dao.clearCustomers()
                dao.clearSuppliers()
                dao.clearInvoices()
                dao.clearInvoiceItems()
                dao.clearPayments()
                dao.clearDebts()
                dao.clearExpenses()
                dao.clearDailySummaries()
                dao.clearMonthlySummaries()
                dao.clearAuditLogs()
                dao.clearSyncQueue()

                payload.settings?.let {
                    dao.upsertSettings(it.copy(ownerUid = adminMember.id, updatedAt = now, syncStatus = "PENDING"))
                    restoredTotal++
                }
                if (payload.members.isNotEmpty()) {
                    val safeMembers = payload.members.map { it.copy(syncStatus = "SYNCED") }
                    dao.upsertMembers(safeMembers)
                    restoredTotal += safeMembers.size
                }
                // Always keep restoring Admin's active admin row intact on new devices
                dao.upsertMember(adminMember.copy(role = "admin", active = true, updatedAt = now))

                if (payload.categories.isNotEmpty()) {
                    dao.upsertCategories(payload.categories)
                    restoredTotal += payload.categories.size
                }
                if (payload.products.isNotEmpty()) {
                    dao.upsertProducts(payload.products)
                    restoredTotal += payload.products.size
                }
                if (payload.exchangeRates.isNotEmpty()) {
                    dao.upsertExchangeRates(payload.exchangeRates)
                    restoredTotal += payload.exchangeRates.size
                }
                if (payload.customers.isNotEmpty()) {
                    dao.upsertCustomers(payload.customers)
                    restoredTotal += payload.customers.size
                }
                if (payload.suppliers.isNotEmpty()) {
                    dao.upsertSuppliers(payload.suppliers)
                    restoredTotal += payload.suppliers.size
                }
                if (payload.invoices.isNotEmpty()) {
                    dao.upsertInvoices(payload.invoices)
                    restoredTotal += payload.invoices.size
                }
                if (payload.invoiceItems.isNotEmpty()) {
                    dao.insertInvoiceItems(payload.invoiceItems)
                    restoredTotal += payload.invoiceItems.size
                }
                if (payload.stockMovements.isNotEmpty()) {
                    dao.upsertStockMovements(payload.stockMovements)
                    restoredTotal += payload.stockMovements.size
                }
                if (payload.payments.isNotEmpty()) {
                    dao.upsertPayments(payload.payments)
                    restoredTotal += payload.payments.size
                }
                if (payload.debts.isNotEmpty()) {
                    dao.upsertDebts(payload.debts)
                    restoredTotal += payload.debts.size
                }
                if (payload.expenses.isNotEmpty()) {
                    dao.upsertExpenses(payload.expenses)
                    restoredTotal += payload.expenses.size
                }
                if (payload.dailySummaries.isNotEmpty()) {
                    dao.upsertDailySummaries(payload.dailySummaries)
                    restoredTotal += payload.dailySummaries.size
                }
                if (payload.monthlySummaries.isNotEmpty()) {
                    dao.upsertMonthlySummaries(payload.monthlySummaries)
                    restoredTotal += payload.monthlySummaries.size
                }
                if (payload.auditLogs.isNotEmpty()) {
                    dao.upsertAuditLogs(payload.auditLogs)
                    restoredTotal += payload.auditLogs.size
                }
                }
            }

            val restoreLog = BackupOperationLogEntity(
                id = UUID.randomUUID().toString(),
                operationType = "RESTORE",
                triggerSource = "MANUAL",
                status = "SUCCESS",
                fileName = preview.driveFile.name,
                driveFileId = preview.driveFile.id,
                sizeBytes = preview.driveFile.sizeBytes,
                checksumSha256 = preview.header.cipherSha256,
                backupAccountEmail = vault.currentConfig().backupAccountEmail,
                formatVersion = preview.header.formatVersion,
                summary = "استعادة ذرية ناجحة ($restoredTotal سجل • ${payload.invoices.size} فاتورة • ${payload.products.size} صنف)",
                createdAt = now
            )
            dao.insertBackupLog(restoreLog)
            runCatching { syncRepository.pushAdminBackupOperationLog(restoreLog) }

            preview.stagedEncryptedFile.delete()
            Result.success(restoredTotal)
        } catch (e: Exception) {
            val failLog = BackupOperationLogEntity(
                id = UUID.randomUUID().toString(),
                operationType = "RESTORE",
                triggerSource = "MANUAL",
                status = "FAILED",
                fileName = preview.driveFile.name,
                driveFileId = preview.driveFile.id,
                backupAccountEmail = vault.currentConfig().backupAccountEmail,
                summary = "فشلت الاستعادة وحُفظت البيانات الحالية دون تلف",
                errorMessage = e.localizedMessage ?: "خطأ أثناء الاستعادة",
                createdAt = System.currentTimeMillis()
            )
            runCatching { dao.insertBackupLog(failLog) }
            Result.failure(e)
        } finally {
            _stage.value = BackupStage.IDLE
            backupMutex.unlock()
        }
    }

    private suspend fun createLocalSafetySnapshot(): File {
        val dir = File(context.filesDir, "backups/safety").apply { mkdirs() }
        val file = File(dir, "pre_restore_safety_${System.currentTimeMillis()}.json.gz")
        val currentPayload = buildSanitizedAccountingPayload()
        GZIPOutputStream(FileOutputStream(file)).use { gzip ->
            gzip.write(json.encodeToString(currentPayload).toByteArray(Charsets.UTF_8))
        }
        // Keep only the 3 most recent local safety snapshots
        dir.listFiles()
            ?.sortedByDescending { it.lastModified() }
            ?.drop(3)
            ?.forEach { it.delete() }
        return file
    }
}
