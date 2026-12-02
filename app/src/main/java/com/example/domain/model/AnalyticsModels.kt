package com.example.domain.model

import com.example.data.local.*

data class DashboardMetrics(
    val todaySalesUsd: Double = 0.0,
    val yesterdaySalesUsd: Double = 0.0,
    val todayProfitUsd: Double = 0.0,
    val todayProfitPercent: Double = 0.0,
    val yesterdayProfitUsd: Double = 0.0,
    val weeklySalesUsd: Double = 0.0,
    val weeklyProfitUsd: Double = 0.0,
    val weeklyProfitPercent: Double = 0.0,
    val monthSalesUsd: Double = 0.0,
    val monthProfitUsd: Double = 0.0,
    val monthProfitPercent: Double = 0.0,
    val prevMonthProfitUsd: Double = 0.0,
    val todayExpensesUsd: Double = 0.0,
    val monthExpensesUsd: Double = 0.0,
    val todayWithdrawalsUsd: Double = 0.0,
    val monthWithdrawalsUsd: Double = 0.0,
    val receivablesTotalUsd: Double = 0.0,
    val payablesTotalUsd: Double = 0.0,
    val isTodayRateSet: Boolean = false,
    val latestRateSypPerUsd: Double = 15000.0
)

data class ProductPerformanceRow(
    val productId: String,
    val productName: String,
    val categoryName: String,
    val quantitySold: Double,
    val revenueUsd: Double,
    val revenueSyp: Double = 0.0,
    val costUsd: Double,
    val costSyp: Double = 0.0,
    val profitUsd: Double,
    val profitSyp: Double = 0.0
)

data class WorkerPerformanceRow(
    val workerUid: String,
    val workerName: String,
    val invoiceCount: Int,
    val totalSalesUsd: Double,
    val totalSalesSyp: Double = 0.0,
    val totalCostUsd: Double = 0.0,
    val totalCostSyp: Double = 0.0,
    val totalProfitUsd: Double = 0.0,
    val totalProfitSyp: Double = 0.0
)

data class PeriodFinancialSummary(
    val revenueUsd: Double = 0.0,
    val revenueSyp: Double = 0.0,
    val costUsd: Double = 0.0,
    val costSyp: Double = 0.0,
    val profitUsd: Double = 0.0,
    val profitSyp: Double = 0.0,
    val invoiceCount: Int = 0
)

data class InvoiceProfitBreakdown(
    val revenueUsd: Double,
    val revenueSyp: Double,
    val costUsd: Double,
    val costSyp: Double,
    val profitUsd: Double,
    val profitSyp: Double,
    val isolatedRateSypPerUsd: Double
)

data class ChartPoint(
    val label: String,
    val salesUsd: Double,
    val profitUsd: Double
)

object AnalyticsCalculator {

    fun invoiceDateKey(inv: InvoiceEntity): String =
        inv.dateKey.ifBlank { CurrencyUtils.todayDateKey(inv.createdAt) }

    fun invoiceMonthKey(inv: InvoiceEntity): String =
        inv.monthKey.ifBlank { CurrencyUtils.monthKey(inv.createdAt) }

    fun resolveRateForDate(
        dateKey: String,
        exchangeRates: List<ExchangeRateEntity>,
        fallbackRate: Double = 15000.0
    ): Double {
        if (dateKey.isNotBlank()) {
            val exact = exchangeRates.firstOrNull { !it.deleted && it.rateDate == dateKey && it.rateSypPerUsd > 0.0 }
            if (exact != null) return exact.rateSypPerUsd
            val prior = exchangeRates
                .filter { !it.deleted && it.rateDate <= dateKey && it.rateSypPerUsd > 0.0 }
                .maxByOrNull { it.rateDate }
            if (prior != null) return prior.rateSypPerUsd
        }
        return exchangeRates.firstOrNull { !it.deleted && it.rateSypPerUsd > 0.0 }?.rateSypPerUsd
            ?: fallbackRate.takeIf { it > 0.0 }
            ?: 15000.0
    }

