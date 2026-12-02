package com.example.ui.screens.more

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.local.DailySummaryEntity
import com.example.data.local.StoreMemberEntity
import com.example.domain.model.*
import com.example.ui.components.ContextualVoiceMicButton
import com.example.ui.components.ContextualVoiceModal
import com.example.ui.components.EmptyStateCard
import com.example.ui.theme.*
import com.example.ui.viewmodel.StoreDataState
import com.example.voice.VoiceParsedAction
import com.example.voice.VoiceScreenContext

@Composable
fun ExpensesAndCashCloseScreen(
    state: StoreDataState,
    member: StoreMemberEntity,
    metrics: DashboardMetrics,
    latestRate: Double,
    onAddExpense: (category: String, title: String, amount: Double, currency: CurrencyCode, receiptUri: String, note: String, entryType: ExpenseEntryType, expenseDateKey: String, paymentMethod: String) -> Unit,
    onCloseDailyCash: (openingUsd: Double, countedUsd: Double) -> Unit,
    onAddCapitalEntry: (entryType: String, amount: Double, currency: CurrencyCode, note: String) -> Unit = { _, _, _, _ -> }
) {
    val isAdmin = member.role == "admin"
    val primaryCurrency = CurrencyCode.fromString(state.settings.primaryCurrency)
    val numeralStyle = NumeralStyle.fromString(state.settings.numeralStyle)

    var subTab by remember { mutableIntStateOf(0) } // 0=Expenses, 1=CashClose & Monthly Balance, 2=Capital & Cash Ledger
    var filterType by remember { mutableStateOf<ExpenseEntryType?>(null) }
    var showAddExpenseDialog by remember { mutableStateOf(false) }
    var showVoiceExpenseModal by remember { mutableStateOf(false) }
    var voiceExpensePreset by remember { mutableStateOf<VoiceParsedAction.ExpenseAction?>(null) }
    var showAddCapitalDialog by remember { mutableStateOf(false) }

    val filteredExpenses = remember(state.expenses, filterType) {
        if (filterType == null) state.expenses
        else state.expenses.filter { ExpenseEntryType.fromString(it.entryType) == filterType }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        TabRow(selectedTabIndex = subTab) {
            Tab(selected = subTab == 0, onClick = { subTab = 0 }, text = { Text("المصاريف") })
            Tab(selected = subTab == 1, onClick = { subTab = 1 }, text = { Text("الصندوق والميزانية") })
            Tab(selected = subTab == 2, onClick = { subTab = 2 }, text = { Text("رأس المال والحركات") })
        }

        if (subTab == 0) {
            Column(
                modifier = Modifier.fillMaxSize().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (isAdmin) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = {
                                voiceExpensePreset = null
                                showAddExpenseDialog = true
                            },
                            modifier = Modifier.weight(1f).height(48.dp).testTag("add_expense_button")
                        ) {
                            Icon(Icons.Default.AddCard, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("تسجيل مصروف أو سحب شخصي")
                        }
                        ContextualVoiceMicButton(
                            onClick = { showVoiceExpenseModal = true },
                            contentDescription = "تسجيل مصروف أو سحب بالصوت",
                            testTag = "expenses_voice_mic_button"
                        )
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.weight(1f)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("مصاريف المتجر (الشهر)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                CurrencyUtils.formatDualFromUsd(metrics.monthExpensesUsd, primaryCurrency, latestRate, numeralStyle),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = SafetyOrange
                            )
                        }
                    }
                    ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.weight(1f)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("سحوبات المالك (الشهر)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                CurrencyUtils.formatDualFromUsd(metrics.monthWithdrawalsUsd, primaryCurrency, latestRate, numeralStyle),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                }

                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(selected = filterType == null, onClick = { filterType = null }, label = { Text("الكل") })
                    }
                    item {
                        FilterChip(selected = filterType == ExpenseEntryType.EXPENSE, onClick = { filterType = ExpenseEntryType.EXPENSE }, label = { Text("مصاريف المتجر") })
                    }
                    item {
                        FilterChip(selected = filterType == ExpenseEntryType.OWNER_WITHDRAWAL, onClick = { filterType = ExpenseEntryType.OWNER_WITHDRAWAL }, label = { Text("سحب شخصي للمالك") })
                    }
                }

                if (filteredExpenses.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        EmptyStateCard(
                            icon = Icons.Default.MoneyOff,
                            title = "لا توجد قيود مسجلة",
                            subtitle = "سجّل مصاريف المتجر (تُخصم من صافي الربح) أو المسحوبات الشخصية للمالك (تُخصم من الصندوق دون إفساد ربح البضاعة)."
                        )
                    }
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(filteredExpenses, key = { it.id }) { exp ->
                            val isWithdrawal = ExpenseEntryType.fromString(exp.entryType) == ExpenseEntryType.OWNER_WITHDRAWAL
                            ElevatedCard(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (exp.receiptUri.isNotBlank()) {
                                        AsyncImage(
                                            model = exp.receiptUri,
                                            contentDescription = "إيصال ${exp.title}",
                                            modifier = Modifier.size(52.dp).clip(RoundedCornerShape(10.dp)),
                                            contentScale = ContentScale.Crop
                                        )
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .size(46.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(if (isWithdrawal) WarningAmberContainer else OrangeContainer),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = if (isWithdrawal) Icons.Default.AccountBalanceWallet else Icons.Default.Receipt,
                                                contentDescription = null,
                                                tint = if (isWithdrawal) OnWarningAmberContainer else OnOrangeContainer
                                            )
                                        }
                                    }
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text(exp.title, fontWeight = FontWeight.Bold)
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = if (isWithdrawal) WarningAmberContainer else OrangeContainer
                                            ) {
                                                Text(
                                                    if (isWithdrawal) "سحب شخصي" else "مصروف",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (isWithdrawal) OnWarningAmberContainer else OnOrangeContainer,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                                )
                                            }
                                        }
                                        val payBadge = ComprehensiveAccountingEngine.parsePaymentMethodFromNote(exp.note)
                                        Text(
                                            "${exp.category} • ${exp.expenseDate} • الدفع: $payBadge",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        if (exp.note.isNotBlank()) {
                                            Text(exp.note, style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                    Text(
                                        CurrencyUtils.formatDualFromUsd(exp.amountUsd, primaryCurrency, exp.exchangeRateSnapshot, numeralStyle),
                                        fontWeight = FontWeight.Bold,
                                        color = LossCrimson,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else if (subTab == 1) {
            val todayKey = CurrencyUtils.todayDateKey()
            val todaySum = state.dailySummaries.firstOrNull { it.dateKey == todayKey } ?: DailySummaryEntity(id = todayKey, dateKey = todayKey)
            val currentMonthKey = CurrencyUtils.monthKey()
            val monthSum = state.monthlySummaries.firstOrNull { it.monthKey == currentMonthKey }

            var openingText by remember(todaySum.openingCashUsd) {
                mutableStateOf(if (todaySum.openingCashUsd > 0) todaySum.openingCashUsd.toString() else "0")
            }
            var countedText by remember(todaySum.actualCashCountedUsd) {
                mutableStateOf(if (todaySum.actualCashCountedUsd > 0) todaySum.actualCashCountedUsd.toString() else "")
            }

            val openingVal = openingText.toDoubleOrNull() ?: 0.0
            val expectedDrawerUsd = openingVal + todaySum.cashReceivedUsd - todaySum.cashPaidOutUsd
            val countedVal = countedText.toDoubleOrNull()
            val drawerVariance = if (countedVal != null) countedVal - expectedDrawerUsd else 0.0

            val stockValueAtCostUsd = remember(state.products) {
                state.products.sumOf { it.quantity.coerceAtLeast(0.0) * it.weightedAvgCostUsd }
            }
            val netWorthUsd = expectedDrawerUsd.coerceAtLeast(0.0) + stockValueAtCostUsd + metrics.receivablesTotalUsd - metrics.payablesTotalUsd

            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("الإقفال اليومي ومطابقة الصندوق", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Surface(
                                    color = if (todaySum.isClosed) ProfitEmeraldContainer else WarningAmberContainer,
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        if (todaySum.isClosed) "مقفل" else "مفتوح",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (todaySum.isClosed) OnProfitEmeraldContainer else OnWarningAmberContainer,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            SummaryLine("مبيعات اليوم", CurrencyUtils.formatDualFromUsd(todaySum.salesUsd, primaryCurrency, latestRate, numeralStyle))
                            SummaryLine("النقد المستلم اليوم", CurrencyUtils.formatDualFromUsd(todaySum.cashReceivedUsd, primaryCurrency, latestRate, numeralStyle))
                            SummaryLine("النقد المدفوع اليوم (مشتريات/مصاريف/سحب)", CurrencyUtils.formatDualFromUsd(todaySum.cashPaidOutUsd, primaryCurrency, latestRate, numeralStyle))
                            SummaryLine("سحوبات المالك اليوم", CurrencyUtils.formatDualFromUsd(metrics.todayWithdrawalsUsd, primaryCurrency, latestRate, numeralStyle), SafetyOrange)
                            HorizontalDivider()
                            SummaryLine(
                                "النقد المتوقع في الصندوق",
                                CurrencyUtils.formatDualFromUsd(expectedDrawerUsd, primaryCurrency, latestRate, numeralStyle),
                                highlight = MaterialTheme.colorScheme.primary
                            )

                            if (isAdmin) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = openingText,
                                        onValueChange = { openingText = it },
                                        label = { Text("رصيد الافتتاح ($)") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    OutlinedTextField(
                                        value = countedText,
                                        onValueChange = { countedText = it },
                                        label = { Text("النقد المعدود فعلياً ($)") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (countedVal != null) {
                                    val varLabel = when {
                                        kotlin.math.abs(drawerVariance) < 0.01 -> "مطابق تماماً"
                                        drawerVariance > 0 -> "فائض (+${CurrencyUtils.formatAmount(drawerVariance, CurrencyCode.USD, numeralStyle)})"
                                        else -> "عجز (${CurrencyUtils.formatAmount(drawerVariance, CurrencyCode.USD, numeralStyle)})"
                                    }
                                    Text(
                                        "نتيجة المطابقة: $varLabel",
                                        fontWeight = FontWeight.Bold,
                                        color = if (drawerVariance < -0.01) LossCrimson else ProfitEmerald
                                    )
                                }
                                Button(
                                    onClick = { onCloseDailyCash(openingVal, countedVal ?: expectedDrawerUsd) },
                                    modifier = Modifier.fillMaxWidth().testTag("close_daily_cash_button")
                                ) {
                                    Icon(Icons.Default.LockClock, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("اعتماد الإقفال اليومي")
                                }
                            }
                        }
                    }
                }

                item {
                    ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("الملخص الشهري ($currentMonthKey)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            SummaryLine("مبيعات الشهر", CurrencyUtils.formatDualFromUsd(monthSum?.salesUsd ?: 0.0, primaryCurrency, latestRate, numeralStyle))
                            SummaryLine("مشتريات الشهر", CurrencyUtils.formatDualFromUsd(monthSum?.purchasesUsd ?: 0.0, primaryCurrency, latestRate, numeralStyle))
                            SummaryLine("إجمالي الربح", CurrencyUtils.formatDualFromUsd(monthSum?.grossProfitUsd ?: 0.0, primaryCurrency, latestRate, numeralStyle))
                            SummaryLine("مصاريف الشهر", CurrencyUtils.formatDualFromUsd(monthSum?.expensesUsd ?: 0.0, primaryCurrency, latestRate, numeralStyle))
                            SummaryLine("سحوبات المالك الشخصية", CurrencyUtils.formatDualFromUsd(metrics.monthWithdrawalsUsd, primaryCurrency, latestRate, numeralStyle), SafetyOrange)
                            SummaryLine("خسائر الجرد والتلف", CurrencyUtils.formatDualFromUsd(monthSum?.lossesUsd ?: 0.0, primaryCurrency, latestRate, numeralStyle))
                            HorizontalDivider()
                            val netMonth = monthSum?.netProfitUsd ?: 0.0
                            SummaryLine(
                                "صافي ربح الشهر",
                                CurrencyUtils.formatDualFromUsd(netMonth, primaryCurrency, latestRate, numeralStyle),
                                highlight = if (netMonth >= 0) ProfitEmerald else LossCrimson
                            )
                        }
                    }
                }

                item {
                    ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("الميزانية المبسطة للمتجر", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            SummaryLine("قيمة المخزون بسعر التكلفة", CurrencyUtils.formatDualFromUsd(stockValueAtCostUsd, primaryCurrency, latestRate, numeralStyle))
                            SummaryLine("ديون الزبائن (لك)", CurrencyUtils.formatDualFromUsd(metrics.receivablesTotalUsd, primaryCurrency, latestRate, numeralStyle), ProfitEmerald)
                            SummaryLine("النقد في الصندوق", CurrencyUtils.formatDualFromUsd(expectedDrawerUsd.coerceAtLeast(0.0), primaryCurrency, latestRate, numeralStyle))
                            SummaryLine("ديون الموردين (عليك)", CurrencyUtils.formatDualFromUsd(metrics.payablesTotalUsd, primaryCurrency, latestRate, numeralStyle), LossCrimson)
                            HorizontalDivider()
                            SummaryLine(
                                "صافي المركز المالي التقديري",
                                CurrencyUtils.formatDualFromUsd(netWorthUsd, primaryCurrency, latestRate, numeralStyle),
                                highlight = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        } else {
            val totalCapitalUsd = remember(state.capitalEntries) {
                state.capitalEntries.sumOf { entry ->
                    if (entry.entryType == "REDUCTION") -entry.amountUsd else entry.amountUsd
                }
            }
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("رأس مال المتجر المسجّل محلياً", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(
                                CurrencyUtils.formatDualFromUsd(totalCapitalUsd, primaryCurrency, latestRate, numeralStyle),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = if (totalCapitalUsd >= 0) ProfitEmerald else LossCrimson
                            )
                            if (isAdmin) {
                                Button(
                                    onClick = { showAddCapitalDialog = true },
                                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("add_capital_entry_button")
                                ) {
                                    Icon(Icons.Default.AccountBalance, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("تسجيل حركة رأس مال")
                                }
                            }
                        }
                    }
                }

                if (state.capitalEntries.isNotEmpty()) {
                    item {
                        Text("سجل رأس المال (${state.capitalEntries.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    }
                    items(state.capitalEntries.take(25), key = { it.id }) { cap ->
                        val isReduction = cap.entryType == "REDUCTION"
                        val label = when (cap.entryType) {
                            "INITIAL_CAPITAL" -> "رأس مال افتتاحي"
                            "REDUCTION" -> "تخفيض رأس المال"
                            "OTHER_ASSET" -> "أصل آخر / تجهيزات"
                            else -> "زيادة رأس المال"
                        }
                        ElevatedCard(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(label, fontWeight = FontWeight.Bold)
                                    Text(
                                        "${cap.entryDate}${if (cap.note.isNotBlank()) " • ${cap.note}" else ""}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    (if (isReduction) "-" else "+") + CurrencyUtils.formatDualFromUsd(
                                        cap.amountUsd, primaryCurrency, cap.exchangeRateSnapshot, numeralStyle
                                    ),
                                    fontWeight = FontWeight.Bold,
                                    color = if (isReduction) LossCrimson else ProfitEmerald,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }

                item {
                    Text("دفتر حركات الصندوق اليومية (${state.cashMovements.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                }
                if (state.cashMovements.isEmpty()) {
                    item {
                        EmptyStateCard(
                            icon = Icons.Default.SwapVert,
                            title = "لا توجد حركات صندوق بعد",
                            subtitle = "تُسجّل هنا تلقائياً كل حركة قبض أو دفع أو مصروف أو سحب أو رأس مال."
                        )
                    }
                } else {
                    items(state.cashMovements.take(40), key = { it.id }) { mov ->
                        val isIn = mov.direction == "IN"
                        ElevatedCard(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(mov.title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        "${mov.dateKey}${if (mov.note.isNotBlank()) " • ${mov.note}" else ""}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    (if (isIn) "+" else "-") + CurrencyUtils.formatDualFromUsd(
                                        mov.amountUsd, primaryCurrency, mov.exchangeRateSnapshot, numeralStyle
                                    ),
                                    fontWeight = FontWeight.Bold,
                                    color = if (isIn) ProfitEmerald else LossCrimson,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddExpenseDialog) {
        AddExpenseDialog(
            state = state,
            initialAction = voiceExpensePreset,
            onDismiss = {
                showAddExpenseDialog = false
                voiceExpensePreset = null
            },
            onSave = { cat, title, amount, curr, uri, note, entryType, dateKey, payMethod ->
                onAddExpense(cat, title, amount, curr, uri, note, entryType, dateKey, payMethod)
                showAddExpenseDialog = false
                voiceExpensePreset = null
            }
        )
    }

    if (showVoiceExpenseModal) {
        ContextualVoiceModal(
            voiceContext = VoiceScreenContext.EXPENSES,
            state = state,
            onDismiss = { showVoiceExpenseModal = false },
            onConfirmAction = { action ->
                if (action is VoiceParsedAction.ExpenseAction) {
                    voiceExpensePreset = action
                    showAddExpenseDialog = true
                }
                showVoiceExpenseModal = false
            }
        )
    }

    if (showAddCapitalDialog) {
        AddCapitalEntryDialog(
            onDismiss = { showAddCapitalDialog = false },
            onSave = { entryType, amount, curr, note ->
                onAddCapitalEntry(entryType, amount, curr, note)
                showAddCapitalDialog = false
            }
        )
    }
}

@Composable
private fun AddCapitalEntryDialog(
    onDismiss: () -> Unit,
    onSave: (String, Double, CurrencyCode, String) -> Unit
) {
    var entryType by remember { mutableStateOf("ADDITION") }
    var amountText by remember { mutableStateOf("") }
    var currency by remember { mutableStateOf(CurrencyCode.USD) }
    var note by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("تسجيل حركة رأس المال") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        FilterChip(
                            selected = entryType == "INITIAL_CAPITAL",
                            onClick = { entryType = "INITIAL_CAPITAL" },
                            label = { Text("رأس مال افتتاحي") }
                        )
                    }
                    item {
                        FilterChip(
                            selected = entryType == "ADDITION",
                            onClick = { entryType = "ADDITION" },
                            label = { Text("زيادة") }
                        )
                    }
                    item {
                        FilterChip(
                            selected = entryType == "REDUCTION",
                            onClick = { entryType = "REDUCTION" },
                            label = { Text("تخفيض") }
                        )
                    }
                    item {
                        FilterChip(
                            selected = entryType == "OTHER_ASSET",
                            onClick = { entryType = "OTHER_ASSET" },
                            label = { Text("أصل آخر") }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = amountText,
                        onValueChange = { amountText = it },
                        label = { Text("المبلغ *") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    CurrencyCode.entries.forEach { c ->
                        FilterChip(selected = currency == c, onClick = { currency = c }, label = { Text(c.code) })
                    }
                }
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
                onClick = { onSave(entryType, amountText.toDoubleOrNull() ?: 0.0, currency, note.trim()) },
                enabled = (amountText.toDoubleOrNull() ?: 0.0) > 0.0
            ) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

@Composable
private fun SummaryLine(label: String, value: String, highlight: androidx.compose.ui.graphics.Color? = null) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Bold,
            color = highlight ?: MaterialTheme.colorScheme.onSurface
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddExpenseDialog(
    state: StoreDataState,
    initialAction: VoiceParsedAction.ExpenseAction? = null,
    onDismiss: () -> Unit,
    onSave: (String, String, Double, CurrencyCode, String, String, ExpenseEntryType, String, String) -> Unit
) {
    var entryType by remember { mutableStateOf(initialAction?.entryType ?: ExpenseEntryType.EXPENSE) }
    val expenseCategories = ComprehensiveAccountingEngine.EXPENSE_ONLY_CATEGORIES
    val withdrawalCategories = listOf("سحب شخصي للمالك", "عائلة / شخصي", "سلفة مالك", "أخرى")
    val categories = if (entryType == ExpenseEntryType.OWNER_WITHDRAWAL) withdrawalCategories else expenseCategories
    val paymentMethods = listOf("نقدي", "تحويل بنكي", "بطاقة / شيك")

    var category by remember(entryType) {
        mutableStateOf(
            initialAction?.category?.takeIf { it in categories } ?: categories.first()
        )
    }
    var title by remember { mutableStateOf(initialAction?.title.orEmpty()) }
    var amountText by remember { mutableStateOf(initialAction?.amount?.toString().orEmpty()) }
    var currency by remember { mutableStateOf(initialAction?.currency ?: CurrencyCode.SYP) }
    var selectedPaymentMethod by remember { mutableStateOf(paymentMethods.first()) }
    var note by remember { mutableStateOf(initialAction?.note.orEmpty()) }
    var receiptUri by remember { mutableStateOf("") }
    var expenseDateKey by remember { mutableStateOf(initialAction?.expenseDateKey ?: CurrencyUtils.todayDateKey()) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showVoiceModal by remember { mutableStateOf(false) }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) receiptUri = uri.toString()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    if (entryType == ExpenseEntryType.OWNER_WITHDRAWAL) "تسجيل سحب شخصي" else "تسجيل مصروف متجر",
                    modifier = Modifier.weight(1f)
                )
                ContextualVoiceMicButton(
                    onClick = { showVoiceModal = true },
                    contentDescription = "إملاء المصروف بالصوت",
                    testTag = "expense_dialog_voice_mic_btn"
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExpenseEntryType.entries.forEach { type ->
                        FilterChip(
                            selected = entryType == type,
                            onClick = { entryType = type },
                            label = { Text(type.labelAr) }
                        )
                    }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(categories) { cat ->
                        FilterChip(selected = category == cat, onClick = { category = cat }, label = { Text(cat) })
                    }
                }
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(if (entryType == ExpenseEntryType.OWNER_WITHDRAWAL) "بيان السحب *" else "بيان المصروف *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("expense_title_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = amountText,
                        onValueChange = { amountText = it },
                        label = { Text("المبلغ *") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("expense_amount_input")
                    )
                    CurrencyCode.entries.forEach { c ->
                        FilterChip(selected = currency == c, onClick = { currency = c }, label = { Text(c.code) })
                    }
                }
                OutlinedButton(
                    onClick = { showDatePicker = true },
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Icon(Icons.Default.CalendarMonth, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("تاريخ القيد (بسعر صرفه): $expenseDateKey")
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(paymentMethods) { pm ->
                        FilterChip(
                            selected = selectedPaymentMethod == pm,
                            onClick = { selectedPaymentMethod = pm },
                            label = { Text(pm) }
                        )
                    }
                }
                OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("ملاحظة / سبب") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedButton(
                    onClick = {
                        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.AddAPhoto, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (receiptUri.isBlank()) "إرفاق صورة الإيصال (اختياري)" else "تم إرفاق صورة الإيصال ✓")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(category, title.trim(), amountText.toDoubleOrNull() ?: 0.0, currency, receiptUri, note.trim(), entryType, expenseDateKey, selectedPaymentMethod)
                },
                enabled = title.isNotBlank() && (amountText.toDoubleOrNull() ?: 0.0) > 0.0,
                modifier = Modifier.testTag("save_expense_confirm_button")
            ) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )

    if (showDatePicker) {
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = System.currentTimeMillis())
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        pickerState.selectedDateMillis?.let { utcMillis ->
                            val utc = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply { timeInMillis = utcMillis }
                            val localCal = java.util.Calendar.getInstance().apply {
                                set(utc.get(java.util.Calendar.YEAR), utc.get(java.util.Calendar.MONTH), utc.get(java.util.Calendar.DAY_OF_MONTH), 12, 0, 0)
                            }
                            expenseDateKey = CurrencyUtils.todayDateKey(localCal.timeInMillis)
                        }
                        showDatePicker = false
                    }
                ) { Text("تطبيق") }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("إلغاء") }
            }
        ) {
            DatePicker(state = pickerState)
        }
    }

    if (showVoiceModal) {
        ContextualVoiceModal(
            voiceContext = VoiceScreenContext.EXPENSES,
            state = state,
            onDismiss = { showVoiceModal = false },
            onConfirmAction = { action ->
                if (action is VoiceParsedAction.ExpenseAction) {
                    entryType = action.entryType
                    if (action.title.isNotBlank()) title = action.title
                    if (action.amount != null) amountText = action.amount.toString()
                    currency = action.currency
                    category = action.category
                    expenseDateKey = action.expenseDateKey
                }
                showVoiceModal = false
            }
        )
    }
}
