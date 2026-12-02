package com.example.ui.screens.more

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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.local.*
import com.example.domain.model.*
import com.example.ui.components.ContextualVoiceMicButton
import com.example.ui.components.ContextualVoiceModal
import com.example.ui.components.EmptyStateCard
import com.example.ui.theme.*
import com.example.ui.viewmodel.StoreDataState
import com.example.voice.VoiceParsedAction
import com.example.voice.VoiceScreenContext
import java.util.UUID

@Composable
fun CustomersSuppliersDebtsScreen(
    state: StoreDataState,
    member: StoreMemberEntity,
    latestRate: Double,
    onSaveCustomer: (CustomerEntity, Boolean) -> Unit,
    onSaveSupplier: (SupplierEntity, Boolean) -> Unit,
    onRecordDebtPayment: (PartyType, String, String, Double, CurrencyCode, String) -> Unit,
    onExportPdf: (String, List<String>) -> Unit
) {
    val isAdmin = member.role == "admin"
    val canViewSuppliers = isAdmin || member.canViewReports
    val primaryCurrency = CurrencyCode.fromString(state.settings.primaryCurrency)
    val numeralStyle = NumeralStyle.fromString(state.settings.numeralStyle)

    var subTab by remember { mutableIntStateOf(0) } // 0=Customers, 1=Debts, 2=Suppliers
    var searchQuery by remember { mutableStateOf("") }
    var debtFilter by remember { mutableStateOf("OPEN") } // OPEN, CUSTOMER, SUPPLIER, SETTLED

    var editingCustomer by remember { mutableStateOf<CustomerEntity?>(null) }
    var creatingCustomer by remember { mutableStateOf(false) }
    var editingSupplier by remember { mutableStateOf<SupplierEntity?>(null) }
    var creatingSupplier by remember { mutableStateOf(false) }

    var statementParty by remember { mutableStateOf<Triple<PartyType, String, String>?>(null) } // type, id, name
    var payingParty by remember { mutableStateOf<Triple<PartyType, String, String>?>(null) }
    var showVoiceModal by remember { mutableStateOf(false) }
    var voicePrefill by remember { mutableStateOf<Triple<String, String, String>?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        TabRow(selectedTabIndex = subTab) {
            Tab(selected = subTab == 0, onClick = { subTab = 0 }, text = { Text("الزبائن") })
            Tab(selected = subTab == 1, onClick = { subTab = 1 }, text = { Text("الديون") })
            if (canViewSuppliers) {
                Tab(selected = subTab == 2, onClick = { subTab = 2 }, text = { Text("الموردون") })
            }
        }

        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("بحث بالاسم أو الهاتف...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f).testTag("parties_search_input")
                )
                ContextualVoiceMicButton(
                    onClick = { showVoiceModal = true },
                    contentDescription = "البحث أو إضافة زبون/مورد بالصوت",
                    testTag = "parties_voice_mic_button"
                )
            }

            when (subTab) {
                0 -> {
                    Button(
                        onClick = { creatingCustomer = true; editingCustomer = null },
                        modifier = Modifier.fillMaxWidth().testTag("add_customer_button")
                    ) {
                        Icon(Icons.Default.PersonAdd, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("إضافة زبون جديد")
                    }
                }
                1 -> {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item { FilterChip(selected = debtFilter == "OPEN", onClick = { debtFilter = "OPEN" }, label = { Text("مفتوحة") }) }
                        item { FilterChip(selected = debtFilter == "CUSTOMER", onClick = { debtFilter = "CUSTOMER" }, label = { Text("لي (زبائن)") }) }
                        if (canViewSuppliers) {
                            item { FilterChip(selected = debtFilter == "SUPPLIER", onClick = { debtFilter = "SUPPLIER" }, label = { Text("عليّ (موردون)") }) }
                        }
                        item { FilterChip(selected = debtFilter == "SETTLED", onClick = { debtFilter = "SETTLED" }, label = { Text("مسددة") }) }
                        item {
                            AssistChip(
                                onClick = {
                                    val lines = state.debts.filter { !it.settled }.map { d ->
                                        val dir = if (d.partyType == PartyType.CUSTOMER.name) "لي عند" else "عليّ لـ"
                                        "$dir ${d.partyName}: متبقي ${CurrencyUtils.formatDualFromUsd(d.remainingAmountUsd, primaryCurrency, latestRate, numeralStyle)} ${if (d.dueDate.isNotBlank()) "استحقاق ${d.dueDate}" else ""}"
                                    }
                                    onExportPdf("كشف الديون المستحقة (لي وعليّ)", lines.ifEmpty { listOf("لا توجد ديون مفتوحة") })
                                },
                                label = { Text("كشف الديون PDF") },
                                leadingIcon = { Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            )
                        }
                    }
                }
                2 -> {
                    if (isAdmin) {
                        Button(
                            onClick = { creatingSupplier = true; editingSupplier = null },
                            modifier = Modifier.fillMaxWidth().testTag("add_supplier_button")
                        ) {
                            Icon(Icons.Default.LocalShipping, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("إضافة مورّد جديد")
                        }
                    }
                }
            }
        }

        val q = searchQuery.trim().lowercase()
        when (subTab) {
            0 -> {
                val list = state.customers.filter { q.isEmpty() || it.name.lowercase().contains(q) || it.phone.contains(q) }
                if (list.isEmpty()) {
                    Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                        EmptyStateCard(Icons.Default.People, "لا يوجد زبائن", "أضف زبائن المتجر لمتابعة المبيعات والديون وكشوف الحساب.")
                    }
                } else {
                    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(list, key = { it.id }) { cust ->
                            val overLimit = cust.creditLimitUsd > 0 && cust.balanceUsd > cust.creditLimitUsd
                            ElevatedCard(
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.fillMaxWidth().clickable {
                                    statementParty = Triple(PartyType.CUSTOMER, cust.id, cust.name)
                                }
                            ) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Text(cust.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                        if (overLimit) {
                                            Surface(color = LossCrimsonContainer, shape = RoundedCornerShape(6.dp)) {
                                                Text("تجاوز حد الائتمان", color = OnLossCrimsonContainer, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                                            }
                                        }
                                    }
                                    if (cust.phone.isNotBlank()) Text("هاتف: ${cust.phone}", style = MaterialTheme.typography.bodySmall)
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            "الرصيد: ${CurrencyUtils.formatDualFromUsd(cust.balanceUsd, primaryCurrency, latestRate, numeralStyle)}",
                                            color = if (cust.balanceUsd > 0) LossCrimson else ProfitEmerald,
                                            fontWeight = FontWeight.SemiBold,
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            if (cust.balanceUsd > 0.01) {
                                                TextButton(onClick = { payingParty = Triple(PartyType.CUSTOMER, cust.id, cust.name) }) {
                                                    Text("تسديد")
                                                }
                                            }
                                            IconButton(onClick = { editingCustomer = cust; creatingCustomer = false }) {
                                                Icon(Icons.Default.Edit, contentDescription = "تعديل")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            1 -> {
                val debts = state.debts.filter { d ->
                    val matchQ = q.isEmpty() || d.partyName.lowercase().contains(q)
                    val matchFilter = when (debtFilter) {
                        "OPEN" -> !d.settled && (canViewSuppliers || d.partyType == PartyType.CUSTOMER.name)
                        "CUSTOMER" -> !d.settled && d.partyType == PartyType.CUSTOMER.name
                        "SUPPLIER" -> !d.settled && d.partyType == PartyType.SUPPLIER.name
                        else -> d.settled && (canViewSuppliers || d.partyType == PartyType.CUSTOMER.name)
                    }
                    matchQ && matchFilter
                }
                if (debts.isEmpty()) {
                    Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                        EmptyStateCard(Icons.Default.AccountBalanceWallet, "لا توجد ذمم مطابقة", "الديون الآجلة والجزئية من الفواتير تظهر هنا تلقائياً.")
                    }
                } else {
                    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(debts, key = { it.id }) { debt ->
                            val isCust = debt.partyType == PartyType.CUSTOMER.name
                            ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Text("${if (isCust) "لي عند" else "عليّ لـ"}: ${debt.partyName}", fontWeight = FontWeight.Bold)
                                        Surface(
                                            color = if (debt.settled) ProfitEmeraldContainer else if (isCust) IndigoContainer else LossCrimsonContainer,
                                            shape = RoundedCornerShape(8.dp)
                                        ) {
                                            Text(
                                                if (debt.settled) "مسدد" else if (isCust) "للمتجر" else "مطلوب",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (debt.settled) OnProfitEmeraldContainer else if (isCust) OnIndigoContainer else OnLossCrimsonContainer,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        "المتبقي: ${CurrencyUtils.formatDualFromUsd(debt.remainingAmountUsd, primaryCurrency, latestRate, numeralStyle)} من أصل ${CurrencyUtils.formatAmount(debt.originalAmountUsd, CurrencyCode.USD, numeralStyle)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (debt.settled) MaterialTheme.colorScheme.onSurfaceVariant else LossCrimson
                                    )
                                    if (debt.dueDate.isNotBlank()) {
                                        Text("تاريخ الاستحقاق: ${debt.dueDate}", style = MaterialTheme.typography.labelSmall)
                                    }
                                    if (!debt.settled) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                            FilledTonalButton(onClick = {
                                                payingParty = Triple(PartyType.fromString(debt.partyType), debt.partyId, debt.partyName)
                                            }) {
                                                Icon(Icons.Default.Payments, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text("تسجيل دفعة")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            else -> {
                val list = state.suppliers.filter { q.isEmpty() || it.name.lowercase().contains(q) || it.phone.contains(q) }
                if (list.isEmpty()) {
                    Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                        EmptyStateCard(Icons.Default.LocalShipping, "لا يوجد موردون", "أضف الموردين لربط فواتير الشراء ومتابعة الدفعات.")
                    }
                } else {
                    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(list, key = { it.id }) { sup ->
                            ElevatedCard(
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.fillMaxWidth().clickable {
                                    statementParty = Triple(PartyType.SUPPLIER, sup.id, sup.name)
                                }
                            ) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(sup.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                    if (sup.phone.isNotBlank()) Text("هاتف: ${sup.phone}", style = MaterialTheme.typography.bodySmall)
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            "رصيد عليّ: ${CurrencyUtils.formatDualFromUsd(sup.balanceUsd, primaryCurrency, latestRate, numeralStyle)}",
                                            color = if (sup.balanceUsd > 0) LossCrimson else ProfitEmerald,
                                            fontWeight = FontWeight.SemiBold,
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                        Row {
                                            if (sup.balanceUsd > 0.01 && isAdmin) {
                                                TextButton(onClick = { payingParty = Triple(PartyType.SUPPLIER, sup.id, sup.name) }) {
                                                    Text("دفع")
                                                }
                                            }
                                            if (isAdmin) {
                                                IconButton(onClick = { editingSupplier = sup; creatingSupplier = false }) {
                                                    Icon(Icons.Default.Edit, contentDescription = "تعديل")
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
        }
    }

    if (creatingCustomer || editingCustomer != null) {
        PartyEditorDialog(
            state = state,
            title = if (creatingCustomer) "إضافة زبون" else "تعديل بيانات الزبون",
            initialName = editingCustomer?.name ?: voicePrefill?.first.orEmpty(),
            initialPhone = editingCustomer?.phone ?: voicePrefill?.second.orEmpty(),
            initialAddress = editingCustomer?.address ?: voicePrefill?.third.orEmpty(),
            initialNotes = editingCustomer?.notes.orEmpty(),
            initialCreditLimitUsd = editingCustomer?.creditLimitUsd ?: 0.0,
            showCreditLimit = true,
            onDismiss = { creatingCustomer = false; editingCustomer = null; voicePrefill = null },
            onSave = { name, phone, address, notes, creditLimit ->
                val entity = editingCustomer?.copy(
                    name = name, phone = phone, address = address, notes = notes, creditLimitUsd = creditLimit
                ) ?: CustomerEntity(
                    id = UUID.randomUUID().toString(),
                    name = name, phone = phone, address = address, notes = notes, creditLimitUsd = creditLimit
                )
                onSaveCustomer(entity, creatingCustomer)
                creatingCustomer = false
                editingCustomer = null
                voicePrefill = null
            }
        )
    }

    if (creatingSupplier || editingSupplier != null) {
        PartyEditorDialog(
            state = state,
            title = if (creatingSupplier) "إضافة مورّد" else "تعديل بيانات المورّد",
            initialName = editingSupplier?.name ?: voicePrefill?.first.orEmpty(),
            initialPhone = editingSupplier?.phone ?: voicePrefill?.second.orEmpty(),
            initialAddress = editingSupplier?.address ?: voicePrefill?.third.orEmpty(),
            initialNotes = editingSupplier?.notes.orEmpty(),
            initialCreditLimitUsd = 0.0,
            showCreditLimit = false,
            onDismiss = { creatingSupplier = false; editingSupplier = null; voicePrefill = null },
            onSave = { name, phone, address, notes, _ ->
                val entity = editingSupplier?.copy(
                    name = name, phone = phone, address = address, notes = notes
                ) ?: SupplierEntity(
                    id = UUID.randomUUID().toString(),
                    name = name, phone = phone, address = address, notes = notes
                )
                onSaveSupplier(entity, creatingSupplier)
                creatingSupplier = false
                editingSupplier = null
                voicePrefill = null
            }
        )
    }

    payingParty?.let { (pType, pId, pName) ->
        RecordPaymentDialog(
            partyName = pName,
            onDismiss = { payingParty = null },
            onConfirm = { amount, curr, note ->
                onRecordDebtPayment(pType, pId, pName, amount, curr, note)
                payingParty = null
            }
        )
    }

    statementParty?.let { (pType, pId, pName) ->
        val partyInvoices = state.invoices.filter { it.partyId == pId }
        val partyPayments = state.payments.filter { it.partyId == pId }
        AlertDialog(
            onDismissRequest = { statementParty = null },
            title = { Text("كشف حساب: $pName") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("عدد الفواتير: ${partyInvoices.size} | عدد الدفعات: ${partyPayments.size}", fontWeight = FontWeight.Bold)
                    HorizontalDivider()
                    partyInvoices.take(8).forEach { inv ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("#${inv.invoiceNumber} (${CurrencyUtils.formatDateOnly(inv.createdAt, numeralStyle)})", style = MaterialTheme.typography.bodySmall)
                            Text(CurrencyUtils.formatAmount(inv.totalUsd, CurrencyCode.USD, numeralStyle), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (partyPayments.isNotEmpty()) {
                        HorizontalDivider()
                        Text("الدفعات:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        partyPayments.take(8).forEach { pay ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(CurrencyUtils.formatDateOnly(pay.createdAt, numeralStyle), style = MaterialTheme.typography.bodySmall)
                                Text(CurrencyUtils.formatAmount(pay.amountUsd, CurrencyCode.USD, numeralStyle), color = ProfitEmerald, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val lines = buildList {
                        add("نوع الطرف: ${pType.labelAr}")
                        add("--- الفواتير ---")
                        partyInvoices.forEach {
                            add("#${it.invoiceNumber} | ${CurrencyUtils.formatDateOnly(it.createdAt, numeralStyle)} | الإجمالي: ${CurrencyUtils.formatDualFromUsd(it.totalUsd, primaryCurrency, it.exchangeRateSnapshot, numeralStyle)} | المتبقي: ${CurrencyUtils.formatAmount(it.remainingUsd, CurrencyCode.USD, numeralStyle)}")
                        }
                        add("--- الدفعات ---")
                        partyPayments.forEach {
                            add("${CurrencyUtils.formatDateOnly(it.createdAt, numeralStyle)} | دفعة: ${CurrencyUtils.formatAmount(it.amountUsd, CurrencyCode.USD, numeralStyle)} | ${it.note}")
                        }
                    }
                    onExportPdf("كشف حساب: $pName", lines)
                }) {
                    Text("تصدير PDF")
                }
            },
            dismissButton = { TextButton(onClick = { statementParty = null }) { Text("إغلاق") } }
        )
    }
    if (showVoiceModal) {
        ContextualVoiceModal(
            voiceContext = VoiceScreenContext.PARTIES,
            state = state,
            onDismiss = { showVoiceModal = false },
            onConfirmAction = { action ->
                if (action is VoiceParsedAction.PartyAction) {
                    if (action.isCreate && action.name.isNotBlank()) {
                        voicePrefill = Triple(action.name, action.phone, action.address)
                        if (action.isSupplier && isAdmin) {
                            subTab = 2
                            editingSupplier = null
                            creatingSupplier = true
                        } else {
                            subTab = 0
                            editingCustomer = null
                            creatingCustomer = true
                        }
                    } else if (action.matchedCustomer != null) {
                        subTab = 0
                        searchQuery = action.matchedCustomer.name
                    } else if (action.matchedSupplier != null && canViewSuppliers) {
                        subTab = 2
                        searchQuery = action.matchedSupplier.name
                    } else if (action.searchQuery.isNotBlank()) {
                        searchQuery = action.searchQuery
                    }
                }
                showVoiceModal = false
            }
        )
    }
}

@Composable
private fun PartyEditorDialog(
    state: StoreDataState,
    title: String,
    initialName: String,
    initialPhone: String,
    initialAddress: String,
    initialNotes: String,
    initialCreditLimitUsd: Double,
    showCreditLimit: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String, Double) -> Unit
) {
    var name by remember { mutableStateOf(initialName) }
    var phone by remember { mutableStateOf(initialPhone) }
    var address by remember { mutableStateOf(initialAddress) }
    var notes by remember { mutableStateOf(initialNotes) }
    var creditLimitText by remember { mutableStateOf(if (initialCreditLimitUsd > 0) initialCreditLimitUsd.toString() else "") }
    var showVoiceModal by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, modifier = Modifier.weight(1f))
                ContextualVoiceMicButton(
                    onClick = { showVoiceModal = true },
                    contentDescription = "تعبئة البيانات بالصوت",
                    testTag = "party_editor_voice_mic_btn"
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("الاسم *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("رقم الهاتف") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("العنوان") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (showCreditLimit) {
                    OutlinedTextField(value = creditLimitText, onValueChange = { creditLimitText = it }, label = { Text("حد الائتمان الأقصى ($)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                }
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("ملاحظات") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name.trim(), phone.trim(), address.trim(), notes.trim(), creditLimitText.toDoubleOrNull() ?: 0.0) },
                enabled = name.isNotBlank()
            ) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )

    if (showVoiceModal) {
        ContextualVoiceModal(
            voiceContext = VoiceScreenContext.PARTIES,
            state = state,
            onDismiss = { showVoiceModal = false },
            onConfirmAction = { action ->
                if (action is VoiceParsedAction.PartyAction) {
                    if (action.name.isNotBlank()) name = action.name
                    if (action.phone.isNotBlank()) phone = action.phone
                    if (action.address.isNotBlank()) address = action.address
                }
                showVoiceModal = false
            }
        )
    }
}

@Composable
private fun RecordPaymentDialog(
    partyName: String,
    onDismiss: () -> Unit,
    onConfirm: (Double, CurrencyCode, String) -> Unit
) {
    var amountText by remember { mutableStateOf("") }
    var currency by remember { mutableStateOf(CurrencyCode.USD) }
    var note by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("تسجيل دفعة: $partyName") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CurrencyCode.entries.forEach { c ->
                        FilterChip(selected = currency == c, onClick = { currency = c }, label = { Text(c.code) })
                    }
                }
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("المبلغ المدفوع (${currency.symbolAr})") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("ملاحظة") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(amountText.toDoubleOrNull() ?: 0.0, currency, note.trim()) },
                enabled = (amountText.toDoubleOrNull() ?: 0.0) > 0.0
            ) { Text("اعتماد الدفعة") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}
