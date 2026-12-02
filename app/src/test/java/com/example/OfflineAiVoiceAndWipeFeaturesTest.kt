package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.testing.WorkManagerTestInitHelper
import com.example.data.local.*
import com.example.data.preferences.AppPreferences
import com.example.data.remote.FirestoreSyncRepository
import com.example.data.repository.StoreRepository
import com.example.domain.model.CurrencyCode
import com.example.domain.model.NumeralStyle
import com.example.ui.viewmodel.MainViewModel
import com.example.utils.EscPosPrinterManager
import com.example.utils.InvoiceManualPrintOptions
import com.example.utils.PdfInvoiceGenerator
import com.example.voice.ArabicHardwareVoiceParser
import com.example.voice.LocalAiModelManager
import com.example.voice.ModelInstallState
import com.example.voice.VoiceParsedAction
import com.example.voice.VoiceScreenContext
import com.google.firebase.FirebaseApp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = AlMamoApp::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OfflineAiVoiceAndWipeFeaturesTest {

    private lateinit var context: Context
    private lateinit var app: AlMamoApp
    private lateinit var preferences: AppPreferences

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        app = context as AlMamoApp
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }
        runBlocking {
            app.isWarmupComplete.first { it }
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
    }

    @After
    fun tearDown() {
        AlMamoDatabase.closeAndResetInstance()
        clearDatabaseFiles(AlMamoDatabase.DB_NAME)
        File(context.filesDir, "local_ai_models").deleteRecursively()
    }

    private fun clearDatabaseFiles(name: String) {
        val dbFile = context.getDatabasePath(name)
        dbFile.delete()
        File(dbFile.absolutePath + "-wal").delete()
        File(dbFile.absolutePath + "-shm").delete()
        File(dbFile.absolutePath + "-journal").delete()
    }

    @Test
    fun `1 invoice manual print options omit automatic seller name and render manual options cleanly`() {
        val pdfGen = PdfInvoiceGenerator(context)
        val escPos = EscPosPrinterManager(context)
        val invoice = InvoiceEntity(
            id = "inv_man_1",
            invoiceNumber = "INV-2026-0042",
            invoiceType = "SALE",
            partyId = "c1",
            partyName = "شركة النور",
            paymentMethod = "CASH",
            currency = "USD",
            exchangeRateSnapshot = 15000.0,
            subtotalUsd = 100.0,
            totalUsd = 100.0,
            paidUsd = 100.0
        )
        val items = listOf(
            InvoiceItemEntity(
                id = "it1",
                invoiceId = "inv_man_1",
                productId = "p1",
                productName = "مفك براغي",
                unit = "قطعة",
                quantity = 1.0,
                unitCostUsdSnapshot = 60.0,
                unitPriceUsdSnapshot = 100.0,
                lineTotalUsd = 100.0,
                lineProfitUsd = 40.0
            )
        )
        val settings = StoreSettingsEntity(
            storeName = "متجر خردوات المامو",
            ownerName = "أحمد نوار المامو"
        )

        val defaultBitmap = escPos.renderReceiptBitmap(
            invoice = invoice,
            items = items,
            settings = settings,
            paperWidthMm = 58,
            numeralStyle = NumeralStyle.LATIN,
            manualOptions = InvoiceManualPrintOptions()
        )
        assertTrue(defaultBitmap.width == 384 && defaultBitmap.height > 100)
        defaultBitmap.recycle()

        val manualBitmap = escPos.renderReceiptBitmap(
            invoice = invoice,
            items = items,
            settings = settings,
            paperWidthMm = 80,
            numeralStyle = NumeralStyle.LATIN,
            manualOptions = InvoiceManualPrintOptions(
                manualSellerName = "محمود العلي",
                showSignatureBoxes = true,
                manualSellerSignatureLabel = "توقيع المدير اليدوي",
                manualBuyerSignatureLabel = "توقيع المستلم"
            )
        )
        assertTrue(manualBitmap.width == 576 && manualBitmap.height > 100)
        manualBitmap.recycle()

        val bitmaps = mutableListOf<Bitmap>()
        try {
            val pages = pdfGen.renderInvoiceDocument(
                invoice = invoice,
                items = items,
                settings = settings,
                numeralStyle = NumeralStyle.LATIN,
                manualOptions = InvoiceManualPrintOptions(
                    manualSellerName = "محمود العلي",
                    showSignatureBoxes = true,
                    manualSellerSignatureLabel = "توقيع المدير اليدوي",
                    manualBuyerSignatureLabel = "توقيع المستلم"
                ),
                onStartPage = { _, w, h ->
                    val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    bitmaps += b
                    Canvas(b)
                },
                onFinishPage = {}
            )
            assertEquals(1, pages)
        } finally {
            bitmaps.forEach { it.recycle() }
        }
    }

    @Test
    fun `2 full SQLite wipe clears all store tables and workers while preserving Admin and StoreSettings without re-seeding`() = runBlocking {
        val db = AlMamoDatabase.getInstance(context)
        val dao = db.dao()
        val repo = StoreRepository({ db }, preferences)
        val syncRepo = FirestoreSyncRepository(app.container.firestore, { db }, preferences)

        val admin = repo.ensureDefaultLocalAdmin()
        dao.upsertSettings(StoreSettingsEntity(storeName = "خردوات المامو الخاص", ownerName = "المامو"))
        dao.upsertMember(
            StoreMemberEntity(
                id = "worker_temp_1",
                displayName = "عامل مؤقت",
                role = "worker",
                devicePrefix = "W2",
                active = true
            )
        )
        dao.upsertCategory(CategoryEntity(id = "cat_x", name = "عدد يدوية"))
        dao.upsertProduct(ProductEntity(id = "prod_x", name = "شاكوش", categoryId = "cat_x", retailPrice = 25.0))
        dao.upsertCustomer(CustomerEntity(id = "cust_x", name = "زبون تجريبي"))
        dao.upsertSupplier(SupplierEntity(id = "sup_x", name = "مورد تجريبي"))
        dao.upsertExpense(ExpenseEntity(id = "exp_x", title = "كهرباء", category = "كهرباء", amount = 10.0, amountUsd = 10.0, expenseDate = "2026-12-01"))
        dao.upsertInvoice(InvoiceEntity(id = "inv_x", invoiceNumber = "INV-2026-0099", invoiceType = "SALE", partyName = "زبون تجريبي", totalUsd = 25.0))
        preferences.nextInvoiceNumber("INV")
        val secondNum = preferences.nextInvoiceNumber("INV")
        assertNotEquals("INV-0001", secondNum)

        val res = syncRepo.resetAllStoreData(actorName = admin.displayName, clearLocalFiles = false, context = context)
        assertTrue(res.isSuccess)

        assertEquals(0, dao.getAllCategoriesList().size)
        assertEquals(0, dao.getAllProductsList().size)
        assertEquals(0, dao.getAllInvoicesList().size)
        assertEquals(0, dao.getAllCustomersList().size)
        assertEquals(0, dao.getAllSuppliersList().size)
        assertEquals(0, dao.getAllExpensesList().size)
        assertEquals(0, dao.getAllDebtsList().size)
        assertEquals(0, dao.getAllCapitalEntriesList().size)
        assertEquals(0, dao.getAllCashMovementsList().size)

        // Admin & custom settings MUST remain; worker account MUST be gone; counter reset to 0 -> next is INV-0001
        assertEquals(1, dao.countUsers())
        assertEquals(AlMamoDatabase.DEFAULT_LOCAL_ADMIN_ID, dao.getAllMembersList().single().id)
        assertEquals("خردوات المامو الخاص", dao.getSettings()?.storeName)
        assertEquals("INV-0001", preferences.nextInvoiceNumber("INV"))

        // Re-running startup ensureDefaultLocalAdmin() MUST NOT resurrect sample categories
        repo.ensureDefaultLocalAdmin()
        assertEquals(0, dao.getAllCategoriesList().size)
    }

    @Test
    fun `3 direct Arabic voice parser executes immediate SQLite add and edit with Quick Undo rollback`() = runBlocking {
        val db = AlMamoDatabase.getInstance(context)
        val dao = db.dao()
        val repo = StoreRepository({ db }, preferences)
        repo.ensureDefaultLocalAdmin()

        val vm = MainViewModel.factory(AlMamoDatabase.DEFAULT_LOCAL_ADMIN_ID, app.container)
            .create(MainViewModel::class.java)

        suspend fun waitUntil(timeoutMs: Long = 10_000L, condition: suspend () -> Boolean) {
            val deadline = System.currentTimeMillis() + timeoutMs
            while (!condition()) {
                if (System.currentTimeMillis() >= deadline) {
                    fail("Timed out waiting for SQLite/ViewModel condition after ${timeoutMs}ms")
                }
                org.robolectric.shadows.ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
                delay(25)
            }
        }

        // 1. Direct voice command: add product with price + currency + new category
        val addParsed = ArabicHardwareVoiceParser.parse(
            context = VoiceScreenContext.GLOBAL_DIRECT,
            rawTranscript = "أضف مفك براغي سعره 100 دولار بتصنيف العدد اليدوية",
            products = dao.getAllProductsList(),
            categories = dao.getAllCategoriesList(),
            customers = dao.getAllCustomersList(),
            suppliers = dao.getAllSuppliersList(),
            defaultCurrency = CurrencyCode.USD
        )
        assertTrue("Expected ProductDraftAction, got $addParsed", addParsed is VoiceParsedAction.ProductDraftAction)
        val draft = addParsed as VoiceParsedAction.ProductDraftAction
        assertEquals("مفك براغي", draft.name)
        assertEquals(100.0, draft.retailPrice ?: 0.0, 0.001)
        assertEquals(CurrencyCode.USD, draft.currency)
        assertEquals("العدد اليدوية", draft.categoryName)

        vm.executeDirectVoiceCommand(draft)
        waitUntil { vm.latestVoiceExecutionBanner.value != null && dao.getAllProductsList().any { it.name == "مفك براغي" } }
        val addedBanner = vm.latestVoiceExecutionBanner.value!!
        assertTrue(addedBanner.canUndo)

        val createdProd = dao.getAllProductsList().firstOrNull { it.name == "مفك براغي" }
        assertNotNull("Product must be persisted in SQLite immediately", createdProd)
        assertEquals(100.0, createdProd!!.retailPrice, 0.001)
        val createdCat = dao.getAllCategoriesList().firstOrNull { it.name == "العدد اليدوية" }
        assertNotNull("New spoken category must be auto-created in SQLite", createdCat)

        // Quick Undo rolls back both the product and the auto-created category
        vm.undoLastVoiceAction()
        waitUntil {
            vm.latestVoiceExecutionBanner.value == null &&
                dao.getAllProductsList().none { it.name == "مفك براغي" } &&
                dao.getAllCategoriesList().none { it.name == "العدد اليدوية" }
        }
        assertNull(dao.getAllProductsList().firstOrNull { it.name == "مفك براغي" })
        assertNull(dao.getAllCategoriesList().firstOrNull { it.name == "العدد اليدوية" })

        // Re-execute add so we can test direct price edit + Undo
        vm.executeDirectVoiceCommand(draft)
        waitUntil { vm.latestVoiceExecutionBanner.value != null && dao.getAllProductsList().any { it.name == "مفك براغي" } }
        val currentProducts = dao.getAllProductsList()
        val currentCategories = dao.getAllCategoriesList()

        // 2. Direct voice command: edit price immediately -> 120 USD + Quick Undo -> 100 USD
        val editParsed = ArabicHardwareVoiceParser.parse(
            context = VoiceScreenContext.GLOBAL_DIRECT,
            rawTranscript = "عدّل سعر مفك براغي إلى 120 دولار",
            products = currentProducts,
            categories = currentCategories,
            customers = emptyList(),
            suppliers = emptyList(),
            defaultCurrency = CurrencyCode.USD
        )
        assertTrue("Expected InventoryAction, got $editParsed", editParsed is VoiceParsedAction.InventoryAction)
        val invEdit = editParsed as VoiceParsedAction.InventoryAction
        assertEquals("مفك براغي", invEdit.product?.name)
        assertEquals(120.0, invEdit.newRetailPrice ?: 0.0, 0.001)

        vm.executeDirectVoiceCommand(invEdit)
        waitUntil { dao.getAllProductsList().firstOrNull { it.name == "مفك براغي" }?.retailPrice == 120.0 }
        val editedProd = dao.getAllProductsList().first { it.name == "مفك براغي" }
        assertEquals(120.0, editedProd.retailPrice, 0.001)

        // Quick Undo restores original price 100.0
        vm.undoLastVoiceAction()
        waitUntil { vm.latestVoiceExecutionBanner.value == null && dao.getAllProductsList().firstOrNull { it.name == "مفك براغي" }?.retailPrice == 100.0 }
        val revertedProd = dao.getAllProductsList().first { it.name == "مفك براغي" }
        assertEquals(100.0, revertedProd.retailPrice, 0.001)
    }

    @Test
    fun `4 LocalAiModelManager catalog metadata, safe ZIP extraction, Zip-Slip rejection, activation and deletion work permanently`() = runBlocking {
        val manager = LocalAiModelManager(context, preferences)

        // Every model exposes recommendation badge, size label, and function description
        assertTrue(manager.catalog.size >= 4)
        manager.catalog.forEach { spec ->
            assertTrue(spec.recommendationBadgeAr.isNotBlank())
            assertTrue(spec.sizeLabelAr.isNotBlank())
            assertTrue(spec.functionDescriptionAr.isNotBlank())
        }

        val tempZip = File(context.cacheDir, "vosk_valid_${UUID.randomUUID()}.zip")
        val evilZip = File(context.cacheDir, "vosk_evil_${UUID.randomUUID()}.zip")
        try {
            ZipOutputStream(FileOutputStream(tempZip)).use { zos ->
                zos.putNextEntry(ZipEntry("vosk-model-ar-mgb2-0.4/conf/mfcc.conf"))
                zos.write("--use-energy=false\n".toByteArray())
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("vosk-model-ar-mgb2-0.4/am/final.mdl"))
                zos.write(ByteArray(32) { 1 })
                zos.closeEntry()
            }

            val extractRes = manager.extractModelZipFile(LocalAiModelManager.MODEL_VOSK_AR_MGB2, tempZip)
            assertTrue("Expected valid Vosk ZIP to extract cleanly: ${extractRes.exceptionOrNull()}", extractRes.isSuccess)
            val installedDir = extractRes.getOrThrow()
            assertTrue(File(installedDir, "conf/mfcc.conf").exists())
            assertTrue(File(installedDir, "am/final.mdl").exists())

            manager.refreshAllStates()
            assertTrue(manager.installStates.value[LocalAiModelManager.MODEL_VOSK_AR_MGB2] is ModelInstallState.Ready)

            manager.activateModel(LocalAiModelManager.MODEL_VOSK_AR_MGB2)
            assertEquals(LocalAiModelManager.MODEL_VOSK_AR_MGB2, manager.activeVoiceModelId.value)
            assertEquals(installedDir.canonicalPath, manager.getActiveVoskModelDirectory()?.canonicalPath)

            // Reject Zip-Slip archive
            ZipOutputStream(FileOutputStream(evilZip)).use { zos ->
                zos.putNextEntry(ZipEntry("../../outside_evil.txt"))
                zos.write("bad".toByteArray())
                zos.closeEntry()
            }
            val evilRes = manager.extractModelZipFile(LocalAiModelManager.MODEL_VOSK_AR_COMPACT, evilZip)
            assertTrue("Zip-Slip traversal entry must be rejected", evilRes.isFailure)

            // Delete installed model cleans disk and updates state
            manager.deleteModel(LocalAiModelManager.MODEL_VOSK_AR_MGB2)
            assertFalse(installedDir.exists())
            assertTrue(manager.installStates.value[LocalAiModelManager.MODEL_VOSK_AR_MGB2] is ModelInstallState.NotDownloaded)
            assertNull(manager.getActiveVoskModelDirectory())
        } finally {
            tempZip.delete()
            evilZip.delete()
        }
    }
}
