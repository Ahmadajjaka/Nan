package com.example.imports

import com.example.data.local.*
import com.example.data.repository.StoreRepository
import com.example.domain.model.MovementType
import java.util.Locale
import java.util.UUID

enum class CatalogImportField(
    val labelAr: String,
    val templateHeaderAr: String,
    val required: Boolean = false
) {
    SKU("رمز الصنف (SKU)", "رمز الصنف"),
    NAME("اسم الصنف *", "اسم الصنف", required = true),
    CATEGORY("التصنيف (ELE/SAN/BLD/GEN)", "التصنيف"),
    UNIT("الوحدة (قطعة/كرتون/...)", "الوحدة"),
    QUANTITY("الكمية", "الكمية"),
    PURCHASE_PRICE("سعر الشراء ($)", "سعر الشراء"),
    RETAIL_PRICE("سعر البيع مفرق ($)", "سعر البيع مفرق"),
    WHOLESALE_PRICE("سعر البيع جملة ($)", "سعر البيع جملة"),
    MIN_STOCK("الحد الأدنى للمخزون", "الحد الأدنى للمخزون"),
    BARCODE("الباركود", "الباركود"),
    SUPPLIER("المورد", "المورد"),
    NOTES("الملاحظات", "الملاحظات")
}

enum class BulkImportMode(val labelAr: String, val descriptionAr: String) {
    ADD_NEW(
        labelAr = "إضافة جديد",
        descriptionAr = "إضافة الأصناف الجديدة فقط مع التعامل مع المكررات حسب السياسة المختارة"
    ),
    UPDATE_EXISTING(
        labelAr = "تحديث الموجود",
        descriptionAr = "تحديث الأصناف المطابقة برمز الصنف أو الباركود، مع حماية الكميات افتراضياً"
    ),
    FULL_REPLACE(
        labelAr = "استبدال كامل",
        descriptionAr = "إنشاء نسخة احتياطية تلقائية ثم استبدال كتالوج الأصناف بالكامل بالملف المستورد"
    )
}

enum class DuplicateHandlingPolicy(val labelAr: String) {
    SKIP("تجاوز المكرر"),
    UPDATE("تحديث الموجود"),
    MERGE("دمج ذكي (تحديث الفارغ/الأسعار)")
}

enum class ImportRowValidationStatus(val labelAr: String) {
    VALID_NEW("صحيح (جديد)"),
    DUPLICATE("مكرر"),
    ERROR("خطأ")
}

data class CatalogImportRowPreview(
    val rowNumber: Int, // 1-based Excel data row (after header)
    val rawCells: List<String>,
    val sku: String,
    val name: String,
    val rawCategory: String,
    val resolvedCategoryId: String,
    val resolvedCategoryName: String,
    val normalizedUnit: String,
    val quantity: Double?,
    val purchasePrice: Double?,
    val retailPrice: Double?,
    val wholesalePrice: Double?,
    val minStock: Double?,
    val barcode: String,
    val supplierName: String,
    val notes: String,
    val status: ImportRowValidationStatus,
    val matchedExistingId: String? = null,
    val duplicateMatchReason: String = "",
    val errorReasons: List<String> = emptyList()
)

data class CatalogImportPreview(
    val format: SpreadsheetFormat,
    val headers: List<String>,
    val rawRows: List<List<String>>,
    val columnMapping: Map<CatalogImportField, Int?>,
    val rows: List<CatalogImportRowPreview>,
    val validNewCount: Int,
    val duplicateCount: Int,
    val errorCount: Int,
    val unmappedCategoriesToCreate: List<String>,
    val unmappedSuppliersToCreate: List<String>
)

data class CatalogImportReport(
    val totalRows: Int,
    val addedCount: Int,
    val updatedCount: Int,
    val skippedCount: Int,
    val failedCount: Int,
    val safetyBackupFileName: String,
    val errorRows: List<CatalogImportRowPreview>,
    val durationMs: Long
)

object CatalogBulkImportEngine {

    val supportedUnits = listOf("قطعة", "كرتون", "دستة", "متر", "كيلو", "لتر", "طقم", "علبة")

