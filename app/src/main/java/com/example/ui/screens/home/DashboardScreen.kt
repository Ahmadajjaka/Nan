package com.example.ui.screens.home

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.example.data.local.ProductEntity
import com.example.data.local.StoreMemberEntity
import com.example.data.repository.DatabaseSearchResult
import com.example.domain.model.*
import com.example.ui.components.*
import com.example.ui.theme.*
import com.example.ui.viewmodel.StoreDataState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DashboardScreen(
    state: StoreDataState,
    metrics: DashboardMetrics,
    member: StoreMemberEntity,
    isSyncing: Boolean,
    onSyncNow: () -> Unit,
    onSaveExchangeRate: (Double, String) -> Unit,
    onSetThemePalette: (AppThemePalette) -> Unit,
    onOpenQuickPos: () -> Unit,
    onOpenPurchases: () -> Unit,
    onOpenAddProduct: () -> Unit,
    onOpenReports: () -> Unit,
    onOpenInventory: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenLocalBackup: () -> Unit = {},
    onOpenComprehensiveReport: () -> Unit = onOpenReports,
    databaseSearchResult: DatabaseSearchResult = DatabaseSearchResult(),
    onSearchDatabase: (String) -> Unit = {},
    onSwitchEmployee: (String, String, (Boolean, String?) -> Unit) -> Unit = { _, _, cb -> cb(true, null) },
    onMarkNotificationRead: (String) -> Unit = {},
    onMarkAllNotificationsRead: () -> Unit = {},
    isResettingData: Boolean = false,
    onWipeStoreData: (Boolean) -> Unit = {},
    onExportJsonBackupUri: (Uri) -> Unit = {}
) {
    val ext = AlMamoColors.current
    val isAdmin = member.role == "admin"
    val canViewProfit = isAdmin || member.canViewProfit
    val canViewReports = isAdmin || member.canViewReports
    val canEditInventory = isAdmin || member.canEditPrices
    val primaryCurrency = CurrencyCode.fromString(state.settings.primaryCurrency)
    val secondaryCurrency = if (primaryCurrency == CurrencyCode.USD) CurrencyCode.SYP else CurrencyCode.USD
    val numeralStyle = NumeralStyle.fromString(state.settings.numeralStyle)
    val rate = metrics.latestRateSypPerUsd

    var showRateDialog by remember { mutableStateOf(false) }
    var showThemeDialog by remember { mutableStateOf(false) }
    var showSearchDialog by remember { mutableStateOf(false) }
    var showSwitcherDialog by remember { mutableStateOf(false) }
    var showNotificationsDialog by remember { mutableStateOf(false) }
    var showWipeStep1 by remember { mutableStateOf(false) }
    var showWipeStep2 by remember { mutableStateOf(false) }
    var wipeClearLocalFiles by remember { mutableStateOf(true) }
    var wipeConfirmWord by remember { mutableStateOf("") }
    var chartDays by remember { mutableIntStateOf(7) }
    var activeTab by remember { mutableIntStateOf(0) }

    val quickJsonExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            onExportJsonBackupUri(uri)
        }
    }

    val categoryMap = remember(state.categories) { state.categories.associateBy { it.id } }

    val productPerf = remember(state.products, state.categories, state.invoices, state.allInvoiceItems) {
        AnalyticsCalculator.computeProductPerformance(
            products = state.products,
            categories = state.categories,
            invoices = state.invoices,
            invoiceItems = state.allInvoiceItems
        )
    }
    val stagnantProducts = remember(state.products) {
        AnalyticsCalculator.computeStagnantProducts(state.products)
    }
    val lowStockProducts = remember(state.products) {
        state.products.filter { it.quantity <= it.minStockAlert }.sortedBy { it.quantity }
    }
    val highlightedStockProducts = remember(state.products, lowStockProducts) {
        val lowIds = lowStockProducts.map { it.id }.toSet()
        val others = state.products.filter { it.id !in lowIds }.sortedByDescending { it.updatedAt }
        (lowStockProducts + others).take(4)
    }
    val workerPerf = remember(state.invoices) {
        AnalyticsCalculator.computeWorkerPerformance(state.invoices)
    }

    val todayFormatted = remember(numeralStyle) {
        val raw = SimpleDateFormat("EEEE، d MMMM yyyy", Locale.forLanguageTag("ar")).format(Date())
        if (numeralStyle == NumeralStyle.ARABIC) CurrencyUtils.toArabicDigits(raw) else raw
    }

    val salesChangePercent = remember(metrics.todaySalesUsd, metrics.yesterdaySalesUsd) {
        when {
            metrics.yesterdaySalesUsd > 0.01 ->
                ((metrics.todaySalesUsd - metrics.yesterdaySalesUsd) / metrics.yesterdaySalesUsd) * 100.0
            metrics.todaySalesUsd > 0.01 -> 100.0
            else -> 0.0
        }
    }

    fun formatDualPair(usd: Double): Pair<String, String> {
        val pVal = CurrencyUtils.fromUsd(usd, primaryCurrency, rate)
        val sVal = CurrencyUtils.fromUsd(usd, secondaryCurrency, rate)
        return CurrencyUtils.formatAmount(pVal, primaryCurrency, numeralStyle) to
            CurrencyUtils.formatAmount(sVal, secondaryCurrency, numeralStyle)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Executive Store Header Bar
        Surface(
            color = ext.headerContainer,
            contentColor = ext.onHeaderContainer,
            shadowElevation = 2.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        color = ext.headerAccent.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.size(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.Storefront,
                                contentDescription = state.settings.storeName,
                                tint = ext.headerAccent,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    Column {
                        Text(
                            text = state.settings.storeName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = ext.onHeaderContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${member.displayName} • ${if (isAdmin) "المدير" else "عامل (${member.devicePrefix})"} • ${if (state.firebaseEnabled) "SQLite + سحابة" else "محلي SQLite (100% أوفلاين)"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = ext.onHeaderContainer.copy(alpha = 0.72f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(0.dp)
                ) {
                    IconButton(
                        onClick = { showSearchDialog = true },
                        modifier = Modifier.testTag("dashboard_search_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = "بحث شامل في قاعدة البيانات",
                            tint = ext.onHeaderContainer
                        )
                    }

                    if (state.members.size > 1) {
                        IconButton(
                            onClick = { showSwitcherDialog = true },
                            modifier = Modifier.testTag("dashboard_switch_employee_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.SwitchAccount,
                                contentDescription = "تبديل الموظف النشط",
                                tint = ext.headerAccent
                            )
                        }
                    }

                    IconButton(
                        onClick = { showThemeDialog = true },
                        modifier = Modifier.testTag("theme_picker_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Palette,
                            contentDescription = "تغيير السمة والألوان",
                            tint = ext.headerAccent
                        )
                    }

                    Box {
                        IconButton(
                            onClick = { showNotificationsDialog = true },
                            modifier = Modifier.testTag("low_stock_bell_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Notifications,
                                contentDescription = "الإشعارات والتنبيهات",
                                tint = ext.onHeaderContainer
                            )
                        }
                        if (lowStockProducts.isNotEmpty() || state.unreadNotificationCount > 0) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = 8.dp, end = 8.dp)
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(PurchaseOrangeBg)
                            )
                        }
                    }

                    if (state.firebaseEnabled) {
                        Box {
                            IconButton(
                                onClick = onSyncNow,
                                enabled = !isSyncing,
                                modifier = Modifier.testTag("dashboard_sync_button")
                            ) {
                                if (isSyncing) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        color = ext.headerAccent,
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.Sync,
                                        contentDescription = "مزامنة الآن",
                                        tint = ext.onHeaderContainer
                                    )
                                }
                            }
                            if (state.pendingSyncCount > 0 && !isSyncing) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(top = 8.dp, end = 8.dp)
                                        .size(9.dp)
                                        .clip(CircleShape)
                                        .background(ext.headerAccent)
                                )
                            }
                        }
                    } else {
                        IconButton(
                            onClick = onOpenLocalBackup,
                            modifier = Modifier.testTag("dashboard_local_backup_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Backup,
                                contentDescription = "النسخ الاحتياطي المحلي",
                                tint = ext.headerAccent
                            )
                        }
                    }

                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.testTag("dashboard_settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "الإعدادات",
                            tint = ext.onHeaderContainer
                        )
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Section Title: ملخص اليوم + Arabic Date
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                color = ext.heroAccent.copy(alpha = 0.22f),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.size(30.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.CalendarMonth,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            Text(
                                text = "ملخص اليوم",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }
                        Text(
                            text = todayFormatted,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, ext.cardBorder),
                        modifier = Modifier.clickable { showThemeDialog = true }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(ext.actionSaleBg)
                            )
                            Text(
                                text = if (ext.isDark) "ليلي" else "نهاري",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            // Hero Net Sales Card
            item {
                val (todaySalesP, todaySalesS) = formatDualPair(metrics.todaySalesUsd)
                val trendSign = if (salesChangePercent >= 0) "+" else ""
                val trendFormatted = CurrencyUtils.formatPercent(salesChangePercent, numeralStyle)

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(ext.heroCardStart, ext.heroCardEnd)
                            )
                        )
                        .clickable { onOpenQuickPos() }
                ) {
                    AsyncImage(
                        model = R.drawable.img_store_banner,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .matchParentSize()
                            .alpha(0.18f)
                    )
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(
                                        ext.heroCardStart.copy(alpha = 0.92f),
                                        ext.heroCardEnd.copy(alpha = 0.72f)
                                    )
                                )
                            )
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 18.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Payments,
                                    contentDescription = null,
                                    tint = ext.heroAccent,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "صافي المبيعات",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = ext.onHeroCard.copy(alpha = 0.9f),
                                    fontWeight = FontWeight.SemiBold
                                )
                            }

                            Text(
                                text = todaySalesP,
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold,
                                color = ext.onHeroCard,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )

                            Text(
                                text = todaySalesS,
                                style = MaterialTheme.typography.bodySmall,
                                color = ext.onHeroCard.copy(alpha = 0.75f)
                            )

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "مقارنةً بيوم أمس",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ext.onHeroCard.copy(alpha = 0.8f)
                                )
                                Surface(
                                    color = (if (salesChangePercent >= 0) ext.heroAccent else ext.loss)
                                        .copy(alpha = 0.2f),
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = "$trendSign$trendFormatted",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (salesChangePercent >= 0) ext.heroAccent else Color(0xFFFCA5A5),
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }

                        HeroGrowthSparkGraphic(
                            accentColor = ext.heroAccent,
                            modifier = Modifier
                                .size(width = 96.dp, height = 74.dp)
                                .padding(start = 8.dp)
                        )
                    }
                }
            }

            // 4 Quick Action Tiles (بيع جديد | شراء | إضافة صنف | جرد)
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    QuickActionTile(
                        label = "بيع جديد",
                        icon = Icons.Default.AddShoppingCart,
                        containerColor = ext.actionSaleBg,
                        contentColor = ext.onActionSale,
                        modifier = Modifier.weight(1f).testTag("quick_action_sale"),
                        onClick = onOpenQuickPos
                    )
                    QuickActionTile(
                        label = "شراء",
                        icon = Icons.Default.Inventory,
                        containerColor = ext.actionPurchaseBg,
                        contentColor = ext.onActionPurchase,
                        modifier = Modifier.weight(1f).testTag("quick_action_purchase"),
                        onClick = onOpenPurchases
                    )
                    QuickActionTile(
                        label = "إضافة صنف",
                        icon = Icons.Default.AddCircle,
                        containerColor = ext.actionAddBg,
                        contentColor = ext.onActionAdd,
                        modifier = Modifier.weight(1f).testTag("quick_action_add_product"),
                        onClick = if (canEditInventory) onOpenAddProduct else onOpenInventory
                    )
                    QuickActionTile(
                        label = "جرد",
                        icon = Icons.Default.FactCheck,
                        containerColor = ext.actionStocktakeBg,
                        contentColor = ext.onActionStocktake,
                        modifier = Modifier.weight(1f).testTag("quick_action_stocktake"),
                        onClick = onOpenInventory
                    )
                }
            }

            // Inventory Movement / Stock Card matching mockup
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, ext.cardBorder),
                    shadowElevation = if (ext.isDark) 0.dp else 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Inventory2,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = "حركة المخزون",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { onOpenInventory() }
                                    .padding(horizontal = 6.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = "عرض الكل",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = ext.profit
                                )
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = "عرض الكل",
                                    tint = ext.profit,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        if (highlightedStockProducts.isEmpty()) {
                            Text(
                                text = "أضف أصناف المتجر لمتابعة الكميات المتوفرة وتنبيهات المخزون المنخفض.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            highlightedStockProducts.forEachIndexed { index, product ->
                                StockHighlightRow(
                                    product = product,
                                    categoryName = categoryMap[product.categoryId]?.name ?: "خردوات",
                                    numeralStyle = numeralStyle,
                                    onClick = onOpenInventory
                                )
                                if (index < highlightedStockProducts.lastIndex) {
                                    HorizontalDivider(color = ext.cardBorder.copy(alpha = 0.7f))
                                }
                            }
                        }

                        if (lowStockProducts.isNotEmpty()) {
                            Surface(
                                color = ext.alertBannerBg,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onOpenInventory() }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .background(ext.alertBannerIconBg.copy(alpha = 0.35f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Campaign,
                                            contentDescription = null,
                                            tint = ext.alertBannerText,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    val countText = CurrencyUtils.formatQuantity(lowStockProducts.size.toDouble(), numeralStyle)
                                    Text(
                                        text = "لديك $countText أصناف بمخزون منخفض يجب إعادة طلبها.",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = ext.alertBannerText,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                        contentDescription = null,
                                        tint = ext.alertBannerText,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Exchange Rate Banner
            item {
                ExchangeRateBanner(
                    rateSypPerUsd = rate,
                    isTodayRateSet = metrics.isTodayRateSet,
                    numeralStyle = numeralStyle,
                    canEdit = isAdmin,
                    onEditClick = { showRateDialog = true }
                )
            }

            // Profit, Expenses & Debt KPIs
            item {
                val (todayProfitP, todayProfitS) = formatDualPair(metrics.todayProfitUsd)
                val (weeklyProfitP, weeklyProfitS) = formatDualPair(metrics.weeklyProfitUsd)
                val (monthProfitP, monthProfitS) = formatDualPair(metrics.monthProfitUsd)
                val (expP, expS) = formatDualPair(metrics.monthExpensesUsd)
                val (recP, _) = formatDualPair(metrics.receivablesTotalUsd)
                val (payP, _) = formatDualPair(metrics.payablesTotalUsd)

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (canViewProfit || canViewReports) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (canViewProfit) {
                                KpiMetricCard(
                                    title = "صافي ربح اليوم",
                                    primaryValue = todayProfitP,
                                    secondaryValue = todayProfitS,
                                    badgeText = CurrencyUtils.formatPercent(metrics.todayProfitPercent, numeralStyle),
                                    trendUp = metrics.todayProfitUsd >= metrics.yesterdayProfitUsd,
                                    icon = Icons.Default.AttachMoney,
                                    accentColor = if (metrics.todayProfitUsd >= 0) ext.profit else ext.loss,
                                    modifier = Modifier.weight(1f)
                                )
                                KpiMetricCard(
                                    title = "ربح الأسبوع (7 أيام)",
                                    primaryValue = weeklyProfitP,
                                    secondaryValue = weeklyProfitS,
                                    badgeText = CurrencyUtils.formatPercent(metrics.weeklyProfitPercent, numeralStyle),
                                    trendUp = metrics.weeklyProfitUsd >= 0,
                                    icon = Icons.Default.DateRange,
                                    accentColor = if (metrics.weeklyProfitUsd >= 0) ext.profit else ext.loss,
                                    modifier = Modifier.weight(1f)
                                )
                            } else if (canViewReports) {
                                KpiMetricCard(
                                    title = "مصاريف الشهر",
                                    primaryValue = expP,
                                    secondaryValue = expS,
                                    icon = Icons.Default.ReceiptLong,
                                    accentColor = ext.warning,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        if (canViewProfit) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                KpiMetricCard(
                                    title = "ربح الشهر الحالي",
                                    primaryValue = monthProfitP,
                                    secondaryValue = monthProfitS,
                                    badgeText = CurrencyUtils.formatPercent(metrics.monthProfitPercent, numeralStyle),
                                    trendUp = metrics.monthProfitUsd >= metrics.prevMonthProfitUsd,
                                    icon = Icons.Default.BarChart,
                                    accentColor = if (metrics.monthProfitUsd >= 0) ext.profit else ext.loss,
                                    modifier = Modifier.weight(1f)
                                )
                                KpiMetricCard(
                                    title = "مصاريف الشهر",
                                    primaryValue = expP,
                                    secondaryValue = expS,
                                    icon = Icons.Default.ReceiptLong,
                                    accentColor = ext.warning,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    if (isAdmin) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            KpiMetricCard(
                                title = "ديون الزبائن (لي)",
                                primaryValue = recP,
                                icon = Icons.Default.ArrowDownward,
                                accentColor = ext.profit,
                                modifier = Modifier.weight(1f)
                            )
                            KpiMetricCard(
                                title = "ديون الموردين (عليّ)",
                                primaryValue = payP,
                                icon = Icons.Default.ArrowUpward,
                                accentColor = ext.loss,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            if (canViewReports) {
                item {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, ext.cardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "المبيعات والأرباح",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    FilterChip(
                                        selected = chartDays == 7,
                                        onClick = { chartDays = 7 },
                                        label = { Text("7 أيام") }
                                    )
                                    FilterChip(
                                        selected = chartDays == 30,
                                        onClick = { chartDays = 30 },
                                        label = { Text("30 يوم") }
                                    )
                                }
                            }

                            val chartSummaries = state.dailySummaries.take(chartDays).reversed()
                            if (chartSummaries.isEmpty()) {
                                Text(
                                    "ستظهر الرسوم البيانية تلقائياً بمجرد تسجيل فواتير البيع اليومية.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                SalesProfitBarChart(
                                    points = chartSummaries.map {
                                        ChartPoint(
                                            label = it.dateKey.takeLast(2),
                                            salesUsd = it.salesUsd,
                                            profitUsd = it.netProfitUsd
                                        )
                                    },
                                    showProfit = canViewProfit,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(170.dp)
                                )
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    LegendDot(MaterialTheme.colorScheme.primary, "المبيعات")
                                    if (canViewProfit) LegendDot(ext.profit, "صافي الربح")
                                }
                            }
                        }
                    }
                }

                item {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.2.dp, ext.financialGoldBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .clickable { onOpenComprehensiveReport() }
                            .testTag("dashboard_monthly_comprehensive_report_card")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(ext.financialCardStart, ext.financialCardEnd)
                                    )
                                )
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(ext.financialGoldText.copy(alpha = 0.16f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.AccountBalance,
                                            contentDescription = "التقرير الشهري الشامل",
                                            tint = ext.financialGoldText
                                        )
                                    }
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = "التقرير الشهري الشامل والتحليل الذكي",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = ext.financialGoldText
                                        )
                                        Text(
                                            text = "المبيعات، المشتريات، الأرباح الحقيقية، الإيجارات والسحوبات، الجرد والـ PDF",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.White.copy(alpha = 0.85f),
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = "فتح التقرير الشهري الشامل",
                                    tint = ext.financialGoldText
                                )
                            }

                            val (monthRevP, _) = formatDualPair(metrics.monthSalesUsd)
                            val liveCashBoxUsd = remember(state.cashMovements) {
                                state.cashMovements
                                    .filter { !it.deleted && it.movementType != "CLOSING_ADJUSTMENT" }
                                    .sumOf { if (it.direction == "IN") it.amountUsd else -it.amountUsd }
                            }
                            val (cashBoxP, _) = formatDualPair(liveCashBoxUsd)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = ext.financialCardElevated,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                                        Text("مبيعات الشهر", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.72f))
                                        Text(monthRevP, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = ext.financialGoldText)
                                    }
                                }
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = ext.financialCardElevated,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                                        Text("رصيد الصندوق", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.72f))
                                        Text(cashBoxP, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = ProfitEmerald)
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    Button(
                        onClick = onOpenReports,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("dashboard_open_reports_button"),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ext.headerContainer,
                            contentColor = ext.onHeaderContainer
                        )
                    ) {
                        Icon(Icons.Default.Analytics, contentDescription = null, tint = ext.headerAccent)
                        Spacer(Modifier.width(8.dp))
                        Text("تقرير: ماذا أبيع وماذا أربح وماذا أخسر", fontWeight = FontWeight.Bold)
                    }
                }
            }

            // Insights Tabs: Top Selling, Top Profit, Stagnant, Low Stock
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, ext.cardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        ScrollableTabRow(
                            selectedTabIndex = activeTab,
                            edgePadding = 0.dp,
                            containerColor = Color.Transparent
                        ) {
                            Tab(selected = activeTab == 0, onClick = { activeTab = 0 }, text = { Text("الأكثر مبيعاً") })
                            if (canViewProfit) {
                                Tab(selected = activeTab == 1, onClick = { activeTab = 1 }, text = { Text("الأكثر ربحاً") })
                            }
                            Tab(selected = activeTab == 2, onClick = { activeTab = 2 }, text = { Text("الراكد") })
                            Tab(selected = activeTab == 3, onClick = { activeTab = 3 }, text = { Text("قارب على النفاد") })
                        }

                        when (activeTab) {
                            0 -> {
                                val top = productPerf.take(5)
                                if (top.isEmpty()) {
                                    Text("لا توجد مبيعات مسجلة بعد.", style = MaterialTheme.typography.bodySmall)
                                } else {
                                    top.forEach { row ->
                                        val (revStr, _) = formatDualPair(row.revenueUsd)
                                        InsightRow(
                                            title = row.productName,
                                            subtitle = "${CurrencyUtils.formatQuantity(row.quantitySold, numeralStyle)} مباعة",
                                            trailing = revStr,
                                            trailingColor = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                            1 -> {
                                val topProfit = productPerf.sortedByDescending { it.profitUsd }.take(5)
                                if (topProfit.isEmpty()) {
                                    Text("لا توجد بيانات ربح بعد.", style = MaterialTheme.typography.bodySmall)
                                } else {
                                    topProfit.forEach { row ->
                                        val (profStr, _) = formatDualPair(row.profitUsd)
                                        InsightRow(
                                            title = row.productName,
                                            subtitle = row.categoryName,
                                            trailing = profStr,
                                            trailingColor = if (row.profitUsd >= 0) ext.profit else ext.loss
                                        )
                                    }
                                }
                            }
                            2 -> {
                                val stag = stagnantProducts.take(5)
                                if (stag.isEmpty()) {
                                    Text("لا توجد أصناف راكدة حالياً.", style = MaterialTheme.typography.bodySmall)
                                } else {
                                    stag.forEach { p ->
                                        InsightRow(
                                            title = p.name,
                                            subtitle = "متوفر: ${CurrencyUtils.formatQuantity(p.quantity, numeralStyle)} ${p.unit}",
                                            trailing = "راكد",
                                            trailingColor = ext.warning
                                        )
                                    }
                                }
                            }
                            else -> {
                                val low = lowStockProducts.take(5)
                                if (low.isEmpty()) {
                                    Text("كل الأصناف فوق حد التنبيه.", style = MaterialTheme.typography.bodySmall)
                                } else {
                                    low.forEach { p ->
                                        InsightRow(
                                            title = p.name,
                                            subtitle = "الحد الأدنى: ${CurrencyUtils.formatQuantity(p.minStockAlert, numeralStyle)}",
                                            trailing = "${CurrencyUtils.formatQuantity(p.quantity, numeralStyle)} ${p.unit}",
                                            trailingColor = if (p.quantity <= 0) ext.loss else ext.warning
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (isAdmin && workerPerf.isNotEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, ext.cardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("أداء العمال", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            workerPerf.forEach { w ->
                                val (salesStr, _) = formatDualPair(w.totalSalesUsd)
                                InsightRow(
                                    title = w.workerName,
                                    subtitle = "${w.invoiceCount} فاتورة",
                                    trailing = salesStr,
                                    trailingColor = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }

            if (isAdmin) {
                item {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = LossCrimson.copy(alpha = 0.08f),
                        border = BorderStroke(1.2.dp, LossCrimson.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("dashboard_wipe_database_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = LossCrimson.copy(alpha = 0.16f),
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.DeleteForever,
                                            contentDescription = "حذف كافة بيانات المتجر",
                                            tint = LossCrimson
                                        )
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "منطقة الإدارة الخطرة — حذف كافة بيانات المتجر",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = LossCrimson
                                    )
                                    Text(
                                        text = "تصفير قاعدة بيانات SQLite ومسح جميع الأصناف والتصنيفات والفواتير والديون مع الإبقاء على حساب المدير.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Button(
                                onClick = {
                                    wipeClearLocalFiles = true
                                    wipeConfirmWord = ""
                                    showWipeStep1 = true
                                },
                                enabled = !isResettingData,
                                colors = ButtonDefaults.buttonColors(containerColor = LossCrimson),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("dashboard_open_wipe_dialog_btn")
                            ) {
                                Icon(Icons.Default.WarningAmber, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    if (isResettingData) "جارٍ حذف البيانات..." else "حذف كافة بيانات المتجر (SQLite)",
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(12.dp)) }
        }
    }

    if (showRateDialog) {
        ExchangeRateEditDialog(
            currentRate = rate,
            onDismiss = { showRateDialog = false },
            onSave = { newRate, note ->
                onSaveExchangeRate(newRate, note)
                showRateDialog = false
            }
        )
    }

    if (showThemeDialog) {
        ThemePickerDialog(
            currentPalette = state.themePalette,
            onSelectPalette = onSetThemePalette,
            onDismiss = { showThemeDialog = false }
        )
    }

    if (showSearchDialog) {
        DatabaseGlobalSearchDialog(
            searchResult = databaseSearchResult,
            numeralStyle = numeralStyle,
            onQueryChanged = onSearchDatabase,
            onDismiss = { showSearchDialog = false }
        )
    }

    if (showSwitcherDialog) {
        LocalEmployeeSwitcherDialog(
            members = state.members.filter { it.active && !it.deleted },
            currentMemberId = member.id,
            onSwitchEmployee = onSwitchEmployee,
            onDismiss = { showSwitcherDialog = false }
        )
    }

    if (showNotificationsDialog) {
        NotificationsCenterDialog(
            notifications = state.notifications,
            lowStockCount = lowStockProducts.size,
            numeralStyle = numeralStyle,
            onMarkRead = onMarkNotificationRead,
            onMarkAllRead = onMarkAllNotificationsRead,
            onOpenInventory = {
                showNotificationsDialog = false
                onOpenInventory()
            },
            onOpenBackupCenter = {
                showNotificationsDialog = false
                onOpenLocalBackup()
            },
            onDismiss = { showNotificationsDialog = false }
        )
    }

    if (showWipeStep1) {
        AlertDialog(
            onDismissRequest = { showWipeStep1 = false },
            icon = { Icon(Icons.Default.DeleteForever, contentDescription = null, tint = LossCrimson) },
            title = {
                Text(
                    "الخطوة 1 من 2: مراجعة الحذف الشامل",
                    color = LossCrimson,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "سيتم حذف جميع بيانات المتجر التالية من قاعدة بيانات SQLite:\n" +
                            "• الأصناف (${state.products.size}) والتصنيفات (${state.categories.size})\n" +
                            "• الفواتير (${state.invoices.size}) وحركات المخزون والصندوق ورأس المال\n" +
                            "• الزبائن (${state.customers.size}) والموردون (${state.suppliers.size}) والديون والمصاريف\n" +
                            "• حسابات الموظفين وسجل المراقبة.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Surface(
                        color = ext.profitContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "سيتم الإبقاء على حساب المدير (${member.displayName}) وإعدادات المتجر الأساسية دون مساس.",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = ext.onProfitContainer,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            quickJsonExportLauncher.launch("almamo_before_wipe_${CurrencyUtils.todayDateKey()}.json")
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("wipe_backup_json_first_btn")
                    ) {
                        Icon(Icons.Default.SaveAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("حفظ نسخة أمان JSON أولاً")
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { wipeClearLocalFiles = !wipeClearLocalFiles }
                    ) {
                        Checkbox(checked = wipeClearLocalFiles, onCheckedChange = { wipeClearLocalFiles = it })
                        Text("حذف ملفات PDF والأرشيف المحلي أيضاً", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showWipeStep1 = false
                        wipeConfirmWord = ""
                        showWipeStep2 = true
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = LossCrimson),
                    modifier = Modifier.testTag("wipe_step1_next_btn")
                ) {
                    Text("متابعة للتأكيد النهائي")
                }
            },
            dismissButton = {
                TextButton(onClick = { showWipeStep1 = false }) { Text("إلغاء") }
            }
        )
    }

    if (showWipeStep2) {
        AlertDialog(
            onDismissRequest = { showWipeStep2 = false },
            icon = { Icon(Icons.Default.Warning, contentDescription = null, tint = LossCrimson) },
            title = {
                Text(
                    "الخطوة 2 من 2: التأكيد النهائي الحتمي",
                    color = LossCrimson,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "لا يمكن التراجع عن هذا الإجراء بعد التنفيذ. لتأكيد حذف كافة بيانات المتجر مع الإبقاء على حساب المدير فقط، اكتب كلمة (حذف) أدناه:",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = wipeConfirmWord,
                        onValueChange = { wipeConfirmWord = it },
                        label = { Text("اكتب كلمة: حذف") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("wipe_confirm_word_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showWipeStep2 = false
                        onWipeStoreData(wipeClearLocalFiles)
                    },
                    enabled = wipeConfirmWord.trim() == "حذف" && !isResettingData,
                    colors = ButtonDefaults.buttonColors(containerColor = LossCrimson),
                    modifier = Modifier.testTag("wipe_final_confirm_button")
                ) {
                    Text("حذف كافة البيانات نهائياً")
                }
            },
            dismissButton = {
                TextButton(onClick = { showWipeStep2 = false }) { Text("تراجع") }
            }
        )
    }
}

@Composable
private fun DatabaseGlobalSearchDialog(
    searchResult: DatabaseSearchResult,
    numeralStyle: NumeralStyle,
    onQueryChanged: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("بحث شامل في قاعدة البيانات SQLite") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = {
                        query = it
                        onQueryChanged(it)
                    },
                    placeholder = { Text("اسم صنف، رقم فاتورة، زبون، مورّد، مصروف...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("global_db_search_input")
                )
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (searchResult.products.isNotEmpty()) {
                        item { Text("الأصناف (${searchResult.products.size})", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge) }
                        items(searchResult.products.take(8), key = { "p_${it.id}" }) { p ->
                            Text("• ${p.name} (${CurrencyUtils.formatQuantity(p.quantity, numeralStyle)} ${p.unit})", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (searchResult.invoices.isNotEmpty()) {
                        item { Text("الفواتير (${searchResult.invoices.size})", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge) }
                        items(searchResult.invoices.take(8), key = { "i_${it.id}" }) { inv ->
                            Text("• #${inv.invoiceNumber} - ${inv.partyName} (${CurrencyUtils.formatAmount(inv.totalUsd, CurrencyCode.USD, numeralStyle)})", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (searchResult.customers.isNotEmpty()) {
                        item { Text("الزبائن (${searchResult.customers.size})", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge) }
                        items(searchResult.customers.take(8), key = { "c_${it.id}" }) { c ->
                            Text("• ${c.name} (${c.phone})", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (searchResult.suppliers.isNotEmpty()) {
                        item { Text("الموردون (${searchResult.suppliers.size})", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge) }
                        items(searchResult.suppliers.take(8), key = { "s_${it.id}" }) { s ->
                            Text("• ${s.name} (${s.phone})", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (searchResult.expenses.isNotEmpty()) {
                        item { Text("المصاريف (${searchResult.expenses.size})", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge) }
                        items(searchResult.expenses.take(8), key = { "e_${it.id}" }) { e ->
                            Text("• ${e.title} (${e.category})", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (query.isNotBlank() && searchResult.totalHits == 0) {
                        item {
                            Text("لا توجد نتائج مطابقة في SQLite.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("إغلاق") } }
    )
}

@Composable
private fun LocalEmployeeSwitcherDialog(
    members: List<StoreMemberEntity>,
    currentMemberId: String,
    onSwitchEmployee: (String, String, (Boolean, String?) -> Unit) -> Unit,
    onDismiss: () -> Unit
) {
    var pendingTarget by remember { mutableStateOf<StoreMemberEntity?>(null) }
    var pinInput by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("تبديل الحساب النشط محلياً") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                members.forEach { m ->
                    val isCurrent = m.id == currentMemberId
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isCurrent) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !isCurrent) {
                                if (m.localPinHash.isBlank()) {
                                    onSwitchEmployee(m.id, "") { ok, _ -> if (ok) onDismiss() }
                                } else {
                                    pendingTarget = m
                                    pinInput = ""
                                    pinError = null
                                }
                            }
                    ) {
                        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column {
                                Text(m.displayName, fontWeight = FontWeight.Bold)
                                Text("${if (m.role == "admin") "مدير" else "موظف"} • بادئة ${m.devicePrefix}", style = MaterialTheme.typography.labelSmall)
                            }
                            if (isCurrent) {
                                Text("نشط", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                pendingTarget?.let { target ->
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = { if (it.length <= 6) pinInput = it },
                        label = { Text("PIN لـ ${target.displayName}") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    pinError?.let { err -> Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall) }
                    Button(
                        onClick = {
                            onSwitchEmployee(target.id, pinInput) { ok, err ->
                                if (ok) onDismiss()
                                else pinError = err
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("تأكيد الدخول") }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("إغلاق") } }
    )
}

@Composable
private fun NotificationsCenterDialog(
    notifications: List<com.example.data.local.AppNotificationEntity>,
    lowStockCount: Int,
    numeralStyle: NumeralStyle,
    onMarkRead: (String) -> Unit,
    onMarkAllRead: () -> Unit,
    onOpenInventory: () -> Unit,
    onOpenBackupCenter: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("الإشعارات والتنبيهات")
                if (notifications.any { !it.isRead }) {
                    TextButton(onClick = onMarkAllRead) { Text("تحديد كمقروء") }
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (lowStockCount > 0) {
                    Surface(
                        color = WarningAmberContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().clickable { onOpenInventory() }
                    ) {
                        Text(
                            "تنبيه مخزون منخفض: يوجد $lowStockCount أصناف تحتاج مراجعة. اضغط لفتح المخزون.",
                            style = MaterialTheme.typography.bodySmall,
                            color = OnWarningAmberContainer,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
                if (notifications.isEmpty()) {
                    Text("لا توجد إشعارات مسجلة بعد.", style = MaterialTheme.typography.bodySmall)
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 280.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(notifications.take(25), key = { it.id }) { n ->
                            Surface(
                                color = if (n.isRead) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                                else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth().clickable {
                                    onMarkRead(n.id)
                                    if (n.category.startsWith("BACKUP") || n.category == "SYSTEM" || n.category == "RESTORE") {
                                        onOpenBackupCenter()
                                    }
                                }
                            ) {
                                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(n.title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                                    Text(n.message, style = MaterialTheme.typography.labelSmall)
                                    Text(
                                        CurrencyUtils.formatDateTime(n.createdAt, numeralStyle),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("إغلاق") } }
    )
}

@Composable
private fun QuickActionTile(
    label: String,
    icon: ImageVector,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        color = containerColor,
        contentColor = contentColor,
        shape = RoundedCornerShape(16.dp),
        shadowElevation = 2.dp,
        modifier = modifier
            .height(92.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 6.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(contentColor.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = contentColor,
                    modifier = Modifier.size(22.dp)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun StockHighlightRow(
    product: ProductEntity,
    categoryName: String,
    numeralStyle: NumeralStyle,
    onClick: () -> Unit
) {
    val ext = AlMamoColors.current
    val isLow = product.quantity <= product.minStockAlert

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.size(48.dp)
        ) {
            if (product.imageUri.isNotBlank()) {
                AsyncImage(
                    model = product.imageUri,
                    contentDescription = product.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.Build,
                        contentDescription = product.name,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = product.name,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = categoryName,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (isLow) {
            Surface(
                color = ext.lossContainer,
                shape = RoundedCornerShape(8.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = null,
                        tint = ext.onLossContainer,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = "مخزون منخفض",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = ext.onLossContainer
                    )
                }
            }
        }

        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = "الكمية المتوفرة",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = CurrencyUtils.formatQuantity(product.quantity, numeralStyle),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = if (isLow) ext.loss else MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = product.unit,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun HeroGrowthSparkGraphic(
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val bars = listOf(0.28f, 0.48f, 0.72f, 0.92f)
        val gap = size.width * 0.06f
        val barWidth = (size.width - gap * (bars.size - 1)) / bars.size
        bars.forEachIndexed { i, frac ->
            val barH = size.height * frac * 0.72f
            val left = i * (barWidth + gap)
            val top = size.height - barH
            drawRoundRect(
                color = accentColor.copy(alpha = 0.35f + i * 0.2f),
                topLeft = Offset(left, top),
                size = Size(barWidth, barH),
                cornerRadius = CornerRadius(6f, 6f)
            )
        }

        val linePath = Path().apply {
            moveTo(0f, size.height * 0.72f)
            lineTo(size.width * 0.35f, size.height * 0.48f)
            lineTo(size.width * 0.65f, size.height * 0.32f)
            lineTo(size.width * 0.94f, size.height * 0.08f)
        }
        drawPath(
            path = linePath,
            color = accentColor,
            style = Stroke(width = 6f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

@Composable
private fun SalesProfitBarChart(
    points: List<ChartPoint>,
    showProfit: Boolean,
    modifier: Modifier = Modifier
) {
    val ext = AlMamoColors.current
    val salesColor = MaterialTheme.colorScheme.primary
    val profitColor = ext.profit
    val maxVal = (points.maxOfOrNull { maxOf(it.salesUsd, it.profitUsd) } ?: 1.0).coerceAtLeast(1.0)

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val count = points.size.coerceAtLeast(1)
            val groupWidth = size.width / count
            val barWidth = (groupWidth * (if (showProfit) 0.34f else 0.55f)).coerceIn(6f, 28f)
            points.forEachIndexed { idx, pt ->
                val centerX = idx * groupWidth + groupWidth / 2f
                val salesH = ((pt.salesUsd / maxVal) * size.height * 0.9f).toFloat().coerceAtLeast(4f)
                val salesX = if (showProfit) centerX - barWidth - 2f else centerX - barWidth / 2f
                drawRoundRect(
                    color = salesColor,
                    topLeft = Offset(salesX, size.height - salesH),
                    size = Size(barWidth, salesH),
                    cornerRadius = CornerRadius(6f, 6f)
                )
                if (showProfit) {
                    val profH = ((pt.profitUsd.coerceAtLeast(0.0) / maxVal) * size.height * 0.9f).toFloat().coerceAtLeast(3f)
                    drawRoundRect(
                        color = profitColor,
                        topLeft = Offset(centerX + 2f, size.height - profH),
                        size = Size(barWidth, profH),
                        cornerRadius = CornerRadius(6f, 6f)
                    )
                }
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
            points.takeLast(7).forEach { pt ->
                Text(pt.label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(modifier = Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(color))
        Text(label, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun InsightRow(title: String, subtitle: String, trailing: String, trailingColor: Color) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(trailing, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = trailingColor)
    }
}
