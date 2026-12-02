package com.example.ui.screens.reports

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.*
import com.example.ui.components.EmptyStateCard
import com.example.ui.theme.AlMamoColors
import kotlin.math.abs

@Composable
fun WarehouseStocktakeTab(
    snapshot: ComprehensiveAccountingSnapshot,
    primaryCurrency: CurrencyCode,
    numeralStyle: NumeralStyle,
    canViewCostAndProfit: Boolean,
    isAdmin: Boolean,
    isExportBusy: Boolean,
    onCommitPhysicalStocktake: (adjustments: Map<String, Double>, note: String) -> Unit,
    onExportStocktakePdf: (filterLabel: String, printDirectly: Boolean) -> Unit,
    onExportStocktakeCsv: () -> Unit
) {
    val ext = AlMamoColors.current
    val rate = snapshot.exchangeRateUsed
    val stock = snapshot.stocktake

    var searchQuery by remember { mutableStateOf("") }
    var selectedHealthFilter by remember { mutableStateOf<StockHealthStatus?>(null) }
    var physicalMode by remember { mutableStateOf(false) }
    val countedInputs = remember(stock.rows.size) { mutableStateMapOf<String, String>() }
    var stocktakeNote by remember { mutableStateOf("جرد فعلي شامل للمستودع") }

    val filteredRows = remember(stock.rows, searchQuery, selectedHealthFilter) {
        val q = searchQuery.trim().lowercase()
        stock.rows.filter { row ->
            val matchesFilter = selectedHealthFilter == null || row.healthStatus == selectedHealthFilter
            val matchesQuery = q.isBlank() ||
                row.product.name.lowercase().contains(q) ||
                row.categoryName.lowercase().contains(q)
            matchesFilter && matchesQuery
        }
    }

    val pendingAdjustments = remember(countedInputs.toMap(), stock.rows) {
        buildMap {
            stock.rows.forEach { row ->
                val raw = countedInputs[row.product.id]?.trim()
                if (!raw.isNullOrBlank()) {
                    val parsed = raw.toDoubleOrNull()
                    if (parsed != null && parsed >= 0.0 && abs(parsed - row.product.quantity) > 0.0001) {
                        put(row.product.id, parsed)
                    }
                }
            }
        }
    }

    val totalVarianceValueUsd = remember(pendingAdjustments, stock.rows) {
        pendingAdjustments.entries.sumOf { (prodId, actual) ->
            val row = stock.rows.firstOrNull { it.product.id == prodId } ?: return@sumOf 0.0
            (actual - row.product.quantity) * row.effectiveUnitCostUsd
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Luxury Warehouse Stocktake Summary Header
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = ext.financialCardStart,
                border = BorderStroke(1.dp, ext.financialGoldBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "الجرد الشامل للمستودع",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = ext.financialGoldText
                        )
                        Surface(
                            color = ext.financialGoldAccent.copy(alpha = 0.2f),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                "${stock.totalSkuCount} صنف • ${CurrencyUtils.formatQuantity(stock.totalQuantityUnits, numeralStyle)} وحدة",
                                style = MaterialTheme.typography.labelSmall,
                                color = ext.financialGoldText,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StockSummaryMetric(
                            title = "قيمة التكلفة",
                            value = if (canViewCostAndProfit) CurrencyUtils.formatDualFromUsd(stock.totalCostValueUsd, primaryCurrency, rate, numeralStyle) else "محجوب",
                            modifier = Modifier.weight(1f)
                        )
                        StockSummaryMetric(
                            title = "القيمة بسعر المبيع",
                            value = CurrencyUtils.formatDualFromUsd(stock.totalRetailValueUsd, primaryCurrency, rate, numeralStyle),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (canViewCostAndProfit) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("الربح المتوقع من بيع المخزون:", style = MaterialTheme.typography.bodySmall, color = ext.onHeroCard.copy(alpha = 0.8f))
                            Text(
                                CurrencyUtils.formatDualFromUsd(stock.expectedProfitUsd, primaryCurrency, rate, numeralStyle),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                                color = ext.financialGoldText
                            )
                        }
                    }

                    // Export & Physical Stocktake Toggle
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onExportStocktakePdf(selectedHealthFilter?.labelAr ?: "كامل المستودع", false) },
                            enabled = !isExportBusy,
                            colors = ButtonDefaults.buttonColors(containerColor = ext.financialGoldAccent, contentColor = ext.financialCardStart),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("export_stocktake_pdf_button")
                        ) {
                            Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("جرد PDF", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = onExportStocktakeCsv,
                            enabled = !isExportBusy,
                            border = BorderStroke(1.dp, ext.financialGoldBorder),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("export_stocktake_csv_button")
                        ) {
                            Icon(Icons.Default.TableChart, contentDescription = null, tint = ext.financialGoldText, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Excel CSV", color = ext.financialGoldText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }

                    if (isAdmin) {
                        FilledTonalButton(
                            onClick = { physicalMode = !physicalMode },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("toggle_physical_stocktake_mode_button")
                        ) {
                            Icon(if (physicalMode) Icons.Default.Visibility else Icons.Default.FactCheck, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(if (physicalMode) "إغلاق وضع الجرد الفعلي التفاعلي" else "بدء الجرد الفعلي التفاعلي (مقارنة الفعلي مع النظام)")
                        }
                    }
                }
            }
        }

        // Physical Stocktake Commit Bar
        if (physicalMode && isAdmin) {
            item {
                ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "تطبيق فروقات الجرد الفعلي (${pendingAdjustments.size} صنف معدّل)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "أدخل الكمية الفعلية الموجودة في المستودع؛ وسيظهر الفرق بالكمية والقيمة وتُحدّث أرصدة SQLite بمعاملة واحدة.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (pendingAdjustments.isNotEmpty() && canViewCostAndProfit) {
                            Text(
                                "أثر الفروقات المالي: ${CurrencyUtils.formatDualFromUsd(totalVarianceValueUsd, primaryCurrency, rate, numeralStyle)}",
                                fontWeight = FontWeight.Bold,
                                color = if (totalVarianceValueUsd < -0.01) ext.loss else ext.profit
                            )
                        }
                        OutlinedTextField(
                            value = stocktakeNote,
                            onValueChange = { stocktakeNote = it },
                            label = { Text("ملاحظة الجرد") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = {
                                onCommitPhysicalStocktake(pendingAdjustments, stocktakeNote)
                                countedInputs.clear()
                                physicalMode = false
                            },
                            enabled = pendingAdjustments.isNotEmpty(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("commit_physical_stocktake_button")
                        ) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("اعتماد نتائج الجرد الفعلي في قاعدة البيانات")
                        }
                    }
                }
            }
        }

        // Search & Stock Status Filters
        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("ابحث بالاسم أو الفئة في المستودع...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("stocktake_search_input")
            )
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = selectedHealthFilter == null,
                        onClick = { selectedHealthFilter = null },
                        label = { Text("الكل (${stock.totalSkuCount})") }
                    )
                }
                item {
                    FilterChip(
                        selected = selectedHealthFilter == StockHealthStatus.LOW_STOCK,
                        onClick = { selectedHealthFilter = StockHealthStatus.LOW_STOCK },
                        label = { Text("ناقص (${stock.lowStockCount})") }
                    )
                }
                item {
                    FilterChip(
                        selected = selectedHealthFilter == StockHealthStatus.REORDER_POINT,
                        onClick = { selectedHealthFilter = StockHealthStatus.REORDER_POINT },
                        label = { Text("حد الطلب (${stock.reorderCount})") }
                    )
                }
                item {
                    FilterChip(
                        selected = selectedHealthFilter == StockHealthStatus.STAGNANT,
                        onClick = { selectedHealthFilter = StockHealthStatus.STAGNANT },
                        label = { Text("راكد (${stock.stagnantCount})") }
                    )
                }
                item {
                    FilterChip(
                        selected = selectedHealthFilter == StockHealthStatus.OUT_OF_STOCK,
                        onClick = { selectedHealthFilter = StockHealthStatus.OUT_OF_STOCK },
                        label = { Text("نفد (${stock.outOfStockCount})") }
                    )
                }
            }
        }

        if (filteredRows.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Default.Inventory2,
                    title = "لا توجد أصناف مطابقة",
                    subtitle = "جرّب إزالة الفلتر أو البحث باسم صنف مختلف."
                )
            }
        } else {
            items(filteredRows, key = { it.product.id }) { row ->
                val badgeColors = when (row.healthStatus) {
                    StockHealthStatus.OUT_OF_STOCK, StockHealthStatus.LOW_STOCK -> ext.lossContainer to ext.onLossContainer
                    StockHealthStatus.REORDER_POINT, StockHealthStatus.STAGNANT -> ext.warningContainer to ext.onWarningContainer
                    StockHealthStatus.HEALTHY -> ext.profitContainer to ext.onProfitContainer
                }
                ElevatedCard(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(row.product.name, fontWeight = FontWeight.Bold)
                                Text(row.categoryName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Surface(color = badgeColors.first, shape = RoundedCornerShape(8.dp)) {
                                Text(
                                    row.healthStatus.labelAr,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = badgeColors.second,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }

                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            val wholesaleHint = if (row.product.wholesaleUnit.isNotBlank() && row.product.unitsPerWholesale > 1.0 && row.wholesaleUnitsEquivalent > 0.0) {
                                " (${CurrencyUtils.formatQuantity(row.wholesaleUnitsEquivalent, numeralStyle)} ${row.product.wholesaleUnit})"
                            } else ""
                            Text(
                                "الكمية: ${CurrencyUtils.formatQuantity(row.product.quantity, numeralStyle)} ${row.product.unit}$wholesaleHint",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                "مفرق: ${CurrencyUtils.formatAmount(row.retailPriceUsd, CurrencyCode.USD, numeralStyle)} | جملة: ${CurrencyUtils.formatAmount(row.wholesalePriceUsd, CurrencyCode.USD, numeralStyle)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        if (canViewCostAndProfit) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(
                                    "التكلفة: ${CurrencyUtils.formatAmount(row.effectiveUnitCostUsd, CurrencyCode.USD, numeralStyle)} / وحدة",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    "إجمالي التكلفة: ${CurrencyUtils.formatAmount(row.costValueUsd, CurrencyCode.USD, numeralStyle)} • ربح متوقع: ${CurrencyUtils.formatAmount(row.expectedProfitUsd, CurrencyCode.USD, numeralStyle)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = ext.profit
                                )
                            }
                        }

                        if (physicalMode && isAdmin) {
                            val currentText = countedInputs[row.product.id].orEmpty()
                            val actualVal = currentText.toDoubleOrNull()
                            val diffQty = if (actualVal != null) actualVal - row.product.quantity else null
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = currentText,
                                    onValueChange = { countedInputs[row.product.id] = it },
                                    label = { Text("العدد الفعلي (${row.product.unit})") },
                                    placeholder = { Text(CurrencyUtils.formatQuantity(row.product.quantity, numeralStyle)) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("physical_count_input_${row.product.id}")
                                )
                                if (diffQty != null) {
                                    val diffVal = diffQty * row.effectiveUnitCostUsd
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            text = when {
                                                abs(diffQty) < 0.0001 -> "مطابق ✓"
                                                diffQty > 0 -> "فائض +${CurrencyUtils.formatQuantity(diffQty, numeralStyle)}"
                                                else -> "نقص ${CurrencyUtils.formatQuantity(diffQty, numeralStyle)}"
                                            },
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = if (diffQty < -0.0001) ext.loss else ext.profit
                                        )
                                        if (canViewCostAndProfit && abs(diffQty) >= 0.0001) {
                                            Text(
                                                CurrencyUtils.formatAmount(diffVal, CurrencyCode.USD, numeralStyle),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (diffVal < 0) ext.loss else ext.profit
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
}

@Composable
private fun StockSummaryMetric(title: String, value: String, modifier: Modifier = Modifier) {
    val ext = AlMamoColors.current
    Surface(
        color = ext.financialCardElevated,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, ext.financialGoldBorder.copy(alpha = 0.45f)),
        modifier = modifier
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.labelSmall, color = ext.onHeroCard.copy(alpha = 0.72f))
            Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = ext.onHeroCard)
        }
    }
}
