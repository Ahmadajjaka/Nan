package com.example.domain.model

import kotlin.math.abs

data class MamoAiAnswer(
    val question: String,
    val headline: String,
    val bodyLines: List<String>,
    val highlightValueText: String,
    val badgeLabel: String
)

object LocalMamoAiAnalyzer {

    val suggestedQuestions = listOf(
        "أين صرفت أكبر مبلغ هذا الشهر؟",
        "كم ربحت فعلياً؟",
        "ما أكثر صنف حقق لي ربحاً؟",
        "هل زادت مصاريفي عن الشهر الماضي؟",
        "كم سحبت من المتجر؟",
        "كم أملك من البضاعة؟",
        "كم أحتاج لتحصيل ديوني؟",
        "ما صافي أموالي الحالية؟"
    )

    fun answerQuestion(
        query: String,
        snapshot: ComprehensiveAccountingSnapshot,
        primaryCurrency: CurrencyCode,
        numeralStyle: NumeralStyle
    ): MamoAiAnswer {
        val q = query.trim()
        val rate = snapshot.exchangeRateUsed
        fun fmt(usd: Double): String = CurrencyUtils.formatDualFromUsd(usd, primaryCurrency, rate, numeralStyle)
        fun pct(v: Double): String = CurrencyUtils.formatPercent(v, numeralStyle)

        return when {
            q.contains("أين صرف") || q.contains("اكبر مبلغ") || q.contains("أكبر مبلغ") || q.contains("ذهبت الأموال") -> {
                val topCat = snapshot.whereMoneyWent.categorySummaries.firstOrNull { !it.isWithdrawal && it.totalUsd > 0 }
                    ?: snapshot.whereMoneyWent.categorySummaries.firstOrNull { it.totalUsd > 0 }
                if (topCat == null) {
                    MamoAiAnswer(
                        question = q,
                        headline = "لا توجد مصاريف أو سحوبات مسجلة في ${snapshot.periodLabelAr}",
                        bodyLines = listOf("لم يتم تسجيل أي مصروف تشغيلي أو سحب شخصي خلال هذه الفترة في قاعدة البيانات."),
                        highlightValueText = fmt(0.0),
                        badgeLabel = "تحليل SQLite المحلي"
                    )
                } else {
                    val topItems = snapshot.whereMoneyWent.items
                        .filter { it.canonicalCategory == topCat.categoryName }
                        .sortedByDescending { it.amountUsd }
                        .take(3)
                        .map { "• ${it.title} (${it.expenseDate}): ${fmt(it.amountUsd)}" }
                    MamoAiAnswer(
                        question = q,
                        headline = "أعلى بند إنفاق في ${snapshot.periodLabelAr} هو: ${topCat.categoryName}",
                        bodyLines = buildList {
                            add("بلغ إجمالي هذا البند ${fmt(topCat.totalUsd)} بنسبة ${pct(topCat.percentOfTotalOutflows)} من إجمالي التدفقات الخارجة (${fmt(snapshot.whereMoneyWent.totalOutflowsUsd)}).")
                            add("إجمالي المصاريف التشغيلية: ${fmt(snapshot.operatingExpensesUsd)} • السحوبات الشخصية: ${fmt(snapshot.ownerWithdrawalsUsd)}.")
                            if (topItems.isNotEmpty()) {
                                add("أكبر الحركات ضمن هذا البند:")
                                addAll(topItems)
                            }
                        },
                        highlightValueText = fmt(topCat.totalUsd),
                        badgeLabel = "${topCat.count} حركة مسجلة"
                    )
                }
            }

            q.contains("ربحت") || q.contains("صافي الربح") || q.contains("الأرباح") -> {
                val tp = snapshot.trueProfit
                val diffPrev = snapshot.netProfitUsd - snapshot.prevNetProfitUsd
                MamoAiAnswer(
                    question = q,
                    headline = "صافي الربح الحقيقي في ${snapshot.periodLabelAr}: ${fmt(tp.realizedNetProfitUsd)}",
                    bodyLines = listOf(
                        "• صافي المبيعات المحققة (${snapshot.salesReport.invoiceCount} فاتورة): ${fmt(tp.netSalesUsd)}",
                        "• تكلفة البضاعة المباعة (المتوسط المرجح COGS): ${fmt(tp.cogsUsd)}",
                        "• مجمل الربح: ${fmt(tp.grossProfitUsd)}",
                        "• ناقص المصاريف التشغيلية: ${fmt(tp.operatingExpensesUsd)}",
                        "• ناقص خسائر الجرد: ${fmt(tp.stocktakeLossesUsd)}",
                        "• مقارنة ب${snapshot.previousPeriodLabelAr}: ${if (diffPrev >= 0) "زيادة +" else "انخفاض "}${fmt(diffPrev)}",
                        "• ملاحظة: السحوبات الشخصية (${fmt(snapshot.ownerWithdrawalsUsd)}) لم تُخصم من صافي الربح، كما تبقى البضاعة غير المباعة (${fmt(tp.unsoldInventoryAssetUsd)}) كأصل مخزني."
                    ),
                    highlightValueText = fmt(tp.realizedNetProfitUsd),
                    badgeLabel = if (tp.realizedNetProfitUsd >= 0) "ربح محقق" else "خسارة صافية"
                )
            }

            q.contains("أكثر صنف") || q.contains("اكثر صنف") || q.contains("منتج") -> {
                val bestProfit = snapshot.salesReport.topProducts.maxByOrNull { it.profitUsd }
                val bestQty = snapshot.salesReport.topProducts.firstOrNull()
                if (bestProfit == null) {
                    MamoAiAnswer(
                        question = q,
                        headline = "لا توجد مبيعات أصناف مسجلة في ${snapshot.periodLabelAr}",
                        bodyLines = listOf("قم بإنشاء فواتير بيع ليظهر ترتيب الأصناف الأكثر ربحاً ومبيعاً."),
                        highlightValueText = fmt(0.0),
                        badgeLabel = "تحليل الأصناف"
                    )
                } else {
                    MamoAiAnswer(
                        question = q,
                        headline = "أكثر صنف حقق ربحاً: ${bestProfit.productName}",
                        bodyLines = buildList {
                            add("• صافي ربح الصنف: ${fmt(bestProfit.profitUsd)} من بيع ${CurrencyUtils.formatQuantity(bestProfit.quantitySold, numeralStyle)} وحدة.")
                            add("• مبيعات الصنف: ${fmt(bestProfit.revenueUsd)} (تكلفته ${fmt(bestProfit.costUsd)}).")
                            if (bestQty != null && bestQty.productId != bestProfit.productId) {
                                add("• الأكثر مبيعاً بالكمية: ${bestQty.productName} (${CurrencyUtils.formatQuantity(bestQty.quantitySold, numeralStyle)} وحدة).")
                            }
                        },
                        highlightValueText = fmt(bestProfit.profitUsd),
                        badgeLabel = bestProfit.categoryName
                    )
                }
            }

            q.contains("زادت") || q.contains("الشهر الماضي") || q.contains("مصاريفي") -> {
                val cur = snapshot.operatingExpensesUsd
                val prev = snapshot.prevExpensesUsd
                val diff = cur - prev
                val pctDiff = if (prev > 0.0001) (diff / prev) * 100.0 else if (cur > 0.0) 100.0 else 0.0
                val statusText = when {
                    diff > 0.01 -> "نعم، زادت المصاريف التشغيلية بمقدار ${fmt(diff)} (${pct(pctDiff)})"
                    diff < -0.01 -> "لا، انخفضت المصاريف التشغيلية بمقدار ${fmt(abs(diff))} (${pct(abs(pctDiff))})"
                    else -> "المصاريف التشغيلية متساوية تقريباً مع الفترة السابقة"
                }
                MamoAiAnswer(
                    question = q,
                    headline = statusText,
                    bodyLines = listOf(
                        "• مصاريف ${snapshot.periodLabelAr}: ${fmt(cur)}",
                        "• مصاريف ${snapshot.previousPeriodLabelAr}: ${fmt(prev)}",
                        "• السحوبات الشخصية للمالك هذا الشهر: ${fmt(snapshot.ownerWithdrawalsUsd)} (مقارنة بـ ${fmt(snapshot.prevWithdrawalsUsd)} سابقاً)."
                    ),
                    highlightValueText = (if (diff >= 0) "+" else "-") + fmt(abs(diff)),
                    badgeLabel = if (diff > 0) "ارتفاع مصاريف" else "توفير مصاريف"
                )
            }

            q.contains("سحبت") || q.contains("سحب") -> {
                val list = snapshot.whereMoneyWent.items.filter { it.entryType == ExpenseEntryType.OWNER_WITHDRAWAL }
                MamoAiAnswer(
                    question = q,
                    headline = "إجمالي السحوبات الشخصية من المتجر: ${fmt(snapshot.ownerWithdrawalsUsd)}",
                    bodyLines = buildList {
                        add("عدد حركات السحب المسجلة في ${snapshot.periodLabelAr}: ${list.size} حركة.")
                        add("السحوبات التراكمية منذ التأسيس: ${fmt(snapshot.capitalSheet.cumulativeWithdrawalsUsd)}.")
                        add("تأثير السحب: خفّض رصيد الصندوق وحقوق المالك دون المساس بصافي الربح التشغيلي للمتجر.")
                        list.take(4).forEach {
                            add("• ${it.title} (${it.expenseDate}): ${fmt(it.amountUsd)}")
                        }
                    },
                    highlightValueText = fmt(snapshot.ownerWithdrawalsUsd),
                    badgeLabel = "${list.size} سحب شخصي"
                )
            }

            q.contains("بضاعة") || q.contains("مخزون") || q.contains("جرد") -> {
                val st = snapshot.stocktake
                MamoAiAnswer(
                    question = q,
                    headline = "قيمة البضاعة الموجودة حالياً بسعر التكلفة: ${fmt(st.totalCostValueUsd)}",
                    bodyLines = listOf(
                        "• عدد الأصناف الفعالة: ${st.totalSkuCount} صنف بإجمالي ${CurrencyUtils.formatQuantity(st.totalQuantityUnits, numeralStyle)} وحدة.",
                        "• القيمة التقديرية بسعر البيع مفرق: ${fmt(st.totalRetailValueUsd)}",
                        "• الربح المتوقع عند بيع كامل المخزون: ${fmt(st.expectedProfitUsd)}",
                        "• أصناف ناقصة/منتهية: ${st.lowStockCount + st.outOfStockCount} • عند حد إعادة الطلب: ${st.reorderCount} • راكدة: ${st.stagnantCount}"
                    ),
                    highlightValueText = fmt(st.totalCostValueUsd),
                    badgeLabel = "${st.totalSkuCount} صنف بالمستودع"
                )
            }

            q.contains("ديون") || q.contains("تحصيل") || q.contains("زبائن") || q.contains("مورد") -> {
                val netDebtPos = snapshot.customerReceivablesUsd - snapshot.supplierPayablesUsd
                val topCust = snapshot.drilldowns[MonthlyKpiType.CUSTOMER_RECEIVABLES].orEmpty().take(3)
                MamoAiAnswer(
                    question = q,
                    headline = "المطلوب تحصيله من الزبائن: ${fmt(snapshot.customerReceivablesUsd)}",
                    bodyLines = buildList {
                        add("• الديون التي لك على الزبائن: ${fmt(snapshot.customerReceivablesUsd)}")
                        add("• الديون التي عليك للموردين: ${fmt(snapshot.supplierPayablesUsd)}")
                        add("• صافي مركز الديون: ${fmt(netDebtPos)} ${if (netDebtPos >= 0) "(لصالح المتجر)" else "(التزام صافي)"}")
                        if (topCust.isNotEmpty()) {
                            add("أعلى الزبائن المدينين:")
                            topCust.forEach { add("• ${it.title}: ${fmt(it.amountUsd)}") }
                        }
                    },
                    highlightValueText = fmt(snapshot.customerReceivablesUsd),
                    badgeLabel = "ذمم العملاء والموردين"
                )
            }

            q.contains("صافي أموال") || q.contains("صندوق") || q.contains("رأس المال") || q.contains("مركز") -> {
                val cap = snapshot.capitalSheet
                MamoAiAnswer(
                    question = q,
                    headline = "صافي أموال المتجر وحقوق الملكية الحالية: ${fmt(cap.netOwnerEquityUsd)}",
                    bodyLines = listOf(
                        "• النقدية المتوفرة بالصندوق: ${fmt(cap.cashOnHandUsd)}",
                        "• قيمة البضاعة بسعر التكلفة: ${fmt(cap.inventoryAtCostUsd)}",
                        "• ديون الزبائن المستحقة لك: ${fmt(cap.customerReceivablesUsd)}",
                        "• أصول أخرى مسجلة: ${fmt(cap.otherAssetsUsd)}",
                        "• إجمالي الأصول: ${fmt(cap.totalAssetsUsd)}",
                        "• ناقص ديون الموردين (الالتزامات): ${fmt(cap.supplierPayablesUsd)}",
                        "• الصافي الحالي (الأصول − الالتزامات): ${fmt(cap.netOwnerEquityUsd)}"
                    ),
                    highlightValueText = fmt(cap.netOwnerEquityUsd),
                    badgeLabel = "المركز المالي الحقيقي"
                )
            }

            else -> {
                MamoAiAnswer(
                    question = q.ifBlank { "الملخص المالي الشامل" },
                    headline = "الملخص المحاسبي الحقيقي لـ ${snapshot.periodLabelAr}",
                    bodyLines = listOf(
                        "• صافي المبيعات: ${fmt(snapshot.totalSalesUsd)} | المشتريات: ${fmt(snapshot.totalPurchasesUsd)}",
                        "• مجمل الربح: ${fmt(snapshot.grossProfitUsd)} | صافي الربح الحقيقي: ${fmt(snapshot.netProfitUsd)}",
                        "• المصاريف التشغيلية: ${fmt(snapshot.operatingExpensesUsd)} | السحوبات الشخصية: ${fmt(snapshot.ownerWithdrawalsUsd)}",
                        "• رصيد الصندوق الآن: ${fmt(snapshot.cashBoxBalanceUsd)} | قيمة المخزون بالتكلفة: ${fmt(snapshot.inventoryCostValueUsd)}",
                        "• صافي حقوق الملكية: ${fmt(snapshot.currentCapitalEquityUsd)}"
                    ),
                    highlightValueText = fmt(snapshot.netProfitUsd),
                    badgeLabel = "تقرير فوري من SQLite"
                )
            }
        }
    }
}
