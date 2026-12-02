package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import com.example.backup.BackupScheduler
import com.example.backup.LocalSafBackupFile
import com.example.backup.LocalSafBackupManager
import com.example.backup.SafFolderStorage
import com.example.data.local.*
import com.example.data.preferences.AppPreferences
import com.example.data.remote.FirestoreConnectionStatus
import com.example.data.remote.FirestoreSyncRepository
import com.example.data.repository.CartLineDraft
import com.example.data.repository.StoreRepository
import com.example.domain.model.CurrencyCode
import com.example.domain.model.CurrencyUtils
import com.example.domain.model.ExpenseEntryType
import com.example.domain.model.InvoiceType
import com.example.domain.model.PartyType
import com.example.domain.model.PaymentMethod
import com.example.worker.ExitLocalBackupWorker
import com.example.worker.LocalBackupWorker
import com.example.worker.SyncWorker
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID

private class FakeSafFolderStorage(private val rootDir: File) : SafFolderStorage {
    var permissionRevoked: Boolean = false
    var failNextWrite: Boolean = false
    var writeDelayMs: Long = 0L

    private fun folderFor(treeUri: Uri): File {
        val safeKey = treeUri.toString().replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return File(rootDir, safeKey).apply { mkdirs() }
    }

    override fun persistTreePermission(treeUri: Uri): Result<String> = runCatching {
        check(!permissionRevoked) { "تم رفض إذن المجلد" }
        folderFor(treeUri)
        treeUri.lastPathSegment?.ifBlank { "Backups" } ?: "Backups"
    }

    override fun hasValidTreePermission(treeUri: Uri): Boolean = !permissionRevoked

    override fun testReadWrite(treeUri: Uri): Result<String> = runCatching {
        if (permissionRevoked) throw SecurityException("انتهت صلاحية المجلد")
        val dir = folderFor(treeUri)
        val probe = File(dir, ".probe_rw_${System.currentTimeMillis()}.tmp")
        probe.writeText("MAMO_SAF_PROBE_OK")
        val content = probe.readText()
        probe.delete()
        require(content == "MAMO_SAF_PROBE_OK")
        "تم التحقق بنجاح من مجلد ${dir.name}"
    }

    override fun listBackupFiles(treeUri: Uri): Result<List<LocalSafBackupFile>> = runCatching {
        val dir = folderFor(treeUri)
        dir.listFiles()
            ?.filter { it.isFile && it.name.startsWith("MAMO_BACKUP_") && it.name.endsWith(".db", ignoreCase = true) }
            ?.sortedWith(compareByDescending<File> { it.lastModified() }.thenByDescending { it.name })
            ?.map { f ->
                LocalSafBackupFile(
                    uri = Uri.fromFile(f),
                    fileName = f.name,
                    sizeBytes = f.length(),
                    lastModifiedMillis = f.lastModified()
                )
            } ?: emptyList()
    }

    override fun writeBackupFile(treeUri: Uri, fileName: String, sourceFile: File): Result<LocalSafBackupFile> = runCatching {
        if (permissionRevoked) throw SecurityException("تم إلغاء صلاحية المجلد")
        if (failNextWrite) {
            failNextWrite = false
            throw IllegalStateException("خطأ محاكاة في الكتابة إلى ذاكرة الهاتف")
        }
        if (writeDelayMs > 0L) {
            Thread.sleep(writeDelayMs)
        }
        val dir = folderFor(treeUri)
        val target = File(dir, fileName)
        sourceFile.copyTo(target, overwrite = true)
        LocalSafBackupFile(
            uri = Uri.fromFile(target),
            fileName = target.name,
            sizeBytes = target.length(),
            lastModifiedMillis = target.lastModified()
        )
    }

    override fun deleteFile(fileUri: Uri): Result<Unit> = runCatching {
        val path = fileUri.path ?: throw IllegalArgumentException("مسار غير صالح")
        val file = File(path)
        if (file.exists() && !file.delete()) {
            throw IllegalStateException("فشل حذف الملف")
        }
    }

    override fun copyUriToFile(sourceUri: Uri, destFile: File): Result<Triple<String, Long, Long>> = runCatching {
        val path = sourceUri.path ?: throw IllegalArgumentException("مسار ملف الاستعادة غير صالح")
        val src = File(path)
        require(src.exists()) { "الملف المختار غير موجود" }
        src.copyTo(destFile, overwrite = true)
        Triple(src.name, destFile.length(), src.lastModified())
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = AlMamoApp::class)
class SqliteFirstOfflineArchitectureTest {

