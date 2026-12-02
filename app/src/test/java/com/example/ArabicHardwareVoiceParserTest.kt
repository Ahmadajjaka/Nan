package com.example

import com.example.data.local.*
import com.example.domain.model.CurrencyCode
import com.example.domain.model.ExpenseEntryType
import com.example.domain.model.PaymentMethod
import com.example.voice.ArabicHardwareVoiceParser
import com.example.voice.VoiceParsedAction
import com.example.voice.VoiceScreenContext
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = AlMamoApp::class)
class ArabicHardwareVoiceParserTest {

    private val categories = listOf(
        CategoryEntity(id = "cat_electrical", name = "كهربائيات"),
        CategoryEntity(id = "cat_plumbing", name = "تمديدات صحية"),
        CategoryEntity(id = "cat_building", name = "مواد بناء"),
        CategoryEntity(id = "cat_small_hardware", name = "خردوات صغيرة")
    )

    private val products = listOf(
        ProductEntity(id = "p1", name = "مفك صليبي كبير", categoryId = "cat_small_hardware", unit = "قطعة", retailPrice = 5.0),
        ProductEntity(id = "p2", name = "سلك كهرباء 2.5 ملم", categoryId = "cat_electrical", unit = "متر", retailPrice = 1.5),
        ProductEntity(id = "p3", name = "مسمار عادي", categoryId = "cat_small_hardware", unit = "كرتون", retailPrice = 15.0)
    )

    private val customers = listOf(
        CustomerEntity(id = "c1", name = "أحمد محمد علي", phone = "0933123456")
    )

    private val suppliers = listOf(
        SupplierEntity(id = "s1", name = "خالد للتجهيزات", phone = "0944112233")
    )

    @Test
    fun `1 POS context parses spoken Arabic numbers, plurals, customer and payment method`() {
        val action = ArabicHardwareVoiceParser.parse(
            context = VoiceScreenContext.POS,
            rawTranscript = "بيع اثنين مفك صليبي و ٣ متر سلك كهرباء للزبون أحمد محمد علي آجل",
            products = products,
            categories = categories,
            customers = customers,
            suppliers = suppliers
        ) as VoiceParsedAction.PosOrderAction

        assertEquals(2, action.lines.size)
        assertEquals("p1", action.lines[0].product.id)
        assertEquals(2.0, action.lines[0].quantity, 0.001)
        assertEquals("p2", action.lines[1].product.id)
        assertEquals(3.0, action.lines[1].quantity, 0.001)
        assertEquals("c1", action.customer?.id)
        assertEquals(PaymentMethod.DEBT, action.paymentMethod)
    }

    @Test
    fun `2 PURCHASE context parses quantity, unit price, currency and supplier`() {
        val action = ArabicHardwareVoiceParser.parse(
            context = VoiceScreenContext.PURCHASE,
            rawTranscript = "شراء ١٠ كرتون مسمار عادي بسعر ١٢ دولار من المورد خالد",
            products = products,
            categories = categories,
            customers = customers,
            suppliers = suppliers
        ) as VoiceParsedAction.PurchaseOrderAction

        assertEquals(1, action.lines.size)
        assertEquals("p3", action.lines[0].product.id)
        assertEquals(10.0, action.lines[0].quantity, 0.001)
        assertEquals(12.0, action.lines[0].customUnitPrice ?: 0.0, 0.001)
        assertEquals("s1", action.supplier?.id)
        assertEquals(CurrencyCode.USD, action.currency)
    }

    @Test
    fun `3 PRODUCT_EDITOR context extracts name, category, unit, prices and stock`() {
        val action = ArabicHardwareVoiceParser.parse(
            context = VoiceScreenContext.PRODUCT_EDITOR,
            rawTranscript = "اسم الصنف مفتاح إنكليزي 12 تصنيف عامة وحدة قطعة سعر شراء ٣ سعر مفرق ٥ كمية ٢٠",
            products = products,
            categories = categories,
            customers = customers,
            suppliers = suppliers
        ) as VoiceParsedAction.ProductDraftAction

        assertTrue(action.name.contains("مفتاح إنكليزي"))
        assertEquals("cat_small_hardware", action.categoryId)
        assertEquals("قطعة", action.unit)
        assertEquals(3.0, action.purchasePrice ?: 0.0, 0.001)
        assertEquals(5.0, action.retailPrice ?: 0.0, 0.001)
        assertEquals(20.0, action.quantity ?: 0.0, 0.001)
    }

    @Test
    fun `4 CATEGORY_MANAGER context parses create, move product, and rename commands`() {
        val createCmd = (ArabicHardwareVoiceParser.parse(
            VoiceScreenContext.CATEGORY_MANAGER,
            "أنشئ تصنيف عدد يدوية",
            products, categories, customers, suppliers
        ) as VoiceParsedAction.CategoryAction).command as VoiceParsedAction.CategoryCommand.CreateCategory
        assertEquals("عدد يدوية", createCmd.name)

        val moveCmd = (ArabicHardwareVoiceParser.parse(
            VoiceScreenContext.CATEGORY_MANAGER,
            "انقل مفك صليبي إلى تصنيف كهربائيات",
            products, categories, customers, suppliers
        ) as VoiceParsedAction.CategoryAction).command as VoiceParsedAction.CategoryCommand.MoveProduct
        assertEquals("p1", moveCmd.product.id)
        assertEquals("cat_electrical", moveCmd.targetCategory.id)

        val renameCmd = (ArabicHardwareVoiceParser.parse(
            VoiceScreenContext.CATEGORY_MANAGER,
            "عدل اسم تصنيف كهربائيات إلى أدوات كهربائية",
            products, categories, customers, suppliers
        ) as VoiceParsedAction.CategoryAction).command as VoiceParsedAction.CategoryCommand.RenameCategory
        assertEquals("cat_electrical", renameCmd.existing.id)
        assertEquals("أدوات كهربائية", renameCmd.newName)
    }

    @Test
    fun `5 INVENTORY, PARTIES and EXPENSES contexts resolve offline mutations cleanly`() {
        val invAction = ArabicHardwareVoiceParser.parse(
            VoiceScreenContext.INVENTORY,
            "تعديل كمية مفك صليبي إلى ٢٥",
            products, categories, customers, suppliers
        ) as VoiceParsedAction.InventoryAction
        assertEquals("p1", invAction.product?.id)
        assertEquals(25.0, invAction.newQuantity ?: 0.0, 0.001)

        val partyAction = ArabicHardwareVoiceParser.parse(
            VoiceScreenContext.PARTIES,
            "زبون جديد محمد العلي هاتف 0933998877 عنوان حلب الميسر",
            products, categories, customers, suppliers
        ) as VoiceParsedAction.PartyAction
        assertTrue(partyAction.isCreate)
        assertFalse(partyAction.isSupplier)
        assertEquals("محمد العلي", partyAction.name)
        assertEquals("0933998877", partyAction.phone)
        assertEquals("حلب الميسر", partyAction.address)

        val expenseAction = ArabicHardwareVoiceParser.parse(
            VoiceScreenContext.EXPENSES,
            "سحب شخصي ٢٠ دولار اليوم",
            products, categories, customers, suppliers
        ) as VoiceParsedAction.ExpenseAction
        assertEquals(ExpenseEntryType.OWNER_WITHDRAWAL, expenseAction.entryType)
        assertEquals(20.0, expenseAction.amount ?: 0.0, 0.001)
        assertEquals(CurrencyCode.USD, expenseAction.currency)
    }
}
