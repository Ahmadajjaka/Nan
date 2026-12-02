package com.example.domain.model

import com.example.data.local.*
import com.example.ui.viewmodel.StoreDataState
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs

enum class AccountingPeriodMode(val labelAr: String) {
    DAILY("يومي"),
    WEEKLY("أسبوعي"),
    MONTHLY("شهري"),
    YEARLY("سنوي"),
    CUSTOM("فترة مخصصة")
}

enum class MonthlyKpiType(val labelAr: String) {
    TOTAL_SALES("إجمالي المبيعات"),
    TOTAL_PURCHASES("إجمالي المشتريات"),
    GROSS_PROFIT("الأرباح الإجمالية (مجمل الربح)"),
    NET_PROFIT("صافي الربح الحقيقي"),
    OPERATING_EXPENSES("المصاريف التشغيلية"),
    OWNER_WITHDRAWALS("السحوبات الشخصية للمالك"),
    CASH_RECEIVED("إجمالي المقبوضات النقدية"),
    CASH_PAID("إجمالي المدفوعات النقدية"),
    CUSTOMER_RECEIVABLES("ديون الزبائن المستحقة"),
    SUPPLIER_PAYABLES("ديون الموردين المستحقة"),
    CASH_BOX_BALANCE("رصيد الصندوق الحالي"),
    INVENTORY_COST_VALUE("قيمة المخزون بسعر التكلفة"),
    CURRENT_CAPITAL("رأس المال وصافي الحقوق"),
    RETURNS_AND_DISCOUNTS("المرتجعات والخصومات")
}

enum class StockHealthStatus(val labelAr: String) {
    OUT_OF_STOCK("نفد من المخزون"),
    LOW_STOCK("ناقص"),
    REORDER_POINT("حد إعادة الطلب"),
    STAGNANT("راكد"),
    HEALTHY("متوفر")
}

data class AccountingFilter(
    val mode: AccountingPeriodMode = AccountingPeriodMode.MONTHLY,
    val year: Int = Calendar.getInstance().get(Calendar.YEAR),
    val month: Int = Calendar.getInstance().get(Calendar.MONTH) + 1, // 1..12
    val customStartMillis: Long? = null,
    val customEndMillis: Long? = null,
    val compareWithPrevious: Boolean = true
) {
    val monthKey: String
        get() = String.format(Locale.US, "%04d-%02d", year, month.coerceIn(1, 12))
}

data class KpiDrilldownRow(
    val id: String,
    val title: String,
    val subtitle: String,
    val dateText: String,
    val amountUsd: Double,
    val rateSnapshot: Double = 15000.0,
    val isPositive: Boolean = true,
    val invoiceId: String? = null
)

data class SalesBestDayRow(
    val dateKey: String,
    val invoiceCount: Int,
    val netSalesUsd: Double,
    val grossProfitUsd: Double,
    val cashCollectedUsd: Double
)

data class SalesReportSummary(
    val invoiceCount: Int,
    val returnCount: Int,
    val grossSalesUsd: Double,
    val discountsUsd: Double,
    val returnsUsd: Double,
    val netSalesUsd: Double,
    val cashSalesUsd: Double,
    val creditSalesUsd: Double,
    val cashCollectedFromCustomersUsd: Double,
    val cogsUsd: Double,
    val grossProfitUsd: Double,
    val topProducts: List<ProductPerformanceRow>,
    val leastProducts: List<ProductPerformanceRow>,
    val bestDays: List<SalesBestDayRow>,
    val invoices: List<InvoiceEntity>
)

data class SupplierPurchaseRow(
    val supplierId: String,
    val supplierName: String,
    val invoiceCount: Int,
    val totalPurchasedUsd: Double,
    val paidUsd: Double,
    val remainingUsd: Double
)

data class ProductPurchaseRow(
    val productId: String,
    val productName: String,
    val quantityPurchased: Double,
    val totalCostUsd: Double
)

data class PurchasesReportSummary(
    val invoiceCount: Int,
    val returnCount: Int,
    val totalPurchasesUsd: Double,
    val returnsToSuppliersUsd: Double,
    val netPurchasesUsd: Double,
    val cashPurchasesUsd: Double,
    val creditPurchasesUsd: Double,
    val paidToSuppliersUsd: Double,
    val remainingToSuppliersUsd: Double,
    val supplierBreakdown: List<SupplierPurchaseRow>,
    val topPurchasedProducts: List<ProductPurchaseRow>,
    val invoices: List<InvoiceEntity>
)

data class TrueProfitBreakdown(
    val netSalesUsd: Double,
    val cogsUsd: Double,
    val grossProfitUsd: Double,
    val operatingExpensesUsd: Double,
    val operatingNetProfitUsd: Double,
    val stocktakeLossesUsd: Double,
    val realizedNetProfitUsd: Double,
    val unrealizedInventoryProfitUsd: Double,
    val otherCapitalIncomeUsd: Double,
    val returnsTotalUsd: Double,
    val discountsTotalUsd: Double,
    val unsoldInventoryAssetUsd: Double
)

data class EnrichedMoneyOutflowItem(
    val id: String,
    val createdAt: Long,
    val expenseDate: String,
    val title: String,
    val canonicalCategory: String,
    val rawCategory: String,
    val entryType: ExpenseEntryType,
    val amountUsd: Double,
    val originalAmount: Double,
    val originalCurrency: CurrencyCode,
    val rateSnapshot: Double,
    val note: String,
    val recordedByName: String,
    val paymentMethod: String,
    val receiptUri: String
)

data class OutflowCategorySummary(
    val categoryName: String,
    val isWithdrawal: Boolean,
    val count: Int,
    val totalUsd: Double,
    val percentOfTotalOutflows: Double
)

data class WhereMoneyWentReport(
    val items: List<EnrichedMoneyOutflowItem>,
    val categorySummaries: List<OutflowCategorySummary>,
    val totalOperatingExpensesUsd: Double,
    val totalOwnerWithdrawalsUsd: Double,
    val totalOutflowsUsd: Double
)

data class CashStatementReport(
    val openingBalanceUsd: Double,
    val cashSalesReceivedUsd: Double,
    val debtCollectionsUsd: Double,
    val capitalDepositsUsd: Double,
    val purchaseReturnsInUsd: Double,
    val totalInflowsUsd: Double,
    val cashPurchasesPaidUsd: Double,
    val supplierPaymentsOutUsd: Double,
    val operatingExpensesPaidUsd: Double,
    val ownerWithdrawalsPaidUsd: Double,
    val saleReturnsOutUsd: Double,
    val capitalReductionsOutUsd: Double,
    val totalOutflowsUsd: Double,
    val closingBalanceUsd: Double,
    val movements: List<CashMovementEntity>
)

data class StocktakeItemRow(
    val product: ProductEntity,
    val categoryName: String,
    val effectiveUnitCostUsd: Double,
    val retailPriceUsd: Double,
    val wholesalePriceUsd: Double,
    val costValueUsd: Double,
    val retailValueUsd: Double,
    val expectedProfitUsd: Double,
    val wholesaleUnitsEquivalent: Double,
    val healthStatus: StockHealthStatus
)

data class WarehouseStocktakeReport(
    val rows: List<StocktakeItemRow>,
    val totalSkuCount: Int,
    val totalQuantityUnits: Double,
    val totalCostValueUsd: Double,
    val totalRetailValueUsd: Double,
    val expectedProfitUsd: Double,
    val lowStockCount: Int,
    val reorderCount: Int,
    val stagnantCount: Int,
    val outOfStockCount: Int
)

data class CapitalBalanceSheet(
    val openingCapitalUsd: Double,
    val additionalCapitalUsd: Double,
    val capitalReductionsUsd: Double,
    val otherAssetsUsd: Double,
    val cashOnHandUsd: Double,
    val inventoryAtCostUsd: Double,
    val customerReceivablesUsd: Double,
    val totalAssetsUsd: Double,
    val supplierPayablesUsd: Double,
    val retainedEarningsUsd: Double,
    val cumulativeWithdrawalsUsd: Double,
    val netOwnerEquityUsd: Double,
    val accountingEquationGapUsd: Double
)

