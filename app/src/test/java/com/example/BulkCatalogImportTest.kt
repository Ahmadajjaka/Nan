package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.backup.LocalSafBackupManager
import com.example.data.local.*
import com.example.data.preferences.AppPreferences
import com.example.data.repository.StoreRepository
import com.example.imports.*
import com.google.firebase.FirebaseApp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = AlMamoApp::class)
class BulkCatalogImportTest {

    private lateinit var context: Context
    private lateinit var preferences: AppPreferences

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }
        runBlocking {
            (context as? AlMamoApp)?.isWarmupComplete?.first { it }
        }
        AlMamoDatabase.closeAndResetInstance()
        clearDb(AlMamoDatabase.DB_NAME)
        preferences = AppPreferences(context)
    }

    @After
    fun tearDown() {
        AlMamoDatabase.closeAndResetInstance()
        clearDb(AlMamoDatabase.DB_NAME)
    }

    private fun clearDb(name: String) {
        val dbFile = context.getDatabasePath(name)
        dbFile.delete()
        File("${dbFile.absolutePath}-wal").delete()
        File("${dbFile.absolutePath}-shm").delete()
        File("${dbFile.absolutePath}-journal").delete()
    }

    @Test
    fun `1 xlsx and utf8 csv codecs roundtrip arabic hardware templates with all 12 fields`() {
        val headers = CatalogBulkImportEngine.officialTemplateHeaders()
        val rows = CatalogBulkImportEngine.officialTemplateSampleRows()
        assertEquals(12, headers.size)
        assertEquals(4, rows.size)

        // XLSX round-trip
        val xlsxOut = ByteArrayOutputStream()
        SpreadsheetCodec.writeXlsx("قالب المامو", headers, rows, xlsxOut)
        val xlsxBytes = xlsxOut.toByteArray()
        assertTrue("Valid XLSX ZIP signature PK", xlsxBytes.size > 200 && xlsxBytes[0] == 0x50.toByte() && xlsxBytes[1] == 0x4B.toByte())

        val parsedXlsx = SpreadsheetCodec.read(xlsxBytes, "MAMO_Template.xlsx")
        assertEquals(SpreadsheetFormat.XLSX, parsedXlsx.format)
        assertEquals(headers, parsedXlsx.headers)
        assertEquals(rows.size, parsedXlsx.rows.size)
        assertEquals("كبل كهرباء نحاس 2.5 مم", parsedXlsx.rows[0][1])

        // UTF-8 BOM CSV round-trip
        val csvOut = ByteArrayOutputStream()
        SpreadsheetCodec.writeCsv(headers, rows, csvOut)
        val csvBytes = csvOut.toByteArray()
        assertEquals(0xEF.toByte(), csvBytes[0])
        assertEquals(0xBB.toByte(), csvBytes[1])
        assertEquals(0xBF.toByte(), csvBytes[2])

        val parsedCsv = SpreadsheetCodec.read(csvBytes, "MAMO_Template.csv")
        assertEquals(SpreadsheetFormat.CSV, parsedCsv.format)
        assertEquals(headers, parsedCsv.headers)
        assertEquals(rows.size, parsedCsv.rows.size)
        assertEquals("حنفية خلاط مطبخ كروم", parsedCsv.rows[1][1])
    }

    @Test
    fun `2 ele san bld gen categories, all 8 units, arabic deduplication and stock protection work accurately`() { runBlocking {
        val db = AlMamoDatabase.getInstance(context)
        val repo = StoreRepository({ db }, preferences)
        val admin = repo.ensureDefaultLocalAdmin()

        // Existing product: SKU + Barcode + slight Arabic spelling variant in file
        val existing = ProductEntity(
            id = "prd_existing_1",
            name = "مفك براغي عادي",
            categoryId = "cat_small_hardware",
            sku = "SKU-100",
            barcode = "6281001001",
            unit = "قطعة",
            purchasePrice = 2.0,
            weightedAvgCostUsd = 2.0,
            retailPrice = 3.5,
            wholesalePrice = 3.0,
            quantity = 42.0,
            minStockAlert = 5.0
        )
        repo.saveProduct(existing, admin.id, admin.displayName, isNew = true)

        val headers = CatalogBulkImportEngine.officialTemplateHeaders()
        val importRows = listOf(
            // 1. Price update on existing SKU -> MUST preserve quantity=42.0 when allowQuantityUpdate=false
            listOf("SKU-100", "مفك براغى عادي", "GEN", "حبة", "999", "2.5", "4.5", "4.0", "6", "6281001001", "مورد حلب", "تحديث سعر فقط"),
            // 2. Same product name with Arabic orthographic variant (ة vs ه, أ vs ا) without SKU -> detected as DUPLICATE, NOT recreated!
            listOf("", "مفك براغي عادى", "GEN", "قطعة", "10", "2.0", "3.5", "3.0", "5", "", "", ""),
            // 3. ELE, SAN, BLD & all 8 unit normalizers
            listOf("ELE-1", "قاطع كهرباء", "ELE", "كرتونه", "5", "8", "12", "10", "2", "62801", "شركة النور", ""),
            listOf("SAN-1", "خلاط مغسلة", "SAN", "طقم", "3", "15", "22", "19", "1", "62802", "", ""),
            listOf("BLD-1", "اسمنت أبيض", "BLD", "كيلوغرام", "50", "0.5", "0.9", "0.75", "10", "", "", ""),
            listOf("GEN-L", "تنر تنظيف", "GEN", "ليتر", "12", "2", "3.5", "3", "3", "", "", ""),
            listOf("GEN-M", "شريط ليد", "ELE", "امتار", "100", "1", "2", "1.5", "10", "", "", ""),
            listOf("GEN-D", "برغي خشب", "GEN", "درزن", "20", "1.2", "2.2", "1.8", "4", "", "", ""),
            listOf("GEN-B", "دهان علبه", "BLD", "علب", "8", "6", "9", "7.5", "2", "", "", ""),
            // 4. Invalid row (missing name + negative price) -> goes to ERROR report
            listOf("BAD-1", "", "GEN", "قطعة", "5", "-3", "-1", "", "", "", "", "")
        )

        val csvOut = ByteArrayOutputStream()
        SpreadsheetCodec.writeCsv(headers, importRows, csvOut)
        val sheet = SpreadsheetCodec.read(csvOut.toByteArray(), "batch.csv")
        val mapping = CatalogBulkImportEngine.autoDetectColumnMapping(sheet.headers)

        val preview = CatalogBulkImportEngine.buildPreview(
            spreadsheet = sheet,
            mapping = mapping,
            existingProducts = db.dao().getAllProductsList(),
            existingCategories = db.dao().getAllCategoriesList(),
            existingSuppliers = db.dao().getAllSuppliersList(),
            importMode = BulkImportMode.ADD_NEW
        )

        assertEquals(7, preview.validNewCount)
        assertEquals(2, preview.duplicateCount)
        assertEquals(1, preview.errorCount)

        val report = CatalogBulkImportEngine.commitImport(
            repository = repo,
            preview = preview,
            existingProducts = db.dao().getAllProductsList(),
            existingCategories = db.dao().getAllCategoriesList(),
            existingSuppliers = db.dao().getAllSuppliersList(),
            importMode = BulkImportMode.ADD_NEW,
            duplicatePolicy = DuplicateHandlingPolicy.UPDATE,
            allowQuantityUpdateOnPriceEdit = false,
            enqueueForFirebaseSync = false,
            safetyBackupFileName = "test_safety.db",
            actorUid = admin.id,
            actorName = admin.displayName
        )

        assertEquals(7, report.addedCount)
        assertEquals(1, report.updatedCount) // row 1 updated SKU-100; row 2 skipped because within-batch or dup handled
        assertEquals(1, report.failedCount)

        val allAfter = db.dao().getAllProductsList()
        // 1 existing + 7 new = 8 products total (no orthographic duplicate created!)
        assertEquals(8, allAfter.size)

        val updatedExisting = db.dao().getProductById("prd_existing_1")!!
        assertEquals(4.5, updatedExisting.retailPrice, 0.001)
        assertEquals("Quantity MUST stay preserved when opt-in toggle is false", 42.0, updatedExisting.quantity, 0.001)

        // Check normalized categories & units
        val ele = allAfter.first { it.sku == "ELE-1" }
        val san = allAfter.first { it.sku == "SAN-1" }
        val bld = allAfter.first { it.sku == "BLD-1" }
        assertEquals("cat_electrical", ele.categoryId)
        assertEquals("كرتون", ele.unit)
        assertEquals("cat_plumbing", san.categoryId)
        assertEquals("طقم", san.unit)
        assertEquals("cat_building", bld.categoryId)
        assertEquals("كيلو", bld.unit)
        assertEquals("لتر", allAfter.first { it.sku == "GEN-L" }.unit)
        assertEquals("متر", allAfter.first { it.sku == "GEN-M" }.unit)
        assertEquals("دستة", allAfter.first { it.sku == "GEN-D" }.unit)
        assertEquals("علبة", allAfter.first { it.sku == "GEN-B" }.unit)

        // Imported catalog items must NOT be enqueued to Firebase sync queue when Firebase sync is OFF
        val pendingProductSyncIds = db.dao().getPendingEntityIds("products")
        assertEquals(listOf("prd_existing_1"), pendingProductSyncIds)

        // Error workbook export in XLSX & CSV must succeed with error reason
        val errXlsx = CatalogBulkImportEngine.exportErrorRowsAsSpreadsheet(report.errorRows, SpreadsheetFormat.XLSX)
        val errSheet = SpreadsheetCodec.read(errXlsx, "errors.xlsx")
        assertEquals(1, errSheet.rows.size)
        assertTrue(errSheet.headers.last().contains("الخطأ"))
    } }

    @Test
    fun `3 real 1000 item bulk import from xlsx completes atomically offline in SQLite`() { runBlocking {
        val db = AlMamoDatabase.getInstance(context)
        val repo = StoreRepository({ db }, preferences)
        val admin = repo.ensureDefaultLocalAdmin()

        val headers = CatalogBulkImportEngine.officialTemplateHeaders()
        val categories = listOf("ELE", "SAN", "BLD", "GEN")
        val units = CatalogBulkImportEngine.supportedUnits
        val rows = (1..1000).map { i ->
            listOf(
                "SKU-1K-$i",
                "أداة خردوات رقم $i",
                categories[i % categories.size],
                units[i % units.size],
                ((i % 40) + 1).toString(),
                String.format(java.util.Locale.US, "%.2f", 1.5 + (i % 10)),
                String.format(java.util.Locale.US, "%.2f", 3.0 + (i % 10)),
                String.format(java.util.Locale.US, "%.2f", 2.5 + (i % 10)),
                "5",
                "6289000$i",
                "مورد $i",
                "استيراد 1000"
            )
        }

        val out = ByteArrayOutputStream()
        SpreadsheetCodec.writeXlsx("كتالوج ١٠٠٠", headers, rows, out)
        val sheet = SpreadsheetCodec.read(out.toByteArray(), "catalog_1000.xlsx")
        assertEquals(1000, sheet.rows.size)

        val mapping = CatalogBulkImportEngine.autoDetectColumnMapping(sheet.headers)
        val preview = CatalogBulkImportEngine.buildPreview(
            spreadsheet = sheet,
            mapping = mapping,
            existingProducts = db.dao().getAllProductsList(),
            existingCategories = db.dao().getAllCategoriesList(),
            existingSuppliers = db.dao().getAllSuppliersList(),
            importMode = BulkImportMode.ADD_NEW
        )
        assertEquals(1000, preview.validNewCount)
        assertEquals(0, preview.errorCount)

        val report = CatalogBulkImportEngine.commitImport(
            repository = repo,
            preview = preview,
            existingProducts = db.dao().getAllProductsList(),
            existingCategories = db.dao().getAllCategoriesList(),
            existingSuppliers = db.dao().getAllSuppliersList(),
            importMode = BulkImportMode.ADD_NEW,
            duplicatePolicy = DuplicateHandlingPolicy.SKIP,
            allowQuantityUpdateOnPriceEdit = false,
            enqueueForFirebaseSync = false,
            safetyBackupFileName = "pre_1k.db",
            actorUid = admin.id,
            actorName = admin.displayName
        )

        assertEquals(1000, report.addedCount)
        assertEquals(0, report.failedCount)
        assertEquals(1000, db.dao().getAllProductsList().size)
    } }

    @Test
    fun `4 real 5000 item bulk import completes cleanly with automatic safety backup and transaction rollback on error`() { runBlocking {
        val db = AlMamoDatabase.getInstance(context)
        val repo = StoreRepository({ db }, preferences)
        val admin = repo.ensureDefaultLocalAdmin()
        val backupManager = LocalSafBackupManager(context, { db }, preferences)

        // Seed 1 initial item before 5000-item FULL_REPLACE + rollback check
        repo.saveProduct(
            ProductEntity(id = "seed_old", name = "صنف قديم", categoryId = "cat_small_hardware", retailPrice = 10.0),
            admin.id, admin.displayName, isNew = true
        )

        val headers = CatalogBulkImportEngine.officialTemplateHeaders()
        val categories = listOf("ELE", "SAN", "BLD", "GEN")
        val rows = (1..5000).map { i ->
            listOf(
                "SKU-5K-$i",
                "قطعة غيار ومعدات $i",
                categories[i % categories.size],
                "قطعة",
                "10",
                "2.0",
                "3.5",
                "3.0",
                "2",
                "729000$i",
                "مورد رئيسي",
                ""
            )
        }

        val csvOut = ByteArrayOutputStream()
        SpreadsheetCodec.writeCsv(headers, rows, csvOut)
        val sheet = SpreadsheetCodec.read(csvOut.toByteArray(), "catalog_5000.csv")
        assertEquals(5000, sheet.rows.size)

        val preview = CatalogBulkImportEngine.buildPreview(
            spreadsheet = sheet,
            mapping = CatalogBulkImportEngine.autoDetectColumnMapping(sheet.headers),
            existingProducts = db.dao().getAllProductsList(),
            existingCategories = db.dao().getAllCategoriesList(),
            existingSuppliers = db.dao().getAllSuppliersList(),
            importMode = BulkImportMode.FULL_REPLACE
        )
        assertEquals(5000, preview.validNewCount)

        // Verify rollback leaves existing DB untouched when transactional commit fails midway
        val rollbackAttempt = runCatching {
            repo.commitBulkCatalogBatch(
                fullReplacePrevious = true,
                newCategories = emptyList(),
                newSuppliers = emptyList(),
                productsToUpsert = listOf(ProductEntity(id = "temp_fail", name = "Temp", categoryId = "cat_small_hardware")),
                stockMovementsToInsert = emptyList(),
                enqueueForFirebaseSync = false,
                actorUid = admin.id,
                actorName = admin.displayName,
                summaryNote = "test rollback",
                onFailSimulateAfterWrite = true
            )
        }
        assertTrue(rollbackAttempt.isFailure)
        val afterRollback = db.dao().getAllProductsList()
        assertEquals(1, afterRollback.size)
        assertEquals("seed_old", afterRollback.first().id)

        // Create pre-import SQLite safety backup then run real 5000-row FULL_REPLACE
        val safetyFile = backupManager.createInternalSafetySnapshot("PRE_IMPORT_5K").getOrThrow()
        assertTrue(safetyFile.exists() && safetyFile.length() > 4096)

        val report = CatalogBulkImportEngine.commitImport(
            repository = repo,
            preview = preview,
            existingProducts = db.dao().getAllProductsList(),
            existingCategories = db.dao().getAllCategoriesList(),
            existingSuppliers = db.dao().getAllSuppliersList(),
            importMode = BulkImportMode.FULL_REPLACE,
            duplicatePolicy = DuplicateHandlingPolicy.UPDATE,
            allowQuantityUpdateOnPriceEdit = true,
            enqueueForFirebaseSync = true, // test Firebase sync queue enrollment when enabled
            safetyBackupFileName = safetyFile.name,
            actorUid = admin.id,
            actorName = admin.displayName
        )

        assertEquals(5000, report.addedCount)
        assertEquals(0, report.failedCount)
        val liveCatalog = db.dao().getAllProductsList()
        assertEquals(5000, liveCatalog.size)
        assertFalse("Old item must be soft-deleted after FULL_REPLACE", liveCatalog.any { it.id == "seed_old" })
        assertTrue(
            "Sync queue must enroll imported records when sync is ON",
            db.dao().getPendingEntityIds("products").size >= 5000
        )

        safetyFile.delete()
    } }
}
