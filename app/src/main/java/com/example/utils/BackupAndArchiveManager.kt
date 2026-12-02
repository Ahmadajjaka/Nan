package com.example.utils

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.example.data.local.*
import com.example.data.preferences.AppPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.GZIPOutputStream

enum class JsonImportMode {
    MERGE_UPSERT,
    FULL_REPLACE
}

data class JsonBackupPreview(
    val fileName: String,
    val version: Int,
    val exportedAt: Long,
    val storeName: String,
    val productCount: Int,
    val categoryCount: Int,
    val invoiceCount: Int,
    val customerCount: Int,
    val supplierCount: Int,
    val expenseCount: Int,
    val debtCount: Int,
    val paymentCount: Int,
    val capitalCount: Int,
    val cashMovementCount: Int,
    val totalRecords: Int,
    val rawJson: String
)

data class JsonImportResult(
    val restoredCount: Int,
    val mode: JsonImportMode,
    val safetyBackupFile: File
)

@Serializable
data class FullBackupPayload(
    val version: Int = 2,
    val exportedAt: Long = System.currentTimeMillis(),
    val settings: StoreSettingsEntity? = null,
    val users: List<StoreMemberEntity> = emptyList(),
    val categories: List<CategoryEntity> = emptyList(),
    val products: List<ProductEntity> = emptyList(),
    val stockMovements: List<StockMovementEntity> = emptyList(),
    val exchangeRates: List<ExchangeRateEntity> = emptyList(),
    val customers: List<CustomerEntity> = emptyList(),
    val suppliers: List<SupplierEntity> = emptyList(),
    val invoices: List<InvoiceEntity> = emptyList(),
    val invoiceItems: List<InvoiceItemEntity> = emptyList(),
    val payments: List<PaymentEntity> = emptyList(),
    val debts: List<DebtEntity> = emptyList(),
    val expenses: List<ExpenseEntity> = emptyList(),
    val dailySummaries: List<DailySummaryEntity> = emptyList(),
    val monthlySummaries: List<MonthlySummaryEntity> = emptyList(),
    val capitalEntries: List<CapitalEntryEntity> = emptyList(),
    val cashMovements: List<CashMovementEntity> = emptyList(),
    val auditLogs: List<AuditLogEntity> = emptyList()
)

@Serializable
data class ArchivedInvoicesBundle(
    val archivedAt: Long,
    val invoiceCount: Int,
    val invoices: List<InvoiceEntity>,
    val items: List<InvoiceItemEntity>
)

data class StorageStats(
    val localDbBytes: Long,
    val invoicesPdfBytes: Long,
    val archivesBytes: Long,
    val backupsBytes: Long,
    val invoiceCount: Int,
    val productCount: Int
)

