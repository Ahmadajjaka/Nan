package com.example.utils

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.data.local.StoreSettingsEntity
import com.example.domain.model.ComprehensiveAccountingSnapshot
import com.example.domain.model.CurrencyCode
import com.example.domain.model.CurrencyUtils
import com.example.domain.model.InvoiceType
import com.example.domain.model.NumeralStyle
import com.example.domain.model.PaymentMethod
import com.example.domain.model.StockHealthStatus
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

data class ArchivedMonthlyReportFile(
    val fileName: String,
    val filePath: String,
    val periodLabel: String,
    val formatLabel: String,
    val createdAt: Long,
    val sizeBytes: Long
)

@Serializable
data class MonthlyArchiveMetadata(
    val monthKey: String,
    val periodLabel: String,
    val createdAt: Long,
    val totalSalesUsd: Double,
    val totalPurchasesUsd: Double,
    val grossProfitUsd: Double,
    val netProfitUsd: Double,
    val operatingExpensesUsd: Double,
    val ownerWithdrawalsUsd: Double,
    val cashBoxBalanceUsd: Double,
    val inventoryCostValueUsd: Double,
    val currentCapitalEquityUsd: Double,
    val customerReceivablesUsd: Double,
    val supplierPayablesUsd: Double
)

class ComprehensiveReportExporter(private val context: Context) {

    private val charcoalDark = Color.parseColor("#11171D")
    private val charcoalMid = Color.parseColor("#1F2A33")
    private val goldRich = Color.parseColor("#D4AF37")
    private val goldSoft = Color.parseColor("#F5D882")
    private val paperBg = Color.parseColor("#F8FAFC")
    private val rowTint = Color.parseColor("#F1F5F9")
    private val inkDark = Color.parseColor("#0F172A")
    private val inkMuted = Color.parseColor("#475569")
    private val profitGreen = Color.parseColor("#15803D")
    private val lossRed = Color.parseColor("#B91C1C")
    private val amberWarn = Color.parseColor("#B45309")
    private val cobaltBlue = Color.parseColor("#1D4ED8")

    private val pageWidth = 595
    private val pageHeight = 842
    private val marginX = 28f
    private val contentWidth = pageWidth - 56f

    private fun cairoTypeface(): Typeface =
        runCatching { ResourcesCompat.getFont(context, R.font.cairo) }.getOrNull() ?: Typeface.DEFAULT

    private fun reportsDir(): File = File(context.filesDir, "reports").apply { mkdirs() }
    private fun archiveDir(): File = File(context.filesDir, "archives/monthly_reports").apply { mkdirs() }

    private fun fmtDual(
        usd: Double,
        rate: Double,
        primary: CurrencyCode,
        style: NumeralStyle
    ): String = CurrencyUtils.formatDualFromUsd(usd, primary, rate, style)

    private fun fmtUsd(usd: Double, style: NumeralStyle): String =
        CurrencyUtils.formatAmount(usd, CurrencyCode.USD, style)

    private fun fmtSyp(usd: Double, rate: Double, style: NumeralStyle): String =
        CurrencyUtils.formatAmount(CurrencyUtils.fromUsd(usd, CurrencyCode.SYP, rate), CurrencyCode.SYP, style)

    fun generateMonthlyReportPdf(
        snapshot: ComprehensiveAccountingSnapshot,
        settings: StoreSettingsEntity,
        primaryCurrency: CurrencyCode,
        numeralStyle: NumeralStyle,
        targetDir: File = reportsDir(),
        customFileName: String? = null
    ): File {
        targetDir.mkdirs()
        val safeKey = snapshot.filter.monthKey.replace(Regex("[^a-zA-Z0-9._\\-]"), "_")
        val fileName = customFileName ?: "MAMO_Monthly_Report_${safeKey}_${System.currentTimeMillis()}.pdf"
        val file = File(targetDir, fileName)
        val pdf = PdfDocument()
        try {
            var currentPage: PdfDocument.Page? = null
            renderMonthlyReportPages(
                snapshot = snapshot,
                settings = settings,
                primaryCurrency = primaryCurrency,
                numeralStyle = numeralStyle,
                onStartPage = { pageIdx, w, h ->
                    pdf.startPage(PdfDocument.PageInfo.Builder(w, h, pageIdx).create()).also {
                        currentPage = it
                    }.canvas
                },
                onFinishPage = {
                    currentPage?.let { pdf.finishPage(it) }
                    currentPage = null
                }
            )
            FileOutputStream(file).use { pdf.writeTo(it) }
        } finally {
            runCatching { pdf.close() }
        }
        return file
    }

