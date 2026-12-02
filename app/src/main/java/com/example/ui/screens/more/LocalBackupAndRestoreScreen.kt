package com.example.ui.screens.more

import android.app.Activity
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.backup.BackupInspectionReport
import com.example.backup.LocalBackupDashboardStats
import com.example.backup.LocalSafBackupFile
import com.example.data.local.BackupOperationLogEntity
import com.example.data.local.StoreMemberEntity
import com.example.data.remote.FirestoreConnectionStatus
import com.example.domain.model.CurrencyUtils
import com.example.domain.model.NumeralStyle
import com.example.ui.components.JsonDatabaseBackupCard
import com.example.ui.components.JsonImportPreviewDialog
import com.example.ui.theme.*
import com.example.ui.viewmodel.MainViewModel
import com.example.ui.viewmodel.StoreDataState

@Composable
fun LocalBackupAndRestoreScreen(
    initialTab: Int = 0,
    state: StoreDataState,
    member: StoreMemberEntity,
    viewModel: MainViewModel
) {
    val context = LocalContext.current
    val isAdmin = member.role == "admin"
    val numeralStyle = NumeralStyle.fromString(state.settings.numeralStyle)

    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 2)) }

    val stats by viewModel.localBackupDashboardStats.collectAsStateWithLifecycle()
    val savedBackups by viewModel.savedLocalBackups.collectAsStateWithLifecycle()
    val restorePreview by viewModel.localRestorePreview.collectAsStateWithLifecycle()
    val isBusy by viewModel.localSafOperationBusy.collectAsStateWithLifecycle()
    val lastIntegrity by viewModel.lastIntegrityReport.collectAsStateWithLifecycle()
    val lastSafTest by viewModel.lastSafTestMessage.collectAsStateWithLifecycle()
    val backupLogs by viewModel.backupLogs.collectAsStateWithLifecycle()
    val cloudEmail by viewModel.cloudGoogleAccountEmail.collectAsStateWithLifecycle()
    val firestoreStatus by viewModel.firestoreConnectionStatus.collectAsStateWithLifecycle()
    val isMigrating by viewModel.isMigratingFromFirestore.collectAsStateWithLifecycle()
    val migrationReport by viewModel.firestoreMigrationReport.collectAsStateWithLifecycle()
    val jsonBackupPreview by viewModel.jsonBackupPreview.collectAsStateWithLifecycle()
    val isJsonBusy by viewModel.isJsonBackupBusy.collectAsStateWithLifecycle()

    var deleteTarget by remember { mutableStateOf<LocalSafBackupFile?>(null) }
    var showConfirmRestoreDialog by remember { mutableStateOf(false) }

    val safFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri: Uri? ->
        if (treeUri != null) {
            viewModel.selectLocalSafFolder(treeUri)
        }
    }

    val restoreFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            selectedTab = 1
            viewModel.inspectLocalBackupForRestore(uri)
        }
    }

    val exportJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.exportBackupToUri(uri)
        }
    }

    val importJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.inspectJsonBackupForImport(uri)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.refreshLocalBackupDashboard()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        TabRow(selectedTabIndex = selectedTab) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = { Text("النسخ المحلي (SAF)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                modifier = Modifier.testTag("tab_local_backup")
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = { Text("استعادة قاعدة البيانات", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                modifier = Modifier.testTag("tab_restore_db")
            )
            Tab(
                selected = selectedTab == 2,
                onClick = { selectedTab = 2 },
                text = { Text("إدارة الاتصال السحابي", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                modifier = Modifier.testTag("tab_cloud_control")
            )
        }

        if (isBusy || isJsonBusy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        when (selectedTab) {
            0 -> LocalSafBackupTab(
                stats = stats,
                state = state,
                isAdmin = isAdmin,
                isBusy = isBusy,
                isJsonBusy = isJsonBusy,
                savedBackups = savedBackups,
                backupLogs = backupLogs.filter {
                    it.operationType == "LOCAL_BACKUP" || it.operationType == "LOCAL_RESTORE" || it.operationType == "JSON_BACKUP" || it.operationType == "JSON_IMPORT"
                },
                lastIntegrityDetails = lastIntegrity?.let {
                    "الفحص: ${it.details} • الإصدار v${it.userVersion} • وضع ${it.journalMode.uppercase()} • FK=${if (it.foreignKeysEnabled) "ON" else "OFF"}"
                },
                lastSafTest = lastSafTest,
                numeralStyle = numeralStyle,
                onCreateBackupNow = { viewModel.createManualLocalBackup() },
                onSelectSafFolder = { safFolderLauncher.launch(null) },
                onTestSafFolder = { viewModel.testLocalSafFolder() },
                onOpenRestoreTab = { selectedTab = 1 },
                onRunIntegrityCheck = { viewModel.runSqliteIntegrityCheck() },
                onRefreshList = { viewModel.refreshLocalBackupDashboard() },
                onInspectBackup = { file ->
                    selectedTab = 1
                    viewModel.inspectLocalBackupForRestore(file.uri)
                },
                onRequestDeleteBackup = { file -> deleteTarget = file },
                onUpdateSchedule = { autoEnabled, freq, retention, onExit ->
                    viewModel.updateLocalBackupSchedule(autoEnabled, freq, retention, onExit)
                },
                onExportJson = {
                    exportJsonLauncher.launch("almamo_database_${CurrencyUtils.todayDateKey()}.json")
                },
                onImportJson = {
                    importJsonLauncher.launch(arrayOf("application/json", "*/*"))
                }
            )

            1 -> RestoreDatabaseTab(
                isAdmin = isAdmin,
                isBusy = isBusy,
                savedBackups = savedBackups,
                restorePreview = restorePreview,
                numeralStyle = numeralStyle,
                onPickDbFile = { restoreFileLauncher.launch(arrayOf("*/*")) },
                onInspectSavedBackup = { file -> viewModel.inspectLocalBackupForRestore(file.uri) },
                onRequestConfirmRestore = { showConfirmRestoreDialog = true },
                onDismissPreview = { viewModel.dismissLocalRestorePreview() }
            )

            else -> CloudControlTab(
                state = state,
                isAdmin = isAdmin,
                cloudEmail = cloudEmail,
                firestoreStatus = firestoreStatus,
                isMigrating = isMigrating,
                migrationReport = migrationReport,
                numeralStyle = numeralStyle,
                onEnableFirebase = { viewModel.toggleFirebaseEnabled(true) },
                onDisableFirebase = { viewModel.toggleFirebaseEnabled(false) },
                onSignInGoogle = {
                    val act = context as? Activity ?: context
                    viewModel.signInGoogleForCloudOnly(act)
                },
                onSignOutGoogle = { viewModel.signOut() },
                onTestConnection = { viewModel.testFirestoreConnection() },
                onSyncNow = { viewModel.syncNow(silent = false) },
                onMigrateFromFirestore = { viewModel.migrateFromFirebaseToSqlite() }
            )
        }
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            icon = { Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = LossCrimson) },
            title = { Text("تأكيد حذف نسخة احتياطية") },
            text = {
                Text("هل تريد حذف النسخة المحددة (${target.fileName}) من مجلد الهاتف؟ لن تتأثر بيانات قاعدة البيانات الحالية.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteLocalBackup(target)
                        deleteTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = LossCrimson),
                    modifier = Modifier.testTag("confirm_delete_local_backup_button")
                ) { Text("حذف النسخة") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("إلغاء") }
            }
        )
    }

    if (showConfirmRestoreDialog && restorePreview != null) {
        val rep = restorePreview!!
        AlertDialog(
            onDismissRequest = { showConfirmRestoreDialog = false },
            icon = { Icon(Icons.Default.Restore, contentDescription = null, tint = LossCrimson) },
            title = { Text("تأكيد استعادة قاعدة البيانات", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "سيتم تنفيذ الاستعادة الآمنة بالترتيب التالي:\n" +
                            "1. إنشاء نسخة احتياطية تلقائية من القاعدة الحالية أولاً.\n" +
                            "2. إيقاف عمليات الكتابة وفحص السلامة.\n" +
                            "3. استبدال SQLite بالنسخة (${rep.fileName}) وإعادة تحميل الواجهة.\n" +
                            "في حال فشل أي خطوة تبقى قاعدة البيانات الحالية سليمة تماماً.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        "المحتوى: ${rep.productCount} صنف • ${rep.invoiceCount} فاتورة • ${rep.customerCount} زبون",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showConfirmRestoreDialog = false
                        viewModel.confirmLocalRestore()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = LossCrimson),
                    modifier = Modifier.testTag("dialog_confirm_restore_db_button")
                ) { Text("تنفيذ الاستعادة الآن") }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmRestoreDialog = false }) { Text("إلغاء") }
            }
        )
    }

    jsonBackupPreview?.let { preview ->
        JsonImportPreviewDialog(
            preview = preview,
            numeralStyle = numeralStyle,
            isBusy = isJsonBusy,
            onConfirmImport = { mode -> viewModel.confirmJsonBackupImport(mode) },
            onDismiss = { viewModel.dismissJsonBackupPreview() }
        )
    }
}

