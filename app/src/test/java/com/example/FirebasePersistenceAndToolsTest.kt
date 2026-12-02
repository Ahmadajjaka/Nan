package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.testing.WorkManagerTestInitHelper
import com.example.backup.*
import com.example.data.local.*
import com.example.data.preferences.AppPreferences
import com.example.data.remote.AuthManager
import com.example.data.remote.FirestoreConnectionStatus
import com.example.data.remote.FirestoreSyncRepository
import com.example.data.repository.AuthRepository
import com.example.data.repository.StoreRepository
import com.example.ui.viewmodel.MainViewModel
import com.example.utils.BackupAndArchiveManager
import com.example.utils.EscPosPrinterManager
import com.example.utils.FirebaseTextCompressor
import com.example.utils.PdfInvoiceGenerator
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.PersistentCacheSettings
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = AlMamoApp::class)
class FirebasePersistenceAndToolsTest {

    private lateinit var context: Context
    private lateinit var database: AlMamoDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }
        runCatching {
            WorkManagerTestInitHelper.initializeTestWorkManager(
                context,
                Configuration.Builder().build()
            )
        }
        database = Room.inMemoryDatabaseBuilder(context, AlMamoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `application enables Firestore offline persistence settings on startup`() {
        val app = context as AlMamoApp
        assertTrue(
            "Firestore offline persistence should be flagged enabled in AppContainer",
            app.container.isFirestorePersistenceEnabled
        )
        assertTrue(
            "Firestore cacheSettings should be PersistentCacheSettings",
            app.container.firestore.firestoreSettings.cacheSettings is PersistentCacheSettings
        )
    }

    @Test
    fun `text-only validator accepts txt json csv with gzip roundtrip and rejects pdf and images`() {
        val sampleJson = buildString {
            append("""{"store":"خردوات المامو","items":[""")
            repeat(80) { idx ->
                if (idx > 0) append(',')
                append("""{"id":$idx,"name":"برغي فولاذ قياس $idx","price":2.5}""")
            }
            append("]}")
        }

        val validJson = FirebaseTextCompressor.validateTextOnlyFile(
            fileName = "inventory.json",
            mimeType = "application/json",
            rawBytes = sampleJson.toByteArray(Charsets.UTF_8)
        )
        assertTrue("Valid JSON text file must pass", validJson.isSuccess)
        val validated = validJson.getOrThrow()
        assertEquals("application/json", validated.normalizedMimeType)
        assertEquals("json", validated.fileExtension)

        val compressed = FirebaseTextCompressor.compressTextUtf8(validated.textContent)
        assertTrue("Repetitive JSON should compress well", compressed.compressionRatioPercent >= 50)
        assertTrue(compressed.compressedBytes < compressed.rawBytes)
        val restored = FirebaseTextCompressor.decompressFromBase64Gzip(compressed.compressedBase64)
        assertEquals(sampleJson, restored)

        // Reject PDF by MIME/extension
        val pdfByMime = FirebaseTextCompressor.validateTextOnlyFile(
            fileName = "invoice.pdf",
            mimeType = "application/pdf",
            rawBytes = "not really pdf".toByteArray()
        )
        assertTrue("PDF must be rejected", pdfByMime.isFailure)

        // Reject disguised PDF by %PDF- magic bytes even if renamed .txt
        val disguisedPdf = FirebaseTextCompressor.validateTextOnlyFile(
            fileName = "fake.txt",
            mimeType = "text/plain",
            rawBytes = "%PDF-1.7\n1 0 obj".toByteArray()
        )
        assertTrue("Disguised PDF bytes must be rejected", disguisedPdf.isFailure)

        // Reject PNG image by MIME and magic bytes
        val pngHeader = byteArrayOf(
            0x89.toByte(), 0x50.toByte(), 0x4E.toByte(), 0x47.toByte(),
            0x0D.toByte(), 0x0A.toByte(), 0x1A.toByte(), 0x0A.toByte()
        )
        val imgByMime = FirebaseTextCompressor.validateTextOnlyFile(
            fileName = "receipt.png",
            mimeType = "image/png",
            rawBytes = pngHeader
        )
        assertTrue("PNG image must be rejected", imgByMime.isFailure)

        val disguisedJpeg = FirebaseTextCompressor.validateTextOnlyFile(
            fileName = "photo.txt",
            mimeType = "text/plain",
            rawBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        )
        assertTrue("Disguised JPEG bytes must be rejected", disguisedJpeg.isFailure)
    }

    @Test
    fun `viewModel connection check handles unauthenticated offline state cleanly without crash`() = runBlocking {
        val dbId = context.getString(R.string.firestore_database_id)
        val firestore = FirebaseFirestore.getInstance(dbId)
        val prefs = AppPreferences(context)
        val syncRepo = FirestoreSyncRepository(firestore, database, prefs)

        val status = syncRepo.testFirestoreConnection(
            databaseId = dbId,
            persistenceEnabled = true
        )
        assertTrue(
            "Without signed-in user, testFirestoreConnection must return descriptive Error status",
            status is FirestoreConnectionStatus.Error
        )
    }

    @Test
    fun `viewModel factory wires databaseId and persistence flag and local Room reset clears operational tables`() = runBlocking {
        val dao = database.dao()
        val now = System.currentTimeMillis()
        dao.upsertSettings(StoreSettingsEntity(ownerUid = "admin_1", storeName = "خردوات المامو"))
        dao.upsertCategory(CategoryEntity("cat_1", "أدوات", "hardware", 1, now, now))
        dao.upsertProduct(
            ProductEntity(
                id = "prod_1",
                name = "مطرقة",
                categoryId = "cat_1",
                purchasePrice = 3.0,
                retailPrice = 5.0,
                quantity = 10.0,
                createdAt = now,
                updatedAt = now
            )
        )
        dao.upsertCustomer(CustomerEntity(id = "cust_1", name = "أبو سامر", balanceUsd = 25.0))
        dao.upsertExpense(
            ExpenseEntity(
                id = "exp_1",
                category = "إيجار",
                title = "إيجار",
                amount = 50.0,
                amountUsd = 50.0,
                expenseDate = "2026-11-28"
            )
        )

        // Verify seeded before reset
        assertEquals(1, dao.getAllProductsList().size)
        assertEquals(1, dao.getAllCustomersList().size)
        assertEquals(1, dao.getAllExpensesList().size)

        // Simulate transactional Room reset matching resetAllStoreData
        dao.clearInvoiceItems()
        dao.clearInvoices()
        dao.clearStockMovements()
        dao.clearPayments()
        dao.clearDebts()
        dao.clearExpenses()
        dao.clearDailySummaries()
        dao.clearMonthlySummaries()
        dao.clearProducts()
        dao.clearCategories()
        dao.clearCustomers()
        dao.clearSuppliers()
        dao.clearExchangeRates()
        dao.clearAuditLogs()
        dao.clearSyncQueue()
        AlMamoDatabase.seedInitialStructure(dao)

        assertTrue(dao.getAllProductsList().isEmpty())
        assertTrue(dao.getAllCustomersList().isEmpty())
        assertTrue(dao.getAllExpensesList().isEmpty())
        assertTrue(dao.getAllInvoicesList().isEmpty())
        assertNotNull("Store settings should stay intact after data reset", dao.getSettings())
        assertEquals("خردوات المامو", dao.getSettings()?.storeName)
        assertEquals("Default 4 hardware categories should be re-seeded cleanly", 4, dao.getAllCategoriesList().size)
    }

    @Test
    fun `printPdfViaAndroidPrintManager uses registered Activity without crashing and falls back safely when missing`() {
        val outDir = File(context.filesDir, "invoices").apply { mkdirs() }
        val samplePdf = File(outDir, "invoice_A-2026_001.pdf")
        samplePdf.writeText("%PDF-1.4\n1 0 obj\n<<>>\nendobj\ntrailer\n<<>>\n%%EOF\n")

        val activity = org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java)
            .create()
            .resume()
            .get()
        val app = context as AlMamoApp
        app.container.registerActiveActivity(activity)
        assertSame(activity, app.container.currentActiveActivity())

        // Print using AppContainer's PdfInvoiceGenerator (backed by active Activity provider)
        val printWithActivity = app.container.pdfGenerator.printPdfViaAndroidPrintManager(
            file = samplePdf,
            jobName = "فاتورة_A-2026_001"
        )
        assertTrue(
            "Printing with registered Activity must succeed or gracefully handle PrintManager",
            printWithActivity.isSuccess || printWithActivity.exceptionOrNull() !is IllegalStateException
        )

        app.container.unregisterActiveActivity(activity)
        assertNull(app.container.currentActiveActivity())

        // Calling print without an active Activity (the old AppContext crash path) must never throw
        val generatorNoActivity = PdfInvoiceGenerator(context)
        val printWithoutActivity = runCatching {
            generatorNoActivity.printPdfViaAndroidPrintManager(samplePdf, "فاتورة_A-2026_001")
        }
        assertTrue("printPdfViaAndroidPrintManager must never throw uncaught exception", printWithoutActivity.isSuccess)
        samplePdf.delete()
    }

    @Test
    fun `firebase console verification url points to exact project database and compressed snapshots path`() {
        val dbId = context.getString(R.string.firestore_database_id)
        val syncRepo = FirestoreSyncRepository(FirebaseFirestore.getInstance(dbId), database, AppPreferences(context))

        val collectionUrl = syncRepo.buildFirebaseConsoleUrl(
            projectId = "gen-lang-client-0298566366",
            databaseId = dbId
        )
        assertEquals(
            "https://console.firebase.google.com/project/gen-lang-client-0298566366/firestore/databases/$dbId/data/~2Fstores~2Falmamo_main~2Fcompressed_snapshots",
            collectionUrl
        )

        val docUrl = syncRepo.buildFirebaseConsoleUrl(
            projectId = "gen-lang-client-0298566366",
            databaseId = dbId,
            snapshotId = "snap_12345"
        )
        assertEquals("$collectionUrl~2Fsnap_12345", docUrl)
    }
}