    internal fun renderMonthlyReportPages(
        snapshot: ComprehensiveAccountingSnapshot,
        settings: StoreSettingsEntity,
        primaryCurrency: CurrencyCode,
        numeralStyle: NumeralStyle,
        onStartPage: (pageNumber: Int, width: Int, height: Int) -> Canvas,
        onFinishPage: () -> Unit
    ): Int {
        val tf = cairoTypeface()
        val rate = snapshot.exchangeRateUsed
        var pageIdx = 1
        var canvas = onStartPage(pageIdx, pageWidth, pageHeight)
        drawLuxuryHeader(
            canvas = canvas,
            title = "التقرير المالي والمحاسبي الشهري الشامل",
            subtitle = "الفترة: ${snapshot.periodLabelAr} • سعر الصرف المعتمد: 1$ = ${CurrencyUtils.formatAmount(rate, CurrencyCode.SYP, numeralStyle)}",
            settings = settings,
            tf = tf,
            pageNum = pageIdx
        )
        var y = 136f

        fun ensureSpace(needed: Float) {
            if (y + needed > pageHeight - 54f) {
                drawLuxuryFooter(canvas, settings, tf, pageIdx)
                onFinishPage()
                pageIdx++
                canvas = onStartPage(pageIdx, pageWidth, pageHeight)
                drawContinuationHeader(canvas, "التقرير المالي الشامل — ${snapshot.periodLabelAr}", tf, pageIdx)
                y = 58f
            }
        }

        // Section 1: 14 Executive Financial KPIs
        y = drawSectionTitle(canvas, y, "1. المؤشرات المالية الرئيسية (14 مؤشر)", tf)
        val kpiRows = listOf(
            Triple("إجمالي المبيعات", fmtUsd(snapshot.totalSalesUsd, numeralStyle), fmtSyp(snapshot.totalSalesUsd, rate, numeralStyle)),
            Triple("إجمالي المشتريات", fmtUsd(snapshot.totalPurchasesUsd, numeralStyle), fmtSyp(snapshot.totalPurchasesUsd, rate, numeralStyle)),
            Triple("الأرباح الإجمالية (مجمل الربح)", fmtUsd(snapshot.grossProfitUsd, numeralStyle), fmtSyp(snapshot.grossProfitUsd, rate, numeralStyle)),
            Triple("صافي الربح الحقيقي", fmtUsd(snapshot.netProfitUsd, numeralStyle), fmtSyp(snapshot.netProfitUsd, rate, numeralStyle)),
            Triple("إجمالي المصاريف التشغيلية", fmtUsd(snapshot.operatingExpensesUsd, numeralStyle), fmtSyp(snapshot.operatingExpensesUsd, rate, numeralStyle)),
            Triple("السحوبات الشخصية للمالك", fmtUsd(snapshot.ownerWithdrawalsUsd, numeralStyle), fmtSyp(snapshot.ownerWithdrawalsUsd, rate, numeralStyle)),
            Triple("المقبوضات النقدية للصندوق", fmtUsd(snapshot.cashReceivedUsd, numeralStyle), fmtSyp(snapshot.cashReceivedUsd, rate, numeralStyle)),
            Triple("المدفوعات النقدية من الصندوق", fmtUsd(snapshot.cashPaidUsd, numeralStyle), fmtSyp(snapshot.cashPaidUsd, rate, numeralStyle)),
            Triple("ديون الزبائن المستحقة (لك)", fmtUsd(snapshot.customerReceivablesUsd, numeralStyle), fmtSyp(snapshot.customerReceivablesUsd, rate, numeralStyle)),
            Triple("ديون الموردين المستحقة (عليك)", fmtUsd(snapshot.supplierPayablesUsd, numeralStyle), fmtSyp(snapshot.supplierPayablesUsd, rate, numeralStyle)),
            Triple("رصيد الصندوق النقدي الحالي", fmtUsd(snapshot.cashBoxBalanceUsd, numeralStyle), fmtSyp(snapshot.cashBoxBalanceUsd, rate, numeralStyle)),
            Triple("قيمة المخزون الحالي بالتكلفة", fmtUsd(snapshot.inventoryCostValueUsd, numeralStyle), fmtSyp(snapshot.inventoryCostValueUsd, rate, numeralStyle)),
            Triple("رأس المال الحالي وصافي الحقوق", fmtUsd(snapshot.currentCapitalEquityUsd, numeralStyle), fmtSyp(snapshot.currentCapitalEquityUsd, rate, numeralStyle)),
            Triple("المرتجعات والخصومات", fmtUsd(snapshot.returnsAndDiscountsUsd, numeralStyle), fmtSyp(snapshot.returnsAndDiscountsUsd, rate, numeralStyle))
        )
        kpiRows.forEachIndexed { idx, (label, usdStr, sypStr) ->
            ensureSpace(22f)
            y = drawKeyValueRow(canvas, y, label, "$usdStr  |  $sypStr", shaded = idx % 2 == 0, tf = tf)
        }

        // Section 2: True Profit & Accounting Equations
        y += 10f
        ensureSpace(150f)
        y = drawSectionTitle(canvas, y, "2. معادلة الربح الحقيقي وتقييم المخزون", tf)
        val tp = snapshot.trueProfit
        val profitRows = listOf(
            "صافي المبيعات بعد المرتجعات والخصم" to fmtDual(tp.netSalesUsd, rate, primaryCurrency, numeralStyle),
            "تكلفة البضاعة المباعة (المتوسط المرجح المتحرك)" to fmtDual(tp.cogsUsd, rate, primaryCurrency, numeralStyle),
            "مجمل الربح = صافي المبيعات - التكلفة" to fmtDual(tp.grossProfitUsd, rate, primaryCurrency, numeralStyle),
            "صافي الربح التشغيلي = مجمل الربح - المصاريف" to fmtDual(tp.operatingNetProfitUsd, rate, primaryCurrency, numeralStyle),
            "خسائر الجرد والتلف" to fmtDual(tp.stocktakeLossesUsd, rate, primaryCurrency, numeralStyle),
            "صافي الربح المحقق النهائي" to fmtDual(tp.realizedNetProfitUsd, rate, primaryCurrency, numeralStyle),
            "البضاعة غير المباعة (أصل مخزني لا يُحسب مصروفاً)" to fmtDual(tp.unsoldInventoryAssetUsd, rate, primaryCurrency, numeralStyle),
            "الربح المتوقع الكامن في المخزون الحالي" to fmtDual(tp.unrealizedInventoryProfitUsd, rate, primaryCurrency, numeralStyle)
        )
        profitRows.forEachIndexed { idx, (k, v) ->
            ensureSpace(22f)
            y = drawKeyValueRow(canvas, y, k, v, shaded = idx % 2 == 0, tf = tf)
        }

        // Section 3: Sales & Purchases Breakdown
        y += 10f
        ensureSpace(130f)
        y = drawSectionTitle(canvas, y, "3. ملخص المبيعات والمشتريات", tf)
        val spRows = listOf(
            "عدد فواتير المبيعات / المرتجعات" to "${snapshot.salesReport.invoiceCount} بيع • ${snapshot.salesReport.returnCount} مرتجع",
            "المبيعات النقدية / المبيعات الآجلة" to "${fmtUsd(snapshot.salesReport.cashSalesUsd, numeralStyle)} نقداً | ${fmtUsd(snapshot.salesReport.creditSalesUsd, numeralStyle)} آجل",
            "المبالغ المحصلة من الزبائن" to fmtDual(snapshot.salesReport.cashCollectedFromCustomersUsd, rate, primaryCurrency, numeralStyle),
            "عدد فواتير المشتريات / المرتجع للمورد" to "${snapshot.purchasesReport.invoiceCount} شراء • ${snapshot.purchasesReport.returnCount} مرتجع",
            "المدفوع للموردين / المتبقي للموردين" to "${fmtUsd(snapshot.purchasesReport.paidToSuppliersUsd, numeralStyle)} مدفوع | ${fmtUsd(snapshot.purchasesReport.remainingToSuppliersUsd, numeralStyle)} متبقي"
        )
        spRows.forEachIndexed { idx, (k, v) ->
            ensureSpace(22f)
            y = drawKeyValueRow(canvas, y, k, v, shaded = idx % 2 == 0, tf = tf)
        }

        // Section 4: Where Money Went (Expenses & Withdrawals)
        y += 10f
        ensureSpace(90f)
        y = drawSectionTitle(canvas, y, "4. أين ذهبت الأموال؟ (المصاريف والسحوبات)", tf)
        if (snapshot.whereMoneyWent.categorySummaries.isEmpty()) {
            ensureSpace(24f)
            y = drawKeyValueRow(canvas, y, "الحالة", "لا توجد مصاريف أو سحوبات خلال هذه الفترة", shaded = true, tf = tf)
        } else {
            snapshot.whereMoneyWent.categorySummaries.forEachIndexed { idx, cat ->
                ensureSpace(22f)
                val tag = if (cat.isWithdrawal) "(سحب مالك - لا يخفض الربح)" else "(مصروف تشغيلي)"
                y = drawKeyValueRow(
                    canvas,
                    y,
                    "${cat.categoryName} $tag (${cat.count} حركة)",
                    "${fmtDual(cat.totalUsd, rate, primaryCurrency, numeralStyle)} • ${CurrencyUtils.formatPercent(cat.percentOfTotalOutflows, numeralStyle)}",
                    shaded = idx % 2 == 0,
                    tf = tf
                )
            }
        }

        // Section 5: Cash Statement & Balance Sheet
        y += 10f
        ensureSpace(160f)
        y = drawSectionTitle(canvas, y, "5. كشف الصندوق والميزانية العمومية ورأس المال", tf)
        val cs = snapshot.cashStatement
        val bs = snapshot.capitalSheet
        val cashCapRows = listOf(
            "الرصيد الافتتاحي للصندوق" to fmtDual(cs.openingBalanceUsd, rate, primaryCurrency, numeralStyle),
            "إجمالي التدفقات الداخلة (مبيعات نقدية + تحصيل + رأس مال)" to fmtDual(cs.totalInflowsUsd, rate, primaryCurrency, numeralStyle),
            "إجمالي التدفقات الخارجة (مشتريات + موردين + مصاريف + سحوبات)" to fmtDual(cs.totalOutflowsUsd, rate, primaryCurrency, numeralStyle),
            "الرصيد الختامي للصندوق = الافتتاحي + الداخل - الخارج" to fmtDual(cs.closingBalanceUsd, rate, primaryCurrency, numeralStyle),
            "إجمالي الأصول (صندوق + مخزون + زبائن + أصول أخرى)" to fmtDual(bs.totalAssetsUsd, rate, primaryCurrency, numeralStyle),
            "التزامات الموردين المستحقة" to fmtDual(bs.supplierPayablesUsd, rate, primaryCurrency, numeralStyle),
            "صافي حقوق الملكية ورأس المال الحالي (الأصول - الالتزامات)" to fmtDual(bs.netOwnerEquityUsd, rate, primaryCurrency, numeralStyle)
        )
        cashCapRows.forEachIndexed { idx, (k, v) ->
            ensureSpace(22f)
            y = drawKeyValueRow(canvas, y, k, v, shaded = idx % 2 == 0, tf = tf)
        }

        drawLuxuryFooter(canvas, settings, tf, pageIdx)
        onFinishPage()
        return pageIdx
    }