data class MonthlyChartSeriesPoint(
    val monthKey: String,
    val labelAr: String,
    val salesUsd: Double,
    val purchasesUsd: Double,
    val grossProfitUsd: Double,
    val netProfitUsd: Double,
    val expensesUsd: Double,
    val withdrawalsUsd: Double,
    val cashInUsd: Double,
    val cashOutUsd: Double
)

data class ComprehensiveAccountingSnapshot(
    val filter: AccountingFilter,
    val periodLabelAr: String,
    val previousPeriodLabelAr: String,
    val exchangeRateUsed: Double,
    val totalSalesUsd: Double,
    val totalPurchasesUsd: Double,
    val grossProfitUsd: Double,
    val netProfitUsd: Double,
    val operatingExpensesUsd: Double,
    val ownerWithdrawalsUsd: Double,
    val cashReceivedUsd: Double,
    val cashPaidUsd: Double,
    val customerReceivablesUsd: Double,
    val supplierPayablesUsd: Double,
    val cashBoxBalanceUsd: Double,
    val inventoryCostValueUsd: Double,
    val currentCapitalEquityUsd: Double,
    val returnsAndDiscountsUsd: Double,
    val prevSalesUsd: Double,
    val prevPurchasesUsd: Double,
    val prevGrossProfitUsd: Double,
    val prevNetProfitUsd: Double,
    val prevExpensesUsd: Double,
    val prevWithdrawalsUsd: Double,
    val salesReport: SalesReportSummary,
    val purchasesReport: PurchasesReportSummary,
    val trueProfit: TrueProfitBreakdown,
    val whereMoneyWent: WhereMoneyWentReport,
    val cashStatement: CashStatementReport,
    val stocktake: WarehouseStocktakeReport,
    val capitalSheet: CapitalBalanceSheet,
    val monthlySeries: List<MonthlyChartSeriesPoint>,
    val drilldowns: Map<MonthlyKpiType, List<KpiDrilldownRow>>
)

object ComprehensiveAccountingEngine {

    val CANONICAL_OUTFLOW_CATEGORIES = listOf(
        "سحب شخصي للمالك",
        "رواتب الموظفين",
        "إيجار المحل",
        "كهرباء وماء",
        "نقل وشحن",
        "صيانة",
        "ضيافة",
        "مشتريات تشغيلية",
        "مصاريف أخرى"
    )

    val EXPENSE_ONLY_CATEGORIES = listOf(
        "رواتب الموظفين",
        "إيجار المحل",
        "كهرباء وماء",
        "نقل وشحن",
        "صيانة",
        "ضيافة",
        "مشتريات تشغيلية",
        "مصاريف أخرى"
    )

    fun canonicalizeOutflowCategory(rawCategory: String, entryType: ExpenseEntryType): String {
        if (entryType == ExpenseEntryType.OWNER_WITHDRAWAL) return "سحب شخصي للمالك"
        val clean = rawCategory.trim()
        return when {
            clean.contains("سحب") -> "سحب شخصي للمالك"
            clean.contains("راتب") || clean.contains("رواتب") -> "رواتب الموظفين"
            clean.contains("إيجار") || clean.contains("ايجار") -> "إيجار المحل"
            clean.contains("كهرباء") || clean.contains("ماء") || clean.contains("مياه") -> "كهرباء وماء"
            clean.contains("نقل") || clean.contains("شحن") || clean.contains("مواصلات") -> "نقل وشحن"
            clean.contains("صيانة") || clean.contains("تصليح") -> "صيانة"
            clean.contains("ضيافة") || clean.contains("طعام") -> "ضيافة"
            clean.contains("تشغيل") -> "مشتريات تشغيلية"
            else -> "مصاريف أخرى"
        }
    }

    fun parsePaymentMethodFromNote(note: String): String {
        val match = Regex("\\[الدفع:\\s*([^\\]]+)\\]").find(note)
        return match?.groupValues?.getOrNull(1)?.trim()?.ifBlank { "نقدي" } ?: "نقدي"
    }

    fun computePeriodBounds(filter: AccountingFilter, nowMillis: Long = System.currentTimeMillis()): Pair<Long, Long> {
        val cal = Calendar.getInstance()
        return when (filter.mode) {
            AccountingPeriodMode.DAILY -> {
                cal.timeInMillis = nowMillis
                cal.set(Calendar.HOUR_OF_DAY, 0)
                cal.set(Calendar.MINUTE, 0)
                cal.set(Calendar.SECOND, 0)
                cal.set(Calendar.MILLISECOND, 0)
                val start = cal.timeInMillis
                cal.add(Calendar.DAY_OF_MONTH, 1)
                start to (cal.timeInMillis - 1L)
            }
            AccountingPeriodMode.WEEKLY -> {
                cal.timeInMillis = nowMillis
                cal.set(Calendar.HOUR_OF_DAY, 23)
                cal.set(Calendar.MINUTE, 59)
                cal.set(Calendar.SECOND, 59)
                cal.set(Calendar.MILLISECOND, 999)
                val end = cal.timeInMillis
                cal.add(Calendar.DAY_OF_MONTH, -6)
                cal.set(Calendar.HOUR_OF_DAY, 0)
                cal.set(Calendar.MINUTE, 0)
                cal.set(Calendar.SECOND, 0)
                cal.set(Calendar.MILLISECOND, 0)
                cal.timeInMillis to end
            }
            AccountingPeriodMode.MONTHLY -> {
                cal.clear()
                cal.set(Calendar.YEAR, filter.year)
                cal.set(Calendar.MONTH, (filter.month - 1).coerceIn(0, 11))
                cal.set(Calendar.DAY_OF_MONTH, 1)
                cal.set(Calendar.HOUR_OF_DAY, 0)
                cal.set(Calendar.MINUTE, 0)
                cal.set(Calendar.SECOND, 0)
                cal.set(Calendar.MILLISECOND, 0)
                val start = cal.timeInMillis
                cal.add(Calendar.MONTH, 1)
                start to (cal.timeInMillis - 1L)
            }
            AccountingPeriodMode.YEARLY -> {
                cal.clear()
                cal.set(Calendar.YEAR, filter.year)
                cal.set(Calendar.MONTH, Calendar.JANUARY)
                cal.set(Calendar.DAY_OF_MONTH, 1)
                cal.set(Calendar.HOUR_OF_DAY, 0)
                cal.set(Calendar.MINUTE, 0)
                cal.set(Calendar.SECOND, 0)
                cal.set(Calendar.MILLISECOND, 0)
                val start = cal.timeInMillis
                cal.add(Calendar.YEAR, 1)
                start to (cal.timeInMillis - 1L)
            }
            AccountingPeriodMode.CUSTOM -> {
                val start = filter.customStartMillis ?: (nowMillis - 30L * 24L * 3600L * 1000L)
                val end = filter.customEndMillis ?: nowMillis
                minOf(start, end) to maxOf(start, end)
            }
        }
    }

    fun previousFilterFor(filter: AccountingFilter): AccountingFilter {
        return when (filter.mode) {
            AccountingPeriodMode.MONTHLY -> {
                if (filter.month <= 1) filter.copy(year = filter.year - 1, month = 12)
                else filter.copy(month = filter.month - 1)
            }
            AccountingPeriodMode.YEARLY -> filter.copy(year = filter.year - 1)
            else -> {
                val (s, e) = computePeriodBounds(filter)
                val span = (e - s + 1L).coerceAtLeast(24L * 3600L * 1000L)
                filter.copy(
                    mode = AccountingPeriodMode.CUSTOM,
                    customStartMillis = s - span,
                    customEndMillis = s - 1L
                )
            }
        }
    }

