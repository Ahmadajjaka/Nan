package com.example.ui.viewmodel

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.example.backup.BackupInspectionReport
import com.example.backup.BackupScheduler
import com.example.backup.BackupStage
import com.example.backup.BackupVaultConfig
import com.example.backup.DriveAuthOutcome
import com.example.backup.DriveBackupFile
import com.example.backup.DriveConsentRequiredException
import com.example.backup.GoogleDriveBackupRepository
import com.example.backup.LocalBackupDashboardStats
import com.example.backup.LocalSafBackupFile
import com.example.backup.LocalSafBackupManager
import com.example.backup.RestorePreview
import com.example.data.local.*
import com.example.data.preferences.AppPreferences
import com.example.data.preferences.PrinterConfig
import com.example.data.remote.CompressedSnapshotSummary
import com.example.data.remote.FirestoreConnectionStatus
import com.example.data.remote.FirestoreMigrationReport
import com.example.data.remote.FirestoreSyncRepository
import com.example.data.remote.MembershipResolution
import com.example.data.repository.AuthRepository
import com.example.data.repository.CartLineDraft
import com.example.data.repository.DatabaseSearchResult
import com.example.data.repository.StoreRepository
import com.example.domain.model.*
import com.example.imports.*
import com.example.utils.ArchivedMonthlyReportFile
import com.example.utils.BackupAndArchiveManager
import com.example.utils.ComprehensiveReportExporter
import com.example.utils.EscPosPrinterManager
import com.example.utils.InvoiceManualPrintOptions
import com.example.utils.JsonBackupPreview
import com.example.utils.JsonImportMode
import com.example.utils.PdfInvoiceGenerator
import com.example.utils.StorageStats
import com.example.voice.LocalAiModelManager
import com.example.voice.LocalAiModelSpec
import com.example.voice.ModelInstallState
import com.example.voice.VoiceMatchedOrderLine
import com.example.voice.VoiceParsedAction
import com.example.worker.SyncWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

sealed class VoiceUndoToken {
    data class CreatedProduct(val productId: String, val createdCategoryIdIfNew: String? = null) : VoiceUndoToken()
    data class UpdatedProduct(val previousSnapshot: ProductEntity, val createdCategoryIdIfNew: String? = null) : VoiceUndoToken()
    data class CreatedCategory(val categoryId: String) : VoiceUndoToken()
    data class UpdatedCategory(val previousSnapshot: CategoryEntity) : VoiceUndoToken()
    data class CreatedExpense(val expense: ExpenseEntity) : VoiceUndoToken()
    data class CreatedParty(val partyId: String, val isSupplier: Boolean) : VoiceUndoToken()
    data class AddedToCart(val previousCart: List<CartLineDraft>) : VoiceUndoToken()
}

data class VoiceExecutionBannerState(
    val id: String = UUID.randomUUID().toString(),
    val summaryAr: String,
    val canUndo: Boolean,
    val token: VoiceUndoToken? = null
)

data class CompressedSnapshotPreview(
    val snapshotId: String,
    val fileName: String,
    val content: String,
    val consoleUrl: String,
    val checksumSha256: String = "",
    val verifiedFromServer: Boolean = false
)

private data class SecurityPrefsTuple(
    val biometricEnabled: Boolean,
    val biometricAdminReady: Boolean,
    val biometricPasswordFallbackEnabled: Boolean,
    val lockOnBackground: Boolean,
    val adminPasswordConfigured: Boolean
)

private data class PrefsTail(
    val biometricEnabled: Boolean,
    val biometricAdminReady: Boolean,
    val biometricPasswordFallbackEnabled: Boolean,
    val lockOnBackground: Boolean,
    val adminPasswordConfigured: Boolean,
    val lastBackupAt: Long,
    val lastSyncAt: Long,
    val themePalette: AppThemePalette
)

private data class CloudPrefsTail(
    val firebaseEnabled: Boolean,
    val cloudLastError: String,
    val firestoreMigratedAt: Long,
    val activeLocalUserId: String
)

private data class LedgerExtras(
    val capitalEntries: List<CapitalEntryEntity>,
    val cashMovements: List<CashMovementEntity>,
    val notifications: List<AppNotificationEntity>,
    val unreadNotifications: Int
)

data class StoreDataState(
    val settings: StoreSettingsEntity = StoreSettingsEntity(),
    val categories: List<CategoryEntity> = emptyList(),
    val products: List<ProductEntity> = emptyList(),
    val exchangeRates: List<ExchangeRateEntity> = emptyList(),
    val customers: List<CustomerEntity> = emptyList(),
    val suppliers: List<SupplierEntity> = emptyList(),
    val invoices: List<InvoiceEntity> = emptyList(),
    val allInvoiceItems: List<InvoiceItemEntity> = emptyList(),
    val movements: List<StockMovementEntity> = emptyList(),
    val payments: List<PaymentEntity> = emptyList(),
    val debts: List<DebtEntity> = emptyList(),
    val expenses: List<ExpenseEntity> = emptyList(),
    val dailySummaries: List<DailySummaryEntity> = emptyList(),
    val monthlySummaries: List<MonthlySummaryEntity> = emptyList(),
    val auditLogs: List<AuditLogEntity> = emptyList(),
    val members: List<StoreMemberEntity> = emptyList(),
    val capitalEntries: List<CapitalEntryEntity> = emptyList(),
    val cashMovements: List<CashMovementEntity> = emptyList(),
    val notifications: List<AppNotificationEntity> = emptyList(),
    val unreadNotificationCount: Int = 0,
    val pendingSyncCount: Int = 0,
    val themeMode: ThemeMode = ThemeMode.LIGHT,
    val themePalette: AppThemePalette = AppThemePalette.DAYLIGHT_SLATE,
    val printerConfig: PrinterConfig = PrinterConfig(),
    val hasPinLock: Boolean = false,
    val biometricEnabled: Boolean = false,
    val biometricAdminReady: Boolean = false,
    val biometricPasswordFallbackEnabled: Boolean = true,
    val lockOnBackground: Boolean = false,
    val adminPasswordConfigured: Boolean = false,
    val lastBackupAt: Long = 0L,
    val lastSyncAt: Long = 0L,
    val firebaseEnabled: Boolean = false,
    val cloudLastError: String = "",
    val firestoreMigratedAt: Long = 0L,
    val activeLocalUserId: String = AlMamoDatabase.DEFAULT_LOCAL_ADMIN_ID
)