    fun resolveIsolatedRate(
        invoice: InvoiceEntity,
        exchangeRates: List<ExchangeRateEntity>,
        fallbackRate: Double = 15000.0
    ): Double {
        if (invoice.exchangeRateSnapshot > 0.0) return invoice.exchangeRateSnapshot
        return resolveRateForDate(invoiceDateKey(invoice), exchangeRates, fallbackRate)
    }

    fun computeInvoiceBreakdown(
        invoice: InvoiceEntity,
        items: List<InvoiceItemEntity>,
        exchangeRates: List<ExchangeRateEntity> = emptyList(),
        fallbackRate: Double = 15000.0
    ): InvoiceProfitBreakdown {
        val rate = resolveIsolatedRate(invoice, exchangeRates, fallbackRate)
        val invItems = items.filter { it.invoiceId == invoice.id && !it.deleted }
        val sign = if (invoice.invoiceType == InvoiceType.SALE_RETURN.name) -1.0 else 1.0
        val rawCostUsd = invItems.sumOf { it.unitCostUsdSnapshot * it.quantity }
        val costUsd = if (invoice.invoiceType == InvoiceType.PURCHASE.name) {
            invoice.totalUsd
        } else {
            rawCostUsd * sign
        }
        val revUsd = invoice.totalUsd * sign
        val profUsd = if (invoice.invoiceType == InvoiceType.SALE.name || invoice.invoiceType == InvoiceType.SALE_RETURN.name) {
            invoice.totalProfitUsd
        } else {
            0.0
        }
        return InvoiceProfitBreakdown(
            revenueUsd = revUsd,
            revenueSyp = revUsd * rate,
            costUsd = costUsd,
            costSyp = costUsd * rate,
            profitUsd = profUsd,
            profitSyp = profUsd * rate,
            isolatedRateSypPerUsd = rate
        )
    }

