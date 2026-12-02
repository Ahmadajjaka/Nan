package com.example.domain.model

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

object CurrencyUtils {
    private val latinSymbols = DecimalFormatSymbols(Locale.US).apply {
        groupingSeparator = ','
        decimalSeparator = '.'
    }

    fun toUsd(amount: Double, currency: CurrencyCode, exchangeRateSypPerUsd: Double): Double {
        if (currency == CurrencyCode.USD) return amount
        val safeRate = if (exchangeRateSypPerUsd > 0.0) exchangeRateSypPerUsd else 15000.0
        return amount / safeRate
    }

    fun fromUsd(amountUsd: Double, targetCurrency: CurrencyCode, exchangeRateSypPerUsd: Double): Double {
        if (targetCurrency == CurrencyCode.USD) return amountUsd
        val safeRate = if (exchangeRateSypPerUsd > 0.0) exchangeRateSypPerUsd else 15000.0
        return amountUsd * safeRate
    }

    fun convert(
        amount: Double,
        from: CurrencyCode,
        to: CurrencyCode,
        exchangeRateSypPerUsd: Double
    ): Double {
        if (from == to) return amount
        val usd = toUsd(amount, from, exchangeRateSypPerUsd)
        return fromUsd(usd, to, exchangeRateSypPerUsd)
    }

    fun formatAmount(
        amount: Double,
        currency: CurrencyCode,
        numeralStyle: NumeralStyle = NumeralStyle.LATIN,
        includeSymbol: Boolean = true
    ): String {
        val pattern = if (currency == CurrencyCode.USD) "#,##0.##" else "#,##0"
        val df = DecimalFormat(pattern, latinSymbols)
        val raw = df.format(if (abs(amount) < 0.0001) 0.0 else amount)
        val formattedNumber = if (numeralStyle == NumeralStyle.ARABIC) toArabicDigits(raw) else raw
        return if (includeSymbol) {
            if (currency == CurrencyCode.USD) "$$formattedNumber" else "$formattedNumber ل.س"
        } else {
            formattedNumber
        }
    }

    fun formatDualFromUsd(
        amountUsd: Double,
        primaryCurrency: CurrencyCode,
        exchangeRateSypPerUsd: Double,
        numeralStyle: NumeralStyle = NumeralStyle.LATIN
    ): String {
        val primary = if (primaryCurrency == CurrencyCode.USD) {
            formatAmount(amountUsd, CurrencyCode.USD, numeralStyle)
        } else {
            formatAmount(fromUsd(amountUsd, CurrencyCode.SYP, exchangeRateSypPerUsd), CurrencyCode.SYP, numeralStyle)
        }
        val secondary = if (primaryCurrency == CurrencyCode.USD) {
            formatAmount(fromUsd(amountUsd, CurrencyCode.SYP, exchangeRateSypPerUsd), CurrencyCode.SYP, numeralStyle)
        } else {
            formatAmount(amountUsd, CurrencyCode.USD, numeralStyle)
        }
        return "$primary ($secondary)"
    }

    fun formatQuantity(qty: Double, numeralStyle: NumeralStyle = NumeralStyle.LATIN): String {
        val df = DecimalFormat("#,##0.##", latinSymbols)
        val raw = df.format(if (abs(qty) < 0.0001) 0.0 else qty)
        return if (numeralStyle == NumeralStyle.ARABIC) toArabicDigits(raw) else raw
    }

    fun formatPercent(pct: Double, numeralStyle: NumeralStyle = NumeralStyle.LATIN): String {
        val df = DecimalFormat("#,##0.0", latinSymbols)
        val raw = df.format(if (abs(pct) < 0.001) 0.0 else pct) + "%"
        return if (numeralStyle == NumeralStyle.ARABIC) toArabicDigits(raw) else raw
    }

    fun toArabicDigits(input: String): String {
        val arabicDigits = charArrayOf('٠', '١', '٢', '٣', '٤', '٥', '٦', '٧', '٨', '٩')
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                in '0'..'9' -> sb.append(arabicDigits[ch - '0'])
                ',' -> sb.append('٬')
                '.' -> sb.append('٫')
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    /**
     * Exact unit profit equations in USD (normalized at invoice exchange rate snapshot).
     */
    fun calculateUnitProfitUsd(salePriceUsd: Double, unitCostUsd: Double): Double =
        salePriceUsd - unitCostUsd

    fun calculateMarkupOnCostPercent(unitProfitUsd: Double, unitCostUsd: Double): Double =
        if (unitCostUsd > 0.0001) (unitProfitUsd / unitCostUsd) * 100.0 else 0.0

    fun calculateMarginOnSalePercent(unitProfitUsd: Double, salePriceUsd: Double): Double =
        if (salePriceUsd > 0.0001) (unitProfitUsd / salePriceUsd) * 100.0 else 0.0

    fun calculateProfitPercent(
        unitProfitUsd: Double,
        unitCostUsd: Double,
        salePriceUsd: Double,
        mode: ProfitPercentMode
    ): Double = when (mode) {
        ProfitPercentMode.MARKUP_ON_COST -> calculateMarkupOnCostPercent(unitProfitUsd, unitCostUsd)
        ProfitPercentMode.MARGIN_ON_SALE -> calculateMarginOnSalePercent(unitProfitUsd, salePriceUsd)
    }

    fun calculateSalePriceFromPercent(
        costInSaleCurrency: Double,
        percent: Double,
        mode: ProfitPercentMode
    ): Double = when (mode) {
        ProfitPercentMode.MARKUP_ON_COST -> costInSaleCurrency * (1.0 + percent / 100.0)
        ProfitPercentMode.MARGIN_ON_SALE -> {
            val denom = 1.0 - (percent / 100.0)
            if (denom > 0.01) costInSaleCurrency / denom else costInSaleCurrency
        }
    }

    /**
     * Weighted average cost update on new purchase.
     */
    fun calculateWeightedAverageCostUsd(
        currentQty: Double,
        currentAvgCostUsd: Double,
        purchasedQty: Double,
        newUnitCostUsd: Double
    ): Double {
        val positiveCurrentQty = currentQty.coerceAtLeast(0.0)
        val totalQty = positiveCurrentQty + purchasedQty
        if (totalQty <= 0.0001) return newUnitCostUsd
        return ((positiveCurrentQty * currentAvgCostUsd) + (purchasedQty * newUnitCostUsd)) / totalQty
    }

    fun todayDateKey(timeMillis: Long = System.currentTimeMillis()): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(timeMillis))

    fun monthKey(timeMillis: Long = System.currentTimeMillis()): String =
        SimpleDateFormat("yyyy-MM", Locale.US).format(Date(timeMillis))

    fun formatDateTime(timeMillis: Long, numeralStyle: NumeralStyle = NumeralStyle.LATIN): String {
        val raw = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(timeMillis))
        return if (numeralStyle == NumeralStyle.ARABIC) toArabicDigits(raw) else raw
    }

    fun formatDateOnly(timeMillis: Long, numeralStyle: NumeralStyle = NumeralStyle.LATIN): String {
        val raw = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(timeMillis))
        return if (numeralStyle == NumeralStyle.ARABIC) toArabicDigits(raw) else raw
    }
}