    fun formatPeriodLabelAr(filter: AccountingFilter, numeralStyle: NumeralStyle): String {
        val raw = when (filter.mode) {
            AccountingPeriodMode.DAILY -> "تقرير اليوم (${CurrencyUtils.todayDateKey()})"
            AccountingPeriodMode.WEEKLY -> "تقرير الأسبوع (آخر 7 أيام)"
            AccountingPeriodMode.MONTHLY -> "${arabicMonthName(filter.month)} ${filter.year}"
            AccountingPeriodMode.YEARLY -> "التقرير السنوي ${filter.year}"
            AccountingPeriodMode.CUSTOM -> {
                val (s, e) = computePeriodBounds(filter)
                "من ${CurrencyUtils.todayDateKey(s)} إلى ${CurrencyUtils.todayDateKey(e)}"
            }
        }
        return if (numeralStyle == NumeralStyle.ARABIC) CurrencyUtils.toArabicDigits(raw) else raw
    }

    fun arabicMonthName(month: Int): String = when (month) {
        1 -> "كانون الثاني (يناير)"
        2 -> "شباط (فبراير)"
        3 -> "آذار (مارس)"
        4 -> "نيسان (أبريل)"
        5 -> "أيار (مايو)"
        6 -> "حزيران (يونيو)"
        7 -> "تموز (يوليو)"
        8 -> "آب (أغسطس)"
        9 -> "أيلول (سبتمبر)"
        10 -> "تشرين الأول (أكتوبر)"
        11 -> "تشرين الثاني (نوفمبر)"
        12 -> "كانون الأول (ديسمبر)"
        else -> "شهر $month"
    }

