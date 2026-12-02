package com.example.ui.screens.invoices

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
import androidx.compose.ui.unit.dp
import com.example.data.local.*
import com.example.data.repository.CartLineDraft
import com.example.domain.model.*
import com.example.imports.CatalogBulkImportEngine
import com.example.ui.components.*
import com.example.ui.theme.*
import com.example.ui.viewmodel.StoreDataState
import com.example.voice.VoiceParsedAction
import com.example.voice.VoiceScreenContext
import java.util.Calendar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InvoicesScreen(
    state: StoreDataState,
    member: StoreMemberEntity,
    latestRate: Double,
    onCreatePurchaseOrReturn: (
        type: InvoiceType,
        lines: List<CartLineDraft>,
        partyId: String?,
        partyName: String,
        paymentMethod: PaymentMethod,
        currency: CurrencyCode,
        paidInCurrency: Double,
        notes: String
    ) -> Unit,
    onPrintInvoice: (InvoiceEntity, com.example.utils.InvoiceManualPrintOptions) -> Unit,
    onShareInvoicePdf: (InvoiceEntity, com.example.utils.InvoiceManualPrintOptions) -> Unit,
    onCancelInvoice: (String) -> Unit,
    initialCreateType: InvoiceType? = null,
    onConsumeQuickTrigger: () -> Unit = {}
) {
    val isAdmin = member.role == "admin"
    val canDelete = isAdmin || member.canDeleteInvoice
    val canViewProfit = isAdmin || member.canViewProfit
    val canViewCost = isAdmin || member.canViewCostPrice
    val numeralStyle = NumeralStyle.fromString(state.settings.numeralStyle)
    val primaryCurrency = CurrencyCode.fromString(state.settings.primaryCurrency)
    val ext = AlMamoColors.current

    var searchQuery by remember { mutableStateOf("") }
    var filterType by remember { mutableStateOf<InvoiceType?>(null) }
    var selectedPartyFilter by remember { mutableStateOf<Pair<String, String>?>(null) } // id to display name
    var fromDateMillis by remember { mutableStateOf<Long?>(null) }
    var toDateMillis by remember { mutableStateOf<Long?>(null) }

    var showPartyPickerDialog by remember { mutableStateOf(false) }
    var showFromDatePicker by remember { mutableStateOf(false) }
    var showDateRangePicker by remember { mutableStateOf(false) }

    var selectedInvoice by remember { mutableStateOf<InvoiceEntity?>(null) }
    var createInvoiceType by remember { mutableStateOf<InvoiceType?>(null) }

    LaunchedEffect(initialCreateType) {
        if (initialCreateType != null && isAdmin) {
            createInvoiceType = initialCreateType
            onConsumeQuickTrigger()
        }
    }

    val filteredInvoices = remember(
        state.invoices,
        searchQuery,
        filterType,
        selectedPartyFilter,
        fromDateMillis,
        toDateMillis
    ) {
        val qNorm = CatalogBulkImportEngine.normalizeArabicKey(searchQuery)
        state.invoices.filter { inv ->
            val matchType = filterType == null || inv.invoiceType == filterType!!.name
            val matchParty = selectedPartyFilter == null ||
                inv.partyId == selectedPartyFilter!!.first ||
                CatalogBulkImportEngine.normalizeArabicKey(inv.partyName) == CatalogBulkImportEngine.normalizeArabicKey(selectedPartyFilter!!.second)
            val matchFrom = fromDateMillis == null || inv.createdAt >= fromDateMillis!!
            val matchTo = toDateMillis == null || inv.createdAt <= toDateMillis!!
            val matchQ = qNorm.isEmpty() ||
                inv.invoiceNumber.lowercase().contains(qNorm) ||
                CatalogBulkImportEngine.normalizeArabicKey(inv.partyName).contains(qNorm) ||
                CatalogBulkImportEngine.normalizeArabicKey(inv.createdByName).contains(qNorm) ||
                CatalogBulkImportEngine.normalizeArabicKey(inv.notes).contains(qNorm)
            matchType && matchParty && matchFrom && matchTo && matchQ
        }
    }

    val itemsByInvoice = remember(state.allInvoiceItems) {
        state.allInvoiceItems.groupBy { it.invoiceId }
    }

    val hasActiveExtraFilters = selectedPartyFilter != null || fromDateMillis != null || toDateMillis != null || filterType != null || searchQuery.isNotBlank()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("ابحث باسم الزبون، المورد، رقم الفاتورة، أو البائع...") },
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
                modifier = Modifier.fillMaxWidth().testTag("invoices_search_input")
            )

            // Type Filter Chips
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(selected = filterType == null, onClick = { filterType = null }, label = { Text("الكل") })
                }
                InvoiceType.entries.forEach { t ->
                    item {
                        FilterChip(
                            selected = filterType == t,
                            onClick = { filterType = if (filterType == t) null else t },
                            label = { Text(t.labelAr) }
                        )
                    }
                }
            }

            // Party & Calendar Date Filter Strip
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = selectedPartyFilter != null,
                        onClick = { showPartyPickerDialog = true },
                        leadingIcon = { Icon(Icons.Default.PersonSearch, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text(selectedPartyFilter?.second ?: "زبون / مورّد محدد") },
                        modifier = Modifier.testTag("invoice_party_filter_chip")
                    )
                }
                item {
                    val fromLabel = fromDateMillis?.let { "من ${CurrencyUtils.todayDateKey(it)}" } ?: "من تاريخ محدد"
                    FilterChip(
                        selected = fromDateMillis != null && toDateMillis == null,
                        onClick = { showFromDatePicker = true },
                        leadingIcon = { Icon(Icons.Default.Event, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text(fromLabel) },
                        modifier = Modifier.testTag("invoice_from_date_chip")
                    )
                }
                item {
                    val rangeLabel = if (fromDateMillis != null && toDateMillis != null) {
                        "${CurrencyUtils.todayDateKey(fromDateMillis!!)} → ${CurrencyUtils.todayDateKey(toDateMillis!!)}"
                    } else {
                        "نطاق التقويم"
                    }
                    FilterChip(
                        selected = fromDateMillis != null && toDateMillis != null,
                        onClick = { showDateRangePicker = true },
                        leadingIcon = { Icon(Icons.Default.DateRange, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text(rangeLabel) },
                        modifier = Modifier.testTag("invoice_calendar_range_chip")
                    )
                }
                if (hasActiveExtraFilters) {
                    item {
                        AssistChip(
                            onClick = {
                                searchQuery = ""
                                filterType = null
                                selectedPartyFilter = null
                                fromDateMillis = null
                                toDateMillis = null
                            },
                            leadingIcon = { Icon(Icons.Default.FilterAltOff, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text("مسح الفلاتر") }
                        )
                    }
                }
            }

            if (isAdmin) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = { createInvoiceType = InvoiceType.PURCHASE },
                        modifier = Modifier.weight(1f).height(48.dp).testTag("new_purchase_invoice_btn")
                    ) {
                        Icon(Icons.Default.AddBusiness, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("فاتورة شراء")
                    }
                    OutlinedButton(
                        onClick = { createInvoiceType = InvoiceType.SALE_RETURN },
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Icon(Icons.Default.AssignmentReturn, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("مرتجع")
                    }
                }
            }
        }

        if (filteredInvoices.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                EmptyStateCard(
                    icon = Icons.Default.ReceiptLong,
                    title = "لا توجد فواتير مطابقة",
                    subtitle = "جرّب تعديل اسم الزبون/المورد أو نطاق التاريخ المحدد.",
                    actionLabel = if (hasActiveExtraFilters) "إعادة ضبط الفلاتر" else null,
                    onAction = if (hasActiveExtraFilters) {
                        {
                            searchQuery = ""
                            filterType = null
                            selectedPartyFilter = null
                            fromDateMillis = null
                            toDateMillis = null
                        }
                    } else null
                )
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filteredInvoices, key = { it.id }) { inv ->
                    val type = InvoiceType.fromString(inv.invoiceType)
                    val payMethod = PaymentMethod.fromString(inv.paymentMethod)
                    val breakdown = remember(inv, itemsByInvoice[inv.id], state.exchangeRates) {
                        AnalyticsCalculator.computeInvoiceBreakdown(
                            invoice = inv,
                            items = itemsByInvoice[inv.id].orEmpty(),
                            exchangeRates = state.exchangeRates
                        )
                    }

                    ElevatedCard(
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth().clickable { selectedInvoice = inv }
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "#${inv.invoiceNumber} • ${type.labelAr}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Surface(
                                    color = if (inv.remainingUsd > 0.01) ext.warningContainer else ext.profitContainer,
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = if (inv.remainingUsd > 0.01) "متبقي دين" else payMethod.labelAr,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (inv.remainingUsd > 0.01) ext.onWarningContainer else ext.onProfitContainer,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    inv.partyName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f)
                                )
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Person,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.size(12.dp)
                                        )
                                        Text(
                                            text = if (inv.deviceName.isNotBlank()) "${inv.createdByName} • ${inv.deviceName}" else inv.createdByName,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    CurrencyUtils.formatDualFromUsd(inv.totalUsd, primaryCurrency, breakdown.isolatedRateSypPerUsd, numeralStyle),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    CurrencyUtils.formatDateTime(inv.createdAt, numeralStyle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            // Isolated Rate + Cost + Profit Dual-Currency Badges
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = "صرف اليوم: ${CurrencyUtils.formatAmount(breakdown.isolatedRateSypPerUsd, CurrencyCode.SYP, numeralStyle)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                                if (canViewCost) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text(
                                            text = "التكلفة: ${CurrencyUtils.formatAmount(breakdown.costUsd, CurrencyCode.USD, numeralStyle)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }

                            if (canViewProfit && (type == InvoiceType.SALE || type == InvoiceType.SALE_RETURN)) {
                                val positive = breakdown.profitUsd >= 0.0
                                Surface(
                                    color = if (positive) ext.profitContainer else ext.lossContainer,
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            "صافي ربح الفاتورة:",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = if (positive) ext.onProfitContainer else ext.onLossContainer
                                        )
                                        Text(
                                            "${CurrencyUtils.formatAmount(breakdown.profitUsd, CurrencyCode.USD, numeralStyle)} • ${CurrencyUtils.formatAmount(breakdown.profitSyp, CurrencyCode.SYP, numeralStyle)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = if (positive) ext.onProfitContainer else ext.onLossContainer
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showPartyPickerDialog) {
        PartyPickerFilterDialog(
            customers = state.customers,
            suppliers = state.suppliers,
            onSelect = { id, name ->
                selectedPartyFilter = id to name
                showPartyPickerDialog = false
            },
            onClear = {
                selectedPartyFilter = null
                showPartyPickerDialog = false
            },
            onDismiss = { showPartyPickerDialog = false }
        )
    }

    if (showFromDatePicker) {
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = fromDateMillis ?: System.currentTimeMillis())
        DatePickerDialog(
            onDismissRequest = { showFromDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        pickerState.selectedDateMillis?.let { millis ->
                            fromDateMillis = startOfDayMillis(millis)
                            toDateMillis = null
                        }
                        showFromDatePicker = false
                    }
                ) { Text("تطبيق") }
            },
            dismissButton = {
                TextButton(onClick = { showFromDatePicker = false }) { Text("إلغاء") }
            }
        ) {
            DatePicker(state = pickerState)
        }
    }

    if (showDateRangePicker) {
        val rangeState = rememberDateRangePickerState(
            initialSelectedStartDateMillis = fromDateMillis,
            initialSelectedEndDateMillis = toDateMillis
        )
        DatePickerDialog(
            onDismissRequest = { showDateRangePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        val s = rangeState.selectedStartDateMillis
                        val e = rangeState.selectedEndDateMillis ?: s
                        if (s != null) {
                            fromDateMillis = startOfDayMillis(s)
                            toDateMillis = endOfDayMillis(e!!)
                        }
                        showDateRangePicker = false
                    }
                ) { Text("تطبيق النطاق") }
            },
            dismissButton = {
                TextButton(onClick = { showDateRangePicker = false }) { Text("إلغاء") }
            }
        ) {
            DateRangePicker(state = rangeState, modifier = Modifier.weight(1f))
        }
    }

    selectedInvoice?.let { inv ->
        val items = remember(state.allInvoiceItems, inv.id) {
            state.allInvoiceItems.filter { it.invoiceId == inv.id }
        }
        val invType = InvoiceType.fromString(inv.invoiceType)
        val isSupplier = invType == InvoiceType.PURCHASE || invType == InvoiceType.PURCHASE_RETURN
        val (partyPhone, partyAddress) = remember(state.customers, state.suppliers, inv.id, isSupplier) {
            if (isSupplier) {
                val s = state.suppliers.firstOrNull { it.id == inv.partyId }
                    ?: state.suppliers.firstOrNull { it.name == inv.partyName }
                (s?.phone.orEmpty()) to (s?.address.orEmpty())
            } else {
                val c = state.customers.firstOrNull { it.id == inv.partyId }
                    ?: state.customers.firstOrNull { it.name == inv.partyName }
                (c?.phone.orEmpty()) to (c?.address.orEmpty())
            }
        }
        OfficialInvoicePreviewDialog(
            invoice = inv,
            items = items,
            settings = state.settings,
            partyPhone = partyPhone,
            partyAddress = partyAddress,
            canDelete = canDelete,
            onPrint = { opts -> onPrintInvoice(inv, opts) },
            onSharePdf = { opts -> onShareInvoicePdf(inv, opts) },
            onCancelInvoice = {
                onCancelInvoice(inv.id)
                selectedInvoice = null
            },
            onDismiss = { selectedInvoice = null }
        )
    }

    createInvoiceType?.let { type ->
        PurchaseOrReturnDialog(
            type = type,
            state = state,
            latestRate = latestRate,
            onDismiss = { createInvoiceType = null },
            onSave = { lines, partyId, partyName, payMethod, curr, paid, notes ->
                onCreatePurchaseOrReturn(type, lines, partyId, partyName, payMethod, curr, paid, notes)
                createInvoiceType = null
            }
        )
    }
}

