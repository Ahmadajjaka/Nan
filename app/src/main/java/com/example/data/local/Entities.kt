package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Serializable
@Entity(tableName = "settings")
data class StoreSettingsEntity(
    @PrimaryKey val id: String = "almamo_main",
    val ownerUid: String = "",
    val storeName: String = "متجر خردوات المامو",
    val ownerName: String = "أحمد نوار المامو",
    val phone: String = "",
    val address: String = "",
    val receiptFooter: String = "شكراً لتعاملكم مع متجر خردوات المامو",
    val primaryCurrency: String = "USD",
    val numeralStyle: String = "LATIN",
    val profitPercentMode: String = "MARKUP_ON_COST",
    val archiveAfterDays: Int = 180,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val createdBy: String = "",
    val deleted: Boolean = false,
    val syncStatus: String = "PENDING"
)

@Serializable
@Entity(tableName = "users")
data class StoreMemberEntity(
    @PrimaryKey val id: String,
    val storeOwnerUid: String = "",
    val email: String = "",
    val displayName: String = "",
    val role: String = "worker", // "admin" | "worker"
    val active: Boolean = true,
    val devicePrefix: String = "W1",
    val inviteCode: String = "",
    val canCreateSale: Boolean = true,
    val canViewCostPrice: Boolean = false,
    val canViewProfit: Boolean = false,
    val canEditPrices: Boolean = false,
    val canDeleteInvoice: Boolean = false,
    val canViewReports: Boolean = false,
    val localPinHash: String = "",
    val isDefaultLocal: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val createdBy: String = "",
    val deleted: Boolean = false,
    val syncStatus: String = "SYNCED"
)

@Serializable
@Entity(tableName = "categories")
data class CategoryEntity(
    @PrimaryKey val id: String,
    val name: String,
    val iconKey: String = "hardware",
    val sortOrder: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val createdBy: String = "",
    val deleted: Boolean = false,
    val syncStatus: String = "PENDING"
)

@Serializable
@Entity(
    tableName = "products",
    indices = [Index("categoryId"), Index("barcode"), Index("sku")]
)
data class ProductEntity(
    @PrimaryKey val id: String,
    val name: String,
    val categoryId: String,
    val subCategory: String = "",
    val imageUri: String = "",
    val sku: String = "",
    val barcode: String = "",
    val unit: String = "قطعة",
    val wholesaleUnit: String = "كرتونة",
    val unitsPerWholesale: Double = 1.0,
    val purchasePrice: Double = 0.0,
    val purchaseCurrency: String = "USD",
    val weightedAvgCostUsd: Double = 0.0,
    val retailPrice: Double = 0.0,
    val wholesalePrice: Double = 0.0,
    val saleCurrency: String = "USD",
    val quantity: Double = 0.0,
    val minStockAlert: Double = 5.0,
    val defaultSupplierId: String = "",
    val notes: String = "",
    val lastSoldAt: Long = 0L,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val createdBy: String = "",
    val deleted: Boolean = false,
    val syncStatus: String = "PENDING"
)

@Serializable
@Entity(tableName = "stock_movements", indices = [Index("productId")])
data class StockMovementEntity(
    @PrimaryKey val id: String,
    val productId: String,
    val productName: String,
    val movementType: String, // PURCHASE, SALE, RETURN, STOCKTAKE, ADJUSTMENT
    val quantityDelta: Double,
    val unitCostUsd: Double,
    val referenceId: String = "",
    val note: String = "",
    val createdByName: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val createdBy: String = "",
    val deleted: Boolean = false,
    val syncStatus: String = "PENDING"
)

@Serializable
@Entity(tableName = "exchange_rates", indices = [Index("rateDate")])
data class ExchangeRateEntity(
    @PrimaryKey val id: String,
    val rateSypPerUsd: Double,
    val rateDate: String,
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val createdBy: String = "",
    val deleted: Boolean = false,
    val syncStatus: String = "PENDING"
)

@Serializable
@Entity(tableName = "customers")
data class CustomerEntity(
    @PrimaryKey val id: String,
    val name: String,
    val phone: String = "",
    val address: String = "",
    val creditLimitUsd: Double = 0.0,
    val balanceUsd: Double = 0.0, // Positive = customer owes store
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val createdBy: String = "",
    val deleted: Boolean = false,
    val syncStatus: String = "PENDING"
)

