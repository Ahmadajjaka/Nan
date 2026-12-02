package com.example.utils

import com.example.domain.model.CurrencyCode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

object ArabicNumberToWords {

    private val ones = arrayOf(
        "", "واحد", "اثنان", "ثلاثة", "أربعة", "خمسة", "ستة", "سبعة", "ثمانية", "تسعة",
        "عشرة", "أحد عشر", "اثنا عشر", "ثلاثة عشر", "أربعة عشر", "خمسة عشر",
        "ستة عشر", "سبعة عشر", "ثمانية عشر", "تسعة عشر"
    )

    private val tens = arrayOf(
        "", "", "عشرون", "ثلاثون", "أربعون", "خمسون", "ستون", "سبعون", "ثمانون", "تسعون"
    )

    private val hundreds = arrayOf(
        "", "مئة", "مئتان", "ثلاثمئة", "أربعمئة", "خمسمئة", "ستمئة", "سبعمئة", "ثمانمئة", "تسعمئة"
    )

    private val latinSymbols = DecimalFormatSymbols(Locale.US).apply {
        groupingSeparator = ','
        decimalSeparator = '.'
    }

    fun formatInvoiceMoney(amount: Double, currency: CurrencyCode): String {
        val clean = if (abs(amount) < 0.0001) 0.0 else amount
        return if (currency == CurrencyCode.USD) {
            val df = DecimalFormat("#,##0.00", latinSymbols)
            "$${df.format(clean)}"
        } else {
            val df = DecimalFormat("#,##0", latinSymbols)
            "${df.format(clean)} ل.س"
        }
    }

    fun formatInvoiceDate(millis: Long): String =
        SimpleDateFormat("dd/MM/yyyy", Locale.US).format(Date(millis))

    fun formatInvoiceTimeAr(millis: Long): String {
        val cal = Calendar.getInstance().apply { timeInMillis = millis }
        val hour24 = cal.get(Calendar.HOUR_OF_DAY)
        val minute = cal.get(Calendar.MINUTE)
        val hour12 = when {
            hour24 == 0 -> 12
            hour24 > 12 -> hour24 - 12
            else -> hour24
        }
        val period = if (hour24 < 12) "ص" else "م"
        return String.format(Locale.US, "%02d:%02d %s", hour12, minute, period)
    }

    fun formatCurrencyInWords(amount: Double, currency: CurrencyCode): String {
        val clean = abs(amount)
        if (clean < 0.005) {
            return if (currency == CurrencyCode.USD) {
                "فقط صفر دولار أمريكي لا غير.."
            } else {
                "فقط صفر ليرة سورية لا غير.."
            }
        }

        return if (currency == CurrencyCode.USD) {
            val totalCents = (clean * 100.0).roundToLong()
            val whole = totalCents / 100L
            val cents = (totalCents % 100L).toInt()
            val majorText = formatUsdUnit(whole)
            if (cents > 0) {
                val centsWords = integerToArabicWords(cents.toLong())
                val centUnit = when {
                    cents == 1 -> "سنت واحد"
                    cents == 2 -> "سنتان"
                    cents in 3..10 -> "سنتات"
                    else -> "سنتاً"
                }
                val centsPhrase = if (cents <= 2) centUnit else "$centsWords $centUnit"
                "فقط $majorText و$centsPhrase لا غير.."
            } else {
                "فقط $majorText لا غير.."
            }
        } else {
            val whole = clean.roundToLong()
            val sypText = formatSypUnit(whole)
            "فقط $sypText لا غير.."
        }
    }

    private fun formatUsdUnit(n: Long): String {
        val rem100 = (n % 100L).toInt()
        return when {
            n == 0L -> "صفر دولار أمريكي"
            n == 1L -> "دولار أمريكي واحد"
            n == 2L -> "دولاران أمريكيان"
            rem100 in 3..10 -> "${integerToArabicWords(n)} دولارات أمريكية"
            rem100 in 11..99 -> "${integerToArabicWords(n)} دولاراً أمريكياً"
            else -> "${integerToArabicWords(n)} دولار أمريكي"
        }
    }

    private fun formatSypUnit(n: Long): String {
        val rem100 = (n % 100L).toInt()
        return when {
            n == 0L -> "صفر ليرة سورية"
            n == 1L -> "ليرة سورية واحدة"
            n == 2L -> "ليرتان سوريتان"
            rem100 in 3..10 -> "${integerToArabicWords(n)} ليرات سورية"
            rem100 in 11..99 -> "${integerToArabicWords(n)} ليرة سورية"
            else -> "${integerToArabicWords(n)} ليرة سورية"
        }
    }

    fun integerToArabicWords(number: Long): String {
        if (number == 0L) return "صفر"
        var n = number
        val parts = mutableListOf<String>()

        val billions = (n / 1_000_000_000L).toInt()
        n %= 1_000_000_000L
        if (billions > 0) {
            parts += when (billions) {
                1 -> "مليار"
                2 -> "ملياران"
                in 3..10 -> "${convertBelowThousand(billions)} مليارات"
                else -> "${convertBelowThousand(billions)} مليار"
            }
        }

        val millions = (n / 1_000_000L).toInt()
        n %= 1_000_000L
        if (millions > 0) {
            parts += when (millions) {
                1 -> "مليون"
                2 -> "مليونان"
                in 3..10 -> "${convertBelowThousand(millions)} ملايين"
                else -> "${convertBelowThousand(millions)} مليون"
            }
        }

        val thousands = (n / 1_000L).toInt()
        n %= 1_000L
        if (thousands > 0) {
            parts += when (thousands) {
                1 -> "ألف"
                2 -> "ألفان"
                in 3..10 -> "${convertBelowThousand(thousands)} آلاف"
                else -> "${convertBelowThousand(thousands)} ألف"
            }
        }

        val rest = n.toInt()
        if (rest > 0) {
            parts += convertBelowThousand(rest)
        }

        return parts.joinToString(" و")
    }

    private fun convertBelowThousand(n: Int): String {
        val h = n / 100
        val rem = n % 100
        val chunks = mutableListOf<String>()
        if (h > 0) chunks += hundreds[h]
        if (rem > 0) {
            if (rem < 20) {
                chunks += ones[rem]
            } else {
                val u = rem % 10
                val t = rem / 10
                if (u > 0) {
                    chunks += "${ones[u]} و${tens[t]}"
                } else {
                    chunks += tens[t]
                }
            }
        }
        return chunks.joinToString(" و")
    }
}
