package com.example.voice

import com.example.data.local.*
import com.example.domain.model.CurrencyCode
import com.example.domain.model.CurrencyUtils
import com.example.domain.model.ExpenseEntryType
import com.example.domain.model.PaymentMethod
import com.example.imports.CatalogBulkImportEngine
import java.util.Locale

/**
 * 100% offline Arabic & Syrian hardware-dialect natural language parser backed directly by SQLite dictionaries.
 */
object ArabicHardwareVoiceParser {

    private val numberWords = mapOf(
        "صفر" to 0.0,
        "واحد" to 1.0, "وحده" to 1.0, "حبه" to 1.0,
        "اتنين" to 2.0, "اثنين" to 2.0, "تنين" to 2.0, "زوج" to 2.0, "جوز" to 2.0,
        "تلاته" to 3.0, "ثلاثه" to 3.0, "تلات" to 3.0, "ثلاث" to 3.0,
        "اربعه" to 4.0, "اربع" to 4.0,
        "خمسه" to 5.0, "خمس" to 5.0,
        "سته" to 6.0, "ست" to 6.0,
        "سبعه" to 7.0, "سبع" to 7.0,
        "تمانيه" to 8.0, "ثمانيه" to 8.0, "تمان" to 8.0,
        "تسعه" to 9.0, "تسع" to 9.0,
        "عشره" to 10.0, "عشر" to 10.0,
        "حدعش" to 11.0, "احد عشر" to 11.0,
        "اتنعش" to 12.0, "اثنا عشر" to 12.0,
        "خمستعش" to 15.0, "خمسه عشر" to 15.0,
        "عشرين" to 20.0,
        "خمسه وعشرين" to 25.0,
        "تلاتين" to 30.0, "ثلاثين" to 30.0,
        "اربعين" to 40.0,
        "خمسين" to 50.0,
        "ستين" to 60.0,
        "سبعين" to 70.0,
        "تمانين" to 80.0, "ثمانين" to 80.0,
        "تسعين" to 90.0,
        "ميه" to 100.0, "مائه" to 100.0, "مية" to 100.0,
        "ميتين" to 200.0,
        "خمسميه" to 500.0,
        "الف" to 1000.0,
        "نص" to 0.5, "نصف" to 0.5,
        "ربع" to 0.25
    )

    private val synonymTokens = mapOf(
        "مفكات" to "مفك",
        "براغي" to "برغي",
        "مسامير" to "مسمار",
        "مفاتيح" to "مفتاح",
        "حنفيات" to "حنفيه",
        "صمامات" to "صمام",
        "اسلاك" to "سلك",
        "شريط" to "شريط",
        "اشرطه" to "شريط",
        "لاصق" to "لاصق",
        "غراء" to "لاصق",
        "لمبات" to "لمبه",
        "لمبه" to "مصباح",
        "انابيب" to "انبوب",
        "بواري" to "انبوب",
        "بوري" to "انبوب",
        "دهانات" to "دهان",
        "بويا" to "دهان",
        "قفل" to "قفل",
        "اقفال" to "قفل",
        "سكينه" to "سكين",
        "شاكوش" to "مطرقه",
        "زراديه" to "كماشه",
        "بنسه" to "كماشه"
    )

    fun parse(
        context: VoiceScreenContext,
        rawTranscript: String,
        products: List<ProductEntity>,
        categories: List<CategoryEntity>,
        customers: List<CustomerEntity>,
        suppliers: List<SupplierEntity>,
        defaultCurrency: CurrencyCode = CurrencyCode.USD,
        nowMillis: Long = System.currentTimeMillis()
    ): VoiceParsedAction {
        val text = normalizeSpokenNumbers(rawTranscript.trim())
        return when (context) {
            VoiceScreenContext.GLOBAL_DIRECT -> parseGlobalDirect(
                text = text,
                products = products,
                categories = categories,
                customers = customers,
                suppliers = suppliers,
                defaultCurrency = defaultCurrency,
                nowMillis = nowMillis
            )
            VoiceScreenContext.POS -> parsePosOrder(text, products, customers, defaultCurrency)
            VoiceScreenContext.PURCHASE -> parsePurchaseOrder(text, products, suppliers, defaultCurrency)
            VoiceScreenContext.PRODUCT_EDITOR -> parseProductDraft(text, categories, suppliers, defaultCurrency)
            VoiceScreenContext.CATEGORY_MANAGER -> parseCategoryCommand(text, products, categories)
            VoiceScreenContext.INVENTORY -> parseInventoryCommand(text, products, categories, defaultCurrency)
            VoiceScreenContext.PARTIES -> parsePartyCommand(text, customers, suppliers)
            VoiceScreenContext.EXPENSES -> parseExpenseCommand(text, defaultCurrency, nowMillis)
        }
    }