@Serializable
@Entity(tableName = "suppliers")
data class SupplierEntity(
    @PrimaryKey val id: String,
    val name: String,
    val phone: String = "",
    val address: String = "",
    val balanceUsd: Double = 0.0, // Positive = store owes supplier
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val createdBy: String = "",
    val deleted: Boolean = false,
    val syncStatus: String = "PENDING"
)

@Serializable
@Entity(
    tableName = "invoices",
    indices = [Index("invoiceNumber"), Index("dateKey"), Index("partyId"), Index("createdBy")]
)
data class InvoiceEntity(
    @PrimaryKey val id: String,
    val invoiceNumber: String,
    val invoiceType: String, // SALE, PURCHASE, SALE_RETURN, PURCHASE_RETURN
    val partyId: String = "",
    val partyName: String = "زبون نقدي",
    val paymentMethod: String = "CASH", // CASH, DEBT, PARTIAL
    val currency: String = "USD",
    val exchangeRateSnapshot: Double = 15000.0,
    val subtotalUsd: Double = 0.0,
    val discountUsd: Double = 0.0,
    val totalUsd: Double = 0.0,
    val paidUsd: Double = 0.0,
    val remainingUsd: Double = 0.0,
    val totalProfitUsd: Double = 0.0,
    val status: String = "ACTIVE", // ACTIVE, CANCELLED
    val notes: String = "",
    val deviceName: String = "",
    val dateKey: String = "",
    val monthKey: String = "",
    val operationId: String = "",
    val createdByName: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val createdBy: String = "",
    val deleted: Boolean = false,
    val syncStatus: String = "PENDING"
)

@Serializable
@Entity(tableName = "invoice_items", indices = [Index("invoiceId"), Index("productId")])
data class InvoiceItemEntity(
    @PrimaryKey val id: String,
    val invoiceId: String,
    val productId: String,
    val productName: String,
    val unit: String,
    val quantity: Double,
    val unitCostUsdSnapshot: Double,
    val unitPriceUsdSnapshot: Double,
    val discountUsd: Double = 0.0,
    val lineTotalUsd: Double,
    val lineProfitUsd: Double,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val createdBy: String = "",
    val deleted: Boolean = false,
    val syncStatus: String = "PENDING"
)

@Serializable
@Entity(tableName = "payments", indices = [Index("partyId")])
data class PaymentEntity(
    @PrimaryKey val id: String,
    val partyType: String, // CUSTOMER, SUPPLIER
    val partyId: String,
    val partyName: String,
    val invoiceId: String = "",
    val amountUsd: Double,
    val currency: String = "USD",
    val exchangeRateSnapshot: Double = 15000.0,
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val createdBy: String = "",
    val deleted: Boolean = false,
    val syncStatus: String = "PENDING"
)

@Serializable
@Entity(tableName = "debts", indices = [Index("partyId")])
data class DebtEntity(
    @PrimaryKey val id: String,
    val partyType: String, // CUSTOMER, SUPPLIER
    val partyId: String,
    val partyName: String,
    val invoiceId: String = "",
    val originalAmountUsd: Double,
    val remainingAmountUsd: Double,
    val dueDate: String = "",
    val settled: Boolean = false,
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val createdBy: String = "",
    val deleted: Boolean = false,
    val syncStatus: String = "PENDING"
)

@Serializable
@Entity(tableName = "expenses", indices = [Index("expenseDate")])
data class ExpenseEntity(
    @PrimaryKey val id: String,
    val category: String, // إيجار، كهرباء، رواتب، نقل، صيانة، أخرى
    val title: String,
    val amount: Double,
    val currency: String = "USD",
    val exchangeRateSnapshot: Double = 15000.0,
    val amountUsd: Double,
    val expenseDate: String,
    val receiptUri: String = "",
    val note: String = "",
    val entryType: String = "EXPENSE", // EXPENSE | OWNER_WITHDRAWAL
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val createdBy: String = "",
    val deleted: Boolean = false,
    val syncStatus: String = "PENDING"
)

@Serializable
@Entity(tableName = "daily_summary")
data class DailySummaryEntity(
    @PrimaryKey val id: String, // yyyy-MM-dd
    val dateKey: String,
    val salesUsd: Double = 0.0,
    val purchasesUsd: Double = 0.0,
    val grossProfitUsd: Double = 0.0,
    val expensesUsd: Double = 0.0,
    val withdrawalsUsd: Double = 0.0,
    val lossesUsd: Double = 0.0,
    val netProfitUsd: Double = 0.0,
    val cashReceivedUsd: Double = 0.0,
    val cashPaidOutUsd: Double = 0.0,
    val openingCashUsd: Double = 0.0,
    val actualCashCountedUsd: Double = 0.0,
    val isClosed: Boolean = false,
    val invoiceCount: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val createdBy: String = "",
    val deleted: Boolean = false,
    val syncStatus: String = "PENDING"
)

