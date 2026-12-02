package com.example

import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.backup.BackupScheduler
import com.example.data.local.AlMamoDatabase
import com.example.data.local.InvoiceEntity
import com.example.data.local.StoreMemberEntity
import com.example.data.remote.MembershipResolution
import com.example.domain.model.AppThemePalette
import com.example.domain.model.InvoiceType
import com.example.ui.components.ContextualVoiceModal
import com.example.ui.components.OfficialInvoicePreviewDialog
import com.example.ui.components.QuickSaleDialog
import com.example.ui.screens.auth.*
import com.example.ui.screens.home.DashboardScreen
import com.example.ui.screens.inventory.InventoryScreen
import com.example.ui.screens.invoices.InvoicesScreen
import com.example.ui.screens.more.MoreDestination
import com.example.ui.screens.more.MoreHubScreen
import com.example.ui.screens.pos.PosScreen
import com.example.ui.theme.AlMamoColors
import com.example.ui.theme.AlMamoTheme
import com.example.ui.theme.LossCrimson
import com.example.ui.theme.ProfitEmerald
import com.example.ui.viewmodel.MainViewModel
import com.example.ui.viewmodel.VoiceExecutionBannerState
import com.example.voice.VoiceScreenContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

enum class MainTab(
    val labelAr: String,
    val icon: ImageVector,
    val tag: String
) {
    HOME("الرئيسية", Icons.Default.Dashboard, "nav_home"),
    POS("البيع", Icons.Default.PointOfSale, "nav_pos"),
    INVENTORY("المخزون", Icons.Default.Inventory2, "nav_inventory"),
    INVOICES("الفواتير", Icons.Default.ReceiptLong, "nav_invoices"),
    MORE("المزيد", Icons.Default.Menu, "nav_more")
}

class MainActivity : FragmentActivity() {
    private val exitBackupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val app = application as AlMamoApp
        val container = app.container
        container.registerActiveActivity(this)
        splashScreen.setKeepOnScreenCondition { !app.isWarmupComplete.value }

        setContent {
            val themePalette by container.preferences.themePalette.collectAsStateWithLifecycle(
                initialValue = AppThemePalette.DAYLIGHT_SLATE
            )
            val activeLocalUserId by container.preferences.activeLocalUserId.collectAsStateWithLifecycle(
                initialValue = AlMamoDatabase.DEFAULT_LOCAL_ADMIN_ID
            )
            val dbSessionVersion by AlMamoDatabase.dbSessionVersion.collectAsStateWithLifecycle()
            val lockOnBackground by container.preferences.lockOnBackground.collectAsStateWithLifecycle(
                initialValue = false
            )
            var splashFinished by rememberSaveable { mutableStateOf(false) }
            var sessionAuthenticated by rememberSaveable { mutableStateOf(false) }
            var lockedExplicitly by rememberSaveable { mutableStateOf(false) }

            val latestLockOnBackground by rememberUpdatedState(lockOnBackground)
            val lifecycleOwner = LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_STOP &&
                        !isChangingConfigurations &&
                        latestLockOnBackground &&
                        sessionAuthenticated
                    ) {
                        lockedExplicitly = true
                        sessionAuthenticated = false
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }

