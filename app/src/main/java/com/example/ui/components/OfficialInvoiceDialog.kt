package com.example.ui.components

import android.graphics.Paint as AndroidPaint
import android.graphics.Path as AndroidPath
import android.graphics.RectF as AndroidRectF
import android.graphics.Typeface
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.data.local.InvoiceEntity
import com.example.data.local.InvoiceItemEntity
import com.example.data.local.StoreSettingsEntity
import com.example.domain.model.CurrencyCode
import com.example.domain.model.CurrencyUtils
import com.example.domain.model.InvoiceType
import com.example.domain.model.NumeralStyle
import com.example.domain.model.PaymentMethod
import com.example.ui.theme.*
import com.example.utils.ArabicNumberToWords
import com.example.utils.InvoiceManualPrintOptions
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun OfficialInvoicePreviewDialog(
    invoice: InvoiceEntity,
    items: List<InvoiceItemEntity>,
    settings: StoreSettingsEntity,
    partyPhone: String = "",
    partyAddress: String = "",
    canDelete: Boolean = false,
    onPrint: (InvoiceManualPrintOptions) -> Unit,
    onSharePdf: (InvoiceManualPrintOptions) -> Unit,
    onCancelInvoice: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    var zoomed by remember { mutableStateOf(false) }
    var showManualOptions by remember { mutableStateOf(false) }
    var manualOptions by remember { mutableStateOf(InvoiceManualPrintOptions()) }
    val vScroll = rememberScrollState()
    val hScroll = rememberScrollState()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 16.dp)
                .widthIn(max = 720.dp)
                .heightIn(max = 840.dp),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Top action header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(InvoiceNavy)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ReceiptLong,
                            contentDescription = null,
                            tint = InvoiceGoldOnNavy,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "فاتورة #${invoice.invoiceNumber}",
                            color = Color.White,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { zoomed = !zoomed },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("official_invoice_zoom_button")
                        ) {
                            Icon(
                                imageVector = if (zoomed) Icons.Default.ZoomOut else Icons.Default.ZoomIn,
                                contentDescription = if (zoomed) "تصغير" else "تكبير",
                                tint = Color.White
                            )
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("close_invoice_preview_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "إغلاق",
                                tint = Color.White
                            )
                        }
                    }
                }

                // Scrollable Paper Canvas
                Box(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .verticalScroll(vScroll)
                        .horizontalScroll(hScroll)
                        .padding(8.dp),
                    contentAlignment = Alignment.TopCenter
                ) {
                    val sheetModifier = if (zoomed) {
                        Modifier.width(560.dp)
                    } else {
                        Modifier.fillMaxWidth()
                    }
                    OfficialInvoiceSheet(
                        invoice = invoice,
                        items = items,
                        settings = settings,
                        partyPhone = partyPhone,
                        partyAddress = partyAddress,
                        manualOptions = manualOptions,
                        modifier = sheetModifier
                    )
                }

                // Bottom Manual Fields + Print / Share / Cancel Bar
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 3.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            onClick = { showManualOptions = !showManualOptions },
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("invoice_manual_options_toggle")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.EditNote,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "إدراج يدوي قبل الطباعة (اسم البائع وخانات التوقيع)",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Icon(
                                    imageVector = if (showManualOptions) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                    contentDescription = if (showManualOptions) "إخفاء" else "إظهار"
                                )
                            }
                        }

                        if (showManualOptions) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 220.dp)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                OutlinedTextField(
                                    value = manualOptions.manualSellerName,
                                    onValueChange = { manualOptions = manualOptions.copy(manualSellerName = it) },
                                    label = { Text("اسم البائع اليدوي (اختياري)") },
                                    placeholder = { Text("اتركه فارغاً لعدم طباعة اسم البائع") },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("invoice_manual_seller_input")
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "إظهار فراغ التوقيع اليدوي بالقلم",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Switch(
                                        checked = manualOptions.showSignatureBoxes,
                                        onCheckedChange = { manualOptions = manualOptions.copy(showSignatureBoxes = it) },
                                        modifier = Modifier.testTag("invoice_show_signature_boxes_switch")
                                    )
                                }
                                if (manualOptions.showSignatureBoxes) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedTextField(
                                            value = manualOptions.manualSellerSignatureLabel,
                                            onValueChange = { manualOptions = manualOptions.copy(manualSellerSignatureLabel = it) },
                                            label = { Text("تسمية خانة البائع (اختياري)") },
                                            singleLine = true,
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("invoice_manual_seller_sig_input")
                                        )
                                        OutlinedTextField(
                                            value = manualOptions.manualBuyerSignatureLabel,
                                            onValueChange = { manualOptions = manualOptions.copy(manualBuyerSignatureLabel = it) },
                                            label = { Text("تسمية خانة الطرف الآخر (اختياري)") },
                                            singleLine = true,
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("invoice_manual_buyer_sig_input")
                                        )
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { onPrint(manualOptions) },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("official_invoice_print_button")
                            ) {
                                Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("طباعة", fontWeight = FontWeight.Bold)
                            }
                            Button(
                                onClick = { onSharePdf(manualOptions) },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("official_invoice_share_pdf_button")
                            ) {
                                Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("PDF / مشاركة", fontWeight = FontWeight.Bold)
                            }
                        }
                        if (canDelete && onCancelInvoice != null && invoice.status != "CANCELLED") {
                            TextButton(
                                onClick = onCancelInvoice,
                                modifier = Modifier
                                    .align(Alignment.End)
                                    .heightIn(min = 48.dp)
                                    .testTag("official_invoice_cancel_button")
                            ) {
                                Icon(Icons.Default.Cancel, contentDescription = null, tint = LossCrimson, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("إلغاء الفاتورة وعكس المخزون", color = LossCrimson, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun OfficialInvoiceSheet(
    invoice: InvoiceEntity,
    items: List<InvoiceItemEntity>,
    settings: StoreSettingsEntity,
    partyPhone: String = "",
    partyAddress: String = "",
    manualOptions: InvoiceManualPrintOptions = InvoiceManualPrintOptions(),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val cairoTypeface = remember(context) {
        runCatching { ResourcesCompat.getFont(context, R.font.cairo) }.getOrNull() ?: Typeface.DEFAULT
    }

    val invType = InvoiceType.fromString(invoice.invoiceType)
    val payMethod = PaymentMethod.fromString(invoice.paymentMethod)
    val invCurrency = CurrencyCode.fromString(invoice.currency)
    val numeralStyle = NumeralStyle.fromString(settings.numeralStyle)
    val rate = invoice.exchangeRateSnapshot

    val storeName = settings.storeName.ifBlank { "متجر خردوات المامو" }
    val ownerName = settings.ownerName.ifBlank { "أحمد نوار المامو" }
    val storeAddress = settings.address.ifBlank { "حلب - الميسر - مقابل شارع السلطان" }
    val footerMsg = settings.receiptFooter.ifBlank { "نشْكركم على ثقتكم ب$storeName" }

    val subtotalDisp = CurrencyUtils.fromUsd(invoice.subtotalUsd, invCurrency, rate)
    val totalDisp = CurrencyUtils.fromUsd(invoice.totalUsd, invCurrency, rate)
    val paidDisp = CurrencyUtils.fromUsd(invoice.paidUsd, invCurrency, rate)
    val remDisp = CurrencyUtils.fromUsd(invoice.remainingUsd, invCurrency, rate)

    val dateStr = ArabicNumberToWords.formatInvoiceDate(invoice.createdAt)
    val timeStr = ArabicNumberToWords.formatInvoiceTimeAr(invoice.createdAt)
    val displayDate = if (numeralStyle == NumeralStyle.ARABIC) CurrencyUtils.toArabicDigits(dateStr) else dateStr
    val displayTime = if (numeralStyle == NumeralStyle.ARABIC) CurrencyUtils.toArabicDigits(timeStr) else timeStr

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = RoundedCornerShape(4.dp),
            color = InvoicePaperBg,
            shadowElevation = 4.dp,
            border = BorderStroke(1.dp, InvoiceSlatePill)
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                // Subtle center watermark behind sheet
                Canvas(
                    modifier = Modifier
                        .matchParentSize()
                ) {
                    val wmScale = (size.width / 420f).coerceIn(0.75f, 1.3f)
                    val cx = size.width / 2f
                    val cy = size.height * 0.56f
                    // Faint watermark house roof
                    val roof = Path().apply {
                        moveTo(cx - 58f * wmScale, cy)
                        lineTo(cx, cy - 38f * wmScale)
                        lineTo(cx + 58f * wmScale, cy)
                        lineTo(cx + 46f * wmScale, cy + 6f * wmScale)
                        lineTo(cx, cy - 25f * wmScale)
                        lineTo(cx - 46f * wmScale, cy + 6f * wmScale)
                        close()
                    }
                    drawPath(roof, color = InvoiceNavy.copy(alpha = 0.045f))
                }

                Column(modifier = Modifier.fillMaxWidth()) {
                    // 1. Top Branded Header + Sweeping Navy/Gold Wave Ribbon
                    Box(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 22.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Right side (in RTL): Store Title, Owner, Address Pill
                            Column(
                                modifier = Modifier.weight(1f),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = storeName,
                                    color = InvoiceNavy,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    textAlign = TextAlign.Center
                                )
                                if (manualOptions.manualSellerName.isNotBlank()) {
                                    Text(
                                        text = "البائع: ${manualOptions.manualSellerName.trim()}",
                                        color = InvoiceGoldText,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        textAlign = TextAlign.Center
                                    )
                                }
                                Spacer(Modifier.height(2.dp))
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(InvoiceNavy)
                                        .padding(horizontal = 12.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = if (settings.phone.isNotBlank()) "$storeAddress • ${settings.phone}" else storeAddress,
                                        color = Color.White,
                                        fontSize = 8.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }

                            Spacer(Modifier.width(8.dp))

                            // Left side (in RTL): MAMO House + Crossed Tools Emblem
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.width(88.dp)
                            ) {
                                MamoHouseToolsEmblem(modifier = Modifier.size(width = 76.dp, height = 44.dp))
                                Text(
                                    text = "MAMO",
                                    color = InvoiceNavy,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 1.5.sp
                                )
                            }
                        }

                        // Sweeping Navy & Gold Waves along bottom of Header
                        Canvas(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(26.dp)
                        ) {
                            val w = size.width
                            val h = size.height
                            val goldWave = Path().apply {
                                moveTo(0f, h * 0.15f)
                                cubicTo(w * 0.2f, h * 0.52f, w * 0.45f, h * 0.72f, w * 0.68f, h * 0.46f)
                                cubicTo(w * 0.85f, h * 0.25f, w * 0.94f, h * 0.18f, w, h * 0.28f)
                                lineTo(w, h * 0.48f)
                                cubicTo(w * 0.88f, h * 0.38f, w * 0.76f, h * 0.56f, w * 0.64f, h * 0.66f)
                                cubicTo(w * 0.42f, h * 0.84f, w * 0.16f, h * 0.64f, 0f, h * 0.34f)
                                close()
                            }
                            drawPath(goldWave, InvoiceGold)

                            val navyWave = Path().apply {
                                moveTo(0f, h * 0.36f)
                                cubicTo(w * 0.24f, h * 0.70f, w * 0.48f, h * 0.82f, w * 0.72f, h * 0.60f)
                                cubicTo(w * 0.88f, h * 0.46f, w * 0.95f, h * 0.36f, w, h * 0.44f)
                                lineTo(w, h * 0.96f)
                                cubicTo(w * 0.86f, h * 0.74f, w * 0.68f, h * 0.92f, w * 0.46f, h * 0.92f)
                                cubicTo(w * 0.22f, h * 0.92f, w * 0.08f, h * 0.76f, 0f, h * 0.66f)
                                close()
                            }
                            drawPath(navyWave, InvoiceNavy)
                        }
                    }

                    // 2. Centered Ornate Invoice Type Pill ("فاتورة مبيعات") + Twin Gold Rules
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TwinGoldHorizontalRule(modifier = Modifier.weight(1f))
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 6.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(InvoiceNavy)
                                .border(1.3.dp, InvoiceGold, RoundedCornerShape(14.dp))
                                .padding(horizontal = 24.dp, vertical = 5.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = invType.labelAr,
                                color = Color.White,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                        TwinGoldHorizontalRule(modifier = Modifier.weight(1f))
                    }

                    Spacer(Modifier.height(6.dp))

                    // 3. Upper 2-Column Metadata (Right) & Buyer Card (Left)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        // Right Column: 5 Metadata Rows
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            InvoiceMetaPillRow(
                                icon = Icons.Default.Description,
                                label = "رقم الفاتورة:",
                                value = invoice.invoiceNumber
                            )
                            InvoiceMetaPillRow(
                                icon = Icons.Default.CalendarMonth,
                                label = "تاريخ الإصدار:",
                                value = displayDate
                            )
                            InvoiceMetaPillRow(
                                icon = Icons.Default.Schedule,
                                label = "وقت الإصدار:",
                                value = displayTime
                            )
                            InvoiceMetaCheckboxRow(
                                icon = Icons.Default.MonetizationOn,
                                label = "نوع الفاتورة:",
                                firstLabel = "نقدية",
                                firstChecked = payMethod == PaymentMethod.CASH,
                                secondLabel = if (payMethod == PaymentMethod.PARTIAL) "آجلة/جزئية" else "آجلة",
                                secondChecked = payMethod != PaymentMethod.CASH
                            )
                            InvoiceMetaCheckboxRow(
                                icon = Icons.Default.AttachMoney,
                                label = "العملة:",
                                firstLabel = "SYP",
                                firstChecked = invCurrency == CurrencyCode.SYP,
                                secondLabel = "USD",
                                secondChecked = invCurrency == CurrencyCode.USD
                            )
                        }

                        // Left Column: Buyer / Supplier Details Card
                        val isPurchase = invType == InvoiceType.PURCHASE || invType == InvoiceType.PURCHASE_RETURN
                        Column(
                            modifier = Modifier
                                .weight(1.06f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.White)
                                .border(1.2.dp, InvoiceNavy, RoundedCornerShape(8.dp))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(InvoiceNavy)
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Person,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(13.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = if (isPurchase) "بيانات المورّد" else "بيانات المشتري",
                                    color = Color.White,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Column(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 5.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                BuyerFieldRow(
                                    label = if (isPurchase) "اسم المورّد:" else "اسم المشتري:",
                                    value = invoice.partyName
                                )
                                BuyerFieldRow(
                                    label = "رقم الهاتف:",
                                    value = partyPhone.ifBlank { "—" }
                                )
                                BuyerFieldRow(
                                    label = "العنوان:",
                                    value = partyAddress.ifBlank { "—" }
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    // 4. 7-Column Items Table
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp)
                            .border(1.dp, InvoiceNavyBorder)
                    ) {
                        // Header Row
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(InvoiceNavy)
                                .height(IntrinsicSize.Min),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TableHeaderCell("الرقم التسلسلي", Modifier.weight(0.11f))
                            VerticalCellDivider(color = Color.White.copy(alpha = 0.35f))
                            TableHeaderCell("اسم المادة", Modifier.weight(0.26f))
                            VerticalCellDivider(color = Color.White.copy(alpha = 0.35f))
                            TableHeaderCell("الوحدة", Modifier.weight(0.11f))
                            VerticalCellDivider(color = Color.White.copy(alpha = 0.35f))
                            TableHeaderCell("الكمية", Modifier.weight(0.09f))
                            VerticalCellDivider(color = Color.White.copy(alpha = 0.35f))
                            TableHeaderCell("سعر الوحدة", Modifier.weight(0.14f))
                            VerticalCellDivider(color = Color.White.copy(alpha = 0.35f))
                            TableHeaderCell("الخصم", Modifier.weight(0.13f))
                            VerticalCellDivider(color = Color.White.copy(alpha = 0.35f))
                            TableHeaderCell("الإجمالي", Modifier.weight(0.16f))
                        }

                        items.forEachIndexed { idx, item ->
                            val unitPriceDisp = CurrencyUtils.fromUsd(item.unitPriceUsdSnapshot, invCurrency, rate)
                            val discDisp = CurrencyUtils.fromUsd(item.discountUsd, invCurrency, rate)
                            val lineTotalDisp = CurrencyUtils.fromUsd(item.lineTotalUsd, invCurrency, rate)
                            val rowBg = if (idx % 2 == 0) Color.White else InvoiceRowTint
                            val serialStr = if (numeralStyle == NumeralStyle.ARABIC) {
                                CurrencyUtils.toArabicDigits((idx + 1).toString())
                            } else {
                                (idx + 1).toString()
                            }

                            HorizontalDivider(thickness = 0.8.dp, color = InvoiceNavyBorder)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(rowBg)
                                    .height(IntrinsicSize.Min),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TableBodyCell(serialStr, Modifier.weight(0.11f))
                                VerticalCellDivider(color = InvoiceNavyBorder)
                                TableBodyCell(item.productName, Modifier.weight(0.26f), maxLines = 2)
                                VerticalCellDivider(color = InvoiceNavyBorder)
                                TableBodyCell(item.unit.ifBlank { "قطعة" }, Modifier.weight(0.11f))
                                VerticalCellDivider(color = InvoiceNavyBorder)
                                TableBodyCell(CurrencyUtils.formatQuantity(item.quantity, numeralStyle), Modifier.weight(0.09f))
                                VerticalCellDivider(color = InvoiceNavyBorder)
                                TableBodyCell(formatMoneyCell(unitPriceDisp, invCurrency, numeralStyle), Modifier.weight(0.14f))
                                VerticalCellDivider(color = InvoiceNavyBorder)
                                TableBodyCell(formatMoneyCell(discDisp, invCurrency, numeralStyle), Modifier.weight(0.13f))
                                VerticalCellDivider(color = InvoiceNavyBorder)
                                TableBodyCell(formatMoneyCell(lineTotalDisp, invCurrency, numeralStyle), Modifier.weight(0.16f), bold = true)
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    // 5. Lower Totals Grid (Right) + Amount in Words Box (Left)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Right Column: 4-Row Totals Grid
                        Column(
                            modifier = Modifier
                                .weight(1.05f)
                                .border(1.1.dp, InvoiceNavy)
                        ) {
                            TotalsGridRow(
                                label = "إجمالي قيمة المواد:",
                                value = ArabicNumberToWords.formatInvoiceMoney(subtotalDisp, invCurrency),
                                highlighted = false
                            )
                            HorizontalDivider(thickness = 0.9.dp, color = InvoiceNavy)
                            TotalsGridRow(
                                label = "المجموع النهائي:",
                                value = ArabicNumberToWords.formatInvoiceMoney(totalDisp, invCurrency),
                                highlighted = true
                            )
                            HorizontalDivider(thickness = 0.9.dp, color = InvoiceNavy)
                            TotalsGridRow(
                                label = "المبلغ المدفوع:",
                                value = ArabicNumberToWords.formatInvoiceMoney(paidDisp, invCurrency),
                                highlighted = false
                            )
                            HorizontalDivider(thickness = 0.9.dp, color = InvoiceNavy)
                            TotalsGridRow(
                                label = "المبلغ المتبقي:",
                                value = ArabicNumberToWords.formatInvoiceMoney(remDisp, invCurrency),
                                highlighted = false
                            )
                        }

                        // Left Column: Amount in Words Box
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.White)
                                .border(1.2.dp, InvoiceNavy, RoundedCornerShape(8.dp))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(InvoiceNavy)
                                    .padding(vertical = 4.dp, horizontal = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "المبلغ المستحق كتابة:",
                                    color = Color.White,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = ArabicNumberToWords.formatCurrencyInWords(totalDisp, invCurrency),
                                    color = InvoiceInkDark,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    // 6. Optional Blank Signatures + Tilted Blue Oval Stamp
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (manualOptions.showSignatureBoxes) {
                            val sellerSubtitle = manualOptions.manualSellerSignatureLabel.trim()
                                .ifBlank { manualOptions.manualSellerName.trim() }
                                .ifBlank { null }
                            SignatureColumn(
                                title = "توقيع البائع",
                                subtitle = sellerSubtitle,
                                modifier = Modifier.weight(0.95f)
                            )
                        } else {
                            Spacer(Modifier.weight(0.95f))
                        }

                        // Center: Authentic Tilted Blue Oval Stamp
                        OfficialBlueOvalStamp(
                            storeName = storeName,
                            storeAddress = storeAddress,
                            cairoTypeface = cairoTypeface,
                            modifier = Modifier
                                .weight(1.2f)
                                .height(82.dp)
                        )

                        if (manualOptions.showSignatureBoxes) {
                            SignatureColumn(
                                title = if (invType == InvoiceType.PURCHASE || invType == InvoiceType.PURCHASE_RETURN) "توقيع المورّد" else "توقيع المشتري",
                                subtitle = manualOptions.manualBuyerSignatureLabel.trim().ifBlank { null },
                                modifier = Modifier.weight(0.95f)
                            )
                        } else {
                            Spacer(Modifier.weight(0.95f))
                        }
                    }

                    Spacer(Modifier.height(6.dp))

                    // 7. Additional Notes Pill + Gold Horizontal Rule
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(InvoiceNavy)
                                .padding(horizontal = 10.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "ملاحظات إضافية:",
                                color = Color.White,
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            if (invoice.notes.isNotBlank()) {
                                Text(
                                    text = invoice.notes,
                                    color = InvoiceInkDark,
                                    fontSize = 8.5.sp,
                                    maxLines = 2
                                )
                            }
                            HorizontalDivider(thickness = 1.2.dp, color = InvoiceGold)
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    // 8. Footer Thank-You & Angled Navy/Gold Corner Ribbons
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = footerMsg,
                            color = InvoiceNavy,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(4.dp))
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(16.dp)
                        ) {
                            val w = size.width
                            val h = size.height
                            val leftNavy = Path().apply {
                                moveTo(0f, 0f)
                                lineTo(w * 0.24f, 0f)
                                lineTo(w * 0.30f, h)
                                lineTo(0f, h)
                                close()
                            }
                            drawPath(leftNavy, InvoiceNavy)
                            val leftGold = Path().apply {
                                moveTo(w * 0.24f, 0f)
                                lineTo(w * 0.38f, 0f)
                                lineTo(w * 0.43f, h)
                                lineTo(w * 0.30f, h)
                                close()
                            }
                            drawPath(leftGold, InvoiceGold)

                            val rightNavy = Path().apply {
                                moveTo(w, 0f)
                                lineTo(w * 0.76f, 0f)
                                lineTo(w * 0.70f, h)
                                lineTo(w, h)
                                close()
                            }
                            drawPath(rightNavy, InvoiceNavy)
                            val rightGold = Path().apply {
                                moveTo(w * 0.76f, 0f)
                                lineTo(w * 0.62f, 0f)
                                lineTo(w * 0.57f, h)
                                lineTo(w * 0.70f, h)
                                close()
                            }
                            drawPath(rightGold, InvoiceGold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MamoHouseToolsEmblem(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val cx = size.width / 2f
        val cy = size.height * 0.62f
        val sx = size.width / 120f
        val sy = size.height / 66f
        val s = minOf(sx, sy)

        // Gold vertical wall + left roof highlight
        val leftGold = Path().apply {
            moveTo(cx - 50f * s, cy - 2f * s)
            lineTo(cx - 40f * s, cy - 2f * s)
            lineTo(cx - 40f * s, cy + 28f * s)
            lineTo(cx - 47f * s, cy + 28f * s)
            lineTo(cx - 47f * s, cy)
            close()
        }
        drawPath(leftGold, InvoiceGold)

        val goldRoof = Path().apply {
            moveTo(cx - 58f * s, cy)
            lineTo(cx, cy - 34f * s)
            lineTo(cx, cy - 28f * s)
            lineTo(cx - 52f * s, cy + 3f * s)
            close()
        }
        drawPath(goldRoof, InvoiceGold)

        // Navy main roof + chimney
        val navyRoof = Path().apply {
            moveTo(cx - 50f * s, cy + 2f * s)
            lineTo(cx, cy - 28f * s)
            lineTo(cx + 50f * s, cy + 2f * s)
            lineTo(cx + 42f * s, cy + 7f * s)
            lineTo(cx, cy - 18f * s)
            lineTo(cx - 42f * s, cy + 7f * s)
            close()
        }
        drawPath(navyRoof, InvoiceNavy)
        drawRect(
            color = InvoiceNavy,
            topLeft = Offset(cx + 22f * s, cy - 26f * s),
            size = Size(9f * s, 16f * s)
        )

        // Crossed wrench
        rotate(-42f, pivot = Offset(cx, cy)) {
            drawRoundRect(
                color = InvoiceNavy,
                topLeft = Offset(cx - 3.5f * s, cy - 16f * s),
                size = Size(7f * s, 30f * s),
                cornerRadius = CornerRadius(2f * s, 2f * s)
            )
            drawCircle(color = InvoiceNavy, radius = 7f * s, center = Offset(cx, cy - 16f * s))
            drawRect(
                color = InvoicePaperBg,
                topLeft = Offset(cx - 2.6f * s, cy - 24f * s),
                size = Size(5.2f * s, 8.5f * s)
            )
        }
        // Crossed hammer
        rotate(44f, pivot = Offset(cx, cy)) {
            drawRoundRect(
                color = InvoiceNavy,
                topLeft = Offset(cx - 2.8f * s, cy - 14f * s),
                size = Size(5.6f * s, 29f * s),
                cornerRadius = CornerRadius(2f * s, 2f * s)
            )
            drawRoundRect(
                color = InvoiceNavy,
                topLeft = Offset(cx - 10f * s, cy - 19f * s),
                size = Size(20f * s, 7.5f * s),
                cornerRadius = CornerRadius(2f * s, 2f * s)
            )
        }
    }
}

@Composable
private fun TwinGoldHorizontalRule(modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        HorizontalDivider(thickness = 1.5.dp, color = InvoiceGold)
        HorizontalDivider(thickness = 0.8.dp, color = InvoiceGold)
    }
}

@Composable
private fun InvoiceMetaPillRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(icon, contentDescription = null, tint = InvoiceNavy, modifier = Modifier.size(13.dp))
        Text(
            text = label,
            color = InvoiceNavy,
            fontSize = 8.8.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.width(56.dp),
            maxLines = 1
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(4.dp))
                .background(InvoiceSlatePill)
                .padding(horizontal = 6.dp, vertical = 2.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = value,
                color = InvoiceInkDark,
                fontSize = 8.8.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun InvoiceMetaCheckboxRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    firstLabel: String,
    firstChecked: Boolean,
    secondLabel: String,
    secondChecked: Boolean
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(icon, contentDescription = null, tint = InvoiceNavy, modifier = Modifier.size(13.dp))
        Text(
            text = label,
            color = InvoiceNavy,
            fontSize = 8.8.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.width(56.dp),
            maxLines = 1
        )
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            SmallInvoiceCheckBox(label = firstLabel, checked = firstChecked)
            SmallInvoiceCheckBox(label = secondLabel, checked = secondChecked)
        }
    }
}

@Composable
private fun SmallInvoiceCheckBox(label: String, checked: Boolean) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(text = label, color = InvoiceNavy, fontSize = 8.5.sp, fontWeight = FontWeight.Bold)
        Box(
            modifier = Modifier
                .size(12.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Color.White)
                .border(1.1.dp, InvoiceNavy, RoundedCornerShape(2.dp)),
            contentAlignment = Alignment.Center
        ) {
            if (checked) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = InvoiceNavy,
                    modifier = Modifier.size(10.dp)
                )
            }
        }
    }
}

