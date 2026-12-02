package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.InvoiceEntity
import com.example.data.local.InvoiceItemEntity
import com.example.data.local.StoreSettingsEntity
import com.example.domain.model.CurrencyCode
import com.example.domain.model.NumeralStyle
import com.example.utils.ArabicNumberToWords
import com.example.utils.PdfInvoiceGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ArabicNumberToWordsAndInvoicePdfTest {

    @Test
    fun `formatCurrencyInWords matches reference USD and SYP values`() {
        assertEquals(
            "فقط ثمانية وأربعون دولاراً أمريكياً لا غير..",
            ArabicNumberToWords.formatCurrencyInWords(48.0, CurrencyCode.USD)
        )
        assertEquals(
            "فقط دولار أمريكي واحد لا غير..",
            ArabicNumberToWords.formatCurrencyInWords(1.0, CurrencyCode.USD)
        )
        assertEquals(
            "فقط دولاران أمريكيان لا غير..",
            ArabicNumberToWords.formatCurrencyInWords(2.0, CurrencyCode.USD)
        )
        assertEquals(
            "فقط خمسة دولارات أمريكية لا غير..",
            ArabicNumberToWords.formatCurrencyInWords(5.0, CurrencyCode.USD)
        )
        assertEquals(
            "فقط مئة دولار أمريكي لا غير..",
            ArabicNumberToWords.formatCurrencyInWords(100.0, CurrencyCode.USD)
        )
        assertEquals(
            "فقط ألف ومئتان وخمسون دولاراً أمريكياً وخمسون سنتاً لا غير..",
            ArabicNumberToWords.formatCurrencyInWords(1250.50, CurrencyCode.USD)
        )
        assertEquals(
            "فقط مئة وخمسون ألف ليرة سورية لا غير..",
            ArabicNumberToWords.formatCurrencyInWords(150000.0, CurrencyCode.SYP)
        )
        assertEquals(
            "فقط صفر ليرة سورية لا غير..",
            ArabicNumberToWords.formatCurrencyInWords(0.0, CurrencyCode.SYP)
        )
    }

    @Test
    fun `formatInvoiceMoney and date time helpers format accurately`() {
        assertEquals("$10.00", ArabicNumberToWords.formatInvoiceMoney(10.0, CurrencyCode.USD))
        assertEquals("$0.00", ArabicNumberToWords.formatInvoiceMoney(0.0, CurrencyCode.USD))
        assertEquals("15,000 ل.س", ArabicNumberToWords.formatInvoiceMoney(15000.0, CurrencyCode.SYP))

        val cal = Calendar.getInstance().apply {
            set(2026, Calendar.NOVEMBER, 29, 16, 35, 0)
            set(Calendar.MILLISECOND, 0)
        }
        assertEquals("29/11/2026", ArabicNumberToWords.formatInvoiceDate(cal.timeInMillis))
        assertEquals("04:35 م", ArabicNumberToWords.formatInvoiceTimeAr(cal.timeInMillis))
    }

    @Test
    fun `renderInvoiceDocument renders 5 item reference invoice with signature navy gold and stamp regions`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val generator = PdfInvoiceGenerator(context)
        val cal = Calendar.getInstance().apply {
            set(2026, Calendar.NOVEMBER, 29, 16, 35, 0)
        }

        val invoice = InvoiceEntity(
            id = "inv_ref_1",
            invoiceNumber = "INV-2026-0001",
            invoiceType = "SALE",
            partyId = "cust_1",
            partyName = "أحمد محمد علي",
            paymentMethod = "CASH",
            currency = "USD",
            exchangeRateSnapshot = 15000.0,
            subtotalUsd = 48.0,
            discountUsd = 0.0,
            totalUsd = 48.0,
            paidUsd = 50.0,
            remainingUsd = 0.0,
            totalProfitUsd = 14.0,
            notes = "",
            createdAt = cal.timeInMillis
        )

        val items = listOf(
            InvoiceItemEntity("i1", "inv_ref_1", "p1", "مفك براغي كبير", "قطعة", 2.0, 3.0, 5.0, 0.0, 10.0, 4.0),
            InvoiceItemEntity("i2", "inv_ref_1", "p2", "شريط قياس 5 متر", "قطعة", 1.0, 4.5, 7.0, 0.0, 7.0, 2.5),
            InvoiceItemEntity("i3", "inv_ref_1", "p3", "مفتاح انجليزي", "قطعة", 1.0, 7.0, 10.0, 0.0, 10.0, 3.0),
            InvoiceItemEntity("i4", "inv_ref_1", "p4", "مسمار عادي", "كرتون", 1.0, 11.0, 15.0, 0.0, 15.0, 4.0),
            InvoiceItemEntity("i5", "inv_ref_1", "p5", "لاصق قوي", "قطعة", 2.0, 2.0, 3.0, 0.0, 6.0, 2.0)
        )

        val settings = StoreSettingsEntity(
            storeName = "متجر خردوات المامو",
            ownerName = "أحمد نوار المامو",
            address = "حلب - الميسر - مقابل شارع السلطان",
            receiptFooter = "نشْكركم على ثقتكم بمتجر خردوات المامو"
        )

        val renderedBitmaps = mutableListOf<Bitmap>()
        try {
            val pageCount = generator.renderInvoiceDocument(
                invoice = invoice,
                items = items,
                settings = settings,
                numeralStyle = NumeralStyle.LATIN,
                partyPhone = "0933123456",
                partyAddress = "حلب - الميسر",
                onStartPage = { _, w, h ->
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    renderedBitmaps += bmp
                    Canvas(bmp)
                },
                onFinishPage = {}
            )

            assertEquals("5-item reference invoice must fit on 1 A4 page", 1, pageCount)
            val bmp = renderedBitmaps.single()

            // Verify key visual landmarks from the reference design were actually painted:
            val navy = Color.parseColor("#0E2C52")
            val goldHighlight = Color.parseColor("#E8CA7A")
            val stampBlue = Color.parseColor("#1D4ED8")

            // 1. Center ornate "فاتورة مبيعات" plaque is Navy
            assertEquals("Center invoice banner should be navy", navy, bmp.getPixel(297, 138))
            // 2. Items table header bar is Navy
            assertEquals("Items table header should be navy", navy, bmp.getPixel(300, 298))
            // 3. Gold highlight row ("المجموع النهائي:") in totals grid (summaryY = 443, row 1 y = 466..489, x = 310..428)
            assertEquals("Final total cell should be gold highlighted", goldHighlight, bmp.getPixel(330, 476))
            // 4. Bottom left & right corner navy ribbons
            assertEquals("Bottom-left corner ribbon should be navy", navy, bmp.getPixel(40, 832))
            assertEquals("Bottom-right corner ribbon should be navy", navy, bmp.getPixel(555, 832))
            // 5. Stamp region contains Royal Blue pixels (#1D4ED8)
            var foundBlueStamp = false
            for (y in 595..680 step 2) {
                for (x in 220..375 step 2) {
                    if (bmp.getPixel(x, y) == stampBlue) {
                        foundBlueStamp = true
                        break
                    }
                }
                if (foundBlueStamp) break
            }
            assertTrue("Center oval stamp must render blue pixels", foundBlueStamp)
        } finally {
            renderedBitmaps.forEach { it.recycle() }
        }
    }

    @Test
    fun `renderInvoiceDocument paginates 35 item invoice across multiple pages cleanly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val generator = PdfInvoiceGenerator(context)

        val invoice = InvoiceEntity(
            id = "inv_multi_1",
            invoiceNumber = "INV-2026-0099",
            invoiceType = "SALE",
            partyId = "cust_2",
            partyName = "ورشة الإعمار",
            paymentMethod = "DEBT",
            currency = "USD",
            exchangeRateSnapshot = 15000.0,
            subtotalUsd = 350.0,
            discountUsd = 0.0,
            totalUsd = 350.0,
            paidUsd = 100.0,
            remainingUsd = 250.0,
            totalProfitUsd = 70.0,
            notes = "دفعة أولى والباقي خلال أسبوع"
        )

        val items = (1..35).map { idx ->
            InvoiceItemEntity(
                id = "m_$idx",
                invoiceId = "inv_multi_1",
                productId = "pm_$idx",
                productName = "مادة خردوات رقم $idx عالية الجودة للتركيب",
                unit = "قطعة",
                quantity = 1.0,
                unitCostUsdSnapshot = 8.0,
                unitPriceUsdSnapshot = 10.0,
                discountUsd = 0.0,
                lineTotalUsd = 10.0,
                lineProfitUsd = 2.0
            )
        }

        val settings = StoreSettingsEntity(
            storeName = "متجر خردوات المامو",
            ownerName = "أحمد نوار المامو",
            address = "حلب - الميسر - مقابل شارع السلطان"
        )

        val renderedBitmaps = mutableListOf<Bitmap>()
        try {
            val pageCount = generator.renderInvoiceDocument(
                invoice = invoice,
                items = items,
                settings = settings,
                numeralStyle = NumeralStyle.LATIN,
                partyPhone = "0944556677",
                partyAddress = "حلب - الجميلية",
                onStartPage = { _, w, h ->
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    renderedBitmaps += bmp
                    Canvas(bmp)
                },
                onFinishPage = {}
            )

            assertTrue("35 items must paginate across at least 2 pages, got $pageCount", pageCount >= 2)
            assertEquals(pageCount, renderedBitmaps.size)
        } finally {
            renderedBitmaps.forEach { it.recycle() }
        }
    }
}