    fun computeDashboardMetrics(
        dailySummaries: List<DailySummaryEntity>,
        monthlySummaries: List<MonthlySummaryEntity>,
        customers: List<CustomerEntity>,
        suppliers: List<SupplierEntity>,
        exchangeRates: List<ExchangeRateEntity>,
        invoices: List<InvoiceEntity>,
        invoiceItems: List<InvoiceItemEntity>,
        expenses: List<ExpenseEntity> = emptyList(),
        nowMillis: Long = System.currentTimeMillis()
    ): DashboardMetrics {
        val todayKey = CurrencyUtils.todayDateKey(nowMillis)
        val yesterdayKey = CurrencyUtils.todayDateKey(nowMillis - 24L * 3600L * 1000L)
        val weekDateKeys = (0 until 7).map { offset ->
            CurrencyUtils.todayDateKey(nowMillis - offset.toLong() * 24L * 3600L * 1000L)
        }.toSet()
        val monthKey = CurrencyUtils.monthKey(nowMillis)
        val prevMonthMillis = nowMillis - 30L * 24L * 3600L * 1000L
        val prevMonthKey = CurrencyUtils.monthKey(prevMonthMillis)

        val todaySum = dailySummaries.firstOrNull { it.dateKey == todayKey }
        val yestSum = dailySummaries.firstOrNull { it.dateKey == yesterdayKey }
        val monthSum = monthlySummaries.firstOrNull { it.monthKey == monthKey }
        val prevMonthSum = monthlySummaries.firstOrNull { it.monthKey == prevMonthKey }

        val activeInvoices = invoices.filter { it.status == InvoiceStatus.ACTIVE.name && !it.deleted }
        val activeExpenses = expenses.filter { !it.deleted }

        val todaySaleInvoices = activeInvoices.filter {
            it.invoiceType == InvoiceType.SALE.name && invoiceDateKey(it) == todayKey
        }
        val todayReturnInvoices = activeInvoices.filter {
            it.invoiceType == InvoiceType.SALE_RETURN.name && invoiceDateKey(it) == todayKey
        }
        val yestSaleInvoices = activeInvoices.filter {
            it.invoiceType == InvoiceType.SALE.name && invoiceDateKey(it) == yesterdayKey
        }
        val yestReturnInvoices = activeInvoices.filter {
            it.invoiceType == InvoiceType.SALE_RETURN.name && invoiceDateKey(it) == yesterdayKey
        }
        val weeklySaleInvoices = activeInvoices.filter {
            it.invoiceType == InvoiceType.SALE.name && invoiceDateKey(it) in weekDateKeys
        }
        val weeklyReturnInvoices = activeInvoices.filter {
            it.invoiceType == InvoiceType.SALE_RETURN.name && invoiceDateKey(it) in weekDateKeys
        }
        val monthSaleInvoices = activeInvoices.filter {
            it.invoiceType == InvoiceType.SALE.name && invoiceMonthKey(it) == monthKey
        }
        val monthReturnInvoices = activeInvoices.filter {
            it.invoiceType == InvoiceType.SALE_RETURN.name && invoiceMonthKey(it) == monthKey
        }

        val activeSaleIdsToday = todaySaleInvoices.map { it.id }.toSet()
        val activeSaleIdsWeek = weeklySaleInvoices.map { it.id }.toSet()
        val activeSaleIdsMonth = monthSaleInvoices.map { it.id }.toSet()

        val todayCostUsd = invoiceItems.filter { it.invoiceId in activeSaleIdsToday }
            .sumOf { it.unitCostUsdSnapshot * it.quantity }
        val weeklyCostUsd = invoiceItems.filter { it.invoiceId in activeSaleIdsWeek }
            .sumOf { it.unitCostUsdSnapshot * it.quantity }
        val monthCostUsd = invoiceItems.filter { it.invoiceId in activeSaleIdsMonth }
            .sumOf { it.unitCostUsdSnapshot * it.quantity }

        val todaySalesFromInvoices = todaySaleInvoices.sumOf { it.totalUsd } - todayReturnInvoices.sumOf { it.totalUsd }
        val yestSalesFromInvoices = yestSaleInvoices.sumOf { it.totalUsd } - yestReturnInvoices.sumOf { it.totalUsd }
        val weeklySalesFromInvoices = weeklySaleInvoices.sumOf { it.totalUsd } - weeklyReturnInvoices.sumOf { it.totalUsd }
        val monthSalesFromInvoices = monthSaleInvoices.sumOf { it.totalUsd } - monthReturnInvoices.sumOf { it.totalUsd }

        val todayGrossFromInvoices = todaySaleInvoices.sumOf { it.totalProfitUsd } + todayReturnInvoices.sumOf { it.totalProfitUsd }
        val yestGrossFromInvoices = yestSaleInvoices.sumOf { it.totalProfitUsd } + yestReturnInvoices.sumOf { it.totalProfitUsd }
        val weeklyGrossFromInvoices = weeklySaleInvoices.sumOf { it.totalProfitUsd } + weeklyReturnInvoices.sumOf { it.totalProfitUsd }
        val monthGrossFromInvoices = monthSaleInvoices.sumOf { it.totalProfitUsd } + monthReturnInvoices.sumOf { it.totalProfitUsd }

        val todaySales = if (todaySaleInvoices.isNotEmpty() || todayReturnInvoices.isNotEmpty()) todaySalesFromInvoices else (todaySum?.salesUsd ?: 0.0)
        val yestSales = if (yestSaleInvoices.isNotEmpty() || yestReturnInvoices.isNotEmpty()) yestSalesFromInvoices else (yestSum?.salesUsd ?: 0.0)
        val weeklySales = if (weeklySaleInvoices.isNotEmpty() || weeklyReturnInvoices.isNotEmpty()) {
            weeklySalesFromInvoices
        } else {
            dailySummaries.filter { it.dateKey in weekDateKeys }.sumOf { it.salesUsd }
        }
        val monthSales = if (monthSaleInvoices.isNotEmpty() || monthReturnInvoices.isNotEmpty()) monthSalesFromInvoices else (monthSum?.salesUsd ?: 0.0)

        val todayOperatingExpenses = activeExpenses.filter {
            it.expenseDate == todayKey && ExpenseEntryType.fromString(it.entryType) == ExpenseEntryType.EXPENSE
        }.sumOf { it.amountUsd }
        val weeklyOperatingExpenses = activeExpenses.filter {
            it.expenseDate in weekDateKeys && ExpenseEntryType.fromString(it.entryType) == ExpenseEntryType.EXPENSE
        }.sumOf { it.amountUsd }
        val monthOperatingExpenses = activeExpenses.filter {
            it.expenseDate.startsWith(monthKey) && ExpenseEntryType.fromString(it.entryType) == ExpenseEntryType.EXPENSE
        }.sumOf { it.amountUsd }

        val todayExpenses = if (activeExpenses.isNotEmpty()) todayOperatingExpenses else (todaySum?.expensesUsd ?: 0.0)
        val weeklyExpenses = if (activeExpenses.isNotEmpty()) {
            weeklyOperatingExpenses
        } else {
            dailySummaries.filter { it.dateKey in weekDateKeys }.sumOf { it.expensesUsd }
        }
        val monthExpenses = if (activeExpenses.isNotEmpty()) monthOperatingExpenses else (monthSum?.expensesUsd ?: 0.0)

        val todayWithdrawals = if (activeExpenses.isNotEmpty()) {
            activeExpenses.filter {
                it.expenseDate == todayKey && ExpenseEntryType.fromString(it.entryType) == ExpenseEntryType.OWNER_WITHDRAWAL
            }.sumOf { it.amountUsd }
        } else {
            todaySum?.withdrawalsUsd ?: 0.0
        }
        val monthWithdrawals = if (activeExpenses.isNotEmpty()) {
            activeExpenses.filter {
                it.expenseDate.startsWith(monthKey) && ExpenseEntryType.fromString(it.entryType) == ExpenseEntryType.OWNER_WITHDRAWAL
            }.sumOf { it.amountUsd }
        } else {
            monthSum?.withdrawalsUsd ?: 0.0
        }

        val todayProfit = if (todaySaleInvoices.isNotEmpty() || todayReturnInvoices.isNotEmpty()) {
            todayGrossFromInvoices - todayExpenses
        } else {
            todaySum?.netProfitUsd ?: 0.0
        }
        val yestProfit = if (yestSaleInvoices.isNotEmpty() || yestReturnInvoices.isNotEmpty()) {
            yestGrossFromInvoices - (yestSum?.expensesUsd ?: 0.0)
        } else {
            yestSum?.netProfitUsd ?: 0.0
        }
        val weeklyProfit = if (weeklySaleInvoices.isNotEmpty() || weeklyReturnInvoices.isNotEmpty()) {
            weeklyGrossFromInvoices - weeklyExpenses
        } else {
            dailySummaries.filter { it.dateKey in weekDateKeys }.sumOf { it.netProfitUsd }
        }
        val monthProfit = if (monthSaleInvoices.isNotEmpty() || monthReturnInvoices.isNotEmpty()) {
            monthGrossFromInvoices - monthExpenses
        } else {
            monthSum?.netProfitUsd ?: 0.0
        }

        val todayPct = if (todayCostUsd > 0.0001) (todayProfit / todayCostUsd) * 100.0 else 0.0
        val weeklyPct = if (weeklyCostUsd > 0.0001) (weeklyProfit / weeklyCostUsd) * 100.0 else 0.0
        val monthPct = if (monthCostUsd > 0.0001) (monthProfit / monthCostUsd) * 100.0 else 0.0

        val latestRate = exchangeRates.firstOrNull { !it.deleted && it.rateDate == todayKey }
            ?: exchangeRates.firstOrNull { !it.deleted }
        val isTodaySet = latestRate?.rateDate == todayKey

        return DashboardMetrics(
            todaySalesUsd = todaySales,
            yesterdaySalesUsd = yestSales,
            todayProfitUsd = todayProfit,
            todayProfitPercent = todayPct,
            yesterdayProfitUsd = yestProfit,
            weeklySalesUsd = weeklySales,
            weeklyProfitUsd = weeklyProfit,
            weeklyProfitPercent = weeklyPct,
            monthSalesUsd = monthSales,
            monthProfitUsd = monthProfit,
            monthProfitPercent = monthPct,
            prevMonthProfitUsd = prevMonthSum?.netProfitUsd ?: 0.0,
            todayExpensesUsd = todayExpenses,
            monthExpensesUsd = monthExpenses,
            todayWithdrawalsUsd = todayWithdrawals,
            monthWithdrawalsUsd = monthWithdrawals,
            receivablesTotalUsd = customers.sumOf { it.balanceUsd.coerceAtLeast(0.0) },
            payablesTotalUsd = suppliers.sumOf { it.balanceUsd.coerceAtLeast(0.0) },
            isTodayRateSet = isTodaySet,
            latestRateSypPerUsd = latestRate?.rateSypPerUsd ?: 15000.0
        )
    }