@Composable
private fun BuyerFieldRow(label: String, value: String) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = label,
                color = InvoiceNavy,
                fontSize = 8.5.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.width(54.dp),
                maxLines = 1
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(2.dp))
                    .background(InvoiceBuyerFieldBg)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = value,
                    color = InvoiceInkDark,
                    fontSize = 8.8.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.height(1.dp))
        HorizontalDivider(thickness = 0.6.dp, color = InvoiceSlatePill)
    }
}

@Composable
private fun TableHeaderCell(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.padding(horizontal = 2.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = Color.White,
            fontSize = 7.8.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 2
        )
    }
}

@Composable
private fun TableBodyCell(
    text: String,
    modifier: Modifier = Modifier,
    bold: Boolean = false,
    maxLines: Int = 1
) {
    Box(
        modifier = modifier.padding(horizontal = 2.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = InvoiceInkDark,
            fontSize = 8.2.sp,
            fontWeight = if (bold) FontWeight.ExtraBold else FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun VerticalCellDivider(color: Color) {
    Box(
        modifier = Modifier
            .fillMaxHeight()
            .width(0.8.dp)
            .background(color)
    )
}

@Composable
private fun TotalsGridRow(
    label: String,
    value: String,
    highlighted: Boolean
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .weight(1.15f)
                .fillMaxHeight()
                .background(InvoiceNavy)
                .padding(horizontal = 6.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                color = if (highlighted) InvoiceGoldOnNavy else Color.White,
                fontSize = 8.6.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
        }
        Box(
            modifier = Modifier
                .width(0.9.dp)
                .fillMaxHeight()
                .background(InvoiceNavy)
        )
        Box(
            modifier = Modifier
                .weight(0.95f)
                .fillMaxHeight()
                .background(if (highlighted) InvoiceGoldHighlight else Color.White)
                .padding(horizontal = 6.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = value,
                color = InvoiceInkDark,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun SignatureColumn(
    title: String,
    subtitle: String?,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(4.dp))
                .background(InvoiceNavy)
                .padding(vertical = 3.dp, horizontal = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = title,
                color = Color.White,
                fontSize = 8.8.sp,
                fontWeight = FontWeight.Bold
            )
        }
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                color = InvoiceInkDark,
                fontSize = 8.8.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        } else {
            Spacer(Modifier.height(12.dp))
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp)
                .border(0.9.dp, InvoiceNavyBorder.copy(alpha = 0.45f), RoundedCornerShape(4.dp))
                .background(Color.White.copy(alpha = 0.7f)),
            contentAlignment = Alignment.BottomCenter
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.84f)
                    .padding(bottom = 7.dp)
                    .height(1.dp)
                    .background(InvoiceInkDark)
            )
        }
    }
}