    fun buildSnapshot(
        state: StoreDataState,
        filter: AccountingFilter,
        latestRate: Double,
        nowMillis: Long = System.currentTimeMillis()
    ): ComprehensiveAccountingSnapshot {
        val numeralStyle = NumeralStyle.fromString(state.settings.numeralStyle)
        val (fromMs, toMs) = computePeriodBounds(filter, nowMillis)
        val fromDateKey = CurrencyUtils.todayDateKey(fromMs)
        val toDateKey = CurrencyUtils.todayDateKey(toMs)
        val prevFilter = previousFilterFor(filter)
        val (prevFromMs, prevToMs) = computePeriodBounds(prevFilter, nowMillis - 24L * 3600L * 1000L)
        val prevFromDateKey = CurrencyUtils.todayDateKey(prevFromMs)
        val prevToDateKey = CurrencyUtils.todayDateKey(prevToMs)

        val activeInvoices = state.invoices.filter { !it.deleted && it.status == InvoiceStatus.ACTIVE.name }
        val activeItems = state.allInvoiceItems.filter { !it.deleted }
        val activeExpenses = state.expenses.filter { !it.deleted }
        val activePayments = state.payments.filter { !it.deleted }
        val activeProducts = state.products.filter { !it.deleted }
        val activeCustomers = state.customers.filter { !it.deleted }
        val activeSuppliers = state.suppliers.filter { !it.deleted }
        val activeMovements = state.movements.filter { !it.deleted }
        val activeCapital = state.capitalEntries.filter { !it.deleted }
        val activeCashMovs = state.cashMovements.filter { !it.deleted && it.movementType != "CLOSING_ADJUSTMENT" }
        val membersById = state.members.associateBy { it.id }
        val categoriesById = state.categories.associateBy { it.id }

        fun inPeriodByTimeOrDate(createdAt: Long, dateKey: String, fMs: Long, tMs: Long, fDate: String, tDate: String): Boolean {
            return if (dateKey.length == 10) dateKey in fDate..tDate else createdAt in fMs..tMs
        }

        val periodInvoices = activeInvoices.filter {
            inPeriodByTimeOrDate(it.createdAt, AnalyticsCalculator.invoiceDateKey(it), fromMs, toMs, fromDateKey, toDateKey)
        }
        val periodInvoiceIds = periodInvoices.map { it.id }.toSet()
        val periodItems = activeItems.filter { it.invoiceId in periodInvoiceIds }
        val periodExpenses = activeExpenses.filter {
            inPeriodByTimeOrDate(it.createdAt, it.expenseDate, fromMs, toMs, fromDateKey, toDateKey)
        }
        val periodPayments = activePayments.filter { it.createdAt in fromMs..toMs }
        val periodStocktakeMovs = activeMovements.filter {
            it.movementType == MovementType.STOCKTAKE.name && it.createdAt in fromMs..toMs
        }
        val periodCapital = activeCapital.filter {
            inPeriodByTimeOrDate(it.createdAt, it.entryDate, fromMs, toMs, fromDateKey, toDateKey)
        }

        // Previous period aggregates for MoM comparison
        val prevInvoices = activeInvoices.filter {
            inPeriodByTimeOrDate(it.createdAt, AnalyticsCalculator.invoiceDateKey(it), prevFromMs, prevToMs, prevFromDateKey, prevToDateKey)
        }
        val prevExpenses = activeExpenses.filter {
            inPeriodByTimeOrDate(it.createdAt, it.expenseDate, prevFromMs, prevToMs, prevFromDateKey, prevToDateKey)
        }
        val prevSalesUsd = prevInvoices.filter { it.invoiceType == InvoiceType.SALE.name }.sumOf { it.totalUsd } -
            prevInvoices.filter { it.invoiceType == InvoiceType.SALE_RETURN.name }.sumOf { it.totalUsd }
        val prevPurchasesUsd = prevInvoices.filter { it.invoiceType == InvoiceType.PURCHASE.name }.sumOf { it.totalUsd } -
            prevInvoices.filter { it.invoiceType == InvoiceType.PURCHASE_RETURN.name }.sumOf { it.totalUsd }
        val prevGrossProfitUsd = prevInvoices.filter {
            it.invoiceType == InvoiceType.SALE.name || it.invoiceType == InvoiceType.SALE_RETURN.name
        }.sumOf { it.totalProfitUsd }
        val prevOpExpUsd = prevExpenses.filter { ExpenseEntryType.fromString(it.entryType) == ExpenseEntryType.EXPENSE }.sumOf { it.amountUsd }
        val prevWithdrawalsUsd = prevExpenses.filter { ExpenseEntryType.fromString(it.entryType) == ExpenseEntryType.OWNER_WITHDRAWAL }.sumOf { it.amountUsd }
        val prevNetProfitUsd = prevGrossProfitUsd - prevOpExpUsd

        // 1. Sales Report
        val saleInvoices = periodInvoices.filter { it.invoiceType == InvoiceType.SALE.name }
        val saleReturnInvoices = periodInvoices.filter { it.invoiceType == InvoiceType.SALE_RETURN.name }
        val grossSalesUsd = saleInvoices.sumOf { it.subtotalUsd }
        val saleDiscountsUsd = saleInvoices.sumOf { it.discountUsd } +
            periodItems.filter { item -> saleInvoices.any { it.id == item.invoiceId } }.sumOf { it.discountUsd }
        val saleReturnsUsd = saleReturnInvoices.sumOf { it.totalUsd }
        val netSalesUsd = saleInvoices.sumOf { it.totalUsd } - saleReturnsUsd
        val cashSalesUsd = saleInvoices.sumOf { it.paidUsd }
        val creditSalesUsd = saleInvoices.sumOf { it.remainingUsd }
        val customerDebtCollectionsUsd = periodPayments
            .filter { it.partyType == PartyType.CUSTOMER.name && it.invoiceId.isBlank() }
            .sumOf { it.amountUsd }
        val totalDebtCollectionsUsd = periodPayments
            .filter { it.partyType == PartyType.CUSTOMER.name }
            .sumOf { it.amountUsd }
        val cashCollectedFromCustomersUsd = cashSalesUsd + totalDebtCollectionsUsd

        val itemsByInvoice = periodItems.groupBy { it.invoiceId }
        val saleCogsUsd = saleInvoices.sumOf { inv ->
            itemsByInvoice[inv.id].orEmpty().sumOf { it.unitCostUsdSnapshot * it.quantity }
        } - saleReturnInvoices.sumOf { inv ->
            itemsByInvoice[inv.id].orEmpty().sumOf { it.unitCostUsdSnapshot * it.quantity }
        }
        val grossProfitUsd = (saleInvoices.sumOf { it.totalProfitUsd } + saleReturnInvoices.sumOf { it.totalProfitUsd })

        val productPerf = AnalyticsCalculator.computeProductPerformance(
            products = activeProducts,
            categories = state.categories,
            invoices = periodInvoices,
            invoiceItems = periodItems,
            exchangeRates = state.exchangeRates
        )
        val topProducts = productPerf.sortedByDescending { it.quantitySold }.take(10)
        val leastProducts = productPerf.sortedBy { it.quantitySold }.take(10)
        val bestDays = (saleInvoices + saleReturnInvoices)
            .groupBy { AnalyticsCalculator.invoiceDateKey(it) }
            .map { (day, list) ->
                val dayNet = list.sumOf { if (it.invoiceType == InvoiceType.SALE.name) it.totalUsd else -it.totalUsd }
                val dayProf = list.sumOf { it.totalProfitUsd }
                val dayCash = list.sumOf { if (it.invoiceType == InvoiceType.SALE.name) it.paidUsd else -it.paidUsd }
                SalesBestDayRow(day, list.size, dayNet, dayProf, dayCash)
            }
            .sortedByDescending { it.netSalesUsd }

        val salesReport = SalesReportSummary(
            invoiceCount = saleInvoices.size,
            returnCount = saleReturnInvoices.size,
            grossSalesUsd = grossSalesUsd,
            discountsUsd = saleDiscountsUsd,
            returnsUsd = saleReturnsUsd,
            netSalesUsd = netSalesUsd,
            cashSalesUsd = cashSalesUsd,
            creditSalesUsd = creditSalesUsd,
            cashCollectedFromCustomersUsd = cashCollectedFromCustomersUsd,
            cogsUsd = saleCogsUsd,
            grossProfitUsd = grossProfitUsd,
            topProducts = topProducts,
            leastProducts = leastProducts,
            bestDays = bestDays,
            invoices = (saleInvoices + saleReturnInvoices).sortedByDescending { it.createdAt }
        )

        // 2. Purchases Report
        val purchaseInvoices = periodInvoices.filter { it.invoiceType == InvoiceType.PURCHASE.name }
        val purchaseReturnInvoices = periodInvoices.filter { it.invoiceType == InvoiceType.PURCHASE_RETURN.name }
        val grossPurchasesUsd = purchaseInvoices.sumOf { it.totalUsd }
        val purchaseReturnsUsd = purchaseReturnInvoices.sumOf { it.totalUsd }
        val netPurchasesUsd = grossPurchasesUsd - purchaseReturnsUsd
        val cashPurchasesUsd = purchaseInvoices.sumOf { it.paidUsd }
        val creditPurchasesUsd = purchaseInvoices.sumOf { it.remainingUsd }
        val supplierDebtPaymentsUsd = periodPayments
            .filter { it.partyType == PartyType.SUPPLIER.name }
            .sumOf { it.amountUsd }
        val paidToSuppliersUsd = cashPurchasesUsd + supplierDebtPaymentsUsd
        val remainingToSuppliersUsd = creditPurchasesUsd

        val supplierBreakdown = purchaseInvoices.groupBy { it.partyId.ifBlank { it.partyName } }.map { (key, list) ->
            SupplierPurchaseRow(
                supplierId = list.first().partyId.ifBlank { key },
                supplierName = list.first().partyName.ifBlank { "مورّد نقدي" },
                invoiceCount = list.size,
                totalPurchasedUsd = list.sumOf { it.totalUsd },
                paidUsd = list.sumOf { it.paidUsd },
                remainingUsd = list.sumOf { it.remainingUsd }
            )
        }.sortedByDescending { it.totalPurchasedUsd }

        val purchaseInvIds = purchaseInvoices.map { it.id }.toSet()
        val topPurchasedProducts = periodItems.filter { it.invoiceId in purchaseInvIds }
            .groupBy { it.productId }
            .map { (pid, lines) ->
                ProductPurchaseRow(
                    productId = pid,
                    productName = lines.first().productName,
                    quantityPurchased = lines.sumOf { it.quantity },
                    totalCostUsd = lines.sumOf { it.lineTotalUsd }
                )
            }
            .sortedByDescending { it.totalCostUsd }

        val purchasesReport = PurchasesReportSummary(
            invoiceCount = purchaseInvoices.size,
            returnCount = purchaseReturnInvoices.size,
            totalPurchasesUsd = grossPurchasesUsd,
            returnsToSuppliersUsd = purchaseReturnsUsd,
            netPurchasesUsd = netPurchasesUsd,
            cashPurchasesUsd = cashPurchasesUsd,
            creditPurchasesUsd = creditPurchasesUsd,
            paidToSuppliersUsd = paidToSuppliersUsd,
            remainingToSuppliersUsd = remainingToSuppliersUsd,
            supplierBreakdown = supplierBreakdown,
            topPurchasedProducts = topPurchasedProducts,
            invoices = (purchaseInvoices + purchaseReturnInvoices).sortedByDescending { it.createdAt }
        )

        // 3. Warehouse Stocktake & Valuation
        val stagnantThresholdCutoff = nowMillis - 30L * 24L * 3600L * 1000L
        val stocktakeRows = activeProducts.map { prod ->
            val catName = categoriesById[prod.categoryId]?.name ?: "عامة"
            val effectiveCostUsd = when {
                prod.weightedAvgCostUsd > 0.0 -> prod.weightedAvgCostUsd
                prod.purchasePrice > 0.0 -> CurrencyUtils.toUsd(prod.purchasePrice, CurrencyCode.fromString(prod.purchaseCurrency), latestRate)
                else -> 0.0
            }
            val retailUsd = CurrencyUtils.toUsd(prod.retailPrice, CurrencyCode.fromString(prod.saleCurrency), latestRate)
            val wholesaleUsd = CurrencyUtils.toUsd(prod.wholesalePrice, CurrencyCode.fromString(prod.saleCurrency), latestRate)
            val qty = prod.quantity.coerceAtLeast(0.0)
            val costVal = qty * effectiveCostUsd
            val retailVal = qty * retailUsd
            val expProfit = retailVal - costVal
            val wholesaleEq = if (prod.unitsPerWholesale > 0.0001) qty / prod.unitsPerWholesale else qty
            val status = when {
                qty <= 0.0 -> StockHealthStatus.OUT_OF_STOCK
                qty < prod.minStockAlert -> StockHealthStatus.LOW_STOCK
                qty <= prod.minStockAlert * 1.25 -> StockHealthStatus.REORDER_POINT
                prod.lastSoldAt == 0L || prod.lastSoldAt < stagnantThresholdCutoff -> StockHealthStatus.STAGNANT
                else -> StockHealthStatus.HEALTHY
            }
            StocktakeItemRow(
                product = prod,
                categoryName = catName,
                effectiveUnitCostUsd = effectiveCostUsd,
                retailPriceUsd = retailUsd,
                wholesalePriceUsd = wholesaleUsd,
                costValueUsd = costVal,
                retailValueUsd = retailVal,
                expectedProfitUsd = expProfit,
                wholesaleUnitsEquivalent = wholesaleEq,
                healthStatus = status
            )
        }.sortedByDescending { it.costValueUsd }

        val stocktake = WarehouseStocktakeReport(
            rows = stocktakeRows,
            totalSkuCount = stocktakeRows.size,
            totalQuantityUnits = stocktakeRows.sumOf { it.product.quantity.coerceAtLeast(0.0) },
            totalCostValueUsd = stocktakeRows.sumOf { it.costValueUsd },
            totalRetailValueUsd = stocktakeRows.sumOf { it.retailValueUsd },
            expectedProfitUsd = stocktakeRows.sumOf { it.expectedProfitUsd },
            lowStockCount = stocktakeRows.count { it.healthStatus == StockHealthStatus.LOW_STOCK },
            reorderCount = stocktakeRows.count { it.healthStatus == StockHealthStatus.REORDER_POINT },
            stagnantCount = stocktakeRows.count { it.healthStatus == StockHealthStatus.STAGNANT },
            outOfStockCount = stocktakeRows.count { it.healthStatus == StockHealthStatus.OUT_OF_STOCK }
        )

        // 4. Expenses & Owner Withdrawals ("أين ذهبت الأموال؟")
        val enrichedOutflows = periodExpenses.map { exp ->
            val type = ExpenseEntryType.fromString(exp.entryType)
            val canonical = canonicalizeOutflowCategory(exp.category, type)
            val actor = membersById[exp.createdBy]?.displayName
                ?: if (exp.createdBy == AlMamoDatabase.DEFAULT_LOCAL_ADMIN_ID) state.settings.ownerName else "مستخدم محلي"
            EnrichedMoneyOutflowItem(
                id = exp.id,
                createdAt = exp.createdAt,
                expenseDate = exp.expenseDate,
                title = exp.title,
                canonicalCategory = canonical,
                rawCategory = exp.category,
                entryType = type,
                amountUsd = exp.amountUsd,
                originalAmount = exp.amount,
                originalCurrency = CurrencyCode.fromString(exp.currency),
                rateSnapshot = exp.exchangeRateSnapshot,
                note = exp.note,
                recordedByName = actor,
                paymentMethod = parsePaymentMethodFromNote(exp.note),
                receiptUri = exp.receiptUri
            )
        }.sortedByDescending { it.createdAt }

        val opExpensesUsd = enrichedOutflows.filter { it.entryType == ExpenseEntryType.EXPENSE }.sumOf { it.amountUsd }
        val withdrawalsUsd = enrichedOutflows.filter { it.entryType == ExpenseEntryType.OWNER_WITHDRAWAL }.sumOf { it.amountUsd }
        val totalOutflowsOnlyExp = opExpensesUsd + withdrawalsUsd

        val categorySummaries = CANONICAL_OUTFLOW_CATEGORIES.map { catName ->
            val matching = enrichedOutflows.filter { it.canonicalCategory == catName }
            val sum = matching.sumOf { it.amountUsd }
            val pct = if (totalOutflowsOnlyExp > 0.0001) (sum / totalOutflowsOnlyExp) * 100.0 else 0.0
            OutflowCategorySummary(
                categoryName = catName,
                isWithdrawal = catName == "سحب شخصي للمالك",
                count = matching.size,
                totalUsd = sum,
                percentOfTotalOutflows = pct
            )
        }.filter { it.count > 0 || it.categoryName == "سحب شخصي للمالك" }
            .sortedByDescending { it.totalUsd }

        val whereMoneyWent = WhereMoneyWentReport(
            items = enrichedOutflows,
            categorySummaries = categorySummaries,
            totalOperatingExpensesUsd = opExpensesUsd,
            totalOwnerWithdrawalsUsd = withdrawalsUsd,
            totalOutflowsUsd = totalOutflowsOnlyExp
        )

        // 5. True Profit Breakdown
        val stocktakeLossesUsd = periodStocktakeMovs.filter { it.quantityDelta < 0.0 }
            .sumOf { abs(it.quantityDelta) * it.unitCostUsd }
        val positiveStocktakeAdjustUsd = periodStocktakeMovs.filter { it.quantityDelta > 0.0 }
            .sumOf { it.quantityDelta * it.unitCostUsd }
        val operatingNetProfitUsd = grossProfitUsd - opExpensesUsd
        val realizedNetProfitUsd = operatingNetProfitUsd - stocktakeLossesUsd
        val otherCapitalIncomeUsd = periodCapital.filter { it.entryType == "ADDITION" }.sumOf { it.amountUsd } + positiveStocktakeAdjustUsd

        val trueProfit = TrueProfitBreakdown(
            netSalesUsd = netSalesUsd,
            cogsUsd = saleCogsUsd,
            grossProfitUsd = grossProfitUsd,
            operatingExpensesUsd = opExpensesUsd,
            operatingNetProfitUsd = operatingNetProfitUsd,
            stocktakeLossesUsd = stocktakeLossesUsd,
            realizedNetProfitUsd = realizedNetProfitUsd,
            unrealizedInventoryProfitUsd = stocktake.expectedProfitUsd,
            otherCapitalIncomeUsd = otherCapitalIncomeUsd,
            returnsTotalUsd = saleReturnsUsd + purchaseReturnsUsd,
            discountsTotalUsd = saleDiscountsUsd,
            unsoldInventoryAssetUsd = stocktake.totalCostValueUsd
        )

        // 6. Cash Flow & Box Reconciliation (Strictly prevents double counting!)
        val priorInvoices = activeInvoices.filter { it.createdAt < fromMs }
        val priorPayments = activePayments.filter { it.createdAt < fromMs }
        val priorExpenses = activeExpenses.filter {
            if (it.expenseDate.length == 10) it.expenseDate < fromDateKey else it.createdAt < fromMs
        }
        val priorCapital = activeCapital.filter {
            if (it.entryDate.length == 10) it.entryDate < fromDateKey else it.createdAt < fromMs
        }

        val priorInflows = priorInvoices.filter { it.invoiceType == InvoiceType.SALE.name || it.invoiceType == InvoiceType.PURCHASE_RETURN.name }.sumOf { it.paidUsd } +
            priorPayments.filter { it.partyType == PartyType.CUSTOMER.name }.sumOf { it.amountUsd } +
            priorCapital.filter { it.entryType == "INITIAL_CAPITAL" || it.entryType == "ADDITION" }.sumOf { it.amountUsd }
        val priorOutflows = priorInvoices.filter { it.invoiceType == InvoiceType.PURCHASE.name || it.invoiceType == InvoiceType.SALE_RETURN.name }.sumOf { it.paidUsd } +
            priorPayments.filter { it.partyType == PartyType.SUPPLIER.name }.sumOf { it.amountUsd } +
            priorExpenses.filter { parsePaymentMethodFromNote(it.note) == "نقدي" }.sumOf { it.amountUsd } +
            priorCapital.filter { it.entryType == "REDUCTION" }.sumOf { it.amountUsd }

        val periodCashSalesIn = cashSalesUsd
        val periodPurchaseReturnsIn = purchaseReturnInvoices.sumOf { it.paidUsd }
        val periodDebtCollectionsIn = totalDebtCollectionsUsd
        val periodCapitalDepositsIn = periodCapital.filter { it.entryType == "INITIAL_CAPITAL" || it.entryType == "ADDITION" }.sumOf { it.amountUsd }
        val periodTotalIn = periodCashSalesIn + periodPurchaseReturnsIn + periodDebtCollectionsIn + periodCapitalDepositsIn

        val periodCashPurchasesOut = cashPurchasesUsd
        val periodSupplierPaymentsOut = supplierDebtPaymentsUsd
        val periodExpensesCashOut = enrichedOutflows.filter { it.entryType == ExpenseEntryType.EXPENSE && it.paymentMethod == "نقدي" }.sumOf { it.amountUsd }
        val periodWithdrawalsCashOut = enrichedOutflows.filter { it.entryType == ExpenseEntryType.OWNER_WITHDRAWAL && it.paymentMethod == "نقدي" }.sumOf { it.amountUsd }
        val periodSaleReturnsOut = saleReturnInvoices.sumOf { it.paidUsd }
        val periodCapitalReductionOut = periodCapital.filter { it.entryType == "REDUCTION" }.sumOf { it.amountUsd }
        val periodTotalOut = periodCashPurchasesOut + periodSupplierPaymentsOut + periodExpensesCashOut +
            periodWithdrawalsCashOut + periodSaleReturnsOut + periodCapitalReductionOut

        val openingCashUsd = priorInflows - priorOutflows
        val closingCashUsd = openingCashUsd + periodTotalIn - periodTotalOut

        val periodCashMovs = activeCashMovs.filter {
            inPeriodByTimeOrDate(it.createdAt, it.dateKey, fromMs, toMs, fromDateKey, toDateKey)
        }.sortedByDescending { it.createdAt }

        val cashStatement = CashStatementReport(
            openingBalanceUsd = openingCashUsd,
            cashSalesReceivedUsd = periodCashSalesIn,
            debtCollectionsUsd = periodDebtCollectionsIn,
            capitalDepositsUsd = periodCapitalDepositsIn,
            purchaseReturnsInUsd = periodPurchaseReturnsIn,
            totalInflowsUsd = periodTotalIn,
            cashPurchasesPaidUsd = periodCashPurchasesOut,
            supplierPaymentsOutUsd = periodSupplierPaymentsOut,
            operatingExpensesPaidUsd = periodExpensesCashOut,
            ownerWithdrawalsPaidUsd = periodWithdrawalsCashOut,
            saleReturnsOutUsd = periodSaleReturnsOut,
            capitalReductionsOutUsd = periodCapitalReductionOut,
            totalOutflowsUsd = periodTotalOut,
            closingBalanceUsd = closingCashUsd,
            movements = periodCashMovs
        )

        // 7. Capital & Balance Sheet (cumulative real balances)
        val allCashIn = activeInvoices.filter { it.invoiceType == InvoiceType.SALE.name || it.invoiceType == InvoiceType.PURCHASE_RETURN.name }.sumOf { it.paidUsd } +
            activePayments.filter { it.partyType == PartyType.CUSTOMER.name }.sumOf { it.amountUsd } +
            activeCapital.filter { it.entryType == "INITIAL_CAPITAL" || it.entryType == "ADDITION" }.sumOf { it.amountUsd }
        val allCashOut = activeInvoices.filter { it.invoiceType == InvoiceType.PURCHASE.name || it.invoiceType == InvoiceType.SALE_RETURN.name }.sumOf { it.paidUsd } +
            activePayments.filter { it.partyType == PartyType.SUPPLIER.name }.sumOf { it.amountUsd } +
            activeExpenses.filter { parsePaymentMethodFromNote(it.note) == "نقدي" }.sumOf { it.amountUsd } +
            activeCapital.filter { it.entryType == "REDUCTION" }.sumOf { it.amountUsd }
        val currentCashOnHandUsd = allCashIn - allCashOut

        val receivablesUsd = activeCustomers.sumOf { it.balanceUsd.coerceAtLeast(0.0) }
        val payablesUsd = activeSuppliers.sumOf { it.balanceUsd.coerceAtLeast(0.0) }
        val initialCapitalUsd = activeCapital.filter { it.entryType == "INITIAL_CAPITAL" }.sumOf { it.amountUsd }
        val additionsCapitalUsd = activeCapital.filter { it.entryType == "ADDITION" }.sumOf { it.amountUsd }
        val reductionsCapitalUsd = activeCapital.filter { it.entryType == "REDUCTION" }.sumOf { it.amountUsd }
        val otherAssetsUsd = activeCapital.filter { it.entryType == "OTHER_ASSET" }.sumOf { it.amountUsd }

        val cumulativeGrossProfitUsd = activeInvoices.filter {
            it.invoiceType == InvoiceType.SALE.name || it.invoiceType == InvoiceType.SALE_RETURN.name
        }.sumOf { it.totalProfitUsd }
        val cumulativeExpensesUsd = activeExpenses.filter { ExpenseEntryType.fromString(it.entryType) == ExpenseEntryType.EXPENSE }.sumOf { it.amountUsd }
        val cumulativeLossesUsd = activeMovements.filter { it.movementType == MovementType.STOCKTAKE.name && it.quantityDelta < 0.0 }
            .sumOf { abs(it.quantityDelta) * it.unitCostUsd }
        val retainedEarningsUsd = cumulativeGrossProfitUsd - cumulativeExpensesUsd - cumulativeLossesUsd
        val cumulativeWithdrawalsUsd = activeExpenses.filter { ExpenseEntryType.fromString(it.entryType) == ExpenseEntryType.OWNER_WITHDRAWAL }.sumOf { it.amountUsd }

        val totalAssetsUsd = currentCashOnHandUsd + stocktake.totalCostValueUsd + receivablesUsd + otherAssetsUsd
        val netOwnerEquityUsd = totalAssetsUsd - payablesUsd
        val bookEquityUsd = (initialCapitalUsd + additionsCapitalUsd - reductionsCapitalUsd + otherAssetsUsd + retainedEarningsUsd - cumulativeWithdrawalsUsd)
        val equationGapUsd = netOwnerEquityUsd - bookEquityUsd

        val capitalSheet = CapitalBalanceSheet(
            openingCapitalUsd = initialCapitalUsd,
            additionalCapitalUsd = additionsCapitalUsd,
            capitalReductionsUsd = reductionsCapitalUsd,
            otherAssetsUsd = otherAssetsUsd,
            cashOnHandUsd = currentCashOnHandUsd,
            inventoryAtCostUsd = stocktake.totalCostValueUsd,
            customerReceivablesUsd = receivablesUsd,
            totalAssetsUsd = totalAssetsUsd,
            supplierPayablesUsd = payablesUsd,
            retainedEarningsUsd = retainedEarningsUsd,
            cumulativeWithdrawalsUsd = cumulativeWithdrawalsUsd,
            netOwnerEquityUsd = netOwnerEquityUsd,
            accountingEquationGapUsd = equationGapUsd
        )

        // 8. Multi-Month Chart Series (6 trailing months ending at selected filter month)
        val monthlySeries = buildTrailingSixMonthsSeries(
            anchorYear = filter.year,
            anchorMonth = filter.month,
            activeInvoices = activeInvoices,
            activeExpenses = activeExpenses,
            activePayments = activePayments
        )

        // 9. Drilldowns for all 14 clickable KPIs
        val drilldowns = buildDrilldowns(
            state = state,
            saleInvoices = saleInvoices + saleReturnInvoices,
            purchaseInvoices = purchaseInvoices + purchaseReturnInvoices,
            enrichedOutflows = enrichedOutflows,
            cashStatement = cashStatement,
            activeCustomers = activeCustomers,
            activeSuppliers = activeSuppliers,
            stocktake = stocktake,
            capitalSheet = capitalSheet,
            trueProfit = trueProfit,
            periodCapital = periodCapital,
            periodPayments = periodPayments,
            latestRate = latestRate,
            numeralStyle = numeralStyle
        )

        return ComprehensiveAccountingSnapshot(
            filter = filter,
            periodLabelAr = formatPeriodLabelAr(filter, numeralStyle),
            previousPeriodLabelAr = formatPeriodLabelAr(prevFilter, numeralStyle),
            exchangeRateUsed = latestRate,
            totalSalesUsd = netSalesUsd,
            totalPurchasesUsd = netPurchasesUsd,
            grossProfitUsd = grossProfitUsd,
            netProfitUsd = realizedNetProfitUsd,
            operatingExpensesUsd = opExpensesUsd,
            ownerWithdrawalsUsd = withdrawalsUsd,
            cashReceivedUsd = periodTotalIn,
            cashPaidUsd = periodTotalOut,
            customerReceivablesUsd = receivablesUsd,
            supplierPayablesUsd = payablesUsd,
            cashBoxBalanceUsd = currentCashOnHandUsd,
            inventoryCostValueUsd = stocktake.totalCostValueUsd,
            currentCapitalEquityUsd = netOwnerEquityUsd,
            returnsAndDiscountsUsd = saleReturnsUsd + purchaseReturnsUsd + saleDiscountsUsd,
            prevSalesUsd = prevSalesUsd,
            prevPurchasesUsd = prevPurchasesUsd,
            prevGrossProfitUsd = prevGrossProfitUsd,
            prevNetProfitUsd = prevNetProfitUsd,
            prevExpensesUsd = prevOpExpUsd,
            prevWithdrawalsUsd = prevWithdrawalsUsd,
            salesReport = salesReport,
            purchasesReport = purchasesReport,
            trueProfit = trueProfit,
            whereMoneyWent = whereMoneyWent,
            cashStatement = cashStatement,
            stocktake = stocktake,
            capitalSheet = capitalSheet,
            monthlySeries = monthlySeries,
            drilldowns = drilldowns
        )
    }

