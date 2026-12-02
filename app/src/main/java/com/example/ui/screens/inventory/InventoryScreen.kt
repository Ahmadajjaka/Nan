package com.example.ui.screens.inventory

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.local.*
import com.example.domain.model.*
import com.example.imports.*
import com.example.ui.components.*
import com.example.ui.viewmodel.StoreDataState
import com.example.voice.VoiceParsedAction
import com.example.voice.VoiceScreenContext

@Composable
fun InventoryScreen(
    state: StoreDataState,
    member: StoreMemberEntity,
    latestRate: Double,
    onSaveProduct: (ProductEntity, Boolean) -> Unit,
    onSaveCategory: (String, String) -> Unit,
    onRenameCategory: (String, String) -> Unit = { _, _ -> },
    onMoveProductToCategory: (String, String) -> Unit = { _, _ -> },
    onMoveAllCategoryProducts: (String, String) -> Unit = { _, _ -> },
    onBulkReprice: (String?, Double) -> Unit,
    onStocktake: (String, Double, String) -> Unit,
    onImportCsv: (Uri) -> Unit = {},
    onDeleteProduct: (String) -> Unit = {},
    isBulkImportBusy: Boolean = false,
    bulkParsedSpreadsheet: ParsedSpreadsheet? = null,
    bulkImportPreview: CatalogImportPreview? = null,
    bulkImportReport: CatalogImportReport? = null,
    onDownloadCatalogTemplate: (SpreadsheetFormat) -> Unit = {},
    onParseCatalogImportUri: (Uri) -> Unit = onImportCsv,
    onRebuildCatalogImportPreview: (Map<CatalogImportField, Int?>, BulkImportMode) -> Unit = { _, _ -> },
    onExecuteBulkCatalogImport: (BulkImportMode, DuplicateHandlingPolicy, Boolean) -> Unit = { _, _, _ -> },
    onExportCatalogImportErrors: (List<CatalogImportRowPreview>, SpreadsheetFormat) -> Unit = { _, _ -> },
    onResetBulkImportState: () -> Unit = {},
    initialOpenAddProduct: Boolean = false,
    onConsumeQuickTrigger: () -> Unit = {}
) {
    val ext = com.example.ui.theme.AlMamoColors.current
    val isAdmin = member.role == "admin"
    val canViewCost = isAdmin || member.canViewCostPrice
    val canEditPrices = isAdmin || member.canEditPrices
    val numeralStyle = NumeralStyle.fromString(state.settings.numeralStyle)
    val profitMode = ProfitPercentMode.fromString(state.settings.profitPercentMode)

    var searchQuery by remember { mutableStateOf("") }
    var selectedCategoryId by remember { mutableStateOf<String?>(null) }
    var showScanner by remember { mutableStateOf(false) }
    var showVoiceModal by remember { mutableStateOf(false) }
    var editingProduct by remember { mutableStateOf<ProductEntity?>(null) }
    var isCreatingNewProduct by remember { mutableStateOf(false) }
    var showBulkAdd by remember { mutableStateOf(false) }
    var showCategoryDialog by remember { mutableStateOf(false) }
    var showBulkRepriceDialog by remember { mutableStateOf(false) }
    var showBulkImportDialog by remember { mutableStateOf(false) }
    var stocktakeProduct by remember { mutableStateOf<ProductEntity?>(null) }
    var movementsProduct by remember { mutableStateOf<ProductEntity?>(null) }
    var deleteProductTarget by remember { mutableStateOf<ProductEntity?>(null) }

    LaunchedEffect(initialOpenAddProduct) {
        if (initialOpenAddProduct && (isAdmin || canEditPrices)) {
            editingProduct = null
            isCreatingNewProduct = true
            onConsumeQuickTrigger()
        }
    }

    val filteredProducts = remember(state.products, searchQuery, selectedCategoryId) {
        val qNorm = CatalogBulkImportEngine.normalizeArabicKey(searchQuery)
        val qRaw = searchQuery.trim().lowercase()
        state.products.filter { p ->
            val matchCat = selectedCategoryId == null || p.categoryId == selectedCategoryId
            val matchQuery = qRaw.isEmpty() ||
                p.name.lowercase().contains(qRaw) ||
                CatalogBulkImportEngine.normalizeArabicKey(p.name).contains(qNorm) ||
                p.barcode.lowercase().contains(qRaw) ||
                p.sku.lowercase().contains(qRaw)
            matchCat && matchQuery
        }
    }

    val categoryMap = remember(state.categories) { state.categories.associateBy { it.id } }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        floatingActionButton = {
            if (isAdmin || canEditPrices) {
                FloatingActionButton(
                    onClick = {
                        editingProduct = null
                        isCreatingNewProduct = true
                    },
                    containerColor = MaterialTheme.colorScheme.secondary,
                    contentColor = MaterialTheme.colorScheme.onSecondary,
                    modifier = Modifier.testTag("add_product_fab")
                ) {
                    Icon(Icons.Default.Add, contentDescription = "إضافة صنف")
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(MaterialTheme.colorScheme.background)
        ) {
            // Search, Barcode Scanner & Contextual Offline Voice Dictation Header
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("بحث بالاسم أو الباركود أو SKU...") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(Icons.Default.Clear, contentDescription = "مسح")
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f).testTag("inventory_search_input")
                    )
                    ContextualVoiceMicButton(
                        onClick = { showVoiceModal = true },
                        contentDescription = "البحث أو تعديل المخزون بالصوت",
                        testTag = "inventory_voice_mic_button"
                    )
                    FilledTonalIconButton(
                        onClick = { showScanner = true },
                        modifier = Modifier.size(48.dp).testTag("inventory_scan_button")
                    ) {
                        Icon(Icons.Default.QrCodeScanner, contentDescription = "مسح باركود")
                    }
                }

                // Category chips
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = selectedCategoryId == null,
                            onClick = { selectedCategoryId = null },
                            label = { Text("الكل (${state.products.size})") }
                        )
                    }
                    items(state.categories, key = { it.id }) { cat ->
                        FilterChip(
                            selected = selectedCategoryId == cat.id,
                            onClick = { selectedCategoryId = if (selectedCategoryId == cat.id) null else cat.id },
                            label = { Text(cat.name) }
                        )
                    }
                }

                // Admin Tools Row (Enterprise Bulk Import + Template Downloads + Category Manager)
                if (isAdmin) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            AssistChip(
                                onClick = {
                                    onResetBulkImportState()
                                    showBulkImportDialog = true
                                },
                                label = { Text("استيراد Excel / CSV") },
                                leadingIcon = { Icon(Icons.Default.TableView, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                modifier = Modifier.testTag("open_bulk_import_chip")
                            )
                        }
                        item {
                            AssistChip(
                                onClick = { onDownloadCatalogTemplate(SpreadsheetFormat.XLSX) },
                                label = { Text("قالب Excel") },
                                leadingIcon = { Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                modifier = Modifier.testTag("download_xlsx_template_chip")
                            )
                        }
                        item {
                            AssistChip(
                                onClick = { onDownloadCatalogTemplate(SpreadsheetFormat.CSV) },
                                label = { Text("قالب CSV") },
                                leadingIcon = { Icon(Icons.Default.Description, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                modifier = Modifier.testTag("download_csv_template_chip")
                            )
                        }
                        item {
                            AssistChip(
                                onClick = { showCategoryDialog = true },
                                label = { Text("إدارة التصنيفات") },
                                leadingIcon = { Icon(Icons.Default.Category, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                modifier = Modifier.testTag("manage_categories_chip")
                            )
                        }
                        item {
                            AssistChip(
                                onClick = { showBulkAdd = true },
                                label = { Text("إضافة سريعة متعددة") },
                                leadingIcon = { Icon(Icons.Default.PlaylistAdd, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            )
                        }
                        item {
                            AssistChip(
                                onClick = { showBulkRepriceDialog = true },
                                label = { Text("إعادة تسعير جماعية") },
                                leadingIcon = { Icon(Icons.Default.PriceChange, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            )
                        }
                    }
                }
            }

            if (filteredProducts.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                    EmptyStateCard(
                        icon = Icons.Default.Inventory2,
                        title = "لا توجد أصناف مطابقة",
                        subtitle = "ابدأ بإضافة أصناف المتجر يدوياً أو استيراد آلاف الأصناف من ملف Excel / CSV.",
                        actionLabel = if (isAdmin) "إضافة أول صنف" else null,
                        onAction = if (isAdmin) {
                            { editingProduct = null; isCreatingNewProduct = true }
                        } else null
                    )
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 88.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(filteredProducts, key = { it.id }) { product ->
                        val catName = categoryMap[product.categoryId]?.name ?: "خردوات"
                        val saleCurr = CurrencyCode.fromString(product.saleCurrency)
                        val otherCurr = if (saleCurr == CurrencyCode.USD) CurrencyCode.SYP else CurrencyCode.USD
                        val retailOther = CurrencyUtils.convert(product.retailPrice, saleCurr, otherCurr, latestRate)

                        ElevatedCard(
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (isAdmin || canEditPrices) {
                                        editingProduct = product
                                        isCreatingNewProduct = false
                                    }
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (product.imageUri.isNotBlank()) {
                                    AsyncImage(
                                        model = product.imageUri,
                                        contentDescription = product.name,
                                        modifier = Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)),
                                        contentScale = ContentScale.Crop
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(52.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(MaterialTheme.colorScheme.primaryContainer),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Icons.Default.Build,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }

                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            product.name,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.weight(1f)
                                        )
                                        StockStatusBadge(product.quantity, product.minStockAlert)
                                    }
                                    Text(
                                        "$catName • الكمية: ${CurrencyUtils.formatQuantity(product.quantity, numeralStyle)} ${product.unit}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            "مفرق: ${CurrencyUtils.formatAmount(product.retailPrice, saleCurr, numeralStyle)} (${CurrencyUtils.formatAmount(retailOther, otherCurr, numeralStyle)})",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    val canViewProfit = isAdmin || member.canViewProfit
                                    if (canViewCost || canViewProfit) {
                                        val retailUsd = CurrencyUtils.toUsd(product.retailPrice, saleCurr, latestRate)
                                        val unitProfit = CurrencyUtils.calculateUnitProfitUsd(retailUsd, product.weightedAvgCostUsd)
                                        val pct = CurrencyUtils.calculateProfitPercent(unitProfit, product.weightedAvgCostUsd, retailUsd, profitMode)
                                        val sign = if (unitProfit >= 0) "+" else ""
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            if (canViewCost) {
                                                Text(
                                                    "التكلفة: ${CurrencyUtils.formatAmount(product.weightedAvgCostUsd, CurrencyCode.USD, numeralStyle)}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            if (canViewProfit) {
                                                Surface(
                                                    shape = RoundedCornerShape(6.dp),
                                                    color = if (unitProfit >= 0) ext.profitContainer else ext.lossContainer
                                                ) {
                                                    Text(
                                                        "ربح الوحدة: $sign${CurrencyUtils.formatAmount(unitProfit, CurrencyCode.USD, numeralStyle)} • ${CurrencyUtils.formatPercent(pct, numeralStyle)}",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = FontWeight.Bold,
                                                        color = if (unitProfit >= 0) ext.onProfitContainer else ext.onLossContainer,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    IconButton(onClick = { movementsProduct = product }) {
                                        Icon(Icons.Default.History, contentDescription = "سجل الحركة")
                                    }
                                    if (isAdmin) {
                                        IconButton(onClick = { stocktakeProduct = product }) {
                                            Icon(Icons.Default.FactCheck, contentDescription = "جرد المخزون")
                                        }
                                        IconButton(onClick = { deleteProductTarget = product }) {
                                            Icon(Icons.Default.DeleteOutline, contentDescription = "حذف الصنف", tint = ext.loss)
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

    if (showScanner) {
        BarcodeScannerDialog(
            onDismiss = { showScanner = false },
            onBarcodeScanned = { code -> searchQuery = code }
        )
    }

    if (showVoiceModal) {
        ContextualVoiceModal(
            voiceContext = VoiceScreenContext.INVENTORY,
            state = state,
            onDismiss = { showVoiceModal = false },
            onConfirmAction = { action ->
                if (action is VoiceParsedAction.InventoryAction) {
                    val target = action.product
                    val hasMutation = target != null && (
                        (isAdmin && action.newQuantity != null) ||
                            ((isAdmin || canEditPrices) && action.newRetailPrice != null) ||
                            (isAdmin && action.newPurchasePrice != null)
                        )
                    if (hasMutation && target != null) {
                        val updatedPurchase = if (isAdmin) (action.newPurchasePrice ?: target.purchasePrice) else target.purchasePrice
                        val updatedCostUsd = if (isAdmin && action.newPurchasePrice != null) {
                            CurrencyUtils.toUsd(
                                action.newPurchasePrice,
                                CurrencyCode.fromString(target.purchaseCurrency),
                                latestRate
                            )
                        } else {
                            target.weightedAvgCostUsd
                        }
                        val updated = target.copy(
                            quantity = if (isAdmin) (action.newQuantity ?: target.quantity) else target.quantity,
                            retailPrice = if (isAdmin || canEditPrices) (action.newRetailPrice ?: target.retailPrice) else target.retailPrice,
                            purchasePrice = updatedPurchase,
                            weightedAvgCostUsd = updatedCostUsd,
                            updatedAt = System.currentTimeMillis()
                        )
                        onSaveProduct(updated, false)
                    } else if (action.searchQuery.isNotBlank()) {
                        searchQuery = action.searchQuery
                    } else if (target != null) {
                        searchQuery = target.name
                    }
                }
                showVoiceModal = false
            }
        )
    }

    if (isCreatingNewProduct || editingProduct != null) {
        ProductEditorDialog(
            state = state,
            existing = editingProduct,
            categories = state.categories,
            suppliers = state.suppliers,
            latestRate = latestRate,
            profitMode = profitMode,
            canViewCost = canViewCost,
            isAdmin = isAdmin,
            onDismiss = {
                isCreatingNewProduct = false
                editingProduct = null
            },
            onSave = { prod, isNew ->
                onSaveProduct(prod, isNew)
                isCreatingNewProduct = false
                editingProduct = null
            }
        )
    }

    if (showBulkImportDialog) {
        BulkCatalogImportDialog(
            state = state,
            isBusy = isBulkImportBusy,
            parsedSpreadsheet = bulkParsedSpreadsheet,
            preview = bulkImportPreview,
            report = bulkImportReport,
            onDownloadTemplate = onDownloadCatalogTemplate,
            onParseSpreadsheetUri = onParseCatalogImportUri,
            onRebuildPreview = onRebuildCatalogImportPreview,
            onExecuteCommit = onExecuteBulkCatalogImport,
            onExportErrorWorkbook = onExportCatalogImportErrors,
            onResetAndClose = {
                onResetBulkImportState()
                showBulkImportDialog = false
            }
        )
    }

    if (showBulkAdd) {
        BulkMultiAddDialog(
            categories = state.categories,
            latestRate = latestRate,
            onDismiss = { showBulkAdd = false },
            onSaveAll = { list ->
                list.forEach { onSaveProduct(it, true) }
                showBulkAdd = false
            }
        )
    }

    if (showCategoryDialog) {
        CategoryManagementDialog(
            state = state,
            onDismiss = { showCategoryDialog = false },
            onCreateCategory = { name -> onSaveCategory(name, "hardware") },
            onRenameCategory = onRenameCategory,
            onMoveProductToCategory = onMoveProductToCategory,
            onMoveAllCategoryProducts = onMoveAllCategoryProducts
        )
    }

    if (showBulkRepriceDialog) {
        BulkRepriceDialog(
            categories = state.categories,
            products = state.products,
            onDismiss = { showBulkRepriceDialog = false },
            onConfirm = { catId, pct ->
                onBulkReprice(catId, pct)
                showBulkRepriceDialog = false
            }
        )
    }

    stocktakeProduct?.let { prod ->
        StocktakeDialog(
            product = prod,
            numeralStyle = numeralStyle,
            onDismiss = { stocktakeProduct = null },
            onConfirm = { actualQty, note ->
                onStocktake(prod.id, actualQty, note)
                stocktakeProduct = null
            }
        )
    }

    movementsProduct?.let { prod ->
        val prodMovements = remember(state.movements, prod.id) {
            state.movements.filter { it.productId == prod.id }
        }
        ProductMovementsDialog(
            product = prod,
            movements = prodMovements,
            numeralStyle = numeralStyle,
            onDismiss = { movementsProduct = null }
        )
    }

    deleteProductTarget?.let { prod ->
        AlertDialog(
            onDismissRequest = { deleteProductTarget = null },
            title = { Text("تأكيد حذف الصنف") },
            text = { Text("هل تريد حذف الصنف (${prod.name}) من قاعدة البيانات المحلية SQLite؟") },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteProduct(prod.id)
                        deleteProductTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ext.loss)
                ) { Text("حذف") }
            },
            dismissButton = {
                TextButton(onClick = { deleteProductTarget = null }) { Text("إلغاء") }
            }
        )
    }
}
