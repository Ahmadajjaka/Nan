package com.example.ui.screens.reports

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.InvoiceEntity
import com.example.data.local.StoreMemberEntity
import com.example.domain.model.*
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.OfficialInvoicePreviewDialog
import com.example.ui.theme.AlMamoColors
import com.example.ui.viewmodel.StoreDataState
import com.example.utils.ArchivedMonthlyReportFile
import java.util.Calendar
import java.util.TimeZone

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ComprehensiveAccountingHub(
    state: StoreDataState,
    member: StoreMemberEntity,
    latestRate: Double,
    archivedReports: List<ArchivedMonthlyReportFile>,
    isExportBusy: Boolean,
    initialSubTab: Int = 0,
    onCommitPhysicalStocktake: (Map<String, Double>, String) -> Unit,
    onExportMonthlyPdf: (ComprehensiveAccountingSnapshot, Boolean) -> Unit,
    onExportStocktakePdf: (ComprehensiveAccountingSnapshot, String, Boolean) -> Unit,
    onExportChartsPdf: (ComprehensiveAccountingSnapshot, Boolean) -> Unit,
    onExportCsv: (ComprehensiveAccountingSnapshot, String) -> Unit,
    onSaveArchiveCopy: (ComprehensiveAccountingSnapshot) -> Unit,
    onShareArchive: (String) -> Unit,
    onPrintArchive: (String) -> Unit,
    onDeleteArchive: (String) -> Unit,
    onPrintInvoice: (InvoiceEntity, com.example.utils.InvoiceManualPrintOptions) -> Unit,
    onShareInvoicePdf: (InvoiceEntity, com.example.utils.InvoiceManualPrintOptions) -> Unit,
    onCancelInvoice: (String) -> Unit
) {
    val ext = AlMamoColors.current
    val isAdmin = member.role == "admin"
    val canViewCostAndProfit = isAdmin || (member.canViewCostPrice && member.canViewProfit)
    val primaryCurrency = CurrencyCode.fromString(state.settings.primaryCurrency)
    val numeralStyle = NumeralStyle.fromString(state.settings.numeralStyle)

    var filter by remember { mutableStateOf(AccountingFilter()) }
    var activeSubTab by remember(initialSubTab) { mutableIntStateOf(initialSubTab.coerceIn(0, 7)) }
    var showDateRangePicker by remember { mutableStateOf(false) }
    var activeDrilldownKpi by remember { mutableStateOf<MonthlyKpiType?>(null) }
    var previewInvoice by remember { mutableStateOf<InvoiceEntity?>(null) }

    val snapshot = remember(state, filter, latestRate) {
        ComprehensiveAccountingEngine.buildSnapshot(state, filter, latestRate)
    }

    val subTabTitles = listOf(
        "لوحة الشهر",
        "المبيعات والمشتريات",
        "أين ذهبت الأموال؟",
        "الصندوق ورأس المال",
        "الجرد الشامل",
        "الرسوم البيانية",
        "مساعد MAMO AI",
        "التصدير والأرشيف"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Period & Month/Year Selector Ribbon
        Surface(
            color = ext.financialCardStart,
            border = BorderStroke(1.dp, ext.financialGoldBorder.copy(alpha = 0.55f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "التقارير المالية الشاملة والتحليل الشهري الذكي",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = ext.financialGoldText,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Surface(
                        color = ext.financialCardElevated,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, ext.financialGoldBorder.copy(alpha = 0.5f))
                    ) {
                        Text(
                            text = snapshot.periodLabelAr,
                            style = MaterialTheme.typography.labelSmall,
                            color = ext.onHeroCard,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                // Period mode chips
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(AccountingPeriodMode.entries) { mode ->
                        val selected = filter.mode == mode
                        FilterChip(
                            selected = selected,
                            onClick = {
                                if (mode == AccountingPeriodMode.CUSTOM) {
                                    showDateRangePicker = true
                                } else {
                                    filter = filter.copy(mode = mode)
                                }
                            },
                            label = { Text(mode.labelAr) },
                            modifier = Modifier.testTag("accounting_period_${mode.name}")
                        )
                    }
                    item {
                        FilterChip(
                            selected = filter.compareWithPrevious,
                            onClick = { filter = filter.copy(compareWithPrevious = !filter.compareWithPrevious) },
                            leadingIcon = { Icon(Icons.AutoMirrored.Filled.CompareArrows, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text("مقارنة بالسابق") }
                        )
                    }
                }

                // Month & Year steppers when MONTHLY or YEARLY
                if (filter.mode == AccountingPeriodMode.MONTHLY || filter.mode == AccountingPeriodMode.YEARLY) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            IconButton(
                                onClick = {
                                    filter = if (filter.mode == AccountingPeriodMode.YEARLY) {
                                        filter.copy(year = filter.year - 1)
                                    } else {
                                        ComprehensiveAccountingEngine.previousFilterFor(filter)
                                    }
                                },
                                modifier = Modifier.size(40.dp).testTag("prev_period_button")
                            ) {
                                Icon(Icons.Default.ChevronRight, contentDescription = "الفترة السابقة", tint = ext.financialGoldText)
                            }
                            Text(
                                text = if (filter.mode == AccountingPeriodMode.YEARLY) "سنة ${filter.year}"
                                else "${ComprehensiveAccountingEngine.arabicMonthName(filter.month)} ${filter.year}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = ext.onHeroCard
                            )
                            IconButton(
                                onClick = {
                                    filter = if (filter.mode == AccountingPeriodMode.YEARLY) {
                                        filter.copy(year = filter.year + 1)
                                    } else if (filter.month >= 12) {
                                        filter.copy(year = filter.year + 1, month = 1)
                                    } else {
                                        filter.copy(month = filter.month + 1)
                                    }
                                },
                                modifier = Modifier.size(40.dp).testTag("next_period_button")
                            ) {
                                Icon(Icons.Default.ChevronLeft, contentDescription = "الفترة التالية", tint = ext.financialGoldText)
                            }
                        }

                        TextButton(
                            onClick = {
                                val now = Calendar.getInstance()
                                filter = filter.copy(
                                    mode = AccountingPeriodMode.MONTHLY,
                                    year = now.get(Calendar.YEAR),
                                    month = now.get(Calendar.MONTH) + 1
                                )
                            }
                        ) {
                            Text("الشهر الحالي", color = ext.financialGoldText)
                        }
                    }
                }
            }
        }

        ScrollableTabRow(
            selectedTabIndex = activeSubTab,
            edgePadding = 8.dp
        ) {
            subTabTitles.forEachIndexed { idx, title ->
                Tab(
                    selected = activeSubTab == idx,
                    onClick = { activeSubTab = idx },
                    text = { Text(title) },
                    modifier = Modifier.testTag("accounting_subtab_$idx")
                )
            }
        }

        when (activeSubTab) {
            0 -> MonthlyDashboardTab(
                snapshot = snapshot,
                primaryCurrency = primaryCurrency,
                numeralStyle = numeralStyle,
                canViewCostAndProfit = canViewCostAndProfit,
                onClickKpi = { kpi -> activeDrilldownKpi = kpi },
                onQuickNavigateSubTab = { activeSubTab = it }
            )
            1 -> SalesAndPurchasesTab(
                snapshot = snapshot,
                primaryCurrency = primaryCurrency,
                numeralStyle = numeralStyle,
                canViewCostAndProfit = canViewCostAndProfit,
                onOpenInvoice = { previewInvoice = it }
            )
            2 -> WhereMoneyWentTab(
                snapshot = snapshot,
                primaryCurrency = primaryCurrency,
                numeralStyle = numeralStyle
            )
            3 -> CashAndCapitalTab(
                snapshot = snapshot,
                primaryCurrency = primaryCurrency,
                numeralStyle = numeralStyle
            )
            4 -> WarehouseStocktakeTab(
                snapshot = snapshot,
                primaryCurrency = primaryCurrency,
                numeralStyle = numeralStyle,
                canViewCostAndProfit = canViewCostAndProfit,
                isAdmin = isAdmin,
                isExportBusy = isExportBusy,
                onCommitPhysicalStocktake = onCommitPhysicalStocktake,
                onExportStocktakePdf = { filterLabel, print -> onExportStocktakePdf(snapshot, filterLabel, print) },
                onExportStocktakeCsv = { onExportCsv(snapshot, "STOCKTAKE") }
            )
            5 -> AccountingChartsSection(
                snapshot = snapshot,
                primaryCurrency = primaryCurrency,
                numeralStyle = numeralStyle,
                isExportBusy = isExportBusy,
                onExportChartsPdf = { print -> onExportChartsPdf(snapshot, print) }
            )
            6 -> LocalMamoAiTab(
                snapshot = snapshot,
                primaryCurrency = primaryCurrency,
                numeralStyle = numeralStyle
            )
            else -> ExportsAndArchiveTab(
                snapshot = snapshot,
                archives = archivedReports,
                isExportBusy = isExportBusy,
                numeralStyle = numeralStyle,
                onExportMonthlyPdf = { print -> onExportMonthlyPdf(snapshot, print) },
                onExportStocktakePdf = { print -> onExportStocktakePdf(snapshot, "كامل المستودع", print) },
                onExportChartsPdf = { print -> onExportChartsPdf(snapshot, print) },
                onExportCsv = { kind -> onExportCsv(snapshot, kind) },
                onSaveArchiveCopy = { onSaveArchiveCopy(snapshot) },
                onShareArchive = onShareArchive,
                onPrintArchive = onPrintArchive,
                onDeleteArchive = onDeleteArchive
            )
        }
    }

    // Custom DateRangePicker
    if (showDateRangePicker) {
        val rangeState = rememberDateRangePickerState(
            initialSelectedStartDateMillis = filter.customStartMillis,
            initialSelectedEndDateMillis = filter.customEndMillis
        )
        DatePickerDialog(
            onDismissRequest = { showDateRangePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        val s = rangeState.selectedStartDateMillis
                        val e = rangeState.selectedEndDateMillis ?: s
                        if (s != null && e != null) {
                            filter = filter.copy(
                                mode = AccountingPeriodMode.CUSTOM,
                                customStartMillis = utcStartOfDay(s),
                                customEndMillis = utcEndOfDay(e)
                            )
                        }
                        showDateRangePicker = false
                    }
                ) { Text("تطبيق") }
            },
            dismissButton = { TextButton(onClick = { showDateRangePicker = false }) { Text("إلغاء") } }
        ) {
            DateRangePicker(state = rangeState, modifier = Modifier.weight(1f, fill = false))
        }
    }

    // Drill-down Modal for any of the 14 KPI Cards
    activeDrilldownKpi?.let { kpiType ->
        val rows = snapshot.drilldowns[kpiType].orEmpty()
        AlertDialog(
            onDismissRequest = { activeDrilldownKpi = null },
            title = {
                Text(
                    "${kpiType.labelAr} (${rows.size})",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                if (rows.isEmpty()) {
                    EmptyStateCard(
                        icon = Icons.Default.Info,
                        title = "لا توجد عمليات مسجلة",
                        subtitle = "لا توجد حركات مكونة لهذا المؤشر ضمن ${snapshot.periodLabelAr}."
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 380.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(rows, key = { it.id }) { row ->
                            val matchedInv = row.invoiceId?.let { id -> state.invoices.firstOrNull { it.id == id } }
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(
                                        if (matchedInv != null) Modifier.clickable {
                                            activeDrilldownKpi = null
                                            previewInvoice = matchedInv
                                        } else Modifier
                                    )
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(row.title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                                        Text(
                                            "${row.subtitle} • ${row.dateText}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        CurrencyUtils.formatDualFromUsd(row.amountUsd, primaryCurrency, row.rateSnapshot, numeralStyle),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = if (row.isPositive) ext.profit else ext.loss
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { activeDrilldownKpi = null }) { Text("إغلاق") }
            }
        )
    }

    // Invoice Detail Modal when tapping any invoice from Sales, Purchases, or Drill-down
    previewInvoice?.let { inv ->
        val invItems = remember(state.allInvoiceItems, inv.id) {
            state.allInvoiceItems.filter { it.invoiceId == inv.id }
        }
        val invType = InvoiceType.fromString(inv.invoiceType)
        val isSupplier = invType == InvoiceType.PURCHASE || invType == InvoiceType.PURCHASE_RETURN
        val (partyPhone, partyAddress) = remember(state.customers, state.suppliers, inv.id, isSupplier) {
            if (isSupplier) {
                val s = state.suppliers.firstOrNull { it.id == inv.partyId } ?: state.suppliers.firstOrNull { it.name == inv.partyName }
                (s?.phone.orEmpty()) to (s?.address.orEmpty())
            } else {
                val c = state.customers.firstOrNull { it.id == inv.partyId } ?: state.customers.firstOrNull { it.name == inv.partyName }
                (c?.phone.orEmpty()) to (c?.address.orEmpty())
            }
        }
        OfficialInvoicePreviewDialog(
            invoice = inv,
            items = invItems,
            settings = state.settings,
            partyPhone = partyPhone,
            partyAddress = partyAddress,
            canDelete = isAdmin || member.canDeleteInvoice,
            onPrint = { opts -> onPrintInvoice(inv, opts) },
            onSharePdf = { opts -> onShareInvoicePdf(inv, opts) },
            onCancelInvoice = {
                onCancelInvoice(inv.id)
                previewInvoice = null
            },
            onDismiss = { previewInvoice = null }
        )
    }
}

@Composable
private fun MonthlyDashboardTab(
    snapshot: ComprehensiveAccountingSnapshot,
    primaryCurrency: CurrencyCode,
    numeralStyle: NumeralStyle,
    canViewCostAndProfit: Boolean,
    onClickKpi: (MonthlyKpiType) -> Unit,
    onQuickNavigateSubTab: (Int) -> Unit
) {
    val ext = AlMamoColors.current
    val rate = snapshot.exchangeRateUsed

    data class KpiSpec(
        val type: MonthlyKpiType,
        val valueUsd: Double,
        val prevUsd: Double?,
        val icon: ImageVector,
        val accent: Color,
        val hiddenForWorker: Boolean = false
    )

    val kpis = listOf(
        KpiSpec(MonthlyKpiType.TOTAL_SALES, snapshot.totalSalesUsd, snapshot.prevSalesUsd, Icons.Default.PointOfSale, ext.financialCobaltAccent),
        KpiSpec(MonthlyKpiType.TOTAL_PURCHASES, snapshot.totalPurchasesUsd, snapshot.prevPurchasesUsd, Icons.Default.LocalShipping, ext.warning),
        KpiSpec(MonthlyKpiType.GROSS_PROFIT, snapshot.grossProfitUsd, snapshot.prevGrossProfitUsd, Icons.Default.TrendingUp, ext.profit, hiddenForWorker = true),
        KpiSpec(MonthlyKpiType.NET_PROFIT, snapshot.netProfitUsd, snapshot.prevNetProfitUsd, Icons.Default.Verified, if (snapshot.netProfitUsd >= 0) ext.financialGoldText else ext.loss, hiddenForWorker = true),
        KpiSpec(MonthlyKpiType.OPERATING_EXPENSES, snapshot.operatingExpensesUsd, snapshot.prevExpensesUsd, Icons.Default.ReceiptLong, ext.warning),
        KpiSpec(MonthlyKpiType.OWNER_WITHDRAWALS, snapshot.ownerWithdrawalsUsd, snapshot.prevWithdrawalsUsd, Icons.Default.AccountBalanceWallet, ext.financialGoldText),
        KpiSpec(MonthlyKpiType.CASH_RECEIVED, snapshot.cashReceivedUsd, null, Icons.Default.ArrowDownward, ext.profit),
        KpiSpec(MonthlyKpiType.CASH_PAID, snapshot.cashPaidUsd, null, Icons.Default.ArrowUpward, ext.loss),
        KpiSpec(MonthlyKpiType.CUSTOMER_RECEIVABLES, snapshot.customerReceivablesUsd, null, Icons.Default.People, ext.profit),
        KpiSpec(MonthlyKpiType.SUPPLIER_PAYABLES, snapshot.supplierPayablesUsd, null, Icons.Default.Store, ext.loss),
        KpiSpec(MonthlyKpiType.CASH_BOX_BALANCE, snapshot.cashBoxBalanceUsd, null, Icons.Default.Savings, ext.financialCobaltAccent),
        KpiSpec(MonthlyKpiType.INVENTORY_COST_VALUE, snapshot.inventoryCostValueUsd, null, Icons.Default.Inventory2, ext.financialGoldText, hiddenForWorker = true),
        KpiSpec(MonthlyKpiType.CURRENT_CAPITAL, snapshot.currentCapitalEquityUsd, null, Icons.Default.AccountBalance, ext.profit, hiddenForWorker = true),
        KpiSpec(MonthlyKpiType.RETURNS_AND_DISCOUNTS, snapshot.returnsAndDiscountsUsd, null, Icons.Default.AssignmentReturn, ext.loss)
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Quick Action Jump Strip
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    AssistChip(onClick = { onQuickNavigateSubTab(2) }, label = { Text("أين ذهبت الأموال؟") }, leadingIcon = { Icon(Icons.Default.Payments, contentDescription = null, modifier = Modifier.size(16.dp)) })
                }
                item {
                    AssistChip(onClick = { onQuickNavigateSubTab(4) }, label = { Text("الجرد الشامل") }, leadingIcon = { Icon(Icons.Default.FactCheck, contentDescription = null, modifier = Modifier.size(16.dp)) })
                }
                item {
                    AssistChip(onClick = { onQuickNavigateSubTab(6) }, label = { Text("اسأل MAMO AI") }, leadingIcon = { Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp)) })
                }
                item {
                    AssistChip(onClick = { onQuickNavigateSubTab(7) }, label = { Text("تصدير PDF") }, leadingIcon = { Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp)) })
                }
            }
        }

        // 14 Clickable Luxury 3D Charcoal & Gold KPI Cards in 2-column grid
        items(kpis.chunked(2)) { pair ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { spec ->
                    val hidden = spec.hiddenForWorker && !canViewCostAndProfit
                    val primaryText = if (hidden) "محجوب" else CurrencyUtils.formatAmount(
                        CurrencyUtils.fromUsd(spec.valueUsd, primaryCurrency, rate), primaryCurrency, numeralStyle
                    )
                    val secCurrency = if (primaryCurrency == CurrencyCode.USD) CurrencyCode.SYP else CurrencyCode.USD
                    val secondaryText = if (hidden) "صلاحية المدير" else CurrencyUtils.formatAmount(
                        CurrencyUtils.fromUsd(spec.valueUsd, secCurrency, rate), secCurrency, numeralStyle
                    )
                    val deltaText = if (!hidden && snapshot.filter.compareWithPrevious && spec.prevUsd != null) {
                        val diff = spec.valueUsd - spec.prevUsd
                        val sign = if (diff >= 0) "+" else ""
                        "$sign${CurrencyUtils.formatAmount(diff, CurrencyCode.USD, numeralStyle)} عن السابق"
                    } else {
                        "اضغط لعرض التفاصيل"
                    }

                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, ext.financialGoldBorder.copy(alpha = 0.65f)),
                        shadowElevation = 4.dp,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(18.dp))
                            .clickable(enabled = !hidden) { onClickKpi(spec.type) }
                            .testTag("kpi_card_${spec.type.name}")
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(ext.financialCardStart, ext.financialCardEnd)
                                    )
                                )
                                .padding(12.dp)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = spec.type.labelAr,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ext.onHeroCard.copy(alpha = 0.8f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Icon(
                                        imageVector = spec.icon,
                                        contentDescription = spec.type.labelAr,
                                        tint = spec.accent,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Text(
                                    text = primaryText,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = spec.accent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = secondaryText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ext.onHeroCard.copy(alpha = 0.7f),
                                    maxLines = 1
                                )
                                Text(
                                    text = deltaText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ext.financialGoldText.copy(alpha = 0.85f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }

        // Module 4: True Profit Accounting Equations Breakdown
        if (canViewCostAndProfit) {
            item {
                val tp = snapshot.trueProfit
                AccountingSectionCard(title = "حساب الأرباح الحقيقية (معادلات محاسبية دقيقة)") {
                    AccountingRow("1. صافي المبيعات (بعد الخصم والمرتجع)", CurrencyUtils.formatDualFromUsd(tp.netSalesUsd, primaryCurrency, rate, numeralStyle))
                    AccountingRow("2. تكلفة البضاعة المباعة (المتوسط المرجح COGS)", CurrencyUtils.formatDualFromUsd(tp.cogsUsd, primaryCurrency, rate, numeralStyle))
                    AccountingRow("= مجمل الربح (صافي المبيعات - COGS)", CurrencyUtils.formatDualFromUsd(tp.grossProfitUsd, primaryCurrency, rate, numeralStyle), ext.profit)
                    HorizontalDivider(color = ext.cardBorder)
                    AccountingRow("- المصاريف التشغيلية فقط", CurrencyUtils.formatDualFromUsd(tp.operatingExpensesUsd, primaryCurrency, rate, numeralStyle), ext.warning)
                    AccountingRow("= صافي الربح التشغيلي", CurrencyUtils.formatDualFromUsd(tp.operatingNetProfitUsd, primaryCurrency, rate, numeralStyle), ext.profit)
                    AccountingRow("- خسائر الجرد والتلف", CurrencyUtils.formatDualFromUsd(tp.stocktakeLossesUsd, primaryCurrency, rate, numeralStyle), ext.loss)
                    AccountingRow("= صافي الربح الحقيقي المحقق", CurrencyUtils.formatDualFromUsd(tp.realizedNetProfitUsd, primaryCurrency, rate, numeralStyle), if (tp.realizedNetProfitUsd >= 0) ext.profit else ext.loss)
                    HorizontalDivider(color = ext.cardBorder)
                    AccountingRow("البضاعة غير المباعة (تبقى أصلاً بالمخزون)", CurrencyUtils.formatDualFromUsd(tp.unsoldInventoryAssetUsd, primaryCurrency, rate, numeralStyle))
                    AccountingRow("أرباح غير محققة كامنة في المخزون", CurrencyUtils.formatDualFromUsd(tp.unrealizedInventoryProfitUsd, primaryCurrency, rate, numeralStyle), ext.financialGoldAccent)
                    AccountingRow("إضافات وإيرادات رأسمالية أخرى", CurrencyUtils.formatDualFromUsd(tp.otherCapitalIncomeUsd, primaryCurrency, rate, numeralStyle))
                }
            }
        }
    }
}

private fun utcStartOfDay(utcMillis: Long): Long {
    val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = utcMillis }
    return Calendar.getInstance().apply {
        set(utc.get(Calendar.YEAR), utc.get(Calendar.MONTH), utc.get(Calendar.DAY_OF_MONTH), 0, 0, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}

private fun utcEndOfDay(utcMillis: Long): Long {
    val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = utcMillis }
    return Calendar.getInstance().apply {
        set(utc.get(Calendar.YEAR), utc.get(Calendar.MONTH), utc.get(Calendar.DAY_OF_MONTH), 23, 59, 59)
        set(Calendar.MILLISECOND, 999)
    }.timeInMillis
}
