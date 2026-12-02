package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DataObject
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.CurrencyUtils
import com.example.domain.model.NumeralStyle
import com.example.ui.theme.AlMamoColors
import com.example.ui.theme.LossCrimson
import com.example.ui.theme.ProfitEmerald
import com.example.utils.JsonBackupPreview
import com.example.utils.JsonImportMode

@Composable
fun JsonDatabaseBackupCard(
    isAdmin: Boolean,
    isBusy: Boolean,
    onExportJsonClick: () -> Unit,
    onImportJsonClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = AlMamoColors.current
    ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.DataObject,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "نسخ واستيراد قاعدة البيانات (JSON)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                ) {
                    Text(
                        text = "JSON v2",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Text(
                text = "تصدير كامل جداول المتجر (الأصناف، الفواتير، الزبائن، الموردين، الديون، المصاريف، السحوبات، رأس المال، والصندوق) في ملف JSON قابل للقراءة والنقل، مع معاينة قبل الاستيراد وخيار الدمج أو الاستبدال مع نسخة أمان تلقائية.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onExportJsonClick,
                    enabled = isAdmin && !isBusy,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("export_json_database_button")
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("حفظ JSON", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }

                OutlinedButton(
                    onClick = onImportJsonClick,
                    enabled = isAdmin && !isBusy,
                    border = BorderStroke(1.dp, ext.cardBorder),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("import_json_database_button")
                ) {
                    Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("استيراد JSON", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            if (!isAdmin) {
                Text(
                    text = "تصدير واستيراد ملفات قاعدة البيانات متاح لحساب المدير فقط.",
                    style = MaterialTheme.typography.labelSmall,
                    color = LossCrimson
                )
            }
        }
    }
}

@Composable
fun JsonImportPreviewDialog(
    preview: JsonBackupPreview,
    numeralStyle: NumeralStyle,
    isBusy: Boolean,
    onConfirmImport: (JsonImportMode) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedMode by remember(preview.fileName) { mutableStateOf(JsonImportMode.MERGE_UPSERT) }
    val ext = AlMamoColors.current

    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        icon = {
            Icon(
                imageVector = Icons.Default.DataObject,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                text = "معاينة استيراد قاعدة البيانات (JSON)",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, ext.cardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        JsonPreviewRow("الملف", preview.fileName)
                        JsonPreviewRow("المتجر", preview.storeName.ifBlank { "متجر خردوات المامو" })
                        JsonPreviewRow("تاريخ التصدير", CurrencyUtils.formatDateTime(preview.exportedAt, numeralStyle))
                        JsonPreviewRow("إجمالي السجلات", "${preview.totalRecords} سجل (JSON v${preview.version})")
                        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                        JsonPreviewRow("الأصناف / الفئات", "${preview.productCount} صنف • ${preview.categoryCount} فئة")
                        JsonPreviewRow("الفواتير / الدفعات", "${preview.invoiceCount} فاتورة • ${preview.paymentCount} دفعة")
                        JsonPreviewRow("الزبائن / الموردون", "${preview.customerCount} زبون • ${preview.supplierCount} مورّد")
                        JsonPreviewRow("الديون / المصاريف", "${preview.debtCount} دين • ${preview.expenseCount} مصروف/سحب")
                        JsonPreviewRow("رأس المال / الصندوق", "${preview.capitalCount} رأس مال • ${preview.cashMovementCount} حركة صندوق")
                    }
                }

                Text(
                    text = "اختر طريقة الاستيراد:",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )

                ImportModeOptionCard(
                    selected = selectedMode == JsonImportMode.MERGE_UPSERT,
                    title = "دمج وتحديث السجلات (افتراضي وموصى به)",
                    subtitle = "يضيف السجلات الجديدة ويحدّث المطابقة دون حذف سجلاتك الحالية.",
                    onClick = { selectedMode = JsonImportMode.MERGE_UPSERT },
                    modifier = Modifier.testTag("json_import_mode_merge")
                )

                ImportModeOptionCard(
                    selected = selectedMode == JsonImportMode.FULL_REPLACE,
                    title = "استبدال كامل لقاعدة البيانات",
                    subtitle = "يمسح الجداول الحالية ويستبدلها بالكامل بمحتوى ملف JSON.",
                    accentWarning = true,
                    onClick = { selectedMode = JsonImportMode.FULL_REPLACE },
                    modifier = Modifier.testTag("json_import_mode_replace")
                )

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = ProfitEmerald.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, ProfitEmerald.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.VerifiedUser,
                            contentDescription = null,
                            tint = ProfitEmerald,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "حماية تلقائية: سيتم إنشاء نسخة أمان لقاعدة البيانات الحالية قبل تنفيذ أي استيراد.",
                            style = MaterialTheme.typography.labelSmall,
                            color = ProfitEmerald,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirmImport(selectedMode) },
                enabled = !isBusy,
                colors = if (selectedMode == JsonImportMode.FULL_REPLACE) {
                    ButtonDefaults.buttonColors(containerColor = LossCrimson)
                } else {
                    ButtonDefaults.buttonColors()
                },
                modifier = Modifier
                    .height(48.dp)
                    .testTag("confirm_json_import_button")
            ) {
                if (isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    text = if (selectedMode == JsonImportMode.FULL_REPLACE) "تنفيذ الاستبدال الكامل" else "تأكيد الدمج والاستيراد",
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isBusy,
                modifier = Modifier.height(48.dp)
            ) {
                Text("إلغاء")
            }
        }
    )
}

@Composable
private fun JsonPreviewRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun ImportModeOptionCard(
    selected: Boolean,
    title: String,
    subtitle: String,
    accentWarning: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val borderColor = when {
        selected && accentWarning -> LossCrimson
        selected -> MaterialTheme.colorScheme.primary
        else -> AlMamoColors.current.cardBorder
    }
    val bgColor = when {
        selected && accentWarning -> LossCrimson.copy(alpha = 0.08f)
        selected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        else -> MaterialTheme.colorScheme.surface
    }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = bgColor,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor),
        modifier = modifier
            .fillMaxWidth()
            .clickable { onClick() }
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            RadioButton(selected = selected, onClick = onClick)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold,
                    color = if (selected && accentWarning) LossCrimson else MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
