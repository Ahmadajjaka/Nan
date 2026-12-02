package com.example.voice

import com.example.data.local.*
import com.example.domain.model.CurrencyCode
import com.example.domain.model.ExpenseEntryType
import com.example.domain.model.PaymentMethod

enum class VoiceScreenContext(
    val titleAr: String,
    val hintExamplesAr: String
) {
    GLOBAL_DIRECT(
        titleAr = "المساعد الصوتي الفوري للمتجر",
        hintExamplesAr = "مثال: أضف مفك براغي سعره 100 دولار بتصنيف العدد اليدوية | أو: عدّل سعر مفك براغي إلى 120 دولار"
    ),
    POS(
        titleAr = "الإدخال الصوتي لنقطة البيع",
        hintExamplesAr = "مثال: بيع ٢ مفك صليبي و٣ متر سلك للزبون أحمد نقدي"
    ),
    PURCHASE(
        titleAr = "الإدخال الصوتي لفاتورة الشراء",
        hintExamplesAr = "مثال: شراء ١٠ كرتون مسمار بسعر ١٢ دولار من المورد خالد"
    ),
    PRODUCT_EDITOR(
        titleAr = "تعبئة بيانات الصنف بالصوت",
        hintExamplesAr = "مثال: اسم الصنف مفتاح إنكليزي ١٢ تصنيف عامة وحدة قطعة سعر شراء ٣ سعر مفرق ٥ كمية ٢٠"
    ),
    CATEGORY_MANAGER(
        titleAr = "الإدخال الصوتي لإدارة التصنيفات",
        hintExamplesAr = "مثال: أنشئ تصنيف عدد يدوية | أو: انقل مفك صليبي إلى تصنيف كهربائية"
    ),
    INVENTORY(
        titleAr = "البحث وتعديل المخزون بالصوت",
        hintExamplesAr = "مثال: تعديل كمية مفك صليبي إلى ٢٥ | أو: عدّل سعر مفك براغي إلى 120 دولار"
    ),
    PARTIES(
        titleAr = "الإدخال الصوتي للزبائن والموردين",
        hintExamplesAr = "مثال: زبون جديد محمد العلي هاتف 0933123456 عنوان حلب الميسر"
    ),
    EXPENSES(
        titleAr = "تسجيل المصاريف والسحوبات بالصوت",
        hintExamplesAr = "مثال: مصروف كهرباء ٥٠ دولار اليوم | أو: سحب شخصي ٢٠ دولار"
    )
}

data class VoiceMatchedOrderLine(
    val spokenFragment: String,
    val product: ProductEntity,
    val quantity: Double,
    val unit: String,
    val customUnitPrice: Double? = null,
    val matchScore: Double
)

sealed class VoiceParsedAction {
    abstract val summaryAr: String
    abstract val warnings: List<String>

    data class PosOrderAction(
        val lines: List<VoiceMatchedOrderLine>,
        val customer: CustomerEntity? = null,
        val spokenCustomerName: String = "",
        val paymentMethod: PaymentMethod = PaymentMethod.CASH,
        val currency: CurrencyCode = CurrencyCode.USD,
        val searchFallbackQuery: String = "",
        override val summaryAr: String,
        override val warnings: List<String> = emptyList()
    ) : VoiceParsedAction()

    data class PurchaseOrderAction(
        val lines: List<VoiceMatchedOrderLine>,
        val supplier: SupplierEntity? = null,
        val spokenSupplierName: String = "",
        val currency: CurrencyCode = CurrencyCode.USD,
        val paymentMethod: PaymentMethod = PaymentMethod.CASH,
        override val summaryAr: String,
        override val warnings: List<String> = emptyList()
    ) : VoiceParsedAction()

    data class ProductDraftAction(
        val name: String = "",
        val sku: String = "",
        val barcode: String = "",
        val categoryId: String? = null,
        val categoryName: String = "",
        val unit: String = "",
        val purchasePrice: Double? = null,
        val retailPrice: Double? = null,
        val wholesalePrice: Double? = null,
        val quantity: Double? = null,
        val minStock: Double? = null,
        val supplierName: String = "",
        val notes: String = "",
        val currency: CurrencyCode = CurrencyCode.USD,
        override val summaryAr: String,
        override val warnings: List<String> = emptyList()
    ) : VoiceParsedAction()

    sealed class CategoryCommand {
        data class CreateCategory(val name: String) : CategoryCommand()
        data class RenameCategory(val existing: CategoryEntity, val newName: String) : CategoryCommand()
        data class MoveProduct(val product: ProductEntity, val targetCategory: CategoryEntity) : CategoryCommand()
    }

    data class CategoryAction(
        val command: CategoryCommand?,
        override val summaryAr: String,
        override val warnings: List<String> = emptyList()
    ) : VoiceParsedAction()

    data class InventoryAction(
        val product: ProductEntity? = null,
        val newName: String = "",
        val newQuantity: Double? = null,
        val newRetailPrice: Double? = null,
        val newPurchasePrice: Double? = null,
        val newWholesalePrice: Double? = null,
        val newCategoryId: String? = null,
        val newCategoryName: String = "",
        val currency: CurrencyCode? = null,
        val searchQuery: String = "",
        override val summaryAr: String,
        override val warnings: List<String> = emptyList()
    ) : VoiceParsedAction()

    data class PartyAction(
        val isSupplier: Boolean = false,
        val isCreate: Boolean = false,
        val matchedCustomer: CustomerEntity? = null,
        val matchedSupplier: SupplierEntity? = null,
        val name: String = "",
        val phone: String = "",
        val address: String = "",
        val searchQuery: String = "",
        override val summaryAr: String,
        override val warnings: List<String> = emptyList()
    ) : VoiceParsedAction()

    data class ExpenseAction(
        val title: String,
        val category: String,
        val amount: Double?,
        val currency: CurrencyCode,
        val entryType: ExpenseEntryType,
        val expenseDateKey: String,
        val note: String = "",
        override val summaryAr: String,
        override val warnings: List<String> = emptyList()
    ) : VoiceParsedAction()
}
