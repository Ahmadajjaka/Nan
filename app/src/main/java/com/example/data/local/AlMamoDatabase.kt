package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class SqliteIntegrityReport(
    val ok: Boolean,
    val details: String,
    val userVersion: Int,
    val journalMode: String,
    val foreignKeysEnabled: Boolean,
    val checkedAt: Long = System.currentTimeMillis()
)

@Database(
    entities = [
        StoreSettingsEntity::class,
        StoreMemberEntity::class,
        CategoryEntity::class,
        ProductEntity::class,
        StockMovementEntity::class,
        ExchangeRateEntity::class,
        CustomerEntity::class,
        SupplierEntity::class,
        InvoiceEntity::class,
        InvoiceItemEntity::class,
        PaymentEntity::class,
        DebtEntity::class,
        ExpenseEntity::class,
        DailySummaryEntity::class,
        MonthlySummaryEntity::class,
        AuditLogEntity::class,
        SyncQueueEntity::class,
        BackupOperationLogEntity::class,
        CapitalEntryEntity::class,
        CashMovementEntity::class,
        AppNotificationEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class AlMamoDatabase : RoomDatabase() {
    abstract fun dao(): AlMamoDao

    companion object {
        const val DB_NAME = "almamo_hardware.db"
        const val SCHEMA_VERSION = 3
        const val DEFAULT_LOCAL_ADMIN_ID = "local_admin"

        @Volatile
        private var INSTANCE: AlMamoDatabase? = null

        val dbWriteGateMutex = Mutex()
        val dbSessionVersion = MutableStateFlow(0)

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE expenses ADD COLUMN entryType TEXT NOT NULL DEFAULT 'EXPENSE'")
                db.execSQL("ALTER TABLE daily_summary ADD COLUMN withdrawalsUsd REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE monthly_summary ADD COLUMN withdrawalsUsd REAL NOT NULL DEFAULT 0.0")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `backup_logs` (
                        `id` TEXT NOT NULL,
                        `operationType` TEXT NOT NULL,
                        `triggerSource` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `fileName` TEXT NOT NULL,
                        `driveFileId` TEXT NOT NULL,
                        `sizeBytes` INTEGER NOT NULL,
                        `checksumSha256` TEXT NOT NULL,
                        `backupAccountEmail` TEXT NOT NULL,
                        `formatVersion` INTEGER NOT NULL,
                        `summary` TEXT NOT NULL,
                        `errorMessage` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_backup_logs_createdAt` ON `backup_logs` (`createdAt`)")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE users ADD COLUMN localPinHash TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE users ADD COLUMN isDefaultLocal INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `capital_entries` (
                        `id` TEXT NOT NULL,
                        `entryType` TEXT NOT NULL,
                        `amount` REAL NOT NULL,
                        `currency` TEXT NOT NULL,
                        `exchangeRateSnapshot` REAL NOT NULL,
                        `amountUsd` REAL NOT NULL,
                        `entryDate` TEXT NOT NULL,
                        `note` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `createdBy` TEXT NOT NULL,
                        `deleted` INTEGER NOT NULL,
                        `syncStatus` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_capital_entries_entryDate` ON `capital_entries` (`entryDate`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `cash_movements` (
                        `id` TEXT NOT NULL,
                        `movementType` TEXT NOT NULL,
                        `direction` TEXT NOT NULL,
                        `amountUsd` REAL NOT NULL,
                        `currency` TEXT NOT NULL,
                        `exchangeRateSnapshot` REAL NOT NULL,
                        `referenceType` TEXT NOT NULL,
                        `referenceId` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `note` TEXT NOT NULL,
                        `dateKey` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `createdBy` TEXT NOT NULL,
                        `deleted` INTEGER NOT NULL,
                        `syncStatus` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_cash_movements_dateKey` ON `cash_movements` (`dateKey`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_cash_movements_referenceId` ON `cash_movements` (`referenceId`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `notifications` (
                        `id` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `message` TEXT NOT NULL,
                        `severity` TEXT NOT NULL,
                        `isRead` INTEGER NOT NULL,
                        `referenceId` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_notifications_createdAt` ON `notifications` (`createdAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_notifications_isRead` ON `notifications` (`isRead`)")
            }
        }

        fun getInstance(context: Context): AlMamoDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: buildDatabase(context.applicationContext).also { INSTANCE = it }
            }
        }

        fun closeAndResetInstance() {
            synchronized(this) {
                runCatching { INSTANCE?.close() }
                INSTANCE = null
            }
        }

        fun notifySessionReloaded() {
            dbSessionVersion.value = dbSessionVersion.value + 1
        }

        private fun buildDatabase(appContext: Context): AlMamoDatabase {
            return Room.databaseBuilder(
                appContext,
                AlMamoDatabase::class.java,
                DB_NAME
            )
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .addCallback(object : Callback() {
                    override fun onOpen(db: SupportSQLiteDatabase) {
                        super.onOpen(db)
                        runCatching { db.execSQL("PRAGMA foreign_keys = ON;") }
                    }

                    override fun onCreate(db: SupportSQLiteDatabase) {
                        super.onCreate(db)
                        runCatching { db.execSQL("PRAGMA foreign_keys = ON;") }
                        CoroutineScope(Dispatchers.IO).launch {
                            seedInitialStructure(getInstance(appContext).dao())
                        }
                    }
                })
                .build()
        }

        suspend fun seedInitialStructure(dao: AlMamoDao) {
            val now = System.currentTimeMillis()
            if (dao.getSettings() == null) {
                dao.upsertSettings(
                    StoreSettingsEntity(
                        id = "almamo_main",
                        storeName = "متجر خردوات المامو",
                        ownerName = "أحمد نوار المامو",
                        receiptFooter = "أهلاً وسهلاً بكم في متجر خردوات المامو",
                        createdAt = now,
                        updatedAt = now,
                        syncStatus = "LOCAL"
                    )
                )
            }
            if (dao.getAllCategoriesList().isEmpty()) {
                val defaultCategories = listOf(
                    CategoryEntity("cat_plumbing", "أدوات صحية", "plumbing", 1, now, now, syncStatus = "LOCAL"),
                    CategoryEntity("cat_building", "مواد بناء", "construction", 2, now, now, syncStatus = "LOCAL"),
                    CategoryEntity("cat_electrical", "أدوات كهربائية", "electrical", 3, now, now, syncStatus = "LOCAL"),
                    CategoryEntity("cat_small_hardware", "خردوات صغيرة", "hardware", 4, now, now, syncStatus = "LOCAL")
                )
                dao.upsertCategories(defaultCategories)
            }
            if (dao.countUsers() == 0) {
                dao.upsertMember(
                    StoreMemberEntity(
                        id = DEFAULT_LOCAL_ADMIN_ID,
                        storeOwnerUid = DEFAULT_LOCAL_ADMIN_ID,
                        email = "",
                        displayName = "أحمد نوار المامو",
                        role = "admin",
                        active = true,
                        devicePrefix = "A",
                        canCreateSale = true,
                        canViewCostPrice = true,
                        canViewProfit = true,
                        canEditPrices = true,
                        canDeleteInvoice = true,
                        canViewReports = true,
                        isDefaultLocal = true,
                        createdAt = now,
                        updatedAt = now,
                        createdBy = DEFAULT_LOCAL_ADMIN_ID,
                        syncStatus = "LOCAL"
                    )
                )
            }
        }

        fun walCheckpointTruncate(database: AlMamoDatabase): Boolean {
            return runCatching {
                val db = database.openHelper.writableDatabase
                db.query("PRAGMA wal_checkpoint(TRUNCATE)").use { c ->
                    c.moveToFirst()
                }
                true
            }.getOrDefault(false)
        }

        fun runIntegrityCheck(database: AlMamoDatabase): SqliteIntegrityReport {
            return runCatching {
                val db = database.openHelper.writableDatabase
                val integrityResult = db.query("PRAGMA integrity_check").use { cursor ->
                    val lines = mutableListOf<String>()
                    while (cursor.moveToNext()) {
                        lines += cursor.getString(0).orEmpty()
                    }
                    lines.joinToString("; ")
                }
                val userVersion = db.query("PRAGMA user_version").use { cursor ->
                    if (cursor.moveToFirst()) cursor.getInt(0) else 0
                }
                val journalMode = db.query("PRAGMA journal_mode").use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0).orEmpty() else "unknown"
                }
                val fkEnabled = db.query("PRAGMA foreign_keys").use { cursor ->
                    if (cursor.moveToFirst()) cursor.getInt(0) == 1 else false
                }
                SqliteIntegrityReport(
                    ok = integrityResult.equals("ok", ignoreCase = true),
                    details = integrityResult.ifBlank { "unknown" },
                    userVersion = userVersion,
                    journalMode = journalMode,
                    foreignKeysEnabled = fkEnabled
                )
            }.getOrElse { err ->
                SqliteIntegrityReport(
                    ok = false,
                    details = err.localizedMessage ?: "فشل فحص سلامة قاعدة البيانات",
                    userVersion = 0,
                    journalMode = "unknown",
                    foreignKeysEnabled = false
                )
            }
        }

        suspend fun getTotalRecordCount(dao: AlMamoDao): Int {
            return dao.countUsers() +
                dao.countCategories() +
                dao.countProducts() +
                dao.countCustomers() +
                dao.countSuppliers() +
                dao.countInvoices() +
                dao.countInvoiceItems() +
                dao.countStockMovements() +
                dao.countPayments() +
                dao.countDebts() +
                dao.countExpenses() +
                dao.countCapitalEntries() +
                dao.countCashMovements() +
                dao.countAuditLogs() +
                dao.countNotifications()
        }

        fun getDatabaseTotalSizeBytes(context: Context): Long {
            val main = context.getDatabasePath(DB_NAME)
            val wal = java.io.File(main.absolutePath + "-wal")
            val shm = java.io.File(main.absolutePath + "-shm")
            return (if (main.exists()) main.length() else 0L) +
                (if (wal.exists()) wal.length() else 0L) +
                (if (shm.exists()) shm.length() else 0L)
        }
    }
}

