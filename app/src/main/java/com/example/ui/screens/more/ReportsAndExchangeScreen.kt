package com.example.ui.screens.more

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.InvoiceEntity
import com.example.data.local.StoreMemberEntity
import com.example.domain.model.*
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.ExchangeRateEditDialog
import com.example.ui.screens.reports.ComprehensiveAccountingHub
import com.example.ui.theme.*
import com.example.ui.viewmodel.StoreDataState
import com.example.utils.ArchivedMonthlyReportFile
import java.util.Calendar
import java.util.TimeZone

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportsAndExchangeScreen(
    initialTab: Int = 0, // 0=ComprehensiveAccounting, 1=ProfitReport, 2=ExchangeRates
    initialComprehensiveSubTab: Int = 0,
    state: StoreDataState,
    member: StoreMemberEntity,
    latestRate: Double,
    archivedReports: List<ArchivedMonthlyReportFile> = emptyList(),
    isAccountingExportBusy: Boolean = false,
    onSaveExchangeRate: (Double, String, String) -> Unit,
    onExportPdf: (String, List<String>) -> Unit,
    onExportCsv: (String, String, List<String>) -> Unit,
    onCommitPhysicalStocktake: (Map<String, Double>, String) -> Unit = { _, _ -> },
    onExportMonthlyPdf: (ComprehensiveAccountingSnapshot, Boolean) -> Unit = { _, _ -> },
    onExportStocktakePdf: (ComprehensiveAccountingSnapshot, String, Boolean) -> Unit = { _, _, _ -> },
    onExportChartsPdf: (ComprehensiveAccountingSnapshot, Boolean) -> Unit = { _, _ -> },
    onExportAccountingCsv: (ComprehensiveAccountingSnapshot, String) -> Unit = { _, _ -> },
    onSaveArchiveCopy: (ComprehensiveAccountingSnapshot) -> Unit = {},
    onShareArchive: (String) -> Unit = {},
    onPrintArchive: (String) -> Unit = {},
    onDeleteArchive: (String) -> Unit = {},
    onPrintInvoice: (InvoiceEntity, com.example.utils.InvoiceManualPrintOptions) -> Unit = { _, _ -> },
    onShareInvoicePdf: (InvoiceEntity, com.example.utils.InvoiceManualPrintOptions) -> Unit = { _, _ -> },
    onCancelInvoice: (String) -> Unit = {}
) {
    val ext = AlMamoColors.current
    val isAdmin = member.role == "admin"
    val canViewReports = isAdmin || member.canViewReports
    val canViewCost = isAdmin || member.canViewCostPrice
    val canViewProfit = isAdmin || member.canViewProfit
    val primaryCurrency = CurrencyCode.fromString(state.settings.primaryCurrency)
    val numeralStyle = NumeralStyle.fromString(state.settings.numeralStyle)
    val profitMode = ProfitPercentMode.fromString(state.settings.profitPercentMode)

    var subTab by remember(initialTab, canViewReports) {
        mutableIntStateOf(if (canViewReports) initialTab.coerceIn(0, 2) else 2)
    }
    // 1=Today, 7=Weekly, 30=Monthly, 90=3Months, 0=All, -1=Custom Calendar Range
    var periodDays by remember { mutableIntStateOf(30) }
    var customFromMillis by remember { mutableStateOf<Long?>(null) }
    var customToMillis by remember { mutableStateOf<Long?>(null) }
    var showCustomRangePicker by remember { mutableStateOf(false) }

    var selectedCategoryId by remember { mutableStateOf<String?>(null) }
    var selectedWorkerUid by remember { mutableStateOf<String?>(null) }
    var showAddRateDialog by remember { mutableStateOf(false) }
    var editingRatePreset by remember { mutableStateOf<Pair<Double, String>?>(null) }

    val (fromMillis, toMillis) = remember(periodDays, customFromMillis, customToMillis) {
        when (periodDays) {
            -1 -> customFromMillis to customToMillis
            0 -> null to null
            1 -> {
                val cal = Calendar.getInstance().apply {
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                cal.timeInMillis to null
            }
            else -> (System.currentTimeMillis() - periodDays.toLong() * 24L * 3600L * 1000L) to null
        }
    }

    val periodSummary = remember(
        state.invoices,
        state.allInvoiceItems,
        state.exchangeRates,
        state.products,
        fromMillis,
        toMillis,
        selectedCategoryId,
        selectedWorkerUid
    ) {
        AnalyticsCalculator.computePeriodFinancialSummary(
            invoices = state.invoices,
            invoiceItems = state.allInvoiceItems,
            exchangeRates = state.exchangeRates,
            fromMillis = fromMillis,
            toMillis = toMillis,
            workerUid = selectedWorkerUid,
            categoryId = selectedCategoryId,
            products = state.products
        )
    }

    val workerRows = remember(state.invoices, state.allInvoiceItems, state.exchangeRates, fromMillis, toMillis) {
        AnalyticsCalculator.computeWorkerPerformance(
            invoices = state.invoices,
            invoiceItems = state.allInvoiceItems,
            exchangeRates = state.exchangeRates,
            fromMillis = fromMillis,
            toMillis = toMillis
        )
    }

    val rows = remember(
        state.products,
        state.categories,
        state.invoices,
        state.allInvoiceItems,
        state.exchangeRates,
        fromMillis,
        toMillis,
        selectedCategoryId,
        selectedWorkerUid
    ) {
        AnalyticsCalculator.computeProductPerformance(
            products = state.products,
            categories = state.categories,
            invoices = state.invoices,
            invoiceItems = state.allInvoiceItems,
            fromMillis = fromMillis,
            toMillis = toMillis,
            workerUid = selectedWorkerUid,
            categoryId = selectedCategoryId,
            exchangeRates = state.exchangeRates
        )
    }

    val overallPct = CurrencyUtils.calculateProfitPercent(
        periodSummary.profitUsd,
        periodSummary.costUsd,
        periodSummary.revenueUsd,
        profitMode
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        if (canViewReports) {
            TabRow(selectedTabIndex = subTab) {
                Tab(
                    selected = subTab == 0,
                    onClick = { subTab = 0 },
                    text = { Text("التقارير الشاملة", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.testTag("tab_comprehensive_accounting")
                )
                Tab(
                    selected = subTab == 1,
                    onClick = { subTab = 1 },
                    text = { Text("ربحية الأصناف", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.testTag("tab_item_profit_report")
                )
                Tab(
                    selected = subTab == 2,
                    onClick = { subTab = 2 },
                    text = { Text("أسعار الصرف", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.testTag("tab_exchange_rates")
                )
            }
        }

        if (subTab == 0 && canViewReports) {
            ComprehensiveAccountingHub(
                state = state,
                member = member,
                latestRate = latestRate,
                archivedReports = archivedReports,
                isExportBusy = isAccountingExportBusy,
                initialSubTab = initialComprehensiveSubTab,
                onCommitPhysicalStocktake = onCommitPhysicalStocktake,
                onExportMonthlyPdf = onExportMonthlyPdf,
                onExportStocktakePdf = onExportStocktakePdf,
                onExportChartsPdf = onExportChartsPdf,
                onExportCsv = onExportAccountingCsv,
                onSaveArchiveCopy = onSaveArchiveCopy,
                onShareArchive = onShareArchive,
                onPrintArchive = onPrintArchive,
                onDeleteArchive = onDeleteArchive,
                onPrintInvoice = onPrintInvoice,
                onShareInvoicePdf = onShareInvoicePdf,
                onCancelInvoice = onCancelInvoice
            )
        } else if (subTab == 1 && canViewReports) {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Text(
                        "ماذا أبيع وماذا أربح وماذا أخسر",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                // Period Filter Strip (1d / 7d / 30d / 90d / All / Custom Calendar)
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            1 to "يومي",
                            7 to "أسبوعي (7 أيام)",
                            30 to "شهري (30 يوم)",
                            90 to "3 أشهر (90 يوم)",
                            0 to "الكل"
                        ).forEach { (days, label) ->
                            item {
                                FilterChip(
                                    selected = periodDays == days,
                                    onClick = { periodDays = days },
                                    label = { Text(label) },
                                    modifier = Modifier.testTag("report_period_$days")
                                )
                            }
                        }
                        item {
                            val customLabel = if (periodDays == -1 && customFromMillis != null) {
                                val fromStr = CurrencyUtils.todayDateKey(customFromMillis!!)
                                val toStr = customToMillis?.let { CurrencyUtils.todayDateKey(it) } ?: fromStr
                                "$fromStr → $toStr"
                            } else {
                                "تقويم مخصص"
                            }
                            FilterChip(
                                selected = periodDays == -1,
                                onClick = { showCustomRangePicker = true },
                                leadingIcon = {
                                    Icon(Icons.Default.DateRange, contentDescription = null, modifier = Modifier.size(16.dp))
                                },
                                label = { Text(customLabel) },
                                modifier = Modifier.testTag("report_period_custom")
                            )
                        }
                    }
                }

                // Category Chips
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            FilterChip(
                                selected = selectedCategoryId == null,
                                onClick = { selectedCategoryId = null },
                                label = { Text("كل الفئات") }
                            )
                        }
                        items(state.categories, key = { it.id }) { cat ->
                            FilterChip(
                                selected = selectedCategoryId == cat.id,
                                onClick = { selectedCategoryId = if (selectedCategoryId == cat.id) null else cat.id },
                                label = { Text(cat.name) }
                            )
                        }
                    }
                }

                // Worker Filter Chips (Admin)
                if (isAdmin && state.members.isNotEmpty()) {
                    item {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            item {
                                FilterChip(
                                    selected = selectedWorkerUid == null,
                                    onClick = { selectedWorkerUid = null },
                                    label = { Text("كل البائعين") }
                                )
                            }
                            items(state.members, key = { it.id }) { m ->
                                FilterChip(
                                    selected = selectedWorkerUid == m.id,
                                    onClick = { selectedWorkerUid = if (selectedWorkerUid == m.id) null else m.id },
                                    label = { Text(m.displayName) }
                                )
                            }
                        }
                    }
                }

                // Unified Financial Totals Card (USD + Isolated Daily SYP)
                item {
                    ElevatedCard(
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth().testTag("report_summary_card")
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                "ملخص الفترة (${periodSummary.invoiceCount} فاتورة بيع/مرتجع)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            ReportTotalRow(
                                label = "إجمالي المبيعات",
                                valueUsd = CurrencyUtils.formatAmount(periodSummary.revenueUsd, CurrencyCode.USD, numeralStyle),
                                valueSyp = CurrencyUtils.formatAmount(periodSummary.revenueSyp, CurrencyCode.SYP, numeralStyle),
                                color = MaterialTheme.colorScheme.primary
                            )
                            if (canViewCost) {
                                ReportTotalRow(
                                    label = "إجمالي تكلفة البضاعة (COGS)",
                                    valueUsd = CurrencyUtils.formatAmount(periodSummary.costUsd, CurrencyCode.USD, numeralStyle),
                                    valueSyp = CurrencyUtils.formatAmount(periodSummary.costSyp, CurrencyCode.SYP, numeralStyle),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            if (canViewProfit) {
                                ReportTotalRow(
                                    label = "صافي الربح (${CurrencyUtils.formatPercent(overallPct, numeralStyle)})",
                                    valueUsd = CurrencyUtils.formatAmount(periodSummary.profitUsd, CurrencyCode.USD, numeralStyle),
                                    valueSyp = CurrencyUtils.formatAmount(periodSummary.profitSyp, CurrencyCode.SYP, numeralStyle),
                                    color = if (periodSummary.profitUsd >= 0) ext.profit else ext.loss
                                )
                            }
                            Text(
                                "كل يوم يحتفظ بسعر صرفه المثبت على فواتيره دون أي خلط مع أسعار الأيام الأخرى.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(2.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedButton(
                                    onClick = {
                                        val lines = buildList {
                                            add(
                                                "الملخص (${periodSummary.invoiceCount} فاتورة): مبيع ${CurrencyUtils.formatAmount(periodSummary.revenueUsd, CurrencyCode.USD, numeralStyle)} / ${CurrencyUtils.formatAmount(periodSummary.revenueSyp, CurrencyCode.SYP, numeralStyle)}"
                                            )
                                            if (canViewCost) {
                                                add("التكلفة: ${CurrencyUtils.formatAmount(periodSummary.costUsd, CurrencyCode.USD, numeralStyle)} / ${CurrencyUtils.formatAmount(periodSummary.costSyp, CurrencyCode.SYP, numeralStyle)}")
                                            }
                                            if (canViewProfit) {
                                                add("صافي الربح: ${CurrencyUtils.formatAmount(periodSummary.profitUsd, CurrencyCode.USD, numeralStyle)} / ${CurrencyUtils.formatAmount(periodSummary.profitSyp, CurrencyCode.SYP, numeralStyle)}")
                                            }
                                            if (isAdmin && workerRows.isNotEmpty()) {
                                                add("--- أرباح البائعين ---")
                                                workerRows.forEach { w ->
                                                    val wProf = if (canViewProfit) " | ربح: ${CurrencyUtils.formatAmount(w.totalProfitUsd, CurrencyCode.USD, numeralStyle)} (${CurrencyUtils.formatAmount(w.totalProfitSyp, CurrencyCode.SYP, numeralStyle)})" else ""
                                                    add("${w.workerName} (${w.invoiceCount} فاتورة) | مبيع: ${CurrencyUtils.formatAmount(w.totalSalesUsd, CurrencyCode.USD, numeralStyle)}$wProf")
                                                }
                                            }
                                            add("--- تفاصيل الأصناف والأدوات ---")
                                            rows.forEach { r ->
                                                val profText = if (canViewProfit) {
                                                    " | ربح: ${CurrencyUtils.formatAmount(r.profitUsd, CurrencyCode.USD, numeralStyle)} (${CurrencyUtils.formatAmount(r.profitSyp, CurrencyCode.SYP, numeralStyle)})"
                                                } else ""
                                                add("${r.productName} (${r.categoryName}) | كمية: ${CurrencyUtils.formatQuantity(r.quantitySold, numeralStyle)} | مبيع: ${CurrencyUtils.formatAmount(r.revenueUsd, CurrencyCode.USD, numeralStyle)}$profText")
                                            }
                                        }
                                        onExportPdf("تقرير المبيعات والأرباح التفصيلي", lines.ifEmpty { listOf("لا توجد بيانات") })
                                    },
                                    modifier = Modifier.weight(1f).height(48.dp)
                                ) {
                                    Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("تصدير PDF")
                                }
                                Button(
                                    onClick = {
                                        val csvRows = rows.map { r ->
                                            "${r.productName},${r.categoryName},${r.quantitySold},${r.revenueUsd},${r.revenueSyp},${if (canViewCost) r.costUsd else 0.0},${if (canViewCost) r.costSyp else 0.0},${if (canViewProfit) r.profitUsd else 0.0},${if (canViewProfit) r.profitSyp else 0.0}"
                                        }
                                        onExportCsv(
                                            "almamo_profit_report_${System.currentTimeMillis()}.csv",
                                            "الصنف,الفئة,الكمية المباعة,المبيعات USD,المبيعات SYP,التكلفة USD,التكلفة SYP,الربح USD,الربح SYP",
                                            csvRows
                                        )
                                    },
                                    modifier = Modifier.weight(1f).height(48.dp)
                                ) {
                                    Icon(Icons.Default.TableChart, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("تصدير Excel")
                                }
                            }
                        }
                    }
                }

                // Per-Seller Profit Card
                if (isAdmin && workerRows.isNotEmpty() && selectedCategoryId == null) {
                    item {
                        ElevatedCard(
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth().testTag("seller_profit_card")
                        ) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "أرباح البائعين والموظفين",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        "اضغط للتصفية حسب البائع",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                workerRows.forEach { w ->
                                    val wPct = CurrencyUtils.calculateProfitPercent(
                                        w.totalProfitUsd, w.totalCostUsd, w.totalSalesUsd, profitMode
                                    )
                                    val isSelected = selectedWorkerUid == w.workerUid
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                                        border = BorderStroke(
                                            1.dp,
                                            if (isSelected) MaterialTheme.colorScheme.primary else ext.cardBorder
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                selectedWorkerUid = if (isSelected) null else w.workerUid
                                            }
                                    ) {
                                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Row(
                                                Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(w.workerName, fontWeight = FontWeight.Bold)
                                                Text(
                                                    "${w.invoiceCount} فاتورة",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            Row(
                                                Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text(
                                                    "مبيعات: ${CurrencyUtils.formatAmount(w.totalSalesUsd, CurrencyCode.USD, numeralStyle)} • ${CurrencyUtils.formatAmount(w.totalSalesSyp, CurrencyCode.SYP, numeralStyle)}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                            if (canViewCost) {
                                                Text(
                                                    "تكلفة البضاعة: ${CurrencyUtils.formatAmount(w.totalCostUsd, CurrencyCode.USD, numeralStyle)} • ${CurrencyUtils.formatAmount(w.totalCostSyp, CurrencyCode.SYP, numeralStyle)}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            if (canViewProfit) {
                                                Text(
                                                    "صافي ربح البائع (${CurrencyUtils.formatPercent(wPct, numeralStyle)}): ${CurrencyUtils.formatAmount(w.totalProfitUsd, CurrencyCode.USD, numeralStyle)} • ${CurrencyUtils.formatAmount(w.totalProfitSyp, CurrencyCode.SYP, numeralStyle)}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (w.totalProfitUsd >= 0) ext.profit else ext.loss
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Product / Hardware Tool Profit Breakdown
                item {
                    Text(
                        "أرباح كل أداة وصنف (${rows.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (rows.isEmpty()) {
                    item {
                        EmptyStateCard(
                            icon = Icons.Default.Analytics,
                            title = "لا توجد مبيعات في هذه الفترة",
                            subtitle = "غيّر الفلتر الزمني أو التقويم أو سجّل فواتير بيع لتظهر هنا."
                        )
                    }
                } else {
                    items(rows, key = { it.productId }) { r ->
                        val rowPct = CurrencyUtils.calculateProfitPercent(r.profitUsd, r.costUsd, r.revenueUsd, profitMode)
                        ElevatedCard(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(r.productName, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                    Text(
                                        "الكمية: ${CurrencyUtils.formatQuantity(r.quantitySold, numeralStyle)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Text(r.categoryName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    "المبيع: ${CurrencyUtils.formatAmount(r.revenueUsd, CurrencyCode.USD, numeralStyle)} • ${CurrencyUtils.formatAmount(r.revenueSyp, CurrencyCode.SYP, numeralStyle)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                if (canViewCost) {
                                    Text(
                                        "التكلفة: ${CurrencyUtils.formatAmount(r.costUsd, CurrencyCode.USD, numeralStyle)} • ${CurrencyUtils.formatAmount(r.costSyp, CurrencyCode.SYP, numeralStyle)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (canViewProfit) {
                                    val unitProfitUsd = if (r.quantitySold > 0) r.profitUsd / r.quantitySold else 0.0
                                    val unitProfitSyp = if (r.quantitySold > 0) r.profitSyp / r.quantitySold else 0.0
                                    Surface(
                                        color = if (r.profitUsd >= 0) ext.profitContainer else ext.lossContainer,
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                "الربح الكلي (${CurrencyUtils.formatPercent(rowPct, numeralStyle)}): ${CurrencyUtils.formatAmount(r.profitUsd, CurrencyCode.USD, numeralStyle)} • ${CurrencyUtils.formatAmount(r.profitSyp, CurrencyCode.SYP, numeralStyle)}",
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.Bold,
                                                color = if (r.profitUsd >= 0) ext.onProfitContainer else ext.onLossContainer
                                            )
                                            Text(
                                                "ربح القطعة/الوحدة: ${CurrencyUtils.formatAmount(unitProfitUsd, CurrencyCode.USD, numeralStyle)} • ${CurrencyUtils.formatAmount(unitProfitSyp, CurrencyCode.SYP, numeralStyle)}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (r.profitUsd >= 0) ext.onProfitContainer else ext.onLossContainer
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // Isolated Daily Exchange Rate History
            Column(
                modifier = Modifier.fillMaxSize().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "نظام العزل اليومي: لكل تاريخ سعر صرف مستقل لا يغيّر أسعار الأيام السابقة أو اللاحقة.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp)
                    )
                }

                if (isAdmin) {
                    Button(
                        onClick = {
                            editingRatePreset = latestRate to CurrencyUtils.todayDateKey()
                            showAddRateDialog = true
                        },
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("add_daily_exchange_rate_btn")
                    ) {
                        Icon(Icons.Default.CurrencyExchange, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("تحديد / تحديث سعر الصرف ليوم محدد")
                    }
                }

                if (state.exchangeRates.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        EmptyStateCard(
                            icon = Icons.Default.CurrencyExchange,
                            title = "سجل أسعار الصرف فارغ",
                            subtitle = "كل سعر صرف يومي يُحفظ هنا مع تاريخه، وتحتفظ كل فاتورة بسعرها المثبت."
                        )
                    }
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(state.exchangeRates, key = { it.id }) { rate ->
                            ElevatedCard(
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(
                                        if (isAdmin) Modifier.clickable {
                                            editingRatePreset = rate.rateSypPerUsd to rate.rateDate
                                            showAddRateDialog = true
                                        } else Modifier
                                    )
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("التاريخ: ${rate.rateDate}", fontWeight = FontWeight.Bold)
                                        if (rate.note.isNotBlank()) {
                                            Text(
                                                rate.note,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(
                                            "1$ = ${CurrencyUtils.formatAmount(rate.rateSypPerUsd, CurrencyCode.SYP, numeralStyle)}",
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        if (isAdmin) {
                                            Icon(
                                                Icons.Default.Edit,
                                                contentDescription = "تعديل سعر يوم ${rate.rateDate}",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCustomRangePicker) {
        val rangeState = rememberDateRangePickerState(
            initialSelectedStartDateMillis = customFromMillis,
            initialSelectedEndDateMillis = customToMillis
        )
        DatePickerDialog(
            onDismissRequest = { showCustomRangePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        val s = rangeState.selectedStartDateMillis
                        val e = rangeState.selectedEndDateMillis ?: s
                        if (s != null && e != null) {
                            customFromMillis = normalizePickerStartOfDayMillis(s)
                            customToMillis = normalizePickerEndOfDayMillis(e)
                            periodDays = -1
                        }
                        showCustomRangePicker = false
                    }
                ) { Text("تطبيق النطاق") }
            },
            dismissButton = {
                TextButton(onClick = { showCustomRangePicker = false }) { Text("إلغاء") }
            }
        ) {
            DateRangePicker(state = rangeState, modifier = Modifier.weight(1f, fill = false))
        }
    }

    if (showAddRateDialog) {
        val (presetRate, presetDate) = editingRatePreset ?: (latestRate to CurrencyUtils.todayDateKey())
        ExchangeRateEditDialog(
            currentRate = presetRate,
            initialDateKey = presetDate,
            allowDateSelection = true,
            onDismiss = { showAddRateDialog = false },
            onSaveWithDate = { newRate, note, dateKey ->
                onSaveExchangeRate(newRate, note, dateKey)
                showAddRateDialog = false
            }
        )
    }
}

@Composable
private fun ReportTotalRow(
    label: String,
    valueUsd: String,
    valueSyp: String,
    color: androidx.compose.ui.graphics.Color
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Column(horizontalAlignment = Alignment.End) {
            Text(valueUsd, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = color)
            Text(valueSyp, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = color.copy(alpha = 0.85f))
        }
    }
}

private fun normalizePickerStartOfDayMillis(pickerUtcMillis: Long): Long {
    val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = pickerUtcMillis }
    return Calendar.getInstance().apply {
        set(utc.get(Calendar.YEAR), utc.get(Calendar.MONTH), utc.get(Calendar.DAY_OF_MONTH), 0, 0, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}

private fun normalizePickerEndOfDayMillis(pickerUtcMillis: Long): Long {
    val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = pickerUtcMillis }
    return Calendar.getInstance().apply {
        set(utc.get(Calendar.YEAR), utc.get(Calendar.MONTH), utc.get(Calendar.DAY_OF_MONTH), 23, 59, 59)
        set(Calendar.MILLISECOND, 999)
    }.timeInMillis
}