private fun startOfDayMillis(millis: Long): Long = Calendar.getInstance().apply {
    timeInMillis = millis
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
}.timeInMillis

private fun endOfDayMillis(millis: Long): Long = Calendar.getInstance().apply {
    timeInMillis = millis
    set(Calendar.HOUR_OF_DAY, 23)
    set(Calendar.MINUTE, 59)
    set(Calendar.SECOND, 59)
    set(Calendar.MILLISECOND, 999)
}.timeInMillis

@Composable
private fun PartyPickerFilterDialog(
    customers: List<CustomerEntity>,
    suppliers: List<SupplierEntity>,
    onSelect: (String, String) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val qNorm = CatalogBulkImportEngine.normalizeArabicKey(query)
    val custList = remember(customers, qNorm) {
        customers.filter { qNorm.isBlank() || CatalogBulkImportEngine.normalizeArabicKey(it.name).contains(qNorm) || it.phone.contains(qNorm) }
    }
    val supList = remember(suppliers, qNorm) {
        suppliers.filter { qNorm.isBlank() || CatalogBulkImportEngine.normalizeArabicKey(it.name).contains(qNorm) || it.phone.contains(qNorm) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("تصفية حسب الزبون أو المورد") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("اكتب اسم الزبون أو المورد...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                LazyColumn(modifier = Modifier.heightIn(max = 300.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (custList.isNotEmpty()) {
                        item { Text("الزبائن", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary) }
                        items(custList, key = { "c_${it.id}" }) { c ->
                            ListItem(
                                headlineContent = { Text(c.name) },
                                supportingContent = if (c.phone.isNotBlank()) { { Text(c.phone) } } else null,
                                leadingContent = { Icon(Icons.Default.Person, contentDescription = null) },
                                modifier = Modifier.clickable { onSelect(c.id, c.name) }
                            )
                        }
                    }
                    if (supList.isNotEmpty()) {
                        item { Text("الموردون", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.secondary) }
                        items(supList, key = { "s_${it.id}" }) { s ->
                            ListItem(
                                headlineContent = { Text(s.name) },
                                supportingContent = if (s.phone.isNotBlank()) { { Text(s.phone) } } else null,
                                leadingContent = { Icon(Icons.Default.LocalShipping, contentDescription = null) },
                                modifier = Modifier.clickable { onSelect(s.id, s.name) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClear) { Text("عرض الكل") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إغلاق") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PurchaseOrReturnDialog(
    type: InvoiceType,
    state: StoreDataState,
    latestRate: Double,
    onDismiss: () -> Unit,
    onSave: (
        lines: List<CartLineDraft>,
        partyId: String?,
        partyName: String,
        paymentMethod: PaymentMethod,
        currency: CurrencyCode,
        paidInCurrency: Double,
        notes: String
    ) -> Unit
) {
    var selectedProduct by remember { mutableStateOf(state.products.firstOrNull()) }
    var qtyText by remember { mutableStateOf("1") }
    var unitPriceUsdText by remember {
        mutableStateOf(
            if (type == InvoiceType.PURCHASE) selectedProduct?.weightedAvgCostUsd?.toString() ?: "0"
            else selectedProduct?.retailPrice?.toString() ?: "0"
        )
    }
    var stagedLines by remember { mutableStateOf<List<CartLineDraft>>(emptyList()) }
    var selectedPartyId by remember { mutableStateOf<String?>(null) }
    var paymentMethod by remember { mutableStateOf(PaymentMethod.CASH) }
    var currency by remember { mutableStateOf(CurrencyCode.USD) }
    var paidText by remember { mutableStateOf("0") }
    var notes by remember { mutableStateOf("") }
    var showVoiceModal by remember { mutableStateOf(false) }

    var prodExpanded by remember { mutableStateOf(false) }
    var partyExpanded by remember { mutableStateOf(false) }

    val isSupplierParty = type == InvoiceType.PURCHASE || type == InvoiceType.PURCHASE_RETURN

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("إنشاء ${type.labelAr}", modifier = Modifier.weight(1f))
                ContextualVoiceMicButton(
                    onClick = { showVoiceModal = true },
                    contentDescription = "إملاء صوتي لفاتورة الشراء",
                    testTag = "purchase_voice_mic_btn"
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ExposedDropdownMenuBox(expanded = prodExpanded, onExpandedChange = { prodExpanded = !prodExpanded }) {
                    OutlinedTextField(
                        value = selectedProduct?.name ?: "اختر الصنف",
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("الصنف") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = prodExpanded) },
                        modifier = Modifier.menuAnchor().fillMaxWidth()
                    )
                    ExposedDropdownMenu(expanded = prodExpanded, onDismissRequest = { prodExpanded = false }) {
                        state.products.forEach { p ->
                            DropdownMenuItem(
                                text = { Text(p.name) },
                                onClick = {
                                    selectedProduct = p
                                    unitPriceUsdText = (if (type == InvoiceType.PURCHASE) p.weightedAvgCostUsd else p.retailPrice).toString()
                                    prodExpanded = false
                                }
                            )
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = qtyText,
                        onValueChange = { qtyText = it },
                        label = { Text("الكمية") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = unitPriceUsdText,
                        onValueChange = { unitPriceUsdText = it },
                        label = { Text("سعر الوحدة ($)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                OutlinedButton(
                    onClick = {
                        val p = selectedProduct ?: return@OutlinedButton
                        val qty = qtyText.toDoubleOrNull() ?: return@OutlinedButton
                        val price = unitPriceUsdText.toDoubleOrNull() ?: 0.0
                        if (qty > 0) {
                            stagedLines = stagedLines + CartLineDraft(product = p, quantity = qty, customUnitPriceUsd = price)
                        }
                    },
                    enabled = selectedProduct != null && (qtyText.toDoubleOrNull() ?: 0.0) > 0.0,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.PlaylistAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("إدراج لقائمة الفاتورة (${stagedLines.size})")
                }

                if (stagedLines.isNotEmpty()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            stagedLines.forEachIndexed { idx, line ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("${line.product.name} × ${line.quantity} ($${line.customUnitPriceUsd ?: 0.0})", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                    IconButton(
                                        onClick = { stagedLines = stagedLines.filterIndexed { i, _ -> i != idx } },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(Icons.Default.DeleteOutline, contentDescription = "حذف", modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }

                ExposedDropdownMenuBox(expanded = partyExpanded, onExpandedChange = { partyExpanded = !partyExpanded }) {
                    val partyLabel = if (isSupplierParty) {
                        state.suppliers.firstOrNull { it.id == selectedPartyId }?.name ?: "مورد نقدي"
                    } else {
                        state.customers.firstOrNull { it.id == selectedPartyId }?.name ?: "زبون نقدي"
                    }
                    OutlinedTextField(
                        value = partyLabel,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(if (isSupplierParty) "المورد" else "الزبون") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = partyExpanded) },
                        modifier = Modifier.menuAnchor().fillMaxWidth()
                    )
                    ExposedDropdownMenu(expanded = partyExpanded, onDismissRequest = { partyExpanded = false }) {
                        if (isSupplierParty) {
                            state.suppliers.forEach { s ->
                                DropdownMenuItem(text = { Text(s.name) }, onClick = { selectedPartyId = s.id; partyExpanded = false })
                            }
                        } else {
                            state.customers.forEach { c ->
                                DropdownMenuItem(text = { Text(c.name) }, onClick = { selectedPartyId = c.id; partyExpanded = false })
                            }
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PaymentMethod.entries.forEach { pm ->
                        FilterChip(selected = paymentMethod == pm, onClick = { paymentMethod = pm }, label = { Text(pm.labelAr) })
                    }
                }

                if (paymentMethod == PaymentMethod.PARTIAL) {
                    OutlinedTextField(
                        value = paidText,
                        onValueChange = { paidText = it },
                        label = { Text("المدفوع ($)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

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
            Button(
                onClick = {
                    val finalLines = stagedLines.ifEmpty {
                        val p = selectedProduct ?: return@Button
                        val qty = qtyText.toDoubleOrNull() ?: 1.0
                        val unitUsd = unitPriceUsdText.toDoubleOrNull() ?: 0.0
                        listOf(CartLineDraft(product = p, quantity = qty, customUnitPriceUsd = unitUsd))
                    }
                    val partyName = if (isSupplierParty) {
                        state.suppliers.firstOrNull { it.id == selectedPartyId }?.name ?: "مورد نقدي"
                    } else {
                        state.customers.firstOrNull { it.id == selectedPartyId }?.name ?: "زبون نقدي"
                    }
                    onSave(
                        finalLines,
                        selectedPartyId,
                        partyName,
                        paymentMethod,
                        currency,
                        paidText.toDoubleOrNull() ?: 0.0,
                        notes
                    )
                },
                enabled = stagedLines.isNotEmpty() || (selectedProduct != null && (qtyText.toDoubleOrNull() ?: 0.0) > 0.0)
            ) {
                Text("حفظ الفاتورة")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )

    if (showVoiceModal) {
        ContextualVoiceModal(
            voiceContext = VoiceScreenContext.PURCHASE,
            state = state,
            onDismiss = { showVoiceModal = false },
            onConfirmAction = { action ->
                if (action is VoiceParsedAction.PurchaseOrderAction) {
                    if (action.supplier != null) selectedPartyId = action.supplier.id
                    paymentMethod = action.paymentMethod
                    currency = action.currency
                    if (action.lines.isNotEmpty()) {
                        val converted = action.lines.map { line ->
                            val usdPrice = line.customUnitPrice?.let {
                                CurrencyUtils.toUsd(it, action.currency, latestRate)
                            } ?: line.product.weightedAvgCostUsd
                            CartLineDraft(
                                product = line.product,
                                quantity = line.quantity,
                                customUnitPriceUsd = usdPrice
                            )
                        }
                        stagedLines = stagedLines + converted
                        val first = action.lines.first()
                        selectedProduct = first.product
                        qtyText = first.quantity.toString()
                        unitPriceUsdText = (converted.first().customUnitPriceUsd ?: first.product.weightedAvgCostUsd).toString()
                    }
                }
                showVoiceModal = false
            }
        )
    }
}

