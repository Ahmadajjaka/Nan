package com.example.ui.screens.more

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.theme.AlMamoColors
import com.example.voice.LocalAiModelSpec
import com.example.voice.ModelInstallState
import java.util.Locale

@Composable
fun LocalAiModelsScreen(
    catalog: List<LocalAiModelSpec>,
    installStates: Map<String, ModelInstallState>,
    activeVoiceModelId: String,
    availableStorageBytes: Long,
    autoExecuteVoiceEnabled: Boolean,
    onSetAutoExecuteVoice: (Boolean) -> Unit,
    onDownloadModel: (String) -> Unit,
    onCancelDownload: (String) -> Unit,
    onActivateModel: (String) -> Unit,
    onDeleteModel: (String) -> Unit,
    onImportLocalZip: (String, Uri) -> Unit,
    onRefreshModels: () -> Unit,
    onTestVoiceNow: () -> Unit
) {
    val ext = AlMamoColors.current
    var pendingImportModelId by remember { mutableStateOf<String?>(null) }
    var deleteConfirmModel by remember { mutableStateOf<LocalAiModelSpec?>(null) }

    val zipPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        val modelId = pendingImportModelId
        pendingImportModelId = null
        if (uri != null && modelId != null) {
            onImportLocalZip(modelId, uri)
        }
    }

    val activeSpeechSpec = catalog.firstOrNull {
        !it.isBuiltInAlwaysActive && it.id == activeVoiceModelId && installStates[it.id] is ModelInstallState.Ready
    } ?: catalog.firstOrNull {
        !it.isBuiltInAlwaysActive && installStates[it.id] is ModelInstallState.Ready
    }

    LaunchedEffect(Unit) {
        onRefreshModels()
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        // Active engine status & storage overview
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.2.dp, ext.cardBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("local_ai_status_card")
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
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
                                imageVector = Icons.Default.Psychology,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Column {
                                Text(
                                    text = "الذكاء الاصطناعي والنماذج الصوتية المحلية",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (activeSpeechSpec != null) {
                                        "الصوت الأوفلاين النشط: ${activeSpeechSpec.nameAr}"
                                    } else {
                                        "حمّل نموذجاً صوتياً أدناه لتلقي كلامك دون إنترنت"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (activeSpeechSpec != null) ext.profit else ext.warning,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        IconButton(
                            onClick = onRefreshModels,
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = "تحديث حالة النماذج")
                        }
                    }

                    HorizontalDivider(color = ext.cardBorder)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "المساحة التخزينية المتوفرة على الجهاز:",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = formatStorageBytes(availableStorageBytes),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "التنفيذ الفوري للأوامر الصوتية",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "إضافة الصنف أو تعديل السعر والتصنيف مباشرة في SQLite مع زر تراجع سريع.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = autoExecuteVoiceEnabled,
                            onCheckedChange = onSetAutoExecuteVoice,
                            modifier = Modifier.testTag("voice_auto_execute_switch")
                        )
                    }

                    Button(
                        onClick = onTestVoiceNow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("local_ai_test_voice_btn")
                    ) {
                        Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("جرّب المساعد الصوتي الفوري الآن", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Catalog models with recommendation, size, function description, and actions
        items(catalog, key = { it.id }) { spec ->
            val state = installStates[spec.id] ?: ModelInstallState.NotDownloaded
            val isActiveSpeech = !spec.isBuiltInAlwaysActive && activeSpeechSpec?.id == spec.id
            LocalAiModelCard(
                spec = spec,
                state = state,
                isActiveSpeech = isActiveSpeech,
                onDownload = { onDownloadModel(spec.id) },
                onCancel = { onCancelDownload(spec.id) },
                onActivate = { onActivateModel(spec.id) },
                onDelete = { deleteConfirmModel = spec },
                onImportZip = {
                    pendingImportModelId = spec.id
                    zipPicker.launch(arrayOf("application/zip", "application/x-zip-compressed", "*/*"))
                }
            )
        }

        item { Spacer(Modifier.height(12.dp)) }
    }

    deleteConfirmModel?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteConfirmModel = null },
            icon = { Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = ext.loss) },
            title = { Text("حذف النموذج المحلي", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "هل تريد حذف ملفات (${target.nameAr}) من مساحة التطبيق لتوفير ${target.sizeLabelAr}؟ يمكنك إعادة تحميله لاحقاً في أي وقت.",
                    style = MaterialTheme.typography.bodySmall
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteModel(target.id)
                        deleteConfirmModel = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ext.loss)
                ) {
                    Text("حذف النموذج")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmModel = null }) { Text("إلغاء") }
            }
        )
    }
}

