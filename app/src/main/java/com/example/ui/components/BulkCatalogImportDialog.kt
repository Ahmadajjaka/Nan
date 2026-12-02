package com.example.ui.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.imports.*
import com.example.ui.theme.*
import com.example.ui.viewmodel.StoreDataState

enum class ImportWizardStep {
    FILE_AND_OPTIONS,
    COLUMN_MAPPING,
    PREVIEW_AND_VALIDATION,
    COMMITTING,
    RESULT_REPORT
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BulkCatalogImportDialog(
    state: StoreDataState,
    isBusy: Boolean,
    parsedSpreadsheet: ParsedSpreadsheet?,
    preview: CatalogImportPreview?,
    report: CatalogImportReport?,
    onDownloadTemplate: (SpreadsheetFormat) -> Unit,
    onParseSpreadsheetUri: (Uri) -> Unit,
    onRebuildPreview: (
        mapping: Map<CatalogImportField, Int?>,
        mode: BulkImportMode
    ) -> Unit,
    onExecuteCommit: (
        mode: BulkImportMode,
        duplicatePolicy: DuplicateHandlingPolicy,
        allowQuantityUpdateOnPriceEdit: Boolean
    ) -> Unit,
    onExportErrorWorkbook: (List<CatalogImportRowPreview>, SpreadsheetFormat) -> Unit,
    onResetAndClose: () -> Unit
) {
    val ext = AlMamoColors.current
    var step by remember { mutableStateOf(ImportWizardStep.FILE_AND_OPTIONS) }
    var importMode by remember { mutableStateOf(BulkImportMode.ADD_NEW) }
    var duplicatePolicy by remember { mutableStateOf(DuplicateHandlingPolicy.SKIP) }
    var allowQuantityUpdate by remember { mutableStateOf(false) }
    var mapping by remember { mutableStateOf<Map<CatalogImportField, Int?>>(emptyMap()) }
    var fullReplacePhrase by remember { mutableStateOf("") }
    var previewFilter by remember { mutableStateOf<ImportRowValidationStatus?>(null) }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onParseSpreadsheetUri(uri)
        }
    }

    LaunchedEffect(parsedSpreadsheet) {
        if (parsedSpreadsheet != null) {
            mapping = CatalogBulkImportEngine.autoDetectColumnMapping(parsedSpreadsheet.headers)
            step = ImportWizardStep.COLUMN_MAPPING
        }
    }

    LaunchedEffect(preview) {
        if (preview != null && step == ImportWizardStep.COLUMN_MAPPING) {
            step = ImportWizardStep.PREVIEW_AND_VALIDATION
        }
    }

    LaunchedEffect(report) {
        if (report != null) {
            step = ImportWizardStep.RESULT_REPORT
        }
    }

    Dialog(
        onDismissRequest = { if (!isBusy) onResetAndClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            border = BorderStroke(1.dp, ext.cardBorder),
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .widthIn(max = 620.dp)
                .heightIn(max = 820.dp)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(ext.headerContainer)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.TableView, contentDescription = null, tint = ext.headerAccent)
                        Column {
                            Text(
                                text = "استيراد الكتالوج الجماعي (Excel / CSV)",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = ext.onHeaderContainer
                            )
                            Text(
                                text = when (step) {
                                    ImportWizardStep.FILE_AND_OPTIONS -> "الخطوة ١: اختيار الملف ووضع الاستيراد"
                                    ImportWizardStep.COLUMN_MAPPING -> "الخطوة ٢: مطابقة الأعمدة التلقائية واليدوية"
                                    ImportWizardStep.PREVIEW_AND_VALIDATION -> "الخطوة ٣: المعاينة وفحص الأخطاء والمكرر"
                                    ImportWizardStep.COMMITTING -> "الخطوة ٤: نسخ احتياطي وتنفيذ العملية بـ SQLite Transaction..."
                                    ImportWizardStep.RESULT_REPORT -> "تقرير نتائج الاستيراد النهائي"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = ext.onHeaderContainer.copy(alpha = 0.8f)
                            )
                        }
                    }
                    if (!isBusy) {
                        IconButton(onClick = onResetAndClose) {
                            Icon(Icons.Default.Close, contentDescription = "إغلاق", tint = ext.onHeaderContainer)
                        }
                    }
                }

                // Body
                when (step) {
                    ImportWizardStep.FILE_AND_OPTIONS -> {
                        Column(
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .verticalScroll(rememberScrollState())
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            // Official Template Downloads
                            ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        "تحميل القالب الرسمي لقاعدة بيانات الأصناف",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        "يحتوي على جميع الحقول الـ ١٢ المعتمدة وتصنيفات ELE / SAN / BLD / GEN ووحدات القياس الرسمية.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                        OutlinedButton(
                                            onClick = { onDownloadTemplate(SpreadsheetFormat.XLSX) },
                                            modifier = Modifier.weight(1f).height(48.dp).testTag("download_template_xlsx_btn")
                                        ) {
                                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("قالب Excel (.xlsx)")
                                        }
                                        OutlinedButton(
                                            onClick = { onDownloadTemplate(SpreadsheetFormat.CSV) },
                                            modifier = Modifier.weight(1f).height(48.dp).testTag("download_template_csv_btn")
                                        ) {
                                            Icon(Icons.Default.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("قالب CSV (UTF-8)")
                                        }
                                    }
                                }
                            }

                            // Import Mode Selector
                            Text("وضع الاستيراد", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            BulkImportMode.entries.forEach { mode ->
                                val selected = importMode == mode
                                Surface(
                                    onClick = { importMode = mode },
                                    shape = RoundedCornerShape(14.dp),
                                    color = when {
                                        selected && mode == BulkImportMode.FULL_REPLACE -> ext.lossContainer
                                        selected -> MaterialTheme.colorScheme.primaryContainer
                                        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                                    },
                                    border = BorderStroke(
                                        1.dp,
                                        if (selected) {
                                            if (mode == BulkImportMode.FULL_REPLACE) ext.loss else MaterialTheme.colorScheme.primary
                                        } else ext.cardBorder
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        RadioButton(selected = selected, onClick = { importMode = mode })
                                        Column(Modifier.weight(1f)) {
                                            Text(mode.labelAr, fontWeight = FontWeight.Bold)
                                            Text(
                                                mode.descriptionAr,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }

                            // Duplicate Policy
                            Text("معالجة الأصناف المكررة (SKU / باركود)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(DuplicateHandlingPolicy.entries) { policy ->
                                    FilterChip(
                                        selected = duplicatePolicy == policy,
                                        onClick = { duplicatePolicy = policy },
                                        label = { Text(policy.labelAr) }
                                    )
                                }
                            }

                            // Stock Protection Toggle
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = ext.warningContainer.copy(alpha = 0.55f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text("تحديث الكميات عند تعديل الأسعار", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                                        Text(
                                            "مغلق افتراضياً لحماية أرصدة المخزون الفعلية أثناء تحديث الأسعار.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = allowQuantityUpdate,
                                        onCheckedChange = { allowQuantityUpdate = it }
                                    )
                                }
                            }

                            if (isBusy) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(24.dp))
                                    Spacer(Modifier.width(10.dp))
                                    Text("جارٍ قراءة الملف دون تجميد الواجهة...")
                                }
                            }

                            Button(
                                onClick = {
                                    filePicker.launch(
                                        arrayOf(
                                            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                            "text/csv",
                                            "text/comma-separated-values",
                                            "text/plain",
                                            "*/*"
                                        )
                                    )
                                },
                                enabled = !isBusy,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                                    .testTag("pick_import_file_btn")
                            ) {
                                Icon(Icons.Default.UploadFile, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("اختيار ملف Excel (.xlsx) أو CSV (UTF-8)", fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    ImportWizardStep.COLUMN_MAPPING -> {
                        val sheet = parsedSpreadsheet
                        Column(
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .verticalScroll(rememberScrollState())
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "تمت قراءة ${sheet?.rows?.size ?: 0} صف (${sheet?.format?.labelAr ?: ""}). تأكد من تطابق الأعمدة قبل المعاينة:",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            CatalogImportField.entries.forEach { field ->
                                var expanded by remember { mutableStateOf(false) }
                                val selectedIdx = mapping[field]
                                val selectedLabel = if (selectedIdx != null && sheet != null && selectedIdx in sheet.headers.indices) {
                                    "${sheet.headers[selectedIdx]} (عمود ${selectedIdx + 1})"
                                } else {
                                    "غير مرتبط"
                                }
                                ExposedDropdownMenuBox(
                                    expanded = expanded,
                                    onExpandedChange = { expanded = !expanded }
                                ) {
                                    OutlinedTextField(
                                        value = selectedLabel,
                                        onValueChange = {},
                                        readOnly = true,
                                        label = { Text(field.labelAr) },
                                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                                        modifier = Modifier.menuAnchor().fillMaxWidth()
                                    )
                                    ExposedDropdownMenu(
                                        expanded = expanded,
                                        onDismissRequest = { expanded = false }
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("غير مرتبط") },
                                            onClick = {
                                                mapping = mapping.toMutableMap().apply { put(field, null) }
                                                expanded = false
                                            }
                                        )
                                        sheet?.headers?.forEachIndexed { idx, h ->
                                            DropdownMenuItem(
                                                text = { Text("${h.ifBlank { "عمود ${idx + 1}" }} (#${idx + 1})") },
                                                onClick = {
                                                    mapping = mapping.toMutableMap().apply { put(field, idx) }
                                                    expanded = false
                                                }
                                            )
                                        }
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { step = ImportWizardStep.FILE_AND_OPTIONS },
                                    modifier = Modifier.weight(1f).height(48.dp)
                                ) { Text("السابق") }
                                Button(
                                    onClick = { onRebuildPreview(mapping, importMode) },
                                    enabled = mapping[CatalogImportField.NAME] != null && !isBusy,
                                    modifier = Modifier.weight(1.3f).height(48.dp).testTag("preview_import_btn")
                                ) {
                                    Text("معاينة وفحص البيانات")
                                }
                            }
                        }
                    }

                    ImportWizardStep.PREVIEW_AND_VALIDATION -> {
                        val pv = preview
                        Column(
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (pv != null) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    PreviewKpiPill("صحيح", pv.validNewCount, ext.profitContainer, ext.onProfitContainer, Modifier.weight(1f))
                                    PreviewKpiPill("مكرر", pv.duplicateCount, ext.warningContainer, ext.onWarningContainer, Modifier.weight(1f))
                                    PreviewKpiPill("أخطاء", pv.errorCount, ext.lossContainer, ext.onLossContainer, Modifier.weight(1f))
                                }

                                if (pv.unmappedCategoriesToCreate.isNotEmpty()) {
                                    Text(
                                        "سيتم إنشاء تصنيفات جديدة: ${pv.unmappedCategoriesToCreate.joinToString("، ")}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }

                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    item {
                                        FilterChip(
                                            selected = previewFilter == null,
                                            onClick = { previewFilter = null },
                                            label = { Text("الكل (${pv.rows.size})") }
                                        )
                                    }
                                    ImportRowValidationStatus.entries.forEach { st ->
                                        item {
                                            FilterChip(
                                                selected = previewFilter == st,
                                                onClick = { previewFilter = st },
                                                label = { Text(st.labelAr) }
                                            )
                                        }
                                    }
                                }

                                val shownRows = remember(pv.rows, previewFilter) {
                                    pv.rows.filter { previewFilter == null || it.status == previewFilter }.take(250)
                                }

                                LazyColumn(
                                    modifier = Modifier.weight(1f).heightIn(max = 300.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    items(shownRows, key = { it.rowNumber }) { row ->
                                        val rowColor = when (row.status) {
                                            ImportRowValidationStatus.VALID_NEW -> ext.profitContainer.copy(alpha = 0.45f)
                                            ImportRowValidationStatus.DUPLICATE -> ext.warningContainer.copy(alpha = 0.55f)
                                            ImportRowValidationStatus.ERROR -> ext.lossContainer.copy(alpha = 0.55f)
                                        }
                                        Surface(shape = RoundedCornerShape(12.dp), color = rowColor, modifier = Modifier.fillMaxWidth()) {
                                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                    Text(
                                                        "صف ${row.rowNumber}: ${row.name.ifBlank { "(بدون اسم)" }}",
                                                        fontWeight = FontWeight.Bold,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        modifier = Modifier.weight(1f)
                                                    )
                                                    Text(row.status.labelAr, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                                }
                                                Text(
                                                    "SKU: ${row.sku.ifBlank { "—" }} • ${row.resolvedCategoryName} • ${row.normalizedUnit} • شراء ${row.purchasePrice ?: "—"} • مفرق ${row.retailPrice ?: "—"}",
                                                    style = MaterialTheme.typography.labelSmall
                                                )
                                                if (row.duplicateMatchReason.isNotBlank()) {
                                                    Text("سبب التكرار: ${row.duplicateMatchReason}", style = MaterialTheme.typography.labelSmall, color = ext.onWarningContainer)
                                                }
                                                if (row.errorReasons.isNotEmpty()) {
                                                    Text("الأخطاء: ${row.errorReasons.joinToString(" | ")}", style = MaterialTheme.typography.labelSmall, color = ext.onLossContainer)
                                                }
                                            }
                                        }
                                    }
                                }

                                if (importMode == BulkImportMode.FULL_REPLACE) {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = ext.lossContainer,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(
                                                "تحذير الاستبدال الكامل: سيتم أخذ نسخة احتياطية تلقائية لقاعدة SQLite أولاً ثم استبدال الكتالوج الحالي (${state.products.size} صنف). للتأكيد اكتب عبارة: استبدال الكتالوج",
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.Bold,
                                                color = ext.onLossContainer
                                            )
                                            OutlinedTextField(
                                                value = fullReplacePhrase,
                                                onValueChange = { fullReplacePhrase = it },
                                                placeholder = { Text("اكتب: استبدال الكتالوج") },
                                                singleLine = true,
                                                modifier = Modifier.fillMaxWidth().testTag("full_replace_confirm_input")
                                            )
                                        }
                                    }
                                }

                                val canCommit = (importMode != BulkImportMode.FULL_REPLACE || fullReplacePhrase.trim() == "استبدال الكتالوج")
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = { step = ImportWizardStep.COLUMN_MAPPING },
                                        enabled = !isBusy,
                                        modifier = Modifier.weight(1f).height(48.dp)
                                    ) { Text("تعديل الأعمدة") }
                                    Button(
                                        onClick = {
                                            step = ImportWizardStep.COMMITTING
                                            onExecuteCommit(importMode, duplicatePolicy, allowQuantityUpdate)
                                        },
                                        enabled = canCommit && !isBusy,
                                        modifier = Modifier.weight(1.4f).height(48.dp).testTag("execute_bulk_import_btn")
                                    ) {
                                        Icon(Icons.Default.SaveAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("نسخ احتياطي وتنفيذ الحفظ")
                                    }
                                }
                            }
                        }
                    }

                    ImportWizardStep.COMMITTING -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            CircularProgressIndicator()
                            Text(
                                "جارٍ إنشاء نسخة أمان SQLite وتنفيذ الحفظ ضمن معاملة واحدة...",
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }

                    ImportWizardStep.RESULT_REPORT -> {
                        val rep = report
                        Column(
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .verticalScroll(rememberScrollState())
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            if (rep != null) {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = ext.profitContainer,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(
                                            "اكتمل الاستيراد الجماعي في ${rep.durationMs} مللي ثانية",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = ext.onProfitContainer
                                        )
                                        Text("تمت الإضافة: ${rep.addedCount}", color = ext.onProfitContainer)
                                        Text("تم التحديث: ${rep.updatedCount}", color = ext.onProfitContainer)
                                        Text("تم التجاوز: ${rep.skippedCount}", color = ext.onProfitContainer)
                                        Text("سجلات فاشلة: ${rep.failedCount}", color = if (rep.failedCount > 0) ext.loss else ext.onProfitContainer, fontWeight = FontWeight.Bold)
                                        if (rep.safetyBackupFileName.isNotBlank()) {
                                            Text(
                                                "النسخة الاحتياطية المسبقة: ${rep.safetyBackupFileName}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = ext.onProfitContainer
                                            )
                                        }
                                    }
                                }

                                if (rep.errorRows.isNotEmpty()) {
                                    Text(
                                        "يتوفر ملف Excel أو CSV يحتوي على السجلات الخاطئة فقط لتصحيحها وإعادة استيرادها:",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                        OutlinedButton(
                                            onClick = { onExportErrorWorkbook(rep.errorRows, SpreadsheetFormat.XLSX) },
                                            modifier = Modifier.weight(1f).height(48.dp)
                                        ) {
                                            Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("ملف أخطاء Excel")
                                        }
                                        OutlinedButton(
                                            onClick = { onExportErrorWorkbook(rep.errorRows, SpreadsheetFormat.CSV) },
                                            modifier = Modifier.weight(1f).height(48.dp)
                                        ) {
                                            Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("ملف أخطاء CSV")
                                        }
                                    }
                                }
                            }

                            Button(
                                onClick = onResetAndClose,
                                modifier = Modifier.fillMaxWidth().height(48.dp)
                            ) {
                                Text("إغلاق وتحديث المخزون")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewKpiPill(
    label: String,
    count: Int,
    bg: androidx.compose.ui.graphics.Color,
    fg: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Surface(color = bg, shape = RoundedCornerShape(12.dp), modifier = modifier) {
        Column(Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(count.toString(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = fg)
            Text(label, style = MaterialTheme.typography.labelSmall, color = fg)
        }
    }
}