    private fun buildTrailingSixMonthsSeries(
        anchorYear: Int,
        anchorMonth: Int,
        activeInvoices: List<InvoiceEntity>,
        activeExpenses: List<ExpenseEntity>,
        activePayments: List<PaymentEntity>
    ): List<MonthlyChartSeriesPoint> {
        val cal = Calendar.getInstance().apply {
            clear()
            set(Calendar.YEAR, anchorYear)
            set(Calendar.MONTH, (anchorMonth - 1).coerceIn(0, 11))
            set(Calendar.DAY_OF_MONTH, 1)
            add(Calendar.MONTH, -5)
        }
        val out = mutableListOf<MonthlyChartSeriesPoint>()
        repeat(6) {
            val y = cal.get(Calendar.YEAR)
            val m = cal.get(Calendar.MONTH) + 1
            val mKey = String.format(Locale.US, "%04d-%02d", y, m)
            val mInvs = activeInvoices.filter { AnalyticsCalculator.invoiceMonthKey(it) == mKey }
            val mSales = mInvs.filter { it.invoiceType == InvoiceType.SALE.name }.sumOf { it.totalUsd } -
                mInvs.filter { it.invoiceType == InvoiceType.SALE_RETURN.name }.sumOf { it.totalUsd }
            val mPurchases = mInvs.filter { it.invoiceType == InvoiceType.PURCHASE.name }.sumOf { it.totalUsd } -
                mInvs.filter { it.invoiceType == InvoiceType.PURCHASE_RETURN.name }.sumOf { it.totalUsd }
            val mGross = mInvs.filter { it.invoiceType == InvoiceType.SALE.name || it.invoiceType == InvoiceType.SALE_RETURN.name }
                .sumOf { it.totalProfitUsd }
            val mExpList = activeExpenses.filter { it.expenseDate.startsWith(mKey) }
            val mExp = mExpList.filter { ExpenseEntryType.fromString(it.entryType) == ExpenseEntryType.EXPENSE }.sumOf { it.amountUsd }
            val mWith = mExpList.filter { ExpenseEntryType.fromString(it.entryType) == ExpenseEntryType.OWNER_WITHDRAWAL }.sumOf { it.amountUsd }
            val mPays = activePayments.filter { CurrencyUtils.monthKey(it.createdAt) == mKey }
            val mCashIn = mInvs.filter { it.invoiceType == InvoiceType.SALE.name || it.invoiceType == InvoiceType.PURCHASE_RETURN.name }.sumOf { it.paidUsd } +
                mPays.filter { it.partyType == PartyType.CUSTOMER.name }.sumOf { it.amountUsd }
            val mCashOut = mInvs.filter { it.invoiceType == InvoiceType.PURCHASE.name || it.invoiceType == InvoiceType.SALE_RETURN.name }.sumOf { it.paidUsd } +
                mPays.filter { it.partyType == PartyType.SUPPLIER.name }.sumOf { it.amountUsd } + mExp + mWith

            out += MonthlyChartSeriesPoint(
                monthKey = mKey,
                labelAr = String.format(Locale.US, "%02d/%02d", m, y % 100),
                salesUsd = mSales,
                purchasesUsd = mPurchases,
                grossProfitUsd = mGross,
                netProfitUsd = mGross - mExp,
                expensesUsd = mExp,
                withdrawalsUsd = mWith,
                cashInUsd = mCashIn,
                cashOutUsd = mCashOut
            )
            cal.add(Calendar.MONTH, 1)
        }
        return out
    }

