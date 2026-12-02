package com.example.ui.components

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.example.AlMamoApp
import com.example.domain.model.CurrencyCode
import com.example.ui.theme.AlMamoColors
import com.example.ui.viewmodel.StoreDataState
import com.example.voice.*
import java.io.File

@Composable
fun ContextualVoiceMicButton(
    onClick: () -> Unit,
    contentDescription: String = "إدخال صوتي محلي",
    modifier: Modifier = Modifier,
    testTag: String = "contextual_voice_mic_button"
) {
    FilledTonalIconButton(
        onClick = onClick,
        modifier = modifier
            .size(48.dp)
            .testTag(testTag)
    ) {
        Icon(
            imageVector = Icons.Default.Mic,
            contentDescription = contentDescription,
            tint = MaterialTheme.colorScheme.primary
        )
    }
}

@Composable
fun ContextualVoiceModal(
    voiceContext: VoiceScreenContext,
    state: StoreDataState,
    onDismiss: () -> Unit,
    onConfirmAction: (VoiceParsedAction) -> Unit,
    activeSpeechEngineLabel: String = "",
    modelDirProvider: (() -> File?)? = null,
    modelNameProvider: (() -> String)? = null,
    autoExecuteEnabled: Boolean = false,
    onOpenModelManager: (() -> Unit)? = null
) {
    val appContext = LocalContext.current.applicationContext
    val appContainer = (appContext as? AlMamoApp)?.container
    val resolvedModelDirProvider: () -> File? = modelDirProvider ?: {
        appContainer?.localAiModelManager?.getActiveVoskModelDirectory()
    }
    val resolvedModelNameProvider: () -> String = modelNameProvider ?: {
        appContainer?.localAiModelManager?.getActiveVoiceModelSpec()?.nameAr.orEmpty()
    }
    val ext = AlMamoColors.current
    val primaryCurrency = CurrencyCode.fromString(state.settings.primaryCurrency)
    val controller = remember {
        OfflineSpeechController(
            appContext = appContext,
            modelDirProvider = resolvedModelDirProvider,
            modelNameProvider = resolvedModelNameProvider
        )
    }

    val status by controller.status.collectAsState()
    val transcript by controller.transcript.collectAsState()
    val amplitude by controller.amplitude.collectAsState()
    val engineLabel by controller.activeEngineLabel.collectAsState()
    val hasOfflineVoskInstalled = remember(appContainer, activeSpeechEngineLabel) {
        resolvedModelDirProvider() != null
    }
    var dialectTag by remember { mutableStateOf("ar-SY") }
    var wasListeningForSpeech by remember { mutableStateOf(false) }
    var autoExecutedTranscript by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose { controller.destroyRecognizer() }
    }

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            wasListeningForSpeech = true
            controller.startListening(dialectTag)
        } else {
            controller.setManualTranscript(transcript)
        }
    }

    LaunchedEffect(Unit) {
        val granted = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            wasListeningForSpeech = true
            controller.startListening(dialectTag)
        } else {
            permLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val parsedAction = remember(
        voiceContext,
        transcript,
        state.products,
        state.categories,
        state.customers,
        state.suppliers,
        primaryCurrency
    ) {
        if (transcript.isBlank()) null
        else ArabicHardwareVoiceParser.parse(
            context = voiceContext,
            rawTranscript = transcript,
            products = state.products,
            categories = state.categories,
            customers = state.customers,
            suppliers = state.suppliers,
            defaultCurrency = primaryCurrency
        )
    }

    LaunchedEffect(status, transcript, parsedAction, autoExecuteEnabled) {
        if (status is VoiceCaptureStatus.Listening) {
            wasListeningForSpeech = true
        } else if (
            autoExecuteEnabled &&
            wasListeningForSpeech &&
            status is VoiceCaptureStatus.Reviewing &&
            transcript.isNotBlank() &&
            parsedAction != null &&
            parsedAction.warnings.isEmpty() &&
            autoExecutedTranscript != transcript
        ) {
            autoExecutedTranscript = transcript
            wasListeningForSpeech = false
            controller.destroyRecognizer()
            onConfirmAction(parsedAction)
        }
    }

    Dialog(
        onDismissRequest = {
            controller.destroyRecognizer()
            onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            border = BorderStroke(1.dp, ext.cardBorder),
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 540.dp)
        ) {
            Column(
                modifier = Modifier
                    .padding(18.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header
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
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.GraphicEq,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        Column {
                            Text(
                                text = voiceContext.titleAr,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = activeSpeechEngineLabel.ifBlank {
                                    if (hasOfflineVoskInstalled) engineLabel else "محرك صوت النظام • NLU محلي 100%"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (hasOfflineVoskInstalled) ext.profit else ext.warning
                            )
                        }
                    }
                    IconButton(onClick = {
                        controller.destroyRecognizer()
                        onDismiss()
                    }) {
                        Icon(Icons.Default.Close, contentDescription = "إغلاق")
                    }
                }

                // Engine / Auto-execute badges + Models shortcut
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (hasOfflineVoskInstalled) ext.profitContainer else ext.warningContainer,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = if (hasOfflineVoskInstalled) {
                                "Vosk أوفلاين نشط الدائم"
                            } else {
                                "لا يوجد نموذج صوتي أوفلاين — يُنصح بتحميل نموذج"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (hasOfflineVoskInstalled) ext.onProfitContainer else ext.onWarningContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                    if (autoExecuteEnabled) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.testTag("voice_auto_exec_badge")
                        ) {
                            Text(
                                text = "تنفيذ فوري + تراجع",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                if (onOpenModelManager != null) {
                    OutlinedButton(
                        onClick = {
                            controller.destroyRecognizer()
                            onOpenModelManager()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .testTag("voice_open_models_manager_btn")
                    ) {
                        Icon(Icons.Default.DownloadForOffline, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("إدارة وتحميل النماذج الصوتية الأوفلاين")
                    }
                }

                // Dialect toggle & example hint
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = dialectTag == "ar-SY",
                        onClick = { dialectTag = "ar-SY" },
                        label = { Text("لهجة سورية") }
                    )
                    FilterChip(
                        selected = dialectTag == "ar-SA",
                        onClick = { dialectTag = "ar-SA" },
                        label = { Text("عربية عامة") }
                    )
                }

                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = voiceContext.hintExamplesAr,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(10.dp)
                    )
                }

                // Live Audio Waveform Card
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (status is VoiceCaptureStatus.Listening) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        VoiceWaveformBars(
                            amplitude = if (status is VoiceCaptureStatus.Listening) amplitude else 0.08f,
                            active = status is VoiceCaptureStatus.Listening
                        )
                        Text(
                            text = when (val s = status) {
                                VoiceCaptureStatus.Idle -> "جاهز للاستماع الصوتي المحلي..."
                                VoiceCaptureStatus.Listening -> "جارٍ الاستماع... تحدّث بوضوح الآن"
                                VoiceCaptureStatus.Reviewing -> "راجع النص أو عدّله ثم اضغط تأكيد"
                                is VoiceCaptureStatus.Error -> s.messageAr
                            },
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (status is VoiceCaptureStatus.Error) ext.warning else MaterialTheme.colorScheme.onSurface
                        )
                        val errState = status as? VoiceCaptureStatus.Error
                        if (errState?.offlinePackHint == true && onOpenModelManager != null) {
                            FilledTonalButton(
                                onClick = {
                                    controller.destroyRecognizer()
                                    onOpenModelManager()
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("voice_error_download_model_btn")
                            ) {
                                Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("تحميل نموذج صوتي أوفلاين الآن")
                            }
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (status is VoiceCaptureStatus.Listening) {
                                Button(
                                    onClick = { controller.stopListening() },
                                    colors = ButtonDefaults.buttonColors(containerColor = ext.loss),
                                    modifier = Modifier.weight(1f).height(48.dp)
                                ) {
                                    Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("إيقاف وإنهاء")
                                }
                            } else {
                                FilledTonalButton(
                                    onClick = {
                                        val granted = ContextCompat.checkSelfPermission(
                                            appContext,
                                            Manifest.permission.RECORD_AUDIO
                                        ) == PackageManager.PERMISSION_GRANTED
                                        if (granted) {
                                            wasListeningForSpeech = true
                                            controller.startListening(dialectTag)
                                        } else {
                                            permLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        }
                                    },
                                    modifier = Modifier.weight(1f).height(48.dp)
                                ) {
                                    Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("إعادة التسجيل")
                                }
                            }
                        }
                    }
                }

                // Editable Transcript Field
                OutlinedTextField(
                    value = transcript,
                    onValueChange = {
                        wasListeningForSpeech = false
                        controller.setManualTranscript(it)
                    },
                    label = { Text("النص الملتقط أو المكتوب (يُفهم مباشرة)") },
                    placeholder = { Text("يظهر الكلام هنا تلقائياً أو اكتب مثل: أضف مفك براغي سعره 100 دولار بتصنيف العدد اليدوية") },
                    minLines = 2,
                    maxLines = 4,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("voice_transcript_input")
                )

                // Structured Parse Preview
                if (parsedAction != null) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (parsedAction.warnings.isEmpty()) ext.profitContainer else ext.warningContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (parsedAction.warnings.isEmpty()) Icons.Default.CheckCircle else Icons.Default.Info,
                                    contentDescription = null,
                                    tint = if (parsedAction.warnings.isEmpty()) ext.onProfitContainer else ext.onWarningContainer,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "المعاينة المستخرجة:",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (parsedAction.warnings.isEmpty()) ext.onProfitContainer else ext.onWarningContainer
                                )
                            }
                            Text(
                                text = parsedAction.summaryAr,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (parsedAction.warnings.isEmpty()) ext.onProfitContainer else ext.onWarningContainer
                            )
                            parsedAction.warnings.forEach { warn ->
                                Text(
                                    text = "• $warn",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ext.onWarningContainer
                                )
                            }
                        }
                    }
                }

                // Confirmation Buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            controller.destroyRecognizer()
                            onDismiss()
                        },
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Text("إلغاء")
                    }
                    Button(
                        onClick = {
                            val action = parsedAction ?: return@Button
                            controller.destroyRecognizer()
                            onConfirmAction(action)
                        },
                        enabled = parsedAction != null,
                        modifier = Modifier
                            .weight(1.3f)
                            .height(48.dp)
                            .testTag("voice_confirm_button")
                    ) {
                        Icon(Icons.Default.Done, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("تأكيد وتنفيذ")
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceWaveformBars(amplitude: Float, active: Boolean) {
    val weights = remember {
        listOf(0.35f, 0.55f, 0.8f, 0.95f, 0.65f, 1.0f, 0.85f, 0.6f, 0.9f, 0.7f, 0.45f, 0.3f)
    }
    Row(
        modifier = Modifier.height(42.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        weights.forEach { w ->
            val targetHeight = if (active) (10f + 30f * amplitude * w) else 8f
            val animatedHeight by animateFloatAsState(
                targetValue = targetHeight,
                animationSpec = tween(durationMillis = 110),
                label = "wave_bar"
            )
            Box(
                modifier = Modifier
                    .width(5.dp)
                    .height(animatedHeight.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(
                        if (active) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                    )
            )
        }
    }
}
