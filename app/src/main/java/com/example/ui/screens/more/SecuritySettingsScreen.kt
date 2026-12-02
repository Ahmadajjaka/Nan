package com.example.ui.screens.more

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.example.data.local.StoreMemberEntity
import com.example.ui.screens.auth.DeviceBiometricHelper
import com.example.ui.theme.LossCrimson
import com.example.ui.theme.ProfitEmerald
import com.example.ui.theme.WarningAmber
import com.example.ui.viewmodel.StoreDataState

@Composable
fun SecuritySettingsScreen(
    state: StoreDataState,
    member: StoreMemberEntity,
    onSetBiometricEnabled: (Boolean) -> Unit,
    onSetBiometricPasswordFallback: (Boolean) -> Unit,
    onSetLockOnBackground: (Boolean) -> Unit,
    onChangeAdminPassword: (
        biometricVerified: Boolean,
        currentPassword: String,
        newPassword: String,
        keepBiometricEnabled: Boolean,
        onResult: (Boolean, String?) -> Unit
    ) -> Unit,
    onLockSessionNow: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val biometricAvail = remember(context) { DeviceBiometricHelper.checkAvailability(context) }
    val isAdmin = member.role == "admin"

    var statusBanner by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    // Admin password update form states
    var currentPassword by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var showPasswords by remember { mutableStateOf(false) }
    var verifiedViaBiometricForChange by remember { mutableStateOf(false) }
    var keepBiometricOnSave by remember(state.biometricEnabled) { mutableStateOf(state.biometricEnabled) }
    var isSavingPassword by remember { mutableStateOf(false) }

    if (!isAdmin) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            ElevatedCard(shape = RoundedCornerShape(18.dp)) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.AdminPanelSettings,
                        contentDescription = null,
                        tint = LossCrimson,
                        modifier = Modifier.size(44.dp)
                    )
                    Text(
                        text = "إعدادات الأمان خاصة بالمدير فقط",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "يمكن للموظف استخدام أيقونة القفل العلوية للخروج وإغلاق الجلسة في أي وقت.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        return
    }

    val hardwareLabel = when (biometricAvail) {
        DeviceBiometricHelper.Availability.BIOMETRIC_HARDWARE -> "بصمة الهاتف مدعومة ومجهّزة"
        DeviceBiometricHelper.Availability.DEVICE_CREDENTIAL_ONLY -> "قفل الشاشة (PIN/نمط) متاح للتحقق"
        DeviceBiometricHelper.Availability.UNAVAILABLE -> "لم يتم تسجيل بصمة على هذا الهاتف"
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("security_settings_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Security Status Hero Card
        item {
            ElevatedCard(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.elevatedCardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = CircleShape,
                        color = if (state.biometricEnabled) ProfitEmerald.copy(alpha = 0.14f)
                        else MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(52.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (state.biometricEnabled) Icons.Default.VerifiedUser else Icons.Default.Security,
                                contentDescription = null,
                                tint = if (state.biometricEnabled) ProfitEmerald else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "حماية حساب المدير: ${member.displayName}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = hardwareLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (biometricAvail == DeviceBiometricHelper.Availability.UNAVAILABLE) WarningAmber
                            else ProfitEmerald,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AssistChip(
                                onClick = {},
                                label = {
                                    Text(
                                        if (state.biometricEnabled) "البصمة: مفعّلة" else "البصمة: معطّلة",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            )
                            AssistChip(
                                onClick = {},
                                label = {
                                    Text(
                                        if (state.biometricPasswordFallbackEnabled) "البديل: كلمة السر" else "البديل: يدوي",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }

        // Inline feedback banner
        statusBanner?.let { (isSuccess, msg) ->
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (isSuccess) ProfitEmerald.copy(alpha = 0.14f) else LossCrimson.copy(alpha = 0.12f),
                    border = BorderStroke(
                        1.dp,
                        if (isSuccess) ProfitEmerald.copy(alpha = 0.4f) else LossCrimson.copy(alpha = 0.4f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (isSuccess) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                            contentDescription = null,
                            tint = if (isSuccess) ProfitEmerald else LossCrimson,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        // 2. Biometric & Password Fallback Settings Card
        item {
            ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Fingerprint,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "المصادقة بالبصمة وخيار كلمة المرور البديلة",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    // Toggle 1: Enable/Disable Biometric Login
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "تفعيل تسجيل الدخول بالبصمة للمدير",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (state.biometricEnabled) {
                                    "تظهر البصمة للدخول السريع في شاشة الدخول وشاشة القفل"
                                } else {
                                    "تم إلغاء البصمة — يتم تسجيل الدخول بكلمة المرور التقليدية فقط"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = state.biometricEnabled,
                            onCheckedChange = { wantEnable ->
                                if (!wantEnable) {
                                    onSetBiometricEnabled(false)
                                    statusBanner = true to "تم إلغاء تفعيل الدخول بالبصمة للمدير"
                                } else {
                                    if (activity == null || biometricAvail == DeviceBiometricHelper.Availability.UNAVAILABLE) {
                                        statusBanner = false to "بصمة الهاتف غير متاحة على هذا الجهاز — فعّل البصمة من إعدادات الهاتف أولاً"
                                    } else {
                                        DeviceBiometricHelper.authenticate(
                                            activity = activity,
                                            title = "تفعيل بصمة المدير",
                                            subtitle = "ضع إصبعك لتأكيد تفعيل الدخول بالبصمة لحساب ${member.displayName}",
                                            negativeButtonText = "إلغاء",
                                            onSuccess = {
                                                onSetBiometricEnabled(true)
                                                statusBanner = true to "تم تفعيل المصادقة بالبصمة لتسجيل الدخول بنجاح"
                                            },
                                            onError = { err -> statusBanner = false to err },
                                            onFallbackToPassword = { msg -> statusBanner = false to msg }
                                        )
                                    }
                                }
                            },
                            modifier = Modifier.testTag("security_biometric_login_switch")
                        )
                    }

                    HorizontalDivider()

                    // Toggle 2: Automatic Fallback to Traditional Password when Biometric Fails
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "الرجوع لكلمة السر التقليدية عند فشل البصمة",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "عند فشل التعرف على البصمة أو إلغائها، يتم إظهار وتنشيط حقل كلمة المرور تلقائياً للدخول بدون تعطل.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = state.biometricPasswordFallbackEnabled,
                            onCheckedChange = { enabled ->
                                onSetBiometricPasswordFallback(enabled)
                                statusBanner = true to if (enabled) {
                                    "تم تفعيل الرجوع التلقائي لحقل كلمة المرور عند فشل البصمة"
                                } else {
                                    "تم تعطيل التحويل التلقائي لحقل كلمة المرور"
                                }
                            },
                            modifier = Modifier.testTag("security_password_fallback_switch")
                        )
                    }

                    if (biometricAvail != DeviceBiometricHelper.Availability.UNAVAILABLE) {
                        OutlinedButton(
                            onClick = {
                                val act = activity ?: return@OutlinedButton
                                DeviceBiometricHelper.authenticate(
                                    activity = act,
                                    title = "اختبار بصمة الهاتف",
                                    subtitle = "تحقق من استجابة حسّاس البصمة",
                                    negativeButtonText = "الرجوع لكلمة السر",
                                    onSuccess = {
                                        statusBanner = true to "تم التحقق من البصمة بنجاح — الحسّاس يعمل بشكل سليم"
                                    },
                                    onError = { err -> statusBanner = false to err },
                                    onFallbackToPassword = { msg -> statusBanner = false to msg }
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("security_test_biometric_button")
                        ) {
                            Icon(Icons.Default.Fingerprint, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("اختبار التحقق بالبصمة الآن")
                        }
                    }
                }
            }
        }

        // 3. Session Isolation & Immediate Lock Controls
        item {
            ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.LockClock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "قفل الجلسة وعزل واجهة المدير والموظف",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "قفل الجلسة تلقائياً عند مغادرة التطبيق",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "عند تصغير التطبيق أو الخروج منه تُغلق صفحة المدير والموظف ويُطلب إدخال كلمة السر عند العودة.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = state.lockOnBackground,
                            onCheckedChange = onSetLockOnBackground,
                            modifier = Modifier.testTag("security_lock_on_background_switch")
                        )
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "تظهر أيقونة القفل في الشريط العلوي لكل الشاشات الرئيسية ليتمكن المدير أو الموظف من إغلاق الواجهة فوراً قبل الخروج من التطبيق أو تسليم الهاتف.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(12.dp)
                        )
                    }

                    Button(
                        onClick = onLockSessionNow,
                        colors = ButtonDefaults.buttonColors(containerColor = LossCrimson),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("security_lock_now_button")
                    ) {
                        Icon(Icons.Default.Lock, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("قفل الجلسة الآن وإغلاق صفحة المدير")
                    }
                }
            }
        }

        // 4. Manager Password Update Card
        item {
            ElevatedCard(
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("security_change_password_card")
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = if (state.adminPasswordConfigured) "تحديث كلمة مرور المدير" else "تعيين كلمة مرور المدير",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    if (state.adminPasswordConfigured && !verifiedViaBiometricForChange) {
                        if (activity != null && biometricAvail != DeviceBiometricHelper.Availability.UNAVAILABLE) {
                            OutlinedButton(
                                onClick = {
                                    DeviceBiometricHelper.authenticate(
                                        activity = activity,
                                        title = "تأكيد هوية المدير",
                                        subtitle = "ضع بصمتك للسماح بتحديث كلمة مرور المدير",
                                        negativeButtonText = "إدخال كلمة السر الحالية",
                                        onSuccess = {
                                            verifiedViaBiometricForChange = true
                                            statusBanner = true to "تم تأكيد هوية المدير بالبصمة — أدخل كلمة المرور الجديدة"
                                        },
                                        onError = { err -> statusBanner = false to err },
                                        onFallbackToPassword = { msg -> statusBanner = false to msg }
                                    )
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("security_verify_biometric_for_pwd_button")
                            ) {
                                Icon(Icons.Default.Fingerprint, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("تأكيد الهوية ببصمة الهاتف")
                            }
                        }

                        OutlinedTextField(
                            value = currentPassword,
                            onValueChange = { currentPassword = it },
                            label = { Text("كلمة المرور الحالية") },
                            singleLine = true,
                            visualTransformation = if (showPasswords) VisualTransformation.None else PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("security_current_password_input")
                        )
                    } else if (verifiedViaBiometricForChange) {
                        Surface(
                            color = ProfitEmerald.copy(alpha = 0.12f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "تم التحقق بالبصمة — يمكنك كتابة كلمة المرور الجديدة مباشرة",
                                style = MaterialTheme.typography.bodySmall,
                                color = ProfitEmerald,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    OutlinedTextField(
                        value = newPassword,
                        onValueChange = { newPassword = it },
                        label = { Text("كلمة المرور الجديدة (4 أحرف/أرقام+)") },
                        singleLine = true,
                        visualTransformation = if (showPasswords) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        trailingIcon = {
                            IconButton(onClick = { showPasswords = !showPasswords }) {
                                Icon(
                                    imageVector = if (showPasswords) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                    contentDescription = if (showPasswords) "إخفاء" else "إظهار"
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("security_new_password_input")
                    )

                    OutlinedTextField(
                        value = confirmPassword,
                        onValueChange = { confirmPassword = it },
                        label = { Text("تأكيد كلمة المرور الجديدة") },
                        singleLine = true,
                        visualTransformation = if (showPasswords) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("security_confirm_password_input")
                    )

                    if (biometricAvail != DeviceBiometricHelper.Availability.UNAVAILABLE) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "الاحتفاظ بتفعيل البصمة بعد الحفظ",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Switch(
                                checked = keepBiometricOnSave,
                                onCheckedChange = { keepBiometricOnSave = it }
                            )
                        }
                    }

                    Button(
                        onClick = {
                            if (newPassword.trim().length < 4) {
                                statusBanner = false to "كلمة المرور يجب أن تكون 4 أحرف/أرقام على الأقل"
                                return@Button
                            }
                            if (newPassword.trim() != confirmPassword.trim()) {
                                statusBanner = false to "كلمتا المرور غير متطابقتين"
                                return@Button
                            }
                            isSavingPassword = true
                            onChangeAdminPassword(
                                verifiedViaBiometricForChange,
                                currentPassword,
                                newPassword,
                                keepBiometricOnSave
                            ) { ok, err ->
                                isSavingPassword = false
                                if (ok) {
                                    currentPassword = ""
                                    newPassword = ""
                                    confirmPassword = ""
                                    verifiedViaBiometricForChange = false
                                    statusBanner = true to "تم حفظ كلمة مرور المدير الجديدة وتحديث إعدادات البصمة بنجاح"
                                } else {
                                    statusBanner = false to (err ?: "تعذّر تحديث كلمة المرور")
                                }
                            }
                        },
                        enabled = !isSavingPassword && newPassword.trim().length >= 4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("security_save_password_button")
                    ) {
                        Text("حفظ كلمة المرور")
                    }
                }
            }
        }
    }
}
