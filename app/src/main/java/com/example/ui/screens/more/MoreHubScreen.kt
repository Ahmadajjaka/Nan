package com.example.ui.screens.more

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForwardIos
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.StoreMemberEntity
import com.example.domain.model.DashboardMetrics
import com.example.ui.theme.*
import com.example.ui.viewmodel.MainViewModel
import com.example.ui.viewmodel.StoreDataState

enum class MoreDestination(val titleAr: String) {
    HUB("المزيد والإدارة"),
    LOCAL_BACKUP("النسخ الاحتياطي المحلي و JSON"),
    RESTORE_DATABASE("استعادة قاعدة البيانات"),
    CLOUD_CONTROL("إدارة الاتصال السحابي"),
    CUSTOMERS_DEBTS("الزبائن والموردون والديون"),
    EXPENSES_CASH("المصاريف، السحوبات والإقفال اليومي"),
    REPORTS("التقارير المالية الشاملة والتحليل الذكي"),
    EXCHANGE_RATES("سجل أسعار الصرف"),
    WORKERS_AUDIT("العمال وسجل المراقبة"),
    GOOGLE_DRIVE_BACKUP("النسخ الاحتياطي السحابي (Google Drive)"),
    LOCAL_AI_MODELS("النماذج المحلية والذكاء الصوتي"),
    SECURITY_SETTINGS("إعدادات الأمان والمصادقة"),
    SETTINGS("الإعدادات والطباعة والنسخ الاحتياطي")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoreHubScreen(
    currentDest: MoreDestination,
    onNavigate: (MoreDestination) -> Unit,
    state: StoreDataState,
    metrics: DashboardMetrics,
    member: StoreMemberEntity,
    viewModel: MainViewModel,
    reportsInitialTab: Int = 0,
    onLockSession: () -> Unit = {},
    onOpenGlobalVoice: () -> Unit = {}
) {
    val ext = AlMamoColors.current
    val isAdmin = member.role == "admin"
    val canViewReports = isAdmin || member.canViewReports
    val storageStats by viewModel.storageStats.collectAsState()
    val firestoreConnectionStatus by viewModel.firestoreConnectionStatus.collectAsState()
    val compressedSnapshots by viewModel.compressedSnapshots.collectAsState()
    val isFirebaseCompressedBusy by viewModel.isFirebaseCompressedBusy.collectAsState()
    val isVerifyingFirebaseUploads by viewModel.isVerifyingFirebaseUploads.collectAsState()
    val lastFirebaseVerifyAt by viewModel.lastFirebaseVerifyAt.collectAsState()
    val previewCompressedSnapshot by viewModel.previewCompressedSnapshot.collectAsState()
    val isResettingData by viewModel.isResettingData.collectAsState()
    val cloudGoogleAccountEmail by viewModel.cloudGoogleAccountEmail.collectAsStateWithLifecycle()
    val archivedMonthlyReports by viewModel.archivedMonthlyReports.collectAsStateWithLifecycle()
    val isAccountingExportBusy by viewModel.isAccountingExportBusy.collectAsStateWithLifecycle()
    val jsonBackupPreview by viewModel.jsonBackupPreview.collectAsStateWithLifecycle()
    val isJsonBackupBusy by viewModel.isJsonBackupBusy.collectAsStateWithLifecycle()

    LaunchedEffect(currentDest) {
        if (currentDest == MoreDestination.REPORTS) {
            viewModel.refreshMonthlyArchives()
        }
    }

    if (currentDest != MoreDestination.HUB) {
        BackHandler { onNavigate(MoreDestination.HUB) }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            if (currentDest != MoreDestination.HUB) {
                TopAppBar(
                    windowInsets = WindowInsets(0, 0, 0, 0),
                    title = { Text(currentDest.titleAr, fontWeight = FontWeight.Bold) },
                    navigationIcon = {
                        IconButton(onClick = { onNavigate(MoreDestination.HUB) }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                        }
                    }
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(MaterialTheme.colorScheme.background)
        ) {
            when (currentDest) {
                MoreDestination.HUB -> {
                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        item {
                            Text(
                                "إدارة المتجر والحسابات",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        if (isAdmin || canViewReports) {
                            item {
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    border = BorderStroke(1.2.dp, ext.financialGoldBorder),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(18.dp))
                                        .clickable { onNavigate(MoreDestination.REPORTS) }
                                        .testTag("more_comprehensive_accounting_card")
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(
                                                Brush.horizontalGradient(
                                                    listOf(ext.financialCardStart, ext.financialCardEnd)
                                                )
                                            )
                                            .padding(16.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(48.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(ext.financialGoldText.copy(alpha = 0.16f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.AccountBalance,
                                                contentDescription = "التقارير المالية الشاملة",
                                                tint = ext.financialGoldText
                                            )
                                        }
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Text(
                                                text = "التقارير المالية الشاملة والتحليل الشهري الذكي",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = ext.financialGoldText
                                            )
                                            Text(
                                                text = "MAMO Accounting: 14 مؤشراً، الأرباح الحقيقية، أين ذهبت الأموال، الجرد الشامل، PDF والرسوم، ومساعد MAMO AI المحلي",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = Color.White.copy(alpha = 0.84f)
                                            )
                                        }
                                        Icon(
                                            Icons.AutoMirrored.Filled.ArrowForwardIos,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                            tint = ext.financialGoldText
                                        )
                                    }
                                }
                            }
                        }
                        item {
                            MoreMenuCard(
                                icon = Icons.Default.Backup,
                                title = "النسخ الاحتياطي المحلي (SQLite SAF) و JSON",
                                subtitle = "مجلد SAF، حفظ واستيراد قاعدة البيانات بصيغة JSON، نسخ تلقائي وفحص سلامة SQLite",
                                accent = ProfitEmerald,
                                onClick = { onNavigate(MoreDestination.LOCAL_BACKUP) }
                            )
                        }
                        item {
                            MoreMenuCard(
                                icon = Icons.Default.Restore,
                                title = "استعادة قاعدة البيانات (.db)",
                                subtitle = "فحص ترويسة SQLite وتوافق الإصدار ثم استعادة آمنة مع لقطة أمان مسبقة",
                                accent = IndigoPrimary,
                                onClick = { onNavigate(MoreDestination.RESTORE_DATABASE) }
                            )
                        }
                        item {
                            MoreMenuCard(
                                icon = Icons.Default.GraphicEq,
                                title = "النماذج المحلية والذكاء الصوتي أوفلاين",
                                subtitle = "تحميل نماذج الصوت والذكاء داخل التطبيق (مع التوصية والمساحة والوظيفة) + تنفيذ فوري للأوامر",
                                accent = IndigoPrimary,
                                modifier = Modifier.testTag("more_local_ai_models_card"),
                                onClick = { onNavigate(MoreDestination.LOCAL_AI_MODELS) }
                            )
                        }
                        item {
                            MoreMenuCard(
                                icon = Icons.Default.CloudQueue,
                                title = "إدارة الاتصال السحابي (Firebase اختياري)",
                                subtitle = "تفعيل أو إيقاف Firebase، ربط حساب Google الاختياري، وأداة الترحيل",
                                accent = if (state.firebaseEnabled) ProfitEmerald else SafetyOrange,
                                onClick = { onNavigate(MoreDestination.CLOUD_CONTROL) }
                            )
                        }
                        item {
                            MoreMenuCard(
                                icon = Icons.Default.People,
                                title = "الزبائن والموردون والديون (لي وعليّ)",
                                subtitle = "كشوف الحسابات، حدود الائتمان، تسديد الدفعات الجزئية، ومشاركة PDF",
                                accent = MaterialTheme.colorScheme.primary,
                                onClick = { onNavigate(MoreDestination.CUSTOMERS_DEBTS) }
                            )
                        }
                        if (isAdmin || canViewReports) {
                            item {
                                MoreMenuCard(
                                    icon = Icons.Default.PointOfSale,
                                    title = "المصاريف، السحوبات، رأس المال والإقفال اليومي",
                                    subtitle = "مصروفات المتجر، سحوبات المالك، رأس المال وحركات الصندوق",
                                    accent = SafetyOrange,
                                    onClick = { onNavigate(MoreDestination.EXPENSES_CASH) }
                                )
                            }
                            item {
                                MoreMenuCard(
                                    icon = Icons.Default.Analytics,
                                    title = "تقرير: ماذا أبيع وماذا أربح وماذا أخسر",
                                    subtitle = "التقارير المالية الشاملة، ربحية كل صنف وعامل، وتصدير PDF / Excel",
                                    accent = ProfitEmerald,
                                    onClick = { onNavigate(MoreDestination.REPORTS) }
                                )
                            }
                        }
                        item {
                            MoreMenuCard(
                                icon = Icons.Default.CurrencyExchange,
                                title = "سجل أسعار الصرف (USD / SYP)",
                                subtitle = "متابعة تغيّر سعر الصرف اليومي وتاريخ الفواتير",
                                accent = IndigoPrimary,
                                onClick = { onNavigate(MoreDestination.EXCHANGE_RATES) }
                            )
                        }
                        if (isAdmin) {
                            item {
                                MoreMenuCard(
                                    icon = Icons.Default.Security,
                                    title = "إعدادات الأمان والمصادقة (البصمة والقفل)",
                                    subtitle = if (state.biometricEnabled) "البصمة مفعّلة للمدير • الرجوع لكلمة السر عند الفشل" else "الدخول بكلمة المرور فقط • إعدادات القفل وكلمة السر",
                                    accent = IndigoPrimary,
                                    onClick = { onNavigate(MoreDestination.SECURITY_SETTINGS) }
                                )
                            }
                            item {
                                MoreMenuCard(
                                    icon = Icons.Default.AdminPanelSettings,
                                    title = "الموظفون المحليون والعمال وسجل النشاط",
                                    subtitle = "إدارة الموظفين محلياً مع PIN، تبديل الحساب، ومراقبة العمليات",
                                    accent = LossCrimson,
                                    onClick = { onNavigate(MoreDestination.WORKERS_AUDIT) }
                                )
                            }
                            item {
                                MoreMenuCard(
                                    icon = Icons.Default.CloudUpload,
                                    title = "النسخ الاحتياطي السحابي المشفّر (Google Drive)",
                                    subtitle = "خيار إضافي مشفر AES-256-GCM مستقل عن النسخ المحلي",
                                    accent = ProfitEmerald,
                                    onClick = { onNavigate(MoreDestination.GOOGLE_DRIVE_BACKUP) }
                                )
                            }
                        }
                        item {
                            MoreMenuCard(
                                icon = Icons.Default.Settings,
                                title = "الإعدادات، الطابعة الحرارية، والنسخ الاحتياطي",
                                subtitle = "ESC/POS 58/80mm، قفل PIN والبصمة، المزامنة، وضغط البيانات",
                                accent = MaterialTheme.colorScheme.onSurfaceVariant,
                                onClick = { onNavigate(MoreDestination.SETTINGS) }
                            )
                        }
                    }
                }
                MoreDestination.LOCAL_BACKUP -> {
                    LocalBackupAndRestoreScreen(
                        initialTab = 0,
                        state = state,
                        member = member,
                        viewModel = viewModel
                    )
                }
                MoreDestination.RESTORE_DATABASE -> {
                    LocalBackupAndRestoreScreen(
                        initialTab = 1,
                        state = state,
                        member = member,
                        viewModel = viewModel
                    )
                }
                MoreDestination.CLOUD_CONTROL -> {
                    LocalBackupAndRestoreScreen(
                        initialTab = 2,
                        state = state,
                        member = member,
                        viewModel = viewModel
                    )
                }
                MoreDestination.CUSTOMERS_DEBTS -> {
                    CustomersSuppliersDebtsScreen(
                        state = state,
                        member = member,
                        latestRate = metrics.latestRateSypPerUsd,
                        onSaveCustomer = viewModel::saveCustomer,
                        onSaveSupplier = viewModel::saveSupplier,
                        onRecordDebtPayment = viewModel::recordDebtPayment,
                        onExportPdf = viewModel::exportReportPdfAndShare
                    )
                }
                MoreDestination.EXPENSES_CASH -> {
                    ExpensesAndCashCloseScreen(
                        state = state,
                        member = member,
                        metrics = metrics,
                        latestRate = metrics.latestRateSypPerUsd,
                        onAddExpense = { cat, title, amt, curr, uri, note, entryType, dateKey, payMethod ->
                            viewModel.addExpense(cat, title, amt, curr, uri, note, entryType, dateKey, payMethod)
                        },
                        onCloseDailyCash = viewModel::closeDailyCash,
                        onAddCapitalEntry = viewModel::addCapitalEntry
                    )
                }
                MoreDestination.REPORTS -> {
                    ReportsAndExchangeScreen(
                        initialTab = reportsInitialTab,
                        state = state,
                        member = member,
                        latestRate = metrics.latestRateSypPerUsd,
                        archivedReports = archivedMonthlyReports,
                        isAccountingExportBusy = isAccountingExportBusy,
                        onSaveExchangeRate = { rate, note, dateKey ->
                            viewModel.saveExchangeRate(rate, note, dateKey)
                        },
                        onExportPdf = viewModel::exportReportPdfAndShare,
                        onExportCsv = viewModel::exportReportCsvAndShare,
                        onCommitPhysicalStocktake = viewModel::commitPhysicalStocktakeBatch,
                        onExportMonthlyPdf = viewModel::exportComprehensiveMonthlyPdf,
                        onExportStocktakePdf = viewModel::exportWarehouseStocktakePdf,
                        onExportChartsPdf = viewModel::exportAccountingChartsPdf,
                        onExportAccountingCsv = viewModel::exportAccountingCsv,
                        onSaveArchiveCopy = viewModel::saveMonthlyArchiveCopy,
                        onShareArchive = viewModel::shareArchivedMonthlyReport,
                        onPrintArchive = viewModel::printArchivedMonthlyReport,
                        onDeleteArchive = viewModel::deleteArchivedMonthlyReport,
                        onPrintInvoice = viewModel::printInvoiceAuto,
                        onShareInvoicePdf = viewModel::shareInvoicePdf,
                        onCancelInvoice = viewModel::cancelInvoice
                    )
                }
                MoreDestination.EXCHANGE_RATES -> {
                    ReportsAndExchangeScreen(
                        initialTab = 2,
                        state = state,
                        member = member,
                        latestRate = metrics.latestRateSypPerUsd,
                        archivedReports = archivedMonthlyReports,
                        isAccountingExportBusy = isAccountingExportBusy,
                        onSaveExchangeRate = { rate, note, dateKey ->
                            viewModel.saveExchangeRate(rate, note, dateKey)
                        },
                        onExportPdf = viewModel::exportReportPdfAndShare,
                        onExportCsv = viewModel::exportReportCsvAndShare
                    )
                }
                MoreDestination.WORKERS_AUDIT -> {
                    WorkersAndAuditScreen(
                        state = state,
                        member = member,
                        onCreateInvite = viewModel::createWorkerInvite,
                        onRefreshMembers = viewModel::refreshRemoteMembers,
                        onUpdateWorker = viewModel::updateWorkerMember,
                        onRevokeWorker = viewModel::revokeWorker,
                        onSaveLocalEmployee = viewModel::saveLocalEmployee,
                        onDeleteLocalEmployee = viewModel::deleteLocalEmployee,
                        onSwitchEmployee = viewModel::switchLocalEmployee
                    )
                }
                MoreDestination.GOOGLE_DRIVE_BACKUP -> {
                    GoogleDriveBackupScreen(
                        state = state,
                        member = member,
                        viewModel = viewModel
                    )
                }
                MoreDestination.LOCAL_AI_MODELS -> {
                    val installStates by viewModel.localModelInstallStates.collectAsStateWithLifecycle()
                    val activeModelId by viewModel.activeVoiceModelId.collectAsStateWithLifecycle()
                    val autoExecVoice by viewModel.voiceAutoExecuteEnabled.collectAsStateWithLifecycle()
                    val availStorage = remember(installStates) { viewModel.getAvailableDeviceStorageBytes() }
                    LocalAiModelsScreen(
                        catalog = viewModel.localModelCatalog,
                        installStates = installStates,
                        activeVoiceModelId = activeModelId,
                        availableStorageBytes = availStorage,
                        autoExecuteVoiceEnabled = autoExecVoice,
                        onSetAutoExecuteVoice = viewModel::setVoiceAutoExecuteEnabled,
                        onDownloadModel = viewModel::downloadLocalVoiceModel,
                        onCancelDownload = viewModel::cancelLocalVoiceModelDownload,
                        onActivateModel = viewModel::activateLocalVoiceModel,
                        onDeleteModel = viewModel::deleteLocalVoiceModel,
                        onImportLocalZip = viewModel::importLocalVoiceModelZip,
                        onRefreshModels = viewModel::refreshLocalVoiceModels,
                        onTestVoiceNow = onOpenGlobalVoice
                    )
                }
                MoreDestination.SECURITY_SETTINGS -> {
                    SecuritySettingsScreen(
                        state = state,
                        member = member,
                        onSetBiometricEnabled = viewModel::setBiometricEnabled,
                        onSetBiometricPasswordFallback = viewModel::setBiometricPasswordFallback,
                        onSetLockOnBackground = viewModel::setLockOnBackground,
                        onChangeAdminPassword = viewModel::changeAdminPasswordFromSecurity,
                        onLockSessionNow = onLockSession
                    )
                }
                MoreDestination.SETTINGS -> {
                    SettingsAndStorageScreen(
                        state = state,
                        member = member,
                        storageStats = storageStats,
                        firestorePersistenceEnabled = viewModel.isFirestorePersistenceEnabled,
                        firestoreConnectionStatus = firestoreConnectionStatus,
                        compressedSnapshots = compressedSnapshots,
                        isFirebaseCompressedBusy = isFirebaseCompressedBusy,
                        isVerifyingFirebaseUploads = isVerifyingFirebaseUploads,
                        lastFirebaseVerifyAt = lastFirebaseVerifyAt,
                        firebaseConsoleCollectionUrl = viewModel.compressedSnapshotConsoleUrl(null),
                        snapshotConsoleUrlProvider = viewModel::compressedSnapshotConsoleUrl,
                        previewCompressedSnapshot = previewCompressedSnapshot,
                        jsonBackupPreview = jsonBackupPreview,
                        isJsonBackupBusy = isJsonBackupBusy,
                        isResettingData = isResettingData,
                        pairedBluetoothPrintersProvider = viewModel.escPosPrinter::listPairedBluetoothPrinters,
                        onSaveSettings = viewModel::saveSettings,
                        onUpdatePrinterConfig = viewModel::updatePrinterConfig,
                        onTestThermalPrint = viewModel::testThermalPrint,
                        onSetThemePalette = viewModel::setThemePalette,
                        onSetPinLock = viewModel::setPinLock,
                        onSetBiometric = viewModel::setBiometricEnabled,
                        onSyncNow = { viewModel.syncNow(silent = false) },
                        onTestFirestoreConnection = viewModel::testFirestoreConnection,
                        onCompressAndUploadToFirebase = viewModel::compressAndUploadToFirebase,
                        onUploadTextOnlyFileToFirebase = viewModel::uploadTextOnlyFileToFirebase,
                        onLoadCompressedSnapshots = viewModel::loadCompressedFirebaseSnapshots,
                        onVerifyCompressedUploads = viewModel::verifyCompressedUploadsOnServer,
                        onPreviewCompressedSnapshot = viewModel::previewCompressedFirebaseSnapshot,
                        onDismissPreviewSnapshot = viewModel::dismissPreviewCompressedSnapshot,
                        onShareCompressedSnapshot = viewModel::shareDecompressedFirebaseSnapshot,
                        onConfirmJsonImport = viewModel::confirmJsonBackupImport,
                        onDismissJsonPreview = viewModel::dismissJsonBackupPreview,
                        onResetAllStoreData = viewModel::resetAllStoreData,
                        onOpenCloudBackup = { onNavigate(MoreDestination.GOOGLE_DRIVE_BACKUP) },
                        onOpenLocalBackup = { onNavigate(MoreDestination.LOCAL_BACKUP) },
                        onOpenRestoreDatabase = { onNavigate(MoreDestination.RESTORE_DATABASE) },
                        onOpenCloudControl = { onNavigate(MoreDestination.CLOUD_CONTROL) },
                        onOpenSecuritySettings = { onNavigate(MoreDestination.SECURITY_SETTINGS) },
                        cloudGoogleAccountEmail = cloudGoogleAccountEmail,
                        onShareBackup = viewModel::createAndShareBackup,
                        onExportBackupUri = viewModel::exportBackupToUri,
                        onRestoreBackupUri = viewModel::restoreBackupFromUri,
                        onCompressAndClean = viewModel::compressAndCleanData,
                        onRefreshStorageStats = viewModel::refreshStorageStats,
                        onSignOut = viewModel::signOut
                    )
                }
            }
        }
    }
}

@Composable
private fun MoreMenuCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    ElevatedCard(
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.fillMaxWidth().clickable { onClick() }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = title, tint = accent)
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Filled.ArrowForwardIos, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