@Composable
private fun OfficialBlueOvalStamp(
    storeName: String,
    storeAddress: String,
    cairoTypeface: Typeface,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val outerRx = size.width * 0.47f
        val outerRy = size.height * 0.44f
        val innerRx = outerRx * 0.91f
        val innerRy = outerRy * 0.86f

        rotate(-5.5f, pivot = Offset(cx, cy)) {
            drawOval(
                color = InvoiceStampBlue,
                topLeft = Offset(cx - outerRx, cy - outerRy),
                size = Size(outerRx * 2f, outerRy * 2f),
                style = Stroke(width = 2.2f)
            )
            drawOval(
                color = InvoiceStampBlue,
                topLeft = Offset(cx - innerRx, cy - innerRy),
                size = Size(innerRx * 2f, innerRy * 2f),
                style = Stroke(width = 1.1f)
            )

            // Stars on left and right
            listOf(cx - innerRx * 0.76f, cx + innerRx * 0.76f).forEach { sx ->
                val starPath = Path()
                val rOuter = outerRy * 0.14f
                val rInner = rOuter * 0.42f
                for (i in 0 until 10) {
                    val ang = Math.toRadians(-90.0 + i * 36.0)
                    val rr = if (i % 2 == 0) rOuter else rInner
                    val x = sx + (rr * cos(ang)).toFloat()
                    val y = cy + (rr * sin(ang)).toFloat()
                    if (i == 0) starPath.moveTo(x, y) else starPath.lineTo(x, y)
                }
                starPath.close()
                drawPath(starPath, InvoiceStampBlue)
            }

            // Mini roof + divider lines
            val roof = Path().apply {
                moveTo(cx - innerRx * 0.26f, cy - innerRy * 0.24f)
                lineTo(cx, cy - innerRy * 0.48f)
                lineTo(cx + innerRx * 0.26f, cy - innerRy * 0.24f)
                lineTo(cx + innerRx * 0.19f, cy - innerRy * 0.17f)
                lineTo(cx, cy - innerRy * 0.36f)
                lineTo(cx - innerRx * 0.19f, cy - innerRy * 0.17f)
                close()
            }
            drawPath(roof, InvoiceStampBlue)

            val stampInt = InvoiceStampBlue.toArgb()
            drawIntoCanvas { canvas ->
                val nc = canvas.nativeCanvas
                val topArc = AndroidPath().apply {
                    addArc(
                        AndroidRectF(cx - innerRx * 0.85f, cy - innerRy * 0.90f, cx + innerRx * 0.85f, cy + innerRy * 0.70f),
                        205f,
                        130f
                    )
                }
                val topPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                    color = stampInt
                    typeface = Typeface.create(cairoTypeface, Typeface.BOLD)
                    textSize = (outerRy * 0.25f).coerceIn(14f, 26f)
                    textAlign = AndroidPaint.Align.CENTER
                }
                nc.drawTextOnPath(storeName, topArc, 0f, 0f, topPaint)

                val botArc = AndroidPath().apply {
                    addArc(
                        AndroidRectF(cx - innerRx * 0.86f, cy - innerRy * 0.72f, cx + innerRx * 0.86f, cy + innerRy * 0.90f),
                        155f,
                        -130f
                    )
                }
                val botPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                    color = stampInt
                    typeface = Typeface.create(cairoTypeface, Typeface.BOLD)
                    textSize = (outerRy * 0.19f).coerceIn(11f, 20f)
                    textAlign = AndroidPaint.Align.CENTER
                }
                nc.drawTextOnPath(storeAddress, botArc, 0f, 0f, botPaint)

                val mamoPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                    color = stampInt
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                    textSize = (outerRy * 0.28f).coerceIn(16f, 28f)
                    letterSpacing = 0.08f
                    textAlign = AndroidPaint.Align.CENTER
                }
                nc.drawText("MAMO", cx, cy + outerRy * 0.12f, mamoPaint)

                val stampTagPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                    color = stampInt
                    typeface = Typeface.create(cairoTypeface, Typeface.BOLD)
                    textSize = (outerRy * 0.19f).coerceIn(11f, 20f)
                    textAlign = AndroidPaint.Align.CENTER
                }
                nc.drawText("ختم رسمي معتمد", cx, cy + outerRy * 0.42f, stampTagPaint)
            }
        }
    }
}

private fun formatMoneyCell(amount: Double, currency: CurrencyCode, numeralStyle: NumeralStyle): String {
    val formatted = ArabicNumberToWords.formatInvoiceMoney(amount, currency)
    return if (numeralStyle == NumeralStyle.ARABIC) CurrencyUtils.toArabicDigits(formatted) else formatted
}