    private fun filterSalesAndReturnInvoices(
        invoices: List<InvoiceEntity>,
        fromMillis: Long?,
        toMillis: Long?,
        workerUid: String?
    ): List<InvoiceEntity> = invoices.filter { inv ->
        !inv.deleted &&
            inv.status == InvoiceStatus.ACTIVE.name &&
            (inv.invoiceType == InvoiceType.SALE.name || inv.invoiceType == InvoiceType.SALE_RETURN.name) &&
            (fromMillis == null || inv.createdAt >= fromMillis) &&
            (toMillis == null || inv.createdAt <= toMillis) &&
            (workerUid.isNullOrBlank() || inv.createdBy == workerUid)
    }

    fun computePeriodFinancialSummary(
        invoices: List<InvoiceEntity>,
        invoiceItems: List<InvoiceItemEntity>,
        exchangeRates: List<ExchangeRateEntity> = emptyList(),
        fromMillis: Long? = null,
        toMillis: Long? = null,
        workerUid: String? = null,
        categoryId: String? = null,
        products: List<ProductEntity> = emptyList()
    ): PeriodFinancialSummary {
        val prodMap = products.associateBy { it.id }
        val filteredInvoices = filterSalesAndReturnInvoices(invoices, fromMillis, toMillis, workerUid)
        if (categoryId.isNullOrBlank()) {
            var revUsd = 0.0
            var revSyp = 0.0
            var costUsd = 0.0
            var costSyp = 0.0
            var profitUsd = 0.0
            var profitSyp = 0.0
            for (inv in filteredInvoices) {
                val b = computeInvoiceBreakdown(inv, invoiceItems, exchangeRates)
                revUsd += b.revenueUsd
                revSyp += b.revenueSyp
                costUsd += b.costUsd
                costSyp += b.costSyp
                profitUsd += b.profitUsd
                profitSyp += b.profitSyp
            }
            return PeriodFinancialSummary(
                revenueUsd = revUsd,
                revenueSyp = revSyp,
                costUsd = costUsd,
                costSyp = costSyp,
                profitUsd = profitUsd,
                profitSyp = profitSyp,
                invoiceCount = filteredInvoices.size
            )
        } else {
            val invMap = filteredInvoices.associateBy { it.id }
            val rows = computeProductPerformance(
                products = products,
                categories = emptyList(),
                invoices = filteredInvoices,
                invoiceItems = invoiceItems,
                fromMillis = fromMillis,
                toMillis = toMillis,
                workerUid = workerUid,
                categoryId = categoryId,
                exchangeRates = exchangeRates
            )
            val matchedInvoiceIds = invoiceItems
                .filter { it.invoiceId in invMap && !it.deleted && prodMap[it.productId]?.categoryId == categoryId }
                .map { it.invoiceId }
                .toSet()
            return PeriodFinancialSummary(
                revenueUsd = rows.sumOf { it.revenueUsd },
                revenueSyp = rows.sumOf { it.revenueSyp },
                costUsd = rows.sumOf { it.costUsd },
                costSyp = rows.sumOf { it.costSyp },
                profitUsd = rows.sumOf { it.profitUsd },
                profitSyp = rows.sumOf { it.profitSyp },
                invoiceCount = matchedInvoiceIds.size
            )
        }
    }

