package com.example.ui.screens.more

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.local.StoreMemberEntity
import com.example.domain.model.CurrencyUtils
import com.example.domain.model.NumeralStyle
import com.example.ui.components.EmptyStateCard
import com.example.ui.theme.*
import com.example.ui.viewmodel.StoreDataState

@Composable
fun WorkersAndAuditScreen(
    state: StoreDataState,
    member: StoreMemberEntity,
    onCreateInvite: (String, (String) -> Unit) -> Unit,
    onRefreshMembers: () -> Unit,
    onUpdateWorker: (StoreMemberEntity) -> Unit,
    onRevokeWorker: (String) -> Unit,
    onSaveLocalEmployee: (
        existingId: String?,
        displayName: String,
        role: String,
        devicePrefix: String,
        rawPin: String?,
        active: Boolean,
        canCreateSale: Boolean,
        canViewCostPrice: Boolean,
        canViewProfit: Boolean,
        canEditPrices: Boolean,
        canDeleteInvoice: Boolean,
        canViewReports: Boolean
    ) -> Unit = { _, _, _, _, _, _, _, _, _, _, _, _ -> },
    onDeleteLocalEmployee: (String) -> Unit = {},
    onSwitchEmployee: (String, String, (Boolean, String?) -> Unit) -> Unit = { _, _, cb -> cb(true, null) }
) {
    val context = LocalContext.current
    val isAdmin = member.role == "admin"
    val numeralStyle = NumeralStyle.fromString(state.settings.numeralStyle)

    var subTab by remember { mutableIntStateOf(0) } // 0=Workers, 1=AuditLog
    var devicePrefix by remember { mutableStateOf("W1") }
    var generatedCode by remember { mutableStateOf<String?>(null) }
    var confirmRevokeWorker by remember { mutableStateOf<StoreMemberEntity?>(null) }
    var editingLocalEmployee by remember { mutableStateOf<StoreMemberEntity?>(null) }
    var showCreateLocalEmployeeDialog by remember { mutableStateOf(false) }
    var switchTargetEmployee by remember { mutableStateOf<StoreMemberEntity?>(null) }
    var switchPinError by remember { mutableStateOf<String?>(null) }
    var auditSearch by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        if (isAdmin && state.firebaseEnabled) onRefreshMembers()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        TabRow(selectedTabIndex = subTab) {
            Tab(selected = subTab == 0, onClick = { subTab = 0 }, text = { Text("الموظفون والصلاحيات") })
            Tab(selected = subTab == 1, onClick = { subTab = 1 }, text = { Text("سجل النشاط") })
        }

        if (subTab == 0) {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("الموظفون المحليون (يعمل 100% بدون إنترنت)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(
                                "أضف حسابات الموظفين وصلاحياتهم محلياً داخل SQLite على نفس الهاتف مع رمز PIN اختياري لكل موظف والتبديل الفوري بينهم.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(
                                onClick = {
                                    editingLocalEmployee = null
                                    showCreateLocalEmployeeDialog = true
                                },
                                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("add_local_employee_button")
                            ) {
                                Icon(Icons.Default.PersonAdd, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("إضافة موظف محلي جديد")
                            }
                        }
                    }
                }

                item {
                    ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("دعوة عامل على جهاز آخر (Firebase اختياري)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            if (!state.firebaseEnabled) {
                                Text(
                                    "الاتصال السحابي (Firebase) متوقف حالياً. فعّل Firebase من (إدارة الاتصال السحابي) لإصدار أكواد ربط أجهزة أخرى.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                Text(
                                    "1. العامل يربط حساب Google من شاشة الاتصال السحابي\n" +
                                        "2. أنشئ كود دعوة وأرسله له\n" +
                                        "3. فواتيره ومبيعاته تتزامن حسب إعداداتك",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = devicePrefix,
                                    onValueChange = { if (it.length <= 6) devicePrefix = it.uppercase() },
                                    label = { Text("بادئة فواتير الجهاز") },
                                    singleLine = true,
                                    enabled = state.firebaseEnabled,
                                    modifier = Modifier.weight(1f)
                                )
                                Button(
                                    onClick = {
                                        onCreateInvite(devicePrefix.ifBlank { "W1" }) { code ->
                                            generatedCode = code
                                        }
                                    },
                                    enabled = state.firebaseEnabled,
                                    modifier = Modifier.height(52.dp).testTag("create_invite_button")
                                ) {
                                    Icon(Icons.Default.Key, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("إنشاء كود")
                                }
                            }
                            generatedCode?.let { code ->
                                Surface(color = IndigoContainer, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column {
                                            Text("كود الدعوة الجاهز (استخدام واحد):", style = MaterialTheme.typography.labelSmall, color = OnIndigoContainer)
                                            Text(code, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = OnIndigoContainer)
                                        }
                                        FilledTonalButton(onClick = {
                                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(
                                                    Intent.EXTRA_TEXT,
                                                    "دعوة للانضمام إلى متجر خردوات المامو كـ عامل مبيعات.\nكود الدعوة: $code"
                                                )
                                            }
                                            context.startActivity(Intent.createChooser(shareIntent, "مشاركة كود الدعوة"))
                                        }) {
                                            Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("مشاركة")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    Surface(
                        color = ProfitEmeraldContainer,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Default.AdminPanelSettings, contentDescription = null, tint = OnProfitEmeraldContainer)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "${member.displayName} (الحساب النشط الآن)",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = OnProfitEmeraldContainer
                                )
                                Text(
                                    "${if (member.role == "admin") "المدير العام" else "موظف مبيعات"} • بادئة ${member.devicePrefix}" +
                                        if (member.email.isNotBlank()) " • ${member.email}" else " • محلي SQLite",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = OnProfitEmeraldContainer
                                )
                            }
                        }
                    }
                }

                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("جميع الحسابات المحلية والعمال (${state.members.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        if (state.firebaseEnabled) {
                            TextButton(onClick = onRefreshMembers) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("تحديث")
                            }
                        }
                    }
                }

                val otherMembers = state.members.filter { !it.isDefaultLocal }
                if (otherMembers.isEmpty()) {
                    item {
                        EmptyStateCard(
                            icon = Icons.Default.Group,
                            title = "لا يوجد موظفون إضافيون بعد",
                            subtitle = "اضغط على (إضافة موظف محلي جديد) لإضافة بائعين بصلاحيات مخصصة محلياً بدون إنترنت."
                        )
                    }
                } else {
                    items(otherMembers, key = { it.id }) { worker ->
                        val isCurrent = worker.id == member.id
                        ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            worker.displayName + if (isCurrent) " (نشط)" else "",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            "${if (worker.role == "admin") "مدير" else "موظف"} • بادئة ${worker.devicePrefix}" +
                                                (if (worker.localPinHash.isNotBlank()) " • محمي بـ PIN" else "") +
                                                (if (worker.email.isNotBlank()) " • ${worker.email}" else " • محلي"),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = worker.active,
                                        onCheckedChange = { checked -> onUpdateWorker(worker.copy(active = checked)) }
                                    )
                                }
                                HorizontalDivider()
                                PermissionToggle("إنشاء فواتير البيع", worker.canCreateSale) {
                                    onUpdateWorker(worker.copy(canCreateSale = it))
                                }
                                PermissionToggle("رؤية سعر الشراء والتكلفة", worker.canViewCostPrice) {
                                    onUpdateWorker(worker.copy(canViewCostPrice = it))
                                }
                                PermissionToggle("رؤية الأرباح", worker.canViewProfit) {
                                    onUpdateWorker(worker.copy(canViewProfit = it))
                                }
                                PermissionToggle("تعديل الأسعار", worker.canEditPrices) {
                                    onUpdateWorker(worker.copy(canEditPrices = it))
                                }
                                PermissionToggle("حذف/إلغاء فاتورة", worker.canDeleteInvoice) {
                                    onUpdateWorker(worker.copy(canDeleteInvoice = it))
                                }
                                PermissionToggle("رؤية التقارير", worker.canViewReports) {
                                    onUpdateWorker(worker.copy(canViewReports = it))
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (!isCurrent && worker.active) {
                                        FilledTonalButton(
                                            onClick = {
                                                if (worker.localPinHash.isBlank()) {
                                                    onSwitchEmployee(worker.id, "") { _, _ -> }
                                                } else {
                                                    switchPinError = null
                                                    switchTargetEmployee = worker
                                                }
                                            },
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(Icons.Default.SwitchAccount, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("تبديل")
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            editingLocalEmployee = worker
                                            showCreateLocalEmployeeDialog = true
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("تعديل")
                                    }
                                }

                                TextButton(
                                    onClick = { confirmRevokeWorker = worker },
                                    modifier = Modifier.align(Alignment.End)
                                ) {
                                    Icon(Icons.Default.DeleteForever, contentDescription = null, tint = LossCrimson, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("حذف الموظف نهائياً", color = LossCrimson)
                                }
                            }
                        }
                    }
                }
            }
        } else {
            val q = auditSearch.trim().lowercase()
            val logs = state.auditLogs.filter {
                q.isEmpty() || it.actorName.lowercase().contains(q) || it.summary.lowercase().contains(q) || it.actionType.lowercase().contains(q)
            }
            Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = auditSearch,
                    onValueChange = { auditSearch = it },
                    placeholder = { Text("بحث في سجل المراقبة (اسم العامل أو العملية)...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                if (logs.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        EmptyStateCard(Icons.Default.History, "سجل النشاط فارغ", "كل الفواتير والتعديلات تُسجَّل هنا بالوقت واسم الجهاز.")
                    }
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(logs, key = { it.id }) { log ->
                            ElevatedCard(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(log.actorName, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                                        Text(
                                            CurrencyUtils.formatDateTime(log.createdAt, numeralStyle),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(log.summary, style = MaterialTheme.typography.bodySmall)
                                    Text(
                                        "${log.actionType} • الجهاز: ${log.deviceModel}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateLocalEmployeeDialog) {
        LocalEmployeeEditorDialog(
            existing = editingLocalEmployee,
            onDismiss = {
                showCreateLocalEmployeeDialog = false
                editingLocalEmployee = null
            },
            onSave = { name, role, prefix, pin, active, sale, cost, profit, editPrices, delInv, reports ->
                onSaveLocalEmployee(
                    editingLocalEmployee?.id,
                    name,
                    role,
                    prefix,
                    pin,
                    active,
                    sale,
                    cost,
                    profit,
                    editPrices,
                    delInv,
                    reports
                )
                showCreateLocalEmployeeDialog = false
                editingLocalEmployee = null
            }
        )
    }

    switchTargetEmployee?.let { target ->
        var pinInput by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { switchTargetEmployee = null },
            title = { Text("التبديل إلى ${target.displayName}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("أدخل رمز PIN الخاص بهذا الموظف:", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = { if (it.length <= 6) pinInput = it },
                        label = { Text("رمز PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    switchPinError?.let { err ->
                        Text(err, color = LossCrimson, style = MaterialTheme.typography.labelSmall)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    onSwitchEmployee(target.id, pinInput) { ok, err ->
                        if (ok) switchTargetEmployee = null
                        else switchPinError = err ?: "رمز غير صحيح"
                    }
                }) { Text("دخول") }
            },
            dismissButton = {
                TextButton(onClick = { switchTargetEmployee = null }) { Text("إلغاء") }
            }
        )
    }

    confirmRevokeWorker?.let { w ->
        AlertDialog(
            onDismissRequest = { confirmRevokeWorker = null },
            title = { Text("تأكيد حذف الموظف") },
            text = { Text("هل تريد إيقاف وحذف (${w.displayName})؟") },
            confirmButton = {
                Button(
                    onClick = {
                        if (w.id.startsWith("emp_") || !state.firebaseEnabled || w.email.isBlank()) {
                            onDeleteLocalEmployee(w.id)
                        } else {
                            onRevokeWorker(w.id)
                        }
                        confirmRevokeWorker = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = LossCrimson)
                ) { Text("حذف وإيقاف") }
            },
            dismissButton = { TextButton(onClick = { confirmRevokeWorker = null }) { Text("إلغاء") } }
        )
    }
}

@Composable
private fun LocalEmployeeEditorDialog(
    existing: StoreMemberEntity?,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String?, Boolean, Boolean, Boolean, Boolean, Boolean, Boolean, Boolean) -> Unit
) {
    var displayName by remember { mutableStateOf(existing?.displayName.orEmpty()) }
    var role by remember { mutableStateOf(existing?.role ?: "worker") }
    var devicePrefix by remember { mutableStateOf(existing?.devicePrefix ?: "W1") }
    var rawPin by remember { mutableStateOf("") }
    var clearPin by remember { mutableStateOf(false) }
    var active by remember { mutableStateOf(existing?.active ?: true) }
    var canCreateSale by remember { mutableStateOf(existing?.canCreateSale ?: true) }
    var canViewCost by remember { mutableStateOf(existing?.canViewCostPrice ?: false) }
    var canViewProfit by remember { mutableStateOf(existing?.canViewProfit ?: false) }
    var canEditPrices by remember { mutableStateOf(existing?.canEditPrices ?: false) }
    var canDeleteInvoice by remember { mutableStateOf(existing?.canDeleteInvoice ?: false) }
    var canViewReports by remember { mutableStateOf(existing?.canViewReports ?: false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "إضافة موظف محلي" else "تعديل: ${existing.displayName}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text("اسم الموظف *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = role == "worker", onClick = { role = "worker" }, label = { Text("موظف") })
                    FilterChip(selected = role == "admin", onClick = { role = "admin" }, label = { Text("مدير") })
                    OutlinedTextField(
                        value = devicePrefix,
                        onValueChange = { if (it.length <= 5) devicePrefix = it.uppercase() },
                        label = { Text("بادئة") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = rawPin,
                    onValueChange = { if (it.length <= 6) rawPin = it },
                    label = { Text(if (existing == null) "رمز PIN محلي (اختياري)" else "تغيير PIN (اتركه فارغاً للإبقاء)") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (existing?.localPinHash?.isNotBlank() == true) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = clearPin, onCheckedChange = { clearPin = it })
                        Text("إلغاء حماية PIN", style = MaterialTheme.typography.bodySmall)
                    }
                }
                PermissionToggle("حساب نشط", active) { active = it }
                PermissionToggle("إنشاء فواتير البيع", canCreateSale) { canCreateSale = it }
                PermissionToggle("رؤية التكلفة", canViewCost) { canViewCost = it }
                PermissionToggle("رؤية الأرباح", canViewProfit) { canViewProfit = it }
                PermissionToggle("تعديل الأسعار", canEditPrices) { canEditPrices = it }
                PermissionToggle("حذف فاتورة", canDeleteInvoice) { canDeleteInvoice = it }
                PermissionToggle("رؤية التقارير", canViewReports) { canViewReports = it }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val pinToPass = when {
                        clearPin -> ""
                        rawPin.isNotBlank() -> rawPin
                        existing == null -> ""
                        else -> null
                    }
                    onSave(
                        displayName.trim(),
                        role,
                        devicePrefix.trim().ifBlank { "W1" },
                        pinToPass,
                        active,
                        canCreateSale,
                        canViewCost,
                        canViewProfit,
                        canEditPrices,
                        canDeleteInvoice,
                        canViewReports
                    )
                },
                enabled = displayName.isNotBlank()
            ) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

@Composable
private fun PermissionToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