    private fun parseGlobalDirect(
        text: String,
        products: List<ProductEntity>,
        categories: List<CategoryEntity>,
        customers: List<CustomerEntity>,
        suppliers: List<SupplierEntity>,
        defaultCurrency: CurrencyCode,
        nowMillis: Long
    ): VoiceParsedAction {
        val norm = CatalogBulkImportEngine.normalizeArabicKey(text)

        val startsSale = norm.startsWith("بيع") || norm.startsWith("بيعي") || norm.startsWith("بدي ابيع") || norm.startsWith("فاتوره بيع")
        val startsPurchase = norm.startsWith("شراء") || norm.startsWith("اشتر") || norm.startsWith("فاتوره شراء")
        val isPartyCmd = norm.startsWith("زبون جديد") || norm.startsWith("اضف زبون") || norm.startsWith("مورد جديد") || norm.startsWith("اضف مورد")
        val isExpenseCmd = (norm.startsWith("مصروف") || norm.startsWith("سحب شخصي") || norm.startsWith("سحب المالك") ||
            norm.startsWith("مسحوبات") || norm.startsWith("سجل مصروف") || norm.startsWith("اضف مصروف") ||
            norm.startsWith("ايجار") || norm.startsWith("فاتوره كهربا") || norm.startsWith("رواتب")) &&
            !norm.contains("صنف") && !norm.contains("منتج")

        val isCategoryMove = (norm.contains("انقل") || norm.contains("حول")) &&
            (norm.contains("تصنيف") || norm.contains("فئه") || categories.any { norm.contains(CatalogBulkImportEngine.normalizeArabicKey(it.name)) })
        val isCategoryRename = (norm.contains("غير اسم تصنيف") || norm.contains("عدل اسم تصنيف") ||
            norm.contains("غير اسم فئه") || norm.contains("عدل اسم فئه"))
        val isCategoryCreate = norm.startsWith("انشئ تصنيف") || norm.startsWith("انشئ فئه") ||
            norm.startsWith("تصنيف جديد") || norm.startsWith("فئه جديده") ||
            norm.startsWith("اضف تصنيف") || norm.startsWith("اضف فئه")

        val isEditIntent = norm.startsWith("عدل") || norm.startsWith("تعديل") ||
            norm.startsWith("غير") || norm.startsWith("تغيير") ||
            norm.startsWith("حدث") || norm.startsWith("تحديث") ||
            norm.startsWith("ارفع") || norm.startsWith("خفض") ||
            norm.startsWith("زود") || norm.startsWith("نقص")

        val isAddProductIntent = (norm.startsWith("اضف") || norm.startsWith("اضافه") ||
            norm.startsWith("ادخل") || norm.startsWith("سجل") ||
            norm.startsWith("صنف جديد") || norm.startsWith("منتج جديد") || norm.startsWith("ماده جديده")) &&
            !isCategoryCreate && !isPartyCmd && !isExpenseCmd

        val looksLikeProductDefinition = !isEditIntent && !startsSale && !startsPurchase && !isExpenseCmd &&
            (norm.contains("سعره") || norm.contains("بسعر") || norm.contains("بتصنيف") || norm.contains("بفئه") || norm.contains("تصنيف"))

        return when {
            startsSale -> parsePosOrder(text, products, customers, defaultCurrency)
            startsPurchase -> parsePurchaseOrder(text, products, suppliers, defaultCurrency)
            isPartyCmd -> parsePartyCommand(text, customers, suppliers)
            isExpenseCmd -> parseExpenseCommand(text, defaultCurrency, nowMillis)
            isCategoryRename || isCategoryCreate -> parseCategoryCommand(text, products, categories)
            isCategoryMove -> {
                val catRes = parseCategoryCommand(text, products, categories)
                if (catRes.command != null) catRes
                else parseInventoryCommand(text, products, categories, defaultCurrency)
            }
            isEditIntent -> parseInventoryCommand(text, products, categories, defaultCurrency)
            isAddProductIntent || looksLikeProductDefinition -> parseProductDraft(text, categories, suppliers, defaultCurrency)
            else -> {
                val inv = parseInventoryCommand(text, products, categories, defaultCurrency)
                if (inv.product != null) inv
                else parsePosOrder(text, products, customers, defaultCurrency)
            }
        }
    }

    fun normalizeSpokenNumbers(raw: String): String {
        var out = CatalogBulkImportEngine.normalizeDigits(raw)
        // Replace compound phrases first
        numberWords.entries.sortedByDescending { it.key.length }.forEach { (word, num) ->
            val regex = Regex("""(?<=^|\s)${Regex.escape(word)}(?=\s|$)""")
            val replacement = if (num % 1.0 == 0.0) num.toLong().toString() else num.toString()
            out = regex.replace(out, replacement)
        }
        return out
    }

    private fun parsePosOrder(
        text: String,
        products: List<ProductEntity>,
        customers: List<CustomerEntity>,
        defaultCurrency: CurrencyCode
    ): VoiceParsedAction.PosOrderAction {
        val norm = CatalogBulkImportEngine.normalizeArabicKey(text)
        val currency = detectCurrency(norm, defaultCurrency)
        val paymentMethod = when {
            norm.contains("اجل") || norm.contains("دين") || norm.contains("علي الحساب") -> PaymentMethod.DEBT
            norm.contains("جزئي") -> PaymentMethod.PARTIAL
            else -> PaymentMethod.CASH
        }

        val (customerMatch, spokenCustName) = extractCustomer(text, customers)
        val segments = splitOrderSegments(text)
        val matchedLines = mutableListOf<VoiceMatchedOrderLine>()
        val warnings = mutableListOf<String>()

        for (seg in segments) {
            val line = matchSegmentToProduct(seg, products)
            if (line != null) {
                matchedLines.add(line)
            } else {
                val cleaned = CatalogBulkImportEngine.normalizeArabicKey(seg)
                if (cleaned.length >= 2 &&
                    !cleaned.startsWith("للزبون") &&
                    !cleaned.startsWith("زبون") &&
                    cleaned != "نقدي" &&
                    cleaned != "اجل" &&
                    cleaned != "دين"
                ) {
                    warnings.add("لم يُطابق الصنف: \"$seg\"")
                }
            }
        }

        val summary = if (matchedLines.isEmpty()) {
            "لم يُعثر على أصناف مطابقة في المخزون — يمكنك تعديل النص أو استخدام البحث."
        } else {
            val itemsText = matchedLines.joinToString("، ") { "${it.quantity.formatQty()} ${it.unit} ${it.product.name}" }
            val custText = customerMatch?.name ?: spokenCustName.ifBlank { "زبون نقدي" }
            "طلب بيع ($custText • ${paymentMethod.labelAr}): $itemsText"
        }

        return VoiceParsedAction.PosOrderAction(
            lines = matchedLines,
            customer = customerMatch,
            spokenCustomerName = spokenCustName,
            paymentMethod = paymentMethod,
            currency = currency,
            searchFallbackQuery = if (matchedLines.isEmpty()) text else "",
            summaryAr = summary,
            warnings = warnings
        )
    }