    fun generateStocktakePdf(
        snapshot: ComprehensiveAccountingSnapshot,
        settings: StoreSettingsEntity,
        primaryCurrency: CurrencyCode,
        numeralStyle: NumeralStyle,
        filterLabel: String = "كامل المستودع"
    ): File {
        val dir = reportsDir()
        val file = File(dir, "MAMO_Warehouse_Stocktake_${System.currentTimeMillis()}.pdf")
        val pdf = PdfDocument()
        try {
            var currentPage: PdfDocument.Page? = null
            renderStocktakePages(
                snapshot = snapshot,
                settings = settings,
                primaryCurrency = primaryCurrency,
                numeralStyle = numeralStyle,
                filterLabel = filterLabel,
                onStartPage = { pageIdx, w, h ->
                    pdf.startPage(PdfDocument.PageInfo.Builder(w, h, pageIdx).create()).also {
                        currentPage = it
                    }.canvas
                },
                onFinishPage = {
                    currentPage?.let { pdf.finishPage(it) }
                    currentPage = null
                }
            )
            FileOutputStream(file).use { pdf.writeTo(it) }
        } finally {
            runCatching { pdf.close() }
        }
        return file
    }

    internal fun renderStocktakePages(
        snapshot: ComprehensiveAccountingSnapshot,
        settings: StoreSettingsEntity,
        primaryCurrency: CurrencyCode,
        numeralStyle: NumeralStyle,
        filterLabel: String = "كامل المستودع",
        onStartPage: (pageNumber: Int, width: Int, height: Int) -> Canvas,
        onFinishPage: () -> Unit
    ): Int {
        val tf = cairoTypeface()
        val rate = snapshot.exchangeRateUsed
        val stock = snapshot.stocktake
        var pageIdx = 1
        var canvas = onStartPage(pageIdx, pageWidth, pageHeight)
        drawLuxuryHeader(
            canvas = canvas,
            title = "تقرير الجرد الشامل للمستودع وتقييم المخزون",
            subtitle = "التصنيف: $filterLabel • الأصناف: ${stock.totalSkuCount} • إجمالي التكلفة: ${fmtUsd(stock.totalCostValueUsd, numeralStyle)} | المبيع: ${fmtUsd(stock.totalRetailValueUsd, numeralStyle)}",
            settings = settings,
            tf = tf,
            pageNum = pageIdx
        )

        var y = 136f
        y = drawKeyValueRow(
            canvas,
            y,
            "ملخص التقييم المالي للمخزون",
            "التكلفة: ${fmtDual(stock.totalCostValueUsd, rate, primaryCurrency, numeralStyle)} • المبيع المقدر: ${fmtUsd(stock.totalRetailValueUsd, numeralStyle)} • الربح المتوقع: ${fmtUsd(stock.expectedProfitUsd, numeralStyle)}",
            shaded = true,
            tf = tf
        )
        y += 8f

        fun drawTableHeader(c: Canvas, topY: Float): Float {
            val bg = Paint().apply { color = charcoalMid }
            c.drawRoundRect(RectF(marginX, topY, pageWidth - marginX, topY + 24f), 6f, 6f, bg)
            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = Typeface.create(tf, Typeface.BOLD)
                textSize = 9.5f
                color = goldSoft
            }
            // RTL Columns from right to left
            drawTextRtl(c, "الصنف والفئة", marginX + 355f, topY + 6f, 175, tp)
            drawTextCenter(c, "الكمية", marginX + 290f, topY + 6f, 62, tp)
            drawTextCenter(c, "التكلفة", marginX + 225f, topY + 6f, 62, tp)
            drawTextCenter(c, "المبيع", marginX + 160f, topY + 6f, 62, tp)
            drawTextCenter(c, "قيمة التكلفة", marginX + 90f, topY + 6f, 68, tp)
            drawTextCenter(c, "الحالة", marginX + 6f, topY + 6f, 80, tp)
            return topY + 28f
        }