@Composable
private fun LocalSafBackupTab(
    stats: LocalBackupDashboardStats,
    state: StoreDataState,
    isAdmin: Boolean,
    isBusy: Boolean,
    isJsonBusy: Boolean,
    savedBackups: List<LocalSafBackupFile>,
    backupLogs: List<BackupOperationLogEntity>,
    lastIntegrityDetails: String?,
    lastSafTest: String?,
    numeralStyle: NumeralStyle,
    onCreateBackupNow: () -> Unit,
    onSelectSafFolder: () -> Unit,
    onTestSafFolder: () -> Unit,
    onOpenRestoreTab: () -> Unit,
    onRunIntegrityCheck: () -> Unit,
    onRefreshList: () -> Unit,
    onInspectBackup: (LocalSafBackupFile) -> Unit,
    onRequestDeleteBackup: (LocalSafBackupFile) -> Unit,
    onUpdateSchedule: (Boolean, String, Int, Boolean) -> Unit,
    onExportJson: () -> Unit,
    onImportJson: () -> Unit
) {
    val ext = AlMamoColors.current

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Live SQLite & SAF Dashboard Summary Card
        item {
            ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Storage,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                "حالة قاعدة البيانات المحلية (SQLite)",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        StatusBadge(
                            text = if (stats.sqliteHealthy) "سليمة ✓" else "تحتاج فحص",
                            bg = if (stats.sqliteHealthy) ProfitEmeraldContainer else LossCrimsonContainer,
                            fg = if (stats.sqliteHealthy) OnProfitEmeraldContainer else OnLossCrimsonContainer
                        )
                    }

                    HorizontalDivider(color = ext.cardBorder)

                    DashboardStatRow("وضع التشغيل", "محلي SQLite أولاً • 100% بدون إنترنت")
                    DashboardStatRow("حجم قاعدة البيانات", formatLocalBytes(stats.dbSizeBytes))
                    DashboardStatRow(
                        "إجمالي السجلات",
                        "${CurrencyUtils.formatQuantity(stats.totalRecordsCount.toDouble(), numeralStyle)} (${stats.productCount} صنف • ${stats.invoiceCount} فاتورة)"
                    )
                    DashboardStatRow(
                        "الإعداد التقني",
                        "الإصدار v${stats.schemaVersion} • ${stats.journalMode.uppercase()} • ForeignKeys=${if (stats.foreignKeysEnabled) "ON" else "OFF"}"
                    )
                    if (stats.dbPath.isNotBlank()) {
                        Text(
                            text = "المسار الداخلي: ${stats.dbPath}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    HorizontalDivider(color = ext.cardBorder)

                    DashboardStatRow(
                        "مجلد النسخ الاحتياطي (SAF)",
                        if (stats.safFolderLabel.isNotBlank()) stats.safFolderLabel else "غير محدد بعد"
                    )
                    DashboardStatRow(
                        "صلاحية المجلد الدائمة",
                        if (stats.hasSafPermission) "مفعّلة (قراءة وكتابة) ✓"
                        else if (stats.safTreeUri.isNotBlank()) "انتهت الصلاحية — أعد التحديد"
                        else "غير مفعّلة"
                    )
                    DashboardStatRow(
                        "النسخ المحفوظة محلياً",
                        "${stats.savedBackupsCount} / ${stats.retentionCount} نسخة (.db)"
                    )
                    DashboardStatRow(
                        "آخر نسخ احتياطي محلي",
                        if (stats.lastLocalBackupAt > 0L) {
                            "${CurrencyUtils.formatDateTime(stats.lastLocalBackupAt, numeralStyle)} (${stats.lastLocalBackupFile})"
                        } else "لم يتم بعد"
                    )
                    DashboardStatRow(
                        "حالة السحابة (Firebase)",
                        if (state.firebaseEnabled) "مفعّل اختيارياً" else "معطّل (عمل محلي بالكامل)"
                    )

                    if (stats.lastLocalBackupError.isNotBlank()) {
                        Surface(
                            color = LossCrimsonContainer,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "سبب آخر فشل محلي: ${stats.lastLocalBackupError}",
                                style = MaterialTheme.typography.bodySmall,
                                color = OnLossCrimsonContainer,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    lastIntegrityDetails?.let { msg ->
                        Surface(
                            color = ProfitEmeraldContainer.copy(alpha = 0.7f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.labelMedium,
                                color = OnProfitEmeraldContainer,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    lastSafTest?.let { msg ->
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            }
        }

        // 2. Required Core Local Backup & SAF Controls
        item {
            ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("إعداد النسخ الاحتياطي المحلي", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "تُحفظ النسخ بصيغة SQLite الكاملة (.db) عبر آلية SAF الرسمية وآلية VACUUM INTO المتناسقة دون الاعتماد على مسارات هاتف ثابتة.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Button(
                        onClick = onCreateBackupNow,
                        enabled = !isBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("create_local_backup_now_button")
                    ) {
                        Icon(Icons.Default.Backup, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("إنشاء نسخة احتياطية الآن", fontWeight = FontWeight.Bold)
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onSelectSafFolder,
                            enabled = !isBusy,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("select_saf_folder_button")
                        ) {
                            Icon(Icons.Default.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("تحديد مجلد التخزين", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }

                        OutlinedButton(
                            onClick = onTestSafFolder,
                            enabled = !isBusy && stats.safTreeUri.isNotBlank(),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("test_saf_folder_button")
                        ) {
                            Icon(Icons.Default.FactCheck, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("اختبار الصلاحية", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = onOpenRestoreTab,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("open_restore_tab_button")
                        ) {
                            Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("استعادة قاعدة البيانات", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }

                        FilledTonalButton(
                            onClick = onRunIntegrityCheck,
                            enabled = !isBusy,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("run_sqlite_integrity_check_button")
                        ) {
                            Icon(Icons.Default.Verified, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("فحص سلامة قاعدة البيانات", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }

        // 2b. Full JSON Database Export & Import (Merge or Full Replace)
        item {
            JsonDatabaseBackupCard(
                isAdmin = isAdmin,
                isBusy = isJsonBusy || isBusy,
                onExportJsonClick = onExportJson,
                onImportJsonClick = onImportJson
            )
        }

        // 3. Automatic Backup Schedule Card (Daily / Weekly + Safe Backup On Exit + Retention)
        item {
            ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("النسخ الاحتياطي التلقائي", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        StatusBadge(
                            text = if (stats.autoBackupEnabled) "مفعّل" else "متوقف",
                            bg = if (stats.autoBackupEnabled) ProfitEmeraldContainer else WarningAmberContainer,
                            fg = if (stats.autoBackupEnabled) OnProfitEmeraldContainer else OnWarningAmberContainer
                        )
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                onUpdateSchedule(true, stats.backupFrequency, stats.retentionCount, stats.backupOnExit)
                            },
                            enabled = !stats.autoBackupEnabled && !isBusy,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("enable_auto_local_backup_button")
                        ) {
                            Text("تفعيل النسخ التلقائي", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = {
                                onUpdateSchedule(false, stats.backupFrequency, stats.retentionCount, stats.backupOnExit)
                            },
                            enabled = stats.autoBackupEnabled && !isBusy,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("disable_auto_local_backup_button")
                        ) {
                            Text("إيقاف النسخ التلقائي", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }

                    Text("فترة النسخ الدوري (WorkManager):", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = stats.backupFrequency == "DAILY",
                            onClick = {
                                onUpdateSchedule(stats.autoBackupEnabled, "DAILY", stats.retentionCount, stats.backupOnExit)
                            },
                            label = { Text("كل يوم") }
                        )
                        FilterChip(
                            selected = stats.backupFrequency == "WEEKLY",
                            onClick = {
                                onUpdateSchedule(stats.autoBackupEnabled, "WEEKLY", stats.retentionCount, stats.backupOnExit)
                            },
                            label = { Text("كل أسبوع") }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("نسخ آمن عند إغلاق التطبيق", fontWeight = FontWeight.SemiBold)
                            Text(
                                "ينفّذ نسخة تلقائية عند تعديل البيانات وخروجك من التطبيق",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = stats.backupOnExit,
                            onCheckedChange = { checked ->
                                onUpdateSchedule(stats.autoBackupEnabled, stats.backupFrequency, stats.retentionCount, checked)
                            },
                            modifier = Modifier.testTag("backup_on_exit_switch")
                        )
                    }

                    Text("عدد النسخ المحفوظة قبل التدوير:", style = MaterialTheme.typography.labelMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(listOf(7, 14, 30, 50)) { keepCount ->
                            FilterChip(
                                selected = stats.retentionCount == keepCount,
                                onClick = {
                                    onUpdateSchedule(stats.autoBackupEnabled, stats.backupFrequency, keepCount, stats.backupOnExit)
                                },
                                label = { Text("$keepCount نسخة") }
                            )
                        }
                    }
                }
            }
        }

        // 4. عرض النسخ السابقة
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "عرض النسخ السابقة (${savedBackups.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                TextButton(onClick = onRefreshList) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("تحديث")
                }
            }
        }

        if (savedBackups.isEmpty()) {
            item {
                ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        if (stats.safTreeUri.isBlank()) {
                            "اضغط على (تحديد مجلد التخزين) أولاً ثم (إنشاء نسخة احتياطية الآن) لحفظ النسخ بصيغة .db."
                        } else {
                            "لا توجد ملفات MAMO_BACKUP_*.db في المجلد المحدد بعد."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(savedBackups, key = { it.uri.toString() }) { file ->
                ElevatedCard(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(file.fileName, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "${CurrencyUtils.formatDateTime(file.lastModifiedMillis, numeralStyle)} • ${formatLocalBytes(file.sizeBytes)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            StatusBadge(text = "SQLite .db", bg = ProfitEmeraldContainer, fg = OnProfitEmeraldContainer)
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(
                                onClick = { onInspectBackup(file) },
                                enabled = !isBusy,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.RestorePage, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("فحص واستعادة")
                            }
                            if (isAdmin) {
                                OutlinedButton(
                                    onClick = { onRequestDeleteBackup(file) },
                                    enabled = !isBusy,
                                    modifier = Modifier.weight(1f).testTag("delete_local_backup_button")
                                ) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = LossCrimson, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("حذف نسخة محددة", color = LossCrimson, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }

        // 5. Local Backup & Restore History
        if (backupLogs.isNotEmpty()) {
            item {
                Text("سجل النسخ والاستعادة المحلية", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            items(backupLogs.take(15), key = { it.id }) { log ->
                val ok = log.status == "SUCCESS"
                ElevatedCard(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                "${if (log.operationType == "LOCAL_RESTORE") "استعادة محلية" else "نسخة محلية"} • ${log.triggerSource}",
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.bodySmall
                            )
                            StatusBadge(
                                text = if (ok) "ناجح" else "فشل",
                                bg = if (ok) ProfitEmeraldContainer else LossCrimsonContainer,
                                fg = if (ok) OnProfitEmeraldContainer else OnLossCrimsonContainer
                            )
                        }
                        if (log.fileName.isNotBlank()) {
                            Text(log.fileName, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
                        }
                        if (log.summary.isNotBlank()) {
                            Text(log.summary, style = MaterialTheme.typography.bodySmall)
                        }
                        if (!ok && log.errorMessage.isNotBlank()) {
                            Text(log.errorMessage, style = MaterialTheme.typography.labelSmall, color = LossCrimson)
                        }
                        Text(
                            CurrencyUtils.formatDateTime(log.createdAt, numeralStyle),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RestoreDatabaseTab(
    isAdmin: Boolean,
    isBusy: Boolean,
    savedBackups: List<LocalSafBackupFile>,
    restorePreview: BackupInspectionReport?,
    numeralStyle: NumeralStyle,
    onPickDbFile: () -> Unit,
    onInspectSavedBackup: (LocalSafBackupFile) -> Unit,
    onRequestConfirmRestore: () -> Unit,
    onDismissPreview: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("استعادة قاعدة البيانات (.db)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "اختر ملف نسخة احتياطية من الهاتف أو من النسخ المحفوظة لفحص ترويسة SQLite وتوافق الإصدار وسلامة الجداول قبل الاستبدال الآمن.\n" +
                            "ملاحظة أمان: يتم أخذ نسخة تلقائية للقاعدة الحالية قبل الاستعادة، وإذا فشل الفحص أو الاستبدال لن تُحذف بياناتك الحالية.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = onPickDbFile,
                        enabled = !isBusy && isAdmin,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("pick_restore_db_file_button")
                    ) {
                        Icon(Icons.Default.FileOpen, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("اختيار ملف نسخة احتياطية من الهاتف (.db)", fontWeight = FontWeight.Bold)
                    }
                    if (!isAdmin) {
                        Text(
                            "الاستعادة الكاملة لقاعدة البيانات متاحة لحساب المدير فقط.",
                            style = MaterialTheme.typography.labelSmall,
                            color = LossCrimson
                        )
                    }
                }
            }
        }

        restorePreview?.let { report ->
            item {
                ElevatedCard(
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("تقرير فحص النسخة الاحتياطية", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            StatusBadge(
                                text = if (report.canRestore) "جاهزة للاستعادة ✓" else "مرفوضة",
                                bg = if (report.canRestore) ProfitEmeraldContainer else LossCrimsonContainer,
                                fg = if (report.canRestore) OnProfitEmeraldContainer else OnLossCrimsonContainer
                            )
                        }
                        HorizontalDivider()
                        DashboardStatRow("اسم الملف", report.fileName)
                        DashboardStatRow("التاريخ", CurrencyUtils.formatDateTime(report.lastModifiedMillis, numeralStyle))
                        DashboardStatRow("الحجم", formatLocalBytes(report.sizeBytes))
                        DashboardStatRow("ترويسة SQLite", if (report.isValidSqliteHeader) "صالحة ✓" else "تالفة ✗")
                        DashboardStatRow("فحص السلامة (Integrity)", if (report.integrityOk) "سليم (${report.integrityDetails})" else report.integrityDetails)
                        DashboardStatRow(
                            "توافق الإصدار",
                            if (report.isVersionCompatible) "متوافق (v${report.schemaVersion})" else "غير متوافق (v${report.schemaVersion})"
                        )
                        DashboardStatRow("جداول المتجر", if (report.hasRequiredTables) "مكتملة ✓" else "ناقصة ✗")
                        DashboardStatRow("الأصناف / الفواتير", "${report.productCount} صنف • ${report.invoiceCount} فاتورة")
                        DashboardStatRow("الزبائن / الموردون", "${report.customerCount} زبون • ${report.supplierCount} مورّد")
                        if (report.checksumSha256.isNotBlank()) {
                            Text(
                                "SHA-256: ${report.checksumSha256.take(24)}…",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Surface(
                            color = if (report.canRestore) ProfitEmeraldContainer.copy(alpha = 0.65f) else LossCrimsonContainer,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = report.summaryMessage,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (report.canRestore) OnProfitEmeraldContainer else OnLossCrimsonContainer,
                                modifier = Modifier.padding(10.dp)
                            )
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = onDismissPreview,
                                enabled = !isBusy,
                                modifier = Modifier.weight(1f).height(48.dp)
                            ) {
                                Text("إلغاء")
                            }
                            Button(
                                onClick = onRequestConfirmRestore,
                                enabled = report.canRestore && isAdmin && !isBusy,
                                colors = ButtonDefaults.buttonColors(containerColor = LossCrimson),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("confirm_local_restore_dialog_button")
                            ) {
                                Text("تأكيد الاستعادة", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }

        if (savedBackups.isNotEmpty()) {
            item {
                Text("أو اختر من نسخ المجلد المحفوظة:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            }
            items(savedBackups, key = { it.uri.toString() }) { file ->
                ElevatedCard(
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().clickable(enabled = !isBusy) { onInspectSavedBackup(file) }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(file.fileName, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                            Text(
                                "${CurrencyUtils.formatDateTime(file.lastModifiedMillis, numeralStyle)} • ${formatLocalBytes(file.sizeBytes)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text("فحص", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun CloudControlTab(
    state: StoreDataState,
    isAdmin: Boolean,
    cloudEmail: String?,
    firestoreStatus: FirestoreConnectionStatus,
    isMigrating: Boolean,
    migrationReport: com.example.data.remote.FirestoreMigrationReport?,
    numeralStyle: NumeralStyle,
    onEnableFirebase: () -> Unit,
    onDisableFirebase: () -> Unit,
    onSignInGoogle: () -> Unit,
    onSignOutGoogle: () -> Unit,
    onTestConnection: () -> Unit,
    onSyncNow: () -> Unit,
    onMigrateFromFirestore: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("إدارة الاتصال السحابي", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        StatusBadge(
                            text = if (state.firebaseEnabled) "Firebase مفعّل" else "معطّل (محلي 100%)",
                            bg = if (state.firebaseEnabled) ProfitEmeraldContainer else WarningAmberContainer,
                            fg = if (state.firebaseEnabled) OnProfitEmeraldContainer else OnWarningAmberContainer
                        )
                    }

                    DashboardStatRow("مصدر البيانات الرئيسي", "SQLite المحلية (يعمل بدون إنترنت)")
                    DashboardStatRow(
                        "حالة الاتصال السحابي",
                        when {
                            !state.firebaseEnabled -> "متوقف بإرادة المستخدم"
                            firestoreStatus is FirestoreConnectionStatus.Connected -> "متصل بالخادم (${firestoreStatus.latencyMs} ms)"
                            cloudEmail.isNullOrBlank() -> "مفعّل — بحاجة لربط حساب Google للمزامنة"
                            else -> "مفعّل وجاهز"
                        }
                    )
                    DashboardStatRow(
                        "حساب Google السحابي (اختياري)",
                        cloudEmail?.ifBlank { null } ?: "غير مرتبط"
                    )
                    DashboardStatRow(
                        "آخر عملية مزامنة / نسخ سحابي",
                        if (state.lastSyncAt > 0L) CurrencyUtils.formatDateTime(state.lastSyncAt, numeralStyle)
                        else if (state.lastBackupAt > 0L) CurrencyUtils.formatDateTime(state.lastBackupAt, numeralStyle)
                        else "لم تتم بعد"
                    )
                    DashboardStatRow(
                        "آخر خطأ اتصال",
                        state.cloudLastError.ifBlank { "لا يوجد" }
                    )

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onEnableFirebase,
                            enabled = !state.firebaseEnabled && isAdmin,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("enable_firebase_button")
                        ) {
                            Text("تفعيل Firebase")
                        }
                        OutlinedButton(
                            onClick = onDisableFirebase,
                            enabled = state.firebaseEnabled && isAdmin,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("disable_firebase_button")
                        ) {
                            Text("إيقاف Firebase", color = LossCrimson)
                        }
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "• عند إيقاف Firebase تتوقف كل عمليات Firestore والنسخ السحابي فوراً دون المساس بـ SQLite أو المبيعات.\n" +
                                "• عند إعادة التفعيل لا يتم مسح SQLite أو استبدال بياناتها تلقائياً ولا تنفذ أي مزامنة عكسية تلقائية.",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        }

        // Optional Google Account & Manual Sync / Test Controls
        item {
            ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("الحساب السحابي والمزامنة الاختيارية", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    if (cloudEmail.isNullOrBlank()) {
                        FilledTonalButton(
                            onClick = onSignInGoogle,
                            enabled = state.firebaseEnabled,
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Icon(Icons.Default.AccountCircle, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("ربط حساب Google للمزامنة السحابية (اختياري)")
                        }
                    } else {
                        OutlinedButton(
                            onClick = onSignOutGoogle,
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Icon(Icons.Default.Logout, contentDescription = null, tint = LossCrimson)
                            Spacer(Modifier.width(8.dp))
                            Text("فصل حساب Google ($cloudEmail)", color = LossCrimson)
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onTestConnection,
                            enabled = state.firebaseEnabled,
                            modifier = Modifier.weight(1f).height(48.dp).testTag("cloud_control_test_connection_button")
                        ) {
                            Text("اختبار الاتصال")
                        }
                        Button(
                            onClick = onSyncNow,
                            enabled = state.firebaseEnabled,
                            modifier = Modifier.weight(1f).height(48.dp).testTag("cloud_control_sync_now_button")
                        ) {
                            Text("مزامنة الآن (${state.pendingSyncCount})")
                        }
                    }
                }
            }
        }

        // One-Click Firestore -> SQLite Migration Card
        if (isAdmin) {
            item {
                ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("أداة الترحيل لمرة واحدة من Firebase إلى SQLite", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            "تُنشئ نسخة أمان محلية لـ SQLite ثم تجلب بياناتك السابقة من Firestore وتدمجها محلياً دون تكرار الفواتير أو حذف البيانات السحابية.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (state.firestoreMigratedAt > 0L) {
                            Text(
                                "آخر ترحيل ناجح: ${CurrencyUtils.formatDateTime(state.firestoreMigratedAt, numeralStyle)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = ProfitEmerald,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Button(
                            onClick = onMigrateFromFirestore,
                            enabled = state.firebaseEnabled && !isMigrating && !cloudEmail.isNullOrBlank(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("migrate_firestore_to_sqlite_button")
                        ) {
                            if (isMigrating) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Icon(Icons.Default.CloudDownload, contentDescription = null)
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(if (isMigrating) "جاري الترحيل..." else "ترحيل البيانات من Firebase إلى SQLite")
                        }

                        migrationReport?.let { rep ->
                            Surface(
                                color = ProfitEmeraldContainer.copy(alpha = 0.7f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = rep.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OnProfitEmeraldContainer,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DashboardStatRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun StatusBadge(text: String, bg: Color, fg: Color) {
    Surface(color = bg, shape = RoundedCornerShape(8.dp)) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = fg,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

private fun formatLocalBytes(bytes: Long): String {
    return if (bytes >= 1024L * 1024L) {
        String.format(java.util.Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
    } else {
        "${(bytes / 1024L).coerceAtLeast(1L)} KB"
    }
}