    private fun parsePurchaseOrder(
        text: String,
        products: List<ProductEntity>,
        suppliers: List<SupplierEntity>,
        defaultCurrency: CurrencyCode
    ): VoiceParsedAction.PurchaseOrderAction {
        val norm = CatalogBulkImportEngine.normalizeArabicKey(text)
        val currency = detectCurrency(norm, defaultCurrency)
        val paymentMethod = if (norm.contains("اجل") || norm.contains("دين")) PaymentMethod.DEBT else PaymentMethod.CASH

        val (supplierMatch, spokenSupName) = extractSupplier(text, suppliers)
        val globalPrice = extractLabeledNumber(norm, listOf("بسعر", "سعر الشراء", "التكلفه", "سعر"))
        val segments = splitOrderSegments(text)
        val matchedLines = mutableListOf<VoiceMatchedOrderLine>()
        val warnings = mutableListOf<String>()

        for (seg in segments) {
            val line = matchSegmentToProduct(seg, products)
            if (line != null) {
                val segPrice = extractLabeledNumber(
                    CatalogBulkImportEngine.normalizeArabicKey(seg),
                    listOf("بسعر", "سعر الشراء", "سعر")
                ) ?: globalPrice
                matchedLines.add(line.copy(customUnitPrice = segPrice))
            } else if (seg.trim().length >= 3) {
                val segNorm = CatalogBulkImportEngine.normalizeArabicKey(seg)
                if (!segNorm.startsWith("من المورد") && !segNorm.startsWith("مورد") && !segNorm.startsWith("بسعر")) {
                    warnings.add("لم يُطابق الصنف: \"$seg\"")
                }
            }
        }

        val supText = supplierMatch?.name ?: spokenSupName.ifBlank { "مورد نقدي" }
        val summary = if (matchedLines.isEmpty()) {
            "لم يُطابق صنف في فاتورة الشراء — راجع النص المعدّل."
        } else {
            val itemsText = matchedLines.joinToString("، ") {
                val p = it.customUnitPrice?.let { pr -> " بسعر $pr" } ?: ""
                "${it.quantity.formatQty()} ${it.unit} ${it.product.name}$p"
            }
            "شراء من ($supText): $itemsText"
        }

        return VoiceParsedAction.PurchaseOrderAction(
            lines = matchedLines,
            supplier = supplierMatch,
            spokenSupplierName = spokenSupName,
            currency = currency,
            paymentMethod = paymentMethod,
            summaryAr = summary,
            warnings = warnings
        )
    }

    private fun parseProductDraft(
        text: String,
        categories: List<CategoryEntity>,
        suppliers: List<SupplierEntity>,
        defaultCurrency: CurrencyCode = CurrencyCode.USD
    ): VoiceParsedAction.ProductDraftAction {
        val norm = CatalogBulkImportEngine.normalizeArabicKey(text)
        val currency = detectCurrency(norm, defaultCurrency)

        val purchasePrice = extractLabeledNumber(norm, listOf("سعر الشراء", "سعر شراء", "شراء", "التكلفه", "كلفه"))
        val wholesalePrice = extractLabeledNumber(norm, listOf("سعر البيع جمله", "سعر الجمله", "جمله"))
        val explicitRetail = extractLabeledNumber(
            norm,
            listOf("سعر المبيع مفرق", "سعر البيع مفرق", "سعر المفرق", "سعر المبيع", "سعر البيع", "مفرق", "بسعره", "سعره", "سعرها", "بسعرها", "بسعر")
        )
        val retailPrice = explicitRetail ?: if (purchasePrice == null) {
            extractLabeledNumber(norm, listOf("سعر"))
        } else {
            null
        }

        val quantity = extractLabeledNumber(norm, listOf("الكميه", "كميه", "الرصيد", "رصيد"))
            ?: extractNumberPrecedingStandaloneCount(norm)
        val minStock = extractLabeledNumber(norm, listOf("الحد الادني", "حد التنبيه"))
        val sku = extractLabeledToken(norm, listOf("رمز الصنف", "رمز", "كود", "sku"))
        val barcode = extractLabeledToken(norm, listOf("الباركود", "باركود"))

        val stopAll = listOf(
            "بتصنيف", "بفئة", "بفئه", "في تصنيف", "في فئة", "تصنيف", "التصنيف", "فئة", "الفئة",
            "وحدة", "الوحدة", "سعر الشراء", "سعر شراء", "سعر المبيع", "سعر البيع", "سعر المفرق",
            "سعر مفرق", "سعر الجملة", "سعره", "بسعره", "سعرها", "بسعرها", "بسعر", "سعر",
            "كمية", "الكمية", "الرصيد", "رصيد", "مورد", "المورد", "ملاحظة", "ملاحظات", "رمز", "باركود", "دولار", "سوري", "ليرة"
        )

        val catToken = extractLabeledPhraseNormalizedPreservingOriginal(
            rawText = text,
            labels = listOf("بتصنيف", "بفئة", "بفئه", "في تصنيف", "في فئة", "التصنيف", "تصنيف", "الفئة", "فئة"),
            stopKeywords = listOf("وحدة", "الوحدة", "سعره", "بسعر", "سعر", "كمية", "الكمية", "مورد", "المورد", "ملاحظة", "ملاحظات", "رمز", "باركود")
        )
        val resolvedCat = if (catToken.isNotBlank()) {
            CatalogBulkImportEngine.resolveCategoryIdAndName(catToken, categories)
        } else {
            categories.firstOrNull { norm.contains(CatalogBulkImportEngine.normalizeArabicKey(it.name)) }?.let {
                it.id to it.name
            } ?: (null to "")
        }

        val unitToken = extractLabeledToken(norm, listOf("وحده", "الوحدة"))
        val detectedUnit = if (unitToken.isNotBlank()) {
            CatalogBulkImportEngine.normalizeUnit(unitToken)
        } else {
            CatalogBulkImportEngine.supportedUnits.firstOrNull {
                val uNorm = CatalogBulkImportEngine.normalizeArabicKey(it)
                Regex("""(?:^|\s)${Regex.escape(uNorm)}(?=\s|$)""").containsMatchIn(norm)
            } ?: ""
        }

        val cleanStartText = stripArabicDiacritics(text)
            .replace(Regex("""^\s*(?:أضف|اضف|إضافة|اضافه|أدخل|ادخل|سجّل|سجل|أريد إضافة|اريد اضافه)\s+"""), "")
            .replace(Regex("""^\s*(?:صنف جديد|منتج جديد|مادة جديدة|صنف|منتج|مادة)\s+"""), "")
            .trim()

        val rawName = extractLabeledPhraseNormalizedPreservingOriginal(
            rawText = text,
            labels = listOf("اسم الصنف", "اسم المادة", "اسم المنتج", "اسمه", "اسم", "صنف جديد", "منتج جديد", "مادة جديدة"),
            stopKeywords = stopAll
        ).ifBlank {
            cutAtFirstKeywordNormalized(cleanStartText, stopAll).trim()
        }

        val (_, spokenSup) = extractSupplier(text, suppliers)
        val notes = extractLabeledPhraseNormalizedPreservingOriginal(text, listOf("ملاحظة", "ملاحظات"), emptyList())

        val summary = buildString {
            append("صنف: ${rawName.ifBlank { "بدون اسم" }}")
            if (resolvedCat.second.isNotBlank()) append(" • تصنيف ${resolvedCat.second}")
            if (detectedUnit.isNotBlank()) append(" • $detectedUnit")
            if (purchasePrice != null) append(" • شراء $purchasePrice ${currency.symbolAr}")
            if (retailPrice != null) append(" • سعر $retailPrice ${currency.symbolAr}")
            if (quantity != null) append(" • كمية ${quantity.formatQty()}")
        }

        val warnings = mutableListOf<String>()
        if (rawName.isBlank()) warnings.add("يرجى التأكد من اسم الصنف قبل الحفظ")

        return VoiceParsedAction.ProductDraftAction(
            name = rawName,
            sku = sku,
            barcode = barcode,
            categoryId = resolvedCat.first,
            categoryName = resolvedCat.second,
            unit = detectedUnit,
            purchasePrice = purchasePrice,
            retailPrice = retailPrice,
            wholesalePrice = wholesalePrice,
            quantity = quantity,
            minStock = minStock,
            supplierName = spokenSup,
            notes = notes,
            currency = currency,
            summaryAr = summary,
            warnings = warnings
        )
    }

