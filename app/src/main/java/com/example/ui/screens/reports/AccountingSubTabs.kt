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
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.local.InvoiceEntity
import com.example.domain.model.*
import com.example.ui.components.EmptyStateCard
import com.example.ui.theme.AlMamoColors
import com.example.utils.ArchivedMonthlyReportFile
import kotlin.math.abs

@Composable
fun SalesAndPurchasesTab(
    snapshot: ComprehensiveAccountingSnapshot,
    primaryCurrency: CurrencyCode,
    numeralStyle: NumeralStyle,
    canViewCostAndProfit: Boolean,
    onOpenInvoice: (InvoiceEntity) -> Unit
) {
    val ext = AlMamoColors.current
    val rate = snapshot.exchangeRateUsed
    var section by remember { mutableIntStateOf(0) } // 0 = Sales, 1 = Purchases

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = section == 0,
                onClick = { section = 0 },
                label = { Text("تقرير المبيعات (${snapshot.salesReport.invoiceCount})") },
                modifier = Modifier.weight(1f).testTag("subtab_sales_report")
            )
            FilterChip(
                selected = section == 1,
                onClick = { section = 1 },
                label = { Text("تقرير المشتريات (${snapshot.purchasesReport.invoiceCount})") },
                modifier = Modifier.weight(1f).testTag("subtab_purchases_report")
            )
        }

        if (section == 0) {
            val sr = snapshot.salesReport
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    AccountingSectionCard(title = "ملخص المبيعات — ${snapshot.periodLabelAr}") {
                        AccountingRow("عدد فواتير البيع / المرتجعات", "${sr.invoiceCount} بيع • ${sr.returnCount} مرتجع")
                        AccountingRow("إجمالي المبيعات قبل الخصم", CurrencyUtils.formatDualFromUsd(sr.grossSalesUsd, primaryCurrency, rate, numeralStyle))
                        AccountingRow("الخصومات الممنوحة", CurrencyUtils.formatDualFromUsd(sr.discountsUsd, primaryCurrency, rate, numeralStyle), ext.warning)
                        AccountingRow("مرتجعات المبيعات", CurrencyUtils.formatDualFromUsd(sr.returnsUsd, primaryCurrency, rate, numeralStyle), ext.loss)
                        AccountingRow("صافي المبيعات المحققة", CurrencyUtils.formatDualFromUsd(sr.netSalesUsd, primaryCurrency, rate, numeralStyle), ext.profit)
                        HorizontalDivider(color = ext.cardBorder)
                        AccountingRow("المبيعات النقدية (المدفوع فوراً)", CurrencyUtils.formatDualFromUsd(sr.cashSalesUsd, primaryCurrency, rate, numeralStyle))
                        AccountingRow("المبيعات الآجلة (على الحساب)", CurrencyUtils.formatDualFromUsd(sr.creditSalesUsd, primaryCurrency, rate, numeralStyle), ext.warning)
                        AccountingRow("المبالغ المحصلة من الزبائن", CurrencyUtils.formatDualFromUsd(sr.cashCollectedFromCustomersUsd, primaryCurrency, rate, numeralStyle), ext.profit)
                        if (canViewCostAndProfit) {
                            HorizontalDivider(color = ext.cardBorder)
                            AccountingRow("تكلفة البضاعة المباعة (COGS)", CurrencyUtils.formatDualFromUsd(sr.cogsUsd, primaryCurrency, rate, numeralStyle))
                            AccountingRow("مجمل ربح المبيعات", CurrencyUtils.formatDualFromUsd(sr.grossProfitUsd, primaryCurrency, rate, numeralStyle), if (sr.grossProfitUsd >= 0) ext.profit else ext.loss)
                        }
                    }
                }

                if (sr.bestDays.isNotEmpty()) {
                    item {
                        AccountingSectionCard(title = "أفضل أيام البيع") {
                            sr.bestDays.take(5).forEach { day ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("${day.dateKey} (${day.invoiceCount} فاتورة)", style = MaterialTheme.typography.bodySmall)
                                    Text(
                                        CurrencyUtils.formatDualFromUsd(day.netSalesUsd, primaryCurrency, rate, numeralStyle),
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Bold,
                                        color = ext.profit
                                    )
                                }
                            }
                        }
                    }
                }

                if (sr.topProducts.isNotEmpty()) {
                    item {
                        AccountingSectionCard(title = "أكثر المنتجات مبيعاً وأرباحها") {
                            sr.topProducts.take(6).forEach { p ->
                                val profLabel = if (canViewCostAndProfit) " • ربح: ${CurrencyUtils.formatAmount(p.profitUsd, CurrencyCode.USD, numeralStyle)}" else ""
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(p.productName, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "${CurrencyUtils.formatQuantity(p.quantitySold, numeralStyle)} وحدة$profLabel",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = ext.profit
                                    )
                                }
                            }
                        }
                    }
                }

                if (sr.leastProducts.isNotEmpty() && sr.topProducts.size > 1) {
                    item {
                        AccountingSectionCard(title = "المنتجات الأقل مبيعاً") {
                            sr.leastProducts.take(5).forEach { p ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(p.productName, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "${CurrencyUtils.formatQuantity(p.quantitySold, numeralStyle)} وحدة • ${CurrencyUtils.formatAmount(p.revenueUsd, CurrencyCode.USD, numeralStyle)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                item {
                    Text("فواتير المبيعات (${sr.invoices.size}) — اضغط لفتح الفاتورة", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                }

                if (sr.invoices.isEmpty()) {
                    item {
                        EmptyStateCard(icon = Icons.Default.ReceiptLong, title = "لا توجد فواتير مبيعات", subtitle = "لم تُسجّل فواتير بيع خلال الفترة المختارة.")
                    }
                } else {
                    items(sr.invoices, key = { it.id }) { inv ->
                        InvoiceSummaryClickCard(inv, primaryCurrency, numeralStyle, canViewCostAndProfit) { onOpenInvoice(inv) }
                    }
                }
            }
        } else {
            val pr = snapshot.purchasesReport
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    AccountingSectionCard(title = "ملخص المشتريات والموردين — ${snapshot.periodLabelAr}") {
                        AccountingRow("عدد فواتير الشراء / المرتجع للمورد", "${pr.invoiceCount} شراء • ${pr.returnCount} مرتجع")
                        AccountingRow("إجمالي المشتريات", CurrencyUtils.formatDualFromUsd(pr.totalPurchasesUsd, primaryCurrency, rate, numeralStyle))
                        AccountingRow("المرتجعات للموردين", CurrencyUtils.formatDualFromUsd(pr.returnsToSuppliersUsd, primaryCurrency, rate, numeralStyle), ext.profit)
                        AccountingRow("صافي تكلفة البضاعة المشتراة", CurrencyUtils.formatDualFromUsd(pr.netPurchasesUsd, primaryCurrency, rate, numeralStyle), MaterialTheme.colorScheme.primary)
                        HorizontalDivider(color = ext.cardBorder)
                        AccountingRow("المشتريات النقدية", CurrencyUtils.formatDualFromUsd(pr.cashPurchasesUsd, primaryCurrency, rate, numeralStyle))
                        AccountingRow("المشتريات الآجلة", CurrencyUtils.formatDualFromUsd(pr.creditPurchasesUsd, primaryCurrency, rate, numeralStyle), ext.warning)
                        AccountingRow("المبالغ المدفوعة للموردين", CurrencyUtils.formatDualFromUsd(pr.paidToSuppliersUsd, primaryCurrency, rate, numeralStyle))
                        AccountingRow("المبالغ المتبقية للموردين", CurrencyUtils.formatDualFromUsd(pr.remainingToSuppliersUsd, primaryCurrency, rate, numeralStyle), ext.loss)
                    }
                }

                if (pr.supplierBreakdown.isNotEmpty()) {
                    item {
                        AccountingSectionCard(title = "الموردون خلال الفترة") {
                            pr.supplierBreakdown.forEach { sup ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("${sup.supplierName} (${sup.invoiceCount} فاتورة)", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                    Text(
                                        "${CurrencyUtils.formatAmount(sup.totalPurchasedUsd, CurrencyCode.USD, numeralStyle)} • متبقي ${CurrencyUtils.formatAmount(sup.remainingUsd, CurrencyCode.USD, numeralStyle)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }

                if (pr.topPurchasedProducts.isNotEmpty()) {
                    item {
                        AccountingSectionCard(title = "أكثر المنتجات شراءً") {
                            pr.topPurchasedProducts.take(6).forEach { p ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(p.productName, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                    Text(
                                        "${CurrencyUtils.formatQuantity(p.quantityPurchased, numeralStyle)} وحدة • ${CurrencyUtils.formatAmount(p.totalCostUsd, CurrencyCode.USD, numeralStyle)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }

                item {
                    Text("فواتير المشتريات (${pr.invoices.size}) — اضغط لفتح الفاتورة الأصلية", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                }

                if (pr.invoices.isEmpty()) {
                    item {
                        EmptyStateCard(icon = Icons.Default.LocalShipping, title = "لا توجد فواتير مشتريات", subtitle = "لم تُسجّل فواتير شراء خلال الفترة المختارة.")
                    }
                } else {
                    items(pr.invoices, key = { it.id }) { inv ->
                        InvoiceSummaryClickCard(inv, primaryCurrency, numeralStyle, false) { onOpenInvoice(inv) }
                    }
                }
            }
        }
    }
}

@Composable
fun WhereMoneyWentTab(
    snapshot: ComprehensiveAccountingSnapshot,
    primaryCurrency: CurrencyCode,
    numeralStyle: NumeralStyle
) {
    val ext = AlMamoColors.current
    val rate = snapshot.exchangeRateUsed
    val wmw = snapshot.whereMoneyWent

    var selectedCategory by remember { mutableStateOf<String?>(null) }
    var receiptPreviewUri by remember { mutableStateOf<String?>(null) }

    val filteredItems = remember(wmw.items, selectedCategory) {
        if (selectedCategory == null) wmw.items
        else wmw.items.filter { it.canonicalCategory == selectedCategory }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = ext.financialCardStart,
                border = BorderStroke(1.dp, ext.financialGoldBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("أين ذهبت الأموال؟", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = ext.financialGoldText)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text("المصاريف التشغيلية", style = MaterialTheme.typography.labelSmall, color = ext.onHeroCard.copy(alpha = 0.72f))
                            Text(CurrencyUtils.formatDualFromUsd(wmw.totalOperatingExpensesUsd, primaryCurrency, rate, numeralStyle), fontWeight = FontWeight.Bold, color = ext.warning)
                        }
                        Column(Modifier.weight(1f)) {
                            Text("السحوبات الشخصية للمالك", style = MaterialTheme.typography.labelSmall, color = ext.onHeroCard.copy(alpha = 0.72f))
                            Text(CurrencyUtils.formatDualFromUsd(wmw.totalOwnerWithdrawalsUsd, primaryCurrency, rate, numeralStyle), fontWeight = FontWeight.Bold, color = ext.financialGoldText)
                        }
                    }
                    HorizontalDivider(color = ext.financialGoldBorder.copy(alpha = 0.4f))
                    Text(
                        "الإجمالي الكلي الخارج (مصاريف + سحوبات): ${CurrencyUtils.formatDualFromUsd(wmw.totalOutflowsUsd, primaryCurrency, rate, numeralStyle)}",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Bold,
                        color = ext.onHeroCard
                    )
                    Text(
                        "فصل محاسبي: سحب المالك يخفض رصيد الصندوق ورأس المال ولا يُعد خسارة ولا يخفض صافي ربح المتجر؛ أما المصروف التشغيلي فيُخصم من صافي الربح.",
                        style = MaterialTheme.typography.labelSmall,
                        color = ext.onHeroCard.copy(alpha = 0.78f)
                    )
                }
            }
        }

        // Category Breakdown & Filter
        if (wmw.categorySummaries.isNotEmpty()) {
            item {
                AccountingSectionCard(title = "توزيع التصنيفات (اضغط للتصفية)") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            FilterChip(selected = selectedCategory == null, onClick = { selectedCategory = null }, label = { Text("الكل (${wmw.items.size})") })
                        }
                        items(wmw.categorySummaries, key = { it.categoryName }) { cat ->
                            FilterChip(
                                selected = selectedCategory == cat.categoryName,
                                onClick = { selectedCategory = if (selectedCategory == cat.categoryName) null else cat.categoryName },
                                label = { Text("${cat.categoryName} (${cat.count})") }
                            )
                        }
                    }
                    wmw.categorySummaries.forEach { cat ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedCategory = if (selectedCategory == cat.categoryName) null else cat.categoryName },
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(
                                    "${cat.categoryName} (${CurrencyUtils.formatPercent(cat.percentOfTotalOutflows, numeralStyle)})",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = if (cat.isWithdrawal) FontWeight.Bold else FontWeight.Medium
                                )
                                Text(
                                    CurrencyUtils.formatDualFromUsd(cat.totalUsd, primaryCurrency, rate, numeralStyle),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (cat.isWithdrawal) ext.financialGoldAccent else ext.loss
                                )
                            }
                            LinearProgressIndicator(
                                progress = { (cat.percentOfTotalOutflows / 100.0).toFloat().coerceIn(0.02f, 1f) },
                                color = if (cat.isWithdrawal) ext.financialGoldAccent else ext.warning,
                                trackColor = ext.cardBorder.copy(alpha = 0.4f),
                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(4.dp))
                            )
                        }
                    }
                }
            }
        }

        if (filteredItems.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Default.AccountBalanceWallet,
                    title = "لا توجد مصاريف أو سحوبات",
                    subtitle = "لم يتم تسجيل مصاريف تشغيلية أو سحوبات مالك ضمن هذا التصنيف أو الفترة."
                )
            }
        } else {
            items(filteredItems, key = { it.id }) { item ->
                val isWd = item.entryType == ExpenseEntryType.OWNER_WITHDRAWAL
                ElevatedCard(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isWd) ext.warningContainer else ext.lossContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isWd) Icons.Default.AccountBalanceWallet else Icons.Default.Receipt,
                                contentDescription = null,
                                tint = if (isWd) ext.onWarningContainer else ext.onLossContainer
                            )
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(item.title, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f, fill = false))
                                Surface(color = if (isWd) ext.warningContainer else ext.lossContainer, shape = RoundedCornerShape(6.dp)) {
                                    Text(
                                        if (isWd) "سحب مالك" else "مصروف",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isWd) ext.onWarningContainer else ext.onLossContainer,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                    )
                                }
                            }
                            Text(
                                "${item.canonicalCategory} • ${CurrencyUtils.formatDateTime(item.createdAt, numeralStyle)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                "بواسطة: ${item.recordedByName} • الدفع: ${item.paymentMethod}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (item.note.isNotBlank()) {
                                Text(item.note, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                CurrencyUtils.formatDualFromUsd(item.amountUsd, primaryCurrency, item.rateSnapshot, numeralStyle),
                                fontWeight = FontWeight.Bold,
                                color = ext.loss,
                                style = MaterialTheme.typography.labelMedium
                            )
                            if (item.receiptUri.isNotBlank()) {
                                OutlinedButton(
                                    onClick = { receiptPreviewUri = item.receiptUri },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    modifier = Modifier.height(34.dp)
                                ) {
                                    Text("المرفق", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    receiptPreviewUri?.let { uri ->
        AlertDialog(
            onDismissRequest = { receiptPreviewUri = null },
            title = { Text("مرفق الإيصال") },
            text = {
                AsyncImage(
                    model = uri,
                    contentDescription = "صورة الإيصال المرفق",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 180.dp, max = 360.dp)
                )
            },
            confirmButton = { TextButton(onClick = { receiptPreviewUri = null }) { Text("إغلاق") } }
        )
    }
}

@Composable
fun CashAndCapitalTab(
    snapshot: ComprehensiveAccountingSnapshot,
    primaryCurrency: CurrencyCode,
    numeralStyle: NumeralStyle
) {
    val ext = AlMamoColors.current
    val rate = snapshot.exchangeRateUsed
    val cs = snapshot.cashStatement
    val bs = snapshot.capitalSheet

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            AccountingSectionCard(title = "كشف الصندوق والتدفق النقدي — ${snapshot.periodLabelAr}") {
                AccountingRow("الرصيد الافتتاحي للصندوق", CurrencyUtils.formatDualFromUsd(cs.openingBalanceUsd, primaryCurrency, rate, numeralStyle))
                HorizontalDivider(color = ext.cardBorder)
                AccountingRow("+ المبيعات النقدية المقبوضة", CurrencyUtils.formatDualFromUsd(cs.cashSalesReceivedUsd, primaryCurrency, rate, numeralStyle), ext.profit)
                AccountingRow("+ تسديدات الديون القديمة من الزبائن", CurrencyUtils.formatDualFromUsd(cs.debtCollectionsUsd, primaryCurrency, rate, numeralStyle), ext.profit)
                AccountingRow("+ إيداعات رأس المال", CurrencyUtils.formatDualFromUsd(cs.capitalDepositsUsd, primaryCurrency, rate, numeralStyle), ext.profit)
                AccountingRow("+ مقبوضات مرتجع الموردين", CurrencyUtils.formatDualFromUsd(cs.purchaseReturnsInUsd, primaryCurrency, rate, numeralStyle), ext.profit)
                AccountingRow("إجمالي التدفقات النقدية الداخلة", CurrencyUtils.formatDualFromUsd(cs.totalInflowsUsd, primaryCurrency, rate, numeralStyle), ext.profit)
                HorizontalDivider(color = ext.cardBorder)
                AccountingRow("- المشتريات النقدية المدفوعة", CurrencyUtils.formatDualFromUsd(cs.cashPurchasesPaidUsd, primaryCurrency, rate, numeralStyle), ext.loss)
                AccountingRow("- دفعات سداد الموردين", CurrencyUtils.formatDualFromUsd(cs.supplierPaymentsOutUsd, primaryCurrency, rate, numeralStyle), ext.loss)
                AccountingRow("- المصاريف التشغيلية النقدية", CurrencyUtils.formatDualFromUsd(cs.operatingExpensesPaidUsd, primaryCurrency, rate, numeralStyle), ext.loss)
                AccountingRow("- السحوبات الشخصية النقدية للمالك", CurrencyUtils.formatDualFromUsd(cs.ownerWithdrawalsPaidUsd, primaryCurrency, rate, numeralStyle), ext.warning)
                AccountingRow("- مدفوعات مرتجعات المبيعات وتخفيض رأس المال", CurrencyUtils.formatDualFromUsd(cs.saleReturnsOutUsd + cs.capitalReductionsOutUsd, primaryCurrency, rate, numeralStyle), ext.loss)
                AccountingRow("إجمالي التدفقات النقدية الخارجة", CurrencyUtils.formatDualFromUsd(cs.totalOutflowsUsd, primaryCurrency, rate, numeralStyle), ext.loss)
                HorizontalDivider(color = ext.cardBorder)
                AccountingRow(
                    "الرصيد الختامي للصندوق = الافتتاحي + الداخل - الخارج",
                    CurrencyUtils.formatDualFromUsd(cs.closingBalanceUsd, primaryCurrency, rate, numeralStyle),
                    MaterialTheme.colorScheme.primary
                )
                Text(
                    "منع التكرار المحاسبي: الفواتير الآجلة لا تدخل الصندوق إلا عند تحصيل دفعتها؛ وسداد ديون الموردين لا يُحسب كمشتريات جديدة؛ وقيود تسوية الإغلاق مستبعدة.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            AccountingSectionCard(title = "رأس المال والميزانية العمومية (الأصول = الالتزامات + الحقوق)") {
                AccountingRow("رأس المال الافتتاحي", CurrencyUtils.formatDualFromUsd(bs.openingCapitalUsd, primaryCurrency, rate, numeralStyle))
                AccountingRow("+ إضافات رأس المال", CurrencyUtils.formatDualFromUsd(bs.additionalCapitalUsd, primaryCurrency, rate, numeralStyle), ext.profit)
                AccountingRow("- تخفيضات رأس المال", CurrencyUtils.formatDualFromUsd(bs.capitalReductionsUsd, primaryCurrency, rate, numeralStyle), ext.loss)
                AccountingRow("+ أصول وتجهيزات أخرى", CurrencyUtils.formatDualFromUsd(bs.otherAssetsUsd, primaryCurrency, rate, numeralStyle))
                HorizontalDivider(color = ext.cardBorder)
                AccountingRow("النقد المتاح في الصندوق", CurrencyUtils.formatDualFromUsd(bs.cashOnHandUsd, primaryCurrency, rate, numeralStyle))
                AccountingRow("قيمة المخزون الحالي بسعر التكلفة", CurrencyUtils.formatDualFromUsd(bs.inventoryAtCostUsd, primaryCurrency, rate, numeralStyle))
                AccountingRow("الذمم المدينة (ديون الزبائن)", CurrencyUtils.formatDualFromUsd(bs.customerReceivablesUsd, primaryCurrency, rate, numeralStyle), ext.profit)
                AccountingRow("إجمالي الأصول", CurrencyUtils.formatDualFromUsd(bs.totalAssetsUsd, primaryCurrency, rate, numeralStyle), MaterialTheme.colorScheme.primary)
                HorizontalDivider(color = ext.cardBorder)
                AccountingRow("الذمم الدائنة (التزامات الموردين)", CurrencyUtils.formatDualFromUsd(bs.supplierPayablesUsd, primaryCurrency, rate, numeralStyle), ext.loss)
                AccountingRow("الأرباح المتراكمة المحتجزة", CurrencyUtils.formatDualFromUsd(bs.retainedEarningsUsd, primaryCurrency, rate, numeralStyle))
                AccountingRow("إجمالي السحوبات التراكمية للمالك", CurrencyUtils.formatDualFromUsd(bs.cumulativeWithdrawalsUsd, primaryCurrency, rate, numeralStyle), ext.warning)
                AccountingRow(
                    "صافي حقوق الملكية الحالي (الأصول - الالتزامات)",
                    CurrencyUtils.formatDualFromUsd(bs.netOwnerEquityUsd, primaryCurrency, rate, numeralStyle),
                    if (bs.netOwnerEquityUsd >= 0) ext.profit else ext.loss
                )
                val gapText = if (abs(bs.accountingEquationGapUsd) < 1.0) "متوازنة ✓" else CurrencyUtils.formatAmount(bs.accountingEquationGapUsd, CurrencyCode.USD, numeralStyle)
                AccountingRow("حالة توازن الميزانية", gapText, MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
fun ExportsAndArchiveTab(
    snapshot: ComprehensiveAccountingSnapshot,
    archives: List<ArchivedMonthlyReportFile>,
    isExportBusy: Boolean,
    numeralStyle: NumeralStyle,
    onExportMonthlyPdf: (printDirectly: Boolean) -> Unit,
    onExportStocktakePdf: (printDirectly: Boolean) -> Unit,
    onExportChartsPdf: (printDirectly: Boolean) -> Unit,
    onExportCsv: (kind: String) -> Unit,
    onSaveArchiveCopy: () -> Unit,
    onShareArchive: (filePath: String) -> Unit,
    onPrintArchive: (filePath: String) -> Unit,
    onDeleteArchive: (filePath: String) -> Unit
) {
    val ext = AlMamoColors.current

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = ext.financialCardStart,
                border = BorderStroke(1.dp, ext.financialGoldBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "التصدير الرسمي والطباعة والأرشيف الشهري",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = ext.financialGoldText
                    )
                    Text(
                        "إنشاء تقارير PDF رسمية بشعار المتجر وإدارة أحمد نوار المامو، تصدير Excel CSV، وحفظ نسخ شهرية مؤرشفة على الجهاز.",
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.onHeroCard.copy(alpha = 0.8f)
                    )

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onExportMonthlyPdf(false) },
                            enabled = !isExportBusy,
                            colors = ButtonDefaults.buttonColors(containerColor = ext.financialGoldAccent, contentColor = ext.financialCardStart),
                            modifier = Modifier.weight(1f).height(48.dp).testTag("export_monthly_report_pdf_button")
                        ) {
                            Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("التقرير الشهري PDF", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = { onExportMonthlyPdf(true) },
                            enabled = !isExportBusy,
                            border = BorderStroke(1.dp, ext.financialGoldBorder),
                            modifier = Modifier.weight(1f).height(48.dp).testTag("print_monthly_report_pdf_button")
                        ) {
                            Icon(Icons.Default.Print, contentDescription = null, tint = ext.financialGoldText, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("طباعة مباشرة", color = ext.financialGoldText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { onExportStocktakePdf(false) },
                            enabled = !isExportBusy,
                            border = BorderStroke(1.dp, ext.financialGoldBorder),
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Text("PDF الجرد الشامل", color = ext.financialGoldText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = { onExportChartsPdf(false) },
                            enabled = !isExportBusy,
                            border = BorderStroke(1.dp, ext.financialGoldBorder),
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Text("PDF الرسوم البيانية", color = ext.financialGoldText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }

                    FilledTonalButton(
                        onClick = onSaveArchiveCopy,
                        enabled = !isExportBusy,
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("save_monthly_archive_button")
                    ) {
                        Icon(Icons.Default.Archive, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("حفظ نسخة شهرية مؤرشفة (${snapshot.periodLabelAr})")
                    }
                }
            }
        }

        // CSV Excel Exports
        item {
            AccountingSectionCard(title = "تصدير جداول Excel (CSV UTF-8)") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { onExportCsv("SUMMARY") }, modifier = Modifier.weight(1f).height(48.dp)) {
                        Text("الملخص والمؤشرات", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(onClick = { onExportCsv("SALES_PURCHASES") }, modifier = Modifier.weight(1f).height(48.dp)) {
                        Text("المبيعات والمشتريات", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { onExportCsv("OUTFLOWS") }, modifier = Modifier.weight(1f).height(48.dp)) {
                        Text("المصاريف والسحوبات", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(onClick = { onExportCsv("STOCKTAKE") }, modifier = Modifier.weight(1f).height(48.dp)) {
                        Text("الجرد الشامل", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        item {
            Text("النسخ الشهرية المؤرشفة محلياً (${archives.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        }

        if (archives.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Default.FolderCopy,
                    title = "لا توجد نسخ شهرية مؤرشفة بعد",
                    subtitle = "اضغط على (حفظ نسخة شهرية مؤرشفة) لحفظ نسخة PDF + JSON محلية يمكن الرجوع إليها ومشاركتها في أي وقت."
                )
            }
        } else {
            items(archives, key = { it.filePath }) { arch ->
                ElevatedCard(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(arch.periodLabel, fontWeight = FontWeight.Bold)
                                Text(
                                    "${arch.fileName} • ${CurrencyUtils.formatDateTime(arch.createdAt, numeralStyle)} • ${(arch.sizeBytes / 1024L).coerceAtLeast(1L)} KB",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Surface(color = ext.profitContainer, shape = RoundedCornerShape(8.dp)) {
                                Text(arch.formatLabel, style = MaterialTheme.typography.labelSmall, color = ext.onProfitContainer, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(onClick = { onShareArchive(arch.filePath) }, modifier = Modifier.weight(1f).height(44.dp)) {
                                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("مشاركة")
                            }
                            OutlinedButton(onClick = { onPrintArchive(arch.filePath) }, modifier = Modifier.weight(1f).height(44.dp)) {
                                Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("طباعة")
                            }
                            IconButton(onClick = { onDeleteArchive(arch.filePath) }, modifier = Modifier.size(48.dp)) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "حذف النسخة المؤرشفة", tint = ext.loss)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AccountingSectionCard(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    val ext = AlMamoColors.current
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, ext.cardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

@Composable
fun AccountingRow(label: String, value: String, highlight: Color? = null) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Bold,
            color = highlight ?: MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun InvoiceSummaryClickCard(
    inv: InvoiceEntity,
    primaryCurrency: CurrencyCode,
    numeralStyle: NumeralStyle,
    showProfit: Boolean,
    onClick: () -> Unit
) {
    val ext = AlMamoColors.current
    val invType = InvoiceType.fromString(inv.invoiceType)
    val payMethod = PaymentMethod.fromString(inv.paymentMethod)
    ElevatedCard(
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().clickable { onClick() }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("#${inv.invoiceNumber} • ${inv.partyName}", fontWeight = FontWeight.Bold)
                Text(
                    "${invType.labelAr} • ${payMethod.labelAr} • ${CurrencyUtils.formatDateTime(inv.createdAt, numeralStyle)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    CurrencyUtils.formatDualFromUsd(inv.totalUsd, primaryCurrency, inv.exchangeRateSnapshot, numeralStyle),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                if (showProfit) {
                    Text(
                        "ربح: ${CurrencyUtils.formatAmount(inv.totalProfitUsd, CurrencyCode.USD, numeralStyle)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (inv.totalProfitUsd >= 0) ext.profit else ext.loss
                    )
                }
            }
        }
    }
}
