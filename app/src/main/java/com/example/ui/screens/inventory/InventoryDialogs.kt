package com.example.ui.screens.inventory

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import com.example.data.local.*
import com.example.domain.model.*
import com.example.imports.CatalogBulkImportEngine
import com.example.ui.components.ContextualVoiceMicButton
import com.example.ui.components.ContextualVoiceModal
import com.example.ui.theme.LossCrimson
import com.example.ui.theme.ProfitEmerald
import com.example.ui.viewmodel.StoreDataState
import com.example.voice.VoiceParsedAction
import com.example.voice.VoiceScreenContext
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProductEditorDialog(
    state: StoreDataState,
    existing: ProductEntity?,
    categories: List<CategoryEntity>,
    suppliers: List<SupplierEntity>,
    latestRate: Double,
    profitMode: ProfitPercentMode,
    canViewCost: Boolean,
    isAdmin: Boolean,
    onDismiss: () -> Unit,
    onSave: (ProductEntity, Boolean) -> Unit
) {
    val isNew = existing == null
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var selectedCatId by remember {
        mutableStateOf(existing?.categoryId ?: categories.firstOrNull()?.id ?: "cat_small_hardware")
    }
    var subCategory by remember { mutableStateOf(existing?.subCategory.orEmpty()) }
    var unit by remember { mutableStateOf(existing?.unit ?: "قطعة") }
    var wholesaleUnit by remember { mutableStateOf(existing?.wholesaleUnit ?: "كرتونة") }
    var unitsPerWholesale by remember { mutableStateOf(existing?.unitsPerWholesale?.toString() ?: "1") }
    var purchaseCurrency by remember { mutableStateOf(CurrencyCode.fromString(existing?.purchaseCurrency)) }
    var saleCurrency by remember { mutableStateOf(CurrencyCode.fromString(existing?.saleCurrency)) }
    var purchasePrice by remember { mutableStateOf(existing?.purchasePrice?.toString() ?: "") }
    var retailPrice by remember { mutableStateOf(existing?.retailPrice?.toString() ?: "") }
    var wholesalePrice by remember { mutableStateOf(existing?.wholesalePrice?.toString() ?: "") }
    var profitPctText by remember { mutableStateOf("") }
    var quantity by remember { mutableStateOf(existing?.quantity?.toString() ?: "0") }
    var minStock by remember { mutableStateOf(existing?.minStockAlert?.toString() ?: "5") }
    var imageUri by remember { mutableStateOf(existing?.imageUri.orEmpty()) }
    var notes by remember { mutableStateOf(existing?.notes.orEmpty()) }
    var defaultSupplierId by remember { mutableStateOf(existing?.defaultSupplierId.orEmpty()) }
    var showVoiceModal by remember { mutableStateOf(false) }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) imageUri = uri.toString()
    }

    LaunchedEffect(Unit) {
        val pCost = purchasePrice.toDoubleOrNull() ?: 0.0
        val rPrice = retailPrice.toDoubleOrNull() ?: 0.0
        if (pCost > 0 && rPrice > 0) {
            val costUsd = CurrencyUtils.toUsd(pCost, purchaseCurrency, latestRate)
            val saleUsd = CurrencyUtils.toUsd(rPrice, saleCurrency, latestRate)
            val pct = CurrencyUtils.calculateProfitPercent(saleUsd - costUsd, costUsd, saleUsd, profitMode)
            profitPctText = String.format(java.util.Locale.US, "%.1f", pct)
        }
    }

    fun recalcSaleFromPercent(pctStr: String) {
        profitPctText = pctStr
        val pct = pctStr.toDoubleOrNull() ?: return
        val pCost = purchasePrice.toDoubleOrNull() ?: return
        val costInSale = CurrencyUtils.convert(pCost, purchaseCurrency, saleCurrency, latestRate)
        val newSale = CurrencyUtils.calculateSalePriceFromPercent(costInSale, pct, profitMode)
        retailPrice = String.format(java.util.Locale.US, "%.2f", newSale)
    }

    fun recalcPercentFromSale(saleStr: String) {
        retailPrice = saleStr
        val saleVal = saleStr.toDoubleOrNull() ?: return
        val pCost = purchasePrice.toDoubleOrNull() ?: return
        val costUsd = CurrencyUtils.toUsd(pCost, purchaseCurrency, latestRate)
        val saleUsd = CurrencyUtils.toUsd(saleVal, saleCurrency, latestRate)
        val pct = CurrencyUtils.calculateProfitPercent(saleUsd - costUsd, costUsd, saleUsd, profitMode)
        profitPctText = String.format(java.util.Locale.US, "%.1f", pct)
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth().fillMaxHeight(0.92f)
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isNew) "إضافة صنف جديد" else "تعديل: ${existing?.name}",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    ContextualVoiceMicButton(
                        onClick = { showVoiceModal = true },
                        contentDescription = "إملاء بيانات الصنف بالصوت",
                        testTag = "product_editor_voice_mic_btn"
                    )
                }
                Spacer(Modifier.height(10.dp))
                Column(
                    modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = {
                            photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }) {
                            Icon(Icons.Default.AddPhotoAlternate, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(if (imageUri.isBlank()) "صورة الصنف" else "تغيير الصورة")
                        }
                        if (imageUri.isNotBlank()) {
                            AsyncImage(
                                model = imageUri,
                                contentDescription = null,
                                modifier = Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)),
                                contentScale = ContentScale.Crop
                            )
                        }
                    }

                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("اسم الصنف *") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("product_name_input")
                    )

                    // Category selector
                    var catExpanded by remember { mutableStateOf(false) }
                    ExposedDropdownMenuBox(expanded = catExpanded, onExpandedChange = { catExpanded = !catExpanded }) {
                        OutlinedTextField(
                            value = categories.firstOrNull { it.id == selectedCatId }?.name ?: "اختر الفئة",
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("الفئة") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = catExpanded) },
                            modifier = Modifier.menuAnchor().fillMaxWidth()
                        )
                        ExposedDropdownMenu(expanded = catExpanded, onDismissRequest = { catExpanded = false }) {
                            categories.forEach { cat ->
                                DropdownMenuItem(
                                    text = { Text(cat.name) },
                                    onClick = { selectedCatId = cat.id; catExpanded = false }
                                )
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = unit,
                            onValueChange = { unit = it },
                            label = { Text("وحدة المفرق") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = wholesaleUnit,
                            onValueChange = { wholesaleUnit = it },
                            label = { Text("وحدة الجملة") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = unitsPerWholesale,
                            onValueChange = { unitsPerWholesale = it },
                            label = { Text("العدد بالجملة") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(0.9f)
                        )
                    }

                    if (canViewCost && isAdmin) {
                        Text("سعر الشراء والتكلفة", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = purchasePrice,
                                onValueChange = { purchasePrice = it },
                                label = { Text("سعر الشراء") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f).testTag("product_purchase_price_input")
                            )
                            FilterChip(
                                selected = purchaseCurrency == CurrencyCode.USD,
                                onClick = { purchaseCurrency = CurrencyCode.USD },
                                label = { Text("USD") }
                            )
                            FilterChip(
                                selected = purchaseCurrency == CurrencyCode.SYP,
                                onClick = { purchaseCurrency = CurrencyCode.SYP },
                                label = { Text("SYP") }
                            )
                        }
                    }

                    Text("سعر البيع ونسبة الربح", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = retailPrice,
                            onValueChange = { recalcPercentFromSale(it) },
                            label = { Text("سعر المبيع *") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("product_retail_price_input")
                        )
                        FilterChip(
                            selected = saleCurrency == CurrencyCode.USD,
                            onClick = { saleCurrency = CurrencyCode.USD },
                            label = { Text("USD") }
                        )
                        FilterChip(
                            selected = saleCurrency == CurrencyCode.SYP,
                            onClick = { saleCurrency = CurrencyCode.SYP },
                            label = { Text("SYP") }
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = wholesalePrice,
                            onValueChange = { wholesalePrice = it },
                            label = { Text("سعر الجملة") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        if (canViewCost) {
                            OutlinedTextField(
                                value = profitPctText,
                                onValueChange = { recalcSaleFromPercent(it) },
                                label = { Text("نسبة الربح %") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    if (isAdmin) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = quantity,
                                onValueChange = { quantity = it },
                                label = { Text("الكمية الحالية") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f).testTag("product_quantity_input")
                            )
                            OutlinedTextField(
                                value = minStock,
                                onValueChange = { minStock = it },
                                label = { Text("حد التنبيه") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    if (suppliers.isNotEmpty() && isAdmin) {
                        var supExpanded by remember { mutableStateOf(false) }
                        ExposedDropdownMenuBox(expanded = supExpanded, onExpandedChange = { supExpanded = !supExpanded }) {
                            OutlinedTextField(
                                value = suppliers.firstOrNull { it.id == defaultSupplierId }?.name ?: "المورد الافتراضي (اختياري)",
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("المورد") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = supExpanded) },
                                modifier = Modifier.menuAnchor().fillMaxWidth()
                            )
                            ExposedDropdownMenu(expanded = supExpanded, onDismissRequest = { supExpanded = false }) {
                                suppliers.forEach { sup ->
                                    DropdownMenuItem(
                                        text = { Text(sup.name) },
                                        onClick = { defaultSupplierId = sup.id; supExpanded = false }
                                    )
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("ملاحظات") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("إلغاء") }
                    Button(
                        onClick = {
                            val pCost = purchasePrice.toDoubleOrNull() ?: (existing?.purchasePrice ?: 0.0)
                            val rPrice = retailPrice.toDoubleOrNull() ?: 0.0
                            val wPrice = wholesalePrice.toDoubleOrNull() ?: rPrice
                            val costUsd = if (isNew || existing == null) {
                                CurrencyUtils.toUsd(pCost, purchaseCurrency, latestRate)
                            } else {
                                if (pCost != existing.purchasePrice || purchaseCurrency.code != existing.purchaseCurrency) {
                                    CurrencyUtils.toUsd(pCost, purchaseCurrency, latestRate)
                                } else existing.weightedAvgCostUsd
                            }
                            val entity = ProductEntity(
                                id = existing?.id ?: UUID.randomUUID().toString(),
                                name = name.trim(),
                                categoryId = selectedCatId,
                                subCategory = subCategory.trim(),
                                imageUri = imageUri,
                                sku = existing?.sku.orEmpty(),
                                barcode = existing?.barcode.orEmpty(),
                                unit = unit.ifBlank { "قطعة" },
                                wholesaleUnit = wholesaleUnit.ifBlank { "كرتونة" },
                                unitsPerWholesale = unitsPerWholesale.toDoubleOrNull() ?: 1.0,
                                purchasePrice = pCost,
                                purchaseCurrency = purchaseCurrency.code,
                                weightedAvgCostUsd = costUsd,
                                retailPrice = rPrice,
                                wholesalePrice = wPrice,
                                saleCurrency = saleCurrency.code,
                                quantity = quantity.toDoubleOrNull() ?: 0.0,
                                minStockAlert = minStock.toDoubleOrNull() ?: 5.0,
                                defaultSupplierId = defaultSupplierId,
                                notes = notes.trim(),
                                lastSoldAt = existing?.lastSoldAt ?: 0L,
                                createdAt = existing?.createdAt ?: System.currentTimeMillis(),
                                createdBy = existing?.createdBy.orEmpty()
                            )
                            onSave(entity, isNew)
                        },
                        enabled = name.isNotBlank() && (retailPrice.toDoubleOrNull() ?: -1.0) >= 0.0,
                        modifier = Modifier.weight(1f).testTag("save_product_button")
                    ) {
                        Text("حفظ الصنف")
                    }
                }
            }
        }
    }

    if (showVoiceModal) {
        ContextualVoiceModal(
            voiceContext = VoiceScreenContext.PRODUCT_EDITOR,
            state = state,
            onDismiss = { showVoiceModal = false },
            onConfirmAction = { action ->
                if (action is VoiceParsedAction.ProductDraftAction) {
                    if (action.name.isNotBlank()) name = action.name
                    if (!action.categoryId.isNullOrBlank()) selectedCatId = action.categoryId
                    if (action.unit.isNotBlank()) unit = action.unit
                    if (action.purchasePrice != null && isAdmin && canViewCost) {
                        purchasePrice = action.purchasePrice.toString()
                    }
                    if (action.retailPrice != null) {
                        recalcPercentFromSale(action.retailPrice.toString())
                    }
                    if (action.wholesalePrice != null) {
                        wholesalePrice = action.wholesalePrice.toString()
                    }
                    if (action.quantity != null && isAdmin) {
                        quantity = action.quantity.toString()
                    }
                    if (action.minStock != null && isAdmin) {
                        minStock = action.minStock.toString()
                    }
                    if (action.supplierName.isNotBlank()) {
                        val normSup = CatalogBulkImportEngine.normalizeArabicKey(action.supplierName)
                        suppliers.firstOrNull {
                            CatalogBulkImportEngine.normalizeArabicKey(it.name).contains(normSup)
                        }?.let { defaultSupplierId = it.id }
                    }
                    if (action.notes.isNotBlank()) notes = action.notes
                }
                showVoiceModal = false
            }
        )
    }
}

@Composable
fun BulkMultiAddDialog(
    categories: List<CategoryEntity>,
    latestRate: Double,
    onDismiss: () -> Unit,
    onSaveAll: (List<ProductEntity>) -> Unit
) {
    var rowsText by remember { mutableStateOf("") }
    val defaultCat = categories.firstOrNull()?.id ?: "cat_small_hardware"

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("إضافة أصناف متعددة بسرعة") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "أدخل كل صنف في سطر منفصل بالصيغة:\nالاسم , سعر الشراء$ , سعر المبيع$ , الكمية",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = rowsText,
                    onValueChange = { rowsText = it },
                    placeholder = { Text("مفك صليبي , 1.5 , 2.5 , 20\nمفتاح إنكليزي 10 , 4 , 6.5 , 10") },
                    minLines = 5,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val now = System.currentTimeMillis()
                    val parsed = rowsText.lines().mapNotNull { line ->
                        val parts = line.split(",", "،").map { it.trim() }
                        val itemName = parts.getOrNull(0).orEmpty()
                        if (itemName.isBlank()) return@mapNotNull null
                        val cost = parts.getOrNull(1)?.toDoubleOrNull() ?: 0.0
                        val price = parts.getOrNull(2)?.toDoubleOrNull() ?: cost
                        val qty = parts.getOrNull(3)?.toDoubleOrNull() ?: 0.0
                        ProductEntity(
                            id = UUID.randomUUID().toString(),
                            name = itemName,
                            categoryId = defaultCat,
                            purchasePrice = cost,
                            purchaseCurrency = "USD",
                            weightedAvgCostUsd = cost,
                            retailPrice = price,
                            wholesalePrice = price,
                            saleCurrency = "USD",
                            quantity = qty,
                            createdAt = now,
                            updatedAt = now
                        )
                    }
                    onSaveAll(parsed)
                },
                enabled = rowsText.isNotBlank()
            ) {
                Text("حفظ الجميع")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoryManagementDialog(
    state: StoreDataState,
    onDismiss: () -> Unit,
    onCreateCategory: (String) -> Unit,
    onRenameCategory: (String, String) -> Unit,
    onMoveProductToCategory: (String, String) -> Unit,
    onMoveAllCategoryProducts: (String, String) -> Unit
) {
    var newCategoryName by remember { mutableStateOf("") }
    var renameSourceId by remember { mutableStateOf(state.categories.firstOrNull()?.id.orEmpty()) }
    var renameNewName by remember { mutableStateOf("") }

    var moveFromCatId by remember { mutableStateOf(state.categories.firstOrNull()?.id.orEmpty()) }
    var moveToCatId by remember { mutableStateOf(state.categories.drop(1).firstOrNull()?.id ?: state.categories.firstOrNull()?.id.orEmpty()) }

    var singleProductId by remember { mutableStateOf(state.products.firstOrNull()?.id.orEmpty()) }
    var singleTargetCatId by remember { mutableStateOf(state.categories.firstOrNull()?.id.orEmpty()) }

    var showVoiceModal by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth().fillMaxHeight(0.88f)
        ) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "إدارة التصنيفات والأقسام",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    ContextualVoiceMicButton(
                        onClick = { showVoiceModal = true },
                        contentDescription = "إدارة التصنيفات بالصوت",
                        testTag = "category_manager_voice_mic_btn"
                    )
                }

                Column(
                    modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // 1. Create Category
                    ElevatedCard(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("إنشاء تصنيف جديد", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = newCategoryName,
                                    onValueChange = { newCategoryName = it },
                                    label = { Text("اسم التصنيف الجديد") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f).testTag("new_category_name_input")
                                )
                                Button(
                                    onClick = {
                                        onCreateCategory(newCategoryName.trim())
                                        newCategoryName = ""
                                    },
                                    enabled = newCategoryName.isNotBlank(),
                                    modifier = Modifier.height(48.dp)
                                ) {
                                    Text("إضافة")
                                }
                            }
                        }
                    }

                    // 2. Rename Category
                    if (state.categories.isNotEmpty()) {
                        ElevatedCard(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("تعديل اسم تصنيف", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                                CategoryPickerField(
                                    label = "التصنيف الحالي",
                                    categories = state.categories,
                                    selectedId = renameSourceId,
                                    onSelected = { renameSourceId = it }
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedTextField(
                                        value = renameNewName,
                                        onValueChange = { renameNewName = it },
                                        label = { Text("الاسم الجديد") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    FilledTonalButton(
                                        onClick = {
                                            onRenameCategory(renameSourceId, renameNewName.trim())
                                            renameNewName = ""
                                        },
                                        enabled = renameSourceId.isNotBlank() && renameNewName.isNotBlank(),
                                        modifier = Modifier.height(48.dp)
                                    ) { Text("حفظ") }
                                }
                            }
                        }
                    }

                    // 3. Move single item to another category
                    if (state.products.isNotEmpty() && state.categories.size >= 2) {
                        ElevatedCard(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("نقل صنف إلى تصنيف آخر", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                                var prodExp by remember { mutableStateOf(false) }
                                ExposedDropdownMenuBox(expanded = prodExp, onExpandedChange = { prodExp = !prodExp }) {
                                    OutlinedTextField(
                                        value = state.products.firstOrNull { it.id == singleProductId }?.name ?: "اختر الصنف",
                                        onValueChange = {},
                                        readOnly = true,
                                        label = { Text("الصنف") },
                                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = prodExp) },
                                        modifier = Modifier.menuAnchor().fillMaxWidth()
                                    )
                                    ExposedDropdownMenu(expanded = prodExp, onDismissRequest = { prodExp = false }) {
                                        state.products.take(60).forEach { p ->
                                            DropdownMenuItem(
                                                text = { Text(p.name) },
                                                onClick = { singleProductId = p.id; prodExp = false }
                                            )
                                        }
                                    }
                                }
                                CategoryPickerField(
                                    label = "إلى تصنيف",
                                    categories = state.categories,
                                    selectedId = singleTargetCatId,
                                    onSelected = { singleTargetCatId = it }
                                )
                                Button(
                                    onClick = { onMoveProductToCategory(singleProductId, singleTargetCatId) },
                                    enabled = singleProductId.isNotBlank() && singleTargetCatId.isNotBlank(),
                                    modifier = Modifier.fillMaxWidth().height(48.dp)
                                ) {
                                    Icon(Icons.Default.DriveFileMove, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("نقل الصنف")
                                }
                            }
                        }
                    }

                    // 4. Bulk Move All Products Between Categories
                    if (state.categories.size >= 2) {
                        ElevatedCard(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("نقل كافة أصناف تصنيف إلى آخر", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                                CategoryPickerField(
                                    label = "من التصنيف",
                                    categories = state.categories,
                                    selectedId = moveFromCatId,
                                    onSelected = { moveFromCatId = it }
                                )
                                CategoryPickerField(
                                    label = "إلى التصنيف",
                                    categories = state.categories,
                                    selectedId = moveToCatId,
                                    onSelected = { moveToCatId = it }
                                )
                                OutlinedButton(
                                    onClick = { onMoveAllCategoryProducts(moveFromCatId, moveToCatId) },
                                    enabled = moveFromCatId.isNotBlank() && moveToCatId.isNotBlank() && moveFromCatId != moveToCatId,
                                    modifier = Modifier.fillMaxWidth().height(48.dp)
                                ) {
                                    Text("نقل جميع الأصناف")
                                }
                            }
                        }
                    }
                }

                Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                    Text("إغلاق")
                }
            }
        }
    }

    if (showVoiceModal) {
        ContextualVoiceModal(
            voiceContext = VoiceScreenContext.CATEGORY_MANAGER,
            state = state,
            onDismiss = { showVoiceModal = false },
            onConfirmAction = { action ->
                if (action is VoiceParsedAction.CategoryAction) {
                    when (val cmd = action.command) {
                        is VoiceParsedAction.CategoryCommand.CreateCategory -> onCreateCategory(cmd.name)
                        is VoiceParsedAction.CategoryCommand.RenameCategory -> onRenameCategory(cmd.existing.id, cmd.newName)
                        is VoiceParsedAction.CategoryCommand.MoveProduct -> onMoveProductToCategory(cmd.product.id, cmd.targetCategory.id)
                        null -> Unit
                    }
                }
                showVoiceModal = false
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CategoryPickerField(
    label: String,
    categories: List<CategoryEntity>,
    selectedId: String,
    onSelected: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = !expanded }) {
        OutlinedTextField(
            value = categories.firstOrNull { it.id == selectedId }?.name ?: "اختر تصنيفاً",
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier.menuAnchor().fillMaxWidth()
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            categories.forEach { cat ->
                DropdownMenuItem(
                    text = { Text(cat.name) },
                    onClick = { onSelected(cat.id); expanded = false }
                )
            }
        }
    }
}

@Composable
fun AddCategoryDialog(onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("إضافة فئة جديدة") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("اسم الفئة") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(onClick = { onSave(name) }, enabled = name.isNotBlank()) { Text("إضافة") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BulkRepriceDialog(
    categories: List<CategoryEntity>,
    products: List<ProductEntity>,
    onDismiss: () -> Unit,
    onConfirm: (String?, Double) -> Unit
) {
    var selectedCatId by remember { mutableStateOf<String?>(null) }
    var pctText by remember { mutableStateOf("5") }
    var catExpanded by remember { mutableStateOf(false) }

    val affected = products.filter { selectedCatId == null || it.categoryId == selectedCatId }
    val pct = pctText.toDoubleOrNull() ?: 0.0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("إعادة تسعير المخزون جماعياً") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ExposedDropdownMenuBox(expanded = catExpanded, onExpandedChange = { catExpanded = !catExpanded }) {
                    OutlinedTextField(
                        value = categories.firstOrNull { it.id == selectedCatId }?.name ?: "كامل المخزون (${products.size} صنف)",
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("النطاق") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = catExpanded) },
                        modifier = Modifier.menuAnchor().fillMaxWidth()
                    )
                    ExposedDropdownMenu(expanded = catExpanded, onDismissRequest = { catExpanded = false }) {
                        DropdownMenuItem(text = { Text("كامل المخزون") }, onClick = { selectedCatId = null; catExpanded = false })
                        categories.forEach { cat ->
                            DropdownMenuItem(text = { Text(cat.name) }, onClick = { selectedCatId = cat.id; catExpanded = false })
                        }
                    }
                }
                OutlinedTextField(
                    value = pctText,
                    onValueChange = { pctText = it },
                    label = { Text("نسبة التعديل % (موجب للرفع، سالب للخفض)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    "معاينة: سيتم تعديل أسعار ${affected.size} صنف بنسبة $pct%.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(selectedCatId, pct) }, enabled = affected.isNotEmpty() && pct != 0.0) {
                Text("تأكيد التسعير")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

@Composable
fun StocktakeDialog(
    product: ProductEntity,
    numeralStyle: NumeralStyle,
    onDismiss: () -> Unit,
    onConfirm: (Double, String) -> Unit
) {
    var actualQtyText by remember { mutableStateOf(product.quantity.toString()) }
    var note by remember { mutableStateOf("") }
    val actual = actualQtyText.toDoubleOrNull() ?: product.quantity
    val diff = actual - product.quantity

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("جرد: ${product.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("الكمية الدفترية الحالية: ${CurrencyUtils.formatQuantity(product.quantity, numeralStyle)} ${product.unit}")
                OutlinedTextField(
                    value = actualQtyText,
                    onValueChange = { actualQtyText = it },
                    label = { Text("الكمية الفعلية المعدودة") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = if (diff < 0) "الفرق: نقص ${CurrencyUtils.formatQuantity(-diff, numeralStyle)} (سيُسجّل كخسارة جرد)"
                    else if (diff > 0) "الفرق: زيادة +${CurrencyUtils.formatQuantity(diff, numeralStyle)}"
                    else "الرصيد مطابق",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (diff < 0) LossCrimson else ProfitEmerald
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("سبب الفرق / ملاحظة") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(actual, note) }) { Text("اعتماد الجرد") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

@Composable
fun ProductMovementsDialog(
    product: ProductEntity,
    movements: List<StockMovementEntity>,
    numeralStyle: NumeralStyle,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("حركات: ${product.name}") },
        text = {
            if (movements.isEmpty()) {
                Text("لا توجد حركات مسجلة لهذا الصنف بعد.")
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(movements, key = { it.id }) { m ->
                        val type = MovementType.fromString(m.movementType)
                        Column {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(type.labelAr, fontWeight = FontWeight.Bold)
                                Text(
                                    text = (if (m.quantityDelta > 0) "+" else "") + CurrencyUtils.formatQuantity(m.quantityDelta, numeralStyle),
                                    color = if (m.quantityDelta >= 0) ProfitEmerald else LossCrimson,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Text(
                                "${CurrencyUtils.formatDateTime(m.createdAt, numeralStyle)} • ${m.createdByName}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (m.note.isNotBlank()) {
                                Text(m.note, style = MaterialTheme.typography.bodySmall)
                            }
                            HorizontalDivider(Modifier.padding(top = 6.dp))
                        }
                    }
                }
            }
        },
        confirmButton = { Button(onClick = onDismiss) { Text("إغلاق") } }
    )
}