    private fun parseCategoryCommand(
        text: String,
        products: List<ProductEntity>,
        categories: List<CategoryEntity>
    ): VoiceParsedAction.CategoryAction {
        val norm = CatalogBulkImportEngine.normalizeArabicKey(text)

        // 1. Move product to category: "انقل X إلى تصنيف Y"
        if (norm.contains("انقل") || norm.contains("نقل") || norm.contains("حول")) {
            val targetCat = categories.maxByOrNull { cat ->
                val catKey = CatalogBulkImportEngine.normalizeArabicKey(cat.name)
                if (norm.contains(catKey)) catKey.length else -1
            }?.takeIf { norm.contains(CatalogBulkImportEngine.normalizeArabicKey(it.name)) }

            val productSlice = stripArabicDiacritics(text)
                .replace(Regex("""^(?:انقل|نقل|حوّل|حول)\s+"""), "")
                .split(Regex("""\s+(?:إلى|الى|لتصنيف|للفئة|للفئه|لـ)\s+"""))
                .firstOrNull()
                ?.trim()
                .orEmpty()
            val matchedProd = findBestProductMatch(productSlice.ifBlank { text }, products)?.first
            if (matchedProd != null && targetCat != null) {
                return VoiceParsedAction.CategoryAction(
                    command = VoiceParsedAction.CategoryCommand.MoveProduct(matchedProd, targetCat),
                    summaryAr = "نقل الصنف (${matchedProd.name}) إلى تصنيف (${targetCat.name})"
                )
            }
            return VoiceParsedAction.CategoryAction(
                command = null,
                summaryAr = "تعذّر تحديد الصنف أو التصنيف المستهدف للنقل.",
                warnings = listOf("اذكر اسم الصنف الموجود متبوعاً بـ (إلى تصنيف ...)")
            )
        }

        // 2. Rename category: "غير اسم فئة X إلى Y" / "عدل اسم تصنيف X إلى Y"
        if (norm.contains("غير اسم") || norm.contains("عدل اسم") || norm.contains("تعديل اسم") || norm.contains("تغيير اسم") || norm.contains("اعد تسميه")) {
            val matchedCat = categories.firstOrNull { norm.contains(CatalogBulkImportEngine.normalizeArabicKey(it.name)) }
            val newName = text.split(Regex("""\s+(?:إلى|الى|لـ)\s+""")).lastOrNull()?.trim().orEmpty()
            if (matchedCat != null && newName.isNotBlank() && CatalogBulkImportEngine.normalizeArabicKey(newName) != CatalogBulkImportEngine.normalizeArabicKey(matchedCat.name)) {
                return VoiceParsedAction.CategoryAction(
                    command = VoiceParsedAction.CategoryCommand.RenameCategory(matchedCat, newName),
                    summaryAr = "تعديل اسم الفئة (${matchedCat.name}) إلى ($newName)"
                )
            }
        }

        // 3. Create new category: "أنشئ تصنيف X" / "فئة جديدة X"
        val newCatName = extractLabeledPhraseNormalizedPreservingOriginal(
            text,
            listOf("أنشئ تصنيف", "انشئ تصنيف", "أنشئ فئة", "انشئ فئة", "تصنيف جديد", "فئة جديدة", "أضف فئة", "اضف فئة", "أضف تصنيف", "اضف تصنيف"),
            emptyList()
        ).ifBlank { text }
            .trim()

        if (newCatName.isNotBlank()) {
            return VoiceParsedAction.CategoryAction(
                command = VoiceParsedAction.CategoryCommand.CreateCategory(newCatName),
                summaryAr = "إنشاء تصنيف جديد: $newCatName"
            )
        }

        return VoiceParsedAction.CategoryAction(
            command = null,
            summaryAr = "لم يتم التعرف على أمر التصنيف",
            warnings = listOf("مثال: أنشئ تصنيف عدد يدوية")
        )
    }