class BackupAndArchiveManager(
    private val context: Context,
    private val dbProvider: () -> AlMamoDatabase,
    private val preferences: AppPreferences
) {
    constructor(
        context: Context,
        database: AlMamoDatabase,
        preferences: AppPreferences
    ) : this(context, { database }, preferences)

    private val database: AlMamoDatabase get() = dbProvider()
    private val dao: AlMamoDao get() = database.dao()
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false; encodeDefaults = true }

    suspend fun createLocalBackupFile(prefix: String = "almamo_backup"): File = withContext(Dispatchers.IO) {
        val dir = context.getExternalFilesDir("backups")?.apply { mkdirs() }
            ?: File(context.filesDir, "backups").apply { mkdirs() }
        val file = File(dir, "${prefix}_${System.currentTimeMillis()}.json")
        val payload = buildBackupPayload()
        file.writeText(json.encodeToString(payload), Charsets.UTF_8)
        preferences.recordBackupTime()
        file
    }

    suspend fun exportBackupToUri(uri: Uri): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val payload = buildBackupPayload()
            val encoded = json.encodeToString(payload)
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(encoded.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: return@withContext Result.failure(IllegalStateException("تعذّر فتح مسار الحفظ"))
            preferences.recordBackupTime()
            val count = countPayloadRecords(payload)
            runCatching {
                dao.insertBackupLog(
                    BackupOperationLogEntity(
                        id = UUID.randomUUID().toString(),
                        operationType = "JSON_BACKUP",
                        triggerSource = "MANUAL",
                        status = "SUCCESS",
                        fileName = uri.lastPathSegment ?: "almamo_backup.json",
                        sizeBytes = encoded.toByteArray(Charsets.UTF_8).size.toLong(),
                        formatVersion = payload.version,
                        summary = "تصدير قاعدة البيانات JSON ($count سجل)"
                    )
                )
            }
            Result.success(count)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun inspectJsonBackupFromUri(uri: Uri, fileName: String = ""): Result<JsonBackupPreview> =
        withContext(Dispatchers.IO) {
            try {
                val text = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    ?: return@withContext Result.failure(IllegalStateException("تعذّر قراءة ملف JSON"))
                inspectJsonBackupText(text, fileName.ifBlank { uri.lastPathSegment ?: "backup.json" })
            } catch (e: Exception) {
                Result.failure(IllegalStateException("ملف JSON غير صالح: ${e.localizedMessage ?: "خطأ قراءة"}"))
            }
        }

    fun inspectJsonBackupText(rawJson: String, fileName: String = "backup.json"): Result<JsonBackupPreview> {
        return try {
            val clean = rawJson.removePrefix("\uFEFF").trim()
            val payload = json.decodeFromString<FullBackupPayload>(clean)
            val total = countPayloadRecords(payload)
            Result.success(
                JsonBackupPreview(
                    fileName = fileName,
                    version = payload.version,
                    exportedAt = payload.exportedAt,
                    storeName = payload.settings?.storeName ?: "متجر خردوات المامو",
                    productCount = payload.products.size,
                    categoryCount = payload.categories.size,
                    invoiceCount = payload.invoices.size,
                    customerCount = payload.customers.size,
                    supplierCount = payload.suppliers.size,
                    expenseCount = payload.expenses.size,
                    debtCount = payload.debts.size,
                    paymentCount = payload.payments.size,
                    capitalCount = payload.capitalEntries.size,
                    cashMovementCount = payload.cashMovements.size,
                    totalRecords = total,
                    rawJson = clean
                )
            )
        } catch (e: Exception) {
            Result.failure(IllegalStateException("صيغة ملف JSON غير متوافقة: ${e.localizedMessage ?: "خطأ تحليل"}"))
        }
    }

    suspend fun restoreBackupFromUri(uri: Uri): Result<Int> =
        importJsonBackupFromUri(uri, JsonImportMode.MERGE_UPSERT).map { it.restoredCount }

    suspend fun importJsonBackupFromUri(
        uri: Uri,
        mode: JsonImportMode = JsonImportMode.MERGE_UPSERT
    ): Result<JsonImportResult> = withContext(Dispatchers.IO) {
        try {
            val text = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                ?: return@withContext Result.failure(IllegalStateException("تعذّر قراءة ملف النسخة الاحتياطية"))
            importJsonBackupText(text, mode)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun importJsonBackupText(
        rawJson: String,
        mode: JsonImportMode = JsonImportMode.MERGE_UPSERT
    ): Result<JsonImportResult> = withContext(Dispatchers.IO) {
        try {
            val clean = rawJson.removePrefix("\uFEFF").trim()
            val payload = json.decodeFromString<FullBackupPayload>(clean)
            // Always create an automatic safety snapshot before altering SQLite
            val safetyFile = createLocalBackupFile(prefix = "almamo_pre_json_import")
            var restoredCount = 0
            AlMamoDatabase.dbWriteGateMutex.withLock {
                database.withTransaction {
                    if (mode == JsonImportMode.FULL_REPLACE) {
                        dao.clearInvoiceItems()
                        dao.clearInvoices()
                        dao.clearStockMovements()
                        dao.clearPayments()
                        dao.clearDebts()
                        dao.clearExpenses()
                        dao.clearCapitalEntries()
                        dao.clearCashMovements()
                        dao.clearDailySummaries()
                        dao.clearMonthlySummaries()
                        dao.clearExchangeRates()
                        dao.clearCustomers()
                        dao.clearSuppliers()
                        dao.clearProducts()
                        dao.clearCategories()
                        if (payload.auditLogs.isNotEmpty()) {
                            dao.clearAuditLogs()
                        }
                    }

                    payload.settings?.let {
                        dao.upsertSettings(it)
                        restoredCount++
                    }
                    if (payload.users.isNotEmpty()) {
                        dao.upsertMembers(payload.users)
                        restoredCount += payload.users.size
                    }
                    if (payload.categories.isNotEmpty()) {
                        payload.categories.chunked(500).forEach { dao.upsertCategories(it) }
                        restoredCount += payload.categories.size
                    }
                    if (payload.products.isNotEmpty()) {
                        payload.products.chunked(500).forEach { dao.upsertProducts(it) }
                        restoredCount += payload.products.size
                    }
                    if (payload.stockMovements.isNotEmpty()) {
                        payload.stockMovements.chunked(500).forEach { dao.upsertStockMovements(it) }
                        restoredCount += payload.stockMovements.size
                    }
                    if (payload.exchangeRates.isNotEmpty()) {
                        payload.exchangeRates.chunked(500).forEach { dao.upsertExchangeRates(it) }
                        restoredCount += payload.exchangeRates.size
                    }
                    if (payload.customers.isNotEmpty()) {
                        payload.customers.chunked(500).forEach { dao.upsertCustomers(it) }
                        restoredCount += payload.customers.size
                    }
                    if (payload.suppliers.isNotEmpty()) {
                        payload.suppliers.chunked(500).forEach { dao.upsertSuppliers(it) }
                        restoredCount += payload.suppliers.size
                    }
                    if (payload.invoices.isNotEmpty()) {
                        payload.invoices.chunked(500).forEach { dao.upsertInvoices(it) }
                        restoredCount += payload.invoices.size
                    }
                    if (payload.invoiceItems.isNotEmpty()) {
                        payload.invoiceItems.chunked(500).forEach { dao.insertInvoiceItems(it) }
                        restoredCount += payload.invoiceItems.size
                    }
                    if (payload.payments.isNotEmpty()) {
                        payload.payments.chunked(500).forEach { dao.upsertPayments(it) }
                        restoredCount += payload.payments.size
                    }
                    if (payload.debts.isNotEmpty()) {
                        payload.debts.chunked(500).forEach { dao.upsertDebts(it) }
                        restoredCount += payload.debts.size
                    }
                    if (payload.expenses.isNotEmpty()) {
                        payload.expenses.chunked(500).forEach { dao.upsertExpenses(it) }
                        restoredCount += payload.expenses.size
                    }
                    if (payload.dailySummaries.isNotEmpty()) {
                        payload.dailySummaries.chunked(500).forEach { dao.upsertDailySummaries(it) }
                        restoredCount += payload.dailySummaries.size
                    }
                    if (payload.monthlySummaries.isNotEmpty()) {
                        payload.monthlySummaries.chunked(500).forEach { dao.upsertMonthlySummaries(it) }
                        restoredCount += payload.monthlySummaries.size
                    }
                    if (payload.capitalEntries.isNotEmpty()) {
                        payload.capitalEntries.chunked(500).forEach { dao.upsertCapitalEntries(it) }
                        restoredCount += payload.capitalEntries.size
                    }
                    if (payload.cashMovements.isNotEmpty()) {
                        payload.cashMovements.chunked(500).forEach { dao.upsertCashMovements(it) }
                        restoredCount += payload.cashMovements.size
                    }
                    if (payload.auditLogs.isNotEmpty()) {
                        payload.auditLogs.chunked(500).forEach { dao.upsertAuditLogs(it) }
                        restoredCount += payload.auditLogs.size
                    }

                    val now = System.currentTimeMillis()
                    val modeLabel = if (mode == JsonImportMode.FULL_REPLACE) "استبدال كامل" else "دمج وتحديث"
                    dao.insertBackupLog(
                        BackupOperationLogEntity(
                            id = UUID.randomUUID().toString(),
                            operationType = "JSON_RESTORE",
                            triggerSource = "MANUAL",
                            status = "SUCCESS",
                            fileName = safetyFile.name,
                            formatVersion = payload.version,
                            summary = "استيراد JSON ($modeLabel) لـ $restoredCount سجل بعد نسخة الأمان"
                        )
                    )
                    dao.insertAuditLog(
                        AuditLogEntity(
                            id = UUID.randomUUID().toString(),
                            actorUid = "local_admin",
                            actorName = "مدير المتجر",
                            deviceModel = android.os.Build.MODEL.orEmpty(),
                            actionType = if (mode == JsonImportMode.FULL_REPLACE) "JSON_IMPORT_REPLACE" else "JSON_IMPORT_MERGE",
                            entityType = "database",
                            entityId = "json_import_$now",
                            summary = "استيراد قاعدة البيانات JSON ($modeLabel): $restoredCount سجل",
                            createdAt = now,
                            updatedAt = now,
                            createdBy = "local_admin"
                        )
                    )
                }
            }
            AlMamoDatabase.notifySessionReloaded()
            Result.success(
                JsonImportResult(
                    restoredCount = restoredCount,
                    mode = mode,
                    safetyBackupFile = safetyFile
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun countPayloadRecords(payload: FullBackupPayload): Int {
        return (if (payload.settings != null) 1 else 0) +
            payload.users.size +
            payload.categories.size +
            payload.products.size +
            payload.stockMovements.size +
            payload.exchangeRates.size +
            payload.customers.size +
            payload.suppliers.size +
            payload.invoices.size +
            payload.invoiceItems.size +
            payload.payments.size +
            payload.debts.size +
            payload.expenses.size +
            payload.dailySummaries.size +
            payload.monthlySummaries.size +
            payload.capitalEntries.size +
            payload.cashMovements.size +
            payload.auditLogs.size
    }

    suspend fun compressAndArchiveOldInvoices(olderThanDays: Int): Pair<Long, Long> = withContext(Dispatchers.IO) {
        val beforeSize = computeStorageStats().localDbBytes
        val cutoff = System.currentTimeMillis() - olderThanDays.toLong() * 24L * 3600L * 1000L
        val oldInvoices = dao.getInvoicesOlderThan(cutoff)
        if (oldInvoices.isNotEmpty()) {
            val ids = oldInvoices.map { it.id }
            val oldItems = ids.flatMap { dao.getInvoiceItemsByInvoiceId(it) }
            val archiveDir = File(context.filesDir, "archives").apply { mkdirs() }
            val archiveFile = File(archiveDir, "archive_${System.currentTimeMillis()}.json.gz")
            val bundle = ArchivedInvoicesBundle(
                archivedAt = System.currentTimeMillis(),
                invoiceCount = oldInvoices.size,
                invoices = oldInvoices,
                items = oldItems
            )
            GZIPOutputStream(FileOutputStream(archiveFile)).use { gzip ->
                gzip.write(json.encodeToString(bundle).toByteArray(Charsets.UTF_8))
            }
            database.withTransaction {
                dao.deleteInvoiceItemsByInvoiceIds(ids)
                dao.deleteInvoicesByIds(ids)
            }
        }
        dao.pruneSyncedQueue(System.currentTimeMillis() - 7L * 24L * 3600L * 1000L)
        val afterSize = computeStorageStats().localDbBytes
        beforeSize to afterSize
    }

    suspend fun importProductsFromCsvUri(uri: Uri, actorUid: String): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val lines = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readLines() }
                ?: return@withContext Result.failure(IllegalStateException("تعذّر قراءة ملف CSV"))
            val categories = dao.getAllCategoriesList()
            val defaultCategoryId = categories.firstOrNull()?.id ?: "cat_small_hardware"
            var imported = 0
            val now = System.currentTimeMillis()
            val toInsert = mutableListOf<ProductEntity>()
            for ((index, rawLine) in lines.withIndex()) {
                val line = rawLine.trim()
                if (line.isEmpty() || (index == 0 && (line.contains("name", true) || line.contains("الاسم")))) continue
                val cols = line.split(",", ";")
                if (cols.isEmpty()) continue
                val name = cols.getOrNull(0)?.trim().orEmpty()
                if (name.isBlank()) continue
                val catName = cols.getOrNull(1)?.trim().orEmpty()
                val categoryId = categories.firstOrNull { it.name == catName }?.id ?: defaultCategoryId
                val unit = cols.getOrNull(2)?.trim()?.ifBlank { "قطعة" } ?: "قطعة"
                val purchasePrice = cols.getOrNull(3)?.trim()?.toDoubleOrNull() ?: 0.0
                val retailPrice = cols.getOrNull(4)?.trim()?.toDoubleOrNull() ?: purchasePrice
                val quantity = cols.getOrNull(5)?.trim()?.toDoubleOrNull() ?: 0.0
                val barcode = cols.getOrNull(6)?.trim().orEmpty()
                toInsert += ProductEntity(
                    id = UUID.randomUUID().toString(),
                    name = name,
                    categoryId = categoryId,
                    unit = unit,
                    purchasePrice = purchasePrice,
                    purchaseCurrency = "USD",
                    weightedAvgCostUsd = purchasePrice,
                    retailPrice = retailPrice,
                    wholesalePrice = retailPrice,
                    saleCurrency = "USD",
                    quantity = quantity,
                    barcode = barcode,
                    createdAt = now,
                    updatedAt = now,
                    createdBy = actorUid,
                    syncStatus = "PENDING"
                )
                imported++
            }
            if (toInsert.isNotEmpty()) {
                database.withTransaction {
                    dao.upsertProducts(toInsert)
                    for (p in toInsert) {
                        dao.enqueueSync(
                            SyncQueueEntity(
                                id = "products_${p.id}",
                                entityType = "products",
                                entityId = p.id,
                                action = "UPSERT",
                                operationId = UUID.randomUUID().toString(),
                                createdAt = now,
                                updatedAt = now,
                                createdBy = actorUid
                            )
                        )
                    }
                }
            }
            Result.success(imported)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun exportReportCsv(fileName: String, header: String, rows: List<String>): File = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, "exports").apply { mkdirs() }
        val file = File(dir, fileName)
        val content = buildString {
            append("\uFEFF") // UTF-8 BOM for Excel Arabic support
            appendLine(header)
            rows.forEach { appendLine(it) }
        }
        file.writeText(content, Charsets.UTF_8)
        file
    }

    suspend fun computeStorageStats(): StorageStats = withContext(Dispatchers.IO) {
        val dbFile = context.getDatabasePath("almamo_hardware.db")
        val dbBytes = if (dbFile.exists()) dbFile.length() else 0L
        val pdfBytes = folderSize(File(context.filesDir, "invoices"))
        val archiveBytes = folderSize(File(context.filesDir, "archives"))
        val backupDir = context.getExternalFilesDir("backups") ?: File(context.filesDir, "backups")
        val backupBytes = folderSize(backupDir)
        StorageStats(
            localDbBytes = dbBytes,
            invoicesPdfBytes = pdfBytes,
            archivesBytes = archiveBytes,
            backupsBytes = backupBytes,
            invoiceCount = dao.getAllInvoicesList().size,
            productCount = dao.getAllProductsList().size
        )
    }

    private fun folderSize(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    private suspend fun buildBackupPayload(): FullBackupPayload {
        return FullBackupPayload(
            version = 2,
            exportedAt = System.currentTimeMillis(),
            settings = dao.getSettings(),
            users = dao.getAllMembersList(),
            categories = dao.getAllCategoriesList(),
            products = dao.getAllProductsList(),
            stockMovements = dao.getAllStockMovementsList(),
            exchangeRates = dao.getAllExchangeRatesList(),
            customers = dao.getAllCustomersList(),
            suppliers = dao.getAllSuppliersList(),
            invoices = dao.getAllInvoicesList(),
            invoiceItems = dao.getAllInvoiceItemsList(),
            payments = dao.getAllPaymentsList(),
            debts = dao.getAllDebtsList(),
            expenses = dao.getAllExpensesList(),
            dailySummaries = dao.getAllDailySummariesList(),
            monthlySummaries = dao.getAllMonthlySummariesList(),
            capitalEntries = dao.getAllCapitalEntriesList(),
            cashMovements = dao.getAllCashMovementsList(),
            auditLogs = dao.getAllAuditLogsList()
        )
    }
}
