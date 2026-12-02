package com.example.ui.screens.reports

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Print
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.ComprehensiveAccountingSnapshot
import com.example.domain.model.CurrencyCode
import com.example.domain.model.CurrencyUtils
import com.example.domain.model.NumeralStyle
import com.example.ui.theme.AlMamoColors
import kotlin.math.abs
import kotlin.math.max

@Composable
fun AccountingChartsSection(
    snapshot: ComprehensiveAccountingSnapshot,
    primaryCurrency: CurrencyCode,
    numeralStyle: NumeralStyle,
    isExportBusy: Boolean,
    onExportChartsPdf: (printDirectly: Boolean) -> Unit
) {
    val ext = AlMamoColors.current
    val rate = snapshot.exchangeRateUsed
    val series = snapshot.monthlySeries

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Export Charts PDF CTA Card
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = ext.financialCardStart,
                border = BorderStroke(1.dp, ext.financialGoldBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "التقارير والرسوم البيانية التفاعلية (SQLite)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = ext.financialGoldText
                    )
                    Text(
                        "مبنية لحظياً من الفواتير، حركات الصندوق، المصاريف، السحوبات، وتقييم المخزون دون إنترنت.",
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.onHeroCard.copy(alpha = 0.8f)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = { onExportChartsPdf(false) },
                            enabled = !isExportBusy,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ext.financialGoldAccent,
                                contentColor = ext.financialCardStart
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("export_charts_pdf_button")
                        ) {
                            Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("إنزال الرسوم كـ PDF", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = { onExportChartsPdf(true) },
                            enabled = !isExportBusy,
                            border = BorderStroke(1.dp, ext.financialGoldBorder),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("print_charts_pdf_button")
                        ) {
                            Icon(Icons.Default.Print, contentDescription = null, tint = ext.financialGoldText, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("طباعة الرسوم", color = ext.financialGoldText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }

        // 1. Sales vs Purchases & Net Profit Cluster Chart
        item {
            ChartCardContainer(
                title = "المبيعات مقابل المشتريات وصافي الربح (6 أشهر)",
                subtitle = "الأزرق: مبيعات • البرتقالي: مشتريات • الأخضر/الأحمر: صافي الربح"
            ) {
                val maxVal = max(
                    1.0,
                    series.maxOfOrNull { maxOf(it.salesUsd, it.purchasesUsd, abs(it.netProfitUsd)) } ?: 1.0
                )
                val salesCol = ext.financialCobaltAccent
                val purchCol = ext.warning
                val profitCol = ext.profit
                val lossCol = ext.loss
                val gridCol = ext.cardBorder

                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(190.dp)
                ) {
                    val left = 12.dp.toPx()
                    val right = size.width - 12.dp.toPx()
                    val top = 12.dp.toPx()
                    val bottom = size.height - 16.dp.toPx()
                    val chartH = (bottom - top).coerceAtLeast(20f)

                    for (i in 0..3) {
                        val gy = top + chartH * (i / 3f)
                        drawLine(gridCol.copy(alpha = 0.45f), Offset(left, gy), Offset(right, gy), strokeWidth = 1.dp.toPx())
                    }

                    if (series.isNotEmpty()) {
                        val groupW = (right - left) / series.size
                        val barW = (groupW * 0.22f).coerceAtMost(18.dp.toPx())
                        series.forEachIndexed { i, pt ->
                            val cx = left + groupW * i + groupW / 2f
                            val hSales = ((pt.salesUsd / maxVal) * chartH).toFloat().coerceIn(3f, chartH)
                            val hPurch = ((pt.purchasesUsd / maxVal) * chartH).toFloat().coerceIn(3f, chartH)
                            val hProfit = ((abs(pt.netProfitUsd) / maxVal) * chartH).toFloat().coerceIn(3f, chartH)

                            drawRoundRect(
                                color = salesCol,
                                topLeft = Offset(cx - barW * 1.6f, bottom - hSales),
                                size = Size(barW, hSales),
                                cornerRadius = CornerRadius(4f, 4f)
                            )
                            drawRoundRect(
                                color = purchCol,
                                topLeft = Offset(cx - barW * 0.5f, bottom - hPurch),
                                size = Size(barW, hPurch),
                                cornerRadius = CornerRadius(4f, 4f)
                            )
                            drawRoundRect(
                                color = if (pt.netProfitUsd >= 0) profitCol else lossCol,
                                topLeft = Offset(cx + barW * 0.6f, bottom - hProfit),
                                size = Size(barW, hProfit),
                                cornerRadius = CornerRadius(4f, 4f)
                            )
                        }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    series.forEach { pt ->
                        Text(
                            text = pt.labelAr.substringBefore(" "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ChartLegendDot(ext.financialCobaltAccent, "مبيعات")
                    ChartLegendDot(ext.warning, "مشتريات")
                    ChartLegendDot(ext.profit, "ربح")
                    ChartLegendDot(ext.loss, "خسارة")
                }
            }
        }

        // 2. Profit Evolution Line + Expenses & Withdrawals
        item {
            ChartCardContainer(
                title = "تطور صافي الربح مقابل المصاريف والسحوبات",
                subtitle = "خط متصل لتطور الأرباح المحققة خلال آخر 6 أشهر"
            ) {
                val maxAbs = max(
                    1.0,
                    series.maxOfOrNull { maxOf(abs(it.netProfitUsd), it.expensesUsd, it.withdrawalsUsd) } ?: 1.0
                )
                val lineCol = ext.financialGoldAccent
                val expCol = ext.warning
                val wdCol = ext.loss
                val gridCol = ext.cardBorder

                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(175.dp)
                ) {
                    val left = 12.dp.toPx()
                    val right = size.width - 12.dp.toPx()
                    val top = 16.dp.toPx()
                    val bottom = size.height - 16.dp.toPx()
                    val chartH = (bottom - top).coerceAtLeast(20f)
                    drawLine(gridCol.copy(alpha = 0.5f), Offset(left, bottom), Offset(right, bottom), strokeWidth = 1.dp.toPx())

                    if (series.isNotEmpty()) {
                        val stepW = (right - left) / series.size
                        val barW = (stepW * 0.24f).coerceAtMost(14.dp.toPx())
                        val linePath = Path()
                        series.forEachIndexed { i, pt ->
                            val cx = left + stepW * i + stepW / 2f
                            val hExp = ((pt.expensesUsd / maxAbs) * chartH).toFloat().coerceIn(2f, chartH)
                            val hWd = ((pt.withdrawalsUsd / maxAbs) * chartH).toFloat().coerceIn(2f, chartH)
                            drawRoundRect(
                                color = expCol.copy(alpha = 0.8f),
                                topLeft = Offset(cx - barW - 2f, bottom - hExp),
                                size = Size(barW, hExp),
                                cornerRadius = CornerRadius(4f, 4f)
                            )
                            drawRoundRect(
                                color = wdCol.copy(alpha = 0.8f),
                                topLeft = Offset(cx + 2f, bottom - hWd),
                                size = Size(barW, hWd),
                                cornerRadius = CornerRadius(4f, 4f)
                            )

                            val profitY = bottom - ((pt.netProfitUsd.coerceAtLeast(0.0) / maxAbs) * chartH).toFloat()
                            if (i == 0) linePath.moveTo(cx, profitY) else linePath.lineTo(cx, profitY)
                            drawCircle(color = lineCol, radius = 4.5.dp.toPx(), center = Offset(cx, profitY))
                        }
                        drawPath(
                            path = linePath,
                            color = lineCol,
                            style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    series.forEach { pt ->
                        Text(pt.labelAr.substringBefore(" "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ChartLegendDot(ext.financialGoldAccent, "منحنى صافي الربح")
                    ChartLegendDot(ext.warning, "المصاريف")
                    ChartLegendDot(ext.loss, "السحوبات")
                }
            }
        }

        // 3. Cash Flow In vs Out
        item {
            ChartCardContainer(
                title = "حركة الصندوق الشهرية (المقبوضات مقابل المدفوعات)",
                subtitle = "الأخضر: نقد داخل للصندوق • الأحمر: نقد خارج من الصندوق"
            ) {
                val maxCash = max(1.0, series.maxOfOrNull { maxOf(it.cashInUsd, it.cashOutUsd) } ?: 1.0)
                val inCol = ext.profit
                val outCol = ext.loss
                val gridCol = ext.cardBorder

                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(165.dp)
                ) {
                    val left = 12.dp.toPx()
                    val right = size.width - 12.dp.toPx()
                    val top = 12.dp.toPx()
                    val bottom = size.height - 12.dp.toPx()
                    val chartH = (bottom - top).coerceAtLeast(20f)
                    drawLine(gridCol.copy(alpha = 0.5f), Offset(left, bottom), Offset(right, bottom), strokeWidth = 1.dp.toPx())
                    if (series.isNotEmpty()) {
                        val stepW = (right - left) / series.size
                        val barW = (stepW * 0.28f).coerceAtMost(20.dp.toPx())
                        series.forEachIndexed { i, pt ->
                            val cx = left + stepW * i + stepW / 2f
                            val hIn = ((pt.cashInUsd / maxCash) * chartH).toFloat().coerceIn(3f, chartH)
                            val hOut = ((pt.cashOutUsd / maxCash) * chartH).toFloat().coerceIn(3f, chartH)
                            drawRoundRect(
                                color = inCol,
                                topLeft = Offset(cx - barW - 2f, bottom - hIn),
                                size = Size(barW, hIn),
                                cornerRadius = CornerRadius(4f, 4f)
                            )
                            drawRoundRect(
                                color = outCol,
                                topLeft = Offset(cx + 2f, bottom - hOut),
                                size = Size(barW, hOut),
                                cornerRadius = CornerRadius(4f, 4f)
                            )
                        }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    series.forEach { pt ->
                        Text(pt.labelAr.substringBefore(" "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        // 4. Expense & Withdrawal Distribution Bars
        item {
            ChartCardContainer(
                title = "توزيع المصاريف والسحوبات في الفترة (${snapshot.periodLabelAr})",
                subtitle = "النسبة المئوية لكل بند من إجمالي التدفقات الخارجة"
            ) {
                val cats = snapshot.whereMoneyWent.categorySummaries
                if (cats.isEmpty()) {
                    Text(
                        "لا توجد مصاريف أو سحوبات مسجلة في هذه الفترة.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        cats.forEach { cat ->
                            val barColor = if (cat.isWithdrawal) ext.financialGoldAccent else ext.warning
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(
                                        "${cat.categoryName} (${CurrencyUtils.formatPercent(cat.percentOfTotalOutflows, numeralStyle)})",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        CurrencyUtils.formatDualFromUsd(cat.totalUsd, primaryCurrency, rate, numeralStyle),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                LinearProgressIndicator(
                                    progress = { (cat.percentOfTotalOutflows / 100.0).toFloat().coerceIn(0.02f, 1f) },
                                    color = barColor,
                                    trackColor = ext.cardBorder.copy(alpha = 0.45f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(9.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                )
                            }
                        }
                    }
                }
            }
        }

        // 5. Inventory Valuation & Capital Distribution
        item {
            val stock = snapshot.stocktake
            val maxStockBar = max(1.0, maxOf(stock.totalRetailValueUsd, stock.totalCostValueUsd, snapshot.currentCapitalEquityUsd))
            ChartCardContainer(
                title = "تقييم المخزون ورأس المال الحالي",
                subtitle = "مقارنة تكلفة المخزون، قيمته بسعر المبيع، وصافي حقوق الملكية"
            ) {
                listOf(
                    Triple("قيمة المخزون بسعر التكلفة", stock.totalCostValueUsd, ext.financialCobaltAccent),
                    Triple("قيمة المخزون بسعر المبيع المتوقع", stock.totalRetailValueUsd, ext.profit),
                    Triple("الربح المتوقع في المخزون", stock.expectedProfitUsd, ext.financialGoldAccent),
                    Triple("صافي حقوق الملكية ورأس المال", snapshot.currentCapitalEquityUsd.coerceAtLeast(0.0), MaterialTheme.colorScheme.primary)
                ).forEach { (label, valUsd, barCol) ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(label, style = MaterialTheme.typography.bodySmall)
                            Text(
                                CurrencyUtils.formatDualFromUsd(valUsd, primaryCurrency, rate, numeralStyle),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        LinearProgressIndicator(
                            progress = { (valUsd / maxStockBar).toFloat().coerceIn(0.02f, 1f) },
                            color = barCol,
                            trackColor = ext.cardBorder.copy(alpha = 0.45f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(6.dp))
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChartCardContainer(
    title: String,
    subtitle: String,
    content: @Composable ColumnScope.() -> Unit
) {
    val ext = AlMamoColors.current
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, ext.cardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            content()
        }
    }
}

@Composable
private fun ChartLegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}