    fun normalizeDigits(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                in '٠'..'٩' -> sb.append(('0'.code + (ch - '٠')).toChar())
                in '۰'..'۹' -> sb.append(('0'.code + (ch - '۰')).toChar())
                '٫', '،' -> sb.append('.')
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    /**
     * Normalizes Arabic spelling variants so minor orthographic differences
     * (أ/إ/آ, ة/ه, ى/ي, harakat, extra spaces) don't fragment categories or create accidental duplicates.
     */
    fun normalizeArabicKey(input: String): String {
        val latinDigits = normalizeDigits(input.trim().lowercase(Locale.ROOT))
        val sb = StringBuilder(latinDigits.length)
        var lastWasSpace = false
        for (ch in latinDigits) {
            val code = ch.code
            // Strip Arabic harakat & tatweel
            if (code in 0x064B..0x065F || code == 0x0670 || ch == 'ـ') continue
            val normalized = when (ch) {
                'أ', 'إ', 'آ', 'ٱ' -> 'ا'
                'ى' -> 'ي'
                'ة' -> 'ه'
                'ؤ' -> 'و'
                'ئ' -> 'ي'
                '-', '_', '/', '\\' -> ' '
                else -> ch
            }
            if (normalized.isWhitespace()) {
                if (!lastWasSpace && sb.isNotEmpty()) {
                    sb.append(' ')
                    lastWasSpace = true
                }
            } else {
                sb.append(normalized)
                lastWasSpace = false
            }
        }
        return sb.toString().trim()
    }

    fun normalizeUnit(raw: String?): String {
        val clean = normalizeArabicKey(raw.orEmpty())
        if (clean.isBlank()) return "قطعة"
        return when (clean) {
            "قطعه", "قطع", "حبه", "حبات", "عدد", "pcs", "piece", "pc", "unit" -> "قطعة"
            "كرتون", "كرتونه", "كراتين", "صندوق", "صناديق", "باكيت", "ctn", "carton", "box" -> "كرتون"
            "دسته", "درزن", "دزينه", "dozen", "doz" -> "دستة"
            "متر", "امتار", "م", "meter", "metre", "mtr" -> "متر"
            "كيلو", "كغ", "كيلوغرام", "كيلوجرام", "kg", "kilo" -> "كيلو"
            "لتر", "ليتر", "ل", "liter", "litre", "ltr" -> "لتر"
            "طقم", "اطقم", "سيت", "set" -> "طقم"
            "علبه", "علب", "can", "pack", "tin" -> "علبة"
            else -> supportedUnits.firstOrNull { normalizeArabicKey(it) == clean } ?: raw!!.trim()
        }
    }

    fun resolveCategoryIdAndName(
        rawCategory: String?,
        existingCategories: List<CategoryEntity>
    ): Pair<String, String> {
        val trimmed = rawCategory.orEmpty().trim()
        val key = normalizeArabicKey(trimmed)
        if (key.isEmpty()) {
            val gen = existingCategories.firstOrNull { it.id == "cat_small_hardware" }
            return "cat_small_hardware" to (gen?.name ?: "عامة")
        }

        // Standard hardware store codes ELE / SAN / BLD / GEN
        when (key) {
            "ele", "كهربا", "كهربائيه", "كهربائيات", "ادوات كهربائيه", "مواد كهربائيه" -> {
                val found = existingCategories.firstOrNull { it.id == "cat_electrical" }
                return "cat_electrical" to (found?.name ?: "كهربائيات")
            }
            "san", "صحيه", "صحي", "سباكه", "تمديدات صحيه", "ادوات صحيه" -> {
                val found = existingCategories.firstOrNull { it.id == "cat_plumbing" }
                return "cat_plumbing" to (found?.name ?: "تمديدات صحية")
            }
            "bld", "بناء", "مواد بناء", "انشائي", "انشائيه", "دهانات وبناء" -> {
                val found = existingCategories.firstOrNull { it.id == "cat_building" }
                return "cat_building" to (found?.name ?: "مواد بناء")
            }
            "gen", "عامه", "عام", "خردوات", "خردوات عامه", "خردوات صغيره", "متفرقات" -> {
                val found = existingCategories.firstOrNull { it.id == "cat_small_hardware" }
                return "cat_small_hardware" to (found?.name ?: "خردوات صغيرة")
            }
        }

        val existingMatch = existingCategories.firstOrNull {
            it.id.equals(trimmed, ignoreCase = true) || normalizeArabicKey(it.name) == key
        }
        if (existingMatch != null) {
            return existingMatch.id to existingMatch.name
        }

        val generatedId = "cat_imp_${key.hashCode().toUInt().toString(16)}"
        return generatedId to trimmed
    }

    fun autoDetectColumnMapping(headers: List<String>): Map<CatalogImportField, Int?> {
        val normalizedHeaders = headers.map { normalizeArabicKey(it) }
        val usedIndices = mutableSetOf<Int>()
        val result = linkedMapOf<CatalogImportField, Int?>()

        val synonyms: Map<CatalogImportField, List<String>> = mapOf(
            CatalogImportField.SKU to listOf("رمز الصنف", "رمز الماده", "الكود", "كود الصنف", "sku", "code", "item code"),
            CatalogImportField.NAME to listOf("اسم الصنف", "اسم الماده", "الصنف", "الماده", "الاسم", "name", "product name", "item name"),
            CatalogImportField.CATEGORY to listOf("التصنيف", "الفئه", "القسم", "المجموعه", "category", "cat", "group"),
            CatalogImportField.UNIT to listOf("الوحده", "وحده القياس", "وحده المفرق", "unit", "uom"),
            CatalogImportField.QUANTITY to listOf("الكميه", "الرصيد", "المخزون", "العدد", "quantity", "qty", "stock"),
            CatalogImportField.PURCHASE_PRICE to listOf("سعر الشراء", "التكلفه", "سعر التكلفه", "الشراء", "cost", "purchase price", "buy price"),
            CatalogImportField.RETAIL_PRICE to listOf("سعر البيع مفرق", "سعر المفرق", "سعر البيع", "المفرق", "سعر مفرق", "retail price", "retail", "price"),
            CatalogImportField.WHOLESALE_PRICE to listOf("سعر البيع جملة", "سعر البيع جمله", "سعر الجمله", "جمله", "سعر جمله", "wholesale price", "wholesale"),
            CatalogImportField.MIN_STOCK to listOf("الحد الادني للمخزون", "الحد الادني", "حد التنبيه", "حد الطلب", "min stock", "minimum stock", "min alert"),
            CatalogImportField.BARCODE to listOf("الباركود", "باركود", "رمز الباركود", "barcode", "ean", "upc"),
            CatalogImportField.SUPPLIER to listOf("المورد", "اسم المورد", "الشركه المورده", "supplier", "vendor"),
            CatalogImportField.NOTES to listOf("الملاحظات", "ملاحظات", "ملاحظه", "وصف", "notes", "note", "remarks")
        )

        for (field in CatalogImportField.entries) {
            val targets = synonyms[field].orEmpty()
            var matchIdx: Int? = null
            // Pass 1: exact normalized match
            for (t in targets) {
                val idx = normalizedHeaders.indices.firstOrNull { i ->
                    normalizedHeaders[i] == t && i !in usedIndices
                }
                if (idx != null) {
                    matchIdx = idx
                    break
                }
            }
            // Pass 2: contains match
            if (matchIdx == null) {
                for (t in targets) {
                    val idx = normalizedHeaders.indices.firstOrNull { i ->
                        val h = normalizedHeaders[i]
                        i !in usedIndices && h.isNotBlank() && (h.contains(t) || t.contains(h))
                    }
                    if (idx != null) {
                        matchIdx = idx
                        break
                    }
                }
            }
            if (matchIdx != null) usedIndices.add(matchIdx)
            result[field] = matchIdx
        }
        return result
    }

    fun buildPreview(
        spreadsheet: ParsedSpreadsheet,
        mapping: Map<CatalogImportField, Int?>,
        existingProducts: List<ProductEntity>,
        existingCategories: List<CategoryEntity>,
        existingSuppliers: List<SupplierEntity>,
        importMode: BulkImportMode
    ): CatalogImportPreview {
        val bySku = existingProducts
            .filter { it.sku.isNotBlank() }
            .associateBy { it.sku.trim().lowercase(Locale.ROOT) }
        val byBarcode = existingProducts
            .filter { it.barcode.isNotBlank() }
            .associateBy { it.barcode.trim().lowercase(Locale.ROOT) }
        val byNormalizedName = existingProducts
            .associateBy { normalizeArabicKey(it.name) }

        val seenFileSkus = HashSet<String>()
        val seenFileBarcodes = HashSet<String>()
        val seenFileNames = HashSet<String>()

        val categoriesToCreate = LinkedHashSet<String>()
        val suppliersToCreate = LinkedHashSet<String>()
        val existingCatIds = existingCategories.map { it.id }.toSet()
        val existingSupKeys = existingSuppliers.map { normalizeArabicKey(it.name) }.toSet()

        fun cell(row: List<String>, field: CatalogImportField): String {
            val idx = mapping[field] ?: return ""
            return row.getOrElse(idx) { "" }.trim()
        }

        fun parseDoubleOrNull(raw: String): Double? {
            if (raw.isBlank()) return null
            val cleaned = normalizeDigits(raw)
                .replace("$", "")
                .replace("ل.س", "")
                .replace("syp", "", ignoreCase = true)
                .replace("usd", "", ignoreCase = true)
                .replace(" ", "")
            return cleaned.toDoubleOrNull()
        }

        val previews = ArrayList<CatalogImportRowPreview>(spreadsheet.rows.size)
        var validNewCount = 0
        var duplicateCount = 0
        var errorCount = 0

        spreadsheet.rows.forEachIndexed { index, rawRow ->
            val rowNum = index + 2 // Excel row number (header = 1)
            val sku = cell(rawRow, CatalogImportField.SKU)
            val name = cell(rawRow, CatalogImportField.NAME)
            val rawCat = cell(rawRow, CatalogImportField.CATEGORY)
            val rawUnit = cell(rawRow, CatalogImportField.UNIT)
            val rawQty = cell(rawRow, CatalogImportField.QUANTITY)
            val rawPurchase = cell(rawRow, CatalogImportField.PURCHASE_PRICE)
            val rawRetail = cell(rawRow, CatalogImportField.RETAIL_PRICE)
            val rawWholesale = cell(rawRow, CatalogImportField.WHOLESALE_PRICE)
            val rawMinStock = cell(rawRow, CatalogImportField.MIN_STOCK)
            val barcode = cell(rawRow, CatalogImportField.BARCODE)
            val supplier = cell(rawRow, CatalogImportField.SUPPLIER)
            val notes = cell(rawRow, CatalogImportField.NOTES)

            val errors = ArrayList<String>()
            if (name.isBlank()) {
                errors.add("اسم الصنف فارغ")
            }

            val qty = if (rawQty.isBlank()) null else parseDoubleOrNull(rawQty)?.also {
                if (it < 0.0) errors.add("الكمية لا يمكن أن تكون سالبة")
            } ?: run {
                errors.add("صيغة الكمية غير صالحة: $rawQty")
                null
            }

            val purchase = if (rawPurchase.isBlank()) null else parseDoubleOrNull(rawPurchase)?.also {
                if (it < 0.0) errors.add("سعر الشراء لا يمكن أن يكون سالباً")
            } ?: run {
                errors.add("صيغة سعر الشراء غير صالحة: $rawPurchase")
                null
            }

            val retail = if (rawRetail.isBlank()) null else parseDoubleOrNull(rawRetail)?.also {
                if (it < 0.0) errors.add("سعر المفرق لا يمكن أن يكون سالباً")
            } ?: run {
                errors.add("صيغة سعر المفرق غير صالحة: $rawRetail")
                null
            }

            val wholesale = if (rawWholesale.isBlank()) null else parseDoubleOrNull(rawWholesale)?.also {
                if (it < 0.0) errors.add("سعر الجملة لا يمكن أن يكون سالباً")
            } ?: run {
                errors.add("صيغة سعر الجملة غير صالحة: $rawWholesale")
                null
            }

            val minStock = if (rawMinStock.isBlank()) null else parseDoubleOrNull(rawMinStock)?.also {
                if (it < 0.0) errors.add("الحد الأدنى للمخزون لا يمكن أن يكون سالباً")
            } ?: run {
                errors.add("صيغة الحد الأدنى غير صالحة: $rawMinStock")
                null
            }

            val (catId, catName) = resolveCategoryIdAndName(rawCat, existingCategories)
            if (catId !in existingCatIds && catId.startsWith("cat_imp_") && catName.isNotBlank()) {
                categoriesToCreate.add(catName)
            }
            if (supplier.isNotBlank() && normalizeArabicKey(supplier) !in existingSupKeys) {
                suppliersToCreate.add(supplier)
            }

            val unit = normalizeUnit(rawUnit)
            val skuKey = sku.lowercase(Locale.ROOT)
            val barcodeKey = barcode.lowercase(Locale.ROOT)
            val normName = normalizeArabicKey(name)

            var matchedExisting: ProductEntity? = null
            var dupReason = ""

            if (skuKey.isNotEmpty() && bySku.containsKey(skuKey) && importMode != BulkImportMode.FULL_REPLACE) {
                matchedExisting = bySku[skuKey]
                dupReason = "تطابق رمز الصنف (SKU)"
            } else if (barcodeKey.isNotEmpty() && byBarcode.containsKey(barcodeKey) && importMode != BulkImportMode.FULL_REPLACE) {
                matchedExisting = byBarcode[barcodeKey]
                dupReason = "تطابق الباركود"
            } else if (normName.isNotEmpty() && byNormalizedName.containsKey(normName) && importMode != BulkImportMode.FULL_REPLACE) {
                matchedExisting = byNormalizedName[normName]
                dupReason = "تطابق اسم الصنف بعد توحيد الإملاء العربي"
            }

            // Also detect intra-file duplicates
            if (dupReason.isEmpty()) {
                if (skuKey.isNotEmpty() && !seenFileSkus.add(skuKey)) {
                    dupReason = "تكرار رمز الصنف (SKU) داخل الملف"
                } else if (barcodeKey.isNotEmpty() && !seenFileBarcodes.add(barcodeKey)) {
                    dupReason = "تكرار الباركود داخل الملف"
                } else if (normName.isNotEmpty() && !seenFileNames.add(normName)) {
                    dupReason = "تكرار اسم الصنف داخل الملف"
                }
            } else {
                if (skuKey.isNotEmpty()) seenFileSkus.add(skuKey)
                if (barcodeKey.isNotEmpty()) seenFileBarcodes.add(barcodeKey)
                if (normName.isNotEmpty()) seenFileNames.add(normName)
            }

            if (importMode == BulkImportMode.UPDATE_EXISTING && matchedExisting == null && errors.isEmpty()) {
                errors.add("لم يُعثر على الصنف في قاعدة البيانات للتحديث")
            }

            val status = when {
                errors.isNotEmpty() -> ImportRowValidationStatus.ERROR
                dupReason.isNotEmpty() -> ImportRowValidationStatus.DUPLICATE
                else -> ImportRowValidationStatus.VALID_NEW
            }

            when (status) {
                ImportRowValidationStatus.ERROR -> errorCount++
                ImportRowValidationStatus.DUPLICATE -> duplicateCount++
                ImportRowValidationStatus.VALID_NEW -> validNewCount++
            }

            previews.add(
                CatalogImportRowPreview(
                    rowNumber = rowNum,
                    rawCells = rawRow,
                    sku = sku,
                    name = name,
                    rawCategory = rawCat,
                    resolvedCategoryId = catId,
                    resolvedCategoryName = catName,
                    normalizedUnit = unit,
                    quantity = qty,
                    purchasePrice = purchase,
                    retailPrice = retail,
                    wholesalePrice = wholesale,
                    minStock = minStock,
                    barcode = barcode,
                    supplierName = supplier,
                    notes = notes,
                    status = status,
                    matchedExistingId = matchedExisting?.id,
                    duplicateMatchReason = dupReason,
                    errorReasons = errors
                )
            )
        }

        return CatalogImportPreview(
            format = spreadsheet.format,
            headers = spreadsheet.headers,
            rawRows = spreadsheet.rows,
            columnMapping = mapping,
            rows = previews,
            validNewCount = validNewCount,
            duplicateCount = duplicateCount,
            errorCount = errorCount,
            unmappedCategoriesToCreate = categoriesToCreate.toList(),
            unmappedSuppliersToCreate = suppliersToCreate.toList()
        )
    }

    suspend fun commitImport(
        repository: StoreRepository,
        preview: CatalogImportPreview,
        existingProducts: List<ProductEntity>,
        existingCategories: List<CategoryEntity>,
        existingSuppliers: List<SupplierEntity>,
        importMode: BulkImportMode,
        duplicatePolicy: DuplicateHandlingPolicy,
        allowQuantityUpdateOnPriceEdit: Boolean,
        enqueueForFirebaseSync: Boolean,
        safetyBackupFileName: String,
        actorUid: String,
        actorName: String,
        onFailSimulateAfterWrite: Boolean = false
    ): CatalogImportReport {
        val start = System.currentTimeMillis()
        val now = start

        val existingById = existingProducts.associateBy { it.id }
        val existingCatIds = existingCategories.map { it.id }.toMutableSet()
        val newCategories = mutableListOf<CategoryEntity>()

        val supplierByNormName = existingSuppliers.associateBy { normalizeArabicKey(it.name) }.toMutableMap()
        val newSuppliers = mutableListOf<SupplierEntity>()

        val productsToUpsert = LinkedHashMap<String, ProductEntity>()
        val stockMovements = ArrayList<StockMovementEntity>()
        val errorRows = ArrayList<CatalogImportRowPreview>()

        var addedCount = 0
        var updatedCount = 0
        var skippedCount = 0
        var failedCount = 0

        for (row in preview.rows) {
            if (row.status == ImportRowValidationStatus.ERROR) {
                failedCount++
                errorRows.add(row)
                continue
            }

            // Ensure category exists
            if (row.resolvedCategoryId !in existingCatIds) {
                existingCatIds.add(row.resolvedCategoryId)
                newCategories.add(
                    CategoryEntity(
                        id = row.resolvedCategoryId,
                        name = row.resolvedCategoryName.ifBlank { "عامة" },
                        iconKey = "hardware",
                        sortOrder = existingCatIds.size,
                        createdAt = now,
                        updatedAt = now,
                        createdBy = actorUid,
                        syncStatus = "PENDING"
                    )
                )
            }

            // Ensure supplier exists if supplied
            var supplierId = ""
            if (row.supplierName.isNotBlank()) {
                val supKey = normalizeArabicKey(row.supplierName)
                val existingSup = supplierByNormName[supKey]
                if (existingSup != null) {
                    supplierId = existingSup.id
                } else {
                    val newSup = SupplierEntity(
                        id = "sup_${UUID.randomUUID().toString().take(8)}",
                        name = row.supplierName,
                        createdAt = now,
                        updatedAt = now,
                        createdBy = actorUid,
                        syncStatus = "PENDING"
                    )
                    supplierByNormName[supKey] = newSup
                    newSuppliers.add(newSup)
                    supplierId = newSup.id
                }
            }

            val alreadyStaged = row.matchedExistingId?.let { productsToUpsert[it] }
            val existing = row.matchedExistingId?.let { existingById[it] }

            if (row.status == ImportRowValidationStatus.DUPLICATE) {
                if (alreadyStaged != null) {
                    // Already updated/staged by an earlier row in this same spreadsheet
                    if (duplicatePolicy == DuplicateHandlingPolicy.MERGE) {
                        val merged = mergeProductFields(
                            base = alreadyStaged,
                            row = row,
                            supplierId = supplierId,
                            mergeBlankOnly = true,
                            allowQtyUpdate = allowQuantityUpdateOnPriceEdit,
                            now = now
                        )
                        productsToUpsert[merged.id] = merged
                    }
                    skippedCount++
                    continue
                }

                if (existing == null) {
                    // Duplicate within the spreadsheet itself (not in DB prior to batch)
                    val staged = productsToUpsert.values.firstOrNull {
                        (row.sku.isNotBlank() && it.sku.equals(row.sku, ignoreCase = true)) ||
                            (row.barcode.isNotBlank() && it.barcode.equals(row.barcode, ignoreCase = true)) ||
                            normalizeArabicKey(it.name) == normalizeArabicKey(row.name)
                    }
                    if (staged != null && duplicatePolicy == DuplicateHandlingPolicy.MERGE) {
                        val merged = mergeProductFields(
                            base = staged,
                            row = row,
                            supplierId = supplierId,
                            mergeBlankOnly = true,
                            allowQtyUpdate = allowQuantityUpdateOnPriceEdit,
                            now = now
                        )
                        productsToUpsert[merged.id] = merged
                    }
                    skippedCount++
                    continue
                }

                when (duplicatePolicy) {
                    DuplicateHandlingPolicy.SKIP -> {
                        skippedCount++
                        continue
                    }
                    DuplicateHandlingPolicy.UPDATE, DuplicateHandlingPolicy.MERGE -> {
                        val updated = mergeProductFields(
                            base = existing,
                            row = row,
                            supplierId = supplierId,
                            mergeBlankOnly = (duplicatePolicy == DuplicateHandlingPolicy.MERGE),
                            allowQtyUpdate = allowQuantityUpdateOnPriceEdit,
                            now = now
                        )
                        productsToUpsert[updated.id] = updated
                        updatedCount++
                        if (allowQuantityUpdateOnPriceEdit && row.quantity != null && kotlin.math.abs(row.quantity - existing.quantity) > 0.0001) {
                            stockMovements.add(
                                StockMovementEntity(
                                    id = UUID.randomUUID().toString(),
                                    productId = updated.id,
                                    productName = updated.name,
                                    movementType = MovementType.ADJUSTMENT.name,
                                    quantityDelta = row.quantity - existing.quantity,
                                    unitCostUsd = updated.weightedAvgCostUsd,
                                    referenceId = updated.id,
                                    note = "تعديل كمية عبر الاستيراد الجماعي",
                                    createdByName = actorName,
                                    createdAt = now,
                                    updatedAt = now,
                                    createdBy = actorUid,
                                    syncStatus = "PENDING"
                                )
                            )
                        }
                    }
                }
            } else {
                // New product (or replacement product in FULL_REPLACE)
                if (existing != null && importMode == BulkImportMode.UPDATE_EXISTING) {
                    val updated = mergeProductFields(
                        base = existing,
                        row = row,
                        supplierId = supplierId,
                        mergeBlankOnly = false,
                        allowQtyUpdate = allowQuantityUpdateOnPriceEdit,
                        now = now
                    )
                    productsToUpsert[updated.id] = updated
                    updatedCount++
                } else {
                    val cost = row.purchasePrice ?: 0.0
                    val retail = row.retailPrice ?: cost
                    val wholesale = row.wholesalePrice ?: retail
                    val qty = row.quantity ?: 0.0
                    val id = "prd_${UUID.randomUUID().toString().take(12)}"
                    val created = ProductEntity(
                        id = id,
                        name = row.name,
                        categoryId = row.resolvedCategoryId,
                        sku = row.sku,
                        barcode = row.barcode,
                        unit = row.normalizedUnit,
                        wholesaleUnit = "كرتون",
                        unitsPerWholesale = 1.0,
                        purchasePrice = cost,
                        purchaseCurrency = "USD",
                        weightedAvgCostUsd = cost,
                        retailPrice = retail,
                        wholesalePrice = wholesale,
                        saleCurrency = "USD",
                        quantity = qty,
                        minStockAlert = row.minStock ?: 5.0,
                        defaultSupplierId = supplierId,
                        notes = row.notes,
                        createdAt = now,
                        updatedAt = now,
                        createdBy = actorUid,
                        syncStatus = "PENDING"
                    )
                    productsToUpsert[id] = created
                    addedCount++
                    if (qty > 0.0) {
                        stockMovements.add(
                            StockMovementEntity(
                                id = UUID.randomUUID().toString(),
                                productId = id,
                                productName = created.name,
                                movementType = MovementType.ADJUSTMENT.name,
                                quantityDelta = qty,
                                unitCostUsd = cost,
                                referenceId = id,
                                note = "رصيد افتتاحي عبر الاستيراد الجماعي",
                                createdByName = actorName,
                                createdAt = now,
                                updatedAt = now,
                                createdBy = actorUid,
                                syncStatus = "PENDING"
                            )
                        )
                    }
                }
            }
        }

        val summary = "استيراد جماعي (${importMode.labelAr}): إضافة $addedCount، تحديث $updatedCount، تجاوز $skippedCount، أخطاء $failedCount"
        repository.commitBulkCatalogBatch(
            fullReplacePrevious = (importMode == BulkImportMode.FULL_REPLACE),
            newCategories = newCategories,
            newSuppliers = newSuppliers,
            productsToUpsert = productsToUpsert.values.toList(),
            stockMovementsToInsert = stockMovements,
            enqueueForFirebaseSync = enqueueForFirebaseSync,
            actorUid = actorUid,
            actorName = actorName,
            summaryNote = summary,
            onFailSimulateAfterWrite = onFailSimulateAfterWrite
        )

        val elapsed = System.currentTimeMillis() - start
        return CatalogImportReport(
            totalRows = preview.rows.size,
            addedCount = addedCount,
            updatedCount = updatedCount,
            skippedCount = skippedCount,
            failedCount = failedCount,
            safetyBackupFileName = safetyBackupFileName,
            errorRows = errorRows,
            durationMs = elapsed
        )
    }

    private fun mergeProductFields(
        base: ProductEntity,
        row: CatalogImportRowPreview,
        supplierId: String,
        mergeBlankOnly: Boolean,
        allowQtyUpdate: Boolean,
        now: Long
    ): ProductEntity {
        val newCost = row.purchasePrice ?: base.purchasePrice
        val newRetail = row.retailPrice ?: base.retailPrice
        val newWholesale = row.wholesalePrice ?: base.wholesalePrice
        val newQty = if (allowQtyUpdate && row.quantity != null) row.quantity else base.quantity
        return base.copy(
            name = if (mergeBlankOnly && base.name.isNotBlank()) base.name else row.name.ifBlank { base.name },
            categoryId = if (mergeBlankOnly && base.categoryId.isNotBlank()) base.categoryId else row.resolvedCategoryId,
            sku = if (mergeBlankOnly && base.sku.isNotBlank()) base.sku else row.sku.ifBlank { base.sku },
            barcode = if (mergeBlankOnly && base.barcode.isNotBlank()) base.barcode else row.barcode.ifBlank { base.barcode },
            unit = if (mergeBlankOnly && base.unit.isNotBlank()) base.unit else row.normalizedUnit,
            purchasePrice = newCost,
            weightedAvgCostUsd = if (row.purchasePrice != null) row.purchasePrice else base.weightedAvgCostUsd,
            retailPrice = newRetail,
            wholesalePrice = newWholesale,
            quantity = newQty,
            minStockAlert = row.minStock ?: base.minStockAlert,
            defaultSupplierId = if (supplierId.isNotBlank()) supplierId else base.defaultSupplierId,
            notes = if (mergeBlankOnly && base.notes.isNotBlank()) base.notes else row.notes.ifBlank { base.notes },
            updatedAt = now,
            syncStatus = "PENDING"
        )
    }

    fun officialTemplateHeaders(): List<String> = CatalogImportField.entries.map { it.templateHeaderAr }

    fun officialTemplateSampleRows(): List<List<String>> = listOf(
        listOf("ELE-1001", "كبل كهرباء نحاس 2.5 مم", "ELE", "متر", "250", "0.65", "0.95", "0.85", "30", "6291000010011", "مؤسسة الشام الكهربائية", "مقاوم للحرارة"),
        listOf("SAN-2001", "حنفية خلاط مطبخ كروم", "SAN", "قطعة", "40", "12.00", "18.50", "16.00", "5", "6291000020010", "شركة النهر للصحية", "ضمان سنة"),
        listOf("BLD-3001", "غراء سيراميك 25 كغ", "BLD", "كيلو", "100", "0.40", "0.70", "0.60", "20", "6291000030019", "مواد بناء حلب", "تخزين جاف"),
        listOf("GEN-4001", "طقم مفكات صليبي وعادي 6 قطع", "GEN", "طقم", "30", "4.50", "7.50", "6.25", "5", "6291000040018", "خردوات السالم", "صناعة أصلية")
    )

    fun exportErrorRowsAsSpreadsheet(
        errorRows: List<CatalogImportRowPreview>,
        format: SpreadsheetFormat
    ): ByteArray {
        val headers = officialTemplateHeaders() + "رقم الصف الأصلي" + "سبب الخطأ"
        val data = errorRows.map { r ->
            listOf(
                r.sku,
                r.name,
                r.rawCategory.ifBlank { r.resolvedCategoryName },
                r.normalizedUnit,
                r.quantity?.toString() ?: "",
                r.purchasePrice?.toString() ?: "",
                r.retailPrice?.toString() ?: "",
                r.wholesalePrice?.toString() ?: "",
                r.minStock?.toString() ?: "",
                r.barcode,
                r.supplierName,
                r.notes,
                r.rowNumber.toString(),
                r.errorReasons.joinToString(" | ")
            )
        }
        return when (format) {
            SpreadsheetFormat.XLSX -> SpreadsheetCodec.writeXlsxToByteArray("أخطاء الاستيراد", headers, data)
            SpreadsheetFormat.CSV -> {
                val out = java.io.ByteArrayOutputStream()
                SpreadsheetCodec.writeCsv(headers, data, out)
                out.toByteArray()
            }
        }
    }
}
