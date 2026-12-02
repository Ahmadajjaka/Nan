package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.local.InvoiceEntity
import com.example.data.local.ProductEntity
import com.example.data.repository.CartLineDraft
import com.example.domain.model.*
import com.example.ui.theme.*
import com.example.ui.viewmodel.StoreDataState
import com.example.voice.VoiceMatchedOrderLine
import com.example.voice.VoiceParsedAction
import com.example.voice.VoiceScreenContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickSaleDialog(
    state: StoreDataState,
    cartLines: List<CartLineDraft>,
    latestRate: Double,
    onAddToCart: (ProductEntity, Boolean) -> Unit,
    onBarcodeScanned: (String) -> Boolean,
    onUpdateCartLine: (String, Boolean, Double, Double?, Double) -> Unit,
    onClearCart: () -> Unit,
    onDismiss: () -> Unit,
    onCheckout: (
        invoiceType: InvoiceType,
        lines: List<CartLineDraft>,
        partyId: String?,
        partyName: String,
        paymentMethod: PaymentMethod,
        invoiceCurrency: CurrencyCode,
        discountInCurrency: Double,
        paidInCurrency: Double,
        dueDate: String,
        notes: String,
        shouldPrintAfter: Boolean,
        onCreated: (InvoiceEntity) -> Unit
    ) -> Unit,
    onSharePdf: (InvoiceEntity, com.example.utils.InvoiceManualPrintOptions) -> Unit,
    onCompletedShowInvoice: (InvoiceEntity) -> Unit = {},
    onAddVoiceCartLines: (List<VoiceMatchedOrderLine>) -> Unit = {}
) {
    val ext = AlMamoColors.current
    val numeralStyle = NumeralStyle.fromString(state.settings.numeralStyle)
    val defaultCurrency = CurrencyCode.fromString(state.settings.primaryCurrency)

    var searchQuery by remember { mutableStateOf("") }
    var selectedCategoryId by remember { mutableStateOf<String?>(null) }
    var showScanner by remember { mutableStateOf(false) }
    var showVoiceModal by remember { mutableStateOf(false) }

    // Customer (optional) & payment details
    var selectedCustomerId by remember { mutableStateOf<String?>(null) }
    var customerNameText by remember { mutableStateOf("") }
    var customerMenuExpanded by remember { mutableStateOf(false) }

    var paymentMethod by remember { mutableStateOf(PaymentMethod.CASH) }
    var invoiceCurrency by remember { mutableStateOf(defaultCurrency) }
    var discountText by remember { mutableStateOf("0") }
    var paidText by remember { mutableStateOf("") }
    var dueDate by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var showPaymentExtras by remember { mutableStateOf(false) }

    val categoryMap = remember(state.categories) { state.categories.associateBy { it.id } }

    val filteredProducts = remember(state.products, searchQuery, selectedCategoryId) {
        val q = searchQuery.trim().lowercase()
        state.products.filter { p ->
            (selectedCategoryId == null || p.categoryId == selectedCategoryId) &&
                (q.isEmpty() ||
                    p.name.lowercase().contains(q) ||
                    p.barcode.lowercase().contains(q) ||
                    p.sku.lowercase().contains(q))
        }
    }

    val cartTotalUsd = remember(cartLines, latestRate) {
        cartLines.sumOf { line ->
            val saleCurr = CurrencyCode.fromString(line.product.saleCurrency)
            val basePrice = if (line.useWholesaleUnit && line.product.wholesalePrice > 0) {
                line.product.wholesalePrice
            } else {
                line.product.retailPrice
            }
            val unitPriceUsd = line.customUnitPriceUsd ?: CurrencyUtils.toUsd(basePrice, saleCurr, latestRate)
            (unitPriceUsd * line.quantity - line.discountUsd).coerceAtLeast(0.0)
        }
    }

    val totalInCurrency = CurrencyUtils.fromUsd(cartTotalUsd, invoiceCurrency, latestRate)
    val discountVal = discountText.toDoubleOrNull() ?: 0.0
    val netTotalInCurrency = (totalInCurrency - discountVal).coerceAtLeast(0.0)

    fun submitSale(printAfter: Boolean, sharePdfAfter: Boolean) {
        if (cartLines.isEmpty()) return
        val matchedCustomer = state.customers.firstOrNull { it.id == selectedCustomerId }
        val resolvedPartyName = customerNameText.trim().ifBlank {
            matchedCustomer?.name ?: "زبون نقدي"
        }
        val resolvedPartyId = if (matchedCustomer != null && resolvedPartyName == matchedCustomer.name) {
            matchedCustomer.id
        } else {
            null
        }
        val paidVal = if (paymentMethod == PaymentMethod.PARTIAL) {
            paidText.toDoubleOrNull() ?: 0.0
        } else {
            netTotalInCurrency
        }
        onCheckout(
            InvoiceType.SALE,
            cartLines,
            resolvedPartyId,
            resolvedPartyName,
            paymentMethod,
            invoiceCurrency,
            discountVal,
            paidVal,
            dueDate.trim(),
            notes.trim(),
            printAfter
        ) { inv ->
            if (sharePdfAfter) {
                onSharePdf(inv, com.example.utils.InvoiceManualPrintOptions())
            } else if (!printAfter) {
                onCompletedShowInvoice(inv)
            }
        }
        onDismiss()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            border = BorderStroke(1.dp, ext.cardBorder),
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .widthIn(max = 580.dp)
                .heightIn(max = 780.dp)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(ext.headerContainer)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Default.AddShoppingCart,
                            contentDescription = null,
                            tint = ext.headerAccent
                        )
                        Column {
                            Text(
                                text = "بيع جديد • اختيار البضاعة",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = ext.onHeaderContainer
                            )
                            Text(
                                text = "اختر بضائع من أي تصنيف ثم أدرج للفاتورة",
                                style = MaterialTheme.typography.labelSmall,
                                color = ext.onHeaderContainer.copy(alpha = 0.78f)
                            )
                        }
                    }
                    if (cartLines.isNotEmpty()) {
                        Surface(
                            color = ext.heroAccent.copy(alpha = 0.22f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(
                                text = "${cartLines.size} صنف",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = ext.heroAccent,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "إغلاق", tint = ext.onHeaderContainer)
                    }
                }

                // Scrollable Body
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // 1. Search + Barcode
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("ابحث عن البضاعة أو الباركود...") },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f).testTag("quick_sale_search_input")
                        )
                        ContextualVoiceMicButton(
                            onClick = { showVoiceModal = true },
                            contentDescription = "إدراج أصناف بالصوت",
                            testTag = "quick_sale_voice_mic_button"
                        )
                        FilledTonalIconButton(
                            onClick = { showScanner = true },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Default.QrCodeScanner, contentDescription = "مسح باركود")
                        }
                    }

                    // 2. Multi-category Filter Chips
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            FilterChip(
                                selected = selectedCategoryId == null,
                                onClick = { selectedCategoryId = null },
                                label = { Text("كل التصنيفات") }
                            )
                        }
                        items(state.categories, key = { it.id }) { cat ->
                            FilterChip(
                                selected = selectedCategoryId == cat.id,
                                onClick = {
                                    selectedCategoryId = if (selectedCategoryId == cat.id) null else cat.id
                                },
                                label = { Text(cat.name) }
                            )
                        }
                    }

                    // 3. Products List from selected category (multi-category picking keeps cart!)
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                        border = BorderStroke(1.dp, ext.cardBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 120.dp, max = 230.dp)
                    ) {
                        if (filteredProducts.isEmpty()) {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(20.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "لا توجد بضاعة مطابقة في هذا التصنيف",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else {
                            LazyColumn(
                                contentPadding = PaddingValues(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                items(filteredProducts, key = { it.id }) { prod ->
                                    val inCart = cartLines.firstOrNull { it.product.id == prod.id && !it.useWholesaleUnit }
                                    val saleCurr = CurrencyCode.fromString(prod.saleCurrency)
                                    val catName = categoryMap[prod.categoryId]?.name ?: "عام"
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = if (inCart != null) {
                                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                        } else {
                                            MaterialTheme.colorScheme.surface
                                        },
                                        border = BorderStroke(
                                            1.dp,
                                            if (inCart != null) MaterialTheme.colorScheme.primary else ext.cardBorder
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onAddToCart(prod, false) }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = prod.name,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "$catName • المتوفر: ${CurrencyUtils.formatQuantity(prod.quantity, numeralStyle)} ${prod.unit}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (prod.quantity <= 0) LossCrimson else MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    text = CurrencyUtils.formatAmount(prod.retailPrice, saleCurr, numeralStyle),
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                                if (inCart == null) {
                                                    FilledTonalIconButton(
                                                        onClick = { onAddToCart(prod, false) },
                                                        modifier = Modifier.size(36.dp)
                                                    ) {
                                                        Icon(Icons.Default.Add, contentDescription = "إضافة ${prod.name}", modifier = Modifier.size(18.dp))
                                                    }
                                                } else {
                                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                                        IconButton(
                                                            onClick = {
                                                                onUpdateCartLine(prod.id, false, inCart.quantity - 1.0, inCart.customUnitPriceUsd, inCart.discountUsd)
                                                            },
                                                            modifier = Modifier.size(32.dp)
                                                        ) {
                                                            Icon(Icons.Default.RemoveCircleOutline, contentDescription = "إنقاص", modifier = Modifier.size(18.dp))
                                                        }
                                                        Text(
                                                            text = CurrencyUtils.formatQuantity(inCart.quantity, numeralStyle),
                                                            fontWeight = FontWeight.Bold,
                                                            style = MaterialTheme.typography.labelLarge
                                                        )
                                                        IconButton(
                                                            onClick = {
                                                                onUpdateCartLine(prod.id, false, inCart.quantity + 1.0, inCart.customUnitPriceUsd, inCart.discountUsd)
                                                            },
                                                            modifier = Modifier.size(32.dp)
                                                        ) {
                                                            Icon(Icons.Default.AddCircleOutline, contentDescription = "زيادة", modifier = Modifier.size(18.dp))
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

                    // 4. Selected Cart Summary (items picked across categories)
                    if (cartLines.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "البضاعات المختارة للفاتورة (${cartLines.size})",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    TextButton(
                                        onClick = onClearCart,
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                    ) {
                                        Text("مسح الكل", color = LossCrimson, style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                                cartLines.forEach { line ->
                                    val saleCurr = CurrencyCode.fromString(line.product.saleCurrency)
                                    val basePrice = if (line.useWholesaleUnit && line.product.wholesalePrice > 0) line.product.wholesalePrice else line.product.retailPrice
                                    val unitPriceUsd = line.customUnitPriceUsd ?: CurrencyUtils.toUsd(basePrice, saleCurr, latestRate)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${line.product.name} × ${CurrencyUtils.formatQuantity(line.quantity, numeralStyle)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.weight(1f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = CurrencyUtils.formatDualFromUsd(unitPriceUsd * line.quantity, defaultCurrency, latestRate, numeralStyle),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        IconButton(
                                            onClick = { onUpdateCartLine(line.product.id, line.useWholesaleUnit, 0.0, null, 0.0) },
                                            modifier = Modifier.size(26.dp)
                                        ) {
                                            Icon(Icons.Default.DeleteOutline, contentDescription = "حذف", tint = LossCrimson, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 5. Optional Customer Name (Type custom name OR pick from list OR leave empty)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = customerNameText,
                            onValueChange = {
                                customerNameText = it
                                if (selectedCustomerId != null) {
                                    val match = state.customers.firstOrNull { c -> c.id == selectedCustomerId }
                                    if (match?.name != it) selectedCustomerId = null
                                }
                            },
                            label = { Text("اسم الزبون (اختياري)") },
                            placeholder = { Text("اتركه فارغاً لزبون نقدي") },
                            leadingIcon = { Icon(Icons.Default.PersonOutline, contentDescription = null) },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f).testTag("quick_sale_customer_input")
                        )

                        if (state.customers.isNotEmpty()) {
                            Box {
                                FilledTonalIconButton(
                                    onClick = { customerMenuExpanded = true },
                                    modifier = Modifier.size(50.dp)
                                ) {
                                    Icon(Icons.Default.Group, contentDescription = "اختيار زبون مسجّل")
                                }
                                DropdownMenu(
                                    expanded = customerMenuExpanded,
                                    onDismissRequest = { customerMenuExpanded = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("زبون نقدي (بدون اسم)") },
                                        onClick = {
                                            selectedCustomerId = null
                                            customerNameText = ""
                                            customerMenuExpanded = false
                                        }
                                    )
                                    state.customers.forEach { c ->
                                        DropdownMenuItem(
                                            text = { Text(c.name) },
                                            onClick = {
                                                selectedCustomerId = c.id
                                                customerNameText = c.name
                                                customerMenuExpanded = false
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 6. Currency + Payment Method + Optional Extras toggle
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            CurrencyCode.entries.forEach { c ->
                                FilterChip(
                                    selected = invoiceCurrency == c,
                                    onClick = { invoiceCurrency = c },
                                    label = { Text(c.code) }
                                )
                            }
                        }
                        TextButton(onClick = { showPaymentExtras = !showPaymentExtras }) {
                            Text(if (showPaymentExtras) "إخفاء الخصم والملاحظات" else "خصم / دين / ملاحظات")
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PaymentMethod.entries.forEach { pm ->
                            FilterChip(
                                selected = paymentMethod == pm,
                                onClick = { paymentMethod = pm },
                                label = { Text(pm.labelAr) }
                            )
                        }
                    }

                    if (showPaymentExtras || paymentMethod != PaymentMethod.CASH) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = discountText,
                                onValueChange = { discountText = it },
                                label = { Text("الخصم (${invoiceCurrency.symbolAr})") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            if (paymentMethod == PaymentMethod.PARTIAL) {
                                OutlinedTextField(
                                    value = paidText,
                                    onValueChange = { paidText = it },
                                    label = { Text("المدفوع (${invoiceCurrency.symbolAr})") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        if (paymentMethod != PaymentMethod.CASH) {
                            OutlinedTextField(
                                value = dueDate,
                                onValueChange = { dueDate = it },
                                label = { Text("تاريخ الاستحقاق (مثال: 2026-12-15)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        OutlinedTextField(
                            value = notes,
                            onValueChange = { notes = it },
                            label = { Text("ملاحظات الفاتورة") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // Bottom Summary & Action Buttons
                HorizontalDivider(color = ext.cardBorder)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("إجمالي الفاتورة:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = CurrencyUtils.formatAmount(netTotalInCurrency, invoiceCurrency, numeralStyle),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { submitSale(printAfter = false, sharePdfAfter = false) },
                            enabled = cartLines.isNotEmpty(),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("quick_sale_submit_button")
                        ) {
                            Icon(Icons.Default.ReceiptLong, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("إدراج للفاتورة", fontWeight = FontWeight.Bold)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = { submitSale(printAfter = false, sharePdfAfter = true) },
                            enabled = cartLines.isNotEmpty(),
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .testTag("quick_sale_pdf_button")
                        ) {
                            Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("إدراج و PDF")
                        }
                        OutlinedButton(
                            onClick = { submitSale(printAfter = true, sharePdfAfter = false) },
                            enabled = cartLines.isNotEmpty(),
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .testTag("quick_sale_print_button")
                        ) {
                            Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("إدراج وطباعة")
                        }
                    }
                }
            }
        }
    }

    if (showScanner) {
        BarcodeScannerDialog(
            onDismiss = { showScanner = false },
            onBarcodeScanned = { code -> onBarcodeScanned(code) }
        )
    }

    if (showVoiceModal) {
        ContextualVoiceModal(
            voiceContext = VoiceScreenContext.POS,
            state = state,
            onDismiss = { showVoiceModal = false },
            onConfirmAction = { action ->
                if (action is VoiceParsedAction.PosOrderAction) {
                    if (action.lines.isNotEmpty()) {
                        onAddVoiceCartLines(action.lines)
                    } else if (action.searchFallbackQuery.isNotBlank()) {
                        searchQuery = action.searchFallbackQuery
                    }
                    if (action.customer != null) {
                        selectedCustomerId = action.customer.id
                        customerNameText = action.customer.name
                    } else if (action.spokenCustomerName.isNotBlank()) {
                        selectedCustomerId = null
                        customerNameText = action.spokenCustomerName
                    }
                    paymentMethod = action.paymentMethod
                    invoiceCurrency = action.currency
                }
                showVoiceModal = false
            }
        )
    }
}
