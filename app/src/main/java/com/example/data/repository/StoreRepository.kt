package com.example.data.repository

import android.os.Build
import androidx.room.withTransaction
import com.example.data.local.*
import com.example.data.preferences.AppPreferences
import com.example.domain.model.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import java.util.UUID

data class CartLineDraft(
    val product: ProductEntity,
    val quantity: Double,
    val useWholesaleUnit: Boolean = false,
    val customUnitPriceUsd: Double? = null,
    val discountUsd: Double = 0.0
)

data class DatabaseSearchResult(
    val products: List<ProductEntity> = emptyList(),
    val invoices: List<InvoiceEntity> = emptyList(),
    val customers: List<CustomerEntity> = emptyList(),
    val suppliers: List<SupplierEntity> = emptyList(),
    val expenses: List<ExpenseEntity> = emptyList(),
    val auditLogs: List<AuditLogEntity> = emptyList()
) {
    val totalHits: Int
        get() = products.size + invoices.size + customers.size + suppliers.size + expenses.size + auditLogs.size
}

class StoreRepository(
    private val dbProvider: () -> AlMamoDatabase,
    private val preferences: AppPreferences
) {
    constructor(database: AlMamoDatabase, preferences: AppPreferences) : this({ database }, preferences)

    private val database: AlMamoDatabase get() = dbProvider()
    private val dao: AlMamoDao get() = database.dao()

    fun observeSettings(): Flow<StoreSettingsEntity?> = dao.observeSettings()
    fun observeMembers(): Flow<List<StoreMemberEntity>> = dao.observeMembers()
    fun observeMember(uid: String): Flow<StoreMemberEntity?> = dao.observeMember(uid)
    suspend fun getMemberById(uid: String): StoreMemberEntity? = dao.getMember(uid)
    fun observeCategories(): Flow<List<CategoryEntity>> = dao.observeCategories()
    fun observeProducts(): Flow<List<ProductEntity>> = dao.observeProducts()
    fun observeMovementsForProduct(productId: String): Flow<List<StockMovementEntity>> =
        dao.observeMovementsForProduct(productId)
    fun observeAllMovements(): Flow<List<StockMovementEntity>> = dao.observeAllMovements()
    fun observeExchangeRates(): Flow<List<ExchangeRateEntity>> = dao.observeExchangeRates()
    fun observeLatestExchangeRate(): Flow<ExchangeRateEntity?> = dao.observeLatestExchangeRate()
    fun observeCustomers(): Flow<List<CustomerEntity>> = dao.observeCustomers()
    fun observeSuppliers(): Flow<List<SupplierEntity>> = dao.observeSuppliers()
    fun observeInvoices(): Flow<List<InvoiceEntity>> = dao.observeInvoices()
    fun observeInvoiceItems(invoiceId: String): Flow<List<InvoiceItemEntity>> =
        dao.observeInvoiceItems(invoiceId)
    fun observeAllInvoiceItems(): Flow<List<InvoiceItemEntity>> = dao.observeAllInvoiceItems()
    fun observePayments(): Flow<List<PaymentEntity>> = dao.observePayments()
    fun observePaymentsForParty(partyId: String): Flow<List<PaymentEntity>> =
        dao.observePaymentsForParty(partyId)
    fun observeDebts(): Flow<List<DebtEntity>> = dao.observeDebts()
    fun observeExpenses(): Flow<List<ExpenseEntity>> = dao.observeExpenses()
    fun observeDailySummaries(): Flow<List<DailySummaryEntity>> = dao.observeDailySummaries()
    fun observeMonthlySummaries(): Flow<List<MonthlySummaryEntity>> = dao.observeMonthlySummaries()
    fun observeAuditLogs(): Flow<List<AuditLogEntity>> = dao.observeAuditLogs()
    fun observePendingSyncCount(): Flow<Int> = dao.observePendingSyncCount()
    fun observeCapitalEntries(): Flow<List<CapitalEntryEntity>> = dao.observeCapitalEntries()
    fun observeCashMovements(): Flow<List<CashMovementEntity>> = dao.observeCashMovements()
    fun observeNotifications(): Flow<List<AppNotificationEntity>> = dao.observeNotifications()
    fun observeUnreadNotificationCount(): Flow<Int> = dao.observeUnreadNotificationCount()

    private fun deviceLabel(): String = "${Build.MANUFACTURER} ${Build.MODEL}".trim()

    private suspend fun <T> runDbWriteTransaction(block: suspend () -> T): T {
        val out = AlMamoDatabase.dbWriteGateMutex.withLock {
            database.withTransaction {
                block()
            }
        }
        runCatching { preferences.markLocalDataDirty(true) }
        return out
    }

    private suspend fun enqueue(entityType: String, entityId: String, action: String = "UPSERT", uid: String) {
        val now = System.currentTimeMillis()
        dao.enqueueSync(
            SyncQueueEntity(
                id = "${entityType}_$entityId",
                entityType = entityType,
                entityId = entityId,
                action = action,
                operationId = UUID.randomUUID().toString(),
                createdAt = now,
                updatedAt = now,
                createdBy = uid,
                syncStatus = "PENDING"
            )
        )
    }

    private suspend fun logAudit(
        uid: String,
        actorName: String,
        actionType: String,
        entityType: String,
        entityId: String,
        summary: String
    ) {
        val now = System.currentTimeMillis()
        val logId = UUID.randomUUID().toString()
        dao.insertAuditLog(
            AuditLogEntity(
                id = logId,
                actorUid = uid,
                actorName = actorName,
                deviceModel = deviceLabel(),
                actionType = actionType,
                entityType = entityType,
                entityId = entityId,
                summary = summary,
                createdAt = now,
                updatedAt = now,
                createdBy = uid,
                syncStatus = "PENDING"
            )
        )
        enqueue("audit_logs", logId, "UPSERT", uid)
    }

    suspend fun saveSettings(settings: StoreSettingsEntity, actorUid: String, actorName: String) {
        runDbWriteTransaction {
            val now = System.currentTimeMillis()
            val updated = settings.copy(updatedAt = now, syncStatus = "PENDING")
            dao.upsertSettings(updated)
            enqueue("stores", updated.id, "UPSERT", actorUid)
            logAudit(actorUid, actorName, "UPDATE_SETTINGS", "settings", updated.id, "تحديث إعدادات المتجر")
        }
    }

    suspend fun saveExchangeRate(
        rateSypPerUsd: Double,
        note: String,
        actorUid: String,
        actorName: String,
        dateKey: String = CurrencyUtils.todayDateKey()
    ) {
        require(rateSypPerUsd > 0.0) { "سعر الصرف يجب أن يكون أكبر من صفر" }
        val cleanDate = dateKey.trim().ifBlank { CurrencyUtils.todayDateKey() }
        runDbWriteTransaction {
            val now = System.currentTimeMillis()
            val id = "rate_$cleanDate"
            val entity = ExchangeRateEntity(
                id = id,
                rateSypPerUsd = rateSypPerUsd,
                rateDate = cleanDate,
                note = note,
                createdAt = now,
                updatedAt = now,
                createdBy = actorUid,
                syncStatus = "PENDING"
            )
            dao.insertExchangeRate(entity)
            enqueue("exchange_rates", id, "UPSERT", actorUid)
            logAudit(
                actorUid,
                actorName,
                "SET_EXCHANGE_RATE",
                "exchange_rates",
                id,
                "تحديد سعر الصرف لتاريخ $cleanDate: 1 USD = ${rateSypPerUsd.toLong()} SYP"
            )
        }
    }

    suspend fun getAllCategoriesSnapshot(): List<CategoryEntity> = dao.getAllCategoriesList()

    suspend fun saveCategory(name: String, iconKey: String, actorUid: String, actorName: String): CategoryEntity {
        val cleanName = name.trim()
        require(cleanName.isNotEmpty()) { "اسم الفئة مطلوب" }
        return runDbWriteTransaction {
            val now = System.currentTimeMillis()
            val id = "cat_${UUID.randomUUID().toString().take(8)}"
            val existingCount = dao.getAllCategoriesList().size
            val entity = CategoryEntity(
                id = id,
                name = cleanName,
                iconKey = iconKey,
                sortOrder = existingCount + 1,
                createdAt = now,
                updatedAt = now,
                createdBy = actorUid,
                syncStatus = "PENDING"
            )
            dao.upsertCategory(entity)
            enqueue("categories", id, "UPSERT", actorUid)
            logAudit(actorUid, actorName, "CREATE_CATEGORY", "categories", id, "إضافة فئة: $cleanName")
            entity
        }
    }

    suspend fun renameCategory(categoryId: String, newName: String, actorUid: String, actorName: String) {
        val clean = newName.trim()
        require(clean.isNotEmpty()) { "الاسم الجديد للفئة مطلوب" }
        runDbWriteTransaction {
            val all = dao.getAllCategoriesList()
            val target = all.firstOrNull { it.id == categoryId } ?: return@runDbWriteTransaction
            val now = System.currentTimeMillis()
            dao.upsertCategory(target.copy(name = clean, updatedAt = now, syncStatus = "PENDING"))
            enqueue("categories", target.id, "UPSERT", actorUid)
            logAudit(actorUid, actorName, "RENAME_CATEGORY", "categories", target.id, "تعديل اسم الفئة من ${target.name} إلى $clean")
        }
    }

    suspend fun moveProductToCategory(
        productId: String,
        targetCategoryId: String,
        actorUid: String,
        actorName: String
    ) {
        runDbWriteTransaction {
            val prod = dao.getProductById(productId) ?: return@runDbWriteTransaction
            if (prod.categoryId == targetCategoryId) return@runDbWriteTransaction
            val now = System.currentTimeMillis()
            dao.upsertProduct(prod.copy(categoryId = targetCategoryId, updatedAt = now, syncStatus = "PENDING"))
            enqueue("products", prod.id, "UPSERT", actorUid)
            logAudit(actorUid, actorName, "MOVE_PRODUCT_CATEGORY", "products", prod.id, "نقل ${prod.name} إلى فئة $targetCategoryId")
        }
    }

    suspend fun moveAllCategoryProducts(
        fromCategoryId: String,
        toCategoryId: String,
        actorUid: String,
        actorName: String
    ): Int {
        if (fromCategoryId == toCategoryId) return 0
        var moved = 0
        runDbWriteTransaction {
            val now = System.currentTimeMillis()
            val items = dao.getAllProductsList().filter { it.categoryId == fromCategoryId }
            val updated = items.map { p ->
                moved++
                p.copy(categoryId = toCategoryId, updatedAt = now, syncStatus = "PENDING")
            }
            if (updated.isNotEmpty()) {
                updated.chunked(500).forEach { chunk -> dao.upsertProducts(chunk) }
                updated.forEach { enqueue("products", it.id, "UPSERT", actorUid) }
                logAudit(actorUid, actorName, "MOVE_CATEGORY_PRODUCTS", "categories", toCategoryId, "نقل $moved صنف من الفئة $fromCategoryId إلى $toCategoryId")
            }
        }
        return moved
    }

    suspend fun saveProduct(product: ProductEntity, actorUid: String, actorName: String, isNew: Boolean) {
        runDbWriteTransaction {
            val now = System.currentTimeMillis()
            val toSave = product.copy(
                createdAt = if (isNew) now else product.createdAt,
                updatedAt = now,
                createdBy = if (isNew) actorUid else product.createdBy.ifBlank { actorUid },
                syncStatus = "PENDING"
            )
            dao.upsertProduct(toSave)
            enqueue("products", toSave.id, "UPSERT", actorUid)
            if (isNew && toSave.quantity > 0.0) {
                val movId = UUID.randomUUID().toString()
                dao.insertStockMovement(
                    StockMovementEntity(
                        id = movId,
                        productId = toSave.id,
                        productName = toSave.name,
                        movementType = MovementType.ADJUSTMENT.name,
                        quantityDelta = toSave.quantity,
                        unitCostUsd = toSave.weightedAvgCostUsd,
                        referenceId = toSave.id,
                        note = "رصيد افتتاحي عند إضافة الصنف",
                        createdByName = actorName,
                        createdAt = now,
                        updatedAt = now,
                        createdBy = actorUid,
                        syncStatus = "PENDING"
                    )
                )
                enqueue("stock_movements", movId, "UPSERT", actorUid)
            }
            logAudit(
                actorUid,
                actorName,
                if (isNew) "CREATE_PRODUCT" else "UPDATE_PRODUCT",
                "products",
                toSave.id,
                "${if (isNew) "إضافة" else "تعديل"} صنف: ${toSave.name}"
            )
        }
    }

    suspend fun bulkRepriceProducts(
        categoryId: String?,
        percentageDelta: Double,
        actorUid: String,
        actorName: String
    ): Int {
        var count = 0
        runDbWriteTransaction {
            val now = System.currentTimeMillis()
            val factor = 1.0 + (percentageDelta / 100.0)
            val targets = dao.getAllProductsList().filter {
                categoryId == null || it.categoryId == categoryId
            }
            for (p in targets) {
                val updated = p.copy(
                    retailPrice = (p.retailPrice * factor).coerceAtLeast(0.0),
                    wholesalePrice = (p.wholesalePrice * factor).coerceAtLeast(0.0),
                    updatedAt = now,
                    syncStatus = "PENDING"
                )
                dao.upsertProduct(updated)
                enqueue("products", updated.id, "UPSERT", actorUid)
                count++
            }
            if (count > 0) {
                logAudit(
                    actorUid,
                    actorName,
                    "BULK_REPRICE",
                    "products",
                    categoryId ?: "ALL",
                    "إعادة تسعير جماعية ($count صنف) بنسبة $percentageDelta%"
                )
            }
        }
        return count
    }

    suspend fun recordStocktake(
        productId: String,
        actualQuantity: Double,
        note: String,
        actorUid: String,
        actorName: String
    ) {
        runDbWriteTransaction {
            val product = dao.getProductById(productId) ?: return@runDbWriteTransaction
            val now = System.currentTimeMillis()
            val delta = actualQuantity - product.quantity
            if (kotlin.math.abs(delta) < 0.0001) return@runDbWriteTransaction

            val updatedProduct = product.copy(
                quantity = actualQuantity,
                updatedAt = now,
                syncStatus = "PENDING"
            )
            dao.upsertProduct(updatedProduct)
            enqueue("products", updatedProduct.id, "UPSERT", actorUid)

            val movId = UUID.randomUUID().toString()
            dao.insertStockMovement(
                StockMovementEntity(
                    id = movId,
                    productId = product.id,
                    productName = product.name,
                    movementType = MovementType.STOCKTAKE.name,
                    quantityDelta = delta,
                    unitCostUsd = product.weightedAvgCostUsd,
                    referenceId = movId,
                    note = note.ifBlank { "جرد مخزون فعلي" },
                    createdByName = actorName,
                    createdAt = now,
                    updatedAt = now,
                    createdBy = actorUid,
                    syncStatus = "PENDING"
                )
            )
            enqueue("stock_movements", movId, "UPSERT", actorUid)

            // If stock variance is negative, record inventory loss in daily/monthly summary
            if (delta < 0.0) {
                val lossUsd = kotlin.math.abs(delta) * product.weightedAvgCostUsd
                adjustSummariesForDelta(
                    dateKey = CurrencyUtils.todayDateKey(now),
                    monthKey = CurrencyUtils.monthKey(now),
                    lossesDeltaUsd = lossUsd,
                    actorUid = actorUid
                )
            }

            logAudit(
                actorUid,
                actorName,
                "STOCKTAKE",
                "products",
                product.id,
                "جرد ${product.name}: الفرق $delta"
            )
        }
    }

    suspend fun saveCustomer(customer: CustomerEntity, actorUid: String, actorName: String, isNew: Boolean) {
        runDbWriteTransaction {
            val now = System.currentTimeMillis()
            val entity = customer.copy(
                createdAt = if (isNew) now else customer.createdAt,
                updatedAt = now,
                createdBy = if (isNew) actorUid else customer.createdBy.ifBlank { actorUid },
                syncStatus = "PENDING"
            )
            dao.upsertCustomer(entity)
            enqueue("customers", entity.id, "UPSERT", actorUid)
            logAudit(
                actorUid,
                actorName,
                if (isNew) "CREATE_CUSTOMER" else "UPDATE_CUSTOMER",
                "customers",
                entity.id,
                "${if (isNew) "إضافة" else "تعديل"} زبون: ${entity.name}"
            )
        }
    }

    suspend fun saveSupplier(supplier: SupplierEntity, actorUid: String, actorName: String, isNew: Boolean) {
        runDbWriteTransaction {
            val now = System.currentTimeMillis()
            val entity = supplier.copy(
                createdAt = if (isNew) now else supplier.createdAt,
                updatedAt = now,
                createdBy = if (isNew) actorUid else supplier.createdBy.ifBlank { actorUid },
                syncStatus = "PENDING"
            )
            dao.upsertSupplier(entity)
            enqueue("suppliers", entity.id, "UPSERT", actorUid)
            logAudit(
                actorUid,
                actorName,
                if (isNew) "CREATE_SUPPLIER" else "UPDATE_SUPPLIER",
                "suppliers",
                entity.id,
                "${if (isNew) "إضافة" else "تعديل"} مورّد: ${entity.name}"
            )
        }
    }

    suspend fun createInvoice(
        invoiceType: InvoiceType,
        lines: List<CartLineDraft>,
        partyId: String?,
        partyName: String,
        paymentMethod: PaymentMethod,
        invoiceCurrency: CurrencyCode,
        exchangeRateSnapshot: Double,
        invoiceDiscountInCurrency: Double,
        paidAmountInCurrency: Double,
        dueDate: String,
        notes: String,
        devicePrefix: String,
        actorUid: String,
        actorName: String
    ): InvoiceEntity {
        require(lines.isNotEmpty()) { "السلة فارغة" }
        val invoiceNumber = preferences.nextInvoiceNumber(devicePrefix)

        return runDbWriteTransaction {
            val now = System.currentTimeMillis()
            val dateKey = CurrencyUtils.todayDateKey(now)
            val monthKey = CurrencyUtils.monthKey(now)
            val invoiceId = UUID.randomUUID().toString()
            val operationId = UUID.randomUUID().toString()

            var subtotalUsd = 0.0
            var totalItemProfitUsd = 0.0
            val itemEntities = mutableListOf<InvoiceItemEntity>()

            for (line in lines) {
                val product = dao.getProductById(line.product.id) ?: line.product
                val saleCurrency = CurrencyCode.fromString(product.saleCurrency)
                val defaultUnitPrice = if (line.useWholesaleUnit && product.wholesalePrice > 0) {
                    product.wholesalePrice
                } else {
                    product.retailPrice
                }
                val unitPriceUsd = line.customUnitPriceUsd
                    ?: CurrencyUtils.toUsd(defaultUnitPrice, saleCurrency, exchangeRateSnapshot)

                val unitMultiplier = if (line.useWholesaleUnit && product.unitsPerWholesale > 0) {
                    product.unitsPerWholesale
                } else {
                    1.0
                }
                val baseQty = line.quantity * unitMultiplier
                val unitCostUsd = if (invoiceType == InvoiceType.PURCHASE || invoiceType == InvoiceType.PURCHASE_RETURN) {
                    unitPriceUsd
                } else {
                    product.weightedAvgCostUsd
                }

                val lineGrossUsd = unitPriceUsd * line.quantity
                val lineNetTotalUsd = (lineGrossUsd - line.discountUsd).coerceAtLeast(0.0)
                val lineCostTotalUsd = unitCostUsd * baseQty

                val lineProfitUsd = when (invoiceType) {
                    InvoiceType.SALE -> lineNetTotalUsd - lineCostTotalUsd
                    InvoiceType.SALE_RETURN -> -(lineNetTotalUsd - lineCostTotalUsd)
                    else -> 0.0
                }

                subtotalUsd += lineNetTotalUsd
                totalItemProfitUsd += lineProfitUsd

                // Stock and weighted average cost updates
                val updatedProduct = when (invoiceType) {
                    InvoiceType.SALE -> product.copy(
                        quantity = product.quantity - baseQty,
                        lastSoldAt = now,
                        updatedAt = now,
                        syncStatus = "PENDING"
                    )
                    InvoiceType.SALE_RETURN -> product.copy(
                        quantity = product.quantity + baseQty,
                        updatedAt = now,
                        syncStatus = "PENDING"
                    )
                    InvoiceType.PURCHASE -> {
                        val unitCostPerBase = if (unitMultiplier > 0) unitPriceUsd / unitMultiplier else unitPriceUsd
                        val newAvgCost = CurrencyUtils.calculateWeightedAverageCostUsd(
                            currentQty = product.quantity,
                            currentAvgCostUsd = product.weightedAvgCostUsd,
                            purchasedQty = baseQty,
                            newUnitCostUsd = unitCostPerBase
                        )
                        val purchaseInProductCurr = CurrencyUtils.fromUsd(
                            unitCostPerBase,
                            CurrencyCode.fromString(product.purchaseCurrency),
                            exchangeRateSnapshot
                        )
                        product.copy(
                            quantity = product.quantity + baseQty,
                            purchasePrice = purchaseInProductCurr,
                            weightedAvgCostUsd = newAvgCost,
                            updatedAt = now,
                            syncStatus = "PENDING"
                        )
                    }
                    InvoiceType.PURCHASE_RETURN -> product.copy(
                        quantity = product.quantity - baseQty,
                        updatedAt = now,
                        syncStatus = "PENDING"
                    )
                }
                dao.upsertProduct(updatedProduct)
                enqueue("products", updatedProduct.id, "UPSERT", actorUid)

                val movementType = when (invoiceType) {
                    InvoiceType.SALE -> MovementType.SALE
                    InvoiceType.PURCHASE -> MovementType.PURCHASE
                    InvoiceType.SALE_RETURN, InvoiceType.PURCHASE_RETURN -> MovementType.RETURN
                }
                val qtyDelta = when (invoiceType) {
                    InvoiceType.SALE, InvoiceType.PURCHASE_RETURN -> -baseQty
                    InvoiceType.PURCHASE, InvoiceType.SALE_RETURN -> baseQty
                }
                val movId = UUID.randomUUID().toString()
                dao.insertStockMovement(
                    StockMovementEntity(
                        id = movId,
                        productId = product.id,
                        productName = product.name,
                        movementType = movementType.name,
                        quantityDelta = qtyDelta,
                        unitCostUsd = unitCostUsd,
                        referenceId = invoiceId,
                        note = "${invoiceType.labelAr} #$invoiceNumber",
                        createdByName = actorName,
                        createdAt = now,
                        updatedAt = now,
                        createdBy = actorUid,
                        syncStatus = "PENDING"
                    )
                )
                enqueue("stock_movements", movId, "UPSERT", actorUid)

                val itemId = UUID.randomUUID().toString()
                itemEntities += InvoiceItemEntity(
                    id = itemId,
                    invoiceId = invoiceId,
                    productId = product.id,
                    productName = product.name,
                    unit = if (line.useWholesaleUnit && product.wholesaleUnit.isNotBlank()) product.wholesaleUnit else product.unit,
                    quantity = line.quantity,
                    unitCostUsdSnapshot = unitCostUsd,
                    unitPriceUsdSnapshot = unitPriceUsd,
                    discountUsd = line.discountUsd,
                    lineTotalUsd = lineNetTotalUsd,
                    lineProfitUsd = lineProfitUsd,
                    createdAt = now,
                    updatedAt = now,
                    createdBy = actorUid,
                    syncStatus = "PENDING"
                )
                enqueue("invoice_items", itemId, "UPSERT", actorUid)
            }

            val invoiceDiscountUsd = CurrencyUtils.toUsd(
                invoiceDiscountInCurrency,
                invoiceCurrency,
                exchangeRateSnapshot
            ).coerceAtLeast(0.0)
            val totalUsd = (subtotalUsd - invoiceDiscountUsd).coerceAtLeast(0.0)
            val paidUsd = when (paymentMethod) {
                PaymentMethod.CASH -> totalUsd
                PaymentMethod.DEBT -> 0.0
                PaymentMethod.PARTIAL -> CurrencyUtils.toUsd(
                    paidAmountInCurrency,
                    invoiceCurrency,
                    exchangeRateSnapshot
                ).coerceIn(0.0, totalUsd)
            }
            val remainingUsd = (totalUsd - paidUsd).coerceAtLeast(0.0)
            val finalProfitUsd = when (invoiceType) {
                InvoiceType.SALE -> totalItemProfitUsd - invoiceDiscountUsd
                InvoiceType.SALE_RETURN -> totalItemProfitUsd + invoiceDiscountUsd
                else -> 0.0
            }

            val invoice = InvoiceEntity(
                id = invoiceId,
                invoiceNumber = invoiceNumber,
                invoiceType = invoiceType.name,
                partyId = partyId.orEmpty(),
                partyName = partyName.ifBlank { if (invoiceType == InvoiceType.PURCHASE) "مورّد نقدي" else "زبون نقدي" },
                paymentMethod = paymentMethod.name,
                currency = invoiceCurrency.code,
                exchangeRateSnapshot = exchangeRateSnapshot,
                subtotalUsd = subtotalUsd,
                discountUsd = invoiceDiscountUsd,
                totalUsd = totalUsd,
                paidUsd = paidUsd,
                remainingUsd = remainingUsd,
                totalProfitUsd = finalProfitUsd,
                status = InvoiceStatus.ACTIVE.name,
                notes = notes,
                deviceName = deviceLabel(),
                dateKey = dateKey,
                monthKey = monthKey,
                operationId = operationId,
                createdByName = actorName,
                createdAt = now,
                updatedAt = now,
                createdBy = actorUid,
                syncStatus = "PENDING"
            )
            dao.upsertInvoice(invoice)
            dao.insertInvoiceItems(itemEntities)
            enqueue("invoices", invoice.id, "UPSERT", actorUid)

            // Update party debt balance if remainingUsd > 0
            if (remainingUsd > 0.0001 && !partyId.isNullOrBlank()) {
                when (invoiceType) {
                    InvoiceType.SALE -> {
                        dao.getCustomerById(partyId)?.let { c ->
                            dao.upsertCustomer(c.copy(balanceUsd = c.balanceUsd + remainingUsd, updatedAt = now, syncStatus = "PENDING"))
                            enqueue("customers", c.id, "UPSERT", actorUid)
                        }
                        val debtId = UUID.randomUUID().toString()
                        dao.upsertDebt(
                            DebtEntity(
                                id = debtId,
                                partyType = PartyType.CUSTOMER.name,
                                partyId = partyId,
                                partyName = invoice.partyName,
                                invoiceId = invoice.id,
                                originalAmountUsd = remainingUsd,
                                remainingAmountUsd = remainingUsd,
                                dueDate = dueDate,
                                note = "فاتورة بيع #$invoiceNumber",
                                createdAt = now,
                                updatedAt = now,
                                createdBy = actorUid,
                                syncStatus = "PENDING"
                            )
                        )
                    }
                    InvoiceType.PURCHASE -> {
                        dao.getSupplierById(partyId)?.let { s ->
                            dao.upsertSupplier(s.copy(balanceUsd = s.balanceUsd + remainingUsd, updatedAt = now, syncStatus = "PENDING"))
                            enqueue("suppliers", s.id, "UPSERT", actorUid)
                        }
                        val debtId = UUID.randomUUID().toString()
                        dao.upsertDebt(
                            DebtEntity(
                                id = debtId,
                                partyType = PartyType.SUPPLIER.name,
                                partyId = partyId,
                                partyName = invoice.partyName,
                                invoiceId = invoice.id,
                                originalAmountUsd = remainingUsd,
                                remainingAmountUsd = remainingUsd,
                                dueDate = dueDate,
                                note = "فاتورة شراء #$invoiceNumber",
                                createdAt = now,
                                updatedAt = now,
                                createdBy = actorUid,
                                syncStatus = "PENDING"
                            )
                        )
                    }
                    else -> {}
                }
            }

            // Update Daily & Monthly Aggregate Summaries
            val salesDelta = when (invoiceType) {
                InvoiceType.SALE -> totalUsd
                InvoiceType.SALE_RETURN -> -totalUsd
                else -> 0.0
            }
            val purchasesDelta = when (invoiceType) {
                InvoiceType.PURCHASE -> totalUsd
                InvoiceType.PURCHASE_RETURN -> -totalUsd
                else -> 0.0
            }
            val cashInDelta = when (invoiceType) {
                InvoiceType.SALE -> paidUsd
                InvoiceType.PURCHASE_RETURN -> paidUsd
                else -> 0.0
            }
            val cashOutDelta = when (invoiceType) {
                InvoiceType.PURCHASE -> paidUsd
                InvoiceType.SALE_RETURN -> paidUsd
                else -> 0.0
            }

            if (cashInDelta > 0.0001) {
                dao.insertCashMovement(
                    CashMovementEntity(
                        id = UUID.randomUUID().toString(),
                        movementType = if (invoiceType == InvoiceType.SALE) "SALE_IN" else "RETURN_IN",
                        direction = "IN",
                        amountUsd = cashInDelta,
                        currency = invoiceCurrency.code,
                        exchangeRateSnapshot = exchangeRateSnapshot,
                        referenceType = "invoices",
                        referenceId = invoice.id,
                        title = "${invoiceType.labelAr} #$invoiceNumber",
                        note = invoice.partyName,
                        dateKey = dateKey,
                        createdAt = now,
                        updatedAt = now,
                        createdBy = actorUid
                    )
                )
            }
            if (cashOutDelta > 0.0001) {
                dao.insertCashMovement(
                    CashMovementEntity(
                        id = UUID.randomUUID().toString(),
                        movementType = if (invoiceType == InvoiceType.PURCHASE) "PURCHASE_OUT" else "RETURN_OUT",
                        direction = "OUT",
                        amountUsd = cashOutDelta,
                        currency = invoiceCurrency.code,
                        exchangeRateSnapshot = exchangeRateSnapshot,
                        referenceType = "invoices",
                        referenceId = invoice.id,
                        title = "${invoiceType.labelAr} #$invoiceNumber",
                        note = invoice.partyName,
                        dateKey = dateKey,
                        createdAt = now,
                        updatedAt = now,
                        createdBy = actorUid
                    )
                )
            }

            // Generate local low-stock notification if any sold/adjusted product drops below threshold
            for (line in lines) {
                val latestProd = dao.getProductById(line.product.id) ?: continue
                if (latestProd.quantity <= latestProd.minStockAlert) {
                    dao.insertNotification(
                        AppNotificationEntity(
                            id = "low_stock_${latestProd.id}_${dateKey}",
                            category = "LOW_STOCK",
                            title = "تنبيه مخزون منخفض: ${latestProd.name}",
                            message = "الكمية المتوفرة (${latestProd.quantity}) أقل من أو تساوي الحد الأدنى (${latestProd.minStockAlert})",
                            severity = "WARNING",
                            isRead = false,
                            referenceId = latestProd.id,
                            createdAt = now
                        )
                    )
                }
            }

            adjustSummariesForDelta(
                dateKey = dateKey,
                monthKey = monthKey,
                salesDeltaUsd = salesDelta,
                purchasesDeltaUsd = purchasesDelta,
                grossProfitDeltaUsd = finalProfitUsd,
                cashReceivedDeltaUsd = cashInDelta,
                cashPaidOutDeltaUsd = cashOutDelta,
                invoiceCountDelta = 1,
                actorUid = actorUid
            )

            logAudit(
                actorUid,
                actorName,
                "CREATE_INVOICE",
                "invoices",
                invoice.id,
                "${invoiceType.labelAr} #$invoiceNumber بقيمة ${CurrencyUtils.formatAmount(totalUsd, CurrencyCode.USD)}"
            )
            invoice
        }
        .also { runCatching { preferences.markLocalDataDirty(true) } }
    }

    suspend fun cancelInvoice(invoiceId: String, actorUid: String, actorName: String) {
        runDbWriteTransaction {
            val invoice = dao.getInvoiceById(invoiceId) ?: return@runDbWriteTransaction
            if (invoice.status == InvoiceStatus.CANCELLED.name) return@runDbWriteTransaction
            val now = System.currentTimeMillis()
            val items = dao.getInvoiceItemsByInvoiceId(invoiceId)
            val type = InvoiceType.fromString(invoice.invoiceType)

            // Reverse stock changes
            for (item in items) {
                val product = dao.getProductById(item.productId) ?: continue
                val reverseDelta = when (type) {
                    InvoiceType.SALE, InvoiceType.PURCHASE_RETURN -> item.quantity
                    InvoiceType.PURCHASE, InvoiceType.SALE_RETURN -> -item.quantity
                }
                dao.upsertProduct(
                    product.copy(
                        quantity = product.quantity + reverseDelta,
                        updatedAt = now,
                        syncStatus = "PENDING"
                    )
                )
                enqueue("products", product.id, "UPSERT", actorUid)
                val movId = UUID.randomUUID().toString()
                dao.insertStockMovement(
                    StockMovementEntity(
                        id = movId,
                        productId = product.id,
                        productName = product.name,
                        movementType = MovementType.ADJUSTMENT.name,
                        quantityDelta = reverseDelta,
                        unitCostUsd = item.unitCostUsdSnapshot,
                        referenceId = invoice.id,
                        note = "إلغاء فاتورة #${invoice.invoiceNumber}",
                        createdByName = actorName,
                        createdAt = now,
                        updatedAt = now,
                        createdBy = actorUid,
                        syncStatus = "PENDING"
                    )
                )
                enqueue("stock_movements", movId, "UPSERT", actorUid)
            }

            // Reverse remaining debt
            if (invoice.remainingUsd > 0.0001 && invoice.partyId.isNotBlank()) {
                when (type) {
                    InvoiceType.SALE -> {
                        dao.getCustomerById(invoice.partyId)?.let { c ->
                            dao.upsertCustomer(c.copy(balanceUsd = (c.balanceUsd - invoice.remainingUsd).coerceAtLeast(0.0), updatedAt = now, syncStatus = "PENDING"))
                            enqueue("customers", c.id, "UPSERT", actorUid)
                        }
                    }
                    InvoiceType.PURCHASE -> {
                        dao.getSupplierById(invoice.partyId)?.let { s ->
                            dao.upsertSupplier(s.copy(balanceUsd = (s.balanceUsd - invoice.remainingUsd).coerceAtLeast(0.0), updatedAt = now, syncStatus = "PENDING"))
                            enqueue("suppliers", s.id, "UPSERT", actorUid)
                        }
                    }
                    else -> {}
                }
                dao.getDebtByInvoiceId(invoice.id)?.let { d ->
                    dao.upsertDebt(d.copy(remainingAmountUsd = 0.0, settled = true, deleted = true, updatedAt = now))
                }
            }

            dao.upsertInvoice(
                invoice.copy(
                    status = InvoiceStatus.CANCELLED.name,
                    deleted = true,
                    updatedAt = now,
                    syncStatus = "PENDING"
                )
            )
            enqueue("invoices", invoice.id, "UPSERT", actorUid)

            adjustSummariesForDelta(
                dateKey = invoice.dateKey.ifBlank { CurrencyUtils.todayDateKey(invoice.createdAt) },
                monthKey = invoice.monthKey.ifBlank { CurrencyUtils.monthKey(invoice.createdAt) },
                salesDeltaUsd = if (type == InvoiceType.SALE) -invoice.totalUsd else 0.0,
                purchasesDeltaUsd = if (type == InvoiceType.PURCHASE) -invoice.totalUsd else 0.0,
                grossProfitDeltaUsd = -invoice.totalProfitUsd,
                cashReceivedDeltaUsd = if (type == InvoiceType.SALE) -invoice.paidUsd else 0.0,
                cashPaidOutDeltaUsd = if (type == InvoiceType.PURCHASE) -invoice.paidUsd else 0.0,
                invoiceCountDelta = -1,
                actorUid = actorUid
            )

            logAudit(
                actorUid,
                actorName,
                "CANCEL_INVOICE",
                "invoices",
                invoice.id,
                "إلغاء فاتورة #${invoice.invoiceNumber} مع عكس أثر المخزون والحساب"
            )
        }
    }

    suspend fun recordDebtPayment(
        partyType: PartyType,
        partyId: String,
        partyName: String,
        amountInCurrency: Double,
        currency: CurrencyCode,
        exchangeRate: Double,
        note: String,
        actorUid: String,
        actorName: String
    ) {
        val amountUsd = CurrencyUtils.toUsd(amountInCurrency, currency, exchangeRate)
        require(amountUsd > 0.0) { "المبلغ يجب أن يكون أكبر من صفر" }
        runDbWriteTransaction {
            val now = System.currentTimeMillis()
            val payId = UUID.randomUUID().toString()
            dao.insertPayment(
                PaymentEntity(
                    id = payId,
                    partyType = partyType.name,
                    partyId = partyId,
                    partyName = partyName,
                    amountUsd = amountUsd,
                    currency = currency.code,
                    exchangeRateSnapshot = exchangeRate,
                    note = note,
                    createdAt = now,
                    updatedAt = now,
                    createdBy = actorUid,
                    syncStatus = "PENDING"
                )
            )
            enqueue("payments", payId, "UPSERT", actorUid)

            if (partyType == PartyType.CUSTOMER) {
                dao.getCustomerById(partyId)?.let { c ->
                    dao.upsertCustomer(c.copy(balanceUsd = (c.balanceUsd - amountUsd).coerceAtLeast(0.0), updatedAt = now, syncStatus = "PENDING"))
                    enqueue("customers", c.id, "UPSERT", actorUid)
                }
                dao.insertCashMovement(
                    CashMovementEntity(
                        id = UUID.randomUUID().toString(),
                        movementType = "DEBT_COLLECTION",
                        direction = "IN",
                        amountUsd = amountUsd,
                        currency = currency.code,
                        exchangeRateSnapshot = exchangeRate,
                        referenceType = "payments",
                        referenceId = payId,
                        title = "تحصيل دين من $partyName",
                        note = note,
                        dateKey = CurrencyUtils.todayDateKey(now),
                        createdAt = now,
                        updatedAt = now,
                        createdBy = actorUid
                    )
                )
                adjustSummariesForDelta(
                    dateKey = CurrencyUtils.todayDateKey(now),
                    monthKey = CurrencyUtils.monthKey(now),
                    cashReceivedDeltaUsd = amountUsd,
                    actorUid = actorUid
                )
            } else {
                dao.getSupplierById(partyId)?.let { s ->
                    dao.upsertSupplier(s.copy(balanceUsd = (s.balanceUsd - amountUsd).coerceAtLeast(0.0), updatedAt = now, syncStatus = "PENDING"))
                    enqueue("suppliers", s.id, "UPSERT", actorUid)
                }
                dao.insertCashMovement(
                    CashMovementEntity(
                        id = UUID.randomUUID().toString(),
                        movementType = "SUPPLIER_PAYMENT",
                        direction = "OUT",
                        amountUsd = amountUsd,
                        currency = currency.code,
                        exchangeRateSnapshot = exchangeRate,
                        referenceType = "payments",
                        referenceId = payId,
                        title = "دفعة للمورّد $partyName",
                        note = note,
                        dateKey = CurrencyUtils.todayDateKey(now),
                        createdAt = now,
                        updatedAt = now,
                        createdBy = actorUid
                    )
                )
                adjustSummariesForDelta(
                    dateKey = CurrencyUtils.todayDateKey(now),
                    monthKey = CurrencyUtils.monthKey(now),
                    cashPaidOutDeltaUsd = amountUsd,
                    actorUid = actorUid
                )
            }

            var remainingToApply = amountUsd
            for (debt in dao.getOpenDebtsForParty(partyId)) {
                if (remainingToApply <= 0.0001) break
                val deduction = minOf(debt.remainingAmountUsd, remainingToApply)
                val newRem = (debt.remainingAmountUsd - deduction).coerceAtLeast(0.0)
                dao.upsertDebt(
                    debt.copy(
                        remainingAmountUsd = newRem,
                        settled = newRem <= 0.0001,
                        updatedAt = now
                    )
                )
                remainingToApply -= deduction
            }

            logAudit(
                actorUid,
                actorName,
                "RECORD_PAYMENT",
                "payments",
                payId,
                "تسجيل دفعة (${partyType.labelAr}) $partyName بقيمة ${CurrencyUtils.formatAmount(amountUsd, CurrencyCode.USD)}"
            )
        }
        runCatching { preferences.markLocalDataDirty(true) }
    }

    suspend fun addExpense(
        category: String,
        title: String,
        amount: Double,
        currency: CurrencyCode,
        exchangeRate: Double,
        receiptUri: String,
        note: String,
        actorUid: String,
        actorName: String,
        entryType: ExpenseEntryType = ExpenseEntryType.EXPENSE,
        expenseDateKey: String = CurrencyUtils.todayDateKey(),
        paymentMethod: String = "نقدي"
    ) {
        addExpenseReturningEntity(
            category = category,
            title = title,
            amount = amount,
            currency = currency,
            exchangeRate = exchangeRate,
            receiptUri = receiptUri,
            note = note,
            actorUid = actorUid,
            actorName = actorName,
            entryType = entryType,
            expenseDateKey = expenseDateKey,
            paymentMethod = paymentMethod
        )
    }

    suspend fun addExpenseReturningEntity(
        category: String,
        title: String,
        amount: Double,
        currency: CurrencyCode,
        exchangeRate: Double,
        receiptUri: String,
        note: String,
        actorUid: String,
        actorName: String,
        entryType: ExpenseEntryType = ExpenseEntryType.EXPENSE,
        expenseDateKey: String = CurrencyUtils.todayDateKey(),
        paymentMethod: String = "نقدي"
    ): ExpenseEntity {
        val amountUsd = CurrencyUtils.toUsd(amount, currency, exchangeRate)
        require(amountUsd > 0.0) { "القيمة يجب أن تكون أكبر من صفر" }
        val cleanDate = expenseDateKey.trim().ifBlank { CurrencyUtils.todayDateKey() }
        val cleanPayMethod = paymentMethod.trim().ifBlank { "نقدي" }
        val isCashPayment = cleanPayMethod == "نقدي" || cleanPayMethod.equals("CASH", ignoreCase = true)
        val normalizedNote = if (!isCashPayment && !note.contains("[الدفع:")) {
            listOf(note.trim(), "[الدفع: $cleanPayMethod]").filter { it.isNotBlank() }.joinToString(" • ")
        } else {
            note.trim()
        }
        return runDbWriteTransaction {
            val now = System.currentTimeMillis()
            val monthKey = if (cleanDate.length >= 7) cleanDate.substring(0, 7) else CurrencyUtils.monthKey(now)
            val id = UUID.randomUUID().toString()
            val isWithdrawal = entryType == ExpenseEntryType.OWNER_WITHDRAWAL
            val entity = ExpenseEntity(
                id = id,
                category = category,
                title = title,
                amount = amount,
                currency = currency.code,
                exchangeRateSnapshot = exchangeRate,
                amountUsd = amountUsd,
                expenseDate = cleanDate,
                receiptUri = receiptUri,
                note = normalizedNote,
                entryType = entryType.name,
                createdAt = now,
                updatedAt = now,
                createdBy = actorUid,
                syncStatus = "PENDING"
            )
            dao.upsertExpense(entity)
            enqueue("expenses", id, "UPSERT", actorUid)
            if (isCashPayment) {
                dao.insertCashMovement(
                    CashMovementEntity(
                        id = UUID.randomUUID().toString(),
                        movementType = if (isWithdrawal) "OWNER_WITHDRAWAL" else "EXPENSE_OUT",
                        direction = "OUT",
                        amountUsd = amountUsd,
                        currency = currency.code,
                        exchangeRateSnapshot = exchangeRate,
                        referenceType = "expenses",
                        referenceId = id,
                        title = title,
                        note = "$category • $normalizedNote".trim(' ', '•'),
                        dateKey = cleanDate,
                        createdAt = now,
                        updatedAt = now,
                        createdBy = actorUid
                    )
                )
            }
            adjustSummariesForDelta(
                dateKey = cleanDate,
                monthKey = monthKey,
                expensesDeltaUsd = if (isWithdrawal) 0.0 else amountUsd,
                withdrawalsDeltaUsd = if (isWithdrawal) amountUsd else 0.0,
                cashPaidOutDeltaUsd = if (isCashPayment) amountUsd else 0.0,
                actorUid = actorUid
            )
            logAudit(
                actorUid,
                actorName,
                if (isWithdrawal) "ADD_OWNER_WITHDRAWAL" else "ADD_EXPENSE",
                "expenses",
                id,
                "${if (isWithdrawal) "سحب شخصي" else "مصروف"} ($category - $cleanPayMethod): $title - ${CurrencyUtils.formatAmount(amountUsd, CurrencyCode.USD)}"
            )
            entity
        }
    }

    suspend fun undoVoiceCreatedProduct(
        productId: String,
        createdCategoryIdIfNew: String?,
        actorUid: String,
        actorName: String
    ) {
        runDbWriteTransaction {
            dao.hardDeleteStockMovementsByRef(productId)
            dao.hardDeleteProductById(productId)
            if (!createdCategoryIdIfNew.isNullOrBlank()) {
                dao.hardDeleteCategoryById(createdCategoryIdIfNew)
            }
            logAudit(actorUid, actorName, "VOICE_UNDO", "products", productId, "تراجع سريع عن إضافة صنف بالصوت")
        }
    }

    suspend fun undoVoiceRestoreProduct(
        previousSnapshot: ProductEntity,
        createdCategoryIdIfNew: String?,
        actorUid: String,
        actorName: String
    ) {
        runDbWriteTransaction {
            dao.upsertProduct(previousSnapshot.copy(updatedAt = System.currentTimeMillis(), syncStatus = "PENDING"))
            if (!createdCategoryIdIfNew.isNullOrBlank()) {
                dao.hardDeleteCategoryById(createdCategoryIdIfNew)
            }
            enqueue("products", previousSnapshot.id, "UPSERT", actorUid)
            logAudit(actorUid, actorName, "VOICE_UNDO", "products", previousSnapshot.id, "تراجع سريع عن تعديل: ${previousSnapshot.name}")
        }
    }

    suspend fun undoVoiceCreatedCategory(categoryId: String, actorUid: String, actorName: String) {
        runDbWriteTransaction {
            dao.hardDeleteCategoryById(categoryId)
            logAudit(actorUid, actorName, "VOICE_UNDO", "categories", categoryId, "تراجع سريع عن إنشاء تصنيف بالصوت")
        }
    }

    suspend fun undoVoiceRestoreCategory(previousSnapshot: CategoryEntity, actorUid: String, actorName: String) {
        runDbWriteTransaction {
            dao.upsertCategory(previousSnapshot.copy(updatedAt = System.currentTimeMillis(), syncStatus = "PENDING"))
            enqueue("categories", previousSnapshot.id, "UPSERT", actorUid)
            logAudit(actorUid, actorName, "VOICE_UNDO", "categories", previousSnapshot.id, "تراجع سريع عن تعديل تصنيف: ${previousSnapshot.name}")
        }
    }

    suspend fun undoVoiceCreatedExpense(expense: ExpenseEntity, actorUid: String, actorName: String) {
        runDbWriteTransaction {
            val isWithdrawal = expense.entryType == ExpenseEntryType.OWNER_WITHDRAWAL.name
            val monthKey = if (expense.expenseDate.length >= 7) expense.expenseDate.substring(0, 7) else CurrencyUtils.monthKey(expense.createdAt)
            dao.hardDeleteCashMovementsByRef(expense.id)
            dao.hardDeleteExpenseById(expense.id)
            adjustSummariesForDelta(
                dateKey = expense.expenseDate,
                monthKey = monthKey,
                expensesDeltaUsd = if (isWithdrawal) 0.0 else -expense.amountUsd,
                withdrawalsDeltaUsd = if (isWithdrawal) -expense.amountUsd else 0.0,
                cashPaidOutDeltaUsd = -expense.amountUsd,
                actorUid = actorUid
            )
            logAudit(actorUid, actorName, "VOICE_UNDO", "expenses", expense.id, "تراجع سريع عن مصروف/سحب بالصوت: ${expense.title}")
        }
    }

    suspend fun undoVoiceCreatedParty(partyId: String, isSupplier: Boolean, actorUid: String, actorName: String) {
        runDbWriteTransaction {
            if (isSupplier) dao.hardDeleteSupplierById(partyId)
            else dao.hardDeleteCustomerById(partyId)
            logAudit(actorUid, actorName, "VOICE_UNDO", if (isSupplier) "suppliers" else "customers", partyId, "تراجع سريع عن إضافة جهة بالصوت")
        }
    }

    suspend fun closeDailyCashDrawer(
        dateKey: String,
        openingCashUsd: Double,
        actualCashCountedUsd: Double,
        actorUid: String,
        actorName: String
    ) {
        runDbWriteTransaction {
            val now = System.currentTimeMillis()
            val existing = dao.getDailySummary(dateKey) ?: DailySummaryEntity(
                id = dateKey,
                dateKey = dateKey,
                createdAt = now,
                updatedAt = now,
                createdBy = actorUid
            )
            val updated = existing.copy(
                openingCashUsd = openingCashUsd,
                actualCashCountedUsd = actualCashCountedUsd,
                isClosed = true,
                updatedAt = now,
                syncStatus = "PENDING"
            )
            dao.upsertDailySummary(updated)
            enqueue("daily_summaries", dateKey, "UPSERT", actorUid)
            dao.insertCashMovement(
                CashMovementEntity(
                    id = "close_$dateKey",
                    movementType = "CLOSING_ADJUSTMENT",
                    direction = "IN",
                    amountUsd = actualCashCountedUsd,
                    currency = "USD",
                    exchangeRateSnapshot = dao.getLatestExchangeRate()?.rateSypPerUsd ?: 15000.0,
                    referenceType = "daily_summary",
                    referenceId = dateKey,
                    title = "إقفال الصندوق اليومي ($dateKey)",
                    note = "رصيد افتتاحي $openingCashUsd$ • نقد فعلي $actualCashCountedUsd$",
                    dateKey = dateKey,
                    createdAt = now,
                    updatedAt = now,
                    createdBy = actorUid
                )
            )
            logAudit(
                actorUid,
                actorName,
                "DAILY_CLOSE",
                "daily_summary",
                dateKey,
                "إقفال الصندوق اليومي لتاريخ $dateKey (النقد الفعلي: ${CurrencyUtils.formatAmount(actualCashCountedUsd, CurrencyCode.USD)})"
            )
        }
    }

    suspend fun addCapitalEntry(
        entryType: String,
        amount: Double,
        currency: CurrencyCode,
        exchangeRate: Double,
        note: String,
        actorUid: String,
        actorName: String
    ) {
        val amountUsd = CurrencyUtils.toUsd(amount, currency, exchangeRate)
        require(amountUsd > 0.0) { "مبلغ رأس المال يجب أن يكون أكبر من صفر" }
        runDbWriteTransaction {
            val now = System.currentTimeMillis()
            val dateKey = CurrencyUtils.todayDateKey(now)
            val id = UUID.randomUUID().toString()
            val isReduction = entryType == "REDUCTION"
            val isOtherAsset = entryType == "OTHER_ASSET"
            dao.upsertCapitalEntry(
                CapitalEntryEntity(
                    id = id,
                    entryType = entryType,
                    amount = amount,
                    currency = currency.code,
                    exchangeRateSnapshot = exchangeRate,
                    amountUsd = amountUsd,
                    entryDate = dateKey,
                    note = note,
                    createdAt = now,
                    updatedAt = now,
                    createdBy = actorUid
                )
            )
            enqueue("capital_entries", id, "UPSERT", actorUid)
            if (!isOtherAsset) {
                dao.insertCashMovement(
                    CashMovementEntity(
                        id = UUID.randomUUID().toString(),
                        movementType = if (isReduction) "CAPITAL_OUT" else "CAPITAL_IN",
                        direction = if (isReduction) "OUT" else "IN",
                        amountUsd = amountUsd,
                        currency = currency.code,
                        exchangeRateSnapshot = exchangeRate,
                        referenceType = "capital_entries",
                        referenceId = id,
                        title = when (entryType) {
                            "INITIAL_CAPITAL" -> "رأس مال افتتاحي"
                            "REDUCTION" -> "تخفيض رأس المال"
                            else -> "إضافة إلى رأس المال"
                        },
                        note = note,
                        dateKey = dateKey,
                        createdAt = now,
                        updatedAt = now,
                        createdBy = actorUid
                    )
                )
            }
            logAudit(
                actorUid,
                actorName,
                "CAPITAL_$entryType",
                "capital_entries",
                id,
                when {
                    isOtherAsset -> "تسجيل أصل إضافي بقيمة ${CurrencyUtils.formatAmount(amountUsd, CurrencyCode.USD)}"
                    isReduction -> "تخفيض رأس المال بقيمة ${CurrencyUtils.formatAmount(amountUsd, CurrencyCode.USD)}"
                    else -> "زيادة رأس المال بقيمة ${CurrencyUtils.formatAmount(amountUsd, CurrencyCode.USD)}"
                }
            )
        }
    }

    suspend fun deleteProduct(productId: String, actorUid: String, actorName: String) {
        runDbWriteTransaction {
            val existing = dao.getProductById(productId) ?: return@runDbWriteTransaction
            val now = System.currentTimeMillis()
            dao.upsertProduct(existing.copy(deleted = true, updatedAt = now, syncStatus = "PENDING"))
            enqueue("products", productId, "DELETE", actorUid)
            logAudit(actorUid, actorName, "DELETE_PRODUCT", "products", productId, "حذف الصنف: ${existing.name}")
        }
    }

    suspend fun ensureDefaultLocalAdmin(): StoreMemberEntity {
        if (dao.countUsers() == 0 || dao.getSettings() == null) {
            AlMamoDatabase.seedInitialStructure(dao)
        }
        return dao.getPreferredActiveMember()
            ?: dao.getMember(AlMamoDatabase.DEFAULT_LOCAL_ADMIN_ID)
            ?: StoreMemberEntity(
                id = AlMamoDatabase.DEFAULT_LOCAL_ADMIN_ID,
                storeOwnerUid = AlMamoDatabase.DEFAULT_LOCAL_ADMIN_ID,
                displayName = "أحمد نوار المامو",
                role = "admin",
                active = true,
                devicePrefix = "A",
                canCreateSale = true,
                canViewCostPrice = true,
                canViewProfit = true,
                canEditPrices = true,
                canDeleteInvoice = true,
                canViewReports = true,
                isDefaultLocal = true,
                syncStatus = "LOCAL"
            ).also { dao.upsertMember(it) }
    }

    suspend fun saveLocalEmployee(
        existingId: String?,
        displayName: String,
        role: String,
        devicePrefix: String,
        rawPin: String?,
        active: Boolean,
        canCreateSale: Boolean,
        canViewCostPrice: Boolean,
        canViewProfit: Boolean,
        canEditPrices: Boolean,
        canDeleteInvoice: Boolean,
        canViewReports: Boolean,
        actorUid: String,
        actorName: String
    ): StoreMemberEntity {
        val cleanName = displayName.trim()
        require(cleanName.isNotEmpty()) { "اسم الموظف مطلوب" }
        return runDbWriteTransaction {
            val now = System.currentTimeMillis()
            val id = existingId ?: "emp_${UUID.randomUUID().toString().take(8)}"
            val previous = if (existingId != null) dao.getMember(existingId) else null
            val pinHash = when {
                rawPin == null -> previous?.localPinHash.orEmpty()
                rawPin.isBlank() -> ""
                else -> preferences.hashPin(rawPin.trim())
            }
            val member = StoreMemberEntity(
                id = id,
                storeOwnerUid = previous?.storeOwnerUid?.ifBlank { AlMamoDatabase.DEFAULT_LOCAL_ADMIN_ID }
                    ?: AlMamoDatabase.DEFAULT_LOCAL_ADMIN_ID,
                email = previous?.email.orEmpty(),
                displayName = cleanName,
                role = if (role == "admin") "admin" else "worker",
                active = active,
                devicePrefix = devicePrefix.trim().uppercase().ifBlank { "W1" },
                inviteCode = previous?.inviteCode.orEmpty(),
                canCreateSale = canCreateSale,
                canViewCostPrice = canViewCostPrice,
                canViewProfit = canViewProfit,
                canEditPrices = canEditPrices,
                canDeleteInvoice = canDeleteInvoice,
                canViewReports = canViewReports,
                localPinHash = pinHash,
                isDefaultLocal = previous?.isDefaultLocal ?: false,
                createdAt = previous?.createdAt ?: now,
                updatedAt = now,
                createdBy = previous?.createdBy?.ifBlank { actorUid } ?: actorUid,
                deleted = false,
                syncStatus = "LOCAL"
            )
            dao.upsertMember(member)
            logAudit(
                actorUid,
                actorName,
                if (previous == null) "CREATE_LOCAL_EMPLOYEE" else "UPDATE_LOCAL_EMPLOYEE",
                "users",
                member.id,
                "${if (previous == null) "إضافة" else "تحديث"} الموظف المحلي: ${member.displayName} (${member.role})"
            )
            member
        }
    }

    suspend fun deleteLocalEmployee(memberId: String, actorUid: String, actorName: String) {
        val target = dao.getMember(memberId) ?: return
        require(!target.isDefaultLocal) { "لا يمكن حذف حساب المدير الرئيسي المحلي" }
        runDbWriteTransaction {
            val now = System.currentTimeMillis()
            dao.upsertMember(target.copy(active = false, deleted = true, updatedAt = now))
            if (preferences.activeLocalUserId.first() == memberId) {
                val fallback = dao.getPreferredActiveMember()?.id ?: AlMamoDatabase.DEFAULT_LOCAL_ADMIN_ID
                preferences.setActiveLocalUserId(fallback)
            }
            logAudit(actorUid, actorName, "DELETE_LOCAL_EMPLOYEE", "users", memberId, "حذف الموظف المحلي: ${target.displayName}")
        }
    }

    fun verifyEmployeePin(member: StoreMemberEntity, pinInput: String): Boolean {
        if (member.localPinHash.isBlank()) return true
        return member.localPinHash == preferences.hashPin(pinInput.trim())
    }

    suspend fun updateLocalMemberPin(memberId: String, rawPin: String) {
        val target = dao.getMember(memberId) ?: return
        val clean = rawPin.trim()
        val now = System.currentTimeMillis()
        runDbWriteTransaction {
            val updated = target.copy(
                localPinHash = if (clean.isEmpty()) "" else preferences.hashPin(clean),
                updatedAt = now,
                syncStatus = "LOCAL"
            )
            dao.upsertMember(updated)
            logAudit(
                uid = memberId,
                actorName = target.displayName,
                actionType = "UPDATE_LOCAL_PASSWORD",
                entityType = "users",
                entityId = memberId,
                summary = "تحديث كلمة مرور الدخول المحلية لـ ${target.displayName}"
            )
        }
    }

    suspend fun createLocalNotification(
        category: String,
        title: String,
        message: String,
        severity: String = "INFO",
        referenceId: String = ""
    ) {
        dao.insertNotification(
            AppNotificationEntity(
                id = UUID.randomUUID().toString(),
                category = category,
                title = title,
                message = message,
                severity = severity,
                isRead = false,
                referenceId = referenceId,
                createdAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun markNotificationRead(id: String) = dao.markNotificationRead(id)
    suspend fun markAllNotificationsRead() = dao.markAllNotificationsRead()

    suspend fun searchDatabase(query: String): DatabaseSearchResult {
        val q = query.trim().lowercase()
        if (q.isBlank()) return DatabaseSearchResult()
        val products = dao.getAllProductsList().filter {
            it.name.lowercase().contains(q) || it.sku.lowercase().contains(q) || it.barcode.lowercase().contains(q)
        }.take(30)
        val invoices = dao.getAllInvoicesList().filter {
            it.invoiceNumber.lowercase().contains(q) || it.partyName.lowercase().contains(q) || it.notes.lowercase().contains(q)
        }.take(30)
        val customers = dao.getAllCustomersList().filter {
            it.name.lowercase().contains(q) || it.phone.lowercase().contains(q)
        }.take(20)
        val suppliers = dao.getAllSuppliersList().filter {
            it.name.lowercase().contains(q) || it.phone.lowercase().contains(q)
        }.take(20)
        val expenses = dao.getAllExpensesList().filter {
            it.title.lowercase().contains(q) || it.category.lowercase().contains(q) || it.note.lowercase().contains(q)
        }.take(20)
        val logs = dao.getAllAuditLogsList().filter {
            it.summary.lowercase().contains(q) || it.actorName.lowercase().contains(q)
        }.take(20)
        return DatabaseSearchResult(products, invoices, customers, suppliers, expenses, logs)
    }

    private suspend fun adjustSummariesForDelta(
        dateKey: String,
        monthKey: String,
        salesDeltaUsd: Double = 0.0,
        purchasesDeltaUsd: Double = 0.0,
        grossProfitDeltaUsd: Double = 0.0,
        expensesDeltaUsd: Double = 0.0,
        withdrawalsDeltaUsd: Double = 0.0,
        lossesDeltaUsd: Double = 0.0,
        cashReceivedDeltaUsd: Double = 0.0,
        cashPaidOutDeltaUsd: Double = 0.0,
        invoiceCountDelta: Int = 0,
        actorUid: String
    ) {
        val now = System.currentTimeMillis()
        val daily = dao.getDailySummary(dateKey) ?: DailySummaryEntity(
            id = dateKey,
            dateKey = dateKey,
            createdAt = now,
            updatedAt = now,
            createdBy = actorUid
        )
        val newDailyGross = daily.grossProfitUsd + grossProfitDeltaUsd
        val newDailyExp = daily.expensesUsd + expensesDeltaUsd
        val newDailyWithdrawals = daily.withdrawalsUsd + withdrawalsDeltaUsd
        val newDailyLoss = daily.lossesUsd + lossesDeltaUsd
        val updatedDaily = daily.copy(
            salesUsd = (daily.salesUsd + salesDeltaUsd).coerceAtLeast(0.0),
            purchasesUsd = (daily.purchasesUsd + purchasesDeltaUsd).coerceAtLeast(0.0),
            grossProfitUsd = newDailyGross,
            expensesUsd = newDailyExp,
            withdrawalsUsd = newDailyWithdrawals,
            lossesUsd = newDailyLoss,
            netProfitUsd = newDailyGross - newDailyExp - newDailyLoss,
            cashReceivedUsd = (daily.cashReceivedUsd + cashReceivedDeltaUsd).coerceAtLeast(0.0),
            cashPaidOutUsd = (daily.cashPaidOutUsd + cashPaidOutDeltaUsd).coerceAtLeast(0.0),
            invoiceCount = (daily.invoiceCount + invoiceCountDelta).coerceAtLeast(0),
            updatedAt = now,
            syncStatus = "PENDING"
        )
        dao.upsertDailySummary(updatedDaily)
        enqueue("daily_summaries", dateKey, "UPSERT", actorUid)

        val monthly = dao.getMonthlySummary(monthKey) ?: MonthlySummaryEntity(
            id = monthKey,
            monthKey = monthKey,
            createdAt = now,
            updatedAt = now,
            createdBy = actorUid
        )
        val newMonthlyGross = monthly.grossProfitUsd + grossProfitDeltaUsd
        val newMonthlyExp = monthly.expensesUsd + expensesDeltaUsd
        val newMonthlyWithdrawals = monthly.withdrawalsUsd + withdrawalsDeltaUsd
        val newMonthlyLoss = monthly.lossesUsd + lossesDeltaUsd
        val updatedMonthly = monthly.copy(
            salesUsd = (monthly.salesUsd + salesDeltaUsd).coerceAtLeast(0.0),
            purchasesUsd = (monthly.purchasesUsd + purchasesDeltaUsd).coerceAtLeast(0.0),
            grossProfitUsd = newMonthlyGross,
            expensesUsd = newMonthlyExp,
            withdrawalsUsd = newMonthlyWithdrawals,
            lossesUsd = newMonthlyLoss,
            netProfitUsd = newMonthlyGross - newMonthlyExp - newMonthlyLoss,
            invoiceCount = (monthly.invoiceCount + invoiceCountDelta).coerceAtLeast(0),
            updatedAt = now,
            syncStatus = "PENDING"
        )
        dao.upsertMonthlySummary(updatedMonthly)
        enqueue("monthly_summaries", monthKey, "UPSERT", actorUid)
    }

    suspend fun commitBulkCatalogBatch(
        fullReplacePrevious: Boolean,
        newCategories: List<CategoryEntity>,
        newSuppliers: List<SupplierEntity>,
        productsToUpsert: List<ProductEntity>,
        stockMovementsToInsert: List<StockMovementEntity>,
        enqueueForFirebaseSync: Boolean,
        actorUid: String,
        actorName: String,
        summaryNote: String,
        onFailSimulateAfterWrite: Boolean = false
    ) {
        runDbWriteTransaction {
            val now = System.currentTimeMillis()
            if (newCategories.isNotEmpty()) {
                dao.upsertCategories(newCategories)
                if (enqueueForFirebaseSync) {
                    newCategories.forEach { enqueue("categories", it.id, "UPSERT", actorUid) }
                }
            }
            if (newSuppliers.isNotEmpty()) {
                dao.upsertSuppliers(newSuppliers)
                if (enqueueForFirebaseSync) {
                    newSuppliers.forEach { enqueue("suppliers", it.id, "UPSERT", actorUid) }
                }
            }
            if (fullReplacePrevious) {
                val existing = dao.getAllProductsList()
                val replacedIds = productsToUpsert.map { it.id }.toSet()
                val toSoftDelete = existing.filter { it.id !in replacedIds }.map {
                    it.copy(deleted = true, updatedAt = now, syncStatus = "PENDING")
                }
                toSoftDelete.chunked(500).forEach { chunk -> dao.upsertProducts(chunk) }
                if (enqueueForFirebaseSync) {
                    toSoftDelete.forEach { enqueue("products", it.id, "DELETE", actorUid) }
                }
            }
            productsToUpsert.chunked(500).forEach { chunk ->
                dao.upsertProducts(chunk)
            }
            if (onFailSimulateAfterWrite) {
                throw IllegalStateException("Simulated transactional failure for rollback verification")
            }
            if (stockMovementsToInsert.isNotEmpty()) {
                stockMovementsToInsert.chunked(500).forEach { chunk ->
                    dao.upsertStockMovements(chunk)
                }
            }
            if (enqueueForFirebaseSync) {
                productsToUpsert.forEach { enqueue("products", it.id, "UPSERT", actorUid) }
                stockMovementsToInsert.forEach { enqueue("stock_movements", it.id, "UPSERT", actorUid) }
            }
            logAudit(
                uid = actorUid,
                actorName = actorName,
                actionType = if (fullReplacePrevious) "BULK_IMPORT_REPLACE" else "BULK_IMPORT_CATALOG",
                entityType = "products",
                entityId = "bulk_import_${now}",
                summary = summaryNote
            )
        }
    }

    suspend fun commitPhysicalStocktakeBatch(
        adjustments: List<Pair<String, Double>>,
        note: String,
        actorUid: String,
        actorName: String
    ): Int {
        if (adjustments.isEmpty()) return 0
        var updatedCount = 0
        runDbWriteTransaction {
            val now = System.currentTimeMillis()
            val dateKey = CurrencyUtils.todayDateKey(now)
            val monthKey = CurrencyUtils.monthKey(now)
            var totalLossUsd = 0.0
            val productsToUpdate = mutableListOf<ProductEntity>()
            val movementsToInsert = mutableListOf<StockMovementEntity>()

            for ((productId, actualQty) in adjustments) {
                val product = dao.getProductById(productId) ?: continue
                val cleanActual = actualQty.coerceAtLeast(0.0)
                val delta = cleanActual - product.quantity
                if (kotlin.math.abs(delta) < 0.0001) continue
                updatedCount++
                productsToUpdate += product.copy(
                    quantity = cleanActual,
                    updatedAt = now,
                    syncStatus = "PENDING"
                )
                val movId = UUID.randomUUID().toString()
                movementsToInsert += StockMovementEntity(
                    id = movId,
                    productId = product.id,
                    productName = product.name,
                    movementType = MovementType.STOCKTAKE.name,
                    quantityDelta = delta,
                    unitCostUsd = product.weightedAvgCostUsd,
                    referenceId = "stocktake_$dateKey",
                    note = note.ifBlank { "جرد مستودعي فعلي" },
                    createdByName = actorName,
                    createdAt = now,
                    updatedAt = now,
                    createdBy = actorUid,
                    syncStatus = "PENDING"
                )
                if (delta < 0.0) {
                    totalLossUsd += kotlin.math.abs(delta) * product.weightedAvgCostUsd
                }
            }

            if (productsToUpdate.isNotEmpty()) {
                productsToUpdate.chunked(500).forEach { dao.upsertProducts(it) }
                productsToUpdate.forEach { enqueue("products", it.id, "UPSERT", actorUid) }
            }
            if (movementsToInsert.isNotEmpty()) {
                movementsToInsert.chunked(500).forEach { dao.upsertStockMovements(it) }
                movementsToInsert.forEach { enqueue("stock_movements", it.id, "UPSERT", actorUid) }
            }
            if (totalLossUsd > 0.0001) {
                adjustSummariesForDelta(
                    dateKey = dateKey,
                    monthKey = monthKey,
                    lossesDeltaUsd = totalLossUsd,
                    actorUid = actorUid
                )
            }
            if (updatedCount > 0) {
                logAudit(
                    uid = actorUid,
                    actorName = actorName,
                    actionType = "BATCH_STOCKTAKE",
                    entityType = "products",
                    entityId = "stocktake_$now",
                    summary = "اعتماد جرد فعلي شامل لـ $updatedCount صنف (صافي عجز التكلفة: ${CurrencyUtils.formatAmount(totalLossUsd, CurrencyCode.USD)})"
                )
            }
        }
        return updatedCount
    }
}
