package com.example.ui.screens.more

import android.Manifest
import android.accounts.AccountManager
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.backup.BackupStage
import com.example.backup.DriveBackupFile
import com.example.data.local.StoreMemberEntity
import com.example.domain.model.CurrencyUtils
import com.example.domain.model.NumeralStyle
import com.example.ui.theme.*
import com.example.ui.viewmodel.MainViewModel
import com.example.ui.viewmodel.StoreDataState

@Composable
fun GoogleDriveBackupScreen(
    state: StoreDataState,
    member: StoreMemberEntity,
    viewModel: MainViewModel
) {
    val context = LocalContext.current
    val ext = AlMamoColors.current
    val isAdmin = member.role == "admin"
    val numeralStyle = NumeralStyle.fromString(state.settings.numeralStyle)

    val vaultConfig by viewModel.backupVaultConfig.collectAsStateWithLifecycle()
    val backupStage by viewModel.backupStage.collectAsStateWithLifecycle()
    val backupLogs by viewModel.backupLogs.collectAsStateWithLifecycle()
    val remoteBackups by viewModel.remoteDriveBackups.collectAsStateWithLifecycle()
    val isLoadingRemote by viewModel.isLoadingRemoteBackups.collectAsStateWithLifecycle()
    val restorePreview by viewModel.restorePreview.collectAsStateWithLifecycle()
    val pendingConsent by viewModel.pendingDriveConsent.collectAsStateWithLifecycle()

    var showPassphraseDialog by remember { mutableStateOf(false) }
    var showRestoreListDialog by remember { mutableStateOf(false) }
    var selectedRestoreFile by remember { mutableStateOf<DriveBackupFile?>(null) }

    val accountChooserLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val email = result.data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME).orEmpty()
            if (email.isNotBlank()) {
                viewModel.connectOrAuthorizeBackupAccount(email)
            }
        }
    }

    val consentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val email = pendingConsent?.first ?: vaultConfig.backupAccountEmail
        viewModel.clearPendingDriveConsent()
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.handleDriveConsentResult(email, result.data)
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        // Schedule proceeds regardless; notification alert simply uses permission if granted
        viewModel.updateBackupSchedule(
            enabled = true,
            hour = vaultConfig.scheduleHour,
            wifiOnly = vaultConfig.wifiOnly,
            retentionCount = vaultConfig.retentionCount
        )
    }

    LaunchedEffect(pendingConsent) {
        val pair = pendingConsent ?: return@LaunchedEffect
        runCatching {
            val req = IntentSenderRequest.Builder(pair.second.intentSender).build()
            consentLauncher.launch(req)
        }.onFailure {
            viewModel.clearPendingDriveConsent()
        }
    }

    LaunchedEffect(isAdmin, vaultConfig.backupAccountEmail) {
        if (isAdmin && vaultConfig.backupAccountEmail.isNotBlank()) {
            viewModel.loadRemoteDriveBackups()
        }
    }

    if (!isAdmin) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            ElevatedCard(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Default.Lock, contentDescription = null, tint = LossCrimson, modifier = Modifier.size(44.dp))
                    Text("صلاحية مقصورة على المدير", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "إدارة Google Drive Cloud Backup واستعادة البيانات المشفرة متاحة لحساب مدير المتجر فقط.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        return
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (!state.firebaseEnabled) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = WarningAmberContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "تنبيه: الاتصال السحابي (Firebase) معطّل حالياً. النسخ الاحتياطي المحلي لـ SQLite عبر SAF مستمر بشكل مستقل، ويمكنك استخدام Google Drive بشكل اختياري فقط.",
                        style = MaterialTheme.typography.bodySmall,
                        color = OnWarningAmberContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }
        // 1. Live Progress Banner if active
        if (backupStage != BackupStage.IDLE) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                        Text(
                            backupStage.labelAr,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }
        }

        // 2. Status Hero Card
        item {
            val isConnected = vaultConfig.backupAccountEmail.isNotBlank()
            val isReady = isConnected && vaultConfig.hasRecoveryPassphrase
            ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.CloudDone,
                                contentDescription = null,
                                tint = if (isReady) ext.profit else ext.warning,
                                modifier = Modifier.size(28.dp)
                            )
                            Column {
                                Text("النسخ الاحتياطي السحابي المشفر", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(
                                    "تشفير AES-256-GCM قبل مغادرة الهاتف",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (isReady) ProfitEmeraldContainer else WarningAmberContainer
                        ) {
                            Text(
                                text = when {
                                    isReady -> "جاهز"
                                    isConnected -> "تنقص عبارة التشفير"
                                    else -> "غير متصل"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (isReady) OnProfitEmeraldContainer else OnWarningAmberContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    HorizontalDivider(color = ext.cardBorder)

                    BackupStatRow(
                        label = "آخر نسخة ناجحة",
                        value = if (vaultConfig.lastBackupAt > 0L) {
                            CurrencyUtils.formatDateTime(vaultConfig.lastBackupAt, numeralStyle)
                        } else "لم يتم الرفع بعد"
                    )
                    BackupStatRow(
                        label = "حجم آخر نسخة مشفرة",
                        value = if (vaultConfig.lastBackupSizeBytes > 0L) formatDriveBytes(vaultConfig.lastBackupSizeBytes) else "—"
                    )
                    BackupStatRow(
                        label = "النسخ المتوفرة في Drive",
                        value = "${vaultConfig.availableBackupsCount} / ${vaultConfig.retentionCount} (مجلد MAMO_BACKUPS)"
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { viewModel.triggerManualDriveBackup() },
                            enabled = backupStage == BackupStage.IDLE && isReady,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("drive_backup_now_button")
                        ) {
                            Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("نسخ احتياطي الآن", fontWeight = FontWeight.Bold)
                        }

                        OutlinedButton(
                            onClick = {
                                viewModel.loadRemoteDriveBackups()
                                showRestoreListDialog = true
                            },
                            enabled = backupStage == BackupStage.IDLE && isConnected,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("drive_restore_open_button")
                        ) {
                            Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("استعادة نسخة", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // 3. Dedicated Secondary Google Account Card
        item {
            val isSameAsPrimary = vaultConfig.backupAccountEmail.isNotBlank() &&
                vaultConfig.backupAccountEmail.equals(member.email, ignoreCase = true)
            var manualEmail by remember(vaultConfig.backupAccountEmail) {
                mutableStateOf(vaultConfig.backupAccountEmail)
            }

            ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("حساب Google Drive الثاني (المستقل)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "يرتبط بشكل مستقل بنطاق drive.file فقط لحفظ مجلد MAMO_BACKUPS دون التأثير على جلسة تسجيل الدخول الحالية.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    BackupStatRow(label = "حساب التطبيق الأساسي (اختياري)", value = member.email.ifBlank { "وضع محلي SQLite" })
                    BackupStatRow(
                        label = "حساب النسخ الاحتياطي (Drive)",
                        value = vaultConfig.backupAccountEmail.ifBlank { "غير مربوط" }
                    )
                    if (vaultConfig.backupFolderId.isNotBlank()) {
                        BackupStatRow(label = "معرف مجلد MAMO_BACKUPS", value = vaultConfig.backupFolderId.take(14) + "…")
                    }

                    if (isSameAsPrimary) {
                        Surface(
                            color = WarningAmberContainer,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                "ملاحظة: اخترت نفس البريد الأساسي؛ يُنصح باختيار حساب Google ثانٍ مخصص للنسخ الاحتياطي لزيادة الأمان.",
                                style = MaterialTheme.typography.labelSmall,
                                color = OnWarningAmberContainer,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    OutlinedTextField(
                        value = manualEmail,
                        onValueChange = { manualEmail = it },
                        label = { Text("أدخل إيميل Google Drive للنسخ الاحتياطي") },
                        placeholder = { Text("example@gmail.com") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("drive_manual_email_input")
                    )

                    Button(
                        onClick = { viewModel.connectOrAuthorizeBackupAccount(manualEmail.trim()) },
                        enabled = manualEmail.trim().contains("@"),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("drive_manual_connect_button")
                    ) {
                        Icon(Icons.Default.CloudSync, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("ربط وتفويض بهذا الإيميل", fontWeight = FontWeight.Bold)
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        FilledTonalButton(
                            onClick = {
                                val intent = viewModel.buildChooseBackupAccountIntent()
                                if (intent != null) {
                                    runCatching { accountChooserLauncher.launch(intent) }
                                        .onFailure {
                                            val fallbackEmail = manualEmail.trim()
                                            if (fallbackEmail.contains("@")) {
                                                viewModel.connectOrAuthorizeBackupAccount(fallbackEmail)
                                            }
                                        }
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("connect_backup_google_account_button")
                        ) {
                            Icon(Icons.Default.SwitchAccount, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (vaultConfig.backupAccountEmail.isBlank()) "اختيار حساب من الجهاز"
                                else "تغيير الحساب من الجهاز",
                                fontWeight = FontWeight.Bold
                            )
                        }

                        if (vaultConfig.backupAccountEmail.isNotBlank()) {
                            OutlinedButton(
                                onClick = { viewModel.disconnectBackupAccount() },
                                modifier = Modifier.height(48.dp).testTag("disconnect_backup_account_button")
                            ) {
                                Text("فصل", color = LossCrimson)
                            }
                        }
                    }
                }
            }
        }

        // 4. Recovery Passphrase Security Card
        item {
            ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Key, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("عبارة التشفير والاسترداد", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }
                        Text(
                            if (vaultConfig.hasRecoveryPassphrase) "مُعيّنة ✓" else "غير مُعيّنة",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (vaultConfig.hasRecoveryPassphrase) ext.profit else LossCrimson
                        )
                    }
                    Text(
                        "تُستخدم عبارة الاسترداد مع PBKDF2 (120,000 دورة) لتغليف مفتاح AES-256-GCM. لن تتمكن من فك تشفير النسخة على هاتف جديد بدونها.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FilledTonalButton(
                        onClick = { showPassphraseDialog = true },
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("set_recovery_passphrase_button")
                    ) {
                        Icon(Icons.Default.Password, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (vaultConfig.hasRecoveryPassphrase) "تغيير عبارة الاسترداد" else "تعيين عبارة الاسترداد")
                    }
                }
            }
        }

        // 5. WorkManager Auto Backup Schedule Card
        item {
            ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("الجدولة التلقائية (WorkManager)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("نسخ احتياطي يومي تلقائي + بعد التعديلات", fontWeight = FontWeight.SemiBold)
                            Text(
                                "يشمل جدولة ليلية + تجميع ذكي بعد الفواتير والدفعات والمصاريف",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = vaultConfig.autoBackupEnabled,
                            onCheckedChange = { checked ->
                                if (checked && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                                ) {
                                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    viewModel.updateBackupSchedule(
                                        enabled = checked,
                                        hour = vaultConfig.scheduleHour,
                                        wifiOnly = vaultConfig.wifiOnly,
                                        retentionCount = vaultConfig.retentionCount
                                    )
                                }
                            },
                            modifier = Modifier.testTag("drive_auto_backup_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("عبر Wi-Fi فقط (موصى به)", fontWeight = FontWeight.SemiBold)
                            Text(
                                "تجنّب استهلاك باقة بيانات الهاتف",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = vaultConfig.wifiOnly,
                            onCheckedChange = { wifi ->
                                viewModel.updateBackupSchedule(
                                    enabled = vaultConfig.autoBackupEnabled,
                                    hour = vaultConfig.scheduleHour,
                                    wifiOnly = wifi,
                                    retentionCount = vaultConfig.retentionCount
                                )
                            },
                            modifier = Modifier.testTag("drive_wifi_only_switch")
                        )
                    }

                    Text("وقت النسخ اليومي المجدول:", style = MaterialTheme.typography.labelMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val hours = listOf(0 to "12:00 ص", 2 to "02:00 ص (افتراضي)", 4 to "04:00 ص", 14 to "02:00 م", 22 to "10:00 م")
                        items(hours) { (hour, label) ->
                            FilterChip(
                                selected = vaultConfig.scheduleHour == hour,
                                onClick = {
                                    viewModel.updateBackupSchedule(
                                        enabled = vaultConfig.autoBackupEnabled,
                                        hour = hour,
                                        wifiOnly = vaultConfig.wifiOnly,
                                        retentionCount = vaultConfig.retentionCount
                                    )
                                },
                                label = { Text(label) }
                            )
                        }
                    }

                    Text("الاحتفاظ بعدد النسخ في Drive:", style = MaterialTheme.typography.labelMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(15, 30, 60).forEach { count ->
                            item {
                                FilterChip(
                                    selected = vaultConfig.retentionCount == count,
                                    onClick = {
                                        viewModel.updateBackupSchedule(
                                            enabled = vaultConfig.autoBackupEnabled,
                                            hour = vaultConfig.scheduleHour,
                                            wifiOnly = vaultConfig.wifiOnly,
                                            retentionCount = count
                                        )
                                    },
                                    label = { Text("$count نسخة") }
                                )
                            }
                        }
                    }
                }
            }
        }

        // 6. Backup & Restore Audit Log
        item {
            Text("سجل عمليات النسخ والاستعادة", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }

        if (backupLogs.isEmpty()) {
            item {
                ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "لم يتم تنفيذ أي عمليات نسخ سحابي أو استعادة بعد.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(backupLogs.take(25), key = { it.id }) { log ->
                val isSuccess = log.status == "SUCCESS"
                ElevatedCard(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "${if (log.operationType == "RESTORE") "استعادة" else "نسخ"} (${log.triggerSource})",
                                fontWeight = FontWeight.Bold
                            )
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = if (isSuccess) ProfitEmeraldContainer else LossCrimsonContainer
                            ) {
                                Text(
                                    if (isSuccess) "ناجح" else "فشل",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isSuccess) OnProfitEmeraldContainer else OnLossCrimsonContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                        if (log.summary.isNotBlank()) {
                            Text(log.summary, style = MaterialTheme.typography.bodySmall)
                        }
                        if (!isSuccess && log.errorMessage.isNotBlank()) {
                            Text(log.errorMessage, style = MaterialTheme.typography.labelSmall, color = LossCrimson)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                CurrencyUtils.formatDateTime(log.createdAt, numeralStyle),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (log.sizeBytes > 0L) {
                                Text(
                                    formatDriveBytes(log.sizeBytes),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showPassphraseDialog) {
        RecoveryPassphraseDialog(
            onDismiss = { showPassphraseDialog = false },
            onSave = { pass ->
                viewModel.saveRecoveryPassphrase(pass)
                showPassphraseDialog = false
            }
        )
    }

    if (showRestoreListDialog) {
        RemoteBackupsListDialog(
            backups = remoteBackups,
            isLoading = isLoadingRemote,
            numeralStyle = numeralStyle,
            onRefresh = { viewModel.loadRemoteDriveBackups() },
            onSelectBackup = { file ->
                selectedRestoreFile = file
            },
            onDismiss = { showRestoreListDialog = false }
        )
    }

    selectedRestoreFile?.let { driveFile ->
        DecryptPassphrasePromptDialog(
            fileName = driveFile.name,
            isBusy = backupStage != BackupStage.IDLE,
            onDismiss = { selectedRestoreFile = null },
            onVerify = { pass ->
                viewModel.inspectRemoteBackupForRestore(driveFile, pass)
                selectedRestoreFile = null
                showRestoreListDialog = false
            }
        )
    }

    restorePreview?.let { preview ->
        RestoreConfirmationDialog(
            preview = preview,
            numeralStyle = numeralStyle,
            isBusy = backupStage != BackupStage.IDLE,
            onConfirmRestore = { viewModel.confirmAtomicRestore() },
            onCancel = { viewModel.clearRestorePreview() }
        )
    }
}

@Composable
private fun BackupStatRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun RecoveryPassphraseDialog(
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var pass by remember { mutableStateOf("") }
    var confirmPass by remember { mutableStateOf("") }
    val valid = pass.length >= 6 && pass == confirmPass

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("تعيين عبارة الاسترداد المشفرة") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "احفظ هذه العبارة في مكان آمن. عند استعادة النسخة على هاتف جديد ستحتاجها لفك التشفير.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = pass,
                    onValueChange = { pass = it },
                    label = { Text("عبارة التشفير (6 أحرف على الأقل)") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("recovery_passphrase_input")
                )
                OutlinedTextField(
                    value = confirmPass,
                    onValueChange = { confirmPass = it },
                    label = { Text("تأكيد عبارة التشفير") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    singleLine = true,
                    isError = confirmPass.isNotEmpty() && pass != confirmPass,
                    modifier = Modifier.fillMaxWidth().testTag("recovery_passphrase_confirm_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(pass) },
                enabled = valid,
                modifier = Modifier.testTag("save_recovery_passphrase_confirm")
            ) { Text("حفظ وتشفير") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("إلغاء") }
        }
    )
}

@Composable
private fun RemoteBackupsListDialog(
    backups: List<DriveBackupFile>,
    isLoading: Boolean,
    numeralStyle: NumeralStyle,
    onRefresh: () -> Unit,
    onSelectBackup: (DriveBackupFile) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("النسخ المتوفرة في Drive")
                IconButton(onClick = onRefresh, enabled = !isLoading) {
                    Icon(Icons.Default.Refresh, contentDescription = "تحديث")
                }
            }
        },
        text = {
            Box(modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 340.dp)) {
                when {
                    isLoading -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                    backups.isEmpty() -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                "لا توجد نسخ احتياطية مشفرة في مجلد MAMO_BACKUPS بعد.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    else -> {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(backups, key = { it.id }) { file ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    tonalElevation = 2.dp,
                                    modifier = Modifier.fillMaxWidth().clickable { onSelectBackup(file) }
                                ) {
                                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(file.name, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text(
                                                CurrencyUtils.formatDateTime(file.createdTimeMillis, numeralStyle),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Text(
                                                formatDriveBytes(file.sizeBytes),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        if (file.totalRecords > 0) {
                                            Text(
                                                "عدد السجلات: ${CurrencyUtils.formatQuantity(file.totalRecords.toDouble(), numeralStyle)}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("إغلاق") }
        }
    )
}

@Composable
private fun DecryptPassphrasePromptDialog(
    fileName: String,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onVerify: (String) -> Unit
) {
    var passphrase by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("فك تشفير النسخة الاحتياطية") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("الملف: $fileName", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(
                    value = passphrase,
                    onValueChange = { passphrase = it },
                    label = { Text("أدخل عبارة الاسترداد") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("restore_passphrase_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onVerify(passphrase) },
                enabled = passphrase.length >= 6 && !isBusy,
                modifier = Modifier.testTag("verify_restore_passphrase_button")
            ) {
                Text("فحص وفك التشفير")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("إلغاء") }
        }
    )
}

@Composable
private fun RestoreConfirmationDialog(
    preview: com.example.backup.RestorePreview,
    numeralStyle: NumeralStyle,
    isBusy: Boolean,
    onConfirmRestore: () -> Unit,
    onCancel: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("تأكيد الاستعادة الذرية") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "تم التحقق من التوقيع والتشفير بنجاح. سيتم أخذ لقطة أمان محلية تلقائياً ثم استبدال قاعدة البيانات:",
                    style = MaterialTheme.typography.bodySmall
                )
                HorizontalDivider()
                BackupStatRow("اسم الملف", preview.driveFile.name)
                BackupStatRow("تاريخ النسخة", CurrencyUtils.formatDateTime(preview.manifest.createdAt, numeralStyle))
                BackupStatRow("الأصناف / الفئات", "${preview.payload.products.size} / ${preview.payload.categories.size}")
                BackupStatRow("الفواتير / الزبائن", "${preview.payload.invoices.size} / ${preview.payload.customers.size}")
                BackupStatRow("الموردون / المصاريف", "${preview.payload.suppliers.size} / ${preview.payload.expenses.size}")
                BackupStatRow("SHA-256", preview.header.cipherSha256.take(14) + "…")
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirmRestore,
                enabled = !isBusy,
                colors = ButtonDefaults.buttonColors(containerColor = LossCrimson),
                modifier = Modifier.testTag("confirm_atomic_restore_button")
            ) {
                Text("تأكيد الاستعادة الآن")
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel, enabled = !isBusy) { Text("إلغاء") }
        }
    )
}

private fun formatDriveBytes(bytes: Long): String {
    return if (bytes >= 1024L * 1024L) {
        String.format(java.util.Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
    } else {
        "${(bytes / 1024L).coerceAtLeast(1L)} KB"
    }
}
