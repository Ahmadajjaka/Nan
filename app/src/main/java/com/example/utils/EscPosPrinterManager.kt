package com.example.utils

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbManager
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.data.local.InvoiceEntity
import com.example.data.local.InvoiceItemEntity
import com.example.data.local.StoreSettingsEntity
import com.example.data.preferences.PrinterConfig
import com.example.domain.model.CurrencyCode
import com.example.domain.model.CurrencyUtils
import com.example.domain.model.InvoiceType
import com.example.domain.model.NumeralStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.UUID

class EscPosPrinterManager(private val context: Context) {

    private fun cairoTypeface(): Typeface =
        runCatching { ResourcesCompat.getFont(context, R.font.cairo) }.getOrNull() ?: Typeface.DEFAULT

    /**
     * Renders an Arabic receipt as a crisp monochrome bitmap (384px for 58mm or 576px for 80mm)
     * so any ESC/POS thermal printer prints Arabic connected letters accurately without codepage issues.
     */
    fun renderReceiptBitmap(
        invoice: InvoiceEntity?,
        items: List<InvoiceItemEntity>,
        settings: StoreSettingsEntity,
        paperWidthMm: Int,
        numeralStyle: NumeralStyle,
        manualOptions: InvoiceManualPrintOptions = InvoiceManualPrintOptions()
    ): Bitmap {
        val widthPx = if (paperWidthMm <= 58) 384 else 576
        val tf = cairoTypeface()
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(tf, Typeface.BOLD)
            textSize = if (paperWidthMm <= 58) 24f else 28f
            color = Color.BLACK
        }
        val boldPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(tf, Typeface.BOLD)
            textSize = if (paperWidthMm <= 58) 18f else 21f
            color = Color.BLACK
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = tf
            textSize = if (paperWidthMm <= 58) 17f else 19f
            color = Color.BLACK
        }

        val lines = mutableListOf<Pair<String, TextPaint>>()
        lines += settings.storeName to titlePaint
        if (settings.phone.isNotBlank()) lines += "هاتف: ${settings.phone}" to bodyPaint
        lines += "--------------------------------" to bodyPaint

        if (invoice == null) {
            lines += "طباعة تجريبية للطابعة الحرارية (${paperWidthMm}mm)" to boldPaint
            lines += "دعم العربية من اليمين إلى اليسار ممتاز" to bodyPaint
            lines += "1,250,000 SYP / $83.33 USD" to boldPaint
        } else {
            val type = InvoiceType.fromString(invoice.invoiceType)
            val curr = CurrencyCode.fromString(invoice.currency)
            val rate = invoice.exchangeRateSnapshot
            val isPurchase = type == InvoiceType.PURCHASE || type == InvoiceType.PURCHASE_RETURN
            lines += "${type.labelAr} #${invoice.invoiceNumber}" to boldPaint
            lines += "التاريخ: ${CurrencyUtils.formatDateTime(invoice.createdAt, numeralStyle)}" to bodyPaint
            lines += "${if (isPurchase) "المورّد" else "العميل"}: ${invoice.partyName}" to bodyPaint
            if (manualOptions.manualSellerName.isNotBlank()) {
                lines += "البائع: ${manualOptions.manualSellerName.trim()}" to bodyPaint
            }
            lines += "--------------------------------" to bodyPaint
            for (item in items) {
                val qty = CurrencyUtils.formatQuantity(item.quantity, numeralStyle)
                val tot = CurrencyUtils.formatAmount(
                    CurrencyUtils.fromUsd(item.lineTotalUsd, curr, rate),
                    curr,
                    numeralStyle
                )
                lines += item.productName to boldPaint
                lines += "  $qty ${item.unit}  ×  $tot" to bodyPaint
            }
            lines += "--------------------------------" to bodyPaint
            val totalStr = CurrencyUtils.formatAmount(CurrencyUtils.fromUsd(invoice.totalUsd, curr, rate), curr, numeralStyle)
            val paidStr = CurrencyUtils.formatAmount(CurrencyUtils.fromUsd(invoice.paidUsd, curr, rate), curr, numeralStyle)
            val remStr = CurrencyUtils.formatAmount(CurrencyUtils.fromUsd(invoice.remainingUsd, curr, rate), curr, numeralStyle)
            lines += "الإجمالي: $totalStr" to titlePaint
            lines += "المدفوع: $paidStr | المتبقي: $remStr" to boldPaint
            lines += "سعر الصرف: 1$ = ${CurrencyUtils.formatAmount(rate, CurrencyCode.SYP, numeralStyle)}" to bodyPaint
            if (manualOptions.showSignatureBoxes) {
                val sellerSigExtra = manualOptions.manualSellerSignatureLabel.trim()
                val buyerSigExtra = manualOptions.manualBuyerSignatureLabel.trim()
                lines += "--------------------------------" to bodyPaint
                lines += (if (sellerSigExtra.isNotBlank()) "توقيع البائع ($sellerSigExtra): ............" else "توقيع البائع: ................") to bodyPaint
                val secondTitle = if (isPurchase) "توقيع المورّد" else "توقيع المشتري"
                lines += (if (buyerSigExtra.isNotBlank()) "$secondTitle ($buyerSigExtra): .........." else "$secondTitle: ...............") to bodyPaint
            }
        }
        lines += "--------------------------------" to bodyPaint
        lines += settings.receiptFooter.ifBlank { "شكراً لتعاملكم معنا" } to bodyPaint

        val padding = 12
        val layouts = lines.map { (text, paint) ->
            StaticLayout.Builder.obtain(text, 0, text.length, paint, widthPx - padding * 2)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setIncludePad(false)
                .build()
        }
        val totalHeight = layouts.sumOf { it.height + 6 } + padding * 2 + 24
        val bitmap = Bitmap.createBitmap(widthPx, totalHeight.coerceAtLeast(100), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        var y = padding.toFloat()
        for (layout in layouts) {
            canvas.save()
            canvas.translate(padding.toFloat(), y)
            layout.draw(canvas)
            canvas.restore()
            y += layout.height + 6f
        }
        return bitmap
    }

    fun bitmapToEscPosRaster(bitmap: Bitmap): ByteArray {
        val width = bitmap.width
        val height = bitmap.height
        val bytesPerLine = (width + 7) / 8
        val out = ByteArrayOutputStream()

        // Initialize printer ESC @
        out.write(byteArrayOf(0x1B, 0x40))
        // GS v 0 m xL xH yL yH
        out.write(
            byteArrayOf(
                0x1D, 0x76, 0x30, 0x00,
                (bytesPerLine and 0xFF).toByte(),
                ((bytesPerLine shr 8) and 0xFF).toByte(),
                (height and 0xFF).toByte(),
                ((height shr 8) and 0xFF).toByte()
            )
        )

        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        for (y in 0 until height) {
            for (xByte in 0 until bytesPerLine) {
                var b = 0
                for (bit in 0 until 8) {
                    val x = xByte * 8 + bit
                    if (x < width) {
                        val c = pixels[y * width + x]
                        val lum = (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000
                        if (lum < 140) {
                            b = b or (1 shl (7 - bit))
                        }
                    }
                }
                out.write(b)
            }
        }
        // Feed 4 lines & partial cut
        out.write(byteArrayOf(0x1B, 0x64, 0x04, 0x1D, 0x56, 0x42, 0x00))
        return out.toByteArray()
    }

    suspend fun printEscPos(
        config: PrinterConfig,
        invoice: InvoiceEntity?,
        items: List<InvoiceItemEntity>,
        settings: StoreSettingsEntity,
        numeralStyle: NumeralStyle,
        manualOptions: InvoiceManualPrintOptions = InvoiceManualPrintOptions()
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val bitmap = renderReceiptBitmap(invoice, items, settings, config.paperWidthMm, numeralStyle, manualOptions)
            val bytes = bitmapToEscPosRaster(bitmap)
            when (config.mode) {
                "THERMAL_WIFI" -> {
                    Socket().use { socket ->
                        socket.connect(InetSocketAddress(config.wifiIp.trim(), config.wifiPort), 4000)
                        socket.getOutputStream().use { it.write(bytes); it.flush() }
                    }
                    Result.success("تمت الطباعة عبر طابعة الشبكة WiFi")
                }
                "THERMAL_BT" -> {
                    sendOverBluetooth(config.bluetoothAddress, bytes)
                    Result.success("تمت الطباعة عبر طابعة البلوتوث")
                }
                "THERMAL_USB" -> {
                    sendOverUsb(bytes)
                    Result.success("تمت الطباعة عبر طابعة USB")
                }
                else -> Result.failure(IllegalStateException("وضع الطباعة الحرارية غير محدد"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    @SuppressLint("MissingPermission")
    fun listPairedBluetoothPrinters(): List<Pair<String, String>> {
        return try {
            val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            manager?.adapter?.bondedDevices?.map { (it.name ?: "طابعة") to it.address } ?: emptyList()
        } catch (_: SecurityException) {
            emptyList()
        }
    }

    @SuppressLint("MissingPermission")
    private fun sendOverBluetooth(address: String, bytes: ByteArray) {
        require(address.isNotBlank()) { "يرجى اختيار طابعة بلوتوث مقترنة من الإعدادات" }
        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            ?: throw IllegalStateException("البلوتوث غير مدعوم على هذا الجهاز")
        val adapter = manager.adapter ?: throw IllegalStateException("البلوتوث غير مفعّل")
        val device = adapter.getRemoteDevice(address)
        val sppUuid = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
        device.createRfcommSocketToServiceRecord(sppUuid).use { socket ->
            socket.connect()
            socket.outputStream.use { it.write(bytes); it.flush() }
        }
    }

    private fun sendOverUsb(bytes: ByteArray) {
        val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager
            ?: throw IllegalStateException("منفذ USB غير متاح")
        val device = usbManager.deviceList.values.firstOrNull { dev ->
            (0 until dev.interfaceCount).any { idx ->
                dev.getInterface(idx).interfaceClass == UsbConstants.USB_CLASS_PRINTER
            }
        } ?: throw IllegalStateException("لم يتم العثور على طابعة USB متصلة")

        val iface = device.getInterface(0)
        val endpoint = (0 until iface.endpointCount)
            .map { iface.getEndpoint(it) }
            .firstOrNull { it.direction == UsbConstants.USB_DIR_OUT }
            ?: throw IllegalStateException("تعذّر العثور على قناة الإرسال لطابعة USB")

        val conn = usbManager.openDevice(device)
            ?: throw IllegalStateException("يرجى منح إذن الوصول لطابعة USB")
        try {
            conn.claimInterface(iface, true)
            conn.bulkTransfer(endpoint, bytes, bytes.size, 5000)
            conn.releaseInterface(iface)
        } finally {
            conn.close()
        }
    }
}