@Composable
private fun LocalAiModelCard(
    spec: LocalAiModelSpec,
    state: ModelInstallState,
    isActiveSpeech: Boolean,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onActivate: () -> Unit,
    onDelete: () -> Unit,
    onImportZip: () -> Unit
) {
    val ext = AlMamoColors.current

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (isActiveSpeech || spec.recommendedTier) 1.5.dp else 1.dp,
            color = when {
                isActiveSpeech || spec.isBuiltInAlwaysActive -> ext.profit.copy(alpha = 0.65f)
                spec.recommendedTier -> MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                else -> ext.cardBorder
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("local_model_card_${spec.id}")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Top badges: Recommendation + Size
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (spec.recommendedTier) ext.profitContainer else MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        text = spec.recommendationBadgeAr,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (spec.recommendedTier) ext.onProfitContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Text(
                        text = "المساحة: ${spec.sizeLabelAr}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            // Title & Type
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = spec.nameAr,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "النوع: ${spec.typeAr}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold
                )
            }

            // Function description
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "الوظيفة: ${spec.functionDescriptionAr}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(10.dp)
                )
            }

            // Status / Progress / Actions
            when {
                spec.isBuiltInAlwaysActive -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Default.Verified, contentDescription = null, tint = ext.profit, modifier = Modifier.size(18.dp))
                        Text(
                            text = "محرك مدمج دائم — يعمل دائماً بدون تحميل أو إنترنت",
                            style = MaterialTheme.typography.labelMedium,
                            color = ext.profit,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                state is ModelInstallState.Downloading -> {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LinearProgressIndicator(
                            progress = { (state.percent / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "جارٍ التحميل: ${state.percent}% (${formatStorageBytes(state.bytesRead)} / ${formatStorageBytes(state.totalBytes)})",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            TextButton(
                                onClick = onCancel,
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Text("إلغاء", color = ext.loss)
                            }
                        }
                    }
                }
                state is ModelInstallState.Extracting -> {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text(
                            text = "جارٍ فك الضغط وتثبيت النموذج محلياً في التطبيق...",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                state is ModelInstallState.Ready -> {
                    Text(
                        text = if (isActiveSpeech) {
                            "مثبت ومفعّل حالياً على جهازك (${formatStorageBytes(state.sizeOnDiskBytes)})"
                        } else {
                            "مثبت ومحفوظ دائماً على جهازك (${formatStorageBytes(state.sizeOnDiskBytes)})"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = ext.profit,
                        fontWeight = FontWeight.Bold
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (isActiveSpeech) {
                            FilledTonalButton(
                                onClick = {},
                                enabled = false,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                            ) {
                                Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("نشط حالياً")
                            }
                        } else {
                            Button(
                                onClick = onActivate,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("model_activate_${spec.id}")
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("تفعيل النموذج")
                            }
                        }
                        OutlinedButton(
                            onClick = onDelete,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("model_delete_${spec.id}")
                        ) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "حذف النموذج", tint = ext.loss, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("حذف", color = ext.loss)
                        }
                    }
                }
                else -> {
                    if (state is ModelInstallState.Error) {
                        Surface(
                            color = ext.warningContainer,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = state.messageAr,
                                style = MaterialTheme.typography.bodySmall,
                                color = ext.onWarningContainer,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onDownload,
                            modifier = Modifier
                                .weight(1.2f)
                                .height(48.dp)
                                .testTag("model_download_${spec.id}")
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("تحميل (${spec.sizeLabelAr})", fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = onImportZip,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("model_import_${spec.id}")
                        ) {
                            Icon(Icons.Default.FolderZip, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("استيراد ZIP")
                        }
                    }
                }
            }
        }
    }
}

private fun formatStorageBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val gb = bytes / (1024.0 * 1024.0 * 1024.0)
    return if (gb >= 1.0) {
        String.format(Locale.US, "%.2f GB", gb)
    } else {
        val mb = (bytes / (1024.0 * 1024.0)).coerceAtLeast(0.1)
        String.format(Locale.US, "%.1f MB", mb)
    }
}