    private fun parseInventoryCommand(
        text: String,
        products: List<ProductEntity>,
        categories: List<CategoryEntity> = emptyList(),
        defaultCurrency: CurrencyCode = CurrencyCode.USD
    ): VoiceParsedAction.InventoryAction {
        val cleanRaw = stripArabicDiacritics(text)
        val norm = CatalogBulkImportEngine.normalizeArabicKey(cleanRaw)
        val hasCurrencyMention = norm.contains("دولار") || norm.contains("$") || norm.contains("usd") ||
            norm.contains("سوري") || norm.contains("ليره") || norm.contains("ل س") || norm.contains("syp")
        val detectedCurrency = if (hasCurrencyMention) detectCurrency(norm, defaultCurrency) else null

        val isRename = norm.contains("غير اسم") || norm.contains("عدل اسم") || norm.contains("تعديل اسم") || norm.contains("تغيير اسم")
        val newNameExtracted = if (isRename && cleanRaw.contains(Regex("""\s+(?:إلى|الى|لـ)\s+"""))) {
            cleanRaw.split(Regex("""\s+(?:إلى|الى|لـ)\s+""")).lastOrNull()?.trim().orEmpty()
        } else ""

        val targetCatMention = if (norm.contains("تصنيف") || norm.contains("فئه") || norm.contains("انقل")) {
            extractLabeledPhraseNormalizedPreservingOriginal(
                rawText = cleanRaw,
                labels = listOf("إلى تصنيف", "الى تصنيف", "لتصنيف", "بتصنيف", "تصنيف", "إلى فئة", "الى فئة", "للفئة", "بفئة", "فئة"),
                stopKeywords = listOf("سعر", "سعره", "كمية", "الكمية", "دولار", "سوري")
            )
        } else ""
        val resolvedCat = if (targetCatMention.isNotBlank()) {
            CatalogBulkImportEngine.resolveCategoryIdAndName(targetCatMention, categories)
        } else null

        val strippedForProduct = norm
            .replace(Regex("""^(?:تعديل|غير|تغيير|عدل|جرد|تحديث|حدث|ابحث عن|بحث عن|بحث|انقل|حول|ارفع|خفض|زود|نقص)\s+"""), "")
            .replace(Regex("""^(?:اسم|سعر الشراء|سعر المبيع|سعر مفرق|السعر|سعر|كميه|الكميه|مخزون|تصنيف|فئه|صنف|منتج)\s+"""), "")
            .replace(Regex("""(?:^|\s)(?:كميه|الكميه|مخزون|سعر الشراء|سعر المبيع|سعر مفرق|المفرق|السعر|سعره|سعر|تكلفه)(?=\s|$)"""), " ")
            .replace(Regex("""\s+(?:إلى|الى|الي|لـ|بـ|ليصبح|لتصبح)\s+.*$"""), "")
            .replace(Regex("""(?:^|\s)\d+(?:\.\d+)?(?=\s|$)"""), " ")
            .replace(Regex("""(?:^|\s)(?:دولار|ليره|سوري|usd|syp)(?=\s|$)"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        val matchedProd = findBestProductMatch(strippedForProduct.ifBlank { text }, products)?.first
            ?: findBestProductMatch(text, products)?.first

        val toNumber = extractLabeledNumber(norm, listOf("إلى", "الى", "الي", "ليصبح", "لتصبح", "بـ"))

        val mentionsQty = norm.contains("كميه") || norm.contains("الكميه") || norm.contains("مخزون") || norm.contains("جرد")
        val mentionsPurchase = norm.contains("سعر الشراء") || norm.contains("سعر شراء") || norm.contains("تكلفه")
        val mentionsWholesale = norm.contains("جمله")
        val mentionsRetail = norm.contains("سعر المبيع") || norm.contains("سعر البيع") || norm.contains("سعر مفرق") ||
            norm.contains("مفرق") || norm.contains("سعره") || (norm.contains("سعر") && !mentionsPurchase && !mentionsWholesale)

        val newQty = extractLabeledNumber(norm, listOf("تعديل كميه", "كميه الي", "الكميه الي", "الكميه", "كميه", "خليها", "اجعل الكميه"))
            ?: if (mentionsQty && !mentionsRetail && !mentionsPurchase) {
                toNumber ?: extractLastNumber(norm)
            } else null

        val newPurchase = extractLabeledNumber(norm, listOf("سعر الشراء الي", "سعر الشراء", "سعر شراء", "تكلفه الي", "تكلفه"))
            ?: if (mentionsPurchase) toNumber ?: extractLastNumber(norm) else null

        val newWholesale = extractLabeledNumber(norm, listOf("سعر الجمله الي", "سعر الجمله", "جمله الي", "جمله"))
            ?: if (mentionsWholesale) toNumber ?: extractLastNumber(norm) else null

        val newRetail = extractLabeledNumber(
            norm,
            listOf("سعر المبيع الي", "سعر المبيع", "سعر البيع", "سعر مفرق الي", "سعر مفرق", "المفرق", "سعره الي", "سعر الي", "بسعر", "سعره")
        ) ?: if (mentionsRetail && !isRename) {
            toNumber ?: extractLastNumber(norm)
        } else null

        val hasEditValues = newQty != null || newRetail != null || newPurchase != null || newWholesale != null ||
            newNameExtracted.isNotBlank() || resolvedCat != null

        return if (matchedProd != null && hasEditValues) {
            val currSymbol = (detectedCurrency ?: CurrencyCode.fromString(matchedProd.saleCurrency)).symbolAr
            val desc = buildList {
                if (newNameExtracted.isNotBlank()) add("الاسم إلى ($newNameExtracted)")
                if (newQty != null) add("الكمية إلى ${newQty.formatQty()}")
                if (newRetail != null) add("سعر المبيع إلى $newRetail $currSymbol")
                if (newPurchase != null) add("سعر الشراء إلى $newPurchase $currSymbol")
                if (newWholesale != null) add("سعر الجملة إلى $newWholesale $currSymbol")
                if (resolvedCat != null) add("التصنيف إلى (${resolvedCat.second})")
            }.joinToString(" و ")
            VoiceParsedAction.InventoryAction(
                product = matchedProd,
                newName = newNameExtracted,
                newQuantity = newQty,
                newRetailPrice = newRetail,
                newPurchasePrice = newPurchase,
                newWholesalePrice = newWholesale,
                newCategoryId = resolvedCat?.first,
                newCategoryName = resolvedCat?.second.orEmpty(),
                currency = detectedCurrency,
                summaryAr = "تعديل (${matchedProd.name}): $desc"
            )
        } else {
            val cleanedQuery = cleanRaw
                .replace(Regex("""^(ابحث عن|بحث عن|بحث|دور على)\s+"""), "")
                .trim()
            val warnings = if (matchedProd == null && hasEditValues) {
                listOf("لم يُعثر على صنف مطابق للاسم المذكور في المخزون")
            } else {
                emptyList()
            }
            VoiceParsedAction.InventoryAction(
                product = matchedProd,
                searchQuery = cleanedQuery,
                summaryAr = if (matchedProd != null) "العثور على: ${matchedProd.name}" else "بحث في المخزون عن: $cleanedQuery",
                warnings = warnings
            )
        }
    }

    private fun parsePartyCommand(
        text: String,
        customers: List<CustomerEntity>,
        suppliers: List<SupplierEntity>
    ): VoiceParsedAction.PartyAction {
        val norm = CatalogBulkImportEngine.normalizeArabicKey(text)
        val isSupplier = norm.contains("مورد")
        val isCreate = norm.contains("جديد") || norm.contains("اضف") || norm.contains("انشئ") || norm.contains("هاتف") || norm.contains("عنوان")

        val phoneMatch = Regex("""(\+?\d[\d\s\-]{6,14}\d)""").find(CatalogBulkImportEngine.normalizeDigits(text))
        val phone = phoneMatch?.value?.replace(" ", "").orEmpty()
        val address = extractLabeledPhraseNormalizedPreservingOriginal(text, listOf("عنوان", "العنوان", "منطقه", "المنطقة"), listOf("هاتف", "الهاتف", "ملاحظات"))
        val name = extractLabeledPhraseNormalizedPreservingOriginal(
            text,
            listOf("زبون جديد", "مورد جديد", "اسم الزبون", "اسم المورد", "أضف زبون", "اضف زبون", "أضف مورد", "اضف مورد", "زبون", "مورد", "اسم"),
            listOf("هاتف", "الهاتف", "جوال", "رقم", "عنوان", "العنوان", "ملاحظة")
        ).ifBlank {
            text.replace(Regex("""(\+?\d[\d\s\-]{6,14}\d)"""), "")
                .replace(Regex("""^(بحث عن|بحث)\s+"""), "")
                .trim()
        }

        val custMatch = customers.firstOrNull {
            val n = CatalogBulkImportEngine.normalizeArabicKey(it.name)
            norm.contains(n) || (name.length >= 2 && n.contains(CatalogBulkImportEngine.normalizeArabicKey(name)))
        }
        val supMatch = suppliers.firstOrNull {
            val n = CatalogBulkImportEngine.normalizeArabicKey(it.name)
            norm.contains(n) || (name.length >= 2 && n.contains(CatalogBulkImportEngine.normalizeArabicKey(name)))
        }

        val summary = if (isCreate) {
            "إضافة ${if (isSupplier) "مورّد" else "زبون"} جديد: $name" +
                (if (phone.isNotBlank()) " • $phone" else "") +
                (if (address.isNotBlank()) " • $address" else "")
        } else {
            "بحث في الجهات عن: $name"
        }

        return VoiceParsedAction.PartyAction(
            isSupplier = isSupplier,
            isCreate = isCreate,
            matchedCustomer = custMatch,
            matchedSupplier = supMatch,
            name = name,
            phone = phone,
            address = address,
            searchQuery = name,
            summaryAr = summary
        )
    }

    private fun parseExpenseCommand(
        text: String,
        defaultCurrency: CurrencyCode,
        nowMillis: Long
    ): VoiceParsedAction.ExpenseAction {
        val norm = CatalogBulkImportEngine.normalizeArabicKey(text)
        val isWithdrawal = norm.contains("سحب شخصي") || norm.contains("سحب المالك") || norm.contains("مسحوبات")
        val entryType = if (isWithdrawal) ExpenseEntryType.OWNER_WITHDRAWAL else ExpenseEntryType.EXPENSE
        val currency = detectCurrency(norm, defaultCurrency)

        val amount = extractFirstNumber(norm)
        val dateKey = when {
            norm.contains("امس") || norm.contains("البارحه") || norm.contains("مبارح") ->
                CurrencyUtils.todayDateKey(nowMillis - 24L * 3600L * 1000L)
            else -> CurrencyUtils.todayDateKey(nowMillis)
        }

        val category = when {
            isWithdrawal -> "سحب المالك"
            norm.contains("كهربا") || norm.contains("مولد") || norm.contains("امبير") -> "كهرباء"
            norm.contains("ايجار") -> "إيجار"
            norm.contains("راتب") || norm.contains("رواتب") || norm.contains("اجور") -> "رواتب"
            norm.contains("نقل") || norm.contains("مواصلات") || norm.contains("بنزين") || norm.contains("شحن") -> "نقل"
            norm.contains("صيانه") -> "صيانة"
            else -> "أخرى"
        }

        val cleanedTitle = stripArabicDiacritics(text)
            .replace(Regex("""\d+(\.\d+)?"""), " ")
            .replace(Regex("""(دولار|ليرة|سوري|ل\.س|\$|USD|SYP|اليوم|أمس|امس|البارحة|مبارح|مصروف|سحب شخصي|سحب للمالك|أضف|اضف|سجل)"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .ifBlank { if (isWithdrawal) "سحب شخصي" else category }

        val summary = buildString {
            append(if (isWithdrawal) "سحب شخصي: " else "مصروف ($category): ")
            append(cleanedTitle)
            if (amount != null) append(" • $amount ${currency.symbolAr}")
            append(" • $dateKey")
        }
        val warnings = if (amount == null || amount <= 0.0) listOf("لم يُسمع المبلغ بوضوح — أدخله أو عدّل النص") else emptyList()

        return VoiceParsedAction.ExpenseAction(
            title = cleanedTitle,
            category = category,
            amount = amount,
            currency = currency,
            entryType = entryType,
            expenseDateKey = dateKey,
            note = text,
            summaryAr = summary,
            warnings = warnings
        )
    }

    // --- Helpers ---

    private fun stripArabicDiacritics(input: String): String =
        input.replace(Regex("[\u064B-\u065F\u0670]"), "")

    /**
     * Character-for-character normalization so index offsets match stripArabicDiacritics(rawText) 1:1.
     */
    private fun normOneToOne(cleanRaw: String): String {
        val sb = StringBuilder(cleanRaw.length)
        for (ch in cleanRaw) {
            sb.append(
                when (ch) {
                    'أ', 'إ', 'آ' -> 'ا'
                    'ة' -> 'ه'
                    'ى' -> 'ي'
                    else -> ch.lowercaseChar()
                }
            )
        }
        return sb.toString()
    }

    private fun extractLabeledPhraseNormalizedPreservingOriginal(
        rawText: String,
        labels: List<String>,
        stopKeywords: List<String>
    ): String {
        val cleanRaw = stripArabicDiacritics(rawText)
        val norm = normOneToOne(cleanRaw)
        for (label in labels.sortedByDescending { it.length }) {
            val lNorm = normOneToOne(stripArabicDiacritics(label))
            val match = Regex("""(?:^|\s)${Regex.escape(lNorm)}(?:\s+|$)""").find(norm)
            if (match != null) {
                val startIdx = match.range.last + 1
                if (startIdx >= cleanRaw.length) continue
                val afterRaw = cleanRaw.substring(startIdx).trimStart()
                if (stopKeywords.isEmpty()) return afterRaw.trim()
                val sliced = cutAtFirstKeywordNormalized(afterRaw, stopKeywords).trim()
                if (sliced.isNotBlank()) return sliced
            }
        }
        return ""
    }

    private fun cutAtFirstKeywordNormalized(cleanRawAfter: String, stopKeywords: List<String>): String {
        val normAfter = normOneToOne(cleanRawAfter)
        var cutIdx = cleanRawAfter.length
        for (stop in stopKeywords) {
            val sNorm = normOneToOne(stripArabicDiacritics(stop))
            val m = Regex("""(?<=^|\s)${Regex.escape(sNorm)}(?=\s|$)""").find(normAfter)
            if (m != null && m.range.first < cutIdx) {
                cutIdx = m.range.first
            }
        }
        return cleanRawAfter.substring(0, cutIdx)
    }

    private fun splitOrderSegments(text: String): List<String> {
        val preSplit = stripArabicDiacritics(text)
            .replace(Regex("""^(بيع|بيعلي|بدي ابيع|اشترى|شراء|اضف|أضف|فاتوره|فاتورة)\s+"""), "")
            .replace(Regex("""\s+(للزبون|للعميل|من المورد|من مورد|نقدي|اجل|آجل|دين).*$"""), "")
        return preSplit
            .split(Regex("""\s*(?:،|,|\+|و\s+(?=\d|[أ-ي]))\s*"""))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }

    private fun matchSegmentToProduct(segment: String, products: List<ProductEntity>): VoiceMatchedOrderLine? {
        val normSeg = CatalogBulkImportEngine.normalizeArabicKey(segment)
        val qtyMatch = Regex("""(?:^|\s)(\d+(?:\.\d+)?)(?=\s|$)""").find(normSeg)
        val qty = qtyMatch?.groupValues?.get(1)?.toDoubleOrNull() ?: 1.0

        val detectedUnit = CatalogBulkImportEngine.supportedUnits.firstOrNull { u ->
            val uKey = CatalogBulkImportEngine.normalizeArabicKey(u)
            Regex("""(?:^|\s)$uKey(?=\s|$)""").containsMatchIn(normSeg)
        }

        val cleanedForProduct = normSeg
            .replace(Regex("""(?:^|\s)\d+(?:\.\d+)?(?=\s|$)"""), " ")
            .let { s ->
                var acc = s
                CatalogBulkImportEngine.supportedUnits.forEach { u ->
                    acc = acc.replace(Regex("""(?:^|\s)${CatalogBulkImportEngine.normalizeArabicKey(u)}(?=\s|$)"""), " ")
                }
                acc
            }
            .trim()

        val best = findBestProductMatch(cleanedForProduct.ifBlank { normSeg }, products) ?: return null
        return VoiceMatchedOrderLine(
            spokenFragment = segment,
            product = best.first,
            quantity = qty.coerceAtLeast(0.01),
            unit = detectedUnit ?: best.first.unit,
            matchScore = best.second
        )
    }

    fun findBestProductMatch(query: String, products: List<ProductEntity>): Pair<ProductEntity, Double>? {
        val qNorm = expandSynonyms(CatalogBulkImportEngine.normalizeArabicKey(query))
        if (qNorm.isBlank()) return null
        val qTokens = qNorm.split(' ').filter { it.length >= 2 }.toSet()

        var bestProd: ProductEntity? = null
        var bestScore = 0.0

        for (p in products) {
            if (p.deleted) continue
            val pNorm = expandSynonyms(CatalogBulkImportEngine.normalizeArabicKey(p.name))
            val score = when {
                pNorm == qNorm -> 1.0
                p.sku.isNotBlank() && p.sku.equals(query.trim(), ignoreCase = true) -> 1.0
                p.barcode.isNotBlank() && p.barcode == query.trim() -> 1.0
                pNorm.contains(qNorm) && qNorm.length >= 3 -> 0.88
                qNorm.contains(pNorm) && pNorm.length >= 3 -> 0.85
                else -> {
                    val pTokens = pNorm.split(' ').filter { it.length >= 2 }.toSet()
                    if (qTokens.isEmpty() || pTokens.isEmpty()) 0.0
                    else {
                        val overlap = qTokens.intersect(pTokens).size.toDouble()
                        val partialMatches = qTokens.count { qt -> pTokens.any { pt -> pt.contains(qt) || qt.contains(pt) } }
                        val combined = maxOf(overlap, partialMatches * 0.8)
                        val symmetric = combined / maxOf(qTokens.size, pTokens.size).toDouble()
                        val productRecall = combined / pTokens.size.toDouble()
                        if (overlap >= 2.0) maxOf(symmetric, 0.45 + 0.4 * productRecall)
                        else maxOf(symmetric, productRecall * 0.7)
                    }
                }
            }
            if (score > bestScore) {
                bestScore = score
                bestProd = p
            }
        }

        return if (bestProd != null && bestScore >= 0.34) bestProd to bestScore else null
    }

    private fun expandSynonyms(norm: String): String {
        return norm.split(' ').joinToString(" ") { token ->
            synonymTokens[token] ?: token
        }
    }

    private fun extractCustomer(text: String, customers: List<CustomerEntity>): Pair<CustomerEntity?, String> {
        val spoken = extractLabeledPhraseNormalizedPreservingOriginal(text, listOf("للزبون", "للعميل", "الزبون", "زبون"), listOf("نقدي", "اجل", "آجل", "دين", "جزئي", "دولار", "سوري"))
        val spokenNorm = CatalogBulkImportEngine.normalizeArabicKey(spoken)
        val normText = spokenNorm.ifBlank { CatalogBulkImportEngine.normalizeArabicKey(text) }
        val match = customers.firstOrNull { c ->
            val cn = CatalogBulkImportEngine.normalizeArabicKey(c.name)
            cn.isNotBlank() && (normText.contains(cn) || (spokenNorm.length >= 2 && cn.contains(spokenNorm)))
        }
        return match to spoken
    }

    private fun extractSupplier(text: String, suppliers: List<SupplierEntity>): Pair<SupplierEntity?, String> {
        val spoken = extractLabeledPhraseNormalizedPreservingOriginal(text, listOf("من المورد", "من مورد", "المورد", "مورد"), listOf("نقدي", "اجل", "آجل", "دين", "بسعر", "سعر", "دولار", "سوري"))
        val spokenNorm = CatalogBulkImportEngine.normalizeArabicKey(spoken)
        val normText = spokenNorm.ifBlank { CatalogBulkImportEngine.normalizeArabicKey(text) }
        val match = suppliers.firstOrNull { s ->
            val sn = CatalogBulkImportEngine.normalizeArabicKey(s.name)
            sn.isNotBlank() && (normText.contains(sn) || (spokenNorm.length >= 2 && sn.contains(spokenNorm)))
        }
        return match to spoken
    }

    private fun detectCurrency(norm: String, defaultCurrency: CurrencyCode): CurrencyCode = when {
        norm.contains("سوري") || norm.contains("ليره") || norm.contains("ل س") || norm.contains("syp") -> CurrencyCode.SYP
        norm.contains("دولار") || norm.contains("$") || norm.contains("usd") -> CurrencyCode.USD
        else -> defaultCurrency
    }

    private fun extractFirstNumber(text: String): Double? =
        Regex("""(\d+(?:\.\d+)?)""").find(text)?.groupValues?.get(1)?.toDoubleOrNull()

    private fun extractLastNumber(text: String): Double? =
        Regex("""(\d+(?:\.\d+)?)""").findAll(text).lastOrNull()?.groupValues?.get(1)?.toDoubleOrNull()

    private fun extractNumberPrecedingStandaloneCount(norm: String): Double? =
        Regex("""(?:^|\s)(\d+(?:\.\d+)?)\s+(?:حبه|قطعه|علبه|كرتونه|متر|كيلو)(?=\s|$)""").find(norm)?.groupValues?.get(1)?.toDoubleOrNull()

    private fun extractLabeledNumber(norm: String, labels: List<String>): Double? {
        for (label in labels.sortedByDescending { it.length }) {
            val lNorm = CatalogBulkImportEngine.normalizeArabicKey(label)
            val regex = Regex("""(?:^|\s)${Regex.escape(lNorm)}\s+(?:هو\s+|بـ\s*|الي\s*|إلى\s*|الى\s*)?(\d+(?:\.\d+)?)""")
            val found = regex.find(norm)?.groupValues?.get(1)?.toDoubleOrNull()
            if (found != null) return found
        }
        return null
    }

    private fun extractLabeledToken(norm: String, labels: List<String>): String {
        for (label in labels.sortedByDescending { it.length }) {
            val lNorm = CatalogBulkImportEngine.normalizeArabicKey(label)
            val regex = Regex("""(?:^|\s)${Regex.escape(lNorm)}\s+([^\s]+)""")
            val found = regex.find(norm)?.groupValues?.get(1)?.trim()
            if (!found.isNullOrBlank()) return found
        }
        return ""
    }

    private fun Double.formatQty(): String =
        if (this % 1.0 == 0.0) this.toLong().toString() else String.format(Locale.US, "%.2f", this)
}
