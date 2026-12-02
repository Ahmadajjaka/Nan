package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.testing.WorkManagerTestInitHelper
import com.example.data.local.*
import com.example.data.preferences.AppPreferences
import com.example.data.repository.CartLineDraft
import com.example.data.repository.StoreRepository
import com.example.domain.model.*
import com.example.ui.viewmodel.StoreDataState
import com.example.utils.BackupAndArchiveManager
import com.example.utils.ComprehensiveReportExporter
import com.example.utils.JsonImportMode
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
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = AlMamoApp::class)
class ComprehensiveAccountingAndJsonBackupTest {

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
    }

    private fun clearDatabaseFiles(name: String) {
        val dbFile = context.getDatabasePath(name)
        dbFile.delete()
        File(dbFile.absolutePath + "-wal").delete()
        File(dbFile.absolutePath + "-shm").delete()
        File(dbFile.absolutePath + "-journal").delete()
    }

    private suspend fun buildStoreStateFromDb(db: AlMamoDatabase): StoreDataState {
        val dao = db.dao()
        return StoreDataState(
            settings = dao.getSettings() ?: StoreSettingsEntity(),
            categories = dao.getAllCategoriesList(),
            products = dao.getAllProductsList(),
            exchangeRates = dao.getAllExchangeRatesList(),
            customers = dao.getAllCustomersList(),
            suppliers = dao.getAllSuppliersList(),
            invoices = dao.getAllInvoicesList(),
            allInvoiceItems = dao.getAllInvoiceItemsList(),
            movements = dao.getAllStockMovementsList(),
            payments = dao.getAllPaymentsList(),
            debts = dao.getAllDebtsList(),
            expenses = dao.getAllExpensesList(),
            dailySummaries = dao.getAllDailySummariesList(),
            monthlySummaries = dao.getAllMonthlySummariesList(),
            auditLogs = dao.getAllAuditLogsList(),
            members = dao.getAllMembersList(),
            capitalEntries = dao.getAllCapitalEntriesList(),
            cashMovements = dao.getAllCashMovementsList()
        )
    }

    @Test
    fun `1 accounting engine computes true COGS net profit excludes owner withdrawals and keeps unsold inventory as asset`() = runBlocking<Unit> {
        val db = AlMamoDatabase.getInstance(context)
        val dao = db.dao()
        val repo = StoreRepository({ db }, preferences)
        val admin = repo.ensureDefaultLocalAdmin()
        val now = System.currentTimeMillis()
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        val filter = AccountingFilter(
            mode = AccountingPeriodMode.MONTHLY,
            year = cal.get(Calendar.YEAR),
            month = cal.get(Calendar.MONTH) + 1
        )

        // Opening cash capital: $1000 + Other Asset $200 (must NOT inflate cash drawer)
        repo.addCapitalEntry("INITIAL_CAPITAL", 1000.0, CurrencyCode.USD, 15000.0, "رأس مال افتتاحي", admin.id, admin.displayName)
        repo.addCapitalEntry("OTHER_ASSET", 200.0, CurrencyCode.USD, 15000.0, "رفوف ومعدات", admin.id, admin.displayName)

        // Create category & product with 0 opening stock, then buy 10 units @ $10 (cash) and 10 units @ $14 (credit) => weighted avg = $12
        repo.saveCategory("مفكات", "build", admin.id, admin.displayName)
        val catId = dao.getAllCategoriesList().first { it.name == "مفكات" }.id
        val supplier = SupplierEntity(id = "sup_1", name = "مورد الشام", createdAt = now, updatedAt = now)
        repo.saveSupplier(supplier, admin.id, admin.displayName, isNew = true)

        val prod = ProductEntity(
            id = "p_drill",
            name = "مفك كهربائي",
            categoryId = catId,
            purchasePrice = 10.0,
            weightedAvgCostUsd = 10.0,
            retailPrice = 20.0,
            quantity = 0.0,
            createdAt = now,
            updatedAt = now
        )
        repo.saveProduct(prod, admin.id, admin.displayName, isNew = true)

        // Purchase 1: 10 units @ $10 cash = $100 paid
        repo.createInvoice(
            invoiceType = InvoiceType.PURCHASE,
            lines = listOf(CartLineDraft(product = dao.getProductById("p_drill")!!, quantity = 10.0, customUnitPriceUsd = 10.0)),
            partyId = supplier.id,
            partyName = supplier.name,
            paymentMethod = PaymentMethod.CASH,
            invoiceCurrency = CurrencyCode.USD,
            exchangeRateSnapshot = 15000.0,
            invoiceDiscountInCurrency = 0.0,
            paidAmountInCurrency = 100.0,
            dueDate = "",
            notes = "",
            devicePrefix = "A",
            actorUid = admin.id,
            actorName = admin.displayName
        )

        // Purchase 2: 10 units @ $14 on credit = $140 payable -> avg cost = (100+140)/20 = $12.00
        repo.createInvoice(
            invoiceType = InvoiceType.PURCHASE,
            lines = listOf(CartLineDraft(product = dao.getProductById("p_drill")!!, quantity = 10.0, customUnitPriceUsd = 14.0)),
            partyId = supplier.id,
            partyName = supplier.name,
            paymentMethod = PaymentMethod.DEBT,
            invoiceCurrency = CurrencyCode.USD,
            exchangeRateSnapshot = 15000.0,
            invoiceDiscountInCurrency = 0.0,
            paidAmountInCurrency = 0.0,
            dueDate = "",
            notes = "",
            devicePrefix = "A",
            actorUid = admin.id,
            actorName = admin.displayName
        )

        val loadedProd = dao.getProductById("p_drill")!!
        assertEquals(20.0, loadedProd.quantity, 0.001)
        assertEquals(12.0, loadedProd.weightedAvgCostUsd, 0.001)

        // Cash sale of 5 units @ $20 = $100 (COGS = 5 * $12 = $60, Gross Profit = $40)
        // Remaining unsold inventory = 15 units * $12 = $180
        repo.createInvoice(
            invoiceType = InvoiceType.SALE,
            lines = listOf(CartLineDraft(product = loadedProd, quantity = 5.0, customUnitPriceUsd = 20.0)),
            partyId = null,
            partyName = "زبون نقدي",
            paymentMethod = PaymentMethod.CASH,
            invoiceCurrency = CurrencyCode.USD,
            exchangeRateSnapshot = 15000.0,
            invoiceDiscountInCurrency = 0.0,
            paidAmountInCurrency = 100.0,
            dueDate = "",
            notes = "",
            devicePrefix = "A",
            actorUid = admin.id,
            actorName = admin.displayName
        )

        // Credit sale of 2 units @ $20 = $40 (COGS = 2 * $12 = $24, Gross Profit = $16)
        // Remaining unsold inventory = 13 units * $12 = $156
        val customer = CustomerEntity(id = "cust_1", name = "زبون آجل", createdAt = now, updatedAt = now)
        repo.saveCustomer(customer, admin.id, admin.displayName, isNew = true)
        repo.createInvoice(
            invoiceType = InvoiceType.SALE,
            lines = listOf(CartLineDraft(product = dao.getProductById("p_drill")!!, quantity = 2.0, customUnitPriceUsd = 20.0)),
            partyId = customer.id,
            partyName = customer.name,
            paymentMethod = PaymentMethod.DEBT,
            invoiceCurrency = CurrencyCode.USD,
            exchangeRateSnapshot = 15000.0,
            invoiceDiscountInCurrency = 0.0,
            paidAmountInCurrency = 0.0,
            dueDate = "",
            notes = "",
            devicePrefix = "A",
            actorUid = admin.id,
            actorName = admin.displayName
        )

        // Operating expense: Rent $15 (cash) -> reduces Net Profit
        repo.addExpense(
            category = "إيجار المحل",
            title = "إيجار شهر حالي",
            amount = 15.0,
            currency = CurrencyCode.USD,
            exchangeRate = 15000.0,
            receiptUri = "",
            note = "إيصال 1",
            actorUid = admin.id,
            actorName = admin.displayName,
            entryType = ExpenseEntryType.EXPENSE,
            paymentMethod = "نقدي"
        )

        // Owner withdrawal: $50 (cash) -> MUST NOT reduce Net Profit, must reduce cash box & equity
        repo.addExpense(
            category = "سحب شخصي للمالك",
            title = "سحب شخصي للمنزل",
            amount = 50.0,
            currency = CurrencyCode.USD,
            exchangeRate = 15000.0,
            receiptUri = "",
            note = "",
            actorUid = admin.id,
            actorName = admin.displayName,
            entryType = ExpenseEntryType.OWNER_WITHDRAWAL,
            paymentMethod = "نقدي"
        )

        // Closing adjustment record must NOT double-count physical cash
        repo.closeDailyCashDrawer(CurrencyUtils.todayDateKey(now), 1000.0, 935.0, admin.id, admin.displayName)

        val state = buildStoreStateFromDb(db)
        val snap = ComprehensiveAccountingEngine.buildSnapshot(state, filter, 15000.0, now)

        assertEquals(140.0, snap.totalSalesUsd, 0.01) // $100 cash + $40 credit
        assertEquals(240.0, snap.totalPurchasesUsd, 0.01) // $100 + $140
        assertEquals(84.0, snap.trueProfit.cogsUsd, 0.01) // (5+2)*12
        assertEquals(56.0, snap.grossProfitUsd, 0.01) // 140 - 84
        assertEquals(15.0, snap.operatingExpensesUsd, 0.01)
        assertEquals(50.0, snap.ownerWithdrawalsUsd, 0.01)
        // Net Profit = 56 - 15 = $41 (owner withdrawal $50 NOT subtracted!)
        assertEquals(41.0, snap.netProfitUsd, 0.01)

        // Cash Box: +1000 capital -100 purchase +100 cash sale -15 expense -50 withdrawal = $935 (CLOSING_ADJUSTMENT excluded!)
        assertEquals(935.0, snap.cashBoxBalanceUsd, 0.01)
        // Unsold inventory at cost = 13 * $12 = $156
        assertEquals(156.0, snap.inventoryCostValueUsd, 0.01)
        assertEquals(40.0, snap.customerReceivablesUsd, 0.01)
        assertEquals(140.0, snap.supplierPayablesUsd, 0.01)
        assertEquals(200.0, snap.capitalSheet.otherAssetsUsd, 0.01)

        // Balance sheet: Assets = 935 + 156 + 40 + 200 = 1331; Liabilities = 140; Net Equity = 1191
        assertEquals(1331.0, snap.capitalSheet.totalAssetsUsd, 0.01)
        assertEquals(140.0, snap.capitalSheet.supplierPayablesUsd, 0.01)
        assertEquals(1191.0, snap.capitalSheet.netOwnerEquityUsd, 0.01)

        // Offline Local SQLite MAMO AI Analyzer answers grounded on snapshot
        val profitAnswer = LocalMamoAiAnalyzer.answerQuestion("كم ربحت فعلياً؟", snap, CurrencyCode.USD, NumeralStyle.LATIN)
        val profitText = profitAnswer.headline + " " + profitAnswer.highlightValueText + " " + profitAnswer.bodyLines.joinToString(" ")
        assertTrue("AI profit answer must contain real net profit 41: $profitText", profitText.contains("41"))
        val equityAnswer = LocalMamoAiAnalyzer.answerQuestion("ما صافي أموالي الحالية؟", snap, CurrencyCode.USD, NumeralStyle.LATIN)
        val equityText = equityAnswer.headline + " " + equityAnswer.highlightValueText + " " + equityAnswer.bodyLines.joinToString(" ")
        assertTrue("AI equity answer must mention cash box 935: $equityText", equityText.contains("935"))
    }

    @Test
    fun `2 physical stocktake batch commit updates quantities atomically and creates STOCKTAKE movements`() = runBlocking<Unit> {
        val db = AlMamoDatabase.getInstance(context)
        val dao = db.dao()
        val repo = StoreRepository({ db }, preferences)
        val admin = repo.ensureDefaultLocalAdmin()
        val now = System.currentTimeMillis()

        repo.saveCategory("أقفال", "lock", admin.id, admin.displayName)
        val catId = dao.getAllCategoriesList().first { it.name == "أقفال" }.id
        val p1 = ProductEntity(
            id = "p_lock",
            name = "قفل نحاس",
            categoryId = catId,
            purchasePrice = 5.0,
            weightedAvgCostUsd = 5.0,
            retailPrice = 8.0,
            quantity = 10.0,
            createdAt = now,
            updatedAt = now
        )
        repo.saveProduct(p1, admin.id, admin.displayName, isNew = true)

        val updatedCount = repo.commitPhysicalStocktakeBatch(
            adjustments = listOf("p_lock" to 7.0),
            note = "جرد المستودع الشهري",
            actorUid = admin.id,
            actorName = admin.displayName
        )

        assertEquals(1, updatedCount)
        assertEquals(7.0, dao.getProductById("p_lock")!!.quantity, 0.001)
        val stocktakeMovements = dao.getAllStockMovementsList().filter { it.productId == "p_lock" && it.movementType == "STOCKTAKE" }
        assertEquals(1, stocktakeMovements.size)
        assertEquals(-3.0, stocktakeMovements.first().quantityDelta, 0.001)
        assertEquals(3, AlMamoDatabase.SCHEMA_VERSION)
    }

    @Test
    fun `3 json database export inspect and import supports both MERGE_UPSERT and FULL_REPLACE with safety backup`() = runBlocking<Unit> {
        val db = AlMamoDatabase.getInstance(context)
        val dao = db.dao()
        val repo = StoreRepository({ db }, preferences)
        val admin = repo.ensureDefaultLocalAdmin()
        val backupManager = BackupAndArchiveManager(context, { db }, preferences)
        val now = System.currentTimeMillis()

        repo.saveCategory("مفاتيح", "build", admin.id, admin.displayName)
        val catId = dao.getAllCategoriesList().first { it.name == "مفاتيح" }.id
        repo.saveProduct(
            ProductEntity(
                id = "prod_json_1",
                name = "مفتاح إنكليزي 10",
                categoryId = catId,
                purchasePrice = 4.0,
                weightedAvgCostUsd = 4.0,
                retailPrice = 7.0,
                quantity = 15.0,
                createdAt = now,
                updatedAt = now
            ),
            actorUid = admin.id,
            actorName = admin.displayName,
            isNew = true
        )
        repo.addExpense("إيجار المحل", "إيجار تجريبي", 25.0, CurrencyCode.USD, 15000.0, "", "", admin.id, admin.displayName)

        val exportedFile = backupManager.createLocalBackupFile("test_export")
        assertTrue(exportedFile.exists())
        val rawJson = exportedFile.readText(Charsets.UTF_8)

        val previewRes = backupManager.inspectJsonBackupText(rawJson, exportedFile.name)
        assertTrue(previewRes.isSuccess)
        val preview = previewRes.getOrThrow()
        assertEquals(1, preview.productCount)
        assertEquals(1, preview.expenseCount)

        // Add another product locally after export
        repo.saveProduct(
            ProductEntity(
                id = "prod_json_2",
                name = "مفتاح شق 14",
                categoryId = catId,
                purchasePrice = 2.0,
                weightedAvgCostUsd = 2.0,
                retailPrice = 4.0,
                quantity = 9.0,
                createdAt = now,
                updatedAt = now
            ),
            actorUid = admin.id,
            actorName = admin.displayName,
            isNew = true
        )
        assertEquals(2, dao.getAllProductsList().size)

        // 1) MERGE_UPSERT must keep prod_json_2 while restoring prod_json_1 and create safety backup
        val mergeRes = backupManager.importJsonBackupText(rawJson, JsonImportMode.MERGE_UPSERT).getOrThrow()
        assertTrue(mergeRes.safetyBackupFile.exists())
        assertEquals(JsonImportMode.MERGE_UPSERT, mergeRes.mode)
        assertEquals(2, dao.getAllProductsList().size)

        // 2) FULL_REPLACE must replace DB tables cleanly with only exported prod_json_1
        val replaceRes = backupManager.importJsonBackupText(rawJson, JsonImportMode.FULL_REPLACE).getOrThrow()
        assertTrue(replaceRes.safetyBackupFile.exists())
        assertEquals(JsonImportMode.FULL_REPLACE, replaceRes.mode)
        val remainingProducts = dao.getAllProductsList()
        assertEquals(1, remainingProducts.size)
        assertEquals("prod_json_1", remainingProducts.first().id)

        exportedFile.delete()
        mergeRes.safetyBackupFile.delete()
        replaceRes.safetyBackupFile.delete()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `4 exporter renders A4 monthly stocktake and charts pages exports UTF8 BOM CSVs and manages monthly archives`() = runBlocking<Unit> {
        val db = AlMamoDatabase.getInstance(context)
        val repo = StoreRepository({ db }, preferences)
        val admin = repo.ensureDefaultLocalAdmin()
        val now = System.currentTimeMillis()
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        val filter = AccountingFilter(
            mode = AccountingPeriodMode.MONTHLY,
            year = cal.get(Calendar.YEAR),
            month = cal.get(Calendar.MONTH) + 1
        )
        repo.addExpense("إيجار المحل", "إيجار شهري", 30.0, CurrencyCode.USD, 15000.0, "", "", admin.id, admin.displayName)
        val state = buildStoreStateFromDb(db)
        val snap = ComprehensiveAccountingEngine.buildSnapshot(state, filter, 15000.0, now)
        val exporter = ComprehensiveReportExporter(context)

        val bitmaps = mutableListOf<Bitmap>()
        try {
            val monthlyPages = exporter.renderMonthlyReportPages(
                snapshot = snap,
                settings = state.settings,
                primaryCurrency = CurrencyCode.USD,
                numeralStyle = NumeralStyle.LATIN,
                onStartPage = { _, w, h ->
                    Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { bitmaps += it }.let(::Canvas)
                },
                onFinishPage = {}
            )
            assertTrue(monthlyPages >= 1)
            val firstPage = bitmaps.first()
            assertEquals(595, firstPage.width)
            assertEquals(842, firstPage.height)
            // Verify gold banner stripe (#D4AF37) at y=115 is actually drawn
            assertEquals(Color.parseColor("#D4AF37"), firstPage.getPixel(297, 115))

            val stockPages = exporter.renderStocktakePages(
                snapshot = snap,
                settings = state.settings,
                primaryCurrency = CurrencyCode.USD,
                numeralStyle = NumeralStyle.LATIN,
                filterLabel = "الكل",
                onStartPage = { _, w, h ->
                    Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { bitmaps += it }.let(::Canvas)
                },
                onFinishPage = {}
            )
            assertTrue(stockPages >= 1)

            val chartPages = exporter.renderChartsPages(
                snapshot = snap,
                settings = state.settings,
                primaryCurrency = CurrencyCode.USD,
                numeralStyle = NumeralStyle.LATIN,
                onStartPage = { _, w, h ->
                    Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { bitmaps += it }.let(::Canvas)
                },
                onFinishPage = {}
            )
            assertEquals(2, chartPages)
        } finally {
            bitmaps.forEach { it.recycle() }
        }

        val summaryCsv = exporter.exportMonthlySummaryCsv(snap, CurrencyCode.USD)
        val outflowsCsv = exporter.exportOutflowsCsv(snap)
        val spCsv = exporter.exportSalesAndPurchasesCsv(snap)
        val stockCsv = exporter.exportStocktakeCsv(snap)

        assertTrue(summaryCsv.exists() && summaryCsv.readText(Charsets.UTF_8).startsWith("\uFEFF"))
        assertTrue(outflowsCsv.exists() && outflowsCsv.readText(Charsets.UTF_8).startsWith("\uFEFF"))
        assertTrue(spCsv.exists() && spCsv.readText(Charsets.UTF_8).startsWith("\uFEFF"))
        assertTrue(stockCsv.exists() && stockCsv.readText(Charsets.UTF_8).startsWith("\uFEFF"))

        val archived = exporter.saveMonthlyArchiveCopy(
            snapshot = snap,
            settings = state.settings,
            primaryCurrency = CurrencyCode.USD,
            numeralStyle = NumeralStyle.LATIN,
            customPdfWriter = { outFile ->
                outFile.writeBytes("%PDF-1.4\n%%EOF\n".toByteArray(Charsets.US_ASCII))
            }
        )
        assertTrue(File(archived.filePath).exists())
        assertTrue(exporter.listMonthlyArchives().any { it.filePath == archived.filePath })
        assertTrue(exporter.deleteMonthlyArchive(archived.filePath))

        summaryCsv.delete()
        outflowsCsv.delete()
        spCsv.delete()
        stockCsv.delete()
    }
}
