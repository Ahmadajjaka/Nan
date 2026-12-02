package com.example.domain.model

enum class CurrencyCode(val code: String, val symbolAr: String, val symbolEn: String) {
    USD("USD", "$", "$"),
    SYP("SYP", "ل.س", "SYP");

    companion object {
        fun fromString(raw: String?): CurrencyCode =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: USD
    }
}

enum class NumeralStyle {
    LATIN,
    ARABIC;

    companion object {
        fun fromString(raw: String?): NumeralStyle =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: LATIN
    }
}

enum class ProfitPercentMode {
    MARKUP_ON_COST,
    MARGIN_ON_SALE;

    companion object {
        fun fromString(raw: String?): ProfitPercentMode =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: MARKUP_ON_COST
    }
}

enum class InvoiceType(val labelAr: String) {
    SALE("فاتورة بيع"),
    PURCHASE("فاتورة شراء"),
    SALE_RETURN("مرتجع مبيع"),
    PURCHASE_RETURN("مرتجع شراء");

    companion object {
        fun fromString(raw: String?): InvoiceType =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: SALE
    }
}

enum class PaymentMethod(val labelAr: String) {
    CASH("نقدي"),
    DEBT("آجل / دين"),
    PARTIAL("دفعة جزئية");

    companion object {
        fun fromString(raw: String?): PaymentMethod =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: CASH
    }
}

enum class InvoiceStatus(val labelAr: String) {
    ACTIVE("فعّالة"),
    CANCELLED("ملغاة");

    companion object {
        fun fromString(raw: String?): InvoiceStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: ACTIVE
    }
}

enum class MovementType(val labelAr: String) {
    PURCHASE("شراء"),
    SALE("بيع"),
    RETURN("مرتجع"),
    STOCKTAKE("جرد"),
    ADJUSTMENT("تعديل");

    companion object {
        fun fromString(raw: String?): MovementType =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: ADJUSTMENT
    }
}

enum class PartyType(val labelAr: String) {
    CUSTOMER("زبون"),
    SUPPLIER("مورّد");

    companion object {
        fun fromString(raw: String?): PartyType =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: CUSTOMER
    }
}

enum class UserRole(val raw: String, val labelAr: String) {
    ADMIN("admin", "مدير المتجر"),
    WORKER("worker", "عامل مبيعات");

    companion object {
        fun fromString(raw: String?): UserRole =
            entries.firstOrNull { it.raw.equals(raw, ignoreCase = true) || it.name.equals(raw, ignoreCase = true) }
                ?: WORKER
    }
}

enum class SyncStatus {
    PENDING,
    SYNCED,
    FAILED;

    companion object {
        fun fromString(raw: String?): SyncStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: PENDING
    }
}

enum class ThemeMode(val labelAr: String) {
    SYSTEM("تلقائي حسب النظام"),
    LIGHT("الوضع الفاتح"),
    DARK("الوضع الداكن")
}

enum class AppThemePalette(val labelAr: String, val subtitleAr: String, val isDarkPalette: Boolean) {
    DAYLIGHT_SLATE("النهارية الاحترافية (الأساسية)", "خلفية نهارية ناصعة مع شريط داكن ولمسات خضراء", false),
    DAYLIGHT_COBALT("النهارية الكلاسيكية", "أزرق نيلي صناعي مع برتقالي دافئ", false),
    DAYLIGHT_EMERALD("النهارية الزمردية", "أخضر زمردي هادئ مع لمسات ذهبية", false),
    MIDNIGHT_CARBON("الليلة الاحترافية", "وضع داكن مريح للعين بألوان متباينة", true),
    SYSTEM_AUTO("تلقائي حسب النظام", "يتبدّل تلقائياً بين النهارية والليلة", false);

    companion object {
        fun fromString(raw: String?): AppThemePalette =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: DAYLIGHT_SLATE
    }
}

enum class ExpenseEntryType(val labelAr: String) {
    EXPENSE("مصروف متجر"),
    OWNER_WITHDRAWAL("سحب شخصي للمالك");

    companion object {
        fun fromString(raw: String?): ExpenseEntryType =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: EXPENSE
    }
}
