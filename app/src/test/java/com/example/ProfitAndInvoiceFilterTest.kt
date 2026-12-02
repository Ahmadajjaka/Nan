package com.example

import com.example.data.local.*
import com.example.domain.model.*
import com.example.imports.CatalogBulkImportEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = AlMamoApp::class)
class ProfitAndInvoiceFilterTest {

    private fun millisForDate(year: Int, monthZeroBased: Int, day: Int, hour: Int = 12): Long {
        return Calendar.getInstance().apply {
            set(year, monthZeroBased, day, hour, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    @Test
    fun `1 per-day exchange rate isolation keeps historical USD and SYP invoice and period profit untouched when new rates are saved`() {
        val day1Millis = millisForDate(2026, Calendar.NOVEMBER, 10)
        val day2Millis = millisForDate(2026, Calendar.NOVEMBER, 15)
        val day3Millis = millisForDate(2026, Calendar.NOVEMBER, 20)

        val rates = listOf(
            ExchangeRateEntity(id = "r1", rateDate = "2026-11-10", rateSypPerUsd = 14000.0),
            ExchangeRateEntity(id = "r2", rateDate = "2026-11-15", rateSypPerUsd = 16000.0),
            ExchangeRateEntity(id = "r3", rateDate = "2026-11-20", rateSypPerUsd = 18000.0)
        )

        val drill = ProductEntity(id = "p_drill", name = "دريل كهربائي", categoryId = "cat_electrical")
        val wrench = ProductEntity(id = "p_wrench", name = "مفتاح إنكليزي", categoryId = "cat_small_hardware")

        // Day 1: Seller Ahmad sells 1 drill: rev=$100, cost=$70, profit=$30 @ rate 14,000 -> SYP profit = 420,000
        val inv1 = InvoiceEntity(
            id = "inv1",
            invoiceNumber = "A-0001",
            invoiceType = InvoiceType.SALE.name,
            partyId = "c1",
            partyName = "أحمد محمد علي",
            exchangeRateSnapshot = 14000.0,
            totalUsd = 100.0,
            totalProfitUsd = 30.0,
            dateKey = "2026-11-10",
            monthKey = "2026-11",
            createdAt = day1Millis,
            createdBy = "emp_ahmad",
            createdByName = "أحمد المامو"
        )
        val item1 = InvoiceItemEntity(
            id = "ii1",
            invoiceId = "inv1",
            productId = "p_drill",
            productName = "دريل كهربائي",
            unit = "قطعة",
            quantity = 1.0,
            unitPriceUsdSnapshot = 100.0,
            unitCostUsdSnapshot = 70.0,
            lineTotalUsd = 100.0,
            lineProfitUsd = 30.0
        )

        // Day 2: Seller Khaled sells 2 wrenches: rev=$50, cost=$30, profit=$20 @ rate 16,000 -> SYP profit = 320,000
        val inv2 = InvoiceEntity(
            id = "inv2",
            invoiceNumber = "B-0001",
            invoiceType = InvoiceType.SALE.name,
            partyId = "c2",
            partyName = "ورشة الوفاء",
            exchangeRateSnapshot = 16000.0,
            totalUsd = 50.0,
            totalProfitUsd = 20.0,
            dateKey = "2026-11-15",
            monthKey = "2026-11",
            createdAt = day2Millis,
            createdBy = "emp_khaled",
            createdByName = "خالد"
        )
        val item2 = InvoiceItemEntity(
            id = "ii2",
            invoiceId = "inv2",
            productId = "p_wrench",
            productName = "مفتاح إنكليزي",
            unit = "قطعة",
            quantity = 2.0,
            unitPriceUsdSnapshot = 25.0,
            unitCostUsdSnapshot = 15.0,
            lineTotalUsd = 50.0,
            lineProfitUsd = 20.0
        )

        val invoices = listOf(inv1, inv2)
        val items = listOf(item1, item2)

        // Invoice 1 breakdown MUST strictly use 14,000 even though Day 3 rate is 18,000
        val b1 = AnalyticsCalculator.computeInvoiceBreakdown(inv1, items, rates)
        assertEquals(14000.0, b1.isolatedRateSypPerUsd, 0.001)
        assertEquals(100.0, b1.revenueUsd, 0.001)
        assertEquals(1_400_000.0, b1.revenueSyp, 0.001)
        assertEquals(70.0, b1.costUsd, 0.001)
        assertEquals(980_000.0, b1.costSyp, 0.001)
        assertEquals(30.0, b1.profitUsd, 0.001)
        assertEquals(420_000.0, b1.profitSyp, 0.001)

        // Period financial summary across all days sums isolated per-day SYP values:
        // Total revenue SYP = 1,400,000 + 800,000 = 2,200,000
        // Total cost SYP    = 980,000 + 480,000   = 1,460,000
        // Total profit SYP  = 420,000 + 320,000   = 740,000
        val summary = AnalyticsCalculator.computePeriodFinancialSummary(
            invoices = invoices,
            invoiceItems = items,
            exchangeRates = rates,
            fromMillis = day1Millis - 1000L,
            toMillis = day3Millis,
            products = listOf(drill, wrench)
        )
        assertEquals(150.0, summary.revenueUsd, 0.001)
        assertEquals(2_200_000.0, summary.revenueSyp, 0.001)
        assertEquals(100.0, summary.costUsd, 0.001)
        assertEquals(1_460_000.0, summary.costSyp, 0.001)
        assertEquals(50.0, summary.profitUsd, 0.001)
        assertEquals(740_000.0, summary.profitSyp, 0.001)

        // Weekly vs Monthly window filtering (from day2Millis includes only inv2)
        val weekSummary = AnalyticsCalculator.computePeriodFinancialSummary(
            invoices = invoices,
            invoiceItems = items,
            exchangeRates = rates,
            fromMillis = day2Millis - 1000L,
            toMillis = day3Millis,
            products = listOf(drill, wrench)
        )
        assertEquals(50.0, weekSummary.revenueUsd, 0.001)
        assertEquals(320_000.0, weekSummary.profitSyp, 0.001)

        // Per-seller profit breakdown
        val sellerRows = AnalyticsCalculator.computeWorkerPerformance(invoices, items, rates)
        assertEquals(2, sellerRows.size)
        val ahmad = sellerRows.first { it.workerUid == "emp_ahmad" }
        val khaled = sellerRows.first { it.workerUid == "emp_khaled" }
        assertEquals(30.0, ahmad.totalProfitUsd, 0.001)
        assertEquals(420_000.0, ahmad.totalProfitSyp, 0.001)
        assertEquals(70.0, ahmad.totalCostUsd, 0.001)
        assertEquals(20.0, khaled.totalProfitUsd, 0.001)
        assertEquals(320_000.0, khaled.totalProfitSyp, 0.001)

        // Per-tool performance breakdown
        val toolRows = AnalyticsCalculator.computeProductPerformance(
            products = listOf(drill, wrench),
            categories = emptyList(),
            invoices = invoices,
            invoiceItems = items,
            exchangeRates = rates
        )
        assertEquals(2, toolRows.size)
        assertEquals(420_000.0, toolRows.first { it.productId == "p_drill" }.profitSyp, 0.001)
        assertEquals(320_000.0, toolRows.first { it.productId == "p_wrench" }.profitSyp, 0.001)
    }

    @Test
    fun `2 customer supplier name search and start-date filtering match Arabic orthographic variations cleanly`() {
        val d1 = millisForDate(2026, Calendar.NOVEMBER, 1)
        val d2 = millisForDate(2026, Calendar.NOVEMBER, 20)
        val invoices = listOf(
            InvoiceEntity(id = "i1", invoiceNumber = "INV-1", invoiceType = InvoiceType.SALE.name, partyName = "أحمد محمد علي", createdAt = d1),
            InvoiceEntity(id = "i2", invoiceNumber = "INV-2", invoiceType = InvoiceType.PURCHASE.name, partyName = "شركة النور للتجهيزات", createdAt = d2)
        )

        val qCust = CatalogBulkImportEngine.normalizeArabicKey("احمد")
        val custMatches = invoices.filter { CatalogBulkImportEngine.normalizeArabicKey(it.partyName).contains(qCust) }
        assertEquals(1, custMatches.size)
        assertEquals("INV-1", custMatches.first().invoiceNumber)

        val dateFiltered = invoices.filter { it.createdAt >= millisForDate(2026, Calendar.NOVEMBER, 15, hour = 0) }
        assertEquals(1, dateFiltered.size)
        assertEquals("INV-2", dateFiltered.first().invoiceNumber)
        assertTrue(dateFiltered.first().invoiceType == InvoiceType.PURCHASE.name)
    }
}
