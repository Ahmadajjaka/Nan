package com.example.ui.screens.auth

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.local.StoreMemberEntity
import com.example.ui.theme.WorkshopBrandGreen
import com.example.ui.theme.WorkshopBrandGreenDark
import com.example.ui.theme.WorkshopBrandOrange
import com.example.ui.theme.WorkshopCreamCanvas
import com.example.ui.theme.WorkshopInputBg
import com.example.ui.theme.WorkshopInputBorder
import com.example.ui.theme.WorkshopMintAccent
import com.example.ui.viewmodel.LoginViewModel
import kotlinx.coroutines.delay

private class CurvedWaveBottomShape(private val dipDp: Float = 44f) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val dipPx = dipDp * density.density
        val path = Path().apply {
            moveTo(0f, 0f)
            lineTo(size.width, 0f)
            lineTo(size.width, size.height - dipPx)
            quadraticTo(
                size.width * 0.5f,
                size.height + dipPx * 0.55f,
                0f,
                size.height - dipPx
            )
            close()
        }
        return Outline.Generic(path)
    }
}

@Composable
private fun WorkshopBrandEmblem(size: Dp = 64.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val cx = w / 2f
        val cy = h / 2f

        // Bottom orange-to-green crescent arc
        drawArc(
            color = WorkshopBrandOrange,
            startAngle = 20f,
            sweepAngle = 82f,
            useCenter = false,
            topLeft = Offset(w * 0.10f, h * 0.14f),
            size = Size(w * 0.80f, h * 0.78f),
            style = Stroke(width = w * 0.065f, cap = StrokeCap.Round)
        )
        drawArc(
            color = WorkshopBrandGreen,
            startAngle = 100f,
            sweepAngle = 68f,
            useCenter = false,
            topLeft = Offset(w * 0.10f, h * 0.14f),
            size = Size(w * 0.80f, h * 0.78f),
            style = Stroke(width = w * 0.065f, cap = StrokeCap.Round)
        )

        // Small green house roof outline at bottom center
        val roofPath = Path().apply {
            moveTo(cx - w * 0.22f, cy + h * 0.22f)
            lineTo(cx, cy + h * 0.03f)
            lineTo(cx + w * 0.22f, cy + h * 0.22f)
        }
        drawPath(
            path = roofPath,
            color = WorkshopBrandGreen,
            style = Stroke(width = w * 0.055f, cap = StrokeCap.Round)
        )
        // Four tiny window panes inside house
        val paneSize = w * 0.055f
        val paneGap = w * 0.025f
        val paneTop = cy + h * 0.16f
        val paneLeft = cx - paneSize - paneGap * 0.5f
        drawRect(WorkshopBrandGreen, Offset(paneLeft, paneTop), Size(paneSize, paneSize))
        drawRect(WorkshopBrandGreen, Offset(paneLeft + paneSize + paneGap, paneTop), Size(paneSize, paneSize))
        drawRect(WorkshopBrandGreen, Offset(paneLeft, paneTop + paneSize + paneGap), Size(paneSize, paneSize))
        drawRect(WorkshopBrandGreen, Offset(paneLeft + paneSize + paneGap, paneTop + paneSize + paneGap), Size(paneSize, paneSize))

        // Crossed Hammer (charcoal + green handle)
        rotate(degrees = -42f, pivot = Offset(cx, cy - h * 0.04f)) {
            drawRoundRect(
                color = WorkshopBrandGreen,
                topLeft = Offset(cx - w * 0.045f, cy - h * 0.24f),
                size = Size(w * 0.09f, h * 0.44f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(6f, 6f)
            )
            drawRoundRect(
                color = Color(0xFF333B3F),
                topLeft = Offset(cx - w * 0.17f, cy - h * 0.34f),
                size = Size(w * 0.34f, h * 0.12f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(8f, 8f)
            )
        }

        // Crossed Wrench (orange)
        rotate(degrees = 42f, pivot = Offset(cx, cy - h * 0.04f)) {
            drawRoundRect(
                color = WorkshopBrandOrange,
                topLeft = Offset(cx - w * 0.045f, cy - h * 0.24f),
                size = Size(w * 0.09f, h * 0.44f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(6f, 6f)
            )
            drawCircle(
                color = WorkshopBrandOrange,
                radius = w * 0.115f,
                center = Offset(cx, cy - h * 0.28f)
            )
            drawCircle(
                color = WorkshopCreamCanvas,
                radius = w * 0.052f,
                center = Offset(cx, cy - h * 0.32f)
            )
        }
    }
}

/**
 * Primary Workshop Login Screen shown right after the animated splash screen.
 * Plays an automatic warm Arabic welcome chime & voice greeting on arrival,
 * and allows the Store Manager (المدير) to authenticate or set/store their
 * password directly via phone Fingerprint (BiometricPrompt) upon APK install.
 */
@Composable
fun WorkshopLoginScreen(
    members: List<StoreMemberEntity>,
    activeLocalUserId: String,
    biometricEnabled: Boolean,
    biometricAdminReady: Boolean,
    biometricPasswordFallbackEnabled: Boolean = true,
    adminPasswordConfigured: Boolean,
    suppressAutoBiometric: Boolean = false,
    lockedFromSession: Boolean = false,
    onLoginWithPassword: (
        targetMember: StoreMemberEntity,
        rawPassword: String,
        enableBiometricAfter: Boolean,
        onResult: (Boolean, String?) -> Unit
    ) -> Unit,
    onLoginOrClaimWithBiometric: (
        targetMember: StoreMemberEntity,
        optionalNewPassword: String?,
        onResult: (Boolean, String?) -> Unit
    ) -> Unit,
    onResetPasswordAfterBiometric: (
        targetMemberId: String,
        newPassword: String,
        enableBiometric: Boolean,
        onResult: (Boolean, String?) -> Unit
    ) -> Unit,
    onCreateLocalAccount: (
        displayName: String,
        role: String,
        rawPassword: String,
        devicePrefix: String,
        enableBiometricForAdmin: Boolean,
        onResult: (Boolean, String?) -> Unit
    ) -> Unit,
    onExitApp: () -> Unit = {},
    onLoginSuccess: () -> Unit
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val passwordFocusRequester = remember { FocusRequester() }
    val activity = context as? FragmentActivity
    val biometricAvail = remember(context) { DeviceBiometricHelper.checkAvailability(context) }

    val activeMembers = remember(members) {
        members.filter { it.active && !it.deleted }
            .ifEmpty {
                listOf(
                    StoreMemberEntity(
                        id = activeLocalUserId,
                        displayName = "أحمد نوار المامو",
                        role = "admin",
                        devicePrefix = "A",
                        isDefaultLocal = true
                    )
                )
            }
    }

    var selectedMember by remember(activeMembers, activeLocalUserId) {
        mutableStateOf(
            activeMembers.firstOrNull { it.id == activeLocalUserId }
                ?: activeMembers.firstOrNull { it.role == "admin" || it.isDefaultLocal }
                ?: activeMembers.first()
        )
    }

    var accountQuery by remember(selectedMember.id) {
        mutableStateOf(selectedMember.email.ifBlank { selectedMember.displayName })
    }
    var accountMenuExpanded by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var bindFingerprintChecked by remember(biometricEnabled, biometricAvail) {
        mutableStateOf(biometricEnabled)
    }
    var muted by remember { mutableStateOf(MetallicSoundEngine.isMuted) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var biometricFallbackNotice by remember { mutableStateOf<String?>(null) }
    var isBusy by remember { mutableStateOf(false) }

    // Forgot / Reset password dialog state (unlocked after biometric proof)
    var showResetPasswordDialog by remember { mutableStateOf(false) }
    var resetNewPassword by remember { mutableStateOf("") }
    var resetConfirmPassword by remember { mutableStateOf("") }
    var resetEnableBiometric by remember { mutableStateOf(true) }
    var resetDialogError by remember { mutableStateOf<String?>(null) }

    // Create local account dialog state
    var showCreateAccountDialog by remember { mutableStateOf(false) }
    var createName by remember { mutableStateOf("") }
    var createRole by remember { mutableStateOf("worker") }
    var createPassword by remember { mutableStateOf("") }
    var createDevicePrefix by remember { mutableStateOf("W1") }
    var createAdminPinForAuth by remember { mutableStateOf("") }
    var createBiometricVerified by remember { mutableStateOf(false) }
    var createDialogError by remember { mutableStateOf<String?>(null) }

    val isAdminSelected = selectedMember.role == "admin" || selectedMember.isDefaultLocal
    val hasConfiguredPassword = if (isAdminSelected) {
        adminPasswordConfigured || selectedMember.localPinHash.isNotBlank()
    } else {
        selectedMember.localPinHash.isNotBlank()
    }
    val allowBiometricLoginForSelected = isAdminSelected &&
        biometricAvail != DeviceBiometricHelper.Availability.UNAVAILABLE &&
        (biometricEnabled || !hasConfiguredPassword)

    fun resolveMatchedMember(): StoreMemberEntity {
        val clean = accountQuery.trim()
        if (clean.isBlank()) return selectedMember
        return activeMembers.firstOrNull {
            it.displayName.equals(clean, ignoreCase = true) ||
                it.email.equals(clean, ignoreCase = true) ||
                it.id == clean
        } ?: selectedMember
    }

    fun triggerFingerprintAuth(optionalTypedPwd: String? = null) {
        val target = resolveMatchedMember()
        if (activity == null || biometricAvail == DeviceBiometricHelper.Availability.UNAVAILABLE) {
            errorMessage = "بصمة الهاتف غير مفعلة في هذا الجهاز — أدخل كلمة المرور التقليدية"
            if (biometricPasswordFallbackEnabled) {
                runCatching {
                    passwordFocusRequester.requestFocus()
                    keyboardController?.show()
                }
            }
            return
        }
        val promptTitle = if (!hasConfiguredPassword) {
            "تعيين الدخول بالبصمة لحساب المدير"
        } else {
            "تسجيل الدخول — خردوات المامو"
        }
        val promptSub = if (!hasConfiguredPassword) {
            "ضع إصبعك لحفظ كلمة المرور والدخول السريع لحساب ${target.displayName}"
        } else {
            "تحقق ببصمة الهاتف للدخول إلى حساب ${target.displayName}"
        }
        DeviceBiometricHelper.authenticate(
            activity = activity,
            title = promptTitle,
            subtitle = promptSub,
            negativeButtonText = "استخدام كلمة المرور",
            onSuccess = {
                isBusy = true
                biometricFallbackNotice = null
                onLoginOrClaimWithBiometric(target, optionalTypedPwd?.takeIf { it.trim().length >= 4 }) { ok, err ->
                    isBusy = false
                    if (ok) {
                        MetallicSoundEngine.success()
                        onLoginSuccess()
                    } else {
                        errorMessage = err ?: "تعذّر الدخول بالبصمة"
                    }
                }
            },
            onError = { msg ->
                errorMessage = msg
            },
            onFallbackToPassword = { reason ->
                if (biometricPasswordFallbackEnabled) {
                    biometricFallbackNotice = reason
                    errorMessage = null
                    runCatching {
                        passwordFocusRequester.requestFocus()
                        keyboardController?.show()
                    }
                }
            }
        )
    }

    // Play automatic welcome sound & voice greeting once on initial Login arrival (skip speech loop on manual lock)
    LaunchedEffect(Unit) {
        if (!lockedFromSession) {
            delay(120L)
            MetallicSoundEngine.playWelcomeGreeting(context)
        } else {
            MetallicSoundEngine.tick()
        }
    }

    // Auto-launch fingerprint prompt once if biometric quick-login is enabled and NOT coming from explicit Lock
    var autoBiometricTried by remember { mutableStateOf(false) }
    LaunchedEffect(biometricEnabled, biometricAdminReady, biometricAvail, suppressAutoBiometric, isAdminSelected) {
        if (!autoBiometricTried &&
            !suppressAutoBiometric &&
            isAdminSelected &&
            biometricEnabled &&
            biometricAdminReady &&
            biometricAvail != DeviceBiometricHelper.Availability.UNAVAILABLE
        ) {
            autoBiometricTried = true
            delay(550L)
            triggerFingerprintAuth(null)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(WorkshopCreamCanvas)
            .testTag("workshop_login_screen")
    ) {
        // Subtle corner decorative organic leaves & waves matching the reference design
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            // Bottom-left pale sky blue wave + leaf hint
            drawCircle(
                color = Color(0xFFDCEEFB).copy(alpha = 0.72f),
                radius = w * 0.24f,
                center = Offset(w * 0.04f, h * 0.99f)
            )
            // Bottom-right warm soft orange corner glow + mint leaves
            drawCircle(
                color = WorkshopBrandOrange.copy(alpha = 0.30f),
                radius = w * 0.20f,
                center = Offset(w * 0.99f, h * 0.98f)
            )
            drawCircle(
                color = WorkshopMintAccent.copy(alpha = 0.55f),
                radius = w * 0.08f,
                center = Offset(w * 0.88f, h * 0.96f)
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top Brand Header + Curved Sunlit Workbench Photo
            Box(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
                    Spacer(Modifier.height(10.dp))
                    WorkshopBrandEmblem(size = 64.dp)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "خردوات المامو",
                        fontSize = 23.sp,
                        fontWeight = FontWeight.Black,
                        color = WorkshopBrandGreen
                    )
                    Spacer(Modifier.height(10.dp))

                    // Curved workbench photo container with orange & green rim arcs
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(174.dp)
                    ) {
                        // Orange & Green curved bottom rims visible beneath the photo
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val rimPathLeft = Path().apply {
                                moveTo(0f, size.height - 46.dp.toPx())
                                quadraticTo(
                                    size.width * 0.48f,
                                    size.height + 24.dp.toPx(),
                                    size.width,
                                    size.height - 46.dp.toPx()
                                )
                            }
                            drawPath(
                                path = rimPathLeft,
                                brush = Brush.horizontalGradient(
                                    colors = listOf(
                                        WorkshopBrandOrange,
                                        WorkshopBrandOrange,
                                        Color.Transparent,
                                        WorkshopBrandGreen,
                                        WorkshopBrandGreen
                                    )
                                ),
                                style = Stroke(width = 14.dp.toPx(), cap = StrokeCap.Round)
                            )
                        }

                        Image(
                            painter = painterResource(id = R.drawable.splash_workshop_bg),
                            contentDescription = "أدوات متجر خردوات المامو",
                            contentScale = ContentScale.Crop,
                            alignment = Alignment.BottomCenter,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(bottom = 6.dp)
                                .clip(CurvedWaveBottomShape(40f))
                        )
                    }
                }

                // Sound mute/replay welcome greeting button on top corner
                Surface(
                    shape = CircleShape,
                    color = Color.White.copy(alpha = 0.90f),
                    border = BorderStroke(1.dp, WorkshopInputBorder),
                    shadowElevation = 3.dp,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .statusBarsPadding()
                        .padding(14.dp)
                        .size(44.dp)
                ) {
                    IconButton(
                        onClick = {
                            muted = !muted
                            MetallicSoundEngine.isMuted = muted
                            if (!muted) MetallicSoundEngine.playWelcomeGreeting(context)
                        },
                        modifier = Modifier.testTag("login_sound_toggle")
                    ) {
                        Icon(
                            imageVector = if (muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = if (muted) "تشغيل الصوت الترحيبي" else "كتم الصوت",
                            tint = WorkshopBrandGreen,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            // Form Column
            Column(
                modifier = Modifier
                    .widthIn(max = 480.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(color = WorkshopBrandOrange, fontWeight = FontWeight.Black)) {
                            append("مرحباً ")
                        }
                        withStyle(SpanStyle(color = WorkshopBrandGreen, fontWeight = FontWeight.Black)) {
                            append("بعودتك")
                        }
                    },
                    fontSize = 31.sp,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "سجّل الدخول لإدارة المتجر والمبيعات",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = WorkshopBrandGreenDark,
                    textAlign = TextAlign.Center
                )

                Spacer(Modifier.height(14.dp))

                if (lockedFromSession) {
                    Surface(
                        color = WorkshopMintAccent.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, WorkshopBrandGreen.copy(alpha = 0.35f)),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp)
                            .testTag("login_locked_session_banner")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                tint = WorkshopBrandGreen,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "تم قفل وإغلاق الواجهة السابقة بأمان — أدخل كلمة المرور أو البصمة لبدء جلسة جديدة.",
                                fontSize = 12.5.sp,
                                color = WorkshopBrandGreenDark,
                                fontWeight = FontWeight.SemiBold,
                                lineHeight = 18.sp
                            )
                        }
                    }
                }

                // First-install APK helpful guidance pill for Manager
                if (isAdminSelected && !hasConfiguredPassword) {
                    Surface(
                        color = WorkshopMintAccent.copy(alpha = 0.45f),
                        border = BorderStroke(1.dp, WorkshopBrandGreen.copy(alpha = 0.25f)),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Fingerprint,
                                contentDescription = null,
                                tint = WorkshopBrandGreen,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "أول تشغيل للتطبيق: اكتب كلمة سر جديدة للمدير أو ادخل وعيّن كلمة السر مباشرة ببصمة الهاتف.",
                                fontSize = 12.5.sp,
                                color = WorkshopBrandGreenDark,
                                fontWeight = FontWeight.Medium,
                                lineHeight = 18.sp
                            )
                        }
                    }
                }

                if (biometricFallbackNotice != null) {
                    Surface(
                        color = WorkshopBrandOrange.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, WorkshopBrandOrange.copy(alpha = 0.45f)),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp)
                            .testTag("login_biometric_fallback_banner")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Lock,
                                contentDescription = null,
                                tint = WorkshopBrandOrange,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = biometricFallbackNotice!!,
                                color = Color(0xFF7C2D12),
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                lineHeight = 18.sp
                            )
                        }
                    }
                }

                if (errorMessage != null) {
                    Surface(
                        color = Color(0xFFFEE2E2),
                        border = BorderStroke(1.dp, Color(0xFFDC2626).copy(alpha = 0.4f)),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.ErrorOutline,
                                contentDescription = null,
                                tint = Color(0xFF991B1B),
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = errorMessage!!,
                                color = Color(0xFF991B1B),
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }

                // Account / Phone / Email Pill Input with quick SQLite member picker
                Box(modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = accountQuery,
                        onValueChange = {
                            accountQuery = it
                            errorMessage = null
                        },
                        placeholder = {
                            Text(
                                text = "الحساب أو رقم الهاتف أو البريد الإلكتروني",
                                color = Color(0xFF6B7C75),
                                fontSize = 14.sp
                            )
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(999.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = WorkshopInputBg,
                            unfocusedContainerColor = WorkshopInputBg,
                            focusedBorderColor = WorkshopBrandGreen,
                            unfocusedBorderColor = WorkshopInputBorder,
                            focusedTextColor = Color(0xFF1A2922),
                            unfocusedTextColor = Color(0xFF1A2922)
                        ),
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.Person,
                                contentDescription = null,
                                tint = WorkshopBrandGreen
                            )
                        },
                        trailingIcon = {
                            IconButton(
                                onClick = { accountMenuExpanded = true },
                                modifier = Modifier.testTag("login_account_picker_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ArrowDropDown,
                                    contentDescription = "اختيار حساب محفوظ",
                                    tint = WorkshopBrandGreen
                                )
                            }
                        },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("login_account_input")
                    )

                    DropdownMenu(
                        expanded = accountMenuExpanded,
                        onDismissRequest = { accountMenuExpanded = false }
                    ) {
                        activeMembers.forEach { member ->
                            val roleLabel = if (member.role == "admin") "المدير" else "موظف"
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "${member.displayName} ($roleLabel)",
                                        fontWeight = if (member.id == selectedMember.id) FontWeight.Bold else FontWeight.Normal
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (member.role == "admin") Icons.Default.AdminPanelSettings else Icons.Default.Badge,
                                        contentDescription = null,
                                        tint = WorkshopBrandGreen
                                    )
                                },
                                onClick = {
                                    selectedMember = member
                                    accountQuery = member.email.ifBlank { member.displayName }
                                    password = ""
                                    errorMessage = null
                                    accountMenuExpanded = false
                                }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))

                // Password Pill Input with Eye toggle + inline Fingerprint quick trigger
                OutlinedTextField(
                    value = password,
                    onValueChange = {
                        password = it
                        errorMessage = null
                    },
                    placeholder = {
                        Text(
                            text = if (isAdminSelected && !hasConfiguredPassword) {
                                "كلمة المرور الجديدة (أو استخدم البصمة)"
                            } else {
                                "كلمة المرور"
                            },
                            color = Color(0xFF6B7C75),
                            fontSize = 14.sp
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(999.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = WorkshopInputBg,
                        unfocusedContainerColor = WorkshopInputBg,
                        focusedBorderColor = if (biometricFallbackNotice != null) WorkshopBrandOrange else WorkshopBrandGreen,
                        unfocusedBorderColor = if (biometricFallbackNotice != null) WorkshopBrandOrange else WorkshopInputBorder,
                        focusedTextColor = Color(0xFF1A2922),
                        unfocusedTextColor = Color(0xFF1A2922)
                    ),
                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            focusManager.clearFocus()
                            val target = resolveMatchedMember()
                            isBusy = true
                            onLoginWithPassword(target, password, bindFingerprintChecked) { ok, err ->
                                isBusy = false
                                if (ok) {
                                    MetallicSoundEngine.success()
                                    onLoginSuccess()
                                } else {
                                    errorMessage = err
                                }
                            }
                        }
                    ),
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = null,
                            tint = if (biometricFallbackNotice != null) WorkshopBrandOrange else WorkshopBrandGreen
                        )
                    },
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (allowBiometricLoginForSelected) {
                                IconButton(
                                    onClick = { triggerFingerprintAuth(password) },
                                    modifier = Modifier.testTag("login_inline_fingerprint_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Fingerprint,
                                        contentDescription = "تعيين أو تسجيل الدخول بالبصمة",
                                        tint = WorkshopBrandOrange
                                    )
                                }
                            }
                            IconButton(
                                onClick = { passwordVisible = !passwordVisible },
                                modifier = Modifier.testTag("login_password_visibility")
                            ) {
                                Icon(
                                    imageVector = if (passwordVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                    contentDescription = if (passwordVisible) "إخفاء كلمة المرور" else "إظهار كلمة المرور",
                                    tint = WorkshopBrandGreen
                                )
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(passwordFocusRequester)
                        .testTag("login_password_input")
                )

                // Fingerprint bind checkbox + Forgot Password link row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isAdminSelected && biometricAvail != DeviceBiometricHelper.Availability.UNAVAILABLE) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { bindFingerprintChecked = !bindFingerprintChecked }
                                .padding(horizontal = 4.dp, vertical = 4.dp)
                                .testTag("login_bind_biometric_toggle")
                        ) {
                            Checkbox(
                                checked = bindFingerprintChecked,
                                onCheckedChange = { bindFingerprintChecked = it },
                                colors = CheckboxDefaults.colors(checkedColor = WorkshopBrandGreen),
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "حفظ الدخول ببصمة الهاتف",
                                fontSize = 12.5.sp,
                                color = WorkshopBrandGreenDark,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    } else {
                        Spacer(Modifier.width(1.dp))
                    }

                    TextButton(
                        onClick = {
                            val target = resolveMatchedMember()
                            if (activity != null && biometricAvail != DeviceBiometricHelper.Availability.UNAVAILABLE) {
                                DeviceBiometricHelper.authenticate(
                                    activity = activity,
                                    title = "استعادة وتعيين كلمة مرور المدير",
                                    subtitle = "أكد هويتك ببصمة الهاتف لتعيين كلمة مرور جديدة لـ ${target.displayName}",
                                    negativeButtonText = "إلغاء",
                                    onSuccess = {
                                        resetNewPassword = ""
                                        resetConfirmPassword = ""
                                        resetDialogError = null
                                        showResetPasswordDialog = true
                                    },
                                    onError = { msg -> errorMessage = msg }
                                )
                            } else if (!hasConfiguredPassword) {
                                resetNewPassword = ""
                                resetConfirmPassword = ""
                                resetDialogError = null
                                showResetPasswordDialog = true
                            } else {
                                errorMessage = "فعّل بصمة أو قفل شاشة الهاتف لتعيين كلمة سر جديدة بأمان"
                            }
                        },
                        modifier = Modifier.testTag("login_forgot_password")
                    ) {
                        Text(
                            text = "نسيت كلمة المرور؟",
                            color = WorkshopBrandGreen,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.5.sp
                        )
                    }
                }

                // Bright Orange Primary Login Pill Button (matching Image 2)
                Button(
                    onClick = {
                        focusManager.clearFocus()
                        val target = resolveMatchedMember()
                        if (isAdminSelected &&
                            !hasConfiguredPassword &&
                            password.trim().isEmpty() &&
                            biometricAvail != DeviceBiometricHelper.Availability.UNAVAILABLE
                        ) {
                            triggerFingerprintAuth(null)
                            return@Button
                        }
                        isBusy = true
                        onLoginWithPassword(target, password, bindFingerprintChecked) { ok, err ->
                            isBusy = false
                            if (ok) {
                                MetallicSoundEngine.success()
                                onLoginSuccess()
                            } else {
                                errorMessage = err
                                MetallicSoundEngine.thud(0L, 0.35)
                            }
                        }
                    },
                    enabled = !isBusy,
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = WorkshopBrandOrange,
                        contentColor = Color.White
                    ),
                    elevation = ButtonDefaults.buttonElevation(defaultElevation = 3.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("login_submit_button")
                ) {
                    if (isBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            color = Color.White,
                            strokeWidth = 2.5.dp
                        )
                    } else {
                        Text(
                            text = "تسجيل الدخول",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Black
                        )
                    }
                }

                // "أو" Divider
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    HorizontalDivider(
                        modifier = Modifier.weight(1f),
                        color = WorkshopInputBorder
                    )
                    Text(
                        text = "أو",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF5D6E66)
                    )
                    HorizontalDivider(
                        modifier = Modifier.weight(1f),
                        color = WorkshopInputBorder
                    )
                }

                // Fingerprint Quick Login / Set Admin Password Button (only when biometric is enabled by Admin or first install)
                if (allowBiometricLoginForSelected) {
                    FilledTonalButton(
                        onClick = { triggerFingerprintAuth(password) },
                        enabled = !isBusy,
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = WorkshopMintAccent.copy(alpha = 0.55f),
                            contentColor = WorkshopBrandGreenDark
                        ),
                        border = BorderStroke(1.dp, WorkshopBrandGreen.copy(alpha = 0.35f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("login_biometric_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Fingerprint,
                            contentDescription = null,
                            tint = WorkshopBrandGreen,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (isAdminSelected && !hasConfiguredPassword) {
                                "وضع كلمة السر والدخول ببصمة الهاتف"
                            } else {
                                "الدخول السريع ببصمة الهاتف"
                            },
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                }

                // Outlined Green "إنشاء حساب جديد" Pill Button (matching Image 2)
                OutlinedButton(
                    onClick = {
                        createName = ""
                        createRole = if (activeMembers.none { it.role == "admin" }) "admin" else "worker"
                        createPassword = ""
                        createDevicePrefix = if (createRole == "admin") "A" else "W${activeMembers.size + 1}"
                        createAdminPinForAuth = ""
                        createBiometricVerified = false
                        createDialogError = null
                        showCreateAccountDialog = true
                    },
                    enabled = !isBusy,
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.5.dp, WorkshopBrandGreen),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = Color.White.copy(alpha = 0.85f),
                        contentColor = WorkshopBrandGreen
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("login_create_account_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.PersonAddAlt1,
                        contentDescription = null,
                        tint = WorkshopBrandGreen,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "إنشاء حساب جديد",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (lockedFromSession) {
                    Spacer(Modifier.height(8.dp))
                    TextButton(
                        onClick = onExitApp,
                        modifier = Modifier.testTag("login_exit_app_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.PowerSettingsNew,
                            contentDescription = null,
                            tint = Color(0xFF991B1B),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "إغلاق التطبيق والخروج",
                            color = Color(0xFF991B1B),
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.5.sp
                        )
                    }
                }

                Spacer(Modifier.height(18.dp))
            }
        }
    }

    // Reset Admin Password Dialog (after Biometric verification)
    if (showResetPasswordDialog) {
        AlertDialog(
            onDismissRequest = { showResetPasswordDialog = false },
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.Fingerprint, contentDescription = null, tint = WorkshopBrandGreen)
                    Text("تعيين كلمة مرور جديدة")
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "الحساب: ${selectedMember.displayName}",
                        fontWeight = FontWeight.Bold,
                        color = WorkshopBrandGreenDark
                    )
                    OutlinedTextField(
                        value = resetNewPassword,
                        onValueChange = { resetNewPassword = it; resetDialogError = null },
                        label = { Text("كلمة المرور الجديدة (4 أحرف/أرقام+)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("reset_new_password_input")
                    )
                    OutlinedTextField(
                        value = resetConfirmPassword,
                        onValueChange = { resetConfirmPassword = it; resetDialogError = null },
                        label = { Text("تأكيد كلمة المرور") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("reset_confirm_password_input")
                    )
                    if (biometricAvail != DeviceBiometricHelper.Availability.UNAVAILABLE) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clickable { resetEnableBiometric = !resetEnableBiometric }
                        ) {
                            Checkbox(
                                checked = resetEnableBiometric,
                                onCheckedChange = { resetEnableBiometric = it }
                            )
                            Text("إبقاء بصمة الهاتف مفعّلة للدخول السريع", fontSize = 13.sp)
                        }
                    }
                    if (resetDialogError != null) {
                        Text(resetDialogError!!, color = MaterialTheme.colorScheme.error, fontSize = 12.5.sp)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (resetNewPassword.trim().length < 4) {
                            resetDialogError = "كلمة المرور يجب أن تكون 4 أحرف/أرقام على الأقل"
                            return@Button
                        }
                        if (resetNewPassword.trim() != resetConfirmPassword.trim()) {
                            resetDialogError = "كلمتا المرور غير متطابقتين"
                            return@Button
                        }
                        onResetPasswordAfterBiometric(
                            selectedMember.id,
                            resetNewPassword.trim(),
                            resetEnableBiometric
                        ) { ok, err ->
                            if (ok) {
                                showResetPasswordDialog = false
                                MetallicSoundEngine.success()
                                onLoginSuccess()
                            } else {
                                resetDialogError = err
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = WorkshopBrandGreen),
                    modifier = Modifier.testTag("reset_password_confirm_btn")
                ) {
                    Text("حفظ والدخول")
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetPasswordDialog = false }) {
                    Text("إلغاء")
                }
            }
        )
    }

    // Create Local Account Dialog (protected by Manager biometric or password when Admin already configured)
    if (showCreateAccountDialog) {
        val adminMember = activeMembers.firstOrNull { it.role == "admin" || it.isDefaultLocal }
        val requiresManagerApproval = (adminPasswordConfigured || adminMember?.localPinHash?.isNotBlank() == true) && !createBiometricVerified

        AlertDialog(
            onDismissRequest = { showCreateAccountDialog = false },
            title = { Text("إنشاء حساب محلي جديد") },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.verticalScroll(rememberScrollState())
                ) {
                    OutlinedTextField(
                        value = createName,
                        onValueChange = { createName = it; createDialogError = null },
                        label = { Text("الاسم الكامل") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("create_account_name_input")
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = createRole == "worker",
                            onClick = { createRole = "worker"; createDevicePrefix = "W${activeMembers.size + 1}" },
                            label = { Text("موظف مبيعات") }
                        )
                        FilterChip(
                            selected = createRole == "admin",
                            onClick = { createRole = "admin"; createDevicePrefix = "A" },
                            label = { Text("مدير متجر") }
                        )
                    }
                    OutlinedTextField(
                        value = createPassword,
                        onValueChange = { createPassword = it; createDialogError = null },
                        label = { Text("كلمة المرور (4 أحرف/أرقام+)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("create_account_password_input")
                    )
                    OutlinedTextField(
                        value = createDevicePrefix,
                        onValueChange = { createDevicePrefix = it.uppercase().take(4) },
                        label = { Text("بادئة فواتير الجهاز (مثال: W1)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (requiresManagerApproval) {
                        HorizontalDivider()
                        Text(
                            text = "موافقة المدير مطلوبة لإضافة حساب:",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = WorkshopBrandGreenDark
                        )
                        if (activity != null && biometricAvail != DeviceBiometricHelper.Availability.UNAVAILABLE) {
                            OutlinedButton(
                                onClick = {
                                    DeviceBiometricHelper.authenticate(
                                        activity = activity,
                                        title = "تأكيد صلاحية المدير",
                                        subtitle = "ضع بصمة المدير للموافقة على إنشاء الحساب الجديد",
                                        negativeButtonText = "إدخال كلمة سر المدير",
                                        onSuccess = {
                                            createBiometricVerified = true
                                            createDialogError = null
                                        },
                                        onError = { msg -> createDialogError = msg }
                                    )
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.Fingerprint, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("تأكيد ببصمة المدير")
                            }
                        }
                        OutlinedTextField(
                            value = createAdminPinForAuth,
                            onValueChange = { createAdminPinForAuth = it; createDialogError = null },
                            label = { Text("أو أدخل كلمة سر المدير الحالية") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (createDialogError != null) {
                        Text(createDialogError!!, color = MaterialTheme.colorScheme.error, fontSize = 12.5.sp)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (createName.trim().length < 2) {
                            createDialogError = "أدخل الاسم الكامل للحساب"
                            return@Button
                        }
                        if (createPassword.trim().length < 4) {
                            createDialogError = "كلمة المرور يجب أن تكون 4 أحرف/أرقام على الأقل"
                            return@Button
                        }
                        if (requiresManagerApproval) {
                            val mgr = adminMember ?: selectedMember
                            if (createAdminPinForAuth.trim().isEmpty()) {
                                createDialogError = "أكّد ببصمة المدير أو أدخل كلمة سر المدير الحالية"
                                return@Button
                            }
                            onLoginWithPassword(mgr, createAdminPinForAuth.trim(), false) { verified, err ->
                                if (!verified) {
                                    createDialogError = err ?: "كلمة سر المدير غير صحيحة"
                                } else {
                                    onCreateLocalAccount(
                                        createName.trim(),
                                        createRole,
                                        createPassword.trim(),
                                        createDevicePrefix,
                                        createRole == "admin"
                                    ) { ok, createErr ->
                                        if (ok) {
                                            showCreateAccountDialog = false
                                            MetallicSoundEngine.success()
                                            onLoginSuccess()
                                        } else {
                                            createDialogError = createErr
                                        }
                                    }
                                }
                            }
                        } else {
                            onCreateLocalAccount(
                                createName.trim(),
                                createRole,
                                createPassword.trim(),
                                createDevicePrefix,
                                createRole == "admin"
                            ) { ok, createErr ->
                                if (ok) {
                                    showCreateAccountDialog = false
                                    MetallicSoundEngine.success()
                                    onLoginSuccess()
                                } else {
                                    createDialogError = createErr
                                }
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = WorkshopBrandGreen),
                    modifier = Modifier.testTag("create_account_submit_btn")
                ) {
                    Text("إنشاء والدخول")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateAccountDialog = false }) {
                    Text("إلغاء")
                }
            }
        )
    }
}

@Composable
fun AuthScreen(
    loginViewModel: LoginViewModel
) {
    val context = LocalContext.current
    val uiState by loginViewModel.uiState.collectAsStateWithLifecycle()
    var muted by remember { mutableStateOf(MetallicSoundEngine.isMuted) }

    LaunchedEffect(Unit) {
        delay(250)
        loginViewModel.attemptAutoSignInIfNeeded()
    }

    LaunchedEffect(uiState.errorMessage) {
        if (uiState.errorMessage != null) {
            MetallicSoundEngine.thud(0L, 0.4)
        }
    }

    LaunchedEffect(uiState.currentUser) {
        if (uiState.currentUser != null) {
            MetallicSoundEngine.success()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        MetallicSteelBackdrop()

        Surface(
            shape = CircleShape,
            color = Color(0xB314161A),
            border = BorderStroke(1.dp, MetallicPalette.PanelBorder),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(14.dp)
                .size(40.dp)
        ) {
            IconButton(
                onClick = {
                    muted = !muted
                    MetallicSoundEngine.isMuted = muted
                    if (!muted) MetallicSoundEngine.tick()
                },
                modifier = Modifier.testTag("auth_sound_toggle")
            ) {
                Icon(
                    imageVector = if (muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                    contentDescription = if (muted) "تشغيل الصوت" else "كتم الصوت",
                    tint = MetallicPalette.Steel,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .padding(20.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = Color.Transparent,
                border = BorderStroke(1.dp, MetallicPalette.PanelBorder),
                shadowElevation = 24.dp,
                modifier = Modifier
                    .widthIn(max = 400.dp)
                    .fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .background(
                            Brush.linearGradient(
                                colors = listOf(MetallicPalette.CardTop, MetallicPalette.CardBottom)
                            )
                        )
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 22.dp)
                            .height(2.dp)
                            .align(Alignment.TopCenter)
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(Color.Transparent, MetallicPalette.Orange, Color.Transparent)
                                )
                            )
                    )

                    Column(
                        modifier = Modifier.padding(start = 26.dp, end = 26.dp, top = 30.dp, bottom = 22.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(bottom = 22.dp)
                        ) {
                            MiniHexNutBadge(size = 46.dp)
                            Column {
                                Text(
                                    text = "خردوات المامو",
                                    fontWeight = FontWeight.Black,
                                    fontSize = 20.sp,
                                    color = MetallicPalette.TextPrimary,
                                    lineHeight = 22.sp
                                )
                                Text(
                                    text = "AL-MAMU HARDWARE",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MetallicPalette.Orange,
                                    letterSpacing = 1.sp
                                )
                            }
                        }

                        Text(
                            text = "تسجيل الدخول",
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                            color = MetallicPalette.TextPrimary
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "سجّل الدخول بحساب Google للمتابعة وإدارة المبيعات والمخزون والفواتير.",
                            fontSize = 13.5.sp,
                            color = MetallicPalette.TextMuted
                        )

                        Spacer(Modifier.height(20.dp))

                        if (uiState.errorMessage != null) {
                            Surface(
                                color = Color(0x33FF6B5E),
                                border = BorderStroke(1.dp, Color(0xFFFF6B5E)),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 14.dp)
                            ) {
                                Text(
                                    text = uiState.errorMessage!!,
                                    color = Color(0xFFFFB4AD),
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            MetallicPalette.OrangeBright,
                                            MetallicPalette.Orange,
                                            MetallicPalette.OrangeDark
                                        )
                                    )
                                )
                                .clickable(enabled = !uiState.isLoading) {
                                    MetallicSoundEngine.ratchet(0L, count = 6, gapMs = 70.0, volume = 0.22)
                                    loginViewModel.signInWithGoogle(context)
                                }
                                .testTag("google_sign_in_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            if (uiState.isLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(22.dp),
                                    color = MetallicPalette.ButtonTextDark,
                                    strokeWidth = 3.dp
                                )
                            } else {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Login,
                                        contentDescription = null,
                                        tint = MetallicPalette.ButtonTextDark
                                    )
                                    Text(
                                        text = "دخول بحساب Google",
                                        fontSize = 17.sp,
                                        fontWeight = FontWeight.Black,
                                        color = MetallicPalette.ButtonTextDark,
                                        letterSpacing = 0.5.sp
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(20.dp))
                        HorizontalDivider(color = MetallicPalette.PanelBorder)
                        Spacer(Modifier.height(16.dp))

                        Text(
                            text = "ليس لديك صلاحية عامل؟ تواصل مع إدارة المتجر للحصول على كود الدعوة\nجميع الحقوق محفوظة © خردوات المامو — إدارة أحمد نوار المامو",
                            fontSize = 12.sp,
                            lineHeight = 20.sp,
                            color = MetallicPalette.TextMuted,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun WorkerInviteJoinScreen(
    userEmail: String,
    isLoading: Boolean = false,
    errorMessage: String? = null,
    onClearError: () -> Unit = {},
    onSubmitInviteCode: (String) -> Unit,
    onSignOut: () -> Unit
) {
    var code by remember { mutableStateOf("") }

    Scaffold { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            ElevatedCard(
                modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Badge,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(40.dp)
                    )
                    Text(
                        text = "انضمام كـ عامل مبيعات",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "تم تسجيل الدخول بحساب Google:\n$userEmail\n\nأدخل كود الدعوة لمرة واحدة الذي أنشأه المدير (أحمد نوار المامو) للربط الفوري بقاعدة بيانات المتجر المشتركة.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (errorMessage != null) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ErrorOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = errorMessage,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = code,
                        onValueChange = {
                            code = it.uppercase()
                            if (errorMessage != null) onClearError()
                        },
                        label = { Text("كود الدعوة (مثال: ALM-123456)") },
                        singleLine = true,
                        enabled = !isLoading,
                        isError = errorMessage != null,
                        modifier = Modifier.fillMaxWidth().testTag("worker_invite_input")
                    )
                    Button(
                        onClick = { onSubmitInviteCode(code) },
                        enabled = !isLoading && code.trim().length >= 4,
                        modifier = Modifier.fillMaxWidth().height(50.dp).testTag("join_worker_button")
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 2.dp
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("جاري التحقق والربط...")
                        } else {
                            Text("تفعيل حساب العامل")
                        }
                    }
                    TextButton(
                        onClick = onSignOut,
                        enabled = !isLoading,
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    ) {
                        Text("تسجيل الخروج وتبديل الحساب")
                    }
                }
            }
        }
    }
}

@Composable
fun SuspendedAccountScreen(
    reason: String,
    onRetry: () -> Unit,
    onSignOut: () -> Unit
) {
    Scaffold { innerPadding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(innerPadding).padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            ElevatedCard(shape = RoundedCornerShape(20.dp), modifier = Modifier.widthIn(max = 460.dp)) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Block,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(48.dp)
                    )
                    Text("الحساب موقوف", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(reason, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = onRetry) { Text("إعادة التحقق") }
                        Button(onClick = onSignOut) { Text("خروج") }
                    }
                }
            }
        }
    }
}

@Composable
fun PinLockScreen(
    biometricEnabled: Boolean,
    onVerifyPin: (String, (Boolean) -> Unit) -> Unit,
    onBiometricUnlocked: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val biometricAvail = remember(context) { DeviceBiometricHelper.checkAvailability(context) }
    var pin by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    fun launchBiometric() {
        val act = activity ?: return
        DeviceBiometricHelper.authenticate(
            activity = act,
            title = "فتح متجر خردوات المامو",
            subtitle = "استخدم بصمة الهاتف للدخول السريع",
            negativeButtonText = "استخدام الرمز",
            onSuccess = { onBiometricUnlocked() },
            onError = { msg -> errorMsg = msg }
        )
    }

    LaunchedEffect(biometricEnabled) {
        if (biometricEnabled && biometricAvail != DeviceBiometricHelper.Availability.UNAVAILABLE) {
            launchBiometric()
        }
    }

    Scaffold { innerPadding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(innerPadding).padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            ElevatedCard(shape = RoundedCornerShape(20.dp), modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(44.dp))
                    Text("التطبيق مقفل", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = pin,
                        onValueChange = { if (it.length <= 16) { pin = it; errorMsg = null } },
                        label = { Text("أدخل كلمة المرور / الرمز") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        singleLine = true,
                        isError = errorMsg != null,
                        modifier = Modifier.fillMaxWidth().testTag("pin_lock_input")
                    )
                    if (errorMsg != null) {
                        Text(errorMsg!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    Button(
                        onClick = {
                            onVerifyPin(pin) { ok ->
                                if (!ok) errorMsg = "كلمة المرور أو الرمز غير صحيح"
                            }
                        },
                        enabled = pin.length >= 4,
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("pin_lock_submit_button")
                    ) {
                        Text("فتح القفل")
                    }
                    if (biometricEnabled && biometricAvail != DeviceBiometricHelper.Availability.UNAVAILABLE) {
                        OutlinedButton(
                            onClick = { launchBiometric() },
                            modifier = Modifier.fillMaxWidth().testTag("pin_lock_biometric_button")
                        ) {
                            Icon(Icons.Default.Fingerprint, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("الدخول بالبصمة")
                        }
                    }
                }
            }
        }
    }
}