    fun computeProductPerformance(
        products: List<ProductEntity>,
        categories: List<CategoryEntity>,
        invoices: List<InvoiceEntity>,
        invoiceItems: List<InvoiceItemEntity>,
        fromMillis: Long? = null,
        toMillis: Long? = null,
        workerUid: String? = null,
        categoryId: String? = null,
        exchangeRates: List<ExchangeRateEntity> = emptyList()
    ): List<ProductPerformanceRow> {
        val catMap = categories.associateBy { it.id }
        val prodMap = products.associateBy { it.id }
        val filteredInvoices = filterSalesAndReturnInvoices(invoices, fromMillis, toMillis, workerUid)
        val invoiceById = filteredInvoices.associateBy { it.id }

        val grouped = invoiceItems.filter { item ->
            !item.deleted &&
                item.invoiceId in invoiceById &&
                (categoryId.isNullOrBlank() || prodMap[item.productId]?.categoryId == categoryId)
        }.groupBy { it.productId }

        return grouped.map { (productId, items) ->
            val prod = prodMap[productId]
            val catName = prod?.let { catMap[it.categoryId]?.name } ?: "عام"
            var qtySum = 0.0
            var revUsd = 0.0
            var revSyp = 0.0
            var costUsd = 0.0
            var costSyp = 0.0
            var profitUsd = 0.0
            var profitSyp = 0.0
            for (item in items) {
                val inv = invoiceById[item.invoiceId] ?: continue
                val rate = resolveIsolatedRate(inv, exchangeRates)
                val sign = if (inv.invoiceType == InvoiceType.SALE_RETURN.name) -1.0 else 1.0
                val lineRevUsd = item.lineTotalUsd * sign
                val lineCostUsd = (item.unitCostUsdSnapshot * item.quantity) * sign
                val lineProfUsd = if (inv.invoiceType == InvoiceType.SALE_RETURN.name) {
                    if (item.lineProfitUsd <= 0.0) item.lineProfitUsd else -item.lineProfitUsd
                } else {
                    item.lineProfitUsd
                }
                qtySum += item.quantity * sign
                revUsd += lineRevUsd
                revSyp += lineRevUsd * rate
                costUsd += lineCostUsd
                costSyp += lineCostUsd * rate
                profitUsd += lineProfUsd
                profitSyp += lineProfUsd * rate
            }
            ProductPerformanceRow(
                productId = productId,
                productName = prod?.name ?: items.first().productName,
                categoryName = catName,
                quantitySold = qtySum,
                revenueUsd = revUsd,
                revenueSyp = revSyp,
                costUsd = costUsd,
                costSyp = costSyp,
                profitUsd = profitUsd,
                profitSyp = profitSyp
            )
        }.sortedByDescending { it.profitUsd }
    }