@Serializable
@Entity(tableName = "monthly_summary")
data class MonthlySummaryEntity(
    @PrimaryKey val id: String, // yyyy-MM
    val monthKey: String,
    val salesUsd: Double = 0.0,
    val purchasesUsd: Double = 0.0,
    val grossProfitUsd: Double = 0.0,
    val expensesUsd: Double = 0.0,
    val withdrawalsUsd: Double = 0.0,
    val lossesUsd: Double = 0.0,
    val netProfitUsd: Double = 0.0,
    val invoiceCount: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val createdBy: String = "",
    val deleted: Boolean = false,
    val syncStatus: String = "PENDING"
)

@Serializable
@Entity(tableName = "audit_log")
data class AuditLogEntity(
    @PrimaryKey val id: String,
    val actorUid: String,
    val actorName: String,
    val deviceModel: String,
    val actionType: String,
    val entityType: String,
    val entityId: String,
    val summary: String,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val createdBy: String = "",
    val deleted: Boolean = false,
    val syncStatus: String = "PENDING"
)

@Serializable
@Entity(tableName = "sync_queue")
data class SyncQueueEntity(
    @PrimaryKey val id: String,
    val entityType: String,
    val entityId: String,
    val action: String, // UPSERT, DELETE
    val operationId: String,
    val retryCount: Int = 0,
    val lastError: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val createdBy: String = "",
    val deleted: Boolean = false,
    val syncStatus: String = "PENDING"
)

@Serializable
@Entity(tableName = "backup_logs", indices = [Index("createdAt")])
data class BackupOperationLogEntity(
    @PrimaryKey val id: String,
    val operationType: String, // BACKUP | RESTORE
    val triggerSource: String, // MANUAL | SCHEDULED | AUTO_CHANGE | PRE_RESTORE_SAFETY
    val status: String, // SUCCESS | FAILED | IN_PROGRESS
    val fileName: String,
    val driveFileId: String = "",
    val sizeBytes: Long = 0L,
    val checksumSha256: String = "",
    val backupAccountEmail: String = "",
    val formatVersion: Int = 2,
    val summary: String = "",
    val errorMessage: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Serializable
@Entity(tableName = "capital_entries", indices = [Index("entryDate")])
data class CapitalEntryEntity(
    @PrimaryKey val id: String,
    val entryType: String = "ADDITION", // INITIAL_CAPITAL | ADDITION | REDUCTION
    val amount: Double = 0.0,
    val currency: String = "USD",
    val exchangeRateSnapshot: Double = 15000.0,
    val amountUsd: Double = 0.0,
    val entryDate: String = "",
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val createdBy: String = "",
    val deleted: Boolean = false,
    val syncStatus: String = "PENDING"
)

@Serializable
@Entity(tableName = "cash_movements", indices = [Index("dateKey"), Index("referenceId")])
data class CashMovementEntity(
    @PrimaryKey val id: String,
    val movementType: String, // OPENING, SALE_IN, PURCHASE_OUT, DEBT_COLLECTION, SUPPLIER_PAYMENT, EXPENSE_OUT, OWNER_WITHDRAWAL, CAPITAL_IN, CAPITAL_OUT, CLOSING_ADJUSTMENT
    val direction: String, // IN | OUT
    val amountUsd: Double,
    val currency: String = "USD",
    val exchangeRateSnapshot: Double = 15000.0,
    val referenceType: String = "",
    val referenceId: String = "",
    val title: String = "",
    val note: String = "",
    val dateKey: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val createdBy: String = "",
    val deleted: Boolean = false,
    val syncStatus: String = "PENDING"
)

@Serializable
@Entity(tableName = "notifications", indices = [Index("createdAt"), Index("isRead")])
data class AppNotificationEntity(
    @PrimaryKey val id: String,
    val category: String = "SYSTEM", // LOW_STOCK | BACKUP_SUCCESS | BACKUP_FAILED | RESTORE | SYSTEM
    val title: String,
    val message: String,
    val severity: String = "INFO", // INFO | WARNING | ERROR
    val isRead: Boolean = false,
    val referenceId: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

