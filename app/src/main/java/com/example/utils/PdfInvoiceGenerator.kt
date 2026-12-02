package com.example.utils

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import androidx.core.content.FileProvider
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
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import kotlin.math.cos
import kotlin.math.sin

data class InvoiceManualPrintOptions(
    val manualSellerName: String = "",
    val showSignatureBoxes: Boolean = true,
    val manualSellerSignatureLabel: String = "",
    val manualBuyerSignatureLabel: String = ""
)

class PdfInvoiceGenerator(
    private val context: Context,
    private val activeActivityProvider: () -> Activity? = { context as? Activity }
) {

    private val navyColor = Color.parseColor("#0E2C52")
    private val navyDarkColor = Color.parseColor("#0A2040")
    private val goldColor = Color.parseColor("#C49A3D")
    private val goldTextColor = Color.parseColor("#B68A2E")
    private val goldHighlightFill = Color.parseColor("#E8CA7A")
    private val goldTextOnNavy = Color.parseColor("#F5D882")
    private val slatePillFill = Color.parseColor("#D9E2EC")
    private val softRowTint = Color.parseColor("#F4F7FB")
    private val buyerFieldFill = Color.parseColor("#EAF0F6")
    private val borderNavy = Color.parseColor("#1B3B6F")
    private val stampBlue = Color.parseColor("#1D4ED8")
    private val paperBg = Color.parseColor("#F7F9FC")
    private val inkDark = Color.parseColor("#0F172A")

    private fun cairoTypeface(): Typeface =
        runCatching { ResourcesCompat.getFont(context, R.font.cairo) }.getOrNull() ?: Typeface.DEFAULT

    fun generateInvoicePdf(
        invoice: InvoiceEntity,
        items: List<InvoiceItemEntity>,
        settings: StoreSettingsEntity,
        numeralStyle: NumeralStyle,
        partyPhone: String = "",
        partyAddress: String = "",
        manualOptions: InvoiceManualPrintOptions = InvoiceManualPrintOptions()
    ): File {
        val outDir = File(context.filesDir, "invoices").apply { mkdirs() }
        val safeNumber = invoice.invoiceNumber.replace(Regex("[^a-zA-Z0-9._\\-]"), "_").ifBlank { invoice.id }
        val file = File(outDir, "invoice_$safeNumber.pdf")

        val pdf = PdfDocument()
        var currentPage: PdfDocument.Page? = null
        try {
            renderInvoiceDocument(
                invoice = invoice,
                items = items,
                settings = settings,
                numeralStyle = numeralStyle,
                partyPhone = partyPhone,
                partyAddress = partyAddress,
                manualOptions = manualOptions,
                onStartPage = { pageIndex, w, h ->
                    val pageInfo = PdfDocument.PageInfo.Builder(w, h, pageIndex).create()
                    pdf.startPage(pageInfo).also { currentPage = it }.canvas
                },
                onFinishPage = {
                    currentPage?.let { pdf.finishPage(it) }
                    currentPage = null
                }
            )
            FileOutputStream(file).use { pdf.writeTo(it) }
        } finally {
            runCatching { pdf.close() }
        }
        return file
    }

    internal fun renderInvoiceDocument(
        invoice: InvoiceEntity,
        items: List<InvoiceItemEntity>,
        settings: StoreSettingsEntity,
        numeralStyle: NumeralStyle,
        partyPhone: String = "",
        partyAddress: String = "",
        manualOptions: InvoiceManualPrintOptions = InvoiceManualPrintOptions(),
        pageWidth: Int = 595,
        pageHeight: Int = 842,
        onStartPage: (pageIndex: Int, width: Int, height: Int) -> Canvas,
        onFinishPage: () -> Unit
    ): Int {
        val tf = cairoTypeface()

        val invType = InvoiceType.fromString(invoice.invoiceType)
        val payMethod = PaymentMethod.fromString(invoice.paymentMethod)
        val invCurrency = CurrencyCode.fromString(invoice.currency)
        val rate = invoice.exchangeRateSnapshot

        val storeName = settings.storeName.ifBlank { "متجر خردوات المامو" }
        val ownerName = settings.ownerName.ifBlank { "أحمد نوار المامو" }
        val storeAddress = settings.address.ifBlank { "حلب - الميسر - مقابل شارع السلطان" }
        val footerMsg = settings.receiptFooter.ifBlank { "نشْكركم على ثقتكم ب$storeName" }

        var itemCursor = 0
        var pageIndex = 1

        while (true) {
            val canvas = onStartPage(pageIndex, pageWidth, pageHeight)

            drawPaperBackdrop(canvas, pageWidth, pageHeight, storeName, tf)

            val tableStartY: Float
            if (pageIndex == 1) {
                drawTopBannerAndEmblem(
                    canvas = canvas,
                    pageWidth = pageWidth,
                    storeName = storeName,
                    manualSellerName = manualOptions.manualSellerName,
                    storeAddress = storeAddress,
                    phone = settings.phone,
                    tf = tf
                )
                drawInvoiceTypeBanner(canvas, pageWidth, invType.labelAr, tf)
                drawMetadataAndBuyerSection(
                    canvas = canvas,
                    invoice = invoice,
                    invType = invType,
                    payMethod = payMethod,
                    invCurrency = invCurrency,
                    numeralStyle = numeralStyle,
                    partyPhone = partyPhone,
                    partyAddress = partyAddress,
                    tf = tf
                )
                tableStartY = 288f
            } else {
                drawContinuationHeader(canvas, pageWidth, storeName, invoice.invoiceNumber, pageIndex, tf)
                tableStartY = 74f
            }

            // Leave room for bottom summary + signatures + stamp + footer (~310 pt) on final page
            val isLastEstimate = (items.size - itemCursor) <= if (pageIndex == 1) 8 else 20
            val maxTableBottom = if (isLastEstimate) 510f else (pageHeight - 60f)

            val (yAfterTable, nextIdx) = drawItemsTable(
                canvas = canvas,
                items = items,
                startIndex = itemCursor,
                startY = tableStartY,
                maxBottomY = maxTableBottom,
                invCurrency = invCurrency,
                rate = rate,
                numeralStyle = numeralStyle,
                tf = tf
            )
            itemCursor = nextIdx

            if (itemCursor >= items.size) {
                // Can summary + signatures fit on this page?
                if (yAfterTable > 530f) {
                    drawBottomCornerRibbons(canvas, pageWidth, pageHeight)
                    onFinishPage()
                    pageIndex++
                    val fc = onStartPage(pageIndex, pageWidth, pageHeight)
                    drawPaperBackdrop(fc, pageWidth, pageHeight, storeName, tf)
                    drawContinuationHeader(fc, pageWidth, storeName, invoice.invoiceNumber, pageIndex, tf)
                    drawTotalsAndWordsSection(fc, 86f, invoice, invCurrency, rate, tf)
                    drawSignaturesStampAndNotes(
                        canvas = fc,
                        startY = 226f,
                        invType = invType,
                        manualOptions = manualOptions,
                        storeName = storeName,
                        storeAddress = storeAddress,
                        notes = invoice.notes,
                        tf = tf
                    )
                    drawFooterSection(fc, pageWidth, pageHeight, footerMsg, tf)
                    onFinishPage()
                    break
                } else {
                    val summaryY = (yAfterTable + 14f).coerceAtLeast(428f).coerceAtMost(506f)
                    drawTotalsAndWordsSection(canvas, summaryY, invoice, invCurrency, rate, tf)
                    val sigY = (summaryY + 114f).coerceAtLeast(592f)
                    drawSignaturesStampAndNotes(
                        canvas = canvas,
                        startY = sigY,
                        invType = invType,
                        manualOptions = manualOptions,
                        storeName = storeName,
                        storeAddress = storeAddress,
                        notes = invoice.notes,
                        tf = tf
                    )
                    drawFooterSection(canvas, pageWidth, pageHeight, footerMsg, tf)
                    onFinishPage()
                    break
                }
            } else {
                drawBottomCornerRibbons(canvas, pageWidth, pageHeight)
                onFinishPage()
                pageIndex++
            }
        }
        return pageIndex
    }

    private fun drawPaperBackdrop(
        canvas: Canvas,
        pageWidth: Int,
        pageHeight: Int,
        storeName: String,
        tf: Typeface
    ) {
        val bgPaint = Paint().apply { color = paperBg }
        canvas.drawRect(0f, 0f, pageWidth.toFloat(), pageHeight.toFloat(), bgPaint)

        // Faint polygonal sheen top/bottom corners matching clean stationery texture
        val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, pageWidth.toFloat(), pageHeight.toFloat(),
                Color.parseColor("#FFFFFF"),
                Color.parseColor("#EFF3F8"),
                Shader.TileMode.CLAMP
            )
            alpha = 180
        }
        canvas.drawRect(0f, 0f, pageWidth.toFloat(), pageHeight.toFloat(), sheenPaint)

        // Ultra-subtle center crossed-tools & roof watermark
        canvas.save()
        canvas.translate(pageWidth / 2f, pageHeight * 0.56f)
        drawMamoEmblem(canvas, scale = 2.6f, alphaOverride = 14)
        canvas.restore()

        val wmPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(tf, Typeface.BOLD)
            textSize = 24f
            color = navyColor
            alpha = 12
        }
        drawTextCentered(canvas, storeName, 80f, pageHeight * 0.68f, pageWidth - 160, wmPaint)
    }

    private fun drawTopBannerAndEmblem(
        canvas: Canvas,
        pageWidth: Int,
        storeName: String,
        manualSellerName: String,
        storeAddress: String,
        phone: String,
        tf: Typeface
    ) {
        val w = pageWidth.toFloat()

        // Sweeping Gold Ribbon Wave (drawn slightly higher under both sides)
        val goldWave = Path().apply {
            moveTo(0f, 82f)
            cubicTo(w * 0.16f, 118f, w * 0.36f, 108f, w * 0.52f, 92f)
            cubicTo(w * 0.72f, 76f, w * 0.88f, 70f, w, 66f)
            lineTo(w, 74f)
            cubicTo(w * 0.88f, 80f, w * 0.72f, 86f, w * 0.52f, 100f)
            cubicTo(w * 0.35f, 114f, w * 0.16f, 124f, 0f, 94f)
            close()
        }
        canvas.drawPath(goldWave, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = goldColor })

        // Sweeping Navy Ribbon Wave
        val navyWave = Path().apply {
            moveTo(0f, 96f)
            cubicTo(w * 0.22f, 118f, w * 0.45f, 118f, w * 0.66f, 106f)
            cubicTo(w * 0.84f, 95f, w * 0.94f, 88f, w, 80f)
            lineTo(w, 104f)
            cubicTo(w * 0.86f, 112f, w * 0.64f, 122f, w * 0.38f, 120f)
            cubicTo(w * 0.18f, 118f, w * 0.08f, 114f, 0f, 108f)
            close()
        }
        canvas.drawPath(navyWave, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = navyColor })

        // Left Emblem (House + Crossed Tools + MAMO)
        canvas.save()
        canvas.translate(98f, 52f)
        drawMamoEmblem(canvas, scale = 0.92f, alphaOverride = 255)
        canvas.restore()

        val mamoPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textSize = 20f
            letterSpacing = 0.08f
            color = navyColor
        }
        drawTextCentered(canvas, "MAMO", 40f, 74f, 116, mamoPaint)

        // Right Header Text (No automatic owner/seller name; show optional manual seller if entered)
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(tf, Typeface.BOLD)
            textSize = 28f
            color = navyColor
        }
        val titleY = if (manualSellerName.isNotBlank()) 12f else 22f
        drawTextCentered(canvas, storeName, 195f, titleY, 376, titlePaint)

        if (manualSellerName.isNotBlank()) {
            val sellerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = Typeface.create(tf, Typeface.BOLD)
                textSize = 14f
                color = goldTextColor
            }
            drawTextCentered(canvas, "البائع: ${manualSellerName.trim()}", 215f, 48f, 340, sellerPaint)
        }

        // Dark Navy Address Capsule
        val addrRect = RectF(264f, 74f, 558f, 97f)
        canvas.drawRoundRect(addrRect, 12f, 12f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = navyColor })
        val addrLabel = if (phone.isNotBlank()) "$storeAddress  •  $phone" else storeAddress
        val addrPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(tf, Typeface.BOLD)
            textSize = 10.5f
            color = Color.WHITE
        }
        drawTextCentered(canvas, addrLabel, addrRect.left + 8f, addrRect.top + 4f, (addrRect.width() - 16f).toInt(), addrPaint)
    }

    private fun drawMamoEmblem(canvas: Canvas, scale: Float, alphaOverride: Int) {
        canvas.save()
        canvas.scale(scale, scale)

        val goldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = goldColor
            alpha = alphaOverride
            style = Paint.Style.FILL
        }
        val navyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = navyColor
            alpha = alphaOverride
            style = Paint.Style.FILL
        }

        // Gold vertical wall + left roof highlight
        val leftGold = Path().apply {
            moveTo(-54f, -4f)
            lineTo(-42f, -4f)
            lineTo(-42f, 36f)
            lineTo(-50f, 36f)
            lineTo(-50f, -2f)
            close()
        }
        canvas.drawPath(leftGold, goldPaint)

        val goldRoof = Path().apply {
            moveTo(-64f, -2f)
            lineTo(0f, -42f)
            lineTo(0f, -35f)
            lineTo(-58f, 2f)
            close()
        }
        canvas.drawPath(goldRoof, goldPaint)

        // Navy main roof chevron + chimney
        val navyRoof = Path().apply {
            moveTo(-54f, 0f)
            lineTo(0f, -34f)
            lineTo(54f, 0f)
            lineTo(44f, 5f)
            lineTo(0f, -23f)
            lineTo(-46f, 5f)
            close()
        }
        canvas.drawPath(navyRoof, navyPaint)
        canvas.drawRect(24f, -32f, 34f, -13f, navyPaint)

        // Crossed wrench (top-left to bottom-right)
        canvas.save()
        canvas.rotate(-42f, 0f, -3f)
        canvas.drawRoundRect(RectF(-4f, -20f, 4f, 16f), 2f, 2f, navyPaint)
        canvas.drawCircle(0f, -20f, 8f, navyPaint)
        val cutoutPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = paperBg
            alpha = alphaOverride
        }
        canvas.drawRect(-3.2f, -29f, 3.2f, -19f, cutoutPaint)
        canvas.restore()

        // Crossed hammer (top-right to bottom-left)
        canvas.save()
        canvas.rotate(44f, 0f, -3f)
        canvas.drawRoundRect(RectF(-3.2f, -18f, 3.2f, 17f), 2f, 2f, navyPaint)
        canvas.drawRoundRect(RectF(-12f, -23f, 12f, -14f), 2.5f, 2.5f, navyPaint)
        canvas.restore()

        canvas.restore()
    }

    private fun drawInvoiceTypeBanner(
        canvas: Canvas,
        pageWidth: Int,
        title: String,
        tf: Typeface
    ) {
        val centerX = pageWidth / 2f
        val topY = 123f
        val bottomY = 152f
        val pillLeft = centerX - 102f
        val pillRight = centerX + 102f

        // Twin horizontal gold lines flanking left and right
        val goldLineThick = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = goldColor
            strokeWidth = 1.6f
        }
        val goldLineThin = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = goldColor
            strokeWidth = 0.9f
        }
        canvas.drawLine(24f, topY + 11f, pillLeft - 10f, topY + 11f, goldLineThick)
        canvas.drawLine(36f, topY + 17f, pillLeft - 10f, topY + 17f, goldLineThin)
        canvas.drawLine(pillRight + 10f, topY + 11f, pageWidth - 24f, topY + 11f, goldLineThick)
        canvas.drawLine(pillRight + 10f, topY + 17f, pageWidth - 36f, topY + 17f, goldLineThin)

        // Ornate Navy Plaque with subtle gold frame
        val outerRect = RectF(pillLeft, topY, pillRight, bottomY)
        canvas.drawRoundRect(outerRect, 14f, 14f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = navyColor })
        val innerBorder = RectF(pillLeft + 2.5f, topY + 2.5f, pillRight - 2.5f, bottomY - 2.5f)
        canvas.drawRoundRect(
            innerBorder,
            12f,
            12f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = goldColor
                style = Paint.Style.STROKE
                strokeWidth = 1.1f
            }
        )

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(tf, Typeface.BOLD)
            textSize = 16.5f
            color = Color.WHITE
        }
        drawTextCentered(canvas, title, pillLeft + 8f, topY + 3f, (pillRight - pillLeft - 16f).toInt(), titlePaint)
    }

    private fun drawMetadataAndBuyerSection(
        canvas: Canvas,
        invoice: InvoiceEntity,
        invType: InvoiceType,
        payMethod: PaymentMethod,
        invCurrency: CurrencyCode,
        numeralStyle: NumeralStyle,
        partyPhone: String,
        partyAddress: String,
        tf: Typeface
    ) {
        val topY = 164f
        val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(tf, Typeface.BOLD)
            textSize = 10.5f
            color = navyColor
        }
        val valuePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(tf, Typeface.BOLD)
            textSize = 10.5f
            color = inkDark
        }
        val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = slatePillFill }

        val dateStr = ArabicNumberToWords.formatInvoiceDate(invoice.createdAt)
        val timeStr = ArabicNumberToWords.formatInvoiceTimeAr(invoice.createdAt)
        val displayDate = if (numeralStyle == NumeralStyle.ARABIC) CurrencyUtils.toArabicDigits(dateStr) else dateStr
        val displayTime = if (numeralStyle == NumeralStyle.ARABIC) CurrencyUtils.toArabicDigits(timeStr) else timeStr

        val metaRows = listOf(
            "رقم الفاتورة:" to invoice.invoiceNumber,
            "تاريخ الإصدار:" to displayDate,
            "وقت الإصدار:" to displayTime
        )

        var rowY = topY
        metaRows.forEachIndexed { idx, (label, value) ->
            drawMetaIcon(canvas, idx, 562f, rowY + 10f)
            drawTextRtlRight(canvas, label, 474f, rowY + 3f, 76, labelPaint)
            val valRect = RectF(324f, rowY + 1f, 470f, rowY + 19f)
            canvas.drawRoundRect(valRect, 3.5f, 3.5f, pillPaint)
            drawTextCentered(canvas, value, valRect.left + 4f, valRect.top + 2f, (valRect.width() - 8f).toInt(), valuePaint)
            rowY += 22.5f
        }

        // Row 4: نوع الفاتورة (نقدية / آجلة)
        drawMetaIcon(canvas, 3, 562f, rowY + 10f)
        drawTextRtlRight(canvas, "نوع الفاتورة:", 474f, rowY + 3f, 76, labelPaint)
        val isCash = payMethod == PaymentMethod.CASH
        drawCheckOption(canvas, xBox = 408f, yTop = rowY + 3f, checked = isCash, text = "نقدية", textX = 424f, textW = 46, labelPaint)
        drawCheckOption(canvas, xBox = 330f, yTop = rowY + 3f, checked = !isCash, text = if (payMethod == PaymentMethod.PARTIAL) "آجلة/جزئية" else "آجلة", textX = 346f, textW = 58, labelPaint)
        rowY += 22.5f

        // Row 5: العملة (SYP / USD)
        drawMetaIcon(canvas, 4, 562f, rowY + 10f)
        drawTextRtlRight(canvas, "العملة:", 474f, rowY + 3f, 76, labelPaint)
        val isSyp = invCurrency == CurrencyCode.SYP
        drawCheckOption(canvas, xBox = 408f, yTop = rowY + 3f, checked = isSyp, text = "SYP", textX = 424f, textW = 46, labelPaint)
        drawCheckOption(canvas, xBox = 330f, yTop = rowY + 3f, checked = !isSyp, text = "USD", textX = 346f, textW = 56, labelPaint)

        // Left Column: Buyer / Party Box
        val cardRect = RectF(24f, topY, 304f, topY + 110f)
        canvas.drawRoundRect(cardRect, 8f, 8f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
        canvas.drawRoundRect(
            cardRect,
            8f,
            8f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = navyColor
                style = Paint.Style.STROKE
                strokeWidth = 1.3f
            }
        )

        val headerPath = Path().apply {
            addRoundRect(
                RectF(cardRect.left, cardRect.top, cardRect.right, cardRect.top + 25f),
                floatArrayOf(8f, 8f, 8f, 8f, 0f, 0f, 0f, 0f),
                Path.Direction.CW
            )
        }
        canvas.drawPath(headerPath, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = navyColor })

        // Small white person silhouette in card header
        val whitePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        canvas.drawCircle(286f, topY + 9f, 3.6f, whitePaint)
        canvas.drawArc(RectF(279.5f, topY + 13.5f, 292.5f, topY + 23f), 180f, 180f, true, whitePaint)

        val boxTitle = if (invType == InvoiceType.PURCHASE || invType == InvoiceType.PURCHASE_RETURN) "بيانات المورّد" else "بيانات المشتري"
        val boxHeaderPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(tf, Typeface.BOLD)
            textSize = 12f
            color = Color.WHITE
        }
        drawTextCentered(canvas, boxTitle, cardRect.left + 20f, topY + 4f, (cardRect.width() - 48f).toInt(), boxHeaderPaint)

        val fieldFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = buyerFieldFill }
        val lineBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            strokeWidth = 0.8f
        }
        val buyerRows = listOf(
            (if (invType == InvoiceType.PURCHASE || invType == InvoiceType.PURCHASE_RETURN) "اسم المورّد:" else "اسم المشتري:") to invoice.partyName,
            "رقم الهاتف:" to partyPhone.ifBlank { "—" },
            "العنوان:" to partyAddress.ifBlank { "—" }
        )
        var by = topY + 32f
        buyerRows.forEach { (lbl, v) ->
            drawTextRtlRight(canvas, lbl, 218f, by + 3f, 76, labelPaint)
            val vr = RectF(32f, by + 1f, 214f, by + 20f)
            canvas.drawRoundRect(vr, 2f, 2f, fieldFillPaint)
            canvas.drawLine(32f, by + 22f, 294f, by + 22f, lineBorder)
            drawTextCentered(canvas, v, vr.left + 4f, vr.top + 2f, (vr.width() - 8f).toInt(), valuePaint)
            by += 25f
        }
    }

    private fun drawMetaIcon(canvas: Canvas, index: Int, cx: Float, cy: Float) {
        val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = navyColor
            style = Paint.Style.FILL
        }
        val strokeWhite = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            strokeWidth = 1.1f
            style = Paint.Style.STROKE
        }
        when (index) {
            0 -> {
                // Document glyph
                canvas.drawRoundRect(RectF(cx - 5.5f, cy - 6.5f, cx + 5.5f, cy + 6.5f), 1.5f, 1.5f, iconPaint)
                canvas.drawLine(cx - 3f, cy - 2.5f, cx + 3f, cy - 2.5f, strokeWhite)
                canvas.drawLine(cx - 3f, cy + 0.5f, cx + 3f, cy + 0.5f, strokeWhite)
                canvas.drawLine(cx - 3f, cy + 3.5f, cx + 1.5f, cy + 3.5f, strokeWhite)
            }
            1 -> {
                // Calendar glyph
                canvas.drawRoundRect(RectF(cx - 6f, cy - 5.5f, cx + 6f, cy + 6f), 1.5f, 1.5f, iconPaint)
                canvas.drawLine(cx - 6f, cy - 1.5f, cx + 6f, cy - 1.5f, strokeWhite)
                canvas.drawCircle(cx - 2.2f, cy + 2f, 0.9f, Paint().apply { color = Color.WHITE })
                canvas.drawCircle(cx + 2.2f, cy + 2f, 0.9f, Paint().apply { color = Color.WHITE })
            }
            2 -> {
                // Clock glyph
                canvas.drawCircle(cx, cy, 6.5f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = navyColor
                    style = Paint.Style.STROKE
                    strokeWidth = 1.4f
                })
                val handPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = navyColor
                    strokeWidth = 1.3f
                    strokeCap = Paint.Cap.ROUND
                }
                canvas.drawLine(cx, cy, cx, cy - 3.5f, handPaint)
                canvas.drawLine(cx, cy, cx + 3f, cy + 1.5f, handPaint)
            }
            else -> {
                // Dollar badge
                canvas.drawCircle(cx, cy, 6.5f, iconPaint)
                val dollarPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    textSize = 8.5f
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText("$", cx, cy + 3f, dollarPaint)
            }
        }
    }

    private fun drawCheckOption(
        canvas: Canvas,
        xBox: Float,
        yTop: Float,
        checked: Boolean,
        text: String,
        textX: Float,
        textW: Int,
        labelPaint: TextPaint
    ) {
        drawTextRtlRight(canvas, text, textX, yTop, textW, labelPaint)
        val boxRect = RectF(xBox, yTop + 0.5f, xBox + 12f, yTop + 12.5f)
        canvas.drawRoundRect(boxRect, 2f, 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
        canvas.drawRoundRect(
            boxRect,
            2f,
            2f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = navyColor
                style = Paint.Style.STROKE
                strokeWidth = 1.2f
            }
        )
        if (checked) {
            val tick = Path().apply {
                moveTo(boxRect.left + 2.4f, boxRect.centerY())
                lineTo(boxRect.left + 5f, boxRect.bottom - 2.6f)
                lineTo(boxRect.right - 2.2f, boxRect.top + 2.6f)
            }
            canvas.drawPath(
                tick,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = navyColor
                    style = Paint.Style.STROKE
                    strokeWidth = 1.8f
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                }
            )
        }
    }

    private fun drawContinuationHeader(
        canvas: Canvas,
        pageWidth: Int,
        storeName: String,
        invoiceNumber: String,
        pageNumber: Int,
        tf: Typeface
    ) {
        val barRect = RectF(24f, 18f, pageWidth - 24f, 52f)
        canvas.drawRoundRect(barRect, 8f, 8f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = navyColor })
        val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(tf, Typeface.BOLD)
            textSize = 12f
            color = Color.WHITE
        }
        drawTextCentered(
            canvas,
            "$storeName  •  تكملة الفاتورة #$invoiceNumber (صفحة $pageNumber)",
            34f,
            26f,
            pageWidth - 68,
            p
        )
    }

    private fun drawItemsTable(
        canvas: Canvas,
        items: List<InvoiceItemEntity>,
        startIndex: Int,
        startY: Float,
        maxBottomY: Float,
        invCurrency: CurrencyCode,
        rate: Double,
        numeralStyle: NumeralStyle,
        tf: Typeface
    ): Pair<Float, Int> {
        // 7 RTL Columns from left (24f) to right (571f):
        // [0] الإجمالي (24..104) | [1] الخصم (104..174) | [2] سعر الوحدة (174..252)
        // [3] الكمية (252..306) | [4] الوحدة (306..366) | [5] اسم المادة (366..515) | [6] الرقم التسلسلي (515..571)
        val colBounds = floatArrayOf(24f, 104f, 174f, 252f, 306f, 366f, 515f, 571f)
        val headers = arrayOf(
            "الإجمالي",
            "الخصم",
            "سعر الوحدة",
            "الكمية",
            "الوحدة",
            "اسم المادة",
            "الرقم التسلسلي"
        )

        val headerH = 26f
        canvas.drawRect(colBounds.first(), startY, colBounds.last(), startY + headerH, Paint().apply { color = navyColor })

        val headerTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(tf, Typeface.BOLD)
            textSize = 10f
            color = Color.WHITE
        }
        val headerDivider = Paint().apply {
            color = Color.argb(95, 255, 255, 255)
            strokeWidth = 0.8f
        }
        for (c in 0 until 7) {
            val l = colBounds[c]
            val r = colBounds[c + 1]
            drawTextCentered(canvas, headers[c], l + 2f, startY + 5f, (r - l - 4f).toInt(), headerTextPaint)
            if (c > 0) {
                canvas.drawLine(l, startY, l, startY + headerH, headerDivider)
            }
        }

        val cellBorderPaint = Paint().apply {
            color = borderNavy
            strokeWidth = 0.9f
            style = Paint.Style.STROKE
        }
        val evenFill = Paint().apply { color = Color.WHITE }
        val oddFill = Paint().apply { color = softRowTint }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(tf, Typeface.BOLD)
            textSize = 10f
            color = inkDark
        }

        var y = startY + headerH
        var idx = startIndex

        while (idx < items.size) {
            val item = items[idx]
            val rowH = if (item.productName.length > 26) 30f else 23f
            if (y + rowH > maxBottomY && idx > startIndex) {
                break
            }

            val fill = if ((idx - startIndex) % 2 == 0) evenFill else oddFill
            canvas.drawRect(colBounds.first(), y, colBounds.last(), y + rowH, fill)

            val unitPriceDisp = CurrencyUtils.fromUsd(item.unitPriceUsdSnapshot, invCurrency, rate)
            val discDisp = CurrencyUtils.fromUsd(item.discountUsd, invCurrency, rate)
            val lineTotalDisp = CurrencyUtils.fromUsd(item.lineTotalUsd, invCurrency, rate)

            val rowValues = arrayOf(
                formatTableAmount(lineTotalDisp, invCurrency, numeralStyle),
                formatTableAmount(discDisp, invCurrency, numeralStyle),
                formatTableAmount(unitPriceDisp, invCurrency, numeralStyle),
                CurrencyUtils.formatQuantity(item.quantity, numeralStyle),
                item.unit.ifBlank { "قطعة" },
                item.productName,
                if (numeralStyle == NumeralStyle.ARABIC) CurrencyUtils.toArabicDigits((idx + 1).toString()) else (idx + 1).toString()
            )

            for (c in 0 until 7) {
                val l = colBounds[c]
                val r = colBounds[c + 1]
                val textY = y + if (rowH > 24f && c == 5) 3f else (rowH - 14f) / 2f
                drawTextCentered(canvas, rowValues[c], l + 3f, textY, (r - l - 6f).toInt(), bodyPaint)
                if (c > 0) {
                    canvas.drawLine(l, y, l, y + rowH, cellBorderPaint)
                }
            }
            canvas.drawLine(colBounds.first(), y + rowH, colBounds.last(), y + rowH, cellBorderPaint)
            y += rowH
            idx++
        }

        // Outer table frame
        canvas.drawRect(colBounds.first(), startY, colBounds.last(), y, cellBorderPaint)
        return y to idx
    }

    private fun drawTotalsAndWordsSection(
        canvas: Canvas,
        startY: Float,
        invoice: InvoiceEntity,
        invCurrency: CurrencyCode,
        rate: Double,
        tf: Typeface
    ) {
        val subtotalDisp = CurrencyUtils.fromUsd(invoice.subtotalUsd, invCurrency, rate)
        val totalDisp = CurrencyUtils.fromUsd(invoice.totalUsd, invCurrency, rate)
        val paidDisp = CurrencyUtils.fromUsd(invoice.paidUsd, invCurrency, rate)
        val remDisp = CurrencyUtils.fromUsd(invoice.remainingUsd, invCurrency, rate)

        // Right Totals Grid (x = 310..571)
        val gridLeft = 310f
        val midX = 428f
        val gridRight = 571f
        val rowH = 23f

        val rows = listOf(
            Triple("إجمالي قيمة المواد:", formatTableAmount(subtotalDisp, invCurrency, NumeralStyle.LATIN), false),
            Triple("المجموع النهائي:", formatTableAmount(totalDisp, invCurrency, NumeralStyle.LATIN), true),
            Triple("المبلغ المدفوع:", formatTableAmount(paidDisp, invCurrency, NumeralStyle.LATIN), false),
            Triple("المبلغ المتبقي:", formatTableAmount(remDisp, invCurrency, NumeralStyle.LATIN), false)
        )

        val borderPaint = Paint().apply {
            color = navyColor
            strokeWidth = 1.1f
            style = Paint.Style.STROKE
        }
        val navyFill = Paint().apply { color = navyColor }
        val whiteFill = Paint().apply { color = Color.WHITE }
        val goldFill = Paint().apply { color = goldHighlightFill }

        val labelWhite = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(tf, Typeface.BOLD)
            textSize = 10.5f
            color = Color.WHITE
        }
        val labelGold = TextPaint(labelWhite).apply { color = goldTextOnNavy }
        val valDark = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(tf, Typeface.BOLD)
            textSize = 11.5f
            color = inkDark
        }

        var y = startY
        rows.forEach { (lbl, valStr, isHighlight) ->
            canvas.drawRect(midX, y, gridRight, y + rowH, navyFill)
            canvas.drawRect(gridLeft, y, midX, y + rowH, if (isHighlight) goldFill else whiteFill)
            drawTextCentered(
                canvas,
                lbl,
                midX + 4f,
                y + 4f,
                (gridRight - midX - 8f).toInt(),
                if (isHighlight) labelGold else labelWhite
            )
            drawTextCentered(
                canvas,
                valStr,
                gridLeft + 4f,
                y + 4f,
                (midX - gridLeft - 8f).toInt(),
                valDark
            )
            canvas.drawLine(gridLeft, y, gridRight, y, borderPaint)
            canvas.drawLine(midX, y, midX, y + rowH, borderPaint)
            y += rowH
        }
        canvas.drawRect(gridLeft, startY, gridRight, y, borderPaint)

        // Left Card: المبلغ المستحق كتابة:
        val wordsRect = RectF(24f, startY + 12f, 292f, startY + 80f)
        canvas.drawRoundRect(wordsRect, 8f, 8f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
        canvas.drawRoundRect(wordsRect, 8f, 8f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = navyColor
            style = Paint.Style.STROKE
            strokeWidth = 1.2f
        })
        val wordsHeaderPath = Path().apply {
            addRoundRect(
                RectF(wordsRect.left, wordsRect.top, wordsRect.right, wordsRect.top + 25f),
                floatArrayOf(8f, 8f, 8f, 8f, 0f, 0f, 0f, 0f),
                Path.Direction.CW
            )
        }
        canvas.drawPath(wordsHeaderPath, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = navyColor })
        drawTextCentered(
            canvas,
            "المبلغ المستحق كتابة:",
            wordsRect.left + 8f,
            wordsRect.top + 4f,
            (wordsRect.width() - 16f).toInt(),
            labelWhite
        )

        val wordsText = ArabicNumberToWords.formatCurrencyInWords(totalDisp, invCurrency)
        val wordsBodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(tf, Typeface.BOLD)
            textSize = 11f
            color = inkDark
        }
        drawTextCentered(
            canvas,
            wordsText,
            wordsRect.left + 10f,
            wordsRect.top + 34f,
            (wordsRect.width() - 20f).toInt(),
            wordsBodyPaint
        )
    }

    private fun drawSignaturesStampAndNotes(
        canvas: Canvas,
        startY: Float,
        invType: InvoiceType,
        manualOptions: InvoiceManualPrintOptions,
        storeName: String,
        storeAddress: String,
        notes: String,
        tf: Typeface
    ) {
        val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = navyColor }
        val pillText = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(tf, Typeface.BOLD)
            textSize = 11f
            color = Color.WHITE
        }
        val namePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(tf, Typeface.BOLD)
            textSize = 10.5f
            color = inkDark
        }
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkDark
            strokeWidth = 1.1f
        }
        val boxStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = borderNavy
            style = Paint.Style.STROKE
            strokeWidth = 0.9f
            alpha = 110
        }

        if (manualOptions.showSignatureBoxes) {
            // Right: Blank Seller Signature Box (optional manual label only, zero auto-squiggles)
            val sellerPill = RectF(416f, startY, 571f, startY + 22f)
            canvas.drawRoundRect(sellerPill, 5f, 5f, pillPaint)
            drawTextCentered(canvas, "توقيع البائع", sellerPill.left + 4f, sellerPill.top + 3f, 147, pillText)

            val sellerSigBox = RectF(416f, startY + 25f, 571f, startY + 80f)
            canvas.drawRoundRect(sellerSigBox, 5f, 5f, boxStrokePaint)
            val sellerSub = manualOptions.manualSellerSignatureLabel.trim()
                .ifBlank { manualOptions.manualSellerName.trim() }
            if (sellerSub.isNotBlank()) {
                drawTextCentered(canvas, sellerSub, sellerSigBox.left + 4f, startY + 28f, 147, namePaint)
            }
            val sellerLineY = startY + 71f
            canvas.drawLine(426f, sellerLineY, 561f, sellerLineY, linePaint)

            // Left: Blank Buyer / Supplier Signature Box (zero auto-squiggles)
            val buyerPill = RectF(24f, startY, 179f, startY + 22f)
            canvas.drawRoundRect(buyerPill, 5f, 5f, pillPaint)
            val buyerSigTitle = if (invType == InvoiceType.PURCHASE || invType == InvoiceType.PURCHASE_RETURN) "توقيع المورّد" else "توقيع المشتري"
            drawTextCentered(canvas, buyerSigTitle, buyerPill.left + 4f, buyerPill.top + 3f, 147, pillText)

            val buyerSigBox = RectF(24f, startY + 25f, 179f, startY + 80f)
            canvas.drawRoundRect(buyerSigBox, 5f, 5f, boxStrokePaint)
            val buyerSub = manualOptions.manualBuyerSignatureLabel.trim()
            if (buyerSub.isNotBlank()) {
                drawTextCentered(canvas, buyerSub, buyerSigBox.left + 4f, startY + 28f, 147, namePaint)
            }
            val buyerLineY = startY + 71f
            canvas.drawLine(34f, buyerLineY, 169f, buyerLineY, linePaint)
        }

        // Center: Official Oval Blue Store Stamp (kept intact)
        drawOfficialBlueStamp(
            canvas = canvas,
            cx = 298f,
            cy = startY + 46f,
            storeName = storeName,
            storeAddress = storeAddress,
            tf = tf
        )

        // Notes Pill + Gold Horizontal Rule
        val notesY = startY + 98f
        val notesPill = RectF(472f, notesY, 571f, notesY + 20f)
        canvas.drawRoundRect(notesPill, 10f, 10f, pillPaint)
        val notesTitle = TextPaint(pillText).apply { textSize = 9.5f }
        drawTextCentered(canvas, "ملاحظات إضافية:", notesPill.left + 4f, notesPill.top + 3f, 91, notesTitle)
        canvas.drawLine(24f, notesY + 10f, notesPill.left - 8f, notesY + 10f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = goldColor
            strokeWidth = 1.2f
        })
        if (notes.isNotBlank()) {
            val notesBodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = tf
                textSize = 9.5f
                color = inkDark
            }
            drawTextRtlRight(canvas, notes, 28f, notesY - 5f, 434, notesBodyPaint)
        }
    }

    private fun drawOfficialBlueStamp(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        storeName: String,
        storeAddress: String,
        tf: Typeface
    ) {
        canvas.save()
        canvas.rotate(-5.5f, cx, cy)

        val outerRx = 72f
        val outerRy = 41f
        val innerRx = 66f
        val innerRy = 35f

        val outerRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = stampBlue
            style = Paint.Style.STROKE
            strokeWidth = 2.2f
            pathEffect = DashPathEffect(floatArrayOf(12f, 1.5f, 5f, 1.2f), 0f)
        }
        val innerRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = stampBlue
            style = Paint.Style.STROKE
            strokeWidth = 1.2f
        }
        canvas.drawOval(RectF(cx - outerRx, cy - outerRy, cx + outerRx, cy + outerRy), outerRing)
        canvas.drawOval(RectF(cx - innerRx, cy - innerRy, cx + innerRx, cy + innerRy), innerRing)

        // Curved Top Arc Text: storeName
        val topArcPath = Path().apply {
            addArc(RectF(cx - 56f, cy - 31f, cx + 56f, cy + 25f), 205f, 130f)
        }
        val arcTopPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = stampBlue
            typeface = Typeface.create(tf, Typeface.BOLD)
            textSize = 10.5f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawTextOnPath(storeName, topArcPath, 0f, 0f, arcTopPaint)

        // Curved Bottom Arc Text: address
        val botArcPath = Path().apply {
            addArc(RectF(cx - 57f, cy - 26f, cx + 57f, cy + 32f), 155f, -130f)
        }
        val arcBotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = stampBlue
            typeface = Typeface.create(tf, Typeface.BOLD)
            textSize = 8.2f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawTextOnPath(storeAddress, botArcPath, 0f, 0f, arcBotPaint)

        // Two 5-point stars on left & right
        drawStar(canvas, cx - 50f, cy - 1f, 6f, stampBlue)
        drawStar(canvas, cx + 50f, cy - 1f, 6f, stampBlue)

        // Mini house roof + MAMO inside center of stamp
        val miniRoof = Path().apply {
            moveTo(cx - 17f, cy - 8f)
            lineTo(cx, cy - 17f)
            lineTo(cx + 17f, cy - 8f)
            lineTo(cx + 13f, cy - 6f)
            lineTo(cx, cy - 13f)
            lineTo(cx - 13f, cy - 6f)
            close()
        }
        val stampFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = stampBlue }
        canvas.drawPath(miniRoof, stampFill)
        canvas.drawRect(cx - 3f, cy - 10f, cx + 3f, cy - 5f, stampFill)

        val mamoStampPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = stampBlue
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textSize = 12f
            letterSpacing = 0.08f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("MAMO", cx, cy + 5f, mamoStampPaint)
        canvas.drawLine(cx - 35f, cy + 7f, cx - 18f, cy + 7f, innerRing)
        canvas.drawLine(cx + 18f, cy + 7f, cx + 35f, cy + 7f, innerRing)

        val stampTagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = stampBlue
            typeface = Typeface.create(tf, Typeface.BOLD)
            textSize = 8.2f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("ختم رسمي معتمد", cx, cy + 17f, stampTagPaint)

        canvas.restore()
    }

    private fun drawStar(canvas: Canvas, cx: Float, cy: Float, radius: Float, color: Int) {
        val path = Path()
        val innerR = radius * 0.42f
        for (i in 0 until 10) {
            val angle = Math.toRadians(-90.0 + i * 36.0)
            val r = if (i % 2 == 0) radius else innerR
            val x = cx + (r * cos(angle)).toFloat()
            val y = cy + (r * sin(angle)).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
    }

    private fun drawFooterSection(
        canvas: Canvas,
        pageWidth: Int,
        pageHeight: Int,
        footerMsg: String,
        tf: Typeface
    ) {
        val footerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(tf, Typeface.BOLD)
            textSize = 12f
            color = navyColor
        }
        drawTextCentered(canvas, footerMsg, 90f, pageHeight - 58f, pageWidth - 180, footerPaint)
        drawBottomCornerRibbons(canvas, pageWidth, pageHeight)
    }

    private fun drawBottomCornerRibbons(canvas: Canvas, pageWidth: Int, pageHeight: Int) {
        val w = pageWidth.toFloat()
        val h = pageHeight.toFloat()
        val navyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = navyColor }
        val goldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = goldColor }

        // Left angled navy + gold trapezoid wing
        val leftNavy = Path().apply {
            moveTo(0f, h - 22f)
            lineTo(135f, h - 22f)
            lineTo(175f, h)
            lineTo(0f, h)
            close()
        }
        canvas.drawPath(leftNavy, navyPaint)

        val leftGold = Path().apply {
            moveTo(135f, h - 22f)
            lineTo(222f, h - 22f)
            lineTo(256f, h)
            lineTo(175f, h)
            close()
        }
        canvas.drawPath(leftGold, goldPaint)

        // Right angled navy + gold trapezoid wing
        val rightNavy = Path().apply {
            moveTo(w, h - 22f)
            lineTo(w - 135f, h - 22f)
            lineTo(w - 175f, h)
            lineTo(w, h)
            close()
        }
        canvas.drawPath(rightNavy, navyPaint)

        val rightGold = Path().apply {
            moveTo(w - 135f, h - 22f)
            lineTo(w - 222f, h - 22f)
            lineTo(w - 256f, h)
            lineTo(w - 175f, h)
            close()
        }
        canvas.drawPath(rightGold, goldPaint)
    }

    private fun formatTableAmount(amount: Double, currency: CurrencyCode, numeralStyle: NumeralStyle): String {
        val formatted = ArabicNumberToWords.formatInvoiceMoney(amount, currency)
        return if (numeralStyle == NumeralStyle.ARABIC) CurrencyUtils.toArabicDigits(formatted) else formatted
    }

    fun generateTextReportPdf(
        fileName: String,
        title: String,
        lines: List<String>,
        settings: StoreSettingsEntity
    ): File {
        val outDir = File(context.filesDir, "invoices").apply { mkdirs() }
        val safeName = fileName.replace(Regex("[^a-zA-Z0-9._\\-]"), "_").ifBlank { "report.pdf" }
        val file = File(outDir, safeName)
        val pdf = PdfDocument()
        try {
            val pageWidth = 595
            val pageHeight = 842
            val tf = cairoTypeface()
            val headerPaint = Paint().apply { color = navyColor }
            val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = Typeface.create(tf, Typeface.BOLD)
                textSize = 16f
                color = Color.WHITE
            }
            val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = tf
                textSize = 11f
                color = inkDark
            }

            var pageNum = 1
            var page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
            var canvas = page.canvas
            canvas.drawRect(0f, 0f, pageWidth.toFloat(), 64f, headerPaint)
            drawTextRtlRight(canvas, "${settings.storeName} — $title", 36f, 18f, pageWidth - 72, titlePaint)
            var y = 84f

            for (line in lines) {
                if (y > pageHeight - 48f) {
                    pdf.finishPage(page)
                    pageNum++
                    page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
                    canvas = page.canvas
                    y = 40f
                }
                drawTextRtlRight(canvas, line, 36f, y, pageWidth - 72, bodyPaint)
                y += 22f
            }
            pdf.finishPage(page)
            FileOutputStream(file).use { pdf.writeTo(it) }
        } finally {
            runCatching { pdf.close() }
        }
        return file
    }

    fun shareFile(
        file: File,
        mimeType: String = "application/pdf",
        chooserTitle: String = "مشاركة الفاتورة"
    ): Result<Unit> = runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri(file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val activity = activeActivityProvider()?.takeIf { !it.isFinishing && !it.isDestroyed }
        val chooser = Intent.createChooser(intent, chooserTitle)
        if (activity != null) {
            activity.startActivity(chooser)
        } else {
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
        }
    }

    private fun openPdfViewerOrShare(file: File): Result<String> {
        val viewAttempt = runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/pdf")
                clipData = ClipData.newRawUri(file.name, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val activity = activeActivityProvider()?.takeIf { !it.isFinishing && !it.isDestroyed }
            if (activity != null) {
                activity.startActivity(viewIntent)
            } else {
                viewIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(viewIntent)
            }
            "تم فتح الفاتورة كملف PDF للطباعة أو الحفظ"
        }
        if (viewAttempt.isSuccess) return viewAttempt

        return shareFile(file, "application/pdf", "طباعة / مشاركة الفاتورة PDF")
            .map { "تم تجهيز الفاتورة كملف PDF للمشاركة والطباعة" }
    }

    fun printPdfViaAndroidPrintManager(
        file: File,
        jobName: String,
        activity: Activity? = null
    ): Result<String> {
        if (!file.exists() || file.length() <= 0L) {
            return Result.failure(IllegalStateException("ملف الفاتورة غير جاهز للطباعة"))
        }

        val targetActivity = (activity ?: activeActivityProvider())
            ?.takeIf { !it.isFinishing && !it.isDestroyed }
        if (targetActivity == null) {
            return openPdfViewerOrShare(file)
        }

        val printResult = runCatching {
            val printManager = targetActivity.getSystemService(Context.PRINT_SERVICE) as? PrintManager
                ?: throw IllegalStateException("خدمة الطباعة غير متاحة على هذا الجهاز")
            val adapter = object : PrintDocumentAdapter() {
                override fun onLayout(
                    oldAttributes: PrintAttributes?,
                    newAttributes: PrintAttributes,
                    cancellationSignal: CancellationSignal?,
                    callback: LayoutResultCallback,
                    extras: Bundle?
                ) {
                    if (cancellationSignal?.isCanceled == true) {
                        callback.onLayoutCancelled()
                        return
                    }
                    val info = PrintDocumentInfo.Builder(file.name)
                        .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                        .setPageCount(PrintDocumentInfo.PAGE_COUNT_UNKNOWN)
                        .build()
                    callback.onLayoutFinished(info, true)
                }

                override fun onWrite(
                    pages: Array<out PageRange>?,
                    destination: ParcelFileDescriptor,
                    cancellationSignal: CancellationSignal?,
                    callback: WriteResultCallback
                ) {
                    if (cancellationSignal?.isCanceled == true) {
                        callback.onWriteCancelled()
                        return
                    }
                    try {
                        FileInputStream(file).use { input ->
                            FileOutputStream(destination.fileDescriptor).use { output ->
                                input.copyTo(output)
                                output.flush()
                            }
                        }
                        callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                    } catch (e: Throwable) {
                        callback.onWriteFailed(e.localizedMessage ?: "تعذّر تجهيز ملف الطباعة")
                    }
                }
            }
            printManager.print(jobName, adapter, PrintAttributes.Builder().build())
            "تم فتح نافذة الطباعة"
        }

        return if (printResult.isSuccess) {
            printResult
        } else {
            openPdfViewerOrShare(file)
        }
    }

    private fun drawTextCentered(
        canvas: Canvas,
        text: String,
        x: Float,
        y: Float,
        width: Int,
        paint: TextPaint
    ) {
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width.coerceAtLeast(10))
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_RTL)
            .setIncludePad(false)
            .build()
        canvas.save()
        canvas.translate(x, y)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun drawTextRtlRight(
        canvas: Canvas,
        text: String,
        x: Float,
        y: Float,
        width: Int,
        paint: TextPaint
    ) {
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width.coerceAtLeast(10))
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setTextDirection(TextDirectionHeuristics.RTL)
            .setIncludePad(false)
            .build()
        canvas.save()
        canvas.translate(x, y)
        layout.draw(canvas)
        canvas.restore()
    }
}