    fun computeWorkerPerformance(
        invoices: List<InvoiceEntity>,
        invoiceItems: List<InvoiceItemEntity> = emptyList(),
        exchangeRates: List<ExchangeRateEntity> = emptyList(),
        fromMillis: Long? = null,
        toMillis: Long? = null
    ): List<WorkerPerformanceRow> {
        val activeSales = filterSalesAndReturnInvoices(invoices, fromMillis, toMillis, null)
        val itemsByInvoice = invoiceItems.filter { !it.deleted }.groupBy { it.invoiceId }

        return activeSales.groupBy { it.createdBy }.map { (uid, list) ->
            var salesUsd = 0.0
            var salesSyp = 0.0
            var costUsd = 0.0
            var costSyp = 0.0
            var profitUsd = 0.0
            var profitSyp = 0.0
            for (inv in list) {
                val b = computeInvoiceBreakdown(inv, itemsByInvoice[inv.id].orEmpty(), exchangeRates)
                salesUsd += b.revenueUsd
                salesSyp += b.revenueSyp
                costUsd += b.costUsd
                costSyp += b.costSyp
                profitUsd += b.profitUsd
                profitSyp += b.profitSyp
            }
            WorkerPerformanceRow(
                workerUid = uid,
                workerName = list.first().createdByName.ifBlank { "مستخدم" },
                invoiceCount = list.size,
                totalSalesUsd = salesUsd,
                totalSalesSyp = salesSyp,
                totalCostUsd = costUsd,
                totalCostSyp = costSyp,
                totalProfitUsd = profitUsd,
                totalProfitSyp = profitSyp
            )
        }.sortedByDescending { it.totalProfitUsd }
    }

    fun computeStagnantProducts(
        products: List<ProductEntity>,
        daysThreshold: Int = 30,
        nowMillis: Long = System.currentTimeMillis()
    ): List<ProductEntity> {
        val cutoff = nowMillis - daysThreshold.toLong() * 24L * 3600L * 1000L
        return products.filter {
            it.quantity > 0.0 && (it.lastSoldAt == 0L || it.lastSoldAt < cutoff)
        }.sortedByDescending { it.quantity * it.weightedAvgCostUsd }
    }
}