    private lateinit var context: Context
    private lateinit var preferences: AppPreferences
    private lateinit var fakeSafRoot: File
    private lateinit var fakeSaf: FakeSafFolderStorage

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }
        runBlocking {
            (context as? AlMamoApp)?.isWarmupComplete?.first { it }
        }
        runCatching {
            WorkManagerTestInitHelper.initializeTestWorkManager(
                context,
                Configuration.Builder().build()
            )
        }
        AlMamoDatabase.closeAndResetInstance()
        clearDatabaseFiles(AlMamoDatabase.DB_NAME)
        preferences = AppPreferences(context)
        fakeSafRoot = File(context.cacheDir, "saf_test_root_${UUID.randomUUID()}").apply { mkdirs() }
        fakeSaf = FakeSafFolderStorage(fakeSafRoot)
    }

    @After
    fun tearDown() {
        AlMamoDatabase.closeAndResetInstance()
        clearDatabaseFiles(AlMamoDatabase.DB_NAME)
        fakeSafRoot.deleteRecursively()
    }

    private fun clearDatabaseFiles(name: String) {
        val dbFile = context.getDatabasePath(name)
        dbFile.delete()
        File(dbFile.absolutePath + "-wal").delete()
        File(dbFile.absolutePath + "-shm").delete()
        File(dbFile.absolutePath + "-journal").delete()
    }

    @Test
    fun `1 startup opens SQLite directly offline with Firebase OFF by default`() = runBlocking {
        assertFalse("Firebase must default to OFF", preferences.firebaseEnabled.first())
        assertEquals(AlMamoDatabase.DEFAULT_LOCAL_ADMIN_ID, preferences.activeLocalUserId.first())

        val db = AlMamoDatabase.getInstance(context)
        val repo = StoreRepository({ db }, preferences)
        val activeMember = repo.ensureDefaultLocalAdmin()

        assertEquals(AlMamoDatabase.DEFAULT_LOCAL_ADMIN_ID, activeMember.id)
        assertEquals("admin", activeMember.role)
        assertTrue(activeMember.active)
        assertTrue(activeMember.isDefaultLocal)
        assertNotNull("Settings must be seeded locally", db.dao().getSettings())
        assertEquals(4, db.dao().getAllCategoriesList().size)
    }

    @Test
    fun `2 full offline CRUD works without internet across products invoices debts capital cash movements employees and search`() = runBlocking {
        val db = AlMamoDatabase.getInstance(context)
        val dao = db.dao()
        val repo = StoreRepository({ db }, preferences)
        val admin = repo.ensureDefaultLocalAdmin()
        val now = System.currentTimeMillis()

        // Exchange rate & category
        dao.upsertExchangeRates(
            listOf(
                ExchangeRateEntity(
                    id = "rate_today",
                    rateSypPerUsd = 15000.0,
                    rateDate = CurrencyUtils.todayDateKey(now),
                    createdAt = now,
                    updatedAt = now
                )
            )
        )
        repo.saveCategory("معدات نجارة", "build", admin.id, admin.displayName)
        val catId = dao.getAllCategoriesList().first { it.name == "معدات نجارة" }.id

        // Add & update product
        val product = ProductEntity(
            id = "prod_saw",
            name = "منشار حديد 12 انش",
            sku = "SAW-12",
            categoryId = catId,
            purchasePrice = 10.0,
            purchaseCurrency = "USD",
            weightedAvgCostUsd = 10.0,
            retailPrice = 16.0,
            saleCurrency = "USD",
            quantity = 6.0,
            minStockAlert = 5.0,
            createdAt = now,
            updatedAt = now
        )
        repo.saveProduct(product, isNew = true, actorUid = admin.id, actorName = admin.displayName)
        repo.saveProduct(product.copy(retailPrice = 18.0), isNew = false, actorUid = admin.id, actorName = admin.displayName)
        assertEquals(18.0, dao.getProductById("prod_saw")!!.retailPrice, 0.001)

        // Customer & partial credit sale (triggers low stock alert since 6 - 2 = 4 <= 5)
        val customer = CustomerEntity(id = "cust_ali", name = "علي الحسن", phone = "099112233", createdAt = now, updatedAt = now)
        repo.saveCustomer(customer, admin.id, admin.displayName, isNew = true)
        val savedProd = dao.getProductById("prod_saw")!!
        val sale = repo.createInvoice(
            invoiceType = InvoiceType.SALE,
            lines = listOf(CartLineDraft(product = savedProd, quantity = 2.0)),
            partyId = customer.id,
            partyName = customer.name,
            paymentMethod = PaymentMethod.PARTIAL,
            invoiceCurrency = CurrencyCode.USD,
            exchangeRateSnapshot = 15000.0,
            invoiceDiscountInCurrency = 0.0,
            paidAmountInCurrency = 20.0,
            dueDate = "2026-12-05",
            notes = "دفعة أولى",
            devicePrefix = "A",
            actorUid = admin.id,
            actorName = admin.displayName
        )
        assertEquals(36.0, sale.totalUsd, 0.001)
        assertEquals(16.0, sale.remainingUsd, 0.001)
        assertEquals(4.0, dao.getProductById("prod_saw")!!.quantity, 0.001)
        assertEquals(16.0, dao.getCustomerById(customer.id)!!.balanceUsd, 0.001)
        assertTrue("Low-stock notification should be recorded locally", dao.getAllNotificationsList().any { it.category == "LOW_STOCK" })

        // Debt payment
        repo.recordDebtPayment(
            partyType = PartyType.CUSTOMER,
            partyId = customer.id,
            partyName = customer.name,
            amountInCurrency = 6.0,
            currency = CurrencyCode.USD,
            exchangeRate = 15000.0,
            note = "دفعة ثانية",
            actorUid = admin.id,
            actorName = admin.displayName
        )
        assertEquals(10.0, dao.getCustomerById(customer.id)!!.balanceUsd, 0.001)

        // Capital entry + expense + owner withdrawal + daily cash close
        repo.addCapitalEntry(
            entryType = "INITIAL_CAPITAL",
            amount = 500.0,
            currency = CurrencyCode.USD,
            exchangeRate = 15000.0,
            note = "رأس مال بداية المحل",
            actorUid = admin.id,
            actorName = admin.displayName
        )
        repo.addExpense(
            category = "كهرباء",
            title = "فاتورة مولدة",
            amount = 4.0,
            currency = CurrencyCode.USD,
            exchangeRate = 15000.0,
            receiptUri = "",
            note = "",
            actorUid = admin.id,
            actorName = admin.displayName,
            entryType = ExpenseEntryType.EXPENSE
        )
        repo.addExpense(
            category = "سحب شخصي",
            title = "سحب للمنزل",
            amount = 5.0,
            currency = CurrencyCode.USD,
            exchangeRate = 15000.0,
            receiptUri = "",
            note = "",
            actorUid = admin.id,
            actorName = admin.displayName,
            entryType = ExpenseEntryType.OWNER_WITHDRAWAL
        )
        repo.closeDailyCashDrawer(
            dateKey = CurrencyUtils.todayDateKey(now),
            openingCashUsd = 100.0,
            actualCashCountedUsd = 617.0,
            actorUid = admin.id,
            actorName = admin.displayName
        )
        val movements = dao.getAllCashMovementsList()
        assertTrue(movements.any { it.movementType == "SALE_IN" })
        assertTrue(movements.any { it.movementType == "DEBT_COLLECTION" })
        assertTrue(movements.any { it.movementType == "CAPITAL_IN" })
        assertTrue(movements.any { it.movementType == "EXPENSE_OUT" })
        assertTrue(movements.any { it.movementType == "OWNER_WITHDRAWAL" })
        assertTrue(movements.any { it.movementType == "CLOSING_ADJUSTMENT" })
        assertTrue(dao.getDailySummary(CurrencyUtils.todayDateKey(now))!!.isClosed)

        // Local employee + PIN verification + soft delete
        val worker = repo.saveLocalEmployee(
            existingId = null,
            displayName = "خالد البائع",
            role = "worker",
            devicePrefix = "W1",
            rawPin = "2468",
            active = true,
            canCreateSale = true,
            canViewCostPrice = false,
            canViewProfit = false,
            canEditPrices = false,
            canDeleteInvoice = false,
            canViewReports = false,
            actorUid = admin.id,
            actorName = admin.displayName
        )
        assertTrue(repo.verifyEmployeePin(worker, "2468"))
        assertFalse(repo.verifyEmployeePin(worker, "0000"))

        // Global SQLite search
        val search = repo.searchDatabase("منشار")
        assertEquals(1, search.products.size)
        assertEquals("منشار حديد 12 انش", search.products.first().name)
        assertTrue(repo.searchDatabase("علي").customers.isNotEmpty())
        assertTrue(repo.searchDatabase("مولدة").expenses.isNotEmpty())

        // Soft delete product & employee
        repo.deleteProduct("prod_saw", admin.id, admin.displayName)
        assertTrue(dao.getAllProductsList().none { it.id == "prod_saw" })
        repo.deleteLocalEmployee(worker.id, admin.id, admin.displayName)
        assertFalse(dao.getMember(worker.id)!!.active)
    }

    @Test
    fun `3 4 and 5 disabling Firebase blocks cloud ops while SQLite thrives and re-enabling preserves all local data`() = runBlocking {
        val db = AlMamoDatabase.getInstance(context)
        val repo = StoreRepository({ db }, preferences)
        val admin = repo.ensureDefaultLocalAdmin()
        val now = System.currentTimeMillis()
        repo.saveProduct(
            ProductEntity(
                id = "p_offline_1",
                name = "مفتاح ربط 14مم",
                categoryId = "cat_small_hardware",
                purchasePrice = 2.0,
                retailPrice = 4.0,
                quantity = 20.0,
                createdAt = now,
                updatedAt = now
            ),
            isNew = true,
            actorUid = admin.id,
            actorName = admin.displayName
        )

        val dbId = context.getString(R.string.firestore_database_id)
        val syncRepo = FirestoreSyncRepository(FirebaseFirestore.getInstance(dbId), { db }, preferences)

        // When Firebase OFF: cloud operations safely fail/skip with clear Arabic reason and zero crash
        assertFalse(preferences.firebaseEnabled.first())
        val syncWhenOff = syncRepo.syncPendingQueueAndPull()
        assertTrue(syncWhenOff.isFailure)
        val uploadWhenOff = syncRepo.compressAndUploadStoreDataToFirebase(admin.displayName)
        assertTrue(uploadWhenOff.isFailure)
        val connWhenOff = syncRepo.testFirestoreConnection(dbId, persistenceEnabled = true)
        assertTrue(connWhenOff is FirestoreConnectionStatus.Error)

        val syncWorker = TestListenableWorkerBuilder<SyncWorker>(context).build()
        assertEquals(ListenableWorker.Result.success(), syncWorker.doWork())

        try {
            // Simulate enabling Firebase without signed-in account -> records cloud error safely without affecting SQLite
            preferences.setFirebaseEnabled(true)
            assertTrue(preferences.firebaseEnabled.first())
            val connWhenOnSignedOut = syncRepo.testFirestoreConnection(dbId, persistenceEnabled = true)
            assertTrue(connWhenOnSignedOut is FirestoreConnectionStatus.Error)

            // Simulate recorded cloud failure when server disabled/unavailable
            preferences.setCloudLastError("تم إيقاف الخدمة يدوياً من لوحة Firebase")
            assertEquals("تم إيقاف الخدمة يدوياً من لوحة Firebase", preferences.cloudLastError.first())

            // Turning Firebase back ON/OFF never deletes or replaces SQLite records
            preferences.setFirebaseEnabled(false)
            preferences.setFirebaseEnabled(true)
            assertNotNull(db.dao().getProductById("p_offline_1"))
            assertEquals("مفتاح ربط 14مم", db.dao().getProductById("p_offline_1")!!.name)
        } finally {
            preferences.setFirebaseEnabled(false)
            preferences.setCloudLastError("")
        }
    }

    @Test
    fun `6 7 and 8 SAF backup writes valid SQLite db prevents concurrent runs preserves prior backups on error and persists across restart`() = runBlocking {
        val db = AlMamoDatabase.getInstance(context)
        val repo = StoreRepository({ db }, preferences)
        val admin = repo.ensureDefaultLocalAdmin()
        val now = System.currentTimeMillis()
        repo.saveProduct(
            ProductEntity(
                id = "p_persist_1",
                name = "برغي فولاذي 6مم",
                categoryId = "cat_small_hardware",
                purchasePrice = 0.5,
                retailPrice = 1.0,
                quantity = 100.0,
                createdAt = now,
                updatedAt = now
            ),
            isNew = true,
            actorUid = admin.id,
            actorName = admin.displayName
        )

        val backupManager = LocalSafBackupManager(context, { db }, preferences, fakeSaf)
        val folderA = Uri.parse("content://com.android.externalstorage.documents/tree/primary%3AMamoBackupsA")
        assertTrue(backupManager.selectAndPersistSafFolder(folderA).isSuccess)
        assertTrue(backupManager.testCurrentSafFolder().isSuccess)

        // 1st manual backup succeeds with SQLite format 3 magic header & MAMO_BACKUP_*.db name
        val res1 = backupManager.createLocalBackup("MANUAL")
        assertTrue("First SAF backup must succeed: ${res1.exceptionOrNull()}", res1.isSuccess)
        val log1 = res1.getOrThrow()
        assertTrue(log1.fileName.startsWith("MAMO_BACKUP_"))
        assertTrue(log1.fileName.endsWith(".db"))
        val saved1 = backupManager.listSavedBackups().getOrThrow()
        assertEquals(1, saved1.size)
        val header = File(saved1.first().uri.path!!).inputStream().use {
            val b = ByteArray(16)
            it.read(b)
            String(b, Charsets.US_ASCII)
        }
        assertEquals("SQLite format 3\u0000", header)

        // Concurrent lock test: delay write and fire two parallel backups; exactly 1 succeeds and 1 rejects cleanly
        fakeSaf.writeDelayMs = 250L
        val concurrentResults = listOf(
            async { backupManager.createLocalBackup("MANUAL") },
            async { backupManager.createLocalBackup("MANUAL") }
        ).awaitAll()
        assertEquals(1, concurrentResults.count { it.isSuccess })
        assertEquals(1, concurrentResults.count { it.isFailure })
        fakeSaf.writeDelayMs = 0L

        // Simulated write failure preserves previous backup & records Arabic error
        val countBeforeFailure = backupManager.listSavedBackups().getOrThrow().size
        fakeSaf.failNextWrite = true
        val failedRes = backupManager.createLocalBackup("MANUAL")
        assertTrue(failedRes.isFailure)
        assertEquals(countBeforeFailure, backupManager.listSavedBackups().getOrThrow().size)
        assertTrue(preferences.lastLocalBackupError.first().isNotBlank())

        // Changing SAF folder works seamlessly
        val folderB = Uri.parse("content://com.android.externalstorage.documents/tree/primary%3AMamoBackupsB")
        assertTrue(backupManager.selectAndPersistSafFolder(folderB).isSuccess)
        assertTrue(backupManager.testCurrentSafFolder().isSuccess)
        assertEquals(0, backupManager.listSavedBackups().getOrThrow().size)
        assertTrue(backupManager.createLocalBackup("MANUAL").isSuccess)
        assertEquals(1, backupManager.listSavedBackups().getOrThrow().size)

        // Close & reopen DB (simulating app kill / reboot) -> product & settings remain intact
        AlMamoDatabase.closeAndResetInstance()
        val reopened = AlMamoDatabase.getInstance(context)
        assertEquals("برغي فولاذي 6مم", reopened.dao().getProductById("p_persist_1")?.name)
    }

    @Test
    fun `9 WorkManager schedules and executes LocalBackupWorker ExitLocalBackupWorker and enforces retention`() = runBlocking {
        val app = context as AlMamoApp
        // Inject a fresh manager using our fakeSaf into a real local test DB
        val db = AlMamoDatabase.getInstance(context)
        val repo = StoreRepository({ db }, preferences)
        repo.ensureDefaultLocalAdmin()

        val folderUri = Uri.parse("content://com.android.externalstorage.documents/tree/primary%3AAutoBackups")
        val backupManager = LocalSafBackupManager(context, { db }, preferences, fakeSaf)
        backupManager.selectAndPersistSafFolder(folderUri)
        preferences.updateLocalBackupSchedule(autoEnabled = true, frequency = "DAILY", retentionCount = 3, backupOnExit = true)
        preferences.markLocalDataDirty(true)

        // Verify scheduler constraints (offline NOT_REQUIRED)
        BackupScheduler.schedulePeriodicLocalBackup(context, autoEnabled = true, frequency = "DAILY", replaceExisting = true)
        BackupScheduler.scheduleExitLocalBackup(context)
        val wm = WorkManager.getInstance(context)
        val periodic = wm.getWorkInfosForUniqueWork(BackupScheduler.LOCAL_BACKUP_WORK_NAME).get()
        val exitInfos = wm.getWorkInfosForUniqueWork(BackupScheduler.EXIT_BACKUP_WORK_NAME).get()
        assertTrue(periodic.isNotEmpty())
        assertTrue(periodic.first().state in setOf(WorkInfo.State.ENQUEUED, WorkInfo.State.RUNNING))
        assertTrue(exitInfos.isNotEmpty())
        assertTrue(exitInfos.first().state in setOf(WorkInfo.State.ENQUEUED, WorkInfo.State.RUNNING))
        assertEquals(NetworkType.NOT_REQUIRED, BackupScheduler.buildOfflineLocalConstraints().requiredNetworkType)

        // Verify retention pruning to 3
        repeat(5) { idx ->
            val r = backupManager.createLocalBackup("SCHEDULED")
            assertTrue("Backup iteration $idx failed: ${r.exceptionOrNull()?.message}", r.isSuccess)
            Thread.sleep(15) // ensure distinct mtime / timestamp order
            if (idx == 4) {
                val files = backupManager.listSavedBackups().getOrThrow()
                assertTrue("Retention limit (3) must be enforced, found ${files.size}", files.size <= 3)
            }
        }

        // Test ExitLocalBackupWorker cleanly completes when not dirty (cleared after backup)
        assertFalse(preferences.localDataDirtyForExitBackup.first())
        val exitWorker = TestListenableWorkerBuilder<ExitLocalBackupWorker>(context).build()
        assertEquals(ListenableWorker.Result.success(), exitWorker.doWork())

        // Test LocalBackupWorker does not crash even when SAF URI is empty
        preferences.setLocalSafFolder("", "")
        val localWorker = TestListenableWorkerBuilder<LocalBackupWorker>(context).build()
        assertEquals(ListenableWorker.Result.success(), localWorker.doWork())
        assertNotNull(app.container.localSafBackupManager)
        preferences.updateLocalBackupSchedule(autoEnabled = true, frequency = "DAILY", retentionCount = 14, backupOnExit = true)
    }

    @Test
    fun `10 11 and 13 inspectBackupUri rejects corrupt files atomic restore rolls back safely and handles large dataset integrity`() = runBlocking {
        val db = AlMamoDatabase.getInstance(context)
        val repo = StoreRepository({ db }, preferences)
        val admin = repo.ensureDefaultLocalAdmin()
        val backupManager = LocalSafBackupManager(context, { db }, preferences, fakeSaf)
        val folderUri = Uri.parse("content://com.android.externalstorage.documents/tree/primary%3ARestoreFolder")
        backupManager.selectAndPersistSafFolder(folderUri)

        // Seed 120 products for large-scale backup & integrity verification
        val now = System.currentTimeMillis()
        val bulkProducts = (1..120).map { idx ->
            ProductEntity(
                id = "bulk_p_$idx",
                name = "صنف خردوات رقم $idx",
                categoryId = "cat_small_hardware",
                purchasePrice = idx.toDouble(),
                weightedAvgCostUsd = idx.toDouble(),
                retailPrice = idx * 1.5,
                quantity = 50.0,
                createdAt = now,
                updatedAt = now
            )
        }
        db.dao().upsertProducts(bulkProducts)
        assertEquals(120, db.dao().countProducts())

        // Create clean snapshot backup of 120 products
        backupManager.createLocalBackup("MANUAL").getOrThrow()
        val savedBackup = backupManager.listSavedBackups().getOrThrow().first()

        // Corrupt non-SQLite file must fail inspection cleanly
        val corruptFile = File(fakeSafRoot, "MAMO_BACKUP_CORRUPT.db").apply {
            writeText("NOT_A_VALID_SQLITE_DATABASE_FILE")
        }
        val corruptReport = backupManager.inspectBackupUri(Uri.fromFile(corruptFile)).getOrThrow()
        assertFalse(corruptReport.isValidSqliteHeader)
        assertFalse(corruptReport.canRestore)
        val rejectRestore = backupManager.restoreFromBackupReport(corruptReport, confirmed = true)
        assertTrue(rejectRestore.isFailure)
        assertEquals("Live DB must remain completely intact after rejected restore", 120, db.dao().countProducts())

        // Delete 60 products locally, then inspect & restore the clean 120-product backup
        db.dao().clearProducts()
        assertEquals(0, db.dao().countProducts())

        val validReport = backupManager.inspectBackupUri(savedBackup.uri).getOrThrow()
        assertTrue(validReport.isValidSqliteHeader)
        assertTrue(validReport.integrityOk)
        assertTrue(validReport.isVersionCompatible)
        assertTrue(validReport.hasRequiredTables)
        assertEquals(120, validReport.productCount)
        assertTrue(validReport.canRestore)

        val restoreResult = backupManager.restoreFromBackupReport(validReport, confirmed = true)
        assertTrue("Restore must succeed: ${restoreResult.exceptionOrNull()}", restoreResult.isSuccess)

        val liveDbAfterRestore = AlMamoDatabase.getInstance(context)
        assertEquals(120, liveDbAfterRestore.dao().countProducts())
        val integrity = AlMamoDatabase.runIntegrityCheck(liveDbAfterRestore)
        assertTrue("PRAGMA integrity_check must return ok after restore", integrity.ok)

        // Verify duplicate-prevention invoice queries
        val p1 = liveDbAfterRestore.dao().getProductById("bulk_p_1")!!
        val inv = repo.createInvoice(
            invoiceType = InvoiceType.SALE,
            lines = listOf(CartLineDraft(p1, 1.0)),
            partyId = null,
            partyName = "زبون نقدي",
            paymentMethod = PaymentMethod.CASH,
            invoiceCurrency = CurrencyCode.USD,
            exchangeRateSnapshot = 15000.0,
            invoiceDiscountInCurrency = 0.0,
            paidAmountInCurrency = p1.retailPrice,
            dueDate = "",
            notes = "",
            devicePrefix = "A",
            actorUid = admin.id,
            actorName = admin.displayName
        )
        assertNotNull(liveDbAfterRestore.dao().getInvoiceByNumber(inv.invoiceNumber))
        assertEquals(1, liveDbAfterRestore.dao().getAllInvoicesList().count { it.invoiceNumber == inv.invoiceNumber })
    }

    @Test
    fun `12 MIGRATION_2_3 upgrades v2 SQLite file cleanly without data loss and enforces WAL and Foreign Keys`() = runBlocking {
        val refName = "test_v3_ref.db"
        val v2DbName = "test_v2_upgrade.db"
        clearDatabaseFiles(refName)
        clearDatabaseFiles(v2DbName)

        // Capture exact Room DDL from a temporary v3 reference instance, then construct a real v2 SQLite DB
        val refDb = Room.databaseBuilder(context, AlMamoDatabase::class.java, refName)
            .allowMainThreadQueries()
            .build()
        val ddlStatements = mutableListOf<Pair<String, String>>()
        refDb.openHelper.writableDatabase.query(
            "SELECT name, sql FROM sqlite_master WHERE type IN ('table','index') AND sql IS NOT NULL AND name NOT LIKE 'sqlite_%' AND name NOT LIKE 'room_%' AND name != 'android_metadata'"
        ).use { c ->
            while (c.moveToNext()) {
                ddlStatements += c.getString(0) to c.getString(1)
            }
        }
        refDb.close()
        clearDatabaseFiles(refName)

        val v2File = context.getDatabasePath(v2DbName)
        v2File.parentFile?.mkdirs()

        SQLiteDatabase.openOrCreateDatabase(v2File, null).use { sq ->
            val v3AddedTables = setOf("capital_entries", "cash_movements", "notifications")
            for ((objName, rawSql) in ddlStatements) {
                if (objName in v3AddedTables ||
                    objName.contains("capital_entries") ||
                    objName.contains("cash_movements") ||
                    objName.contains("notifications")
                ) {
                    continue
                }
                val v2Sql = if (objName == "users") {
                    rawSql
                        .replace(Regex(",\\s*`localPinHash`\\s+TEXT\\s+NOT\\s+NULL"), "")
                        .replace(Regex(",\\s*`isDefaultLocal`\\s+INTEGER\\s+NOT\\s+NULL"), "")
                } else {
                    rawSql
                }
                sq.execSQL(v2Sql)
            }

            // Seed authentic v2 rows before migration runs
            sq.execSQL(
                """
                INSERT INTO `settings`
                (`id`,`ownerUid`,`storeName`,`ownerName`,`phone`,`address`,`receiptFooter`,`primaryCurrency`,`numeralStyle`,`profitPercentMode`,`archiveAfterDays`,`createdAt`,`updatedAt`,`createdBy`,`deleted`,`syncStatus`)
                VALUES ('almamo_main','u1','خردوات المامو المحفوظة','أحمد المامو','','','','SYP','ARABIC','MARKUP_ON_COST',180,1,1,'u1',0,'SYNCED')
                """.trimIndent()
            )
            sq.execSQL(
                """
                INSERT INTO `products`
                (`id`,`name`,`categoryId`,`subCategory`,`imageUri`,`sku`,`barcode`,`unit`,`wholesaleUnit`,`unitsPerWholesale`,`purchasePrice`,`purchaseCurrency`,`weightedAvgCostUsd`,`retailPrice`,`wholesalePrice`,`saleCurrency`,`quantity`,`minStockAlert`,`defaultSupplierId`,`notes`,`lastSoldAt`,`createdAt`,`updatedAt`,`createdBy`,`deleted`,`syncStatus`)
                VALUES ('legacy_p1','مطرقة قديمة 500غ','cat_1','','','','','قطعة','كرتونة',1.0,5.0,'USD',5.0,8.0,7.0,'USD',12.0,3.0,'','',0,1,1,'u1',0,'SYNCED')
                """.trimIndent()
            )
            sq.execSQL(
                """
                INSERT INTO `users`
                (`id`,`storeOwnerUid`,`email`,`displayName`,`role`,`active`,`devicePrefix`,`inviteCode`,`canCreateSale`,`canViewCostPrice`,`canViewProfit`,`canEditPrices`,`canDeleteInvoice`,`canViewReports`,`createdAt`,`updatedAt`,`createdBy`,`deleted`,`syncStatus`)
                VALUES ('u1','u1','owner@example.com','أحمد','admin',1,'A','',1,1,1,1,1,1,1,1,'u1',0,'SYNCED')
                """.trimIndent()
            )
            sq.version = 2
        }

        val upgradedDb = Room.databaseBuilder(context, AlMamoDatabase::class.java, v2DbName)
            .setJournalMode(androidx.room.RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
            .addMigrations(AlMamoDatabase.MIGRATION_1_2, AlMamoDatabase.MIGRATION_2_3)
            .addCallback(object : androidx.room.RoomDatabase.Callback() {
                override fun onOpen(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                    super.onOpen(db)
                    db.execSQL("PRAGMA foreign_keys = ON;")
                }
            })
            .allowMainThreadQueries()
            .build()

        try {
            val integrity = AlMamoDatabase.runIntegrityCheck(upgradedDb)
            assertTrue("Integrity check must be ok after v2->v3 migration: ${integrity.details}", integrity.ok)
            assertEquals(3, integrity.userVersion)
            assertTrue("WAL mode should be active", integrity.journalMode.equals("wal", ignoreCase = true))
            assertTrue("Foreign keys pragma must be enabled", integrity.foreignKeysEnabled)

            // Verify legacy v2 rows survived intact without wipe
            assertEquals("خردوات المامو المحفوظة", upgradedDb.dao().getSettings()?.storeName)
            assertEquals("مطرقة قديمة 500غ", upgradedDb.dao().getProductById("legacy_p1")?.name)
            assertEquals("أحمد", upgradedDb.dao().getMember("u1")?.displayName)

            // Verify new v3 tables are writable immediately
            upgradedDb.dao().insertNotification(
                AppNotificationEntity(
                    id = "n_migrated",
                    category = "SYSTEM",
                    title = "ترقية ناجحة",
                    message = "تمت ترقية قاعدة البيانات إلى الإصدار 3",
                    createdAt = System.currentTimeMillis()
                )
            )
            assertEquals(1, upgradedDb.dao().countNotifications())
        } finally {
            upgradedDb.close()
            clearDatabaseFiles(v2DbName)
        }
    }
}