    private fun buildDrilldowns(
        state: StoreDataState,
        saleInvoices: List<InvoiceEntity>,
        purchaseInvoices: List<InvoiceEntity>,
        enrichedOutflows: List<EnrichedMoneyOutflowItem>,
        cashStatement: CashStatementReport,
        activeCustomers: List<CustomerEntity>,
        activeSuppliers: List<SupplierEntity>,
        stocktake: WarehouseStocktakeReport,
        capitalSheet: CapitalBalanceSheet,
        trueProfit: TrueProfitBreakdown,
        periodCapital: List<CapitalEntryEntity>,
        periodPayments: List<PaymentEntity>,
        latestRate: Double,
        numeralStyle: NumeralStyle
    ): Map<MonthlyKpiType, List<KpiDrilldownRow>> {
        val salesRows = saleInvoices.sortedByDescending { it.createdAt }.map { inv ->
            val isRet = inv.invoiceType == InvoiceType.SALE_RETURN.name
            KpiDrilldownRow(
                id = "sale_${inv.id}",
                title = "${InvoiceType.fromString(inv.invoiceType).labelAr} #${inv.invoiceNumber}",
                subtitle = "${inv.partyName} • ${PaymentMethod.fromString(inv.paymentMethod).labelAr}",
                dateText = CurrencyUtils.formatDateTime(inv.createdAt, numeralStyle),
                amountUsd = if (isRet) -inv.totalUsd else inv.totalUsd,
                rateSnapshot = inv.exchangeRateSnapshot.takeIf { it > 0 } ?: latestRate,
                isPositive = !isRet,
                invoiceId = inv.id
            )
        }

        val purchaseRows = purchaseInvoices.sortedByDescending { it.createdAt }.map { inv ->
            val isRet = inv.invoiceType == InvoiceType.PURCHASE_RETURN.name
            KpiDrilldownRow(
                id = "pur_${inv.id}",
                title = "${InvoiceType.fromString(inv.invoiceType).labelAr} #${inv.invoiceNumber}",
                subtitle = "${inv.partyName} • أصل مخزني (${PaymentMethod.fromString(inv.paymentMethod).labelAr})",
                dateText = CurrencyUtils.formatDateTime(inv.createdAt, numeralStyle),
                amountUsd = if (isRet) -inv.totalUsd else inv.totalUsd,
                rateSnapshot = inv.exchangeRateSnapshot.takeIf { it > 0 } ?: latestRate,
                isPositive = isRet,
                invoiceId = inv.id
            )
        }

        val grossRows = saleInvoices.sortedByDescending { it.createdAt }.map { inv ->
            KpiDrilldownRow(
                id = "gp_${inv.id}",
                title = "ربح فاتورة #${inv.invoiceNumber} (${inv.partyName})",
                subtitle = "صافي البيع: ${CurrencyUtils.formatAmount(inv.totalUsd, CurrencyCode.USD)}",
                dateText = CurrencyUtils.formatDateTime(inv.createdAt, numeralStyle),
                amountUsd = inv.totalProfitUsd,
                rateSnapshot = inv.exchangeRateSnapshot.takeIf { it > 0 } ?: latestRate,
                isPositive = inv.totalProfitUsd >= 0.0,
                invoiceId = inv.id
            )
        }

        val expenseOnlyRows = enrichedOutflows.filter { it.entryType == ExpenseEntryType.EXPENSE }.map { item ->
            KpiDrilldownRow(
                id = "exp_${item.id}",
                title = "${item.title} (${item.canonicalCategory})",
                subtitle = "${item.recordedByName} • ${item.paymentMethod}",
                dateText = item.expenseDate,
                amountUsd = item.amountUsd,
                rateSnapshot = item.rateSnapshot,
                isPositive = false
            )
        }

        val withdrawalRows = enrichedOutflows.filter { it.entryType == ExpenseEntryType.OWNER_WITHDRAWAL }.map { item ->
            KpiDrilldownRow(
                id = "with_${item.id}",
                title = item.title,
                subtitle = "سحب شخصي • ${item.recordedByName} • ${item.paymentMethod}",
                dateText = item.expenseDate,
                amountUsd = item.amountUsd,
                rateSnapshot = item.rateSnapshot,
                isPositive = false
            )
        }

        val netProfitRows = listOf(
            KpiDrilldownRow("np_gross", "مجمل الربح من المبيعات (بعد COGS)", "صافي المبيعات − تكلفة البضاعة المباعة", "الفترة المختارة", trueProfit.grossProfitUsd, latestRate, trueProfit.grossProfitUsd >= 0),
            KpiDrilldownRow("np_exp", "ناقص: المصاريف التشغيلية", "لا تشمل السحوبات الشخصية للمالك", "الفترة المختارة", -trueProfit.operatingExpensesUsd, latestRate, false),
            KpiDrilldownRow("np_loss", "ناقص: خسائر الجرد والتلف", "فروقات الجرد السالبة بتكلفة المتوسط المرجح", "الفترة المختارة", -trueProfit.stocktakeLossesUsd, latestRate, false),
            KpiDrilldownRow("np_unreal", "معلومة: أرباح غير محققة بالمخزون", "فرق قيمة البيع عن التكلفة في المستودع", "الرصيد الحالي", trueProfit.unrealizedInventoryProfitUsd, latestRate, true)
        )

        val cashInRows = buildList {
            saleInvoices.filter { it.invoiceType == InvoiceType.SALE.name && it.paidUsd > 0.0 }.forEach {
                add(KpiDrilldownRow("ci_s_${it.id}", "مبيعات مقبوضة #${it.invoiceNumber}", it.partyName, it.dateKey, it.paidUsd, it.exchangeRateSnapshot, true, it.id))
            }
            periodPayments.filter { it.partyType == PartyType.CUSTOMER.name }.forEach { p ->
                add(KpiDrilldownRow("ci_p_${p.id}", "تحصيل دين زبون: ${p.partyName}", p.note.ifBlank { "دفعة تحصيل" }, CurrencyUtils.todayDateKey(p.createdAt), p.amountUsd, p.exchangeRateSnapshot, true))
            }
            periodCapital.filter { it.entryType == "INITIAL_CAPITAL" || it.entryType == "ADDITION" }.forEach { c ->
                add(KpiDrilldownRow("ci_c_${c.id}", "إيداع رأس مال", c.note, c.entryDate, c.amountUsd, c.exchangeRateSnapshot, true))
            }
        }

        val cashOutRows = buildList {
            purchaseInvoices.filter { it.invoiceType == InvoiceType.PURCHASE.name && it.paidUsd > 0.0 }.forEach {
                add(KpiDrilldownRow("co_p_${it.id}", "مشتريات نقدية #${it.invoiceNumber}", it.partyName, it.dateKey, it.paidUsd, it.exchangeRateSnapshot, false, it.id))
            }
            periodPayments.filter { it.partyType == PartyType.SUPPLIER.name }.forEach { p ->
                add(KpiDrilldownRow("co_sp_${p.id}", "سداد مورد: ${p.partyName}", p.note.ifBlank { "تسديد ذمم" }, CurrencyUtils.todayDateKey(p.createdAt), p.amountUsd, p.exchangeRateSnapshot, false))
            }
            enrichedOutflows.filter { it.paymentMethod == "نقدي" }.forEach { e ->
                add(KpiDrilldownRow("co_e_${e.id}", "${e.title} (${e.canonicalCategory})", e.recordedByName, e.expenseDate, e.amountUsd, e.rateSnapshot, false))
            }
        }

        val recRows = activeCustomers.filter { it.balanceUsd > 0.0001 }.sortedByDescending { it.balanceUsd }.map { c ->
            KpiDrilldownRow("rec_${c.id}", c.name, c.phone.ifBlank { "ذمم مدينة" }, "رصيد حالي", c.balanceUsd, latestRate, true)
        }
        val payRows = activeSuppliers.filter { it.balanceUsd > 0.0001 }.sortedByDescending { it.balanceUsd }.map { s ->
            KpiDrilldownRow("pay_${s.id}", s.name, s.phone.ifBlank { "ذمم دائنة" }, "رصيد حالي", s.balanceUsd, latestRate, false)
        }

        val boxRows = listOf(
            KpiDrilldownRow("box_open", "الرصيد الافتتاحي قبل الفترة", "صافي النقد التراكمي السابق", "بداية الفترة", cashStatement.openingBalanceUsd, latestRate, cashStatement.openingBalanceUsd >= 0),
            KpiDrilldownRow("box_in", "+ إجمالي المقبوضات النقدية", "مبيعات نقدية + تحصيلات + إيداعات", "خلال الفترة", cashStatement.totalInflowsUsd, latestRate, true),
            KpiDrilldownRow("box_out", "- إجمالي المدفوعات النقدية", "مشتريات نقدية + سداد موردين + مصاريف + سحوبات", "خلال الفترة", -cashStatement.totalOutflowsUsd, latestRate, false),
            KpiDrilldownRow("box_close", "= الرصيد الختامي المطابق للصندوق", "الافتتاحي + المقبوضات − المدفوعات", "نهاية الفترة", cashStatement.closingBalanceUsd, latestRate, cashStatement.closingBalanceUsd >= 0)
        )

        val invRows = stocktake.rows.take(60).map { r ->
            KpiDrilldownRow(
                id = "inv_${r.product.id}",
                title = r.product.name,
                subtitle = "${CurrencyUtils.formatQuantity(r.product.quantity, numeralStyle)} ${r.product.unit} • ${r.categoryName}",
                dateText = "تكلفة الوحدة: ${CurrencyUtils.formatAmount(r.effectiveUnitCostUsd, CurrencyCode.USD)}",
                amountUsd = r.costValueUsd,
                rateSnapshot = latestRate,
                isPositive = true
            )
        }

        val capRows = listOf(
            KpiDrilldownRow("cap_cash", "النقدية في الصندوق", "ضمن الأصول المتداولة", "الآن", capitalSheet.cashOnHandUsd, latestRate, capitalSheet.cashOnHandUsd >= 0),
            KpiDrilldownRow("cap_inv", "قيمة البضاعة بالتكلفة", "ضمن الأصول المتداولة", "الآن", capitalSheet.inventoryAtCostUsd, latestRate, true),
            KpiDrilldownRow("cap_rec", "ديون الزبائن (لي)", "ضمن الأصول المتداولة", "الآن", capitalSheet.customerReceivablesUsd, latestRate, true),
            KpiDrilldownRow("cap_other", "أصول أخرى مسجلة", "تجهيزات ومعدات وأصول ثابتة", "الآن", capitalSheet.otherAssetsUsd, latestRate, true),
            KpiDrilldownRow("cap_sup", "ناقص: ديون الموردين (الالتزامات)", "مطلوبات على المتجر", "الآن", -capitalSheet.supplierPayablesUsd, latestRate, false),
            KpiDrilldownRow("cap_eq", "= صافي حقوق المالك (رأس المال الحالي)", "الأصول − الالتزامات", "الآن", capitalSheet.netOwnerEquityUsd, latestRate, capitalSheet.netOwnerEquityUsd >= 0)
        )

        val retDiscRows = (saleInvoices + purchaseInvoices)
            .filter { it.invoiceType.endsWith("_RETURN") || it.discountUsd > 0.0001 }
            .sortedByDescending { it.createdAt }
            .map { inv ->
                val valUsd = if (inv.invoiceType.endsWith("_RETURN")) inv.totalUsd else inv.discountUsd
                KpiDrilldownRow(
                    id = "rd_${inv.id}",
                    title = "${InvoiceType.fromString(inv.invoiceType).labelAr} #${inv.invoiceNumber}",
                    subtitle = "${inv.partyName} • خصم: ${CurrencyUtils.formatAmount(inv.discountUsd, CurrencyCode.USD)}",
                    dateText = inv.dateKey,
                    amountUsd = valUsd,
                    rateSnapshot = inv.exchangeRateSnapshot.takeIf { it > 0 } ?: latestRate,
                    isPositive = false,
                    invoiceId = inv.id
                )
            }

        return mapOf(
            MonthlyKpiType.TOTAL_SALES to salesRows,
            MonthlyKpiType.TOTAL_PURCHASES to purchaseRows,
            MonthlyKpiType.GROSS_PROFIT to grossRows,
            MonthlyKpiType.NET_PROFIT to netProfitRows,
            MonthlyKpiType.OPERATING_EXPENSES to expenseOnlyRows,
            MonthlyKpiType.OWNER_WITHDRAWALS to withdrawalRows,
            MonthlyKpiType.CASH_RECEIVED to cashInRows,
            MonthlyKpiType.CASH_PAID to cashOutRows,
            MonthlyKpiType.CUSTOMER_RECEIVABLES to recRows,
            MonthlyKpiType.SUPPLIER_PAYABLES to payRows,
            MonthlyKpiType.CASH_BOX_BALANCE to boxRows,
            MonthlyKpiType.INVENTORY_COST_VALUE to invRows,
            MonthlyKpiType.CURRENT_CAPITAL to capRows,
            MonthlyKpiType.RETURNS_AND_DISCOUNTS to retDiscRows
        )
    }
}