        y = drawTableHeader(canvas, y)
        val rowPaint = Paint()
        val cellPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = tf
            textSize = 9f
            color = inkDark
        }

        stock.rows.forEachIndexed { idx, row ->
            if (y + 24f > pageHeight - 54f) {
                drawLuxuryFooter(canvas, settings, tf, pageIdx)
                onFinishPage()
                pageIdx++
                canvas = onStartPage(pageIdx, pageWidth, pageHeight)
                drawContinuationHeader(canvas, "الجرد الشامل للمستودع (متابعة)", tf, pageIdx)
                y = 58f
                y = drawTableHeader(canvas, y)
            }
            rowPaint.color = if (idx % 2 == 0) Color.WHITE else rowTint
            canvas.drawRect(marginX, y, pageWidth - marginX, y + 22f, rowPaint)

            val statusPaint = TextPaint(cellPaint).apply {
                color = when (row.healthStatus) {
                    StockHealthStatus.OUT_OF_STOCK, StockHealthStatus.LOW_STOCK -> lossRed
                    StockHealthStatus.REORDER_POINT, StockHealthStatus.STAGNANT -> amberWarn
                    StockHealthStatus.HEALTHY -> profitGreen
                }
                typeface = Typeface.create(tf, Typeface.BOLD)
            }

            drawTextRtl(canvas, "${row.product.name} (${row.categoryName})", marginX + 355f, y + 4f, 175, cellPaint)
            drawTextCenter(canvas, "${CurrencyUtils.formatQuantity(row.product.quantity, numeralStyle)} ${row.product.unit}", marginX + 290f, y + 4f, 62, cellPaint)
            drawTextCenter(canvas, fmtUsd(row.effectiveUnitCostUsd, numeralStyle), marginX + 225f, y + 4f, 62, cellPaint)
            drawTextCenter(canvas, fmtUsd(row.retailPriceUsd, numeralStyle), marginX + 160f, y + 4f, 62, cellPaint)
            drawTextCenter(canvas, fmtUsd(row.costValueUsd, numeralStyle), marginX + 90f, y + 4f, 68, cellPaint)
            drawTextCenter(canvas, row.healthStatus.labelAr, marginX + 6f, y + 4f, 80, statusPaint)
            y += 22f
        }

        drawLuxuryFooter(canvas, settings, tf, pageIdx)
        onFinishPage()
        return pageIdx
    }

    fun generateChartsReportPdf(
        snapshot: ComprehensiveAccountingSnapshot,
        settings: StoreSettingsEntity,
        primaryCurrency: CurrencyCode,
        numeralStyle: NumeralStyle
    ): File {
        val dir = reportsDir()
        val file = File(dir, "MAMO_Visual_Charts_${snapshot.filter.monthKey}_${System.currentTimeMillis()}.pdf")
        val pdf = PdfDocument()
        try {
            var currentPage: PdfDocument.Page? = null
            renderChartsPages(
                snapshot = snapshot,
                settings = settings,
                primaryCurrency = primaryCurrency,
                numeralStyle = numeralStyle,
                onStartPage = { pageIdx, w, h ->
                    pdf.startPage(PdfDocument.PageInfo.Builder(w, h, pageIdx).create()).also {
                        currentPage = it
                    }.canvas
                },
                onFinishPage = {
                    currentPage?.let { pdf.finishPage(it) }
                    currentPage = null
                }
            )
            FileOutputStream(file).use { pdf.writeTo(it) }
        } finally {
            runCatching { pdf.close() }
        }
        return file
    }

    internal fun renderChartsPages(
        snapshot: ComprehensiveAccountingSnapshot,
        settings: StoreSettingsEntity,
        primaryCurrency: CurrencyCode,
        numeralStyle: NumeralStyle,
        onStartPage: (pageNumber: Int, width: Int, height: Int) -> Canvas,
        onFinishPage: () -> Unit
    ): Int {
        val tf = cairoTypeface()

        // Page 1: Monthly Sales vs Purchases + Profit Evolution + Cash Flow Bars
        val c1 = onStartPage(1, pageWidth, pageHeight)
        drawLuxuryHeader(
            canvas = c1,
            title = "تقرير الرسوم البيانية المالية وتحليل الأداء",
            subtitle = "تحليل رسومي محلي من SQLite — ${snapshot.periodLabelAr}",
            settings = settings,
            tf = tf,
            pageNum = 1
        )

        var y = 136f
        y = drawSectionTitle(c1, y, "1. مقارنة المبيعات والمشتريات والأرباح (آخر 6 أشهر)", tf)
        y = drawMonthlyComparisonChartOnPdf(c1, y, snapshot, tf, numeralStyle)
        y += 14f

        y = drawSectionTitle(c1, y, "2. تطور التدفق النقدي الشهري (الداخل مقابل الخارج)", tf)
        drawCashFlowChartOnPdf(c1, y, snapshot, tf, numeralStyle)
        drawLuxuryFooter(c1, settings, tf, 1)
        onFinishPage()

        // Page 2: Expense Distribution + Inventory vs Equity Breakdown
        val c2 = onStartPage(2, pageWidth, pageHeight)
        drawContinuationHeader(c2, "تقرير الرسوم البيانية — التوزيع والمخزون", tf, 2)
        var y2 = 58f
        y2 = drawSectionTitle(c2, y2, "3. توزيع المصاريف والسحوبات (أين ذهبت الأموال؟)", tf)
        y2 = drawHorizontalCategoryBarsOnPdf(c2, y2, snapshot, primaryCurrency, numeralStyle, tf)
        y2 += 16f
        y2 = drawSectionTitle(c2, y2, "4. ميزانية الأصول والالتزامات ورأس المال", tf)
        drawCapitalStructureChartOnPdf(c2, y2, snapshot, primaryCurrency, numeralStyle, tf)
        drawLuxuryFooter(c2, settings, tf, 2)
        onFinishPage()
        return 2
    }

    fun exportMonthlySummaryCsv(
        snapshot: ComprehensiveAccountingSnapshot,
        primaryCurrency: CurrencyCode
    ): File {
        val dir = reportsDir()
        val file = File(dir, "MAMO_Monthly_${snapshot.filter.monthKey}_${System.currentTimeMillis()}.csv")
        val rate = snapshot.exchangeRateUsed
        val lines = buildList {
            add("\uFEFFالمؤشر المحاسبي,القيمة USD,القيمة SYP,ملاحظة الفترة (${snapshot.periodLabelAr})")
            add("إجمالي المبيعات,${r2(snapshot.totalSalesUsd)},${r2(CurrencyUtils.fromUsd(snapshot.totalSalesUsd, CurrencyCode.SYP, rate))},${snapshot.salesReport.invoiceCount} فاتورة")
            add("إجمالي المشتريات,${r2(snapshot.totalPurchasesUsd)},${r2(CurrencyUtils.fromUsd(snapshot.totalPurchasesUsd, CurrencyCode.SYP, rate))},${snapshot.purchasesReport.invoiceCount} فاتورة")
            add("مجمل الربح,${r2(snapshot.grossProfitUsd)},${r2(CurrencyUtils.fromUsd(snapshot.grossProfitUsd, CurrencyCode.SYP, rate))},صافي المبيعات - COGS")
            add("صافي الربح الحقيقي,${r2(snapshot.netProfitUsd)},${r2(CurrencyUtils.fromUsd(snapshot.netProfitUsd, CurrencyCode.SYP, rate))},بعد المصاريف والخسائر")
            add("المصاريف التشغيلية,${r2(snapshot.operatingExpensesUsd)},${r2(CurrencyUtils.fromUsd(snapshot.operatingExpensesUsd, CurrencyCode.SYP, rate))},مصاريف المتجر")
            add("السحوبات الشخصية للمالك,${r2(snapshot.ownerWithdrawalsUsd)},${r2(CurrencyUtils.fromUsd(snapshot.ownerWithdrawalsUsd, CurrencyCode.SYP, rate))},لا تخفض الربح التشغيلي")
            add("المقبوضات النقدية,${r2(snapshot.cashReceivedUsd)},${r2(CurrencyUtils.fromUsd(snapshot.cashReceivedUsd, CurrencyCode.SYP, rate))},الصندوق")
            add("المدفوعات النقدية,${r2(snapshot.cashPaidUsd)},${r2(CurrencyUtils.fromUsd(snapshot.cashPaidUsd, CurrencyCode.SYP, rate))},الصندوق")
            add("ديون الزبائن,${r2(snapshot.customerReceivablesUsd)},${r2(CurrencyUtils.fromUsd(snapshot.customerReceivablesUsd, CurrencyCode.SYP, rate))},ذمم مدينة")
            add("ديون الموردين,${r2(snapshot.supplierPayablesUsd)},${r2(CurrencyUtils.fromUsd(snapshot.supplierPayablesUsd, CurrencyCode.SYP, rate))},ذمم دائنة")
            add("رصيد الصندوق الحالي,${r2(snapshot.cashBoxBalanceUsd)},${r2(CurrencyUtils.fromUsd(snapshot.cashBoxBalanceUsd, CurrencyCode.SYP, rate))},نقد متوقع")
            add("قيمة المخزون بالتكلفة,${r2(snapshot.inventoryCostValueUsd)},${r2(CurrencyUtils.fromUsd(snapshot.inventoryCostValueUsd, CurrencyCode.SYP, rate))},المتوسط المرجح")
            add("رأس المال وصافي الحقوق,${r2(snapshot.currentCapitalEquityUsd)},${r2(CurrencyUtils.fromUsd(snapshot.currentCapitalEquityUsd, CurrencyCode.SYP, rate))},الأصول - الالتزامات")
            add("المرتجعات والخصومات,${r2(snapshot.returnsAndDiscountsUsd)},${r2(CurrencyUtils.fromUsd(snapshot.returnsAndDiscountsUsd, CurrencyCode.SYP, rate))},العملة المفضلة: ${primaryCurrency.code}")
        }
        file.writeText(lines.joinToString("\n"), Charsets.UTF_8)
        return file
    }

    fun exportOutflowsCsv(snapshot: ComprehensiveAccountingSnapshot): File {
        val dir = reportsDir()
        val file = File(dir, "MAMO_WhereMoneyWent_${snapshot.filter.monthKey}_${System.currentTimeMillis()}.csv")
        val lines = buildList {
            add("\uFEFFالتاريخ,البيان,النوع,التصنيف,طريقة الدفع,المسجّل,المبلغ USD,المبلغ SYP,ملاحظات")
            snapshot.whereMoneyWent.items.forEach { item ->
                val syp = CurrencyUtils.fromUsd(item.amountUsd, CurrencyCode.SYP, item.rateSnapshot)
                add(
                    "${csvEsc(item.expenseDate)},${csvEsc(item.title)},${csvEsc(item.entryType.labelAr)},${csvEsc(item.canonicalCategory)},${csvEsc(item.paymentMethod)},${csvEsc(item.recordedByName)},${r2(item.amountUsd)},${r2(syp)},${csvEsc(item.note)}"
                )
            }
        }
        file.writeText(lines.joinToString("\n"), Charsets.UTF_8)
        return file
    }

    fun exportSalesAndPurchasesCsv(snapshot: ComprehensiveAccountingSnapshot): File {
        val dir = reportsDir()
        val file = File(dir, "MAMO_SalesPurchases_${snapshot.filter.monthKey}_${System.currentTimeMillis()}.csv")
        val combined = (snapshot.salesReport.invoices + snapshot.purchasesReport.invoices).sortedByDescending { it.createdAt }
        val lines = buildList {
            add("\uFEFFرقم الفاتورة,النوع,الطرف,التاريخ,طريقة الدفع,العملة,الصافي USD,المدفوع USD,المتبقي USD,الربح USD")
            combined.forEach { inv ->
                val t = InvoiceType.fromString(inv.invoiceType)
                val pm = PaymentMethod.fromString(inv.paymentMethod)
                add(
                    "${csvEsc(inv.invoiceNumber)},${csvEsc(t.labelAr)},${csvEsc(inv.partyName)},${csvEsc(CurrencyUtils.formatDateTime(inv.createdAt))},${csvEsc(pm.labelAr)},${inv.currency},${r2(inv.totalUsd)},${r2(inv.paidUsd)},${r2(inv.remainingUsd)},${r2(inv.totalProfitUsd)}"
                )
            }
        }
        file.writeText(lines.joinToString("\n"), Charsets.UTF_8)
        return file
    }

    fun exportStocktakeCsv(snapshot: ComprehensiveAccountingSnapshot): File {
        val dir = reportsDir()
        val file = File(dir, "MAMO_Stocktake_${System.currentTimeMillis()}.csv")
        val lines = buildList {
            add("\uFEFFالصنف,الفئة,الكمية,الوحدة,متوسط التكلفة USD,سعر الجملة USD,سعر المفرق USD,قيمة التكلفة USD,قيمة المبيع USD,الربح المتوقع USD,الحالة")
            snapshot.stocktake.rows.forEach { row ->
                add(
                    "${csvEsc(row.product.name)},${csvEsc(row.categoryName)},${r2(row.product.quantity)},${csvEsc(row.product.unit)},${r2(row.effectiveUnitCostUsd)},${r2(row.wholesalePriceUsd)},${r2(row.retailPriceUsd)},${r2(row.costValueUsd)},${r2(row.retailValueUsd)},${r2(row.expectedProfitUsd)},${csvEsc(row.healthStatus.labelAr)}"
                )
            }
        }
        file.writeText(lines.joinToString("\n"), Charsets.UTF_8)
        return file
    }

    fun saveMonthlyArchiveCopy(
        snapshot: ComprehensiveAccountingSnapshot,
        settings: StoreSettingsEntity,
        primaryCurrency: CurrencyCode,
        numeralStyle: NumeralStyle,
        customPdfWriter: ((File) -> Unit)? = null
    ): ArchivedMonthlyReportFile {
        val dir = archiveDir()
        val stamp = System.currentTimeMillis()
        val safeMonth = snapshot.filter.monthKey.replace(Regex("[^a-zA-Z0-9._\\-]"), "_")
        val pdfName = "Archive_${safeMonth}_$stamp.pdf"
        val pdfFile = if (customPdfWriter != null) {
            File(dir, pdfName).also { customPdfWriter(it) }
        } else {
            generateMonthlyReportPdf(
                snapshot = snapshot,
                settings = settings,
                primaryCurrency = primaryCurrency,
                numeralStyle = numeralStyle,
                targetDir = dir,
                customFileName = pdfName
            )
        }
        val meta = MonthlyArchiveMetadata(
            monthKey = snapshot.filter.monthKey,
            periodLabel = snapshot.periodLabelAr,
            createdAt = stamp,
            totalSalesUsd = snapshot.totalSalesUsd,
            totalPurchasesUsd = snapshot.totalPurchasesUsd,
            grossProfitUsd = snapshot.grossProfitUsd,
            netProfitUsd = snapshot.netProfitUsd,
            operatingExpensesUsd = snapshot.operatingExpensesUsd,
            ownerWithdrawalsUsd = snapshot.ownerWithdrawalsUsd,
            cashBoxBalanceUsd = snapshot.cashBoxBalanceUsd,
            inventoryCostValueUsd = snapshot.inventoryCostValueUsd,
            currentCapitalEquityUsd = snapshot.currentCapitalEquityUsd,
            customerReceivablesUsd = snapshot.customerReceivablesUsd,
            supplierPayablesUsd = snapshot.supplierPayablesUsd
        )
        File(dir, "Archive_${safeMonth}_$stamp.json").writeText(
            Json { prettyPrint = true }.encodeToString(meta),
            Charsets.UTF_8
        )
        return ArchivedMonthlyReportFile(
            fileName = pdfFile.name,
            filePath = pdfFile.absolutePath,
            periodLabel = snapshot.periodLabelAr,
            formatLabel = "PDF + JSON",
            createdAt = pdfFile.lastModified(),
            sizeBytes = pdfFile.length()
        )
    }

    fun listMonthlyArchives(): List<ArchivedMonthlyReportFile> {
        val dir = archiveDir()
        val files = dir.listFiles()?.filter { it.isFile && it.extension.equals("pdf", ignoreCase = true) }
            .orEmpty()
            .sortedByDescending { it.lastModified() }
        return files.map { pdf ->
            val metaFile = File(dir, pdf.nameWithoutExtension + ".json")
            val meta = runCatching {
                if (metaFile.exists()) Json { ignoreUnknownKeys = true }.decodeFromString<MonthlyArchiveMetadata>(metaFile.readText())
                else null
            }.getOrNull()
            ArchivedMonthlyReportFile(
                fileName = pdf.name,
                filePath = pdf.absolutePath,
                periodLabel = meta?.periodLabel ?: pdf.nameWithoutExtension,
                formatLabel = if (metaFile.exists()) "نسخة شهرية PDF + JSON" else "PDF",
                createdAt = meta?.createdAt ?: pdf.lastModified(),
                sizeBytes = pdf.length()
            )
        }
    }

    fun deleteMonthlyArchive(filePath: String): Boolean {
        val pdf = File(filePath)
        val jsonMate = File(pdf.parentFile, pdf.nameWithoutExtension + ".json")
        if (jsonMate.exists()) jsonMate.delete()
        return pdf.delete()
    }

    // --- PDF Drawing Helpers ---

    private fun drawLuxuryHeader(
        canvas: Canvas,
        title: String,
        subtitle: String,
        settings: StoreSettingsEntity,
        tf: Typeface,
        pageNum: Int
    ) {
        val paperPaint = Paint().apply { color = paperBg }
        canvas.drawRect(0f, 0f, pageWidth.toFloat(), pageHeight.toFloat(), paperPaint)

        val bannerPaint = Paint().apply {
            shader = LinearGradient(
                0f, 0f, pageWidth.toFloat(), 118f,
                charcoalDark, charcoalMid, Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, pageWidth.toFloat(), 116f, bannerPaint)

        val goldStripe = Paint().apply { color = goldRich }
        canvas.drawRect(0f, 114f, pageWidth.toFloat(), 118f, goldStripe)

        // Emblem on left
        drawMamoEmblem(canvas, 68f, 58f, 34f)

        val storeName = settings.storeName.ifBlank { "متجر خردوات المامو" }
        val ownerName = settings.ownerName.ifBlank { "أحمد نوار المامو" }
        val storeTitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(tf, Typeface.BOLD)
            textSize = 17f
            color = goldSoft
        }
        val docTitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(tf, Typeface.BOLD)
            textSize = 13.5f
            color = Color.WHITE
        }
        val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = tf
            textSize = 9.5f
            color = Color.parseColor("#CBD5E1")
        }

        drawTextRtl(canvas, "$storeName — إدارة $ownerName", 116f, 16f, pageWidth - 144, storeTitlePaint)
        drawTextRtl(canvas, title, 116f, 44f, pageWidth - 144, docTitlePaint)
        drawTextRtl(canvas, subtitle, 116f, 68f, pageWidth - 144, subPaint)
        drawTextRtl(
            canvas,
            "تاريخ الإنشاء: ${CurrencyUtils.formatDateTime(System.currentTimeMillis())} • صفحة $pageNum",
            116f,
            88f,
            pageWidth - 144,
            subPaint
        )
    }

    private fun drawContinuationHeader(canvas: Canvas, title: String, tf: Typeface, pageNum: Int) {
        canvas.drawRect(0f, 0f, pageWidth.toFloat(), pageHeight.toFloat(), Paint().apply { color = paperBg })
        canvas.drawRect(0f, 0f, pageWidth.toFloat(), 40f, Paint().apply { color = charcoalDark })
        canvas.drawRect(0f, 40f, pageWidth.toFloat(), 43f, Paint().apply { color = goldRich })
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(tf, Typeface.BOLD)
            textSize = 11.5f
            color = goldSoft
        }
        drawTextRtl(canvas, "$title (صفحة $pageNum)", marginX, 11f, contentWidth.toInt(), tp)
    }

    private fun drawLuxuryFooter(canvas: Canvas, settings: StoreSettingsEntity, tf: Typeface, pageNum: Int) {
        val linePaint = Paint().apply { color = goldRich; strokeWidth = 1.5f }
        canvas.drawLine(marginX, pageHeight - 36f, pageWidth - marginX, pageHeight - 36f, linePaint)
        val fp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = tf
            textSize = 8.5f
            color = inkMuted
        }
        val storeName = settings.storeName.ifBlank { "متجر خردوات المامو" }
        val owner = settings.ownerName.ifBlank { "أحمد نوار المامو" }
        drawTextCenter(
            canvas,
            "$storeName • إدارة $owner • نظام المحاسبة المحلي المعتمد (SQLite) • صفحة $pageNum",
            marginX,
            pageHeight - 26f,
            contentWidth.toInt(),
            fp
        )
    }

    private fun drawMamoEmblem(canvas: Canvas, cx: Float, cy: Float, radius: Float) {
        val ringFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = charcoalMid }
        val ringStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = goldRich
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
        }
        canvas.drawCircle(cx, cy, radius, ringFill)
        canvas.drawCircle(cx, cy, radius, ringStroke)

        val gearStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = goldSoft
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        val teeth = 10
        val path = Path()
        for (i in 0 until teeth * 2) {
            val angle = Math.toRadians(i * (360.0 / (teeth * 2)))
            val r = if (i % 2 == 0) radius * 0.68f else radius * 0.54f
            val px = cx + (r * cos(angle)).toFloat()
            val py = cy + (r * sin(angle)).toFloat()
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
        canvas.drawPath(path, gearStroke)

        val letterPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.DEFAULT_BOLD
            textSize = 13f
            color = goldSoft
        }
        drawTextCenter(canvas, "M", cx - 12f, cy - 8f, 24, letterPaint)
    }

    private fun drawSectionTitle(canvas: Canvas, y: Float, title: String, tf: Typeface): Float {
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = charcoalDark }
        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = goldRich }
        canvas.drawRoundRect(RectF(marginX, y, pageWidth - marginX, y + 24f), 6f, 6f, bgPaint)
        canvas.drawRect(pageWidth - marginX - 5f, y, pageWidth - marginX, y + 24f, accentPaint)
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(tf, Typeface.BOLD)
            textSize = 11f
            color = goldSoft
        }
        drawTextRtl(canvas, title, marginX + 10f, y + 5f, contentWidth.toInt() - 22, tp)
        return y + 28f
    }

    private fun drawKeyValueRow(
        canvas: Canvas,
        y: Float,
        key: String,
        value: String,
        shaded: Boolean,
        tf: Typeface
    ): Float {
        val bg = Paint().apply { color = if (shaded) rowTint else Color.WHITE }
        canvas.drawRect(marginX, y, pageWidth - marginX, y + 20f, bg)
        val kp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = tf
            textSize = 9.5f
            color = inkDark
        }
        val vp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(tf, Typeface.BOLD)
            textSize = 9.5f
            color = charcoalDark
        }
        // Key on right half, value on left half (Arabic RTL)
        drawTextRtl(canvas, key, marginX + 275f, y + 4f, 255, kp)
        drawTextLtr(canvas, value, marginX + 8f, y + 4f, 260, vp)
        return y + 20f
    }

    private fun drawMonthlyComparisonChartOnPdf(
        canvas: Canvas,
        topY: Float,
        snapshot: ComprehensiveAccountingSnapshot,
        tf: Typeface,
        style: NumeralStyle
    ): Float {
        val box = RectF(marginX, topY, pageWidth - marginX, topY + 210f)
        canvas.drawRoundRect(box, 10f, 10f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
        canvas.drawRoundRect(box, 10f, 10f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1"); this.style = Paint.Style.STROKE; strokeWidth = 1f
        })

        val series = snapshot.monthlySeries
        if (series.isEmpty()) return box.bottom + 8f

        val maxVal = max(1.0, series.maxOf { maxOf(it.salesUsd, it.purchasesUsd, abs(it.netProfitUsd), 1.0) })
        val chartLeft = box.left + 24f
        val chartRight = box.right - 20f
        val chartTop = box.top + 28f
        val chartBottom = box.bottom - 42f
        val chartH = chartBottom - chartTop

        val axisPaint = Paint().apply { color = Color.parseColor("#E2E8F0"); strokeWidth = 1f }
        for (i in 0..3) {
            val ly = chartTop + chartH * (i / 3f)
            canvas.drawLine(chartLeft, ly, chartRight, ly, axisPaint)
        }

        val groupW = (chartRight - chartLeft) / series.size
        val barW = (groupW * 0.22f).coerceAtMost(18f)
        val salesPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cobaltBlue }
        val purchPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = amberWarn }
        val profitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = profitGreen }
        val lossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = lossRed }

        val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = tf; textSize = 8f; color = inkDark }

        series.forEachIndexed { i, pt ->
            val cx = chartLeft + groupW * i + groupW / 2f
            val hSales = ((pt.salesUsd / maxVal) * chartH).toFloat().coerceIn(2f, chartH)
            val hPurch = ((pt.purchasesUsd / maxVal) * chartH).toFloat().coerceIn(2f, chartH)
            val hProf = ((abs(pt.netProfitUsd) / maxVal) * chartH).toFloat().coerceIn(2f, chartH)

            canvas.drawRect(cx - barW * 1.6f, chartBottom - hSales, cx - barW * 0.6f, chartBottom, salesPaint)
            canvas.drawRect(cx - barW * 0.5f, chartBottom - hPurch, cx + barW * 0.5f, chartBottom, purchPaint)
            canvas.drawRect(cx + barW * 0.6f, chartBottom - hProf, cx + barW * 1.6f, chartBottom, if (pt.netProfitUsd >= 0) profitPaint else lossPaint)

            drawTextCenter(canvas, pt.labelAr.take(8), cx - groupW / 2f, chartBottom + 4f, groupW.toInt(), labelPaint)
        }

        val legendY = box.bottom - 18f
        drawTextCenter(
            canvas,
            "■ المبيعات (أزرق)   ■ المشتريات (برتقالي)   ■ صافي الربح (أخضر/أحمر)   • القيم بالدولار (${CurrencyUtils.formatAmount(maxVal, CurrencyCode.USD, style)} max)",
            box.left + 8f,
            legendY,
            contentWidth.toInt() - 16,
            labelPaint
        )
        return box.bottom + 8f
    }

    private fun drawCashFlowChartOnPdf(
        canvas: Canvas,
        topY: Float,
        snapshot: ComprehensiveAccountingSnapshot,
        tf: Typeface,
        style: NumeralStyle
    ): Float {
        val box = RectF(marginX, topY, pageWidth - marginX, topY + 200f)
        canvas.drawRoundRect(box, 10f, 10f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
        canvas.drawRoundRect(box, 10f, 10f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1"); this.style = Paint.Style.STROKE; strokeWidth = 1f
        })

        val series = snapshot.monthlySeries
        if (series.isEmpty()) return box.bottom + 8f

        val maxVal = max(1.0, series.maxOf { maxOf(it.cashInUsd, it.cashOutUsd, it.expensesUsd + it.withdrawalsUsd, 1.0) })
        val chartLeft = box.left + 24f
        val chartRight = box.right - 20f
        val chartTop = box.top + 26f
        val chartBottom = box.bottom - 42f
        val chartH = chartBottom - chartTop

        val groupW = (chartRight - chartLeft) / series.size
        val barW = (groupW * 0.25f).coerceAtMost(20f)
        val inPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = profitGreen }
        val outPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = lossRed }
        val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = tf; textSize = 8f; color = inkDark }

        series.forEachIndexed { i, pt ->
            val cx = chartLeft + groupW * i + groupW / 2f
            val hIn = ((pt.cashInUsd / maxVal) * chartH).toFloat().coerceIn(2f, chartH)
            val hOut = ((pt.cashOutUsd / maxVal) * chartH).toFloat().coerceIn(2f, chartH)
            canvas.drawRect(cx - barW * 1.1f, chartBottom - hIn, cx - 2f, chartBottom, inPaint)
            canvas.drawRect(cx + 2f, chartBottom - hOut, cx + barW * 1.1f, chartBottom, outPaint)
            drawTextCenter(canvas, pt.labelAr.take(8), cx - groupW / 2f, chartBottom + 4f, groupW.toInt(), labelPaint)
        }

        drawTextCenter(
            canvas,
            "■ المقبوضات النقدية (أخضر)   ■ المدفوعات النقدية (أحمر)   • الحد الأعلى: ${fmtUsd(maxVal, style)}",
            box.left + 8f,
            box.bottom - 18f,
            contentWidth.toInt() - 16,
            labelPaint
        )
        return box.bottom + 8f
    }

    private fun drawHorizontalCategoryBarsOnPdf(
        canvas: Canvas,
        topY: Float,
        snapshot: ComprehensiveAccountingSnapshot,
        primaryCurrency: CurrencyCode,
        style: NumeralStyle,
        tf: Typeface
    ): Float {
        val items = snapshot.whereMoneyWent.categorySummaries.take(9)
        val height = (items.size.coerceAtLeast(1) * 28f) + 32f
        val box = RectF(marginX, topY, pageWidth - marginX, topY + height)
        canvas.drawRoundRect(box, 10f, 10f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })

        val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = tf; textSize = 9f; color = inkDark }
        if (items.isEmpty()) {
            drawTextCenter(canvas, "لا توجد مصاريف أو سحوبات مسجلة في هذه الفترة", box.left, topY + 20f, contentWidth.toInt(), labelPaint)
            return box.bottom + 8f
        }

        val maxCat = max(1.0, items.maxOf { it.totalUsd })
        var rowY = topY + 14f
        items.forEach { cat ->
            val barColor = if (cat.isWithdrawal) goldRich else charcoalMid
            val ratio = (cat.totalUsd / maxCat).toFloat().coerceIn(0.03f, 1f)
            val barMaxW = 220f
            val barLeft = box.left + 14f
            canvas.drawRoundRect(
                RectF(barLeft, rowY + 3f, barLeft + barMaxW, rowY + 15f),
                4f, 4f,
                Paint().apply { color = rowTint }
            )
            canvas.drawRoundRect(
                RectF(barLeft, rowY + 3f, barLeft + barMaxW * ratio, rowY + 15f),
                4f, 4f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = barColor }
            )
            drawTextRtl(
                canvas,
                "${cat.categoryName} (${CurrencyUtils.formatPercent(cat.percentOfTotalOutflows, style)}): ${fmtDual(cat.totalUsd, snapshot.exchangeRateUsed, primaryCurrency, style)}",
                barLeft + barMaxW + 10f,
                rowY + 2f,
                (contentWidth - barMaxW - 36f).toInt(),
                labelPaint
            )
            rowY += 26f
        }
        return box.bottom + 8f
    }

    private fun drawCapitalStructureChartOnPdf(
        canvas: Canvas,
        topY: Float,
        snapshot: ComprehensiveAccountingSnapshot,
        primaryCurrency: CurrencyCode,
        style: NumeralStyle,
        tf: Typeface
    ) {
        val bs = snapshot.capitalSheet
        val rows = listOf(
            Triple("النقد في الصندوق", bs.cashOnHandUsd.coerceAtLeast(0.0), profitGreen),
            Triple("المخزون بالتكلفة", bs.inventoryAtCostUsd.coerceAtLeast(0.0), cobaltBlue),
            Triple("ديون الزبائن (لك)", bs.customerReceivablesUsd.coerceAtLeast(0.0), goldRich),
            Triple("ديون الموردين (عليك)", bs.supplierPayablesUsd.coerceAtLeast(0.0), lossRed),
            Triple("صافي حقوق الملكية", bs.netOwnerEquityUsd.coerceAtLeast(0.0), charcoalDark)
        )
        val maxV = max(1.0, rows.maxOf { it.second })
        var y = topY + 8f
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = tf; textSize = 9.5f; color = inkDark }
        rows.forEach { (label, valUsd, col) ->
            val ratio = (valUsd / maxV).toFloat().coerceIn(0.02f, 1f)
            val barMaxW = 240f
            val barLeft = marginX + 10f
            canvas.drawRoundRect(RectF(barLeft, y + 3f, barLeft + barMaxW, y + 16f), 4f, 4f, Paint().apply { color = rowTint })
            canvas.drawRoundRect(RectF(barLeft, y + 3f, barLeft + barMaxW * ratio, y + 16f), 4f, 4f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = col })
            drawTextRtl(
                canvas,
                "$label: ${fmtDual(valUsd, snapshot.exchangeRateUsed, primaryCurrency, style)}",
                barLeft + barMaxW + 12f,
                y + 2f,
                (contentWidth - barMaxW - 32f).toInt(),
                tp
            )
            y += 28f
        }
    }

    private fun drawTextRtl(canvas: Canvas, text: String, x: Float, y: Float, width: Int, paint: TextPaint) {
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width.coerceAtLeast(10))
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setTextDirection(TextDirectionHeuristics.RTL)
            .setIncludePad(false)
            .build()
        canvas.save()
        canvas.translate(x, y)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun drawTextLtr(canvas: Canvas, text: String, x: Float, y: Float, width: Int, paint: TextPaint) {
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width.coerceAtLeast(10))
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR)
            .setIncludePad(false)
            .build()
        canvas.save()
        canvas.translate(x, y)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun drawTextCenter(canvas: Canvas, text: String, x: Float, y: Float, width: Int, paint: TextPaint) {
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width.coerceAtLeast(10))
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_RTL)
            .setIncludePad(false)
            .build()
        canvas.save()
        canvas.translate(x, y)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun r2(v: Double): String = String.format(Locale.US, "%.2f", v)

    private fun csvEsc(v: String): String {
        val escaped = v.replace("\"", "\"\"")
        return "\"$escaped\""
    }
}
