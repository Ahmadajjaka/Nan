package com.example.ui.screens.more

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.local.StoreMemberEntity
import com.example.data.local.StoreSettingsEntity
import com.example.data.preferences.PrinterConfig
import com.example.data.remote.CompressedSnapshotSummary
import com.example.data.remote.FirestoreConnectionStatus
import com.example.domain.model.*
import com.example.ui.components.JsonImportPreviewDialog
import com.example.ui.components.paletteSwatchColors
import com.example.ui.theme.*
import com.example.ui.viewmodel.CompressedSnapshotPreview
import com.example.ui.viewmodel.StoreDataState
import com.example.utils.JsonBackupPreview
import com.example.utils.JsonImportMode
import com.example.utils.StorageStats

@Composable
fun SettingsAndStorageScreen(
    state: StoreDataState,
    member: StoreMemberEntity,
    storageStats: StorageStats?,
    firestorePersistenceEnabled: Boolean = true,
    firestoreConnectionStatus: FirestoreConnectionStatus = FirestoreConnectionStatus.Idle,
    compressedSnapshots: List<CompressedSnapshotSummary> = emptyList(),
    isFirebaseCompressedBusy: Boolean = false,
    isVerifyingFirebaseUploads: Boolean = false,
    lastFirebaseVerifyAt: Long? = null,
    firebaseConsoleCollectionUrl: String = "",
    snapshotConsoleUrlProvider: (String?) -> String = { firebaseConsoleCollectionUrl },
    previewCompressedSnapshot: CompressedSnapshotPreview? = null,
    jsonBackupPreview: JsonBackupPreview? = null,
    isJsonBackupBusy: Boolean = false,
    isResettingData: Boolean = false,
    pairedBluetoothPrintersProvider: () -> List<Pair<String, String>>,
    onSaveSettings: (StoreSettingsEntity) -> Unit,
    onUpdatePrinterConfig: (PrinterConfig) -> Unit,
    onTestThermalPrint: () -> Unit,
    onSetThemePalette: (AppThemePalette) -> Unit,
    onSetPinLock: (String?) -> Unit,
    onSetBiometric: (Boolean) -> Unit,
    onSyncNow: () -> Unit,
    onTestFirestoreConnection: () -> Unit = {},
    onCompressAndUploadToFirebase: () -> Unit = {},
    onUploadTextOnlyFileToFirebase: (Uri) -> Unit = {},
    onLoadCompressedSnapshots: () -> Unit = {},
    onVerifyCompressedUploads: () -> Unit = {},
    onPreviewCompressedSnapshot: (String) -> Unit = {},
    onDismissPreviewSnapshot: () -> Unit = {},
    onShareCompressedSnapshot: (String) -> Unit = {},
    onConfirmJsonImport: (JsonImportMode) -> Unit = {},
    onDismissJsonPreview: () -> Unit = {},
    onResetAllStoreData: (Boolean) -> Unit = {},
    onOpenCloudBackup: () -> Unit = {},
    onOpenLocalBackup: () -> Unit = {},
    onOpenRestoreDatabase: () -> Unit = {},
    onOpenCloudControl: () -> Unit = {},
    onOpenSecuritySettings: () -> Unit = {},
    cloudGoogleAccountEmail: String? = null,
    onShareBackup: () -> Unit,
    onExportBackupUri: (Uri) -> Unit,
    onRestoreBackupUri: (Uri) -> Unit,
    onCompressAndClean: () -> Unit,
    onRefreshStorageStats: () -> Unit,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val isAdmin = member.role == "admin"
    val numeralStyle = NumeralStyle.fromString(state.settings.numeralStyle)

    fun openExternalUrl(url: String) {
        if (url.isBlank()) return
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onFailure {
            Toast.makeText(context, "تعذّر فتح المتصفح؛ تم نسخ الرابط للحافظة", Toast.LENGTH_SHORT).show()
            clipboard.setText(AnnotatedString(url))
        }
    }

    var storeName by remember(state.settings.storeName) { mutableStateOf(state.settings.storeName) }
    var ownerName by remember(state.settings.ownerName) { mutableStateOf(state.settings.ownerName) }
    var phone by remember(state.settings.phone) { mutableStateOf(state.settings.phone) }
    var address by remember(state.settings.address) { mutableStateOf(state.settings.address) }
    var footer by remember(state.settings.receiptFooter) { mutableStateOf(state.settings.receiptFooter) }
    var primaryCurrency by remember(state.settings.primaryCurrency) { mutableStateOf(CurrencyCode.fromString(state.settings.primaryCurrency)) }
    var chosenNumeralStyle by remember(state.settings.numeralStyle) { mutableStateOf(NumeralStyle.fromString(state.settings.numeralStyle)) }
    var profitMode by remember(state.settings.profitPercentMode) { mutableStateOf(ProfitPercentMode.fromString(state.settings.profitPercentMode)) }
    var archiveDaysText by remember(state.settings.archiveAfterDays) { mutableStateOf(state.settings.archiveAfterDays.toString()) }

    var printerMode by remember(state.printerConfig.mode) { mutableStateOf(state.printerConfig.mode) }
    var paperWidth by remember(state.printerConfig.paperWidthMm) { mutableIntStateOf(state.printerConfig.paperWidthMm) }
    var wifiIp by remember(state.printerConfig.wifiIp) { mutableStateOf(state.printerConfig.wifiIp) }
    var wifiPortText by remember(state.printerConfig.wifiPort) { mutableStateOf(state.printerConfig.wifiPort.toString()) }
    var btAddress by remember(state.printerConfig.bluetoothAddress) { mutableStateOf(state.printerConfig.bluetoothAddress) }
    var btName by remember(state.printerConfig.bluetoothName) { mutableStateOf(state.printerConfig.bluetoothName) }
    var btDevices by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }

    var showPinDialog by remember { mutableStateOf(false) }
    var showResetConfirmDialog by remember { mutableStateOf(false) }
    var resetConfirmPhrase by remember { mutableStateOf("") }
    var resetClearLocalFiles by remember { mutableStateOf(true) }

    val btPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            btDevices = pairedBluetoothPrintersProvider()
        }
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) onExportBackupUri(uri)
    }

    val restoreBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onRestoreBackupUri(uri)
    }

    val uploadTextFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onUploadTextOnlyFileToFirebase(uri)
    }

    LaunchedEffect(Unit) {
        onRefreshStorageStats()
        if (isAdmin) {
            onLoadCompressedSnapshots()
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (isAdmin) {
            item {
                ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("إعدادات المتجر والعملة", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        OutlinedTextField(value = storeName, onValueChange = { storeName = it }, label = { Text("اسم المتجر") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = ownerName, onValueChange = { ownerName = it }, label = { Text("اسم المدير") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("هاتف المتجر") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("العنوان") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = footer, onValueChange = { footer = it }, label = { Text("تذييل الفاتورة") }, singleLine = true, modifier = Modifier.fillMaxWidth())

                        Text("العملة الرئيسية للعرض", style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CurrencyCode.entries.forEach { c ->
                                FilterChip(selected = primaryCurrency == c, onClick = { primaryCurrency = c }, label = { Text("${c.code} (${c.symbolAr})") })
                            }
                        }

                        Text("نمط الأرقام", style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = chosenNumeralStyle == NumeralStyle.LATIN, onClick = { chosenNumeralStyle = NumeralStyle.LATIN }, label = { Text("إنكليزية (1,250)") })
                            FilterChip(selected = chosenNumeralStyle == NumeralStyle.ARABIC, onClick = { chosenNumeralStyle = NumeralStyle.ARABIC }, label = { Text("عربية (١٬٢٥٠)") })
                        }

                        Text("طريقة حساب نسبة الربح", style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = profitMode == ProfitPercentMode.MARKUP_ON_COST, onClick = { profitMode = ProfitPercentMode.MARKUP_ON_COST }, label = { Text("على التكلفة") })
                            FilterChip(selected = profitMode == ProfitPercentMode.MARGIN_ON_SALE, onClick = { profitMode = ProfitPercentMode.MARGIN_ON_SALE }, label = { Text("من سعر البيع") })
                        }

                        OutlinedTextField(
                            value = archiveDaysText,
                            onValueChange = { archiveDaysText = it },
                            label = { Text("أرشفة الفواتير الأقدم من (يوم)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Button(
                            onClick = {
                                onSaveSettings(
                                    state.settings.copy(
                                        storeName = storeName.trim().ifBlank { "متجر خردوات المامو" },
                                        ownerName = ownerName.trim().ifBlank { "أحمد نوار المامو" },
                                        phone = phone.trim(),
                                        address = address.trim(),
                                        receiptFooter = footer.trim(),
                                        primaryCurrency = primaryCurrency.name,
                                        numeralStyle = chosenNumeralStyle.name,
                                        profitPercentMode = profitMode.name,
                                        archiveAfterDays = (archiveDaysText.toIntOrNull() ?: 180).coerceIn(30, 3650)
                                    )
                                )
                            },
                            modifier = Modifier.fillMaxWidth().testTag("save_settings_button")
                        ) {
                            Text("حفظ إعدادات المتجر")
                        }
                    }
                }
            }
        }

        // Printer Settings
        item {
            ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("إعدادات الطباعة (حراري ESC/POS و A4)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            "A4_PDF" to "A4 عادية / PDF",
                            "THERMAL_WIFI" to "حرارية WiFi",
                            "THERMAL_BT" to "حرارية بلوتوث",
                            "THERMAL_USB" to "حرارية USB"
                        ).forEach { (modeKey, label) ->
                            item {
                                FilterChip(selected = printerMode == modeKey, onClick = { printerMode = modeKey }, label = { Text(label) })
                            }
                        }
                    }

                    if (printerMode != "A4_PDF") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = paperWidth == 58, onClick = { paperWidth = 58 }, label = { Text("ورق 58mm") })
                            FilterChip(selected = paperWidth == 80, onClick = { paperWidth = 80 }, label = { Text("ورق 80mm") })
                        }
                    }

                    if (printerMode == "THERMAL_WIFI") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(value = wifiIp, onValueChange = { wifiIp = it }, label = { Text("عنوان IP") }, singleLine = true, modifier = Modifier.weight(2f))
                            OutlinedTextField(value = wifiPortText, onValueChange = { wifiPortText = it }, label = { Text("المنفذ") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.weight(1f))
                        }
                    }

                    if (printerMode == "THERMAL_BT") {
                        Text(
                            if (btName.isNotBlank()) "الطابعة المختارة: $btName ($btAddress)" else "لم يتم اختيار طابعة بلوتوث بعد",
                            style = MaterialTheme.typography.bodySmall
                        )
                        OutlinedButton(
                            onClick = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                                    ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
                                ) {
                                    btPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                                } else {
                                    btDevices = pairedBluetoothPrintersProvider()
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.BluetoothSearching, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("جلب طابعات البلوتوث المقترنة")
                        }
                        if (btDevices.isNotEmpty()) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(btDevices) { (name, addr) ->
                                    FilterChip(
                                        selected = btAddress == addr,
                                        onClick = { btName = name; btAddress = addr },
                                        label = { Text(name) }
                                    )
                                }
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                onUpdatePrinterConfig(
                                    PrinterConfig(
                                        mode = printerMode,
                                        paperWidthMm = paperWidth,
                                        wifiIp = wifiIp.trim(),
                                        wifiPort = wifiPortText.toIntOrNull() ?: 9100,
                                        bluetoothAddress = btAddress,
                                        bluetoothName = btName
                                    )
                                )
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("حفظ الطابعة") }

                        if (printerMode != "A4_PDF") {
                            OutlinedButton(onClick = onTestThermalPrint, modifier = Modifier.weight(1f)) {
                                Text("اختبار طباعة")
                            }
                        }
                    }
                }
            }
        }

        // Theme & Security
        item {
            ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("نظام السمات والألوان والأمان", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "اختر السمة المناسبة للعمل النهاري أو الليلي مع تباين ألوان متناسق:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(AppThemePalette.entries) { palette ->
                            val selected = state.themePalette == palette
                            val (headerColor, bgColor, accentColor) = paletteSwatchColors(palette)
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (selected) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                border = BorderStroke(
                                    width = if (selected) 2.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                                ),
                                modifier = Modifier
                                    .width(156.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onSetThemePalette(palette) }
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
                                        Box(
                                            modifier = Modifier
                                                .size(30.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(bgColor)
                                                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(11.dp)
                                                    .background(headerColor)
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .size(10.dp)
                                                    .clip(CircleShape)
                                                    .background(accentColor)
                                                    .align(Alignment.BottomEnd)
                                            )
                                        }
                                        if (selected) {
                                            Icon(
                                                imageVector = Icons.Default.CheckCircle,
                                                contentDescription = "مختارة",
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = palette.labelAr,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column {
                            Text("قفل التطبيق برمز PIN", fontWeight = FontWeight.SemiBold)
                            Text(if (state.hasPinLock) "مفعّل" else "غير مفعّل", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (state.hasPinLock) {
                                TextButton(onClick = { onSetPinLock(null) }) { Text("إلغاء", color = LossCrimson) }
                            }
                            FilledTonalButton(onClick = { showPinDialog = true }) {
                                Text(if (state.hasPinLock) "تغيير الرمز" else "تعيين PIN")
                            }
                        }
                    }
                    if (state.hasPinLock) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("فتح القفل بالبصمة")
                            Switch(checked = state.biometricEnabled, onCheckedChange = onSetBiometric)
                        }
                    }
                    if (isAdmin) {
                        FilledTonalButton(
                            onClick = onOpenSecuritySettings,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("settings_open_security_button")
                        ) {
                            Icon(Icons.Default.Security, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("إعدادات الأمان والمصادقة بالبصمة")
                        }
                    }
                }
            }
        }

        // Backup & Sync (Local SQLite SAF mandatory + Firebase optional)
        item {
            ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "النسخ الاحتياطي المحلي (SQLite) وإدارة السحابة",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Button(
                        onClick = onOpenLocalBackup,
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("settings_open_local_backup_button")
                    ) {
                        Icon(Icons.Default.Backup, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("إعداد النسخ الاحتياطي المحلي (SAF)")
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = onOpenRestoreDatabase,
                            modifier = Modifier.weight(1f).height(48.dp).testTag("settings_open_restore_db_button")
                        ) {
                            Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("استعادة قاعدة البيانات")
                        }
                        OutlinedButton(
                            onClick = onOpenCloudControl,
                            modifier = Modifier.weight(1f).height(48.dp).testTag("settings_open_cloud_control_button")
                        ) {
                            Icon(Icons.Default.CloudQueue, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("إدارة الاتصال السحابي")
                        }
                    }

                    HorizontalDivider()

                    Text(
                        if (isAdmin) "المزامنة السحابية والنسخ (Firebase اختياري)" else "المزامنة السحابية (Firebase اختياري)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Surface(
                        color = if (state.firebaseEnabled && firestorePersistenceEnabled) ProfitEmerald.copy(alpha = 0.12f)
                        else MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.OfflinePin,
                                contentDescription = "حالة الاتصال",
                                tint = if (state.firebaseEnabled) ProfitEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = if (!state.firebaseEnabled) {
                                    "Firebase معطّل حالياً — التطبيق يعمل محلياً 100% عبر SQLite"
                                } else if (firestorePersistenceEnabled) {
                                    "Firebase مفعّل + وضع المزامنة بدون إنترنت (Persistence)"
                                } else {
                                    "وضع المزامنة بدون إنترنت: قيد التهيئة"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    Text(
                        "آخر مزامنة: ${if (state.lastSyncAt > 0) CurrencyUtils.formatDateTime(state.lastSyncAt, numeralStyle) else "لم تتم بعد"}" +
                            if (isAdmin) "\nآخر نسخة احتياطية: ${if (state.lastBackupAt > 0) CurrencyUtils.formatDateTime(state.lastBackupAt, numeralStyle) else "لم تتم بعد"}" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(onClick = onSyncNow, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.CloudSync, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("مزامنة (${state.pendingSyncCount})")
                        }
                        OutlinedButton(
                            onClick = onTestFirestoreConnection,
                            enabled = firestoreConnectionStatus !is FirestoreConnectionStatus.Checking,
                            modifier = Modifier.weight(1f).testTag("test_firestore_connection_button")
                        ) {
                            if (firestoreConnectionStatus is FirestoreConnectionStatus.Checking) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Default.NetworkCheck, contentDescription = null)
                            }
                            Spacer(Modifier.width(6.dp))
                            Text("اختبار Firebase")
                        }
                    }

                    if (firestoreConnectionStatus !is FirestoreConnectionStatus.Idle) {
                        val (bgTint, accentColor, statusText) = when (firestoreConnectionStatus) {
                            is FirestoreConnectionStatus.Checking -> Triple(
                                MaterialTheme.colorScheme.surfaceVariant,
                                MaterialTheme.colorScheme.primary,
                                "جاري الاتصال بخادم Firestore للتحقق الفعلي..."
                            )
                            is FirestoreConnectionStatus.Connected -> Triple(
                                ProfitEmerald.copy(alpha = 0.12f),
                                ProfitEmerald,
                                "${firestoreConnectionStatus.message}\nالقاعدة: ${firestoreConnectionStatus.databaseId}"
                            )
                            is FirestoreConnectionStatus.OfflineCached -> Triple(
                                SafetyOrange.copy(alpha = 0.14f),
                                SafetyOrange,
                                firestoreConnectionStatus.message
                            )
                            is FirestoreConnectionStatus.Error -> Triple(
                                LossCrimson.copy(alpha = 0.12f),
                                LossCrimson,
                                firestoreConnectionStatus.message
                            )
                            FirestoreConnectionStatus.Idle -> Triple(
                                MaterialTheme.colorScheme.surfaceVariant,
                                MaterialTheme.colorScheme.onSurface,
                                ""
                            )
                        }
                        Surface(
                            color = bgTint,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, accentColor.copy(alpha = 0.4f))
                        ) {
                            Text(
                                text = statusText,
                                style = MaterialTheme.typography.bodySmall,
                                color = accentColor,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.fillMaxWidth().padding(10.dp).testTag("firestore_connection_status_text")
                            )
                        }
                    }

                    if (isAdmin) {
                        Button(
                            onClick = onOpenCloudBackup,
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                            modifier = Modifier.fillMaxWidth().testTag("open_google_drive_backup_button")
                        ) {
                            Icon(Icons.Default.CloudUpload, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("إدارة Google Drive Backup المشفّر")
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = { exportBackupLauncher.launch("almamo_database_${CurrencyUtils.todayDateKey()}.json") },
                                enabled = !isJsonBackupBusy,
                                modifier = Modifier.weight(1f).height(48.dp).testTag("settings_export_json_button")
                            ) {
                                Text("تصدير JSON للجهاز")
                            }
                            OutlinedButton(
                                onClick = { restoreBackupLauncher.launch(arrayOf("application/json", "*/*")) },
                                enabled = !isJsonBackupBusy,
                                modifier = Modifier.weight(1f).height(48.dp).testTag("settings_import_json_button")
                            ) {
                                Text("استيراد JSON")
                            }
                        }
                        FilledTonalButton(onClick = onShareBackup, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.Share, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("مشاركة نسخة محلية سريعة")
                        }
                    }
                }
            }
        }

        // Data Compression in Firebase & Text-Only Uploads (No Images or PDFs)
        item {
            ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("ضغط البيانات في Firebase والملفات النصية فقط", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    storageStats?.let { st ->
                        StorageRow("قاعدة البيانات المحلية", formatKbMb(st.localDbBytes))
                        StorageRow("ملفات فواتير PDF", formatKbMb(st.invoicesPdfBytes))
                        StorageRow("الأرشيف المضغوط (GZIP)", formatKbMb(st.archivesBytes))
                        StorageRow("النسخ الاحتياطية", formatKbMb(st.backupsBytes))
                        StorageRow("عدد الفواتير / الأصناف", "${st.invoiceCount} فاتورة • ${st.productCount} صنف")
                    }
                    if (isAdmin) {
                        Text(
                            "يتم ضغط البيانات بـ GZIP قبل رفعها لـ Firebase. يُسمح بالملفات النصية فقط (.txt, .json, .csv, .log, .md, .xml) ويُمنع رفع الصور أو PDF.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = onCompressAndUploadToFirebase,
                            enabled = !isFirebaseCompressedBusy,
                            modifier = Modifier.fillMaxWidth().testTag("firebase_compress_upload_button")
                        ) {
                            Icon(Icons.Default.Compress, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(if (isFirebaseCompressedBusy) "جاري الضغط والرفع..." else "ضغط بيانات المتجر ورفعها إلى Firebase")
                        }
                        OutlinedButton(
                            onClick = {
                                uploadTextFileLauncher.launch(
                                    arrayOf("text/plain", "application/json", "text/csv", "text/*")
                                )
                            },
                            enabled = !isFirebaseCompressedBusy,
                            modifier = Modifier.fillMaxWidth().testTag("firebase_upload_text_file_button")
                        ) {
                            Icon(Icons.Default.Description, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("رفع ملف نصي فقط إلى Firebase (مضغوط)")
                        }
                        FilledTonalButton(
                            onClick = onCompressAndClean,
                            modifier = Modifier.fillMaxWidth().testTag("compress_data_button")
                        ) {
                            Icon(Icons.Default.Inventory, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("ضغط وأرشفة الفواتير القديمة محلياً")
                        }

                        if (firebaseConsoleCollectionUrl.isNotBlank()) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.38f),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.VerifiedUser,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            "التأكد من رفع الملفات ومشاهدتها في Firebase",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Text(
                                        text = firebaseConsoleCollectionUrl,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    lastFirebaseVerifyAt?.let { verifiedAt ->
                                        Text(
                                            text = "آخر فحص فعلي من خادم Firebase: ${CurrencyUtils.formatDateTime(verifiedAt, numeralStyle)} (${compressedSnapshots.size} ملفات)",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ProfitEmerald,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Button(
                                            onClick = onVerifyCompressedUploads,
                                            enabled = !isVerifyingFirebaseUploads,
                                            modifier = Modifier.weight(1f).testTag("verify_firebase_uploads_button")
                                        ) {
                                            if (isVerifyingFirebaseUploads) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(16.dp),
                                                    strokeWidth = 2.dp,
                                                    color = MaterialTheme.colorScheme.onPrimary
                                                )
                                            } else {
                                                Icon(Icons.Default.FactCheck, contentDescription = null, modifier = Modifier.size(16.dp))
                                            }
                                            Spacer(Modifier.width(6.dp))
                                            Text("تأكد من الخادم")
                                        }
                                        OutlinedButton(
                                            onClick = { openExternalUrl(firebaseConsoleCollectionUrl) },
                                            modifier = Modifier.weight(1f).testTag("open_firebase_console_link_button")
                                        ) {
                                            Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("فتح الرابط")
                                        }
                                    }
                                    TextButton(
                                        onClick = {
                                            clipboard.setText(AnnotatedString(firebaseConsoleCollectionUrl))
                                            Toast.makeText(context, "تم نسخ رابط Firebase Console", Toast.LENGTH_SHORT).show()
                                        },
                                        modifier = Modifier.align(Alignment.End).testTag("copy_firebase_console_link_button")
                                    ) {
                                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("نسخ رابط المشاهدة المباشر")
                                    }
                                }
                            }
                        }

                        if (compressedSnapshots.isNotEmpty()) {
                            HorizontalDivider()
                            Text(
                                "اللقطات والملفات النصية المرفوعة في Firebase (${compressedSnapshots.size}):",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                            compressedSnapshots.take(8).forEach { snap ->
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth().padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Text(
                                                        snap.fileName,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        fontWeight = FontWeight.Bold,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f, fill = false)
                                                    )
                                                    Surface(
                                                        color = if (snap.verifiedFromServer) ProfitEmerald.copy(alpha = 0.16f)
                                                        else SafetyOrange.copy(alpha = 0.16f),
                                                        shape = RoundedCornerShape(6.dp)
                                                    ) {
                                                        Text(
                                                            text = if (snap.verifiedFromServer) "مؤكد على Firebase" else "محلي",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = if (snap.verifiedFromServer) ProfitEmerald else SafetyOrange,
                                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                        )
                                                    }
                                                }
                                                Text(
                                                    "أصلي: ${formatKbMb(snap.rawBytes)} -> مضغوط: ${formatKbMb(snap.compressedBytes)} (توفير ${snap.compressionRatioPercent}%)",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                IconButton(onClick = { onPreviewCompressedSnapshot(snap.id) }) {
                                                    Icon(Icons.Default.Visibility, contentDescription = "معاينة محتوى الملف")
                                                }
                                                IconButton(onClick = { openExternalUrl(snapshotConsoleUrlProvider(snap.id)) }) {
                                                    Icon(Icons.Default.OpenInNew, contentDescription = "مشاهدة في Firebase Console")
                                                }
                                                IconButton(onClick = { onShareCompressedSnapshot(snap.id) }) {
                                                    Icon(Icons.Default.Download, contentDescription = "تصدير النص")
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

        // Danger Zone: Full Store Data Reset (Admin-only)
        if (isAdmin) {
            item {
                ElevatedCard(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = LossCrimson.copy(alpha = 0.06f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, LossCrimson.copy(alpha = 0.35f), RoundedCornerShape(18.dp))
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.DeleteForever, contentDescription = null, tint = LossCrimson)
                            Text("تصفير بيانات المتجر", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = LossCrimson)
                        }
                        Text(
                            "حذف جميع الأصناف، الفواتير، الديون، الزبائن، الموردين، والمصاريف محلياً وفي Firebase للبدء من الصفر (مع الإبقاء على الحسابات وصلاحيات العمال).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = {
                                resetConfirmPhrase = ""
                                resetClearLocalFiles = true
                                showResetConfirmDialog = true
                            },
                            enabled = !isResettingData,
                            colors = ButtonDefaults.buttonColors(containerColor = LossCrimson),
                            modifier = Modifier.fillMaxWidth().testTag("reset_store_data_button")
                        ) {
                            Icon(Icons.Default.RestartAlt, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(if (isResettingData) "جاري تصفير البيانات..." else "تصفير جميع بيانات المتجر")
                        }
                    }
                }
            }
        }

        item {
            ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("الحساب المحلي والسحابي", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "الحساب المحلي النشط: ${member.displayName} (${if (isAdmin) "مدير" else "موظف"})",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        "حساب Google السحابي: ${cloudGoogleAccountEmail?.ifBlank { null } ?: "غير مرتبط (العمل محلي 100%)"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!cloudGoogleAccountEmail.isNullOrBlank()) {
                        OutlinedButton(
                            onClick = onSignOut,
                            modifier = Modifier.fillMaxWidth().testTag("sign_out_button")
                        ) {
                            Icon(Icons.Default.Logout, contentDescription = null, tint = LossCrimson)
                            Spacer(Modifier.width(8.dp))
                            Text("فصل حساب Google السحابي (العمل المحلي مستمر)", color = LossCrimson)
                        }
                    }
                }
            }
        }
    }

    if (showPinDialog) {
        var newPin by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showPinDialog = false },
            title = { Text("تعيين رمز قفل (PIN)") },
            text = {
                OutlinedTextField(
                    value = newPin,
                    onValueChange = { if (it.length <= 6) newPin = it },
                    label = { Text("أدخل 4 إلى 6 أرقام") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSetPinLock(newPin)
                        showPinDialog = false
                    },
                    enabled = newPin.length >= 4
                ) { Text("حفظ الرمز") }
            },
            dismissButton = { TextButton(onClick = { showPinDialog = false }) { Text("إغلاق") } }
        )
    }

    if (showResetConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showResetConfirmDialog = false },
            icon = { Icon(Icons.Default.Warning, contentDescription = null, tint = LossCrimson) },
            title = { Text("تأكيد تصفير جميع البيانات", color = LossCrimson, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "سيتم مسح جميع المنتجات (${state.products.size}) والفواتير (${state.invoices.size}) والتصنيفات والديون والزبائن والمصاريف وحسابات العمال محلياً نهائياً.\n" +
                            "سيتم الإبقاء على حساب المدير وإعدادات المتجر الأساسية دون حذف النسخ السحابية في Google Drive.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { resetClearLocalFiles = !resetClearLocalFiles }
                    ) {
                        Checkbox(checked = resetClearLocalFiles, onCheckedChange = { resetClearLocalFiles = it })
                        Text("حذف ملفات PDF والأرشيف المحلي أيضاً", style = MaterialTheme.typography.bodySmall)
                    }
                    OutlinedTextField(
                        value = resetConfirmPhrase,
                        onValueChange = { resetConfirmPhrase = it },
                        label = { Text("اكتب كلمة (تصفير) للتأكيد") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("reset_confirm_phrase_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showResetConfirmDialog = false
                        onResetAllStoreData(resetClearLocalFiles)
                    },
                    enabled = resetConfirmPhrase.trim() == "تصفير",
                    colors = ButtonDefaults.buttonColors(containerColor = LossCrimson),
                    modifier = Modifier.testTag("confirm_reset_store_data_button")
                ) {
                    Text("تأكيد التصفير النهائي")
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirmDialog = false }) { Text("إلغاء") }
            }
        )
    }

    previewCompressedSnapshot?.let { preview ->
        AlertDialog(
            onDismissRequest = onDismissPreviewSnapshot,
            title = { Text("مشاهدة الملف: ${preview.fileName}", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (preview.checksumSha256.isNotBlank()) {
                        Text(
                            text = "SHA-256: ${preview.checksumSha256.take(24)}...",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 320.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                                .padding(10.dp)
                        ) {
                            Text(
                                text = preview.content.take(8000) +
                                    if (preview.content.length > 8000) "\n\n... (تم عرض أول 8000 حرف، استخدم تصدير النص للملف الكامل)" else "",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { openExternalUrl(preview.consoleUrl) }) {
                        Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("فتح في Firebase")
                    }
                    Button(onClick = {
                        onShareCompressedSnapshot(preview.snapshotId)
                        onDismissPreviewSnapshot()
                    }) {
                        Text("تصدير")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissPreviewSnapshot) { Text("إغلاق") }
            }
        )
    }

    jsonBackupPreview?.let { jsonPreview ->
        JsonImportPreviewDialog(
            preview = jsonPreview,
            numeralStyle = numeralStyle,
            isBusy = isJsonBackupBusy,
            onConfirmImport = onConfirmJsonImport,
            onDismiss = onDismissJsonPreview
        )
    }
}

@Composable
private fun StorageRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
    }
}

private fun formatKbMb(bytes: Long): String {
    return if (bytes >= 1024L * 1024L) {
        String.format(java.util.Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
    } else {
        "${(bytes / 1024L).coerceAtLeast(1L)} KB"
    }
}