class MainViewModel(
    private val appContext: Context,
    private val currentUserId: String,
    private val storeRepository: StoreRepository,
    private val syncRepository: FirestoreSyncRepository,
    private val authRepository: AuthRepository,
    private val preferences: AppPreferences,
    val pdfGenerator: PdfInvoiceGenerator,
    val escPosPrinter: EscPosPrinterManager,
    val backupManager: BackupAndArchiveManager,
    private val localSafBackupManager: LocalSafBackupManager,
    private val driveBackupRepository: GoogleDriveBackupRepository,
    val firestoreDatabaseId: String = "",
    val isFirestorePersistenceEnabled: Boolean = true,
    val firebaseProjectId: String = "gen-lang-client-0298566366",
    val localAiModelManager: LocalAiModelManager? = null
) : ViewModel() {

    private val _membership = MutableStateFlow<MembershipResolution>(MembershipResolution.Loading)
    val membership: StateFlow<MembershipResolution> = _membership.asStateFlow()

    private val _isLocked = MutableStateFlow(false)
    val isLocked: StateFlow<Boolean> = _isLocked.asStateFlow()

    private val _snackbarMessage = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val snackbarMessage: SharedFlow<String> = _snackbarMessage.asSharedFlow()

    private val _storageStats = MutableStateFlow<StorageStats?>(null)
    val storageStats: StateFlow<StorageStats?> = _storageStats.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _firestoreConnectionStatus = MutableStateFlow<FirestoreConnectionStatus>(FirestoreConnectionStatus.Idle)
    val firestoreConnectionStatus: StateFlow<FirestoreConnectionStatus> = _firestoreConnectionStatus.asStateFlow()

    private val _compressedSnapshots = MutableStateFlow<List<CompressedSnapshotSummary>>(emptyList())
    val compressedSnapshots: StateFlow<List<CompressedSnapshotSummary>> = _compressedSnapshots.asStateFlow()

    private val _isFirebaseCompressedBusy = MutableStateFlow(false)
    val isFirebaseCompressedBusy: StateFlow<Boolean> = _isFirebaseCompressedBusy.asStateFlow()

    private val _isVerifyingFirebaseUploads = MutableStateFlow(false)
    val isVerifyingFirebaseUploads: StateFlow<Boolean> = _isVerifyingFirebaseUploads.asStateFlow()

    private val _lastFirebaseVerifyAt = MutableStateFlow<Long?>(null)
    val lastFirebaseVerifyAt: StateFlow<Long?> = _lastFirebaseVerifyAt.asStateFlow()

    private val _previewCompressedSnapshot = MutableStateFlow<CompressedSnapshotPreview?>(null)
    val previewCompressedSnapshot: StateFlow<CompressedSnapshotPreview?> = _previewCompressedSnapshot.asStateFlow()

    private val _isResettingData = MutableStateFlow(false)
    val isResettingData: StateFlow<Boolean> = _isResettingData.asStateFlow()

    private val _isJoiningInvite = MutableStateFlow(false)
    val isJoiningInvite: StateFlow<Boolean> = _isJoiningInvite.asStateFlow()

    private val _inviteJoinError = MutableStateFlow<String?>(null)
    val inviteJoinError: StateFlow<String?> = _inviteJoinError.asStateFlow()

    // Google Drive Encrypted Cloud Backup states (Admin-only)
    val backupVaultConfig: StateFlow<BackupVaultConfig> = driveBackupRepository.vaultConfig
    val backupStage: StateFlow<BackupStage> = driveBackupRepository.stage
    val backupLogs: StateFlow<List<BackupOperationLogEntity>> = driveBackupRepository.observeBackupLogs()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    private val _remoteDriveBackups = MutableStateFlow<List<DriveBackupFile>>(emptyList())
    val remoteDriveBackups: StateFlow<List<DriveBackupFile>> = _remoteDriveBackups.asStateFlow()

    private val _isLoadingRemoteBackups = MutableStateFlow(false)
    val isLoadingRemoteBackups: StateFlow<Boolean> = _isLoadingRemoteBackups.asStateFlow()

    private val _restorePreview = MutableStateFlow<RestorePreview?>(null)
    val restorePreview: StateFlow<RestorePreview?> = _restorePreview.asStateFlow()

    private val _pendingDriveConsent = MutableStateFlow<Pair<String, PendingIntent>?>(null)
    val pendingDriveConsent: StateFlow<Pair<String, PendingIntent>?> = _pendingDriveConsent.asStateFlow()

    // Local SAF SQLite Backup & Restore Dashboard states
    private val _localBackupDashboardStats = MutableStateFlow(LocalBackupDashboardStats())
    val localBackupDashboardStats: StateFlow<LocalBackupDashboardStats> = _localBackupDashboardStats.asStateFlow()

    private val _savedLocalBackups = MutableStateFlow<List<LocalSafBackupFile>>(emptyList())
    val savedLocalBackups: StateFlow<List<LocalSafBackupFile>> = _savedLocalBackups.asStateFlow()

    private val _localRestorePreview = MutableStateFlow<BackupInspectionReport?>(null)
    val localRestorePreview: StateFlow<BackupInspectionReport?> = _localRestorePreview.asStateFlow()

    private val _localSafOperationBusy = MutableStateFlow(false)
    val localSafOperationBusy: StateFlow<Boolean> = _localSafOperationBusy.asStateFlow()

    private val _lastIntegrityReport = MutableStateFlow<SqliteIntegrityReport?>(null)
    val lastIntegrityReport: StateFlow<SqliteIntegrityReport?> = _lastIntegrityReport.asStateFlow()

    private val _lastSafTestMessage = MutableStateFlow<String?>(null)
    val lastSafTestMessage: StateFlow<String?> = _lastSafTestMessage.asStateFlow()

    private val _isMigratingFromFirestore = MutableStateFlow(false)
    val isMigratingFromFirestore: StateFlow<Boolean> = _isMigratingFromFirestore.asStateFlow()

    private val _firestoreMigrationReport = MutableStateFlow<FirestoreMigrationReport?>(null)
    val firestoreMigrationReport: StateFlow<FirestoreMigrationReport?> = _firestoreMigrationReport.asStateFlow()

    private val _databaseSearchResult = MutableStateFlow(DatabaseSearchResult())
    val databaseSearchResult: StateFlow<DatabaseSearchResult> = _databaseSearchResult.asStateFlow()

    // Bulk Catalog XLSX / CSV Import states
    private val _isBulkImportBusy = MutableStateFlow(false)
    val isBulkImportBusy: StateFlow<Boolean> = _isBulkImportBusy.asStateFlow()

    private val _bulkParsedSpreadsheet = MutableStateFlow<ParsedSpreadsheet?>(null)
    val bulkParsedSpreadsheet: StateFlow<ParsedSpreadsheet?> = _bulkParsedSpreadsheet.asStateFlow()

    private val _bulkImportPreview = MutableStateFlow<CatalogImportPreview?>(null)
    val bulkImportPreview: StateFlow<CatalogImportPreview?> = _bulkImportPreview.asStateFlow()

    private val _bulkImportReport = MutableStateFlow<CatalogImportReport?>(null)
    val bulkImportReport: StateFlow<CatalogImportReport?> = _bulkImportReport.asStateFlow()

    // Full JSON Database Export / Import Preview & Mode states
    private val _jsonBackupPreview = MutableStateFlow<JsonBackupPreview?>(null)
    val jsonBackupPreview: StateFlow<JsonBackupPreview?> = _jsonBackupPreview.asStateFlow()

    private val _isJsonBackupBusy = MutableStateFlow(false)
    val isJsonBackupBusy: StateFlow<Boolean> = _isJsonBackupBusy.asStateFlow()

    // Comprehensive MAMO Accounting Archive & Export states
    private val reportExporter = ComprehensiveReportExporter(appContext)
    private val _archivedMonthlyReports = MutableStateFlow<List<ArchivedMonthlyReportFile>>(emptyList())
    val archivedMonthlyReports: StateFlow<List<ArchivedMonthlyReportFile>> = _archivedMonthlyReports.asStateFlow()

    private val _isAccountingExportBusy = MutableStateFlow(false)
    val isAccountingExportBusy: StateFlow<Boolean> = _isAccountingExportBusy.asStateFlow()

    // Local Offline AI & Voice Models + Instant Execution Undo states
    val localModelCatalog: List<LocalAiModelSpec>
        get() = localAiModelManager?.catalog.orEmpty()

    val localModelInstallStates: StateFlow<Map<String, ModelInstallState>> =
        localAiModelManager?.installStates ?: MutableStateFlow<Map<String, ModelInstallState>>(emptyMap()).asStateFlow()

    val activeVoiceModelId: StateFlow<String> =
        localAiModelManager?.activeVoiceModelId ?: MutableStateFlow("").asStateFlow()

    val voiceAutoExecuteEnabled: StateFlow<Boolean> = preferences.voiceAutoExecuteEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), true)

    private val _latestVoiceExecutionBanner = MutableStateFlow<VoiceExecutionBannerState?>(null)
    val latestVoiceExecutionBanner: StateFlow<VoiceExecutionBannerState?> = _latestVoiceExecutionBanner.asStateFlow()

    val cloudGoogleAccountEmail: StateFlow<String?> = authRepository.observeAuthState()
        .map { it?.email }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), authRepository.currentUser?.email)

    private var realtimeSyncJob: Job? = null
    private var activeRealtimeUid: String? = null
    private var activeRealtimeRole: String? = null
    private var activeRealtimeReports: Boolean = false

    // Quick POS Cart state
    private val _cartLines = MutableStateFlow<List<CartLineDraft>>(emptyList())
    val cartLines: StateFlow<List<CartLineDraft>> = _cartLines.asStateFlow()

    // Core store streams combined into StoreDataState
    private val corePart1 = combine(
        storeRepository.observeSettings().map { it ?: StoreSettingsEntity() },
        storeRepository.observeCategories(),
        storeRepository.observeProducts(),
        storeRepository.observeExchangeRates(),
        storeRepository.observeCustomers()
    ) { settings, cats, prods, rates, custs ->
        arrayOf(settings, cats, prods, rates, custs)
    }

    private val corePart2 = combine(
        storeRepository.observeSuppliers(),
        storeRepository.observeInvoices(),
        storeRepository.observeAllInvoiceItems(),
        storeRepository.observeAllMovements(),
        storeRepository.observePayments()
    ) { sups, invs, items, movs, pays ->
        arrayOf(sups, invs, items, movs, pays)
    }

    private val corePart3 = combine(
        storeRepository.observeDebts(),
        storeRepository.observeExpenses(),
        storeRepository.observeDailySummaries(),
        storeRepository.observeMonthlySummaries(),
        storeRepository.observeAuditLogs()
    ) { debts, exps, daily, monthly, logs ->
        arrayOf(debts, exps, daily, monthly, logs)
    }

    private val corePart4 = combine(
        storeRepository.observeMembers(),
        storeRepository.observePendingSyncCount(),
        preferences.themeMode,
        preferences.printerConfig,
        preferences.hasPinLock
    ) { members, syncCount, theme, printer, hasPin ->
        arrayOf(members, syncCount, theme, printer, hasPin)
    }

    private val corePart5 = combine(
        combine(
            preferences.biometricEnabled,
            preferences.biometricAdminReady,
            preferences.biometricPasswordFallbackEnabled,
            preferences.lockOnBackground,
            preferences.adminPasswordConfigured
        ) { bio, bioAdminReady, pwdFallback, lockBg, pwdConfigured ->
            SecurityPrefsTuple(bio, bioAdminReady, pwdFallback, lockBg, pwdConfigured)
        },
        preferences.lastBackupAt,
        preferences.lastSyncAt,
        preferences.themePalette
    ) { sec, backupAt, syncAt, palette ->
        PrefsTail(
            biometricEnabled = sec.biometricEnabled,
            biometricAdminReady = sec.biometricAdminReady,
            biometricPasswordFallbackEnabled = sec.biometricPasswordFallbackEnabled,
            lockOnBackground = sec.lockOnBackground,
            adminPasswordConfigured = sec.adminPasswordConfigured,
            lastBackupAt = backupAt,
            lastSyncAt = syncAt,
            themePalette = palette
        )
    }

    private val corePart6 = combine(
        storeRepository.observeCapitalEntries(),
        storeRepository.observeCashMovements(),
        storeRepository.observeNotifications(),
        storeRepository.observeUnreadNotificationCount()
    ) { capital, cash, notifications, unread ->
        LedgerExtras(capital, cash, notifications, unread)
    }

    private val corePart7 = combine(
        preferences.firebaseEnabled,
        preferences.cloudLastError,
        preferences.firestoreMigratedAt,
        preferences.activeLocalUserId
    ) { fbEnabled, cloudErr, migratedAt, activeLocalId ->
        CloudPrefsTail(fbEnabled, cloudErr, migratedAt, activeLocalId)
    }

    private val combinedExtras = combine(corePart5, corePart6, corePart7) { p5, p6, p7 ->
        Triple(p5, p6, p7)
    }

    @Suppress("UNCHECKED_CAST")
    val storeState: StateFlow<StoreDataState> = combine(
        corePart1, corePart2, corePart3, corePart4, combinedExtras
    ) { p1, p2, p3, p4, extras ->
        val (p5, p6, p7) = extras
        StoreDataState(
            settings = p1[0] as StoreSettingsEntity,
            categories = p1[1] as List<CategoryEntity>,
            products = p1[2] as List<ProductEntity>,
            exchangeRates = p1[3] as List<ExchangeRateEntity>,
            customers = p1[4] as List<CustomerEntity>,
            suppliers = p2[0] as List<SupplierEntity>,
            invoices = p2[1] as List<InvoiceEntity>,
            allInvoiceItems = p2[2] as List<InvoiceItemEntity>,
            movements = p2[3] as List<StockMovementEntity>,
            payments = p2[4] as List<PaymentEntity>,
            debts = p3[0] as List<DebtEntity>,
            expenses = p3[1] as List<ExpenseEntity>,
            dailySummaries = p3[2] as List<DailySummaryEntity>,
            monthlySummaries = p3[3] as List<MonthlySummaryEntity>,
            auditLogs = p3[4] as List<AuditLogEntity>,
            members = p4[0] as List<StoreMemberEntity>,
            capitalEntries = p6.capitalEntries,
            cashMovements = p6.cashMovements,
            notifications = p6.notifications,
            unreadNotificationCount = p6.unreadNotifications,
            pendingSyncCount = p4[1] as Int,
            themeMode = p4[2] as ThemeMode,
            themePalette = p5.themePalette,
            printerConfig = p4[3] as PrinterConfig,
            hasPinLock = p4[4] as Boolean,
            biometricEnabled = p5.biometricEnabled,
            biometricAdminReady = p5.biometricAdminReady,
            biometricPasswordFallbackEnabled = p5.biometricPasswordFallbackEnabled,
            lockOnBackground = p5.lockOnBackground,
            adminPasswordConfigured = p5.adminPasswordConfigured,
            lastBackupAt = p5.lastBackupAt,
            lastSyncAt = p5.lastSyncAt,
            firebaseEnabled = p7.firebaseEnabled,
            cloudLastError = p7.cloudLastError,
            firestoreMigratedAt = p7.firestoreMigratedAt,
            activeLocalUserId = p7.activeLocalUserId
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = StoreDataState()
    )

    val dashboardMetrics: StateFlow<DashboardMetrics> = storeState
        .map { state ->
            AnalyticsCalculator.computeDashboardMetrics(
                dailySummaries = state.dailySummaries,
                monthlySummaries = state.monthlySummaries,
                customers = state.customers,
                suppliers = state.suppliers,
                exchangeRates = state.exchangeRates,
                invoices = state.invoices,
                invoiceItems = state.allInvoiceItems,
                expenses = state.expenses
            )
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), DashboardMetrics())

    init {
        resolveSession()
        viewModelScope.launch {
            if (preferences.hasPinLock.first()) {
                _isLocked.value = true
            }
        }
        refreshStorageStats()
        refreshLocalBackupDashboard()
        refreshMonthlyArchives()
    }

    private fun stopRealtimeSync() {
        realtimeSyncJob?.cancel()
        realtimeSyncJob = null
        activeRealtimeUid = null
        activeRealtimeRole = null
        activeRealtimeReports = false
    }

    private fun startOrRestartRealtimeSync(member: StoreMemberEntity) {
        val isAdmin = member.role == "admin"
        val canViewReports = isAdmin || member.canViewReports
        if (realtimeSyncJob?.isActive == true &&
            activeRealtimeUid == member.id &&
            activeRealtimeRole == member.role &&
            activeRealtimeReports == canViewReports
        ) {
            return
        }
        realtimeSyncJob?.cancel()
        activeRealtimeUid = member.id
        activeRealtimeRole = member.role
        activeRealtimeReports = canViewReports

        realtimeSyncJob = syncRepository.startRealtimeSync(
            scope = viewModelScope,
            uid = member.id,
            isAdmin = isAdmin,
            canViewReports = canViewReports
        ) { updatedRes ->
            _membership.value = updatedRes
            when (updatedRes) {
                is MembershipResolution.Active -> startOrRestartRealtimeSync(updatedRes.member)
                is MembershipResolution.Suspended -> stopRealtimeSync()
                else -> Unit
            }
        }
    }

    fun clearInviteJoinError() {
        _inviteJoinError.value = null
    }

    fun resolveSession() {
        viewModelScope.launch(Dispatchers.IO) {
            _membership.value = MembershipResolution.Loading
            val ensuredAdmin = storeRepository.ensureDefaultLocalAdmin()
            val activeId = preferences.activeLocalUserId.first().ifBlank { currentUserId }
            val localMember = storeRepository.getMemberById(activeId)
                ?.takeIf { !it.deleted && it.active }
                ?: ensuredAdmin
            _membership.value = MembershipResolution.Active(localMember)

            val fbEnabled = preferences.firebaseEnabled.first()
            val fbUser = authRepository.currentUser
            if (fbEnabled && fbUser != null) {
                startOrRestartRealtimeSync(localMember.copy(id = fbUser.uid))
                syncNow(silent = true)
            } else {
                stopRealtimeSync()
            }
        }
    }

    fun joinWithInviteCode(code: String) {
        viewModelScope.launch {
            _isJoiningInvite.value = true
            _inviteJoinError.value = null
            val result = authRepository.joinWithInviteCode(code)
            _isJoiningInvite.value = false
            result.onSuccess { member ->
                _membership.value = MembershipResolution.Active(member)
                _snackbarMessage.tryEmit("تم الانضمام للمتجر بنجاح كـ عامل مبيعات")
                startOrRestartRealtimeSync(member)
                syncNow(silent = true)
            }.onFailure { err ->
                val msg = err.localizedMessage ?: "تعذّر الانضمام بالكود"
                _inviteJoinError.value = msg
                _snackbarMessage.tryEmit(msg)
            }
        }
    }

    fun unlockWithPin(pin: String, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val ok = preferences.verifyPin(pin)
            if (ok) _isLocked.value = false
            onResult(ok)
        }
    }

    fun unlockViaBiometric() {
        _isLocked.value = false
    }

    fun loginWithAccountPassword(
        targetMember: StoreMemberEntity,
        rawPassword: String,
        enableBiometricAfter: Boolean,
        onResult: (Boolean, String?) -> Unit
    ) {
        viewModelScope.launch {
            val clean = rawPassword.trim()
            val isAdminAccount = targetMember.role == "admin" || targetMember.isDefaultLocal

            if (isAdminAccount) {
                val configured = preferences.adminPasswordConfigured.first() || targetMember.localPinHash.isNotBlank()
                if (!configured) {
                    if (clean.length < 4) {
                        onResult(false, "أدخل كلمة مرور من 4 أحرف/أرقام على الأقل أو اضغط بصمة الهاتف")
                        return@launch
                    }
                    preferences.saveAdminPassword(clean, enableBiometricAfter)
                    storeRepository.updateLocalMemberPin(targetMember.id, clean)
                    preferences.setActiveLocalUserId(targetMember.id)
                    _isLocked.value = false
                    resolveSession()
                    onResult(true, null)
                } else {
                    val matchesMember = targetMember.localPinHash.isNotBlank() &&
                        storeRepository.verifyEmployeePin(targetMember, clean)
                    val matchesPrefs = preferences.verifyAdminPasswordStrict(clean)
                    if (matchesMember || matchesPrefs) {
                        if (enableBiometricAfter) preferences.setBiometricEnabled(true)
                        preferences.setActiveLocalUserId(targetMember.id)
                        _isLocked.value = false
                        resolveSession()
                        onResult(true, null)
                    } else {
                        onResult(false, "كلمة المرور غير صحيحة — يمكنك استخدام بصمة الهاتف للدخول أو التعيين")
                    }
                }
            } else {
                if (targetMember.localPinHash.isNotBlank() && !storeRepository.verifyEmployeePin(targetMember, clean)) {
                    onResult(false, "كلمة مرور الموظف غير صحيحة")
                    return@launch
                }
                if (targetMember.localPinHash.isBlank() && clean.length >= 4) {
                    storeRepository.updateLocalMemberPin(targetMember.id, clean)
                }
                preferences.setActiveLocalUserId(targetMember.id)
                _isLocked.value = false
                resolveSession()
                onResult(true, null)
            }
        }
    }

    /**
     * Called strictly after OS BiometricPrompt verification succeeds.
     * Binds/stores the Admin password if supplied, or binds fingerprint-backed unlock on fresh APK install.
     */
    fun loginOrClaimAdminWithBiometric(
        targetMember: StoreMemberEntity,
        optionalNewPassword: String?,
        onResult: (Boolean, String?) -> Unit
    ) {
        viewModelScope.launch {
            val cleanPwd = optionalNewPassword?.trim().orEmpty()
            val isAdminAccount = targetMember.role == "admin" || targetMember.isDefaultLocal
            if (isAdminAccount) {
                if (cleanPwd.length >= 4) {
                    preferences.saveAdminPassword(cleanPwd, enableBiometric = true)
                    storeRepository.updateLocalMemberPin(targetMember.id, cleanPwd)
                } else {
                    preferences.enrollAdminBiometricWithSealedSecret()
                }
            }
            preferences.setActiveLocalUserId(targetMember.id)
            _isLocked.value = false
            resolveSession()
            onResult(true, null)
        }
    }

    fun resetAdminPasswordAfterBiometric(
        targetMemberId: String,
        newPassword: String,
        enableBiometric: Boolean,
        onResult: (Boolean, String?) -> Unit
    ) {
        viewModelScope.launch {
            val clean = newPassword.trim()
            if (clean.length < 4) {
                onResult(false, "كلمة المرور يجب أن تكون 4 أحرف أو أرقام على الأقل")
                return@launch
            }
            preferences.saveAdminPassword(clean, enableBiometric)
            storeRepository.updateLocalMemberPin(targetMemberId, clean)
            preferences.setActiveLocalUserId(targetMemberId)
            _isLocked.value = false
            resolveSession()
            _snackbarMessage.tryEmit("تم تعيين كلمة مرور المدير وربطها بالبصمة بنجاح")
            onResult(true, null)
        }
    }

    fun createLocalAccountFromLogin(
        displayName: String,
        role: String,
        rawPassword: String,
        devicePrefix: String,
        enableBiometricForAdmin: Boolean,
        onResult: (Boolean, String?) -> Unit
    ) {
        viewModelScope.launch {
            val cleanName = displayName.trim()
            val cleanPwd = rawPassword.trim()
            if (cleanName.length < 2) {
                onResult(false, "أدخل اسم الحساب بالكامل")
                return@launch
            }
            if (cleanPwd.length < 4) {
                onResult(false, "كلمة المرور يجب أن تكون 4 أحرف أو أرقام على الأقل")
                return@launch
            }
            val actor = currentMemberOrFallback()
            val saved = storeRepository.saveLocalEmployee(
                existingId = null,
                displayName = cleanName,
                role = role,
                devicePrefix = devicePrefix.ifBlank { if (role == "admin") "A" else "W1" },
                rawPin = cleanPwd,
                active = true,
                canCreateSale = true,
                canViewCostPrice = role == "admin",
                canViewProfit = role == "admin",
                canEditPrices = role == "admin",
                canDeleteInvoice = role == "admin",
                canViewReports = role == "admin",
                actorUid = actor?.id ?: AlMamoDatabase.DEFAULT_LOCAL_ADMIN_ID,
                actorName = actor?.displayName ?: "أحمد نوار المامو"
            )
            if (role == "admin") {
                preferences.saveAdminPassword(cleanPwd, enableBiometricForAdmin)
            }
            preferences.setActiveLocalUserId(saved.id)
            _isLocked.value = false
            resolveSession()
            onResult(true, null)
        }
    }

    fun setPinLock(pin: String?) {
        viewModelScope.launch {
            preferences.setPin(pin)
            val actor = currentMemberOrFallback()
            if (actor != null && actor.role == "admin") {
                storeRepository.updateLocalMemberPin(actor.id, pin.orEmpty())
            }
            _snackbarMessage.tryEmit(if (pin.isNullOrBlank()) "تم إلغاء قفل الرمز" else "تم تفعيل قفل التطبيق")
        }
    }

    fun setBiometricEnabled(enabled: Boolean) {
        viewModelScope.launch {
            if (enabled) {
                preferences.enrollAdminBiometricWithSealedSecret()
                _snackbarMessage.tryEmit("تم تفعيل المصادقة بالبصمة لتسجيل الدخول")
            } else {
                preferences.setBiometricEnabled(false)
                _snackbarMessage.tryEmit("تم إلغاء تفعيل المصادقة بالبصمة — الدخول بكلمة المرور")
            }
        }
    }

    fun setBiometricPasswordFallback(enabled: Boolean) {
        viewModelScope.launch {
            preferences.setBiometricPasswordFallback(enabled)
            _snackbarMessage.tryEmit(
                if (enabled) "تم تفعيل الرجوع التلقائي لكلمة المرور عند فشل البصمة"
                else "تم إيقاف التحويل التلقائي لحقل كلمة المرور"
            )
        }
    }

    fun setLockOnBackground(enabled: Boolean) {
        viewModelScope.launch {
            preferences.setLockOnBackground(enabled)
            _snackbarMessage.tryEmit(
                if (enabled) "تم تفعيل قفل الجلسة تلقائياً عند مغادرة التطبيق"
                else "تم إلغاء القفل التلقائي عند تصغير التطبيق"
            )
        }
    }

    fun changeAdminPasswordFromSecurity(
        biometricVerified: Boolean,
        currentPassword: String,
        newPassword: String,
        keepBiometricEnabled: Boolean,
        onResult: (Boolean, String?) -> Unit
    ) {
        viewModelScope.launch {
            val actor = currentMemberOrFallback()
            if (actor == null || actor.role != "admin") {
                onResult(false, "هذا الإجراء متاح لحساب المدير فقط")
                return@launch
            }
            val cleanNew = newPassword.trim()
            if (cleanNew.length < 4) {
                onResult(false, "كلمة المرور الجديدة يجب أن تكون 4 أحرف/أرقام على الأقل")
                return@launch
            }
            val alreadyConfigured = preferences.adminPasswordConfigured.first() || actor.localPinHash.isNotBlank()
            if (alreadyConfigured && !biometricVerified) {
                val cleanCur = currentPassword.trim()
                val matchesMember = actor.localPinHash.isNotBlank() && storeRepository.verifyEmployeePin(actor, cleanCur)
                val matchesPrefs = preferences.verifyAdminPasswordStrict(cleanCur)
                if (!matchesMember && !matchesPrefs) {
                    onResult(false, "كلمة المرور الحالية غير صحيحة — تحقّق بالبصمة أو أدخل كلمة السر الصحيحة")
                    return@launch
                }
            }
            preferences.saveAdminPassword(cleanNew, keepBiometricEnabled)
            storeRepository.updateLocalMemberPin(actor.id, cleanNew)
            _snackbarMessage.tryEmit("تم تحديث كلمة مرور المدير بنجاح")
            onResult(true, null)
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { preferences.setThemeMode(mode) }
    }

    fun setThemePalette(palette: AppThemePalette) {
        viewModelScope.launch { preferences.setThemePalette(palette) }
    }

    private fun currentMemberOrFallback(): StoreMemberEntity? {
        return (membership.value as? MembershipResolution.Active)?.member
    }

    private fun actorName(): String =
        currentMemberOrFallback()?.displayName
            ?: authRepository.currentUser?.displayName
            ?: "المستخدم"

    fun syncNow(silent: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) {
            if (!preferences.firebaseEnabled.first()) {
                if (!silent) {
                    _snackbarMessage.tryEmit("الاتصال السحابي (Firebase) متوقف — جميع البيانات محفوظة محلياً في SQLite")
                }
                return@launch
            }
            if (authRepository.currentUser == null) {
                if (!silent) {
                    _snackbarMessage.tryEmit("يرجى ربط حساب Google من (إدارة الاتصال السحابي) للمزامنة")
                }
                return@launch
            }
            _isSyncing.value = true
            val res = syncRepository.syncPendingQueueAndPull()
            _isSyncing.value = false
            if (!silent) {
                res.onSuccess { count ->
                    _snackbarMessage.tryEmit("تمت المزامنة السحابية ($count عملية)")
                }.onFailure {
                    _snackbarMessage.tryEmit("تعذّرت المزامنة حالياً، سيتم الحفظ محلياً في SQLite")
                }
            }
        }
    }

    fun saveExchangeRate(
        rate: Double,
        note: String = "",
        dateKey: String = CurrencyUtils.todayDateKey()
    ) {
        viewModelScope.launch {
            runCatching {
                storeRepository.saveExchangeRate(rate, note, currentUserId, actorName(), dateKey)
            }.onSuccess {
                _snackbarMessage.tryEmit("تم تحديث سعر الصرف لتاريخ $dateKey")
                syncNow(silent = true)
            }.onFailure {
                _snackbarMessage.tryEmit(it.localizedMessage ?: "خطأ في حفظ سعر الصرف")
            }
        }
    }

    fun saveCategory(name: String, iconKey: String = "hardware") {
        viewModelScope.launch {
            runCatching {
                storeRepository.saveCategory(name, iconKey, currentUserId, actorName())
            }.onSuccess {
                _snackbarMessage.tryEmit("تمت إضافة الفئة")
                syncNow(silent = true)
            }.onFailure {
                _snackbarMessage.tryEmit(it.localizedMessage ?: "تعذّرت إضافة الفئة")
            }
        }
    }

    fun renameCategory(categoryId: String, newName: String) {
        viewModelScope.launch {
            runCatching {
                storeRepository.renameCategory(categoryId, newName, currentUserId, actorName())
            }.onSuccess {
                _snackbarMessage.tryEmit("تم تعديل اسم التصنيف إلى: $newName")
                syncNow(silent = true)
            }.onFailure {
                _snackbarMessage.tryEmit(it.localizedMessage ?: "تعذّر تعديل التصنيف")
            }
        }
    }

    fun moveProductToCategory(productId: String, targetCategoryId: String) {
        viewModelScope.launch {
            runCatching {
                storeRepository.moveProductToCategory(productId, targetCategoryId, currentUserId, actorName())
            }.onSuccess {
                _snackbarMessage.tryEmit("تم نقل الصنف إلى التصنيف المختار")
                syncNow(silent = true)
            }.onFailure {
                _snackbarMessage.tryEmit(it.localizedMessage ?: "تعذّر نقل الصنف")
            }
        }
    }

    fun moveAllCategoryProducts(fromCategoryId: String, toCategoryId: String) {
        viewModelScope.launch {
            runCatching {
                storeRepository.moveAllCategoryProducts(fromCategoryId, toCategoryId, currentUserId, actorName())
            }.onSuccess { count ->
                _snackbarMessage.tryEmit("تم نقل $count صنف إلى التصنيف الهدف")
                syncNow(silent = true)
            }.onFailure {
                _snackbarMessage.tryEmit(it.localizedMessage ?: "تعذّر نقل الأصناف")
            }
        }
    }

    fun saveProduct(product: ProductEntity, isNew: Boolean) {
        viewModelScope.launch {
            runCatching {
                storeRepository.saveProduct(product, currentUserId, actorName(), isNew)
            }.onSuccess {
                _snackbarMessage.tryEmit(if (isNew) "تمت إضافة الصنف" else "تم تحديث الصنف")
                syncNow(silent = true)
            }.onFailure {
                _snackbarMessage.tryEmit(it.localizedMessage ?: "تعذّر حفظ الصنف")
            }
        }
    }

    fun bulkReprice(categoryId: String?, percentDelta: Double) {
        viewModelScope.launch {
            val count = storeRepository.bulkRepriceProducts(categoryId, percentDelta, currentUserId, actorName())
            _snackbarMessage.tryEmit("تم إعادة تسعير $count صنف")
            syncNow(silent = true)
        }
    }

    fun recordStocktake(productId: String, actualQty: Double, note: String) {
        viewModelScope.launch {
            storeRepository.recordStocktake(productId, actualQty, note, currentUserId, actorName())
            _snackbarMessage.tryEmit("تم تسجيل نتيجة الجرد")
            syncNow(silent = true)
        }
    }

    fun commitPhysicalStocktakeBatch(adjustments: Map<String, Double>, note: String) {
        if (adjustments.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                storeRepository.commitPhysicalStocktakeBatch(
                    adjustments = adjustments.entries.map { it.key to it.value },
                    note = note,
                    actorUid = currentUserId,
                    actorName = actorName()
                )
            }.onSuccess { updatedCount ->
                _snackbarMessage.tryEmit("تم اعتماد الجرد الفعلي وتحديث $updatedCount صنف في قاعدة البيانات")
                scheduleDebouncedDriveBackupIfAdmin()
                syncNow(silent = true)
            }.onFailure { err ->
                _snackbarMessage.tryEmit(err.localizedMessage ?: "تعذّر حفظ نتائج الجرد الفعلي")
            }
        }
    }

    // Cart Management
    fun addToCart(product: ProductEntity, useWholesale: Boolean = false) {
        val current = _cartLines.value.toMutableList()
        val idx = current.indexOfFirst { it.product.id == product.id && it.useWholesaleUnit == useWholesale }
        if (idx >= 0) {
            current[idx] = current[idx].copy(quantity = current[idx].quantity + 1.0)
        } else {
            current.add(CartLineDraft(product = product, quantity = 1.0, useWholesaleUnit = useWholesale))
        }
        _cartLines.value = current
    }

    fun addVoiceCartLines(lines: List<VoiceMatchedOrderLine>) {
        if (lines.isEmpty()) return
        val current = _cartLines.value.toMutableList()
        for (line in lines) {
            val useWholesale = line.unit == line.product.wholesaleUnit && line.product.wholesalePrice > 0.0
            val idx = current.indexOfFirst { it.product.id == line.product.id && it.useWholesaleUnit == useWholesale }
            if (idx >= 0) {
                current[idx] = current[idx].copy(quantity = current[idx].quantity + line.quantity)
            } else {
                current.add(
                    CartLineDraft(
                        product = line.product,
                        quantity = line.quantity,
                        useWholesaleUnit = useWholesale,
                        customUnitPriceUsd = line.customUnitPrice
                    )
                )
            }
        }
        _cartLines.value = current
        _snackbarMessage.tryEmit("تمت إضافة ${lines.size} صنف للسلة من الإدخال الصوتي")
    }

    fun addProductByBarcode(barcode: String): Boolean {
        val clean = barcode.trim()
        val prod = storeState.value.products.firstOrNull {
            it.barcode.equals(clean, ignoreCase = true) || it.sku.equals(clean, ignoreCase = true)
        }
        return if (prod != null) {
            addToCart(prod)
            true
        } else {
            _snackbarMessage.tryEmit("لم يتم العثور على صنف بالباركود: $clean")
            false
        }
    }

    fun updateCartLine(
        productId: String,
        useWholesale: Boolean,
        quantity: Double,
        customUnitPriceUsd: Double? = null,
        discountUsd: Double = 0.0
    ) {
        val current = _cartLines.value.toMutableList()
        val idx = current.indexOfFirst { it.product.id == productId && it.useWholesaleUnit == useWholesale }
        if (idx >= 0) {
            if (quantity <= 0.0) {
                current.removeAt(idx)
            } else {
                current[idx] = current[idx].copy(
                    quantity = quantity,
                    customUnitPriceUsd = customUnitPriceUsd,
                    discountUsd = discountUsd
                )
            }
            _cartLines.value = current
        }
    }

    fun clearCart() {
        _cartLines.value = emptyList()
    }

    fun checkoutInvoice(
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
        shouldPrintAfter: Boolean = false,
        onInvoiceCreated: (InvoiceEntity) -> Unit = {}
    ) {
        viewModelScope.launch {
            val member = currentMemberOrFallback()
            val rate = dashboardMetrics.value.latestRateSypPerUsd
            runCatching {
                storeRepository.createInvoice(
                    invoiceType = invoiceType,
                    lines = lines,
                    partyId = partyId,
                    partyName = partyName,
                    paymentMethod = paymentMethod,
                    invoiceCurrency = invoiceCurrency,
                    exchangeRateSnapshot = rate,
                    invoiceDiscountInCurrency = discountInCurrency,
                    paidAmountInCurrency = paidInCurrency,
                    dueDate = dueDate,
                    notes = notes,
                    devicePrefix = member?.devicePrefix ?: "A",
                    actorUid = currentUserId,
                    actorName = actorName()
                )
            }.onSuccess { invoice ->
                if (invoiceType == InvoiceType.SALE) clearCart()
                _snackbarMessage.tryEmit("تم حفظ الفاتورة #${invoice.invoiceNumber}")
                onInvoiceCreated(invoice)
                if (shouldPrintAfter) {
                    printInvoiceAuto(invoice)
                }
                scheduleDebouncedDriveBackupIfAdmin()
                syncNow(silent = true)
            }.onFailure { err ->
                _snackbarMessage.tryEmit(err.localizedMessage ?: "تعذّر حفظ الفاتورة")
            }
        }
    }

    fun cancelInvoice(invoiceId: String) {
        viewModelScope.launch {
            storeRepository.cancelInvoice(invoiceId, currentUserId, actorName())
            _snackbarMessage.tryEmit("تم إلغاء الفاتورة وإرجاع المخزون")
            syncNow(silent = true)
        }
    }

    private fun resolvePartyContact(state: StoreDataState, invoice: InvoiceEntity): Pair<String, String> {
        val invType = InvoiceType.fromString(invoice.invoiceType)
        val isSupplier = invType == InvoiceType.PURCHASE || invType == InvoiceType.PURCHASE_RETURN
        return if (isSupplier) {
            val s = state.suppliers.firstOrNull { it.id == invoice.partyId }
                ?: state.suppliers.firstOrNull { it.name == invoice.partyName }
            (s?.phone.orEmpty()) to (s?.address.orEmpty())
        } else {
            val c = state.customers.firstOrNull { it.id == invoice.partyId }
                ?: state.customers.firstOrNull { it.name == invoice.partyName }
            (c?.phone.orEmpty()) to (c?.address.orEmpty())
        }
    }

    fun printInvoiceAuto(
        invoice: InvoiceEntity,
        manualOptions: InvoiceManualPrintOptions = InvoiceManualPrintOptions()
    ) {
        viewModelScope.launch {
            runCatching {
                val state = storeState.value
                val items = state.allInvoiceItems.filter { it.invoiceId == invoice.id }
                val numeralStyle = NumeralStyle.fromString(state.settings.numeralStyle)
                val (partyPhone, partyAddress) = resolvePartyContact(state, invoice)
                if (state.printerConfig.mode == "A4_PDF") {
                    val pdfFile = withContext(Dispatchers.IO) {
                        pdfGenerator.generateInvoicePdf(
                            invoice = invoice,
                            items = items,
                            settings = state.settings,
                            numeralStyle = numeralStyle,
                            partyPhone = partyPhone,
                            partyAddress = partyAddress,
                            manualOptions = manualOptions
                        )
                    }
                    pdfGenerator.printPdfViaAndroidPrintManager(pdfFile, "فاتورة_${invoice.invoiceNumber}")
                        .onFailure { err ->
                            _snackbarMessage.tryEmit(err.localizedMessage ?: "تعذّرت طباعة الفاتورة")
                        }
                } else {
                    val res = escPosPrinter.printEscPos(
                        config = state.printerConfig,
                        invoice = invoice,
                        items = items,
                        settings = state.settings,
                        numeralStyle = numeralStyle,
                        manualOptions = manualOptions
                    )
                    res.onSuccess { msg -> _snackbarMessage.tryEmit(msg) }
                        .onFailure { err -> _snackbarMessage.tryEmit(err.localizedMessage ?: "تعذّرت الطباعة الحرارية") }
                }
            }.onFailure { err ->
                _snackbarMessage.tryEmit(err.localizedMessage ?: "تعذّر تجهيز الفاتورة للطباعة")
            }
        }
    }

    fun shareInvoicePdf(
        invoice: InvoiceEntity,
        manualOptions: InvoiceManualPrintOptions = InvoiceManualPrintOptions()
    ) {
        viewModelScope.launch {
            runCatching {
                val state = storeState.value
                val items = state.allInvoiceItems.filter { it.invoiceId == invoice.id }
                val numeralStyle = NumeralStyle.fromString(state.settings.numeralStyle)
                val (partyPhone, partyAddress) = resolvePartyContact(state, invoice)
                val file = withContext(Dispatchers.IO) {
                    pdfGenerator.generateInvoicePdf(
                        invoice = invoice,
                        items = items,
                        settings = state.settings,
                        numeralStyle = numeralStyle,
                        partyPhone = partyPhone,
                        partyAddress = partyAddress,
                        manualOptions = manualOptions
                    )
                }
                pdfGenerator.shareFile(file).onFailure { err ->
                    _snackbarMessage.tryEmit(err.localizedMessage ?: "تعذّرت مشاركة الفاتورة PDF")
                }
            }.onFailure { err ->
                _snackbarMessage.tryEmit(err.localizedMessage ?: "تعذّر إنشاء ملف PDF")
            }
        }
    }

    fun testThermalPrint() {
        viewModelScope.launch {
            runCatching {
                val state = storeState.value
                val numeralStyle = NumeralStyle.fromString(state.settings.numeralStyle)
                val res = escPosPrinter.printEscPos(
                    config = state.printerConfig,
                    invoice = null,
                    items = emptyList(),
                    settings = state.settings,
                    numeralStyle = numeralStyle
                )
                res.onSuccess { _snackbarMessage.tryEmit(it) }
                    .onFailure { _snackbarMessage.tryEmit(it.localizedMessage ?: "فشل اختبار الطابعة") }
            }.onFailure { err ->
                _snackbarMessage.tryEmit(err.localizedMessage ?: "فشل اختبار الطابعة")
            }
        }
    }

    fun saveCustomer(customer: CustomerEntity, isNew: Boolean) {
        viewModelScope.launch {
            storeRepository.saveCustomer(customer, currentUserId, actorName(), isNew)
            _snackbarMessage.tryEmit("تم حفظ بيانات الزبون")
            syncNow(silent = true)
        }
    }

    fun saveSupplier(supplier: SupplierEntity, isNew: Boolean) {
        viewModelScope.launch {
            storeRepository.saveSupplier(supplier, currentUserId, actorName(), isNew)
            _snackbarMessage.tryEmit("تم حفظ بيانات المورّد")
            syncNow(silent = true)
        }
    }

    fun recordDebtPayment(
        partyType: PartyType,
        partyId: String,
        partyName: String,
        amount: Double,
        currency: CurrencyCode,
        note: String
    ) {
        viewModelScope.launch {
            val rate = dashboardMetrics.value.latestRateSypPerUsd
            runCatching {
                storeRepository.recordDebtPayment(
                    partyType, partyId, partyName, amount, currency, rate, note, currentUserId, actorName()
                )
            }.onSuccess {
                _snackbarMessage.tryEmit("تم تسجيل الدفعة وتحديث الرصيد")
                scheduleDebouncedDriveBackupIfAdmin()
                syncNow(silent = true)
            }.onFailure {
                _snackbarMessage.tryEmit(it.localizedMessage ?: "تعذّر تسجيل الدفعة")
            }
        }
    }

    fun addExpense(
        category: String,
        title: String,
        amount: Double,
        currency: CurrencyCode,
        receiptUri: String,
        note: String,
        entryType: ExpenseEntryType = ExpenseEntryType.EXPENSE,
        expenseDateKey: String = CurrencyUtils.todayDateKey(),
        paymentMethod: String = "نقدي"
    ) {
        viewModelScope.launch {
            val rate = AnalyticsCalculator.resolveRateForDate(
                expenseDateKey,
                storeState.value.exchangeRates,
                dashboardMetrics.value.latestRateSypPerUsd
            )
            runCatching {
                storeRepository.addExpense(
                    category = category,
                    title = title,
                    amount = amount,
                    currency = currency,
                    exchangeRate = rate,
                    receiptUri = receiptUri,
                    note = note,
                    actorUid = currentUserId,
                    actorName = actorName(),
                    entryType = entryType,
                    expenseDateKey = expenseDateKey,
                    paymentMethod = paymentMethod
                )
            }.onSuccess {
                val msg = if (entryType == ExpenseEntryType.OWNER_WITHDRAWAL) {
                    "تم تسجيل السحب الشخصي للمالك"
                } else {
                    "تم تسجيل المصروف"
                }
                _snackbarMessage.tryEmit(msg)
                scheduleDebouncedDriveBackupIfAdmin()
                syncNow(silent = true)
            }.onFailure {
                _snackbarMessage.tryEmit(it.localizedMessage ?: "تعذّر حفظ العملية")
            }
        }
    }

    fun closeDailyCash(openingUsd: Double, countedUsd: Double) {
        viewModelScope.launch {
            val todayKey = CurrencyUtils.todayDateKey()
            storeRepository.closeDailyCashDrawer(todayKey, openingUsd, countedUsd, currentUserId, actorName())
            _snackbarMessage.tryEmit("تم الإقفال اليومي ومطابقة الصندوق")
            syncNow(silent = true)
        }
    }

    fun saveSettings(settings: StoreSettingsEntity) {
        viewModelScope.launch {
            storeRepository.saveSettings(settings, currentUserId, actorName())
            _snackbarMessage.tryEmit("تم حفظ الإعدادات")
            syncNow(silent = true)
        }
    }

    fun updatePrinterConfig(config: PrinterConfig) {
        viewModelScope.launch {
            preferences.updatePrinterConfig(config)
            _snackbarMessage.tryEmit("تم حفظ إعدادات الطابعة")
        }
    }

    fun createWorkerInvite(devicePrefix: String, onCodeReady: (String) -> Unit) {
        viewModelScope.launch {
            syncRepository.createWorkerInvite(devicePrefix)
                .onSuccess { code ->
                    _snackbarMessage.tryEmit("تم إنشاء كود الدعوة: $code")
                    onCodeReady(code)
                }
                .onFailure { err ->
                    _snackbarMessage.tryEmit(err.localizedMessage ?: "تعذّر إنشاء الدعوة")
                }
        }
    }

    fun refreshRemoteMembers() {
        syncNow(silent = true)
    }

    fun updateWorkerMember(member: StoreMemberEntity) {
        viewModelScope.launch {
            syncRepository.updateMemberPermissions(member)
                .onSuccess { _snackbarMessage.tryEmit("تم تحديث صلاحيات ${member.displayName}") }
                .onFailure { _snackbarMessage.tryEmit(it.localizedMessage ?: "تم التحديث محلياً (تعذّر التحديث السحابي)") }
        }
    }

    fun revokeWorker(memberUid: String) {
        viewModelScope.launch {
            syncRepository.revokeAndDeleteWorker(memberUid)
                .onSuccess { _snackbarMessage.tryEmit("تم إيقاف وحذف العامل") }
                .onFailure { _snackbarMessage.tryEmit(it.localizedMessage ?: "تعذّر حذف العامل") }
        }
    }

    // --- SQLite-First Local Operations: Employees, Capital, Product Delete, Notifications, Search ---

    fun switchLocalEmployee(
        memberId: String,
        pinInput: String = "",
        onResult: (Boolean, String?) -> Unit = { _, _ -> }
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val target = storeRepository.getMemberById(memberId)
            if (target == null || target.deleted || !target.active) {
                withContext(Dispatchers.Main) { onResult(false, "الحساب غير نشط") }
                return@launch
            }
            if (!storeRepository.verifyEmployeePin(target, pinInput)) {
                withContext(Dispatchers.Main) { onResult(false, "رمز PIN غير صحيح لهذا الموظف") }
                return@launch
            }
            preferences.setActiveLocalUserId(target.id)
            _membership.value = MembershipResolution.Active(target)
            _snackbarMessage.tryEmit("تم التبديل إلى حساب: ${target.displayName}")
            withContext(Dispatchers.Main) { onResult(true, null) }
        }
    }

    fun saveLocalEmployee(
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
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                storeRepository.saveLocalEmployee(
                    existingId = existingId,
                    displayName = displayName,
                    role = role,
                    devicePrefix = devicePrefix,
                    rawPin = rawPin,
                    active = active,
                    canCreateSale = canCreateSale,
                    canViewCostPrice = canViewCostPrice,
                    canViewProfit = canViewProfit,
                    canEditPrices = canEditPrices,
                    canDeleteInvoice = canDeleteInvoice,
                    canViewReports = canViewReports,
                    actorUid = currentUserId,
                    actorName = actorName()
                )
            }.onSuccess { saved ->
                _snackbarMessage.tryEmit("تم حفظ الموظف محلياً: ${saved.displayName}")
            }.onFailure { err ->
                _snackbarMessage.tryEmit(err.localizedMessage ?: "تعذّر حفظ بيانات الموظف")
            }
        }
    }

    fun deleteLocalEmployee(memberId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                storeRepository.deleteLocalEmployee(memberId, currentUserId, actorName())
            }.onSuccess {
                _snackbarMessage.tryEmit("تم حذف الموظف محلياً")
            }.onFailure { err ->
                _snackbarMessage.tryEmit(err.localizedMessage ?: "تعذّر حذف الموظف")
            }
        }
    }

    fun addCapitalEntry(
        entryType: String,
        amount: Double,
        currency: CurrencyCode,
        note: String
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val rate = dashboardMetrics.value.latestRateSypPerUsd
            runCatching {
                storeRepository.addCapitalEntry(
                    entryType = entryType,
                    amount = amount,
                    currency = currency,
                    exchangeRate = rate,
                    note = note,
                    actorUid = currentUserId,
                    actorName = actorName()
                )
            }.onSuccess {
                _snackbarMessage.tryEmit("تم تسجيل حركة رأس المال في الصندوق المحلي")
            }.onFailure { err ->
                _snackbarMessage.tryEmit(err.localizedMessage ?: "تعذّر تسجيل حركة رأس المال")
            }
        }
    }

    fun deleteProduct(productId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                storeRepository.deleteProduct(productId, currentUserId, actorName())
            }.onSuccess {
                _snackbarMessage.tryEmit("تم حذف الصنف من SQLite")
            }.onFailure { err ->
                _snackbarMessage.tryEmit(err.localizedMessage ?: "تعذّر حذف الصنف")
            }
        }
    }

    fun markNotificationRead(id: String) {
        viewModelScope.launch(Dispatchers.IO) {
            storeRepository.markNotificationRead(id)
        }
    }

    fun markAllNotificationsRead() {
        viewModelScope.launch(Dispatchers.IO) {
            storeRepository.markAllNotificationsRead()
        }
    }

    fun searchDatabase(query: String) {
        viewModelScope.launch(Dispatchers.IO) {
            _databaseSearchResult.value = storeRepository.searchDatabase(query)
        }
    }

    fun createAndShareBackup() {
        viewModelScope.launch {
            runCatching { backupManager.createLocalBackupFile() }
                .onSuccess { file ->
                    refreshStorageStats()
                    pdfGenerator.shareFile(file, "application/json", "مشاركة أو رفع النسخة الاحتياطية")
                }
                .onFailure { _snackbarMessage.tryEmit("فشل إنشاء النسخة الاحتياطية") }
        }
    }

    fun exportBackupToUri(uri: Uri) {
        viewModelScope.launch {
            _isJsonBackupBusy.value = true
            backupManager.exportBackupToUri(uri)
                .onSuccess { count ->
                    refreshStorageStats()
                    _snackbarMessage.tryEmit("تم تصدير قاعدة البيانات بصيغة JSON بنجاح ($count سجل)")
                }
                .onFailure { err ->
                    _snackbarMessage.tryEmit(err.localizedMessage ?: "فشل تصدير النسخة الاحتياطية JSON")
                }
            _isJsonBackupBusy.value = false
        }
    }

    fun inspectJsonBackupForImport(uri: Uri) {
        viewModelScope.launch {
            _isJsonBackupBusy.value = true
            val name = resolveFileNameFromUri(uri)
            backupManager.inspectJsonBackupFromUri(uri, name)
                .onSuccess { preview ->
                    _jsonBackupPreview.value = preview
                }
                .onFailure { err ->
                    _snackbarMessage.tryEmit(err.localizedMessage ?: "ملف JSON غير صالح للاستيراد")
                }
            _isJsonBackupBusy.value = false
        }
    }

    fun confirmJsonBackupImport(mode: JsonImportMode) {
        val preview = _jsonBackupPreview.value ?: return
        viewModelScope.launch {
            _isJsonBackupBusy.value = true
            backupManager.importJsonBackupText(preview.rawJson, mode)
                .onSuccess { res ->
                    _jsonBackupPreview.value = null
                    refreshStorageStats()
                    refreshLocalBackupDashboard()
                    val modeLabel = if (mode == JsonImportMode.FULL_REPLACE) "الاستبدال الكامل" else "الدمج والتحديث"
                    _snackbarMessage.tryEmit("تم استيراد JSON ($modeLabel): ${res.restoredCount} سجل • نسخة أمان: ${res.safetyBackupFile.name}")
                }
                .onFailure { err ->
                    _snackbarMessage.tryEmit(err.localizedMessage ?: "فشل استيراد ملف JSON وبقيت البيانات الحالية سليمة")
                }
            _isJsonBackupBusy.value = false
        }
    }

    fun dismissJsonBackupPreview() {
        _jsonBackupPreview.value = null
    }

    fun restoreBackupFromUri(uri: Uri) {
        inspectJsonBackupForImport(uri)
    }

    // --- MAMO Comprehensive Accounting PDF / CSV / Charts / Monthly Archives ---

    fun refreshMonthlyArchives() {
        viewModelScope.launch(Dispatchers.IO) {
            _archivedMonthlyReports.value = reportExporter.listMonthlyArchives()
        }
    }

    fun exportComprehensiveMonthlyPdf(
        snapshot: ComprehensiveAccountingSnapshot,
        printDirectly: Boolean = false
    ) {
        viewModelScope.launch {
            _isAccountingExportBusy.value = true
            val state = storeState.value
            val primaryCurrency = CurrencyCode.fromString(state.settings.primaryCurrency)
            val numeralStyle = NumeralStyle.fromString(state.settings.numeralStyle)
            runCatching {
                withContext(Dispatchers.IO) {
                    reportExporter.generateMonthlyReportPdf(snapshot, state.settings, primaryCurrency, numeralStyle)
                }
            }.onSuccess { file ->
                if (printDirectly) {
                    pdfGenerator.printPdfViaAndroidPrintManager(file, "تقرير_شهري_${snapshot.filter.monthKey}")
                        .onFailure { _snackbarMessage.tryEmit(it.localizedMessage ?: "تعذّرت الطباعة") }
                } else {
                    pdfGenerator.shareFile(file, "application/pdf", "مشاركة / حفظ التقرير الشهري PDF")
                }
            }.onFailure { err ->
                _snackbarMessage.tryEmit(err.localizedMessage ?: "تعذّر إنشاء ملف التقرير الشهري PDF")
            }
            _isAccountingExportBusy.value = false
        }
    }

    fun exportWarehouseStocktakePdf(
        snapshot: ComprehensiveAccountingSnapshot,
        filterLabel: String,
        printDirectly: Boolean = false
    ) {
        viewModelScope.launch {
            _isAccountingExportBusy.value = true
            val state = storeState.value
            val primaryCurrency = CurrencyCode.fromString(state.settings.primaryCurrency)
            val numeralStyle = NumeralStyle.fromString(state.settings.numeralStyle)
            runCatching {
                withContext(Dispatchers.IO) {
                    reportExporter.generateStocktakePdf(snapshot, state.settings, primaryCurrency, numeralStyle, filterLabel)
                }
            }.onSuccess { file ->
                if (printDirectly) {
                    pdfGenerator.printPdfViaAndroidPrintManager(file, "جرد_المستودع_المامو")
                        .onFailure { _snackbarMessage.tryEmit(it.localizedMessage ?: "تعذّرت طباعة الجرد") }
                } else {
                    pdfGenerator.shareFile(file, "application/pdf", "مشاركة / حفظ تقرير الجرد PDF")
                }
            }.onFailure { err ->
                _snackbarMessage.tryEmit(err.localizedMessage ?: "تعذّر إنشاء PDF الجرد")
            }
            _isAccountingExportBusy.value = false
        }
    }

    fun exportAccountingChartsPdf(
        snapshot: ComprehensiveAccountingSnapshot,
        printDirectly: Boolean = false
    ) {
        viewModelScope.launch {
            _isAccountingExportBusy.value = true
            val state = storeState.value
            val primaryCurrency = CurrencyCode.fromString(state.settings.primaryCurrency)
            val numeralStyle = NumeralStyle.fromString(state.settings.numeralStyle)
            runCatching {
                withContext(Dispatchers.IO) {
                    reportExporter.generateChartsReportPdf(snapshot, state.settings, primaryCurrency, numeralStyle)
                }
            }.onSuccess { file ->
                if (printDirectly) {
                    pdfGenerator.printPdfViaAndroidPrintManager(file, "الرسوم_البيانية_المامو")
                        .onFailure { _snackbarMessage.tryEmit(it.localizedMessage ?: "تعذّرت طباعة الرسوم") }
                } else {
                    pdfGenerator.shareFile(file, "application/pdf", "حفظ / مشاركة الرسوم البيانية PDF")
                }
            }.onFailure { err ->
                _snackbarMessage.tryEmit(err.localizedMessage ?: "تعذّر إنشاء ملف الرسوم البيانية PDF")
            }
            _isAccountingExportBusy.value = false
        }
    }

    fun exportAccountingCsv(snapshot: ComprehensiveAccountingSnapshot, kind: String) {
        viewModelScope.launch {
            _isAccountingExportBusy.value = true
            val primaryCurrency = CurrencyCode.fromString(storeState.value.settings.primaryCurrency)
            runCatching {
                withContext(Dispatchers.IO) {
                    when (kind) {
                        "SUMMARY" -> reportExporter.exportMonthlySummaryCsv(snapshot, primaryCurrency)
                        "OUTFLOWS" -> reportExporter.exportOutflowsCsv(snapshot)
                        "SALES_PURCHASES" -> reportExporter.exportSalesAndPurchasesCsv(snapshot)
                        else -> reportExporter.exportStocktakeCsv(snapshot)
                    }
                }
            }.onSuccess { file ->
                pdfGenerator.shareFile(file, "text/csv", "تصدير ملف Excel / CSV")
            }.onFailure { err ->
                _snackbarMessage.tryEmit(err.localizedMessage ?: "تعذّر تصدير ملف CSV")
            }
            _isAccountingExportBusy.value = false
        }
    }

    fun saveMonthlyArchiveCopy(snapshot: ComprehensiveAccountingSnapshot) {
        viewModelScope.launch {
            _isAccountingExportBusy.value = true
            val state = storeState.value
            val primaryCurrency = CurrencyCode.fromString(state.settings.primaryCurrency)
            val numeralStyle = NumeralStyle.fromString(state.settings.numeralStyle)
            runCatching {
                withContext(Dispatchers.IO) {
                    val saved = reportExporter.saveMonthlyArchiveCopy(snapshot, state.settings, primaryCurrency, numeralStyle)
                    _archivedMonthlyReports.value = reportExporter.listMonthlyArchives()
                    saved
                }
            }.onSuccess { saved ->
                _snackbarMessage.tryEmit("تم حفظ نسخة شهرية مؤرشفة محلياً: ${saved.fileName}")
            }.onFailure { err ->
                _snackbarMessage.tryEmit(err.localizedMessage ?: "تعذّر حفظ النسخة المؤرشفة")
            }
            _isAccountingExportBusy.value = false
        }
    }

    fun shareArchivedMonthlyReport(filePath: String) {
        val file = File(filePath)
        if (!file.exists()) {
            _snackbarMessage.tryEmit("الملف المؤرشف غير موجود")
            return
        }
        pdfGenerator.shareFile(file, "application/pdf", "مشاركة النسخة الشهرية المؤرشفة")
    }

    fun printArchivedMonthlyReport(filePath: String) {
        val file = File(filePath)
        if (!file.exists()) {
            _snackbarMessage.tryEmit("الملف المؤرشف غير موجود")
            return
        }
        pdfGenerator.printPdfViaAndroidPrintManager(file, file.nameWithoutExtension)
            .onFailure { _snackbarMessage.tryEmit(it.localizedMessage ?: "تعذّرت الطباعة") }
    }

    fun deleteArchivedMonthlyReport(filePath: String) {
        viewModelScope.launch(Dispatchers.IO) {
            reportExporter.deleteMonthlyArchive(filePath)
            _archivedMonthlyReports.value = reportExporter.listMonthlyArchives()
            _snackbarMessage.tryEmit("تم حذف النسخة المؤرشفة")
        }
    }

    fun importCsvProducts(uri: Uri) {
        parseCatalogImportUri(uri)
    }

    fun downloadCatalogTemplate(format: SpreadsheetFormat) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val exportDir = File(appContext.filesDir, "exports").apply { mkdirs() }
                val file = File(exportDir, "MAMO_Catalog_Template.${format.extension}")
                val headers = CatalogBulkImportEngine.officialTemplateHeaders()
                val rows = CatalogBulkImportEngine.officialTemplateSampleRows()
                file.outputStream().use { out ->
                    when (format) {
                        SpreadsheetFormat.XLSX -> SpreadsheetCodec.writeXlsx("قالب أصناف المامو", headers, rows, out)
                        SpreadsheetFormat.CSV -> SpreadsheetCodec.writeCsv(headers, rows, out)
                    }
                }
                file
            }.onSuccess { file ->
                withContext(Dispatchers.Main) {
                    pdfGenerator.shareFile(file, format.mimeType, "حفظ أو مشاركة قالب الأصناف الرسمي")
                }
            }.onFailure { err ->
                _snackbarMessage.tryEmit(err.localizedMessage ?: "تعذّر إنشاء القالب الرسمي")
            }
        }
    }

    fun parseCatalogImportUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            _isBulkImportBusy.value = true
            _bulkImportPreview.value = null
            _bulkImportReport.value = null
            runCatching {
                val fileName = resolveFileNameFromUri(uri)
                val bytes = appContext.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: throw IllegalStateException("تعذّر فتح الملف المختار")
                SpreadsheetCodec.read(bytes, fileName)
            }.onSuccess { sheet ->
                _bulkParsedSpreadsheet.value = sheet
                if (sheet.rows.isEmpty()) {
                    _snackbarMessage.tryEmit("الملف لا يحتوي على صفوف بيانات صالحة")
                }
            }.onFailure { err ->
                _snackbarMessage.tryEmit(err.localizedMessage ?: "تعذّر قراءة ملف Excel أو CSV")
            }
            _isBulkImportBusy.value = false
        }
    }

    fun rebuildCatalogImportPreview(
        mapping: Map<CatalogImportField, Int?>,
        mode: BulkImportMode
    ) {
        val sheet = _bulkParsedSpreadsheet.value ?: return
        viewModelScope.launch(Dispatchers.Default) {
            _isBulkImportBusy.value = true
            val state = storeState.value
            val preview = CatalogBulkImportEngine.buildPreview(
                spreadsheet = sheet,
                mapping = mapping,
                existingProducts = state.products,
                existingCategories = state.categories,
                existingSuppliers = state.suppliers,
                importMode = mode
            )
            _bulkImportPreview.value = preview
            _isBulkImportBusy.value = false
        }
    }

    fun executeBulkCatalogImport(
        mode: BulkImportMode,
        duplicatePolicy: DuplicateHandlingPolicy,
        allowQuantityUpdateOnPriceEdit: Boolean
    ) {
        val preview = _bulkImportPreview.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            _isBulkImportBusy.value = true
            runCatching {
                // Automatic SQLite safety snapshot before bulk import
                val safetySnapshot = localSafBackupManager.createInternalSafetySnapshot("PRE_IMPORT").getOrNull()
                val backupName = safetySnapshot?.name ?: ""
                val state = storeState.value
                val fbEnabled = preferences.firebaseEnabled.first()

                CatalogBulkImportEngine.commitImport(
                    repository = storeRepository,
                    preview = preview,
                    existingProducts = state.products,
                    existingCategories = state.categories,
                    existingSuppliers = state.suppliers,
                    importMode = mode,
                    duplicatePolicy = duplicatePolicy,
                    allowQuantityUpdateOnPriceEdit = allowQuantityUpdateOnPriceEdit,
                    enqueueForFirebaseSync = fbEnabled,
                    safetyBackupFileName = backupName,
                    actorUid = currentUserId,
                    actorName = actorName()
                )
            }.onSuccess { rep ->
                _bulkImportReport.value = rep
                refreshStorageStats()
                _snackbarMessage.tryEmit("اكتمل الاستيراد: إضافة ${rep.addedCount}، تحديث ${rep.updatedCount}، تجاوز ${rep.skippedCount}")
                if (storeState.value.firebaseEnabled) {
                    syncNow(silent = true)
                }
            }.onFailure { err ->
                _snackbarMessage.tryEmit(err.localizedMessage ?: "فشل الاستيراد وتم التراجع الآمن عن التغييرات")
            }
            _isBulkImportBusy.value = false
        }
    }

    fun exportCatalogImportErrors(errorRows: List<CatalogImportRowPreview>, format: SpreadsheetFormat) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val exportDir = File(appContext.filesDir, "exports").apply { mkdirs() }
                val file = File(exportDir, "MAMO_Import_Errors_${System.currentTimeMillis()}.${format.extension}")
                val bytes = CatalogBulkImportEngine.exportErrorRowsAsSpreadsheet(errorRows, format)
                file.writeBytes(bytes)
                file
            }.onSuccess { file ->
                withContext(Dispatchers.Main) {
                    pdfGenerator.shareFile(file, format.mimeType, "تصدير ملف أخطاء الاستيراد")
                }
            }.onFailure { err ->
                _snackbarMessage.tryEmit(err.localizedMessage ?: "تعذّر إنشاء ملف الأخطاء")
            }
        }
    }

    fun resetBulkImportState() {
        _bulkParsedSpreadsheet.value = null
        _bulkImportPreview.value = null
        _bulkImportReport.value = null
    }

    fun compressAndCleanData() {
        viewModelScope.launch {
            val days = storeState.value.settings.archiveAfterDays
            val (before, after) = backupManager.compressAndArchiveOldInvoices(days)
            refreshStorageStats()
            val savedKb = ((before - after).coerceAtLeast(0L)) / 1024L
            _snackbarMessage.tryEmit("تم ضغط وأرشفة الفواتير القديمة (تم توفير $savedKb KB)")
        }
    }

    fun refreshStorageStats() {
        viewModelScope.launch(Dispatchers.IO) {
            _storageStats.value = backupManager.computeStorageStats()
        }
    }

    fun signOut() {
        stopRealtimeSync()
        viewModelScope.launch {
            authRepository.signOut(viewModelScope)
            _snackbarMessage.tryEmit("تم تسجيل الخروج من الحساب السحابي مع استمرار العمل محلياً")
        }
    }

    // --- Optional Firebase Cloud Control & One-Click Migration ---

    fun toggleFirebaseEnabled(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            preferences.setFirebaseEnabled(enabled)
            val wm = WorkManager.getInstance(appContext)
            if (!enabled) {
                stopRealtimeSync()
                wm.cancelUniqueWork("almamo_periodic_sync")
                wm.cancelUniqueWork(BackupScheduler.DAILY_BACKUP_WORK_NAME)
                _firestoreConnectionStatus.value = FirestoreConnectionStatus.Idle
                _snackbarMessage.tryEmit("تم إيقاف Firebase — يعمل التطبيق محلياً 100% عبر SQLite دون حذف أي بيانات")
            } else {
                val syncWork = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .build()
                wm.enqueueUniquePeriodicWork("almamo_periodic_sync", ExistingPeriodicWorkPolicy.KEEP, syncWork)
                BackupScheduler.scheduleDailyDriveBackup(
                    context = appContext,
                    config = driveBackupRepository.vaultConfig.value,
                    replaceExisting = false
                )
                // Re-enabling NEVER deletes SQLite or auto-pulls remote records
                _snackbarMessage.tryEmit("تم تفعيل Firebase الاختياري — بيانات SQLite محفوظة دون أي مسح أو مزامنة عكسية تلقائية")
            }
        }
    }

    fun signInGoogleForCloudOnly(activityContext: Context) {
        viewModelScope.launch {
            authRepository.signInWithGoogle(activityContext, viewModelScope)
                .onSuccess { user ->
                    if (user != null) {
                        _snackbarMessage.tryEmit("تم ربط حساب Google السحابي: ${user.email}")
                    }
                }
                .onFailure { err ->
                    preferences.setCloudLastError(err.localizedMessage ?: "تعذّر تسجيل الدخول بحساب Google")
                    _snackbarMessage.tryEmit(err.localizedMessage ?: "تعذّر تسجيل الدخول بحساب Google")
                }
        }
    }

    fun migrateFromFirebaseToSqlite() {
        viewModelScope.launch(Dispatchers.IO) {
            _isMigratingFromFirestore.value = true
            val res = syncRepository.migrateFirestoreToSqliteOnce(localSafBackupManager, actorName())
            _isMigratingFromFirestore.value = false
            res.onSuccess { report ->
                _firestoreMigrationReport.value = report
                refreshStorageStats()
                refreshLocalBackupDashboard()
                _snackbarMessage.tryEmit(report.message)
            }.onFailure { err ->
                _snackbarMessage.tryEmit(err.localizedMessage ?: "فشل ترحيل البيانات من Firebase إلى SQLite")
            }
        }
    }

    // --- Local SAF SQLite (.db) Backup & Restore Dashboard ---

    fun selectLocalSafFolder(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            _localSafOperationBusy.value = true
            localSafBackupManager.selectAndPersistSafFolder(uri)
                .onSuccess { label ->
                    refreshLocalBackupDashboard()
                    _snackbarMessage.tryEmit("تم تحديد مجلد النسخ الاحتياطي: $label")
                }
                .onFailure { err ->
                    _snackbarMessage.tryEmit(err.localizedMessage ?: "تعذّر حفظ إذن الوصول للمجلد")
                }
            _localSafOperationBusy.value = false
        }
    }

    fun testLocalSafFolder() {
        viewModelScope.launch(Dispatchers.IO) {
            _localSafOperationBusy.value = true
            localSafBackupManager.testCurrentSafFolder()
                .onSuccess { msg ->
                    _lastSafTestMessage.value = msg
                    _snackbarMessage.tryEmit(msg)
                }
                .onFailure { err ->
                    val msg = err.localizedMessage ?: "فشل اختبار القراءة والكتابة للمجلد"
                    _lastSafTestMessage.value = msg
                    _snackbarMessage.tryEmit(msg)
                }
            _localSafOperationBusy.value = false
        }
    }

    fun createManualLocalBackup() {
        viewModelScope.launch(Dispatchers.IO) {
            _localSafOperationBusy.value = true
            localSafBackupManager.createLocalBackup(triggerSource = "MANUAL")
                .onSuccess { log ->
                    refreshStorageStats()
                    refreshLocalBackupDashboard()
                    _snackbarMessage.tryEmit("تم إنشاء نسخة SQLite بنجاح: ${log.fileName}")
                }
                .onFailure { err ->
                    refreshLocalBackupDashboard()
                    _snackbarMessage.tryEmit(err.localizedMessage ?: "تعذّر إنشاء النسخة الاحتياطية المحلية")
                }
            _localSafOperationBusy.value = false
        }
    }

    fun refreshLocalBackupDashboard() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val stats = localSafBackupManager.buildDashboardStats()
                _localBackupDashboardStats.value = stats
                val files = localSafBackupManager.listSavedBackups().getOrDefault(emptyList())
                _savedLocalBackups.value = files
            }
        }
    }

    fun deleteLocalBackup(file: LocalSafBackupFile) {
        viewModelScope.launch(Dispatchers.IO) {
            _localSafOperationBusy.value = true
            localSafBackupManager.deleteBackupFile(file)
                .onSuccess {
                    refreshLocalBackupDashboard()
                    _snackbarMessage.tryEmit("تم حذف النسخة: ${file.fileName}")
                }
                .onFailure { err ->
                    _snackbarMessage.tryEmit(err.localizedMessage ?: "تعذّر حذف النسخة المحددة")
                }
            _localSafOperationBusy.value = false
        }
    }

    fun updateLocalBackupSchedule(
        autoEnabled: Boolean,
        frequency: String,
        retentionCount: Int,
        backupOnExit: Boolean
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            preferences.updateLocalBackupSchedule(autoEnabled, frequency, retentionCount, backupOnExit)
            BackupScheduler.schedulePeriodicLocalBackup(
                context = appContext,
                autoEnabled = autoEnabled,
                frequency = frequency,
                replaceExisting = true
            )
            refreshLocalBackupDashboard()
            val label = if (autoEnabled) {
                "تم تفعيل النسخ المحلي التلقائي (${if (frequency == "WEEKLY") "أسبوعي" else "يومي"})"
            } else {
                "تم إيقاف النسخ المحلي التلقائي"
            }
            _snackbarMessage.tryEmit(label)
        }
    }

    fun runSqliteIntegrityCheck() {
        viewModelScope.launch(Dispatchers.IO) {
            _localSafOperationBusy.value = true
            val db = AlMamoDatabase.getInstance(appContext)
            val report = AlMamoDatabase.runIntegrityCheck(db)
            _lastIntegrityReport.value = report
            refreshLocalBackupDashboard()
            _snackbarMessage.tryEmit(
                if (report.ok) "سلامة قاعدة البيانات SQLite ممتازة (${report.details}) • v${report.userVersion}"
                else "تحذير فحص السلامة: ${report.details}"
            )
            _localSafOperationBusy.value = false
        }
    }

    fun inspectLocalBackupForRestore(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            _localSafOperationBusy.value = true
            localSafBackupManager.inspectBackupUri(uri)
                .onSuccess { report ->
                    _localRestorePreview.value = report
                }
                .onFailure { err ->
                    _snackbarMessage.tryEmit(err.localizedMessage ?: "تعذّر فحص ملف النسخة الاحتياطية")
                }
            _localSafOperationBusy.value = false
        }
    }

    fun confirmLocalRestore() {
        val preview = _localRestorePreview.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            _localSafOperationBusy.value = true
            localSafBackupManager.restoreFromBackupReport(preview, confirmed = true)
                .onSuccess { msg ->
                    _localRestorePreview.value = null
                    refreshStorageStats()
                    refreshLocalBackupDashboard()
                    _snackbarMessage.tryEmit(msg)
                }
                .onFailure { err ->
                    refreshLocalBackupDashboard()
                    _snackbarMessage.tryEmit(err.localizedMessage ?: "فشلت الاستعادة وبقيت البيانات الحالية سليمة")
                }
            _localSafOperationBusy.value = false
        }
    }

    fun dismissLocalRestorePreview() {
        _localRestorePreview.value?.stagedFile?.delete()
        _localRestorePreview.value = null
    }

    override fun onCleared() {
        stopRealtimeSync()
        super.onCleared()
    }

    fun exportReportPdfAndShare(title: String, lines: List<String>) {
        viewModelScope.launch {
            val file: File = pdfGenerator.generateTextReportPdf(
                fileName = "report_${System.currentTimeMillis()}.pdf",
                title = title,
                lines = lines,
                settings = storeState.value.settings
            )
            pdfGenerator.shareFile(file, "application/pdf", "مشاركة التقرير")
        }
    }

    fun exportReportCsvAndShare(fileName: String, header: String, rows: List<String>) {
        viewModelScope.launch {
            val file = backupManager.exportReportCsv(fileName, header, rows)
            pdfGenerator.shareFile(file, "text/csv", "تصدير ملف Excel / CSV")
        }
    }

    // --- Admin Google Drive Encrypted Backup Actions ---

    private fun scheduleDebouncedDriveBackupIfAdmin() {
        val isAdmin = currentMemberOrFallback()?.role == "admin"
        val cfg = driveBackupRepository.vaultConfig.value
        if (isAdmin && cfg.autoBackupEnabled && cfg.backupAccountEmail.isNotBlank() && cfg.hasRecoveryPassphrase) {
            BackupScheduler.scheduleDebouncedChangeBackup(appContext, cfg)
        }
    }

    fun clearPendingDriveConsent() {
        _pendingDriveConsent.value = null
    }

    fun buildChooseBackupAccountIntent(): Intent? {
        if (currentMemberOrFallback()?.role != "admin") {
            _snackbarMessage.tryEmit("هذه الميزة مخصصة لمدير المتجر فقط")
            return null
        }
        return driveBackupRepository.driveAuth.buildChooseBackupAccountIntent(
            driveBackupRepository.vaultConfig.value.backupAccountEmail
        )
    }

    fun connectOrAuthorizeBackupAccount(email: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val authCheck = driveBackupRepository.assertAdminAuthorized()
            if (authCheck.isFailure) {
                _snackbarMessage.tryEmit(authCheck.exceptionOrNull()?.localizedMessage ?: "غير مصرح")
                return@launch
            }
            val clean = email.trim()
            if (clean.isBlank()) {
                _snackbarMessage.tryEmit("يرجى إدخال أو اختيار حساب Google صالح")
                return@launch
            }
            when (val outcome = driveBackupRepository.driveAuth.authorizeBackupAccount(clean)) {
                is DriveAuthOutcome.Authorized -> completeDriveAccountConnection(outcome.email, outcome.accessToken)
                is DriveAuthOutcome.NeedsConsent -> _pendingDriveConsent.value = outcome.email to outcome.pendingIntent
                is DriveAuthOutcome.Failed -> _snackbarMessage.tryEmit(outcome.message)
            }
        }
    }

    fun handleDriveConsentResult(email: String, data: Intent?) {
        viewModelScope.launch(Dispatchers.IO) {
            val authCheck = driveBackupRepository.assertAdminAuthorized()
            if (authCheck.isFailure) {
                _snackbarMessage.tryEmit(authCheck.exceptionOrNull()?.localizedMessage ?: "غير مصرح")
                return@launch
            }
            when (val outcome = driveBackupRepository.driveAuth.handleConsentResultIntent(email, data)) {
                is DriveAuthOutcome.Authorized -> completeDriveAccountConnection(outcome.email, outcome.accessToken)
                is DriveAuthOutcome.Failed -> _snackbarMessage.tryEmit(outcome.message)
                is DriveAuthOutcome.NeedsConsent -> _pendingDriveConsent.value = outcome.email to outcome.pendingIntent
            }
        }
    }

    private suspend fun completeDriveAccountConnection(email: String, accessToken: String) {
        val folderRes = driveBackupRepository.driveApi.ensureBackupFolder(accessToken)
        folderRes.onSuccess { folderId ->
            driveBackupRepository.vault.setBackupFolderId(folderId)
            val cfg = driveBackupRepository.vaultConfig.value
            runCatching {
                syncRepository.saveAdminBackupConfigMetadata(
                    backupAccountEmail = email,
                    backupFolderId = folderId,
                    autoBackupEnabled = cfg.autoBackupEnabled,
                    scheduleHour = cfg.scheduleHour,
                    wifiOnly = cfg.wifiOnly,
                    retentionCount = cfg.retentionCount,
                    lastBackupAt = cfg.lastBackupAt,
                    lastBackupSizeBytes = cfg.lastBackupSizeBytes
                )
            }
            BackupScheduler.scheduleDailyDriveBackup(appContext, driveBackupRepository.vaultConfig.value, replaceExisting = true)
            _snackbarMessage.tryEmit("تم ربط حساب النسخ الاحتياطي وتجهيز مجلد MAMO_BACKUPS بنجاح")
            loadRemoteDriveBackups()
        }.onFailure { err ->
            _snackbarMessage.tryEmit(err.localizedMessage ?: "تم تفويض الحساب لكن تعذّر إنشاء مجلد MAMO_BACKUPS")
        }
    }

    fun disconnectBackupAccount() {
        viewModelScope.launch(Dispatchers.IO) {
            val authCheck = driveBackupRepository.assertAdminAuthorized()
            if (authCheck.isFailure) {
                _snackbarMessage.tryEmit(authCheck.exceptionOrNull()?.localizedMessage ?: "غير مصرح")
                return@launch
            }
            driveBackupRepository.vault.clearBackupAccount()
            BackupScheduler.scheduleDailyDriveBackup(appContext, driveBackupRepository.vaultConfig.value, replaceExisting = true)
            _remoteDriveBackups.value = emptyList()
            val cfg = driveBackupRepository.vaultConfig.value
            runCatching {
                syncRepository.saveAdminBackupConfigMetadata(
                    backupAccountEmail = "",
                    backupFolderId = "",
                    autoBackupEnabled = cfg.autoBackupEnabled,
                    scheduleHour = cfg.scheduleHour,
                    wifiOnly = cfg.wifiOnly,
                    retentionCount = cfg.retentionCount,
                    lastBackupAt = cfg.lastBackupAt,
                    lastBackupSizeBytes = cfg.lastBackupSizeBytes
                )
            }
            _snackbarMessage.tryEmit("تم فصل حساب النسخ الاحتياطي السحابي")
        }
    }

    fun saveRecoveryPassphrase(passphrase: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val authCheck = driveBackupRepository.assertAdminAuthorized()
            if (authCheck.isFailure) {
                _snackbarMessage.tryEmit(authCheck.exceptionOrNull()?.localizedMessage ?: "غير مصرح")
                return@launch
            }
            runCatching {
                driveBackupRepository.vault.saveRecoveryPassphrase(passphrase)
            }.onSuccess {
                BackupScheduler.scheduleDailyDriveBackup(appContext, driveBackupRepository.vaultConfig.value, replaceExisting = true)
                _snackbarMessage.tryEmit("تم حفظ عبارة التشفير والاسترداد داخل Android Keystore")
            }.onFailure {
                _snackbarMessage.tryEmit(it.localizedMessage ?: "عبارة الاسترداد غير صالحة")
            }
        }
    }

    fun updateBackupSchedule(
        enabled: Boolean,
        hour: Int,
        wifiOnly: Boolean,
        retentionCount: Int
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val authCheck = driveBackupRepository.assertAdminAuthorized()
            if (authCheck.isFailure) {
                _snackbarMessage.tryEmit(authCheck.exceptionOrNull()?.localizedMessage ?: "غير مصرح")
                return@launch
            }
            driveBackupRepository.vault.updateScheduleSettings(
                autoBackupEnabled = enabled,
                scheduleHour = hour,
                wifiOnly = wifiOnly,
                retentionCount = retentionCount
            )
            val cfg = driveBackupRepository.vaultConfig.value
            BackupScheduler.scheduleDailyDriveBackup(appContext, cfg, replaceExisting = true)
            runCatching {
                syncRepository.saveAdminBackupConfigMetadata(
                    backupAccountEmail = cfg.backupAccountEmail,
                    backupFolderId = cfg.backupFolderId,
                    autoBackupEnabled = cfg.autoBackupEnabled,
                    scheduleHour = cfg.scheduleHour,
                    wifiOnly = cfg.wifiOnly,
                    retentionCount = cfg.retentionCount,
                    lastBackupAt = cfg.lastBackupAt,
                    lastBackupSizeBytes = cfg.lastBackupSizeBytes
                )
            }
            _snackbarMessage.tryEmit(if (enabled) "تم تحديث جدولة النسخ الاحتياطي التلقائي" else "تم إيقاف النسخ التلقائي مؤقتاً")
        }
    }

    fun triggerManualDriveBackup() {
        viewModelScope.launch(Dispatchers.IO) {
            driveBackupRepository.performEncryptedCloudBackup(triggerSource = "MANUAL")
                .onSuccess { log ->
                    refreshStorageStats()
                    _snackbarMessage.tryEmit("تم رفع النسخة المشفرة: ${log.fileName}")
                    loadRemoteDriveBackups()
                }
                .onFailure { err ->
                    if (err is DriveConsentRequiredException) {
                        _pendingDriveConsent.value = err.email to err.pendingIntent
                    } else {
                        _snackbarMessage.tryEmit(err.localizedMessage ?: "فشل النسخ الاحتياطي السحابي")
                    }
                }
        }
    }

    fun loadRemoteDriveBackups() {
        viewModelScope.launch(Dispatchers.IO) {
            if (driveBackupRepository.vaultConfig.value.backupAccountEmail.isBlank()) return@launch
            _isLoadingRemoteBackups.value = true
            val res = driveBackupRepository.fetchRemoteBackups()
            _isLoadingRemoteBackups.value = false
            res.onSuccess { list ->
                _remoteDriveBackups.value = list
            }.onFailure { err ->
                if (err is DriveConsentRequiredException) {
                    _pendingDriveConsent.value = err.email to err.pendingIntent
                } else {
                    _snackbarMessage.tryEmit(err.localizedMessage ?: "تعذّر جلب قائمة النسخ من Google Drive")
                }
            }
        }
    }

    fun inspectRemoteBackupForRestore(driveFile: DriveBackupFile, passphrase: String) {
        viewModelScope.launch(Dispatchers.IO) {
            driveBackupRepository.downloadAndVerifyForRestore(driveFile, passphrase)
                .onSuccess { preview ->
                    _restorePreview.value = preview
                }
                .onFailure { err ->
                    if (err is DriveConsentRequiredException) {
                        _pendingDriveConsent.value = err.email to err.pendingIntent
                    } else {
                        _snackbarMessage.tryEmit(err.localizedMessage ?: "فشل التحقق من النسخة أو عبارة التشفير غير صحيحة")
                    }
                }
        }
    }

    fun confirmAtomicRestore() {
        val preview = _restorePreview.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            driveBackupRepository.executeAtomicRestore(preview)
                .onSuccess { count ->
                    _restorePreview.value = null
                    refreshStorageStats()
                    _snackbarMessage.tryEmit("تمت الاستعادة الذرية بنجاح ($count سجل)")
                    syncNow(silent = true)
                }
                .onFailure { err ->
                    _snackbarMessage.tryEmit(err.localizedMessage ?: "فشلت الاستعادة الذرية")
                }
        }
    }

    fun clearRestorePreview() {
        _restorePreview.value?.stagedEncryptedFile?.delete()
        _restorePreview.value = null
    }

    // --- Firestore Live Connection Check, Compressed Text-Only Storage & Data Reset ---

    fun testFirestoreConnection() {
        viewModelScope.launch(Dispatchers.IO) {
            _firestoreConnectionStatus.value = FirestoreConnectionStatus.Checking
            val status = syncRepository.testFirestoreConnection(
                databaseId = firestoreDatabaseId,
                persistenceEnabled = isFirestorePersistenceEnabled
            )
            _firestoreConnectionStatus.value = status
            val notice = when (status) {
                is FirestoreConnectionStatus.Connected -> status.message
                is FirestoreConnectionStatus.OfflineCached -> status.message
                is FirestoreConnectionStatus.Error -> status.message
                else -> "جاري الفحص..."
            }
            _snackbarMessage.tryEmit(notice)
        }
    }

    fun loadCompressedFirebaseSnapshots() {
        viewModelScope.launch(Dispatchers.IO) {
            if (currentMemberOrFallback()?.role != "admin") return@launch
            syncRepository.fetchCompressedSnapshots().onSuccess { list ->
                _compressedSnapshots.value = list
            }
        }
    }

    fun compressAndUploadToFirebase() {
        viewModelScope.launch(Dispatchers.IO) {
            _isFirebaseCompressedBusy.value = true
            val result = syncRepository.compressAndUploadStoreDataToFirebase(actorName())
            _isFirebaseCompressedBusy.value = false
            result.onSuccess { summary ->
                _compressedSnapshots.value = listOf(summary) + _compressedSnapshots.value.filterNot { it.id == summary.id }
                _snackbarMessage.tryEmit(
                    "تم ضغط بيانات المتجر بنسبة ${summary.compressionRatioPercent}% ورفعها إلى Firebase (${(summary.compressedBytes / 1024L).coerceAtLeast(1L)} KB)"
                )
            }.onFailure { err ->
                _snackbarMessage.tryEmit(err.localizedMessage ?: "تعذّر ضغط ورفع البيانات إلى Firebase")
            }
        }
    }

    fun uploadTextOnlyFileToFirebase(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            _isFirebaseCompressedBusy.value = true
            try {
                val resolver = appContext.contentResolver
                val mimeType = resolver.getType(uri)
                val fileName = resolveFileNameFromUri(uri)
                val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
                if (bytes == null) {
                    _snackbarMessage.tryEmit("تعذّر قراءة الملف المختار")
                    return@launch
                }
                val result = syncRepository.uploadTextOnlyFileToFirebase(
                    fileName = fileName,
                    mimeType = mimeType,
                    rawBytes = bytes,
                    actorName = actorName()
                )
                result.onSuccess { summary ->
                    _compressedSnapshots.value = listOf(summary) + _compressedSnapshots.value.filterNot { it.id == summary.id }
                    _snackbarMessage.tryEmit(
                        "تم ضغط الملف النصي (${summary.fileName}) بنسبة ${summary.compressionRatioPercent}% ورفعه إلى Firebase"
                    )
                }.onFailure { err ->
                    _snackbarMessage.tryEmit(
                        err.localizedMessage ?: "مرفوض: يُسمح برفع الملفات النصية فقط وليس الصور أو PDF"
                    )
                }
            } finally {
                _isFirebaseCompressedBusy.value = false
            }
        }
    }

    fun compressedSnapshotConsoleUrl(snapshotId: String? = null): String {
        return syncRepository.buildFirebaseConsoleUrl(
            projectId = firebaseProjectId,
            databaseId = firestoreDatabaseId,
            snapshotId = snapshotId
        )
    }

    fun verifyCompressedUploadsOnServer() {
        viewModelScope.launch(Dispatchers.IO) {
            if (currentMemberOrFallback()?.role != "admin") return@launch
            _isVerifyingFirebaseUploads.value = true
            val res = syncRepository.verifyCompressedSnapshotsOnServer()
            _isVerifyingFirebaseUploads.value = false
            res.onSuccess { list ->
                _compressedSnapshots.value = list
                _lastFirebaseVerifyAt.value = System.currentTimeMillis()
                val msg = if (list.isEmpty()) {
                    "تم الاتصال بخادم Firebase بنجاح — لا توجد ملفات مرفوعة حالياً"
                } else {
                    "تم التأكد من خادم Firebase: يوجد ${list.size} ملف/لقطة مرفوعة فعلياً"
                }
                _snackbarMessage.tryEmit(msg)
            }.onFailure { err ->
                _snackbarMessage.tryEmit(err.localizedMessage ?: "تعذّر التحقق من خادم Firebase الآن")
            }
        }
    }

    fun previewCompressedFirebaseSnapshot(snapshotId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            _isFirebaseCompressedBusy.value = true
            val meta = _compressedSnapshots.value.firstOrNull { it.id == snapshotId }
            val res = syncRepository.downloadDecompressedSnapshotText(snapshotId)
            _isFirebaseCompressedBusy.value = false
            res.onSuccess { (fileName, plainText) ->
                _previewCompressedSnapshot.value = CompressedSnapshotPreview(
                    snapshotId = snapshotId,
                    fileName = fileName,
                    content = plainText,
                    consoleUrl = compressedSnapshotConsoleUrl(snapshotId),
                    checksumSha256 = meta?.checksumSha256.orEmpty(),
                    verifiedFromServer = meta?.verifiedFromServer == true
                )
            }.onFailure { err ->
                _snackbarMessage.tryEmit(err.localizedMessage ?: "تعذّر فتح محتوى الملف من Firebase")
            }
        }
    }

    fun dismissPreviewCompressedSnapshot() {
        _previewCompressedSnapshot.value = null
    }

    fun shareDecompressedFirebaseSnapshot(snapshotId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            _isFirebaseCompressedBusy.value = true
            val res = syncRepository.downloadDecompressedSnapshotText(snapshotId)
            _isFirebaseCompressedBusy.value = false
            res.onSuccess { (fileName, plainText) ->
                val exportDir = File(appContext.filesDir, "exports").apply { mkdirs() }
                val safeName = fileName.replace(Regex("[^a-zA-Z0-9._\\-]"), "_")
                val file = File(exportDir, safeName)
                file.writeText(plainText, Charsets.UTF_8)
                withContext(Dispatchers.Main) {
                    pdfGenerator.shareFile(file, "text/plain", "تصدير الملف النصي المفكوك")
                }
            }.onFailure { err ->
                _snackbarMessage.tryEmit(err.localizedMessage ?: "تعذّر استرجاع الملف من Firebase")
            }
        }
    }

    fun resetAllStoreData(clearLocalFiles: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            _isResettingData.value = true
            val result = syncRepository.resetAllStoreData(
                actorName = actorName(),
                clearLocalFiles = clearLocalFiles,
                context = appContext
            )
            _isResettingData.value = false
            result.onSuccess { report ->
                clearCart()
                _compressedSnapshots.value = emptyList()
                _lastFirebaseVerifyAt.value = null
                refreshStorageStats()
                _snackbarMessage.tryEmit(report.message)
            }.onFailure { err ->
                _snackbarMessage.tryEmit(err.localizedMessage ?: "تعذّر تصفير البيانات")
            }
        }
    }

    private fun resolveFileNameFromUri(uri: Uri): String {
        appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    val name = cursor.getString(idx)
                    if (!name.isNullOrBlank()) return name
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "text_file.txt"
    }

    // --- Local Offline AI & Voice Models + Direct Execution & Quick Undo ---

    fun getAvailableDeviceStorageBytes(): Long =
        localAiModelManager?.getAvailableStorageBytes() ?: 0L

    fun refreshLocalVoiceModels() {
        localAiModelManager?.refreshAllStates()
    }

    fun downloadLocalVoiceModel(modelId: String) {
        val manager = localAiModelManager ?: return
        manager.startDownload(modelId)
        _snackbarMessage.tryEmit("بدأ تحميل النموذج المحلي أوفلاين...")
    }

    fun cancelLocalVoiceModelDownload(modelId: String) {
        localAiModelManager?.cancelDownload(modelId)
    }

    fun activateLocalVoiceModel(modelId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            localAiModelManager?.activateModel(modelId)
            _snackbarMessage.tryEmit("تم تفعيل النموذج الصوتي الأوفلاين")
        }
    }

    fun deleteLocalVoiceModel(modelId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            localAiModelManager?.deleteModel(modelId)
            _snackbarMessage.tryEmit("تم حذف النموذج المحلي وتوفير المساحة")
        }
    }

    fun importLocalVoiceModelZip(modelId: String, uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val mgr = localAiModelManager ?: return@launch
            mgr.importLocalModelZip(modelId, uri)
                .onSuccess {
                    _snackbarMessage.tryEmit("تم استيراد النموذج الصوتي وتفعيله بنجاح للعمل بدون إنترنت")
                }
                .onFailure { err ->
                    _snackbarMessage.tryEmit(err.localizedMessage ?: "تعذّر استيراد ملف النموذج")
                }
        }
    }

    fun setVoiceAutoExecuteEnabled(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            preferences.setVoiceAutoExecuteEnabled(enabled)
        }
    }

    fun dismissVoiceExecutionBanner() {
        _latestVoiceExecutionBanner.value = null
    }

    fun undoLastVoiceAction() {
        val banner = _latestVoiceExecutionBanner.value ?: return
        val token = banner.token ?: return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                when (token) {
                    is VoiceUndoToken.CreatedProduct -> {
                        storeRepository.undoVoiceCreatedProduct(
                            productId = token.productId,
                            createdCategoryIdIfNew = token.createdCategoryIdIfNew,
                            actorUid = currentUserId,
                            actorName = actorName()
                        )
                    }
                    is VoiceUndoToken.UpdatedProduct -> {
                        storeRepository.undoVoiceRestoreProduct(
                            previousSnapshot = token.previousSnapshot,
                            createdCategoryIdIfNew = token.createdCategoryIdIfNew,
                            actorUid = currentUserId,
                            actorName = actorName()
                        )
                    }
                    is VoiceUndoToken.CreatedCategory -> {
                        storeRepository.undoVoiceCreatedCategory(
                            categoryId = token.categoryId,
                            actorUid = currentUserId,
                            actorName = actorName()
                        )
                    }
                    is VoiceUndoToken.UpdatedCategory -> {
                        storeRepository.undoVoiceRestoreCategory(
                            previousSnapshot = token.previousSnapshot,
                            actorUid = currentUserId,
                            actorName = actorName()
                        )
                    }
                    is VoiceUndoToken.CreatedExpense -> {
                        storeRepository.undoVoiceCreatedExpense(
                            expense = token.expense,
                            actorUid = currentUserId,
                            actorName = actorName()
                        )
                    }
                    is VoiceUndoToken.CreatedParty -> {
                        storeRepository.undoVoiceCreatedParty(
                            partyId = token.partyId,
                            isSupplier = token.isSupplier,
                            actorUid = currentUserId,
                            actorName = actorName()
                        )
                    }
                    is VoiceUndoToken.AddedToCart -> {
                        _cartLines.value = token.previousCart
                    }
                }
            }.onSuccess {
                _latestVoiceExecutionBanner.value = null
                _snackbarMessage.tryEmit("تم التراجع السريع بنجاح واستعادة الحالة السابقة")
            }.onFailure { err ->
                _snackbarMessage.tryEmit(err.localizedMessage ?: "تعذّر التراجع عن العملية")
            }
        }
    }

    fun executeDirectVoiceCommand(action: VoiceParsedAction) {
        viewModelScope.launch(Dispatchers.IO) {
            val state = storeState.value
            val liveCategories = storeRepository.getAllCategoriesSnapshot().ifEmpty { state.categories }
            val rate = dashboardMetrics.value.latestRateSypPerUsd
            val member = currentMemberOrFallback() ?: storeRepository.getMemberById(currentUserId)
            val isAdmin = member?.role == "admin" || currentUserId == AlMamoDatabase.DEFAULT_LOCAL_ADMIN_ID
            val canEditPrices = isAdmin || (member?.canEditPrices == true)

            runCatching {
                when (action) {
                    is VoiceParsedAction.ProductDraftAction -> {
                        require(action.name.isNotBlank()) { "يرجى ذكر اسم الصنف لإضافته" }
                        val (catId, createdCatId, resolvedCatLabel) = resolveOrCreateCategoryForVoice(
                            preferredCatId = action.categoryId,
                            preferredCatName = action.categoryName,
                            existingCategories = liveCategories
                        )
                        val newProdId = "prod_${UUID.randomUUID().toString().take(8)}"
                        val purchaseVal = action.purchasePrice ?: 0.0
                        val costUsd = if (purchaseVal > 0.0) {
                            CurrencyUtils.toUsd(purchaseVal, action.currency, rate)
                        } else 0.0
                        val newProd = ProductEntity(
                            id = newProdId,
                            name = action.name.trim(),
                            categoryId = catId,
                            unit = action.unit.ifBlank { "قطعة" },
                            purchaseCurrency = action.currency.code,
                            saleCurrency = action.currency.code,
                            purchasePrice = purchaseVal,
                            retailPrice = action.retailPrice ?: 0.0,
                            wholesalePrice = action.wholesalePrice ?: 0.0,
                            weightedAvgCostUsd = costUsd,
                            quantity = action.quantity ?: 0.0,
                            minStockAlert = action.minStock ?: 5.0,
                            notes = action.notes
                        )
                        storeRepository.saveProduct(newProd, currentUserId, actorName(), isNew = true)
                        val priceMsg = action.retailPrice?.let { " • السعر $it ${action.currency.symbolAr}" } ?: ""
                        val catMsg = if (resolvedCatLabel.isNotBlank()) " • التصنيف ($resolvedCatLabel)" else ""
                        VoiceExecutionBannerState(
                            summaryAr = "تمت إضافة الصنف (${newProd.name})$priceMsg$catMsg",
                            canUndo = true,
                            token = VoiceUndoToken.CreatedProduct(newProdId, createdCatId)
                        )
                    }

                    is VoiceParsedAction.InventoryAction -> {
                        val target = action.product
                            ?: throw IllegalArgumentException("لم يُعثر على الصنف المطلوب في المخزون")
                        val hasMutation = action.newName.isNotBlank() ||
                            action.newQuantity != null ||
                            action.newRetailPrice != null ||
                            action.newPurchasePrice != null ||
                            action.newWholesalePrice != null ||
                            action.newCategoryName.isNotBlank()
                        if (!hasMutation) {
                            VoiceExecutionBannerState(
                                summaryAr = "تم العثور على (${target.name}) — السعر الحالي ${target.retailPrice} والكمية ${target.quantity}",
                                canUndo = false,
                                token = null
                            )
                        } else {
                            var createdCatId: String? = null
                            val nextCatId = if (action.newCategoryName.isNotBlank()) {
                                val (resolvedId, newCatId, _) = resolveOrCreateCategoryForVoice(
                                    preferredCatId = action.newCategoryId,
                                    preferredCatName = action.newCategoryName,
                                    existingCategories = liveCategories
                                )
                                createdCatId = newCatId
                                resolvedId
                            } else {
                                target.categoryId
                            }

                            val nextSaleCurrency = action.currency?.code ?: target.saleCurrency
                            val nextPurchaseCurrency = action.currency?.code ?: target.purchaseCurrency
                            val nextPurchasePrice = if (isAdmin) (action.newPurchasePrice ?: target.purchasePrice) else target.purchasePrice
                            val nextCostUsd = if (isAdmin && action.newPurchasePrice != null) {
                                CurrencyUtils.toUsd(nextPurchasePrice, CurrencyCode.fromString(nextPurchaseCurrency), rate)
                            } else {
                                target.weightedAvgCostUsd
                            }
                            val updated = target.copy(
                                name = action.newName.ifBlank { target.name },
                                categoryId = nextCatId,
                                saleCurrency = nextSaleCurrency,
                                purchaseCurrency = nextPurchaseCurrency,
                                retailPrice = if (isAdmin || canEditPrices) (action.newRetailPrice ?: target.retailPrice) else target.retailPrice,
                                purchasePrice = nextPurchasePrice,
                                wholesalePrice = if (isAdmin || canEditPrices) (action.newWholesalePrice ?: target.wholesalePrice) else target.wholesalePrice,
                                weightedAvgCostUsd = nextCostUsd,
                                quantity = if (isAdmin) (action.newQuantity ?: target.quantity) else target.quantity,
                                updatedAt = System.currentTimeMillis()
                            )
                            storeRepository.saveProduct(updated, currentUserId, actorName(), isNew = false)
                            VoiceExecutionBannerState(
                                summaryAr = action.summaryAr,
                                canUndo = true,
                                token = VoiceUndoToken.UpdatedProduct(target, createdCatId)
                            )
                        }
                    }

                    is VoiceParsedAction.CategoryAction -> {
                        when (val cmd = action.command) {
                            is VoiceParsedAction.CategoryCommand.CreateCategory -> {
                                val created = storeRepository.saveCategory(cmd.name, "hardware", currentUserId, actorName())
                                VoiceExecutionBannerState(
                                    summaryAr = "تم إنشاء التصنيف (${created.name})",
                                    canUndo = true,
                                    token = VoiceUndoToken.CreatedCategory(created.id)
                                )
                            }
                            is VoiceParsedAction.CategoryCommand.RenameCategory -> {
                                storeRepository.renameCategory(cmd.existing.id, cmd.newName, currentUserId, actorName())
                                VoiceExecutionBannerState(
                                    summaryAr = action.summaryAr,
                                    canUndo = true,
                                    token = VoiceUndoToken.UpdatedCategory(cmd.existing)
                                )
                            }
                            is VoiceParsedAction.CategoryCommand.MoveProduct -> {
                                storeRepository.moveProductToCategory(cmd.product.id, cmd.targetCategory.id, currentUserId, actorName())
                                VoiceExecutionBannerState(
                                    summaryAr = action.summaryAr,
                                    canUndo = true,
                                    token = VoiceUndoToken.UpdatedProduct(cmd.product, null)
                                )
                            }
                            null -> throw IllegalArgumentException(action.summaryAr)
                        }
                    }

                    is VoiceParsedAction.ExpenseAction -> {
                        val amt = action.amount?.takeIf { it > 0.0 }
                            ?: throw IllegalArgumentException("يرجى تحديد قيمة المصروف أو السحب بالصوت")
                        val exp = storeRepository.addExpenseReturningEntity(
                            category = action.category,
                            title = action.title,
                            amount = amt,
                            currency = action.currency,
                            exchangeRate = rate,
                            receiptUri = "",
                            note = action.note,
                            actorUid = currentUserId,
                            actorName = actorName(),
                            entryType = action.entryType,
                            expenseDateKey = action.expenseDateKey
                        )
                        VoiceExecutionBannerState(
                            summaryAr = action.summaryAr,
                            canUndo = true,
                            token = VoiceUndoToken.CreatedExpense(exp)
                        )
                    }

                    is VoiceParsedAction.PartyAction -> {
                        require(action.isCreate && action.name.isNotBlank()) { "يرجى ذكر اسم الزبون أو المورد لإضافته" }
                        val id = UUID.randomUUID().toString()
                        if (action.isSupplier) {
                            storeRepository.saveSupplier(
                                SupplierEntity(id = id, name = action.name, phone = action.phone, address = action.address),
                                currentUserId,
                                actorName(),
                                isNew = true
                            )
                        } else {
                            storeRepository.saveCustomer(
                                CustomerEntity(id = id, name = action.name, phone = action.phone, address = action.address),
                                currentUserId,
                                actorName(),
                                isNew = true
                            )
                        }
                        VoiceExecutionBannerState(
                            summaryAr = action.summaryAr,
                            canUndo = true,
                            token = VoiceUndoToken.CreatedParty(id, action.isSupplier)
                        )
                    }

                    is VoiceParsedAction.PosOrderAction -> {
                        require(action.lines.isNotEmpty()) { "لم يُطابق أي صنف في المخزون لإضافته للسلة" }
                        val prevCart = _cartLines.value.toList()
                        addVoiceCartLines(action.lines)
                        VoiceExecutionBannerState(
                            summaryAr = action.summaryAr,
                            canUndo = true,
                            token = VoiceUndoToken.AddedToCart(prevCart)
                        )
                    }

                    is VoiceParsedAction.PurchaseOrderAction -> {
                        throw IllegalArgumentException("لإتمام فاتورة الشراء، افتح قسم الفواتير > شراء")
                    }
                }
            }.onSuccess { banner ->
                _latestVoiceExecutionBanner.value = banner
                _snackbarMessage.tryEmit(banner.summaryAr)
                syncNow(silent = true)
            }.onFailure { err ->
                _snackbarMessage.tryEmit(err.localizedMessage ?: "تعذّر تنفيذ الأمر الصوتي")
            }
        }
    }

    private suspend fun resolveOrCreateCategoryForVoice(
        preferredCatId: String?,
        preferredCatName: String,
        existingCategories: List<CategoryEntity>
    ): Triple<String, String?, String> {
        val cleanName = preferredCatName.trim()
        val normName = CatalogBulkImportEngine.normalizeArabicKey(cleanName)
        val matched = existingCategories.firstOrNull { cat ->
            (!preferredCatId.isNullOrBlank() && cat.id == preferredCatId) ||
                (normName.isNotBlank() && CatalogBulkImportEngine.normalizeArabicKey(cat.name) == normName)
        }
        if (matched != null) {
            return Triple(matched.id, null, matched.name)
        }
        if (cleanName.isNotBlank()) {
            val created = storeRepository.saveCategory(cleanName, "hardware", currentUserId, actorName())
            return Triple(created.id, created.id, created.name)
        }
        val firstExisting = existingCategories.firstOrNull()
        if (firstExisting != null) {
            return Triple(firstExisting.id, null, firstExisting.name)
        }
        val fallbackCat = storeRepository.saveCategory("عامة", "hardware", currentUserId, actorName())
        return Triple(fallbackCat.id, fallbackCat.id, fallbackCat.name)
    }

    companion object {
        fun factory(
            currentUserId: String,
            container: com.example.di.AppContainer
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return MainViewModel(
                    appContext = container.appContext,
                    currentUserId = currentUserId,
                    storeRepository = container.storeRepository,
                    syncRepository = container.syncRepository,
                    authRepository = container.authRepository,
                    preferences = container.preferences,
                    pdfGenerator = container.pdfGenerator,
                    escPosPrinter = container.escPosPrinter,
                    backupManager = container.backupManager,
                    localSafBackupManager = container.localSafBackupManager,
                    driveBackupRepository = container.driveBackupRepository,
                    firestoreDatabaseId = container.firestoreDatabaseId,
                    isFirestorePersistenceEnabled = container.isFirestorePersistenceEnabled,
                    firebaseProjectId = container.firebaseProjectId,
                    localAiModelManager = container.localAiModelManager
                ) as T
            }
        }
    }
}