            AlMamoTheme(palette = themePalette) {
                if (!splashFinished) {
                    BrandedSplashOverlay(onFinished = { splashFinished = true })
                } else {
                    // Always launch directly from local SQLite store (100% offline-ready, no Firebase auth wall)
                    key(activeLocalUserId, dbSessionVersion) {
                        val mainViewModel: MainViewModel = viewModel(
                            key = "${activeLocalUserId}_$dbSessionVersion",
                            factory = MainViewModel.factory(activeLocalUserId, container)
                        )
                        val storeState by mainViewModel.storeState.collectAsStateWithLifecycle()

                        if (!sessionAuthenticated) {
                            WorkshopLoginScreen(
                                members = storeState.members,
                                activeLocalUserId = activeLocalUserId,
                                biometricEnabled = storeState.biometricEnabled,
                                biometricAdminReady = storeState.biometricAdminReady,
                                biometricPasswordFallbackEnabled = storeState.biometricPasswordFallbackEnabled,
                                adminPasswordConfigured = storeState.adminPasswordConfigured,
                                suppressAutoBiometric = lockedExplicitly,
                                lockedFromSession = lockedExplicitly,
                                onLoginWithPassword = mainViewModel::loginWithAccountPassword,
                                onLoginOrClaimWithBiometric = mainViewModel::loginOrClaimAdminWithBiometric,
                                onResetPasswordAfterBiometric = mainViewModel::resetAdminPasswordAfterBiometric,
                                onCreateLocalAccount = mainViewModel::createLocalAccountFromLogin,
                                onExitApp = { finish() },
                                onLoginSuccess = {
                                    lockedExplicitly = false
                                    sessionAuthenticated = true
                                }
                            )
                        } else {
                            AuthenticatedRoot(
                                userEmail = "",
                                viewModel = mainViewModel,
                                onLockSession = {
                                    lockedExplicitly = true
                                    sessionAuthenticated = false
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        (application as? AlMamoApp)?.container?.registerActiveActivity(this)
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) {
            val app = application as? AlMamoApp ?: return
            exitBackupScope.launch {
                val prefs = app.container.preferences
                val backupOnExit = prefs.backupOnExit.first()
                val dirty = prefs.localDataDirtyForExitBackup.first()
                val treeUri = prefs.localSafTreeUri.first()
                if (backupOnExit && dirty && treeUri.isNotBlank()) {
                    BackupScheduler.scheduleExitLocalBackup(this@MainActivity)
                }
            }
        }
    }

    override fun onDestroy() {
        (application as? AlMamoApp)?.container?.unregisterActiveActivity(this)
        super.onDestroy()
    }
}

@Composable
private fun AuthenticatedRoot(
    userEmail: String,
    viewModel: MainViewModel,
    onLockSession: () -> Unit
) {
    val membership by viewModel.membership.collectAsStateWithLifecycle()
    val isLocked by viewModel.isLocked.collectAsStateWithLifecycle()
    val storeState by viewModel.storeState.collectAsStateWithLifecycle()
    val metrics by viewModel.dashboardMetrics.collectAsStateWithLifecycle()
    val cartLines by viewModel.cartLines.collectAsStateWithLifecycle()
    val isSyncing by viewModel.isSyncing.collectAsStateWithLifecycle()
    val isJoiningInvite by viewModel.isJoiningInvite.collectAsStateWithLifecycle()
    val inviteJoinError by viewModel.inviteJoinError.collectAsStateWithLifecycle()
    val databaseSearchResult by viewModel.databaseSearchResult.collectAsStateWithLifecycle()
    val isBulkImportBusy by viewModel.isBulkImportBusy.collectAsStateWithLifecycle()
    val bulkParsedSpreadsheet by viewModel.bulkParsedSpreadsheet.collectAsStateWithLifecycle()
    val bulkImportPreview by viewModel.bulkImportPreview.collectAsStateWithLifecycle()
    val bulkImportReport by viewModel.bulkImportReport.collectAsStateWithLifecycle()
    val isResettingData by viewModel.isResettingData.collectAsStateWithLifecycle()
    val voiceAutoExecuteEnabled by viewModel.voiceAutoExecuteEnabled.collectAsStateWithLifecycle()
    val latestVoiceExecutionBanner by viewModel.latestVoiceExecutionBanner.collectAsStateWithLifecycle()
    val localModelInstallStates by viewModel.localModelInstallStates.collectAsStateWithLifecycle()
    val activeVoiceModelId by viewModel.activeVoiceModelId.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(Unit) {
        viewModel.snackbarMessage.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    when (val res = membership) {
        is MembershipResolution.Loading -> {
            Scaffold(snackbarHost = { SnackbarHost(snackbarHostState) }) { innerPadding ->
                Box(
                    modifier = Modifier.fillMaxSize().padding(innerPadding),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator()
                        Text("جاري التحقق من عضوية المتجر...")
                    }
                }
            }
        }
        is MembershipResolution.NeedsInviteCode -> {
            WorkerInviteJoinScreen(
                userEmail = userEmail,
                isLoading = isJoiningInvite,
                errorMessage = inviteJoinError,
                onClearError = viewModel::clearInviteJoinError,
                onSubmitInviteCode = viewModel::joinWithInviteCode,
                onSignOut = viewModel::signOut
            )
        }
        is MembershipResolution.Suspended -> {
            SuspendedAccountScreen(
                reason = res.reason,
                onRetry = viewModel::resolveSession,
                onSignOut = viewModel::signOut
            )
        }
        is MembershipResolution.Error -> {
            SuspendedAccountScreen(
                reason = res.message,
                onRetry = viewModel::resolveSession,
                onSignOut = viewModel::signOut
            )
        }
        is MembershipResolution.Active -> {
            if (isLocked && storeState.hasPinLock) {
                PinLockScreen(
                    biometricEnabled = storeState.biometricEnabled,
                    onVerifyPin = viewModel::unlockWithPin,
                    onBiometricUnlocked = viewModel::unlockViaBiometric
                )
            } else {
                val member = res.member
                val isAdmin = member.role == "admin"
                val canViewReports = isAdmin || member.canViewReports

                var selectedTab by remember { mutableStateOf(MainTab.HOME) }
                var moreDestination by remember { mutableStateOf(MoreDestination.HUB) }
                var reportsInitialTab by remember { mutableIntStateOf(0) }
                var triggerAddProduct by remember { mutableStateOf(false) }
                var triggerInvoiceType by remember { mutableStateOf<InvoiceType?>(null) }
                var showQuickSaleDialog by remember { mutableStateOf(false) }
                var completedQuickSaleInvoice by remember { mutableStateOf<InvoiceEntity?>(null) }
                var showGlobalVoiceModal by remember { mutableStateOf(false) }

                val performLockSession: () -> Unit = {
                    showQuickSaleDialog = false
                    completedQuickSaleInvoice = null
                    showGlobalVoiceModal = false
                    triggerAddProduct = false
                    triggerInvoiceType = null
                    moreDestination = MoreDestination.HUB
                    selectedTab = MainTab.HOME
                    MetallicSoundEngine.tick()
                    onLockSession()
                }

                if (selectedTab != MainTab.HOME && (selectedTab != MainTab.MORE || moreDestination == MoreDestination.HUB)) {
                    BackHandler { selectedTab = MainTab.HOME }
                }

                val ext = AlMamoColors.current

                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val useRail = maxWidth >= 600.dp

                    Scaffold(
                        snackbarHost = { SnackbarHost(snackbarHostState) },
                        topBar = {
                            SessionSecurityTopBar(
                                member = member,
                                activeTabLabel = selectedTab.labelAr,
                                onOpenGlobalVoice = { showGlobalVoiceModal = true },
                                onOpenSecuritySettings = {
                                    if (isAdmin) {
                                        selectedTab = MainTab.MORE
                                        moreDestination = MoreDestination.SECURITY_SETTINGS
                                    }
                                },
                                onLockSession = performLockSession
                            )
                        },
                        bottomBar = {
                            if (!useRail) {
                                NavigationBar(
                                    containerColor = ext.navBarContainer,
                                    tonalElevation = 4.dp
                                ) {
                                    MainTab.entries.forEach { tab ->
                                        NavigationBarItem(
                                            selected = selectedTab == tab,
                                            onClick = {
                                                if (tab == MainTab.MORE && selectedTab == MainTab.MORE) {
                                                    moreDestination = MoreDestination.HUB
                                                } else {
                                                    selectedTab = tab
                                                }
                                            },
                                            colors = NavigationBarItemDefaults.colors(
                                                selectedIconColor = ext.navBarActive,
                                                selectedTextColor = ext.navBarActive,
                                                indicatorColor = ext.navBarActive.copy(alpha = 0.16f),
                                                unselectedIconColor = ext.navBarInactive,
                                                unselectedTextColor = ext.navBarInactive
                                            ),
                                            icon = { Icon(tab.icon, contentDescription = tab.labelAr) },
                                            label = { Text(tab.labelAr) },
                                            modifier = Modifier.testTag(tab.tag)
                                        )
                                    }
                                }
                            }
                        }
                    ) { innerPadding ->
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                        ) {
                            if (useRail) {
                                NavigationRail(containerColor = ext.navBarContainer) {
                                    Spacer(Modifier.height(12.dp))
                                    MainTab.entries.forEach { tab ->
                                        NavigationRailItem(
                                            selected = selectedTab == tab,
                                            onClick = {
                                                if (tab == MainTab.MORE && selectedTab == MainTab.MORE) {
                                                    moreDestination = MoreDestination.HUB
                                                } else {
                                                    selectedTab = tab
                                                }
                                            },
                                            colors = NavigationRailItemDefaults.colors(
                                                selectedIconColor = ext.navBarActive,
                                                selectedTextColor = ext.navBarActive,
                                                indicatorColor = ext.navBarActive.copy(alpha = 0.16f),
                                                unselectedIconColor = ext.navBarInactive,
                                                unselectedTextColor = ext.navBarInactive
                                            ),
                                            icon = { Icon(tab.icon, contentDescription = tab.labelAr) },
                                            label = { Text(tab.labelAr) },
                                            modifier = Modifier.testTag(tab.tag)
                                        )
                                    }
                                }
                            }

                            Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                latestVoiceExecutionBanner?.let { banner ->
                                    VoiceExecutionUndoBanner(
                                        banner = banner,
                                        onQuickUndo = viewModel::undoLastVoiceAction,
                                        onDismiss = viewModel::dismissVoiceExecutionBanner
                                    )
                                }
                                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                    when (selectedTab) {
                                        MainTab.HOME -> {
                                            DashboardScreen(
                                                state = storeState,
                                                metrics = metrics,
                                                member = member,
                                                isSyncing = isSyncing,
                                                onSyncNow = { viewModel.syncNow(silent = false) },
                                                onSaveExchangeRate = { rate, note -> viewModel.saveExchangeRate(rate, note) },
                                                onSetThemePalette = viewModel::setThemePalette,
                                                onOpenQuickPos = { showQuickSaleDialog = true },
                                                onOpenPurchases = {
                                                    triggerInvoiceType = if (isAdmin) InvoiceType.PURCHASE else null
                                                    selectedTab = MainTab.INVOICES
                                                },
                                                onOpenAddProduct = {
                                                    triggerAddProduct = true
                                                    selectedTab = MainTab.INVENTORY
                                                },
                                                onOpenReports = {
                                                    if (canViewReports) {
                                                        reportsInitialTab = 1
                                                        selectedTab = MainTab.MORE
                                                        moreDestination = MoreDestination.REPORTS
                                                    }
                                                },
                                                onOpenComprehensiveReport = {
                                                    if (canViewReports) {
                                                        reportsInitialTab = 0
                                                        selectedTab = MainTab.MORE
                                                        moreDestination = MoreDestination.REPORTS
                                                    }
                                                },
                                                onOpenInventory = { selectedTab = MainTab.INVENTORY },
                                                onOpenSettings = {
                                                    selectedTab = MainTab.MORE
                                                    moreDestination = MoreDestination.SETTINGS
                                                },
                                                onOpenLocalBackup = {
                                                    selectedTab = MainTab.MORE
                                                    moreDestination = MoreDestination.LOCAL_BACKUP
                                                },
                                                databaseSearchResult = databaseSearchResult,
                                                onSearchDatabase = viewModel::searchDatabase,
                                                onSwitchEmployee = viewModel::switchLocalEmployee,
                                                onMarkNotificationRead = viewModel::markNotificationRead,
                                                onMarkAllNotificationsRead = viewModel::markAllNotificationsRead,
                                                isResettingData = isResettingData,
                                                onWipeStoreData = viewModel::resetAllStoreData,
                                                onExportJsonBackupUri = viewModel::exportBackupToUri
                                            )
                                        }
                                    MainTab.POS -> {
                                        PosScreen(
                                            state = storeState,
                                            member = member,
                                            cartLines = cartLines,
                                            latestRate = metrics.latestRateSypPerUsd,
                                            onAddToCart = viewModel::addToCart,
                                            onBarcodeScanned = viewModel::addProductByBarcode,
                                            onUpdateCartLine = viewModel::updateCartLine,
                                            onClearCart = viewModel::clearCart,
                                            onCheckout = viewModel::checkoutInvoice,
                                            onSharePdf = viewModel::shareInvoicePdf,
                                            onPrintInvoice = viewModel::printInvoiceAuto,
                                            onAddVoiceCartLines = viewModel::addVoiceCartLines
                                        )
                                    }
                                    MainTab.INVENTORY -> {
                                        InventoryScreen(
                                            state = storeState,
                                            member = member,
                                            latestRate = metrics.latestRateSypPerUsd,
                                            onSaveProduct = viewModel::saveProduct,
                                            onSaveCategory = viewModel::saveCategory,
                                            onRenameCategory = viewModel::renameCategory,
                                            onMoveProductToCategory = viewModel::moveProductToCategory,
                                            onMoveAllCategoryProducts = viewModel::moveAllCategoryProducts,
                                            onBulkReprice = viewModel::bulkReprice,
                                            onStocktake = viewModel::recordStocktake,
                                            onImportCsv = viewModel::importCsvProducts,
                                            onDeleteProduct = viewModel::deleteProduct,
                                            isBulkImportBusy = isBulkImportBusy,
                                            bulkParsedSpreadsheet = bulkParsedSpreadsheet,
                                            bulkImportPreview = bulkImportPreview,
                                            bulkImportReport = bulkImportReport,
                                            onDownloadCatalogTemplate = viewModel::downloadCatalogTemplate,
                                            onParseCatalogImportUri = viewModel::parseCatalogImportUri,
                                            onRebuildCatalogImportPreview = viewModel::rebuildCatalogImportPreview,
                                            onExecuteBulkCatalogImport = viewModel::executeBulkCatalogImport,
                                            onExportCatalogImportErrors = viewModel::exportCatalogImportErrors,
                                            onResetBulkImportState = viewModel::resetBulkImportState,
                                            initialOpenAddProduct = triggerAddProduct,
                                            onConsumeQuickTrigger = { triggerAddProduct = false }
                                        )
                                    }
                                    MainTab.INVOICES -> {
                                        InvoicesScreen(
                                            state = storeState,
                                            member = member,
                                            latestRate = metrics.latestRateSypPerUsd,
                                            onCreatePurchaseOrReturn = { type, lines, partyId, partyName, payMethod, curr, paid, notes ->
                                                viewModel.checkoutInvoice(
                                                    invoiceType = type,
                                                    lines = lines,
                                                    partyId = partyId,
                                                    partyName = partyName,
                                                    paymentMethod = payMethod,
                                                    invoiceCurrency = curr,
                                                    discountInCurrency = 0.0,
                                                    paidInCurrency = paid,
                                                    dueDate = "",
                                                    notes = notes,
                                                    shouldPrintAfter = false
                                                )
                                            },
                                            onPrintInvoice = viewModel::printInvoiceAuto,
                                            onShareInvoicePdf = viewModel::shareInvoicePdf,
                                            onCancelInvoice = viewModel::cancelInvoice,
                                            initialCreateType = triggerInvoiceType,
                                            onConsumeQuickTrigger = { triggerInvoiceType = null }
                                        )
                                    }
                                    MainTab.MORE -> {
                                            MoreHubScreen(
                                                currentDest = moreDestination,
                                                onNavigate = {
                                                    if (it == MoreDestination.REPORTS) {
                                                        reportsInitialTab = 0
                                                    }
                                                    moreDestination = it
                                                },
                                                state = storeState,
                                                metrics = metrics,
                                                member = member,
                                                viewModel = viewModel,
                                                reportsInitialTab = reportsInitialTab,
                                                onLockSession = performLockSession,
                                                onOpenGlobalVoice = { showGlobalVoiceModal = true }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (showQuickSaleDialog) {
                        QuickSaleDialog(
                            state = storeState,
                            cartLines = cartLines,
                            latestRate = metrics.latestRateSypPerUsd,
                            onAddToCart = viewModel::addToCart,
                            onBarcodeScanned = viewModel::addProductByBarcode,
                            onUpdateCartLine = viewModel::updateCartLine,
                            onClearCart = viewModel::clearCart,
                            onDismiss = { showQuickSaleDialog = false },
                            onCheckout = viewModel::checkoutInvoice,
                            onSharePdf = viewModel::shareInvoicePdf,
                            onCompletedShowInvoice = { inv -> completedQuickSaleInvoice = inv },
                            onAddVoiceCartLines = viewModel::addVoiceCartLines
                        )
                    }

                    if (showGlobalVoiceModal) {
                        val activeSpec = remember(localModelInstallStates, activeVoiceModelId) {
                            viewModel.localAiModelManager?.getActiveVoiceModelSpec()
                        }
                        val activeEngineLabel = if (activeSpec != null) {
                            "Vosk أوفلاين نشط: ${activeSpec.nameAr}"
                        } else {
                            "محرك صوت النظام • يُنصح بتحميل نموذج أوفلاين"
                        }
                        ContextualVoiceModal(
                            voiceContext = VoiceScreenContext.GLOBAL_DIRECT,
                            state = storeState,
                            onDismiss = { showGlobalVoiceModal = false },
                            onConfirmAction = { action ->
                                viewModel.executeDirectVoiceCommand(action)
                                showGlobalVoiceModal = false
                            },
                            activeSpeechEngineLabel = activeEngineLabel,
                            modelDirProvider = { viewModel.localAiModelManager?.getActiveVoskModelDirectory() },
                            modelNameProvider = { activeSpec?.nameAr.orEmpty() },
                            autoExecuteEnabled = voiceAutoExecuteEnabled,
                            onOpenModelManager = {
                                showGlobalVoiceModal = false
                                selectedTab = MainTab.MORE
                                moreDestination = MoreDestination.LOCAL_AI_MODELS
                            }
                        )
                    }

                    completedQuickSaleInvoice?.let { inv ->
                        val invItems = remember(storeState.allInvoiceItems, inv.id) {
                            storeState.allInvoiceItems.filter { it.invoiceId == inv.id }
                        }
                        val customer = remember(storeState.customers, inv.id) {
                            storeState.customers.firstOrNull { it.id == inv.partyId }
                                ?: storeState.customers.firstOrNull { it.name == inv.partyName }
                        }
                        OfficialInvoicePreviewDialog(
                            invoice = inv,
                            items = invItems,
                            settings = storeState.settings,
                            partyPhone = customer?.phone.orEmpty(),
                            partyAddress = customer?.address.orEmpty(),
                            canDelete = false,
                            onPrint = { opts -> viewModel.printInvoiceAuto(inv, opts) },
                            onSharePdf = { opts -> viewModel.shareInvoicePdf(inv, opts) },
                            onDismiss = { completedQuickSaleInvoice = null }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionSecurityTopBar(
    member: StoreMemberEntity,
    activeTabLabel: String,
    onOpenGlobalVoice: () -> Unit,
    onOpenSecuritySettings: () -> Unit,
    onLockSession: () -> Unit
) {
    val ext = AlMamoColors.current
    val isAdmin = member.role == "admin"

    Surface(
        color = ext.headerContainer,
        contentColor = ext.onHeaderContainer,
        shadowElevation = 2.dp
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(if (isAdmin) ProfitEmerald else ext.headerAccent)
                    )
                    Text(
                        text = if (isAdmin) {
                            "المدير: ${member.displayName} • $activeTabLabel"
                        } else {
                            "الموظف: ${member.displayName} (${member.devicePrefix}) • $activeTabLabel"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = ext.onHeaderContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    IconButton(
                        onClick = onOpenGlobalVoice,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("top_global_voice_mic_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Mic,
                            contentDescription = "الأمر الصوتي الفوري للمتجر",
                            tint = ext.headerAccent,
                            modifier = Modifier.size(21.dp)
                        )
                    }

                    if (isAdmin) {
                        IconButton(
                            onClick = onOpenSecuritySettings,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("top_security_settings_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Security,
                                contentDescription = "إعدادات الأمان والبصمة",
                                tint = ext.headerAccent,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }

                    Surface(
                        onClick = onLockSession,
                        shape = RoundedCornerShape(999.dp),
                        color = LossCrimson.copy(alpha = 0.22f),
                        border = BorderStroke(1.dp, Color(0xFFFF8A80).copy(alpha = 0.65f)),
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 40.dp)
                            .minimumInteractiveComponentSize()
                            .testTag("top_lock_session_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = "قفل الجلسة والخروج إلى شاشة الدخول",
                                tint = Color(0xFFFFCDD2),
                                modifier = Modifier.size(17.dp)
                            )
                            Text(
                                text = "قفل",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                    }
                }
            }
            HorizontalDivider(color = ext.onHeaderContainer.copy(alpha = 0.12f))
        }
    }
}

@Composable
private fun VoiceExecutionUndoBanner(
    banner: VoiceExecutionBannerState,
    onQuickUndo: () -> Unit,
    onDismiss: () -> Unit
) {
    val ext = AlMamoColors.current
    Surface(
        color = ext.profitContainer,
        contentColor = ext.onProfitContainer,
        border = BorderStroke(1.dp, ext.profit.copy(alpha = 0.45f)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag("voice_undo_banner")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.CheckCircle,
                contentDescription = null,
                tint = ext.onProfitContainer,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = banner.summaryAr,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = ext.onProfitContainer,
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (banner.canUndo) {
                Button(
                    onClick = onQuickUndo,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ext.loss,
                        contentColor = Color.White
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 40.dp)
                        .testTag("voice_quick_undo_btn")
                ) {
                    Icon(Icons.Default.Undo, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("تراجع سريع", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                }
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.minimumInteractiveComponentSize()
            ) {
                Icon(Icons.Default.Close, contentDescription = "إغلاق إشعار الأمر الصوتي", modifier = Modifier.size(18.dp))
            }
        }
    }
}


