package com.example.ui.screens.pos

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.local.InvoiceEntity
import com.example.data.local.ProductEntity
import com.example.data.local.StoreMemberEntity
import com.example.data.repository.CartLineDraft
import com.example.domain.model.*
import com.example.ui.components.BarcodeScannerDialog
import com.example.ui.components.ContextualVoiceMicButton
import com.example.ui.components.ContextualVoiceModal
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.OfficialInvoicePreviewDialog
import com.example.ui.components.QuickSaleDialog
import com.example.ui.theme.*
import com.example.ui.viewmodel.StoreDataState
import com.example.voice.VoiceMatchedOrderLine
import com.example.voice.VoiceParsedAction
import com.example.voice.VoiceScreenContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PosScreen(
    state: StoreDataState,
    member: StoreMemberEntity,
    cartLines: List<CartLineDraft>,
    latestRate: Double,
    onAddToCart: (ProductEntity, Boolean) -> Unit,
    onBarcodeScanned: (String) -> Boolean,
    onUpdateCartLine: (String, Boolean, Double, Double?, Double) -> Unit,
    onClearCart: () -> Unit,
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
    onPrintInvoice: (InvoiceEntity, com.example.utils.InvoiceManualPrintOptions) -> Unit = { _, _ -> },
    onAddVoiceCartLines: (List<VoiceMatchedOrderLine>) -> Unit = {}
) {
    val numeralStyle = NumeralStyle.fromString(state.settings.numeralStyle)
    val defaultCurr = CurrencyCode.fromString(state.settings.primaryCurrency)
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategoryId by remember { mutableStateOf<String?>(null) }
    var showScanner by remember { mutableStateOf(false) }
    var showVoiceModal by remember { mutableStateOf(false) }
    var showCheckoutSheet by remember { mutableStateOf(false) }
    var showQuickSaleModal by remember { mutableStateOf(false) }
    var lastCompletedInvoice by remember { mutableStateOf<InvoiceEntity?>(null) }
    var voiceCustomerId by remember { mutableStateOf<String?>(null) }
    var voiceCustomerName by remember { mutableStateOf("") }
    var voicePaymentMethod by remember { mutableStateOf(PaymentMethod.CASH) }
    var voiceCurrency by remember { mutableStateOf(defaultCurr) }

    val filteredProducts = remember(state.products, searchQuery, selectedCategoryId) {
        val q = searchQuery.trim().lowercase()
        state.products.filter { p ->
            (selectedCategoryId == null || p.categoryId == selectedCategoryId) &&
                (q.isEmpty() || p.name.lowercase().contains(q) || p.barcode.lowercase().contains(q) || p.sku.lowercase().contains(q))
        }
    }

    val cartTotalUsd = remember(cartLines, latestRate) {
        cartLines.sumOf { line ->
            val saleCurr = CurrencyCode.fromString(line.product.saleCurrency)
            val basePrice = if (line.useWholesaleUnit && line.product.wholesalePrice > 0) line.product.wholesalePrice else line.product.retailPrice
            val unitPriceUsd = line.customUnitPriceUsd ?: CurrencyUtils.toUsd(basePrice, saleCurr, latestRate)
            (unitPriceUsd * line.quantity - line.discountUsd).coerceAtLeast(0.0)
        }
    }

    val hasLossItem = remember(cartLines, latestRate) {
        cartLines.any { line ->
            val saleCurr = CurrencyCode.fromString(line.product.saleCurrency)
            val basePrice = if (line.useWholesaleUnit && line.product.wholesalePrice > 0) line.product.wholesalePrice else line.product.retailPrice
            val unitPriceUsd = line.customUnitPriceUsd ?: CurrencyUtils.toUsd(basePrice, saleCurr, latestRate)
            val mult = if (line.useWholesaleUnit && line.product.unitsPerWholesale > 0) line.product.unitsPerWholesale else 1.0
            (unitPriceUsd / mult) < line.product.weightedAvgCostUsd - 0.0001
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Top search + scan
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("بحث سريع أو باركود للبيع...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f).testTag("pos_search_input")
            )
            ContextualVoiceMicButton(
                onClick = { showVoiceModal = true },
                contentDescription = "إضافة للسلة بالصوت",
                testTag = "pos_voice_mic_button"
            )
            FilledTonalIconButton(
                onClick = { showScanner = true },
                modifier = Modifier.size(48.dp).testTag("pos_scan_button")
            ) {
                Icon(Icons.Default.QrCodeScanner, contentDescription = "مسح باركود")
            }
        }

        Button(
            onClick = { showQuickSaleModal = true },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 8.dp)
                .height(48.dp)
                .testTag("pos_open_quick_sale_button")
        ) {
            Icon(Icons.Default.AddShoppingCart, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("بيع سريع (اختيار من عدة تصنيفات وإدراج للفاتورة)", fontWeight = FontWeight.Bold)
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                FilterChip(selected = selectedCategoryId == null, onClick = { selectedCategoryId = null }, label = { Text("الكل") })
            }
            items(state.categories, key = { it.id }) { cat ->
                FilterChip(
                    selected = selectedCategoryId == cat.id,
                    onClick = { selectedCategoryId = if (selectedCategoryId == cat.id) null else cat.id },
                    label = { Text(cat.name) }
                )
            }
        }

        Spacer(Modifier.height(6.dp))

        if (hasLossItem) {
            Surface(
                color = LossCrimsonContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Warning, contentDescription = null, tint = LossCrimson)
                    Text(
                        "تنبيه: يوجد صنف في السلة يباع بأقل من متوسط سعر الشراء (خسارة)!",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Bold,
                        color = OnLossCrimsonContainer
                    )
                }
            }
        }

        // Products + Cart split
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (cartLines.isNotEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 2.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "السلة الحالية (${cartLines.size})",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                TextButton(onClick = onClearCart) { Text("تفريغ", color = LossCrimson) }
                            }
                            cartLines.forEach { line ->
                                val saleCurr = CurrencyCode.fromString(line.product.saleCurrency)
                                val basePrice = if (line.useWholesaleUnit && line.product.wholesalePrice > 0) line.product.wholesalePrice else line.product.retailPrice
                                val unitPriceUsd = line.customUnitPriceUsd ?: CurrencyUtils.toUsd(basePrice, saleCurr, latestRate)
                                val mult = if (line.useWholesaleUnit && line.product.unitsPerWholesale > 0) line.product.unitsPerWholesale else 1.0
                                val isBelowCost = (unitPriceUsd / mult) < line.product.weightedAvgCostUsd - 0.0001

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(line.product.name, fontWeight = FontWeight.SemiBold)
                                        Text(
                                            CurrencyUtils.formatDualFromUsd(unitPriceUsd * line.quantity, defaultCurr, latestRate, numeralStyle),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (isBelowCost) LossCrimson else MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(onClick = {
                                            onUpdateCartLine(line.product.id, line.useWholesaleUnit, line.quantity - 1.0, line.customUnitPriceUsd, line.discountUsd)
                                        }) { Icon(Icons.Default.RemoveCircleOutline, contentDescription = "إنقاص") }
                                        Text(CurrencyUtils.formatQuantity(line.quantity, numeralStyle), fontWeight = FontWeight.Bold)
                                        IconButton(onClick = {
                                            onUpdateCartLine(line.product.id, line.useWholesaleUnit, line.quantity + 1.0, line.customUnitPriceUsd, line.discountUsd)
                                        }) { Icon(Icons.Default.AddCircleOutline, contentDescription = "زيادة") }
                                    }
                                }
                                HorizontalDivider()
                            }
                        }
                    }
                }
            }

            if (filteredProducts.isEmpty()) {
                item {
                    EmptyStateCard(
                        icon = Icons.Default.ShoppingCartCheckout,
                        title = "لا توجد أصناف في المخزون",
                        subtitle = "أضف أصنافاً من تبويب المخزون لتظهر هنا للبيع السريع."
                    )
                }
            } else {
                items(filteredProducts, key = { it.id }) { prod ->
                    val saleCurr = CurrencyCode.fromString(prod.saleCurrency)
                    ElevatedCard(
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().clickable { onAddToCart(prod, false) }
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(prod.name, fontWeight = FontWeight.Bold)
                                Text(
                                    "المتوفر: ${CurrencyUtils.formatQuantity(prod.quantity, numeralStyle)} ${prod.unit}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (prod.quantity <= 0) LossCrimson else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    CurrencyUtils.formatAmount(prod.retailPrice, saleCurr, numeralStyle),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                FilledTonalButton(
                                    onClick = { onAddToCart(prod, false) },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(Icons.Default.AddShoppingCart, contentDescription = "إضافة", modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        }

        // Bottom Checkout Bar
        if (cartLines.isNotEmpty()) {
            Surface(
                tonalElevation = 6.dp,
                shadowElevation = 6.dp,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text("الإجمالي", style = MaterialTheme.typography.bodySmall)
                        Text(
                            CurrencyUtils.formatDualFromUsd(cartTotalUsd, defaultCurr, latestRate, numeralStyle),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Button(
                        onClick = { showCheckoutSheet = true },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                        modifier = Modifier.height(50.dp).testTag("pos_checkout_button")
                    ) {
                        Icon(Icons.Default.Print, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("إتمام وطباعة", fontWeight = FontWeight.Bold)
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

    if (showQuickSaleModal) {
        QuickSaleDialog(
            state = state,
            cartLines = cartLines,
            latestRate = latestRate,
            onAddToCart = onAddToCart,
            onBarcodeScanned = onBarcodeScanned,
            onUpdateCartLine = onUpdateCartLine,
            onClearCart = onClearCart,
            onDismiss = { showQuickSaleModal = false },
            onCheckout = onCheckout,
            onSharePdf = onSharePdf,
            onCompletedShowInvoice = { inv -> lastCompletedInvoice = inv },
            onAddVoiceCartLines = onAddVoiceCartLines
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
                        voiceCustomerId = action.customer.id
                        voiceCustomerName = action.customer.name
                    } else if (action.spokenCustomerName.isNotBlank()) {
                        voiceCustomerId = null
                        voiceCustomerName = action.spokenCustomerName
                    }
                    voicePaymentMethod = action.paymentMethod
                    voiceCurrency = action.currency
                }
                showVoiceModal = false
            }
        )
    }

    if (showCheckoutSheet) {
        CheckoutDialog(
            state = state,
            cartTotalUsd = cartTotalUsd,
            latestRate = latestRate,
            numeralStyle = numeralStyle,
            initialCustomerId = voiceCustomerId,
            initialCustomerName = voiceCustomerName,
            initialPaymentMethod = voicePaymentMethod,
            initialCurrency = voiceCurrency,
            onDismiss = { showCheckoutSheet = false },
            onConfirm = { custId, custName, payMethod, curr, discount, paid, dueDate, notes, printAfter, sharePdfAfter ->
                onCheckout(
                    InvoiceType.SALE,
                    cartLines,
                    custId,
                    custName,
                    payMethod,
                    curr,
                    discount,
                    paid,
                    dueDate,
                    notes,
                    printAfter
                ) { inv ->
                    if (sharePdfAfter) {
                        onSharePdf(inv, com.example.utils.InvoiceManualPrintOptions())
                    } else if (!printAfter) {
                        lastCompletedInvoice = inv
                    }
                }
                voiceCustomerId = null
                voiceCustomerName = ""
                showCheckoutSheet = false
            }
        )
    }

    lastCompletedInvoice?.let { inv ->
        val items = remember(state.allInvoiceItems, inv.id) {
            state.allInvoiceItems.filter { it.invoiceId == inv.id }
        }
        val customer = remember(state.customers, inv.id) {
            state.customers.firstOrNull { it.id == inv.partyId }
                ?: state.customers.firstOrNull { it.name == inv.partyName }
        }
        OfficialInvoicePreviewDialog(
            invoice = inv,
            items = items,
            settings = state.settings,
            partyPhone = customer?.phone.orEmpty(),
            partyAddress = customer?.address.orEmpty(),
            canDelete = false,
            onPrint = { opts -> onPrintInvoice(inv, opts) },
            onSharePdf = { opts -> onSharePdf(inv, opts) },
            onDismiss = { lastCompletedInvoice = null }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CheckoutDialog(
    state: StoreDataState,
    cartTotalUsd: Double,
    latestRate: Double,
    numeralStyle: NumeralStyle,
    initialCustomerId: String? = null,
    initialCustomerName: String = "",
    initialPaymentMethod: PaymentMethod = PaymentMethod.CASH,
    initialCurrency: CurrencyCode = CurrencyCode.fromString(state.settings.primaryCurrency),
    onDismiss: () -> Unit,
    onConfirm: (
        partyId: String?,
        partyName: String,
        paymentMethod: PaymentMethod,
        currency: CurrencyCode,
        discountInCurrency: Double,
        paidInCurrency: Double,
        dueDate: String,
        notes: String,
        printAfter: Boolean,
        sharePdfAfter: Boolean
    ) -> Unit
) {
    var selectedCustomerId by remember { mutableStateOf(initialCustomerId) }
    var customerNameText by remember { mutableStateOf(initialCustomerName) }
    var paymentMethod by remember { mutableStateOf(initialPaymentMethod) }
    var currency by remember { mutableStateOf(initialCurrency) }
    var discountText by remember { mutableStateOf("0") }
    var paidText by remember { mutableStateOf("") }
    var dueDate by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var custExpanded by remember { mutableStateOf(false) }

    val totalInCurrency = CurrencyUtils.fromUsd(cartTotalUsd, currency, latestRate)
    val discountVal = discountText.toDoubleOrNull() ?: 0.0
    val netTotalInCurrency = (totalInCurrency - discountVal).coerceAtLeast(0.0)
    val selectedCust = state.customers.firstOrNull { it.id == selectedCustomerId }

    fun submit(printAfter: Boolean, sharePdfAfter: Boolean) {
        val resolvedName = customerNameText.trim().ifBlank { selectedCust?.name ?: "زبون نقدي" }
        val resolvedId = if (selectedCust != null && resolvedName == selectedCust.name) selectedCust.id else null
        val paidVal = if (paymentMethod == PaymentMethod.PARTIAL) (paidText.toDoubleOrNull() ?: 0.0) else netTotalInCurrency
        onConfirm(
            resolvedId,
            resolvedName,
            paymentMethod,
            currency,
            discountVal,
            paidVal,
            dueDate.trim(),
            notes.trim(),
            printAfter,
            sharePdfAfter
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("إتمام فاتورة البيع") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = customerNameText,
                        onValueChange = {
                            customerNameText = it
                            if (selectedCust != null && it != selectedCust.name) {
                                selectedCustomerId = null
                            }
                        },
                        label = { Text("اسم الزبون (اختياري)") },
                        placeholder = { Text("اتركه فارغاً لزبون نقدي") },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("pos_checkout_customer_input")
                    )
                    if (state.customers.isNotEmpty()) {
                        Box {
                            FilledTonalIconButton(onClick = { custExpanded = true }) {
                                Icon(Icons.Default.Group, contentDescription = "اختيار زبون")
                            }
                            DropdownMenu(expanded = custExpanded, onDismissRequest = { custExpanded = false }) {
                                DropdownMenuItem(
                                    text = { Text("زبون نقدي (بدون اسم)") },
                                    onClick = {
                                        selectedCustomerId = null
                                        customerNameText = ""
                                        custExpanded = false
                                    }
                                )
                                state.customers.forEach { c ->
                                    DropdownMenuItem(
                                        text = { Text(c.name) },
                                        onClick = {
                                            selectedCustomerId = c.id
                                            customerNameText = c.name
                                            custExpanded = false
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CurrencyCode.entries.forEach { c ->
                        FilterChip(
                            selected = currency == c,
                            onClick = { currency = c },
                            label = { Text(c.code) }
                        )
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

                OutlinedTextField(
                    value = discountText,
                    onValueChange = { discountText = it },
                    label = { Text("الخصم (${currency.symbolAr})") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (paymentMethod == PaymentMethod.PARTIAL) {
                    OutlinedTextField(
                        value = paidText,
                        onValueChange = { paidText = it },
                        label = { Text("المبلغ المدفوع (${currency.symbolAr})") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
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

                Text(
                    "الصافي المستحق: ${CurrencyUtils.formatAmount(netTotalInCurrency, currency, numeralStyle)}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("ملاحظات") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.End) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilledTonalButton(
                        onClick = { submit(printAfter = false, sharePdfAfter = true) },
                        modifier = Modifier.testTag("confirm_pos_pdf_button")
                    ) {
                        Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("حفظ و PDF")
                    }
                    Button(
                        onClick = { submit(printAfter = true, sharePdfAfter = false) },
                        modifier = Modifier.testTag("confirm_pos_print_button")
                    ) {
                        Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("حفظ وطباعة")
                    }
                }
                TextButton(
                    onClick = { submit(printAfter = false, sharePdfAfter = false) },
                    modifier = Modifier.testTag("confirm_pos_save_only_button")
                ) {
                    Text("موافق (حفظ فقط)")
                }
            }
        }
    )
}
