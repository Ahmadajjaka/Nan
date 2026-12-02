package com.example.data.remote

import android.content.Context
import android.util.Log
import androidx.room.withTransaction
import com.example.R
import com.example.backup.BackupCryptoEngine
import com.example.backup.FullAccountingBackupPayload
import com.example.backup.LocalSafBackupManager
import com.example.data.local.*
import com.example.data.preferences.AppPreferences
import com.example.domain.model.CurrencyUtils
import com.example.utils.FirebaseTextCompressor
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

sealed interface MembershipResolution {
    data object Loading : MembershipResolution
    data class Active(val member: StoreMemberEntity) : MembershipResolution
    data object NeedsInviteCode : MembershipResolution
    data class Suspended(val reason: String) : MembershipResolution
    data class Error(val message: String) : MembershipResolution
}

sealed interface FirestoreConnectionStatus {
    data object Idle : FirestoreConnectionStatus
    data object Checking : FirestoreConnectionStatus
    data class Connected(
        val latencyMs: Long,
        val databaseId: String,
        val storeExists: Boolean,
        val persistenceEnabled: Boolean,
        val checkedAt: Long,
        val message: String
    ) : FirestoreConnectionStatus
    data class OfflineCached(
        val databaseId: String,
        val persistenceEnabled: Boolean,
        val checkedAt: Long,
        val message: String
    ) : FirestoreConnectionStatus
    data class Error(
        val databaseId: String,
        val checkedAt: Long,
        val message: String
    ) : FirestoreConnectionStatus
}

data class CompressedSnapshotSummary(
    val id: String = "",
    val fileName: String = "",
    val fileExtension: String = "json",
    val mimeType: String = "application/json",
    val sourceType: String = "FIRESTORE_COMPRESSED_SYNC",
    val rawBytes: Long = 0L,
    val compressedBytes: Long = 0L,
    val compressionRatioPercent: Int = 0,
    val recordCount: Int = 0,
    val checksumSha256: String = "",
    val createdByName: String = "",
    val createdAt: Long = 0L,
    val verifiedFromServer: Boolean = false
)

data class DataResetReport(
    val localCleared: Boolean,
    val cloudCleared: Boolean,
    val remoteDeletedDocsCount: Int,
    val localFilesDeletedCount: Int,
    val message: String
)

data class FirestoreMigrationReport(
    val beforeLocalRecords: Int,
    val afterLocalRecords: Int,
    val importedCategories: Int,
    val importedProducts: Int,
    val importedCustomers: Int,
    val importedSuppliers: Int,
    val importedInvoices: Int,
    val importedInvoiceItems: Int,
    val importedPayments: Int,
    val importedExpenses: Int,
    val importedEmployees: Int,
    val safetyBackupFileName: String,
    val migratedAt: Long,
    val message: String
)

class FirestoreSyncRepository(
    private val db: FirebaseFirestore,
    private val dbProvider: () -> AlMamoDatabase,
    private val preferences: AppPreferences,
    private val auth: FirebaseAuth = FirebaseAuth.getInstance()
) {
    constructor(
        db: FirebaseFirestore,
        database: AlMamoDatabase,
        preferences: AppPreferences,
        auth: FirebaseAuth = FirebaseAuth.getInstance()
    ) : this(db, { database }, preferences, auth)

    constructor(
        context: Context,
        database: AlMamoDatabase,
        preferences: AppPreferences
    ) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        ),
        { database },
        preferences
    )

    companion object {
        const val STORE_ID = "almamo_main"
        const val BOOTSTRAP_ADMIN_EMAIL = "ahmadmamo88810@gmail.com"
        private const val TAG = "FirestoreSync"
    }

    private val database: AlMamoDatabase get() = dbProvider()
    private val dao: AlMamoDao get() = database.dao()
    private val storeRef get() = db.collection("stores").document(STORE_ID)

    private suspend fun isFirebaseCloudEnabled(): Boolean = preferences.firebaseEnabled.first()

    private fun requireUser(): FirebaseUser =
        auth.currentUser ?: throw IllegalStateException("يجب تسجيل الدخول بحساب Google أولاً")

    suspend fun resolveOrBootstrapMembership(user: FirebaseUser): MembershipResolution {
        val uid = user.uid
        val cachedMember = dao.getMember(uid)
        val memberPath = "stores/$STORE_ID/members/$uid"

        return try {
            val memberSnap = storeRef.collection("members").document(uid).get().await()
            if (memberSnap.exists()) {
                val member = parseMemberSnapshot(memberSnap)
                dao.upsertMember(member)
                if (!member.active) {
                    MembershipResolution.Suspended("تم إيقاف صلاحية دخولك من قِبل مدير المتجر")
                } else {
                    MembershipResolution.Active(member)
                }
            } else if (user.email.equals(BOOTSTRAP_ADMIN_EMAIL, ignoreCase = true) && user.isEmailVerified) {
                bootstrapOwnerAccount(user)
            } else {
                MembershipResolution.NeedsInviteCode
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, memberPath)
            // Offline-first fallback: allow cached active member to work offline
            if (cachedMember != null) {
                if (!cachedMember.active) {
                    MembershipResolution.Suspended("تم إيقاف هذا الحساب")
                } else {
                    MembershipResolution.Active(cachedMember)
                }
            } else if (user.email.equals(BOOTSTRAP_ADMIN_EMAIL, ignoreCase = true)) {
                val localAdmin = StoreMemberEntity(
                    id = uid,
                    storeOwnerUid = uid,
                    email = user.email.orEmpty(),
                    displayName = user.displayName ?: "أحمد نوار المامو",
                    role = "admin",
                    active = true,
                    devicePrefix = "A",
                    canCreateSale = true,
                    canViewCostPrice = true,
                    canViewProfit = true,
                    canEditPrices = true,
                    canDeleteInvoice = true,
                    canViewReports = true
                )
                dao.upsertMember(localAdmin)
                MembershipResolution.Active(localAdmin)
            } else {
                MembershipResolution.NeedsInviteCode
            }
        }
    }

    private suspend fun bootstrapOwnerAccount(user: FirebaseUser): MembershipResolution {
        val uid = user.uid
        val now = System.currentTimeMillis()
        val settings = dao.getSettings() ?: StoreSettingsEntity()

        val storeSnap = storeRef.get().await()
        if (!storeSnap.exists()) {
            val storePayload = mapOf(
                "ownerUid" to uid,
                "storeName" to settings.storeName,
                "ownerName" to settings.ownerName,
                "phone" to settings.phone,
                "address" to settings.address,
                "receiptFooter" to settings.receiptFooter,
                "primaryCurrency" to settings.primaryCurrency,
                "numeralStyle" to settings.numeralStyle,
                "profitPercentMode" to settings.profitPercentMode,
                "archiveAfterDays" to settings.archiveAfterDays,
                "memberUids" to listOf(uid),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            storeRef.set(storePayload).await()
        }

        val adminMember = StoreMemberEntity(
            id = uid,
            storeOwnerUid = uid,
            email = user.email.orEmpty(),
            displayName = user.displayName ?: "أحمد نوار المامو",
            role = "admin",
            active = true,
            devicePrefix = "A",
            canCreateSale = true,
            canViewCostPrice = true,
            canViewProfit = true,
            canEditPrices = true,
            canDeleteInvoice = true,
            canViewReports = true,
            createdAt = now,
            updatedAt = now
        )
        val memberPayload = mapOf(
            "uid" to uid,
            "storeOwnerUid" to uid,
            "email" to adminMember.email,
            "displayName" to adminMember.displayName,
            "role" to "admin",
            "active" to true,
            "devicePrefix" to "A",
            "canCreateSale" to true,
            "canViewCostPrice" to true,
            "canViewProfit" to true,
            "canEditPrices" to true,
            "canDeleteInvoice" to true,
            "canViewReports" to true,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        storeRef.collection("members").document(uid).set(memberPayload).await()
        dao.upsertMember(adminMember)
        dao.upsertSettings(settings.copy(ownerUid = uid, updatedAt = now, syncStatus = "SYNCED"))
        return MembershipResolution.Active(adminMember)
    }

    suspend fun joinStoreWithInviteCode(inviteCodeInput: String): Result<StoreMemberEntity> {
        val cleanCode = inviteCodeInput.trim().uppercase()
        val path = "stores/$STORE_ID/invites/$cleanCode"
        return try {
            val user = requireUser()
            require(cleanCode.matches(Regex("^[a-zA-Z0-9_\\-]{4,64}$"))) { "كود الدعوة غير صالح" }
            val inviteSnap = storeRef.collection("invites").document(cleanCode).get().await()
            if (!inviteSnap.exists()) {
                return Result.failure(IllegalArgumentException("كود الدعوة غير موجود"))
            }
            val active = inviteSnap.getBoolean("active") ?: false
            if (!active) {
                return Result.failure(IllegalStateException("تم استخدام كود الدعوة مسبقاً أو تم إيقافه"))
            }
            val storeOwnerUid = inviteSnap.getString("storeOwnerUid").orEmpty()
            val devicePrefix = inviteSnap.getString("devicePrefix") ?: "W1"

            // Worker ALWAYS joins strictly as default sale-only worker (never admin)
            val memberPayload = mapOf(
                "uid" to user.uid,
                "storeOwnerUid" to storeOwnerUid,
                "email" to user.email.orEmpty(),
                "displayName" to (user.displayName ?: "عامل المتجر"),
                "role" to "worker",
                "active" to true,
                "devicePrefix" to devicePrefix,
                "inviteCode" to cleanCode,
                "canCreateSale" to true,
                "canViewCostPrice" to false,
                "canViewProfit" to false,
                "canEditPrices" to false,
                "canDeleteInvoice" to false,
                "canViewReports" to false,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            storeRef.collection("members").document(user.uid).set(memberPayload).await()
            storeRef.collection("invites").document(cleanCode).update(
                mapOf(
                    "active" to false,
                    "usedByUid" to user.uid,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            val now = System.currentTimeMillis()
            val member = StoreMemberEntity(
                id = user.uid,
                storeOwnerUid = storeOwnerUid,
                email = user.email.orEmpty(),
                displayName = user.displayName ?: "عامل المتجر",
                role = "worker",
                active = true,
                devicePrefix = devicePrefix,
                inviteCode = cleanCode,
                canCreateSale = true,
                canViewCostPrice = false,
                canViewProfit = false,
                canEditPrices = false,
                canDeleteInvoice = false,
                canViewReports = false,
                createdAt = now,
                updatedAt = now
            )
            dao.upsertMember(member)
            val settings = dao.getSettings() ?: StoreSettingsEntity()
            dao.upsertSettings(settings.copy(ownerUid = storeOwnerUid, updatedAt = now))
            Result.success(member)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun createWorkerInvite(devicePrefix: String): Result<String> {
        if (!isFirebaseCloudEnabled()) {
            return Result.failure(IllegalStateException("الاتصال السحابي (Firebase) متوقف حالياً؛ أضف الموظف محلياً أو فعّل Firebase أولاً"))
        }
        val code = "ALM-" + UUID.randomUUID().toString().take(6).uppercase()
        val path = "stores/$STORE_ID/invites/$code"
        return try {
            val user = requireUser()
            val settings = dao.getSettings()
            val ownerUid = settings?.ownerUid?.ifBlank { user.uid } ?: user.uid
            val payload = mapOf(
                "code" to code,
                "storeOwnerUid" to ownerUid,
                "createdBy" to user.uid,
                "devicePrefix" to devicePrefix.ifBlank { "W1" },
                "active" to true,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            storeRef.collection("invites").document(code).set(payload).await()
            Result.success(code)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateMemberPermissions(member: StoreMemberEntity): Result<Unit> {
        val path = "stores/$STORE_ID/members/${member.id}"
        return try {
            val safeRole = if (member.id == auth.currentUser?.uid || member.isDefaultLocal) "admin" else member.role
            val updated = member.copy(role = safeRole, updatedAt = System.currentTimeMillis())
            dao.upsertMember(updated)
            if (isFirebaseCloudEnabled() && auth.currentUser != null && !member.isDefaultLocal) {
                storeRef.collection("members").document(member.id).update(
                    mapOf(
                        "active" to member.active,
                        "role" to safeRole,
                        "devicePrefix" to member.devicePrefix,
                        "canCreateSale" to member.canCreateSale,
                        "canViewCostPrice" to member.canViewCostPrice,
                        "canViewProfit" to member.canViewProfit,
                        "canEditPrices" to member.canEditPrices,
                        "canDeleteInvoice" to member.canDeleteInvoice,
                        "canViewReports" to member.canViewReports,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            preferences.setCloudLastError(e.localizedMessage ?: "تعذّر تحديث صلاحيات العامل على Firebase")
            Result.failure(e)
        }
    }

    suspend fun revokeAndDeleteWorker(memberUid: String): Result<Unit> {
        val path = "stores/$STORE_ID/members/$memberUid"
        return try {
            val existing = dao.getMember(memberUid)
            require(existing?.isDefaultLocal != true) { "لا يمكن حذف حساب المدير المحلي" }
            val currentUid = auth.currentUser?.uid
            require(memberUid != currentUid) { "لا يمكن حذف حساب المدير الرئيسي" }
            if (isFirebaseCloudEnabled() && auth.currentUser != null) {
                storeRef.collection("members").document(memberUid).delete().await()
            }
            existing?.let {
                dao.upsertMember(it.copy(active = false, deleted = true, updatedAt = System.currentTimeMillis()))
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            preferences.setCloudLastError(e.localizedMessage ?: "تعذّر حذف العامل من Firebase")
            Result.failure(e)
        }
    }

    fun observeRemoteMembers(ownerUid: String): Flow<List<StoreMemberEntity>> {
        val path = "stores/$STORE_ID/members"
        return storeRef.collection("members")
            .snapshots()
            .map { snapshot -> snapshot.documents.map { parseMemberSnapshot(it) } }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                if (auth.currentUser != null) {
                    handleFirestoreError(firestoreError ?: error, OperationType.LIST, path)
                }
                emit(emptyList())
            }
    }

    /**
     * Starts real-time Firestore snapshot listeners so invoices, stock movements, products,
     * and member permissions created on any worker/admin device appear immediately across all phones.
     */
    fun startRealtimeSync(
        scope: CoroutineScope,
        uid: String,
        isAdmin: Boolean,
        canViewReports: Boolean,
        onMembershipChanged: (MembershipResolution) -> Unit
    ): Job {
        return scope.launch(Dispatchers.IO) {
            if (!isFirebaseCloudEnabled() || auth.currentUser == null) {
                return@launch
            }
            // 1. Real-time watch on current user's membership & permissions (suspends/updates live)
            launch {
                storeRef.collection("members").document(uid)
                    .snapshots()
                    .catch { err ->
                        if (err is CancellationException) throw err
                        Log.w(TAG, "Self member listener error: ${err.message}")
                    }
                    .collect { doc ->
                        if (!doc.exists()) {
                            onMembershipChanged(MembershipResolution.Suspended("تم حذف صلاحية دخولك من قِبل مدير المتجر"))
                        } else {
                            val updatedMember = parseMemberSnapshot(doc)
                            dao.upsertMember(updatedMember)
                            if (!updatedMember.active) {
                                onMembershipChanged(MembershipResolution.Suspended("تم إيقاف حسابك من قِبل مدير المتجر"))
                            } else {
                                onMembershipChanged(MembershipResolution.Active(updatedMember))
                            }
                        }
                    }
            }

            // 2. Shared operational collections (Admin + all active workers)
            launch {
                listenCollection("categories") { docs ->
                    val pending = dao.getPendingEntityIds("categories").toSet()
                    val list = docs.filter { it.id !in pending }.map(::parseCategory)
                    if (list.isNotEmpty()) dao.upsertCategories(list)
                }
            }
            launch {
                listenCollection("products") { docs ->
                    val pending = dao.getPendingEntityIds("products").toSet()
                    val list = docs.filter { it.id !in pending }.map(::parseProduct)
                    if (list.isNotEmpty()) dao.upsertProducts(list)
                }
            }
            launch {
                listenCollection("exchange_rates") { docs ->
                    val pending = dao.getPendingEntityIds("exchange_rates").toSet()
                    val list = docs.filter { it.id !in pending }.map(::parseExchangeRate)
                    if (list.isNotEmpty()) dao.upsertExchangeRates(list)
                }
            }
            launch {
                listenCollection("customers") { docs ->
                    val pending = dao.getPendingEntityIds("customers").toSet()
                    val list = docs.filter { it.id !in pending }.map(::parseCustomer)
                    if (list.isNotEmpty()) dao.upsertCustomers(list)
                }
            }
            launch {
                listenCollection("invoices") { docs ->
                    val pending = dao.getPendingEntityIds("invoices").toSet()
                    val list = docs.filter { it.id !in pending }.map(::parseInvoice)
                    if (list.isNotEmpty()) dao.upsertInvoices(list)
                }
            }
            launch {
                listenCollection("invoice_items") { docs ->
                    val pending = dao.getPendingEntityIds("invoice_items").toSet()
                    val list = docs.filter { it.id !in pending }.map(::parseInvoiceItem)
                    if (list.isNotEmpty()) dao.insertInvoiceItems(list)
                }
            }
            launch {
                listenCollection("stock_movements") { docs ->
                    val pending = dao.getPendingEntityIds("stock_movements").toSet()
                    val list = docs.filter { it.id !in pending }.map(::parseStockMovement)
                    if (list.isNotEmpty()) dao.upsertStockMovements(list)
                }
            }
            launch {
                listenCollection("payments") { docs ->
                    val pending = dao.getPendingEntityIds("payments").toSet()
                    val list = docs.filter { it.id !in pending }.map(::parsePayment)
                    if (list.isNotEmpty()) dao.upsertPayments(list)
                }
            }

            // 3. Reports & financial collections (Admin + workers granted canViewReports)
            if (isAdmin || canViewReports) {
                launch {
                    listenCollection("suppliers") { docs ->
                        val pending = dao.getPendingEntityIds("suppliers").toSet()
                        val list = docs.filter { it.id !in pending }.map(::parseSupplier)
                        if (list.isNotEmpty()) dao.upsertSuppliers(list)
                    }
                }
                launch {
                    listenCollection("expenses") { docs ->
                        val pending = dao.getPendingEntityIds("expenses").toSet()
                        val list = docs.filter { it.id !in pending }.map(::parseExpense)
                        if (list.isNotEmpty()) dao.upsertExpenses(list)
                    }
                }
                launch {
                    listenCollection("daily_summaries") { docs ->
                        val pending = dao.getPendingEntityIds("daily_summaries").toSet()
                        val list = docs.filter { it.id !in pending }.map(::parseDailySummary)
                        if (list.isNotEmpty()) dao.upsertDailySummaries(list)
                    }
                }
                launch {
                    listenCollection("monthly_summaries") { docs ->
                        val pending = dao.getPendingEntityIds("monthly_summaries").toSet()
                        val list = docs.filter { it.id !in pending }.map(::parseMonthlySummary)
                        if (list.isNotEmpty()) dao.upsertMonthlySummaries(list)
                    }
                }
            }

            // 4. Admin-only collections: all workers & real-time audit logs across devices
            if (isAdmin) {
                launch {
                    listenCollection("members") { docs ->
                        val list = docs.map(::parseMemberSnapshot)
                        if (list.isNotEmpty()) dao.upsertMembers(list)
                    }
                }
                launch {
                    listenCollection("audit_logs") { docs ->
                        val pending = dao.getPendingEntityIds("audit_logs").toSet()
                        val list = docs.filter { it.id !in pending }.map(::parseAuditLog)
                        if (list.isNotEmpty()) dao.upsertAuditLogs(list)
                    }
                }
            }
        }
    }

    private suspend fun listenCollection(
        collectionName: String,
        onDocs: suspend (List<DocumentSnapshot>) -> Unit
    ) {
        val path = "stores/$STORE_ID/$collectionName"
        storeRef.collection(collectionName)
            .snapshots()
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                if (auth.currentUser != null) {
                    handleFirestoreError(firestoreError ?: error, OperationType.LIST, path)
                }
            }
            .collect { snapshot ->
                onDocs(snapshot.documents)
                preferences.recordSyncTime()
            }
    }

    /**
     * Bidirectional batched sync between local Room sync_queue and Firestore.
     */
    suspend fun syncPendingQueueAndPull(): Result<Int> {
        if (!isFirebaseCloudEnabled()) {
            return Result.failure(IllegalStateException("الاتصال السحابي (Firebase) متوقف حالياً من إدارة الاتصال السحابي"))
        }
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("غير مسجل الدخول بحساب Google السحابي"))
        var syncedCount = 0
        return try {
            val settings = dao.getSettings()
            val ownerUid = settings?.ownerUid?.ifBlank { uid } ?: uid
            val members = dao.getAllMembersList()
            val activeMemberUids = (members.filter { it.active }.map { it.id } + ownerUid + uid)
                .distinct().take(30)
            val reportViewerUids = (members.filter { it.active && (it.role == "admin" || it.canViewReports) }.map { it.id } + ownerUid)
                .distinct().take(30)

            val currentMember = dao.getMember(uid)
            val isAdminUser = currentMember?.role == "admin" || uid == ownerUid
            val canViewReports = isAdminUser || currentMember?.canViewReports == true

            val pending = dao.getPendingSyncQueue()
            if (pending.isNotEmpty()) {
                val batch = db.batch()
                val batchItems = pending.take(400)
                for (item in batchItems) {
                    val docRef = if (item.entityType == "stores") {
                        storeRef
                    } else {
                        storeRef.collection(item.entityType).document(item.entityId)
                    }
                    val existsRemotely = if (item.entityType == "stores") {
                        true
                    } else if (item.entityType == "daily_summaries" || item.entityType == "monthly_summaries") {
                        false
                    } else {
                        runCatching { docRef.get().await().exists() }.getOrDefault(false)
                    }
                    // Skip immutable collections if already uploaded
                    if (existsRemotely && (item.entityType == "stock_movements" || item.entityType == "audit_logs")) {
                        continue
                    }
                    val payload = buildFirestorePayload(
                        entityType = item.entityType,
                        entityId = item.entityId,
                        ownerUid = ownerUid,
                        memberUids = activeMemberUids,
                        reportViewerUids = reportViewerUids,
                        isAdminUser = isAdminUser,
                        existsRemotely = existsRemotely,
                        canEditPrices = currentMember?.canEditPrices == true
                    ) ?: continue
                    batch.set(docRef, payload, SetOptions.merge())
                }
                batch.commit().await()
                val now = System.currentTimeMillis()
                for (item in batchItems) {
                    dao.updateSyncItem(item.copy(syncStatus = "SYNCED", updatedAt = now))
                    syncedCount++
                }
                dao.pruneSyncedQueue(now - 7L * 24L * 3600L * 1000L)
            }

            // Pull all permitted shared collections so offline-created worker invoices & catalog merge immediately
            pullCollection("categories", ::parseCategory)?.let { if (it.isNotEmpty()) dao.upsertCategories(it) }
            pullCollection("products", ::parseProduct)?.let { if (it.isNotEmpty()) dao.upsertProducts(it) }
            pullCollection("exchange_rates", ::parseExchangeRate)?.let { if (it.isNotEmpty()) dao.upsertExchangeRates(it) }
            pullCollection("customers", ::parseCustomer)?.let { if (it.isNotEmpty()) dao.upsertCustomers(it) }
            pullCollection("invoices", ::parseInvoice)?.let { if (it.isNotEmpty()) dao.upsertInvoices(it) }
            pullCollection("invoice_items", ::parseInvoiceItem)?.let { if (it.isNotEmpty()) dao.insertInvoiceItems(it) }
            pullCollection("stock_movements", ::parseStockMovement)?.let { if (it.isNotEmpty()) dao.upsertStockMovements(it) }
            pullCollection("payments", ::parsePayment)?.let { if (it.isNotEmpty()) dao.upsertPayments(it) }

            if (canViewReports) {
                pullCollection("suppliers", ::parseSupplier)?.let { if (it.isNotEmpty()) dao.upsertSuppliers(it) }
                pullCollection("expenses", ::parseExpense)?.let { if (it.isNotEmpty()) dao.upsertExpenses(it) }
                pullCollection("daily_summaries", ::parseDailySummary)?.let { if (it.isNotEmpty()) dao.upsertDailySummaries(it) }
                pullCollection("monthly_summaries", ::parseMonthlySummary)?.let { if (it.isNotEmpty()) dao.upsertMonthlySummaries(it) }
            }

            if (isAdminUser) {
                pullCollection("members", ::parseMemberSnapshot)?.let { if (it.isNotEmpty()) dao.upsertMembers(it) }
                pullCollection("audit_logs", ::parseAuditLog)?.let { if (it.isNotEmpty()) dao.upsertAuditLogs(it) }
            }

            preferences.recordSyncTime()
            preferences.setCloudLastError("")
            Result.success(syncedCount)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Sync error: ${e.message}")
            handleFirestoreError(e, OperationType.WRITE, "stores/$STORE_ID")
            preferences.setCloudLastError(e.localizedMessage ?: "تعذّر الاتصال بخدمة Firebase")
            Result.failure(e)
        }
    }

    private suspend fun <T> pullCollection(
        collectionName: String,
        mapper: (DocumentSnapshot) -> T
    ): List<T>? {
        val path = "stores/$STORE_ID/$collectionName"
        return try {
            val snap = storeRef.collection(collectionName).get().await()
            snap.documents.map(mapper)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            null
        }
    }

    private fun parseCategory(doc: DocumentSnapshot): CategoryEntity {
        val now = System.currentTimeMillis()
        return CategoryEntity(
            id = doc.id,
            name = doc.getString("name").orEmpty(),
            iconKey = doc.getString("iconKey") ?: "hardware",
            sortOrder = (doc.getLong("sortOrder") ?: 0L).toInt(),
            createdAt = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: now,
            updatedAt = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: now,
            createdBy = doc.getString("createdBy").orEmpty(),
            deleted = doc.getBoolean("deleted") ?: false,
            syncStatus = "SYNCED"
        )
    }

    private fun parseProduct(doc: DocumentSnapshot): ProductEntity {
        val now = System.currentTimeMillis()
        return ProductEntity(
            id = doc.id,
            name = doc.getString("name").orEmpty(),
            categoryId = doc.getString("categoryId").orEmpty(),
            subCategory = doc.getString("subCategory").orEmpty(),
            sku = doc.getString("sku").orEmpty(),
            barcode = doc.getString("barcode").orEmpty(),
            unit = doc.getString("unit") ?: "قطعة",
            wholesaleUnit = doc.getString("wholesaleUnit") ?: "كرتونة",
            unitsPerWholesale = doc.getDouble("unitsPerWholesale") ?: 1.0,
            purchasePrice = doc.getDouble("purchasePrice") ?: 0.0,
            purchaseCurrency = doc.getString("purchaseCurrency") ?: "USD",
            weightedAvgCostUsd = doc.getDouble("weightedAvgCostUsd") ?: 0.0,
            retailPrice = doc.getDouble("retailPrice") ?: 0.0,
            wholesalePrice = doc.getDouble("wholesalePrice") ?: 0.0,
            saleCurrency = doc.getString("saleCurrency") ?: "USD",
            quantity = doc.getDouble("quantity") ?: 0.0,
            minStockAlert = doc.getDouble("minStockAlert") ?: 5.0,
            defaultSupplierId = doc.getString("defaultSupplierId").orEmpty(),
            notes = doc.getString("notes").orEmpty(),
            createdAt = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: now,
            updatedAt = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: now,
            createdBy = doc.getString("createdBy").orEmpty(),
            deleted = doc.getBoolean("deleted") ?: false,
            syncStatus = "SYNCED"
        )
    }

    private fun parseExchangeRate(doc: DocumentSnapshot): ExchangeRateEntity {
        val now = System.currentTimeMillis()
        return ExchangeRateEntity(
            id = doc.id,
            rateSypPerUsd = doc.getDouble("rateSypPerUsd") ?: 15000.0,
            rateDate = doc.getString("rateDate").orEmpty(),
            note = doc.getString("note").orEmpty(),
            createdAt = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: now,
            updatedAt = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: now,
            createdBy = doc.getString("createdBy").orEmpty(),
            deleted = false,
            syncStatus = "SYNCED"
        )
    }

    private fun parseCustomer(doc: DocumentSnapshot): CustomerEntity {
        val now = System.currentTimeMillis()
        return CustomerEntity(
            id = doc.id,
            name = doc.getString("name").orEmpty(),
            phone = doc.getString("phone").orEmpty(),
            address = doc.getString("address").orEmpty(),
            creditLimitUsd = doc.getDouble("creditLimitUsd") ?: 0.0,
            balanceUsd = doc.getDouble("balanceUsd") ?: 0.0,
            notes = doc.getString("notes").orEmpty(),
            createdAt = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: now,
            updatedAt = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: now,
            createdBy = doc.getString("createdBy").orEmpty(),
            deleted = doc.getBoolean("deleted") ?: false,
            syncStatus = "SYNCED"
        )
    }

    private fun parseSupplier(doc: DocumentSnapshot): SupplierEntity {
        val now = System.currentTimeMillis()
        return SupplierEntity(
            id = doc.id,
            name = doc.getString("name").orEmpty(),
            phone = doc.getString("phone").orEmpty(),
            address = doc.getString("address").orEmpty(),
            balanceUsd = doc.getDouble("balanceUsd") ?: 0.0,
            notes = doc.getString("notes").orEmpty(),
            createdAt = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: now,
            updatedAt = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: now,
            createdBy = doc.getString("createdBy").orEmpty(),
            deleted = doc.getBoolean("deleted") ?: false,
            syncStatus = "SYNCED"
        )
    }

    private fun parseInvoice(doc: DocumentSnapshot): InvoiceEntity {
        val now = System.currentTimeMillis()
        val createdAt = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: now
        val updatedAt = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: now
        return InvoiceEntity(
            id = doc.id,
            invoiceNumber = doc.getString("invoiceNumber").orEmpty(),
            invoiceType = doc.getString("invoiceType") ?: "SALE",
            partyId = doc.getString("partyId").orEmpty(),
            partyName = doc.getString("partyName") ?: "زبون نقدي",
            paymentMethod = doc.getString("paymentMethod") ?: "CASH",
            currency = doc.getString("currency") ?: "USD",
            exchangeRateSnapshot = doc.getDouble("exchangeRateSnapshot") ?: 15000.0,
            subtotalUsd = doc.getDouble("subtotalUsd") ?: 0.0,
            discountUsd = doc.getDouble("discountUsd") ?: 0.0,
            totalUsd = doc.getDouble("totalUsd") ?: 0.0,
            paidUsd = doc.getDouble("paidUsd") ?: 0.0,
            remainingUsd = doc.getDouble("remainingUsd") ?: 0.0,
            totalProfitUsd = doc.getDouble("totalProfitUsd") ?: 0.0,
            status = doc.getString("status") ?: "ACTIVE",
            notes = doc.getString("notes").orEmpty(),
            deviceName = doc.getString("deviceName").orEmpty(),
            dateKey = doc.getString("dateKey")?.ifBlank { CurrencyUtils.todayDateKey(createdAt) }
                ?: CurrencyUtils.todayDateKey(createdAt),
            monthKey = doc.getString("monthKey")?.ifBlank { CurrencyUtils.monthKey(createdAt) }
                ?: CurrencyUtils.monthKey(createdAt),
            operationId = doc.getString("operationId").orEmpty(),
            createdByName = doc.getString("createdByName").orEmpty(),
            createdAt = createdAt,
            updatedAt = updatedAt,
            createdBy = doc.getString("createdBy").orEmpty(),
            deleted = doc.getBoolean("deleted") ?: false,
            syncStatus = "SYNCED"
        )
    }

    private fun parseInvoiceItem(doc: DocumentSnapshot): InvoiceItemEntity {
        val now = System.currentTimeMillis()
        return InvoiceItemEntity(
            id = doc.id,
            invoiceId = doc.getString("invoiceId").orEmpty(),
            productId = doc.getString("productId").orEmpty(),
            productName = doc.getString("productName").orEmpty(),
            unit = doc.getString("unit") ?: "قطعة",
            quantity = doc.getDouble("quantity") ?: 0.0,
            unitCostUsdSnapshot = doc.getDouble("unitCostUsdSnapshot") ?: 0.0,
            unitPriceUsdSnapshot = doc.getDouble("unitPriceUsdSnapshot") ?: 0.0,
            discountUsd = doc.getDouble("discountUsd") ?: 0.0,
            lineTotalUsd = doc.getDouble("lineTotalUsd") ?: 0.0,
            lineProfitUsd = doc.getDouble("lineProfitUsd") ?: 0.0,
            createdAt = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: now,
            updatedAt = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: now,
            createdBy = doc.getString("createdBy").orEmpty(),
            deleted = false,
            syncStatus = "SYNCED"
        )
    }

    private fun parseStockMovement(doc: DocumentSnapshot): StockMovementEntity {
        val now = System.currentTimeMillis()
        return StockMovementEntity(
            id = doc.id,
            productId = doc.getString("productId").orEmpty(),
            productName = doc.getString("productName").orEmpty(),
            movementType = doc.getString("movementType") ?: "SALE",
            quantityDelta = doc.getDouble("quantityDelta") ?: 0.0,
            unitCostUsd = doc.getDouble("unitCostUsd") ?: 0.0,
            referenceId = doc.getString("referenceId").orEmpty(),
            note = doc.getString("note").orEmpty(),
            createdByName = doc.getString("createdByName").orEmpty(),
            createdAt = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: now,
            updatedAt = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: now,
            createdBy = doc.getString("createdBy").orEmpty(),
            deleted = false,
            syncStatus = "SYNCED"
        )
    }

    private fun parsePayment(doc: DocumentSnapshot): PaymentEntity {
        val now = System.currentTimeMillis()
        return PaymentEntity(
            id = doc.id,
            partyType = doc.getString("partyType") ?: "CUSTOMER",
            partyId = doc.getString("partyId").orEmpty(),
            partyName = doc.getString("partyName").orEmpty(),
            invoiceId = doc.getString("invoiceId").orEmpty(),
            amountUsd = doc.getDouble("amountUsd") ?: 0.0,
            currency = doc.getString("currency") ?: "USD",
            exchangeRateSnapshot = doc.getDouble("exchangeRateSnapshot") ?: 15000.0,
            note = doc.getString("note").orEmpty(),
            createdAt = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: now,
            updatedAt = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: now,
            createdBy = doc.getString("createdBy").orEmpty(),
            deleted = false,
            syncStatus = "SYNCED"
        )
    }

    private fun parseExpense(doc: DocumentSnapshot): ExpenseEntity {
        val now = System.currentTimeMillis()
        return ExpenseEntity(
            id = doc.id,
            category = doc.getString("category").orEmpty(),
            title = doc.getString("title").orEmpty(),
            amount = doc.getDouble("amount") ?: 0.0,
            currency = doc.getString("currency") ?: "USD",
            exchangeRateSnapshot = doc.getDouble("exchangeRateSnapshot") ?: 15000.0,
            amountUsd = doc.getDouble("amountUsd") ?: 0.0,
            expenseDate = doc.getString("expenseDate").orEmpty(),
            note = doc.getString("note").orEmpty(),
            entryType = doc.getString("entryType") ?: "EXPENSE",
            createdAt = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: now,
            updatedAt = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: now,
            createdBy = doc.getString("createdBy").orEmpty(),
            deleted = doc.getBoolean("deleted") ?: false,
            syncStatus = "SYNCED"
        )
    }

    private fun parseDailySummary(doc: DocumentSnapshot): DailySummaryEntity {
        val now = System.currentTimeMillis()
        return DailySummaryEntity(
            id = doc.id,
            dateKey = doc.getString("dateKey") ?: doc.id,
            salesUsd = doc.getDouble("salesUsd") ?: 0.0,
            purchasesUsd = doc.getDouble("purchasesUsd") ?: 0.0,
            grossProfitUsd = doc.getDouble("grossProfitUsd") ?: 0.0,
            expensesUsd = doc.getDouble("expensesUsd") ?: 0.0,
            withdrawalsUsd = doc.getDouble("withdrawalsUsd") ?: 0.0,
            lossesUsd = doc.getDouble("lossesUsd") ?: 0.0,
            netProfitUsd = doc.getDouble("netProfitUsd") ?: 0.0,
            cashReceivedUsd = doc.getDouble("cashReceivedUsd") ?: 0.0,
            invoiceCount = (doc.getLong("invoiceCount") ?: 0L).toInt(),
            createdAt = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: now,
            updatedAt = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: now,
            syncStatus = "SYNCED"
        )
    }

    private fun parseMonthlySummary(doc: DocumentSnapshot): MonthlySummaryEntity {
        val now = System.currentTimeMillis()
        return MonthlySummaryEntity(
            id = doc.id,
            monthKey = doc.getString("monthKey") ?: doc.id,
            salesUsd = doc.getDouble("salesUsd") ?: 0.0,
            purchasesUsd = doc.getDouble("purchasesUsd") ?: 0.0,
            grossProfitUsd = doc.getDouble("grossProfitUsd") ?: 0.0,
            expensesUsd = doc.getDouble("expensesUsd") ?: 0.0,
            withdrawalsUsd = doc.getDouble("withdrawalsUsd") ?: 0.0,
            lossesUsd = doc.getDouble("lossesUsd") ?: 0.0,
            netProfitUsd = doc.getDouble("netProfitUsd") ?: 0.0,
            invoiceCount = (doc.getLong("invoiceCount") ?: 0L).toInt(),
            createdAt = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: now,
            updatedAt = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: now,
            syncStatus = "SYNCED"
        )
    }

    private fun parseAuditLog(doc: DocumentSnapshot): AuditLogEntity {
        val now = System.currentTimeMillis()
        return AuditLogEntity(
            id = doc.id,
            actorUid = doc.getString("actorUid").orEmpty(),
            actorName = doc.getString("actorName").orEmpty(),
            deviceModel = doc.getString("deviceModel").orEmpty(),
            actionType = doc.getString("actionType").orEmpty(),
            entityType = doc.getString("entityType").orEmpty(),
            entityId = doc.getString("entityId").orEmpty(),
            summary = doc.getString("summary").orEmpty(),
            createdAt = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: now,
            updatedAt = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: now,
            createdBy = doc.getString("actorUid").orEmpty(),
            syncStatus = "SYNCED"
        )
    }

    private suspend fun buildFirestorePayload(
        entityType: String,
        entityId: String,
        ownerUid: String,
        memberUids: List<String>,
        reportViewerUids: List<String>,
        isAdminUser: Boolean,
        existsRemotely: Boolean,
        canEditPrices: Boolean
    ): Map<String, Any>? {
        fun MutableMap<String, Any>.withTimestamps() {
            if (!existsRemotely) {
                put("createdAt", FieldValue.serverTimestamp())
            }
            put("updatedAt", FieldValue.serverTimestamp())
        }

        return when (entityType) {
            "stores" -> dao.getSettings()?.let { s ->
                mutableMapOf<String, Any>(
                    "ownerUid" to ownerUid,
                    "storeName" to s.storeName,
                    "ownerName" to s.ownerName,
                    "phone" to s.phone,
                    "address" to s.address,
                    "receiptFooter" to s.receiptFooter,
                    "primaryCurrency" to s.primaryCurrency,
                    "numeralStyle" to s.numeralStyle,
                    "profitPercentMode" to s.profitPercentMode,
                    "archiveAfterDays" to s.archiveAfterDays,
                    "memberUids" to memberUids
                ).apply { withTimestamps() }
            }
            "categories" -> dao.getAllCategoriesList().firstOrNull { it.id == entityId }?.let { c ->
                mutableMapOf<String, Any>(
                    "storeOwnerUid" to ownerUid,
                    "memberUids" to memberUids,
                    "name" to c.name,
                    "iconKey" to c.iconKey,
                    "sortOrder" to c.sortOrder,
                    "createdBy" to c.createdBy.ifBlank { ownerUid },
                    "deleted" to c.deleted
                ).apply { withTimestamps() }
            }
            "products" -> dao.getProductById(entityId)?.let { p ->
                if (existsRemotely && !isAdminUser) {
                    if (canEditPrices) {
                        mapOf(
                            "retailPrice" to p.retailPrice,
                            "wholesalePrice" to p.wholesalePrice,
                            "saleCurrency" to p.saleCurrency,
                            "quantity" to p.quantity,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    } else {
                        mapOf(
                            "quantity" to p.quantity,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    }
                } else {
                    mutableMapOf<String, Any>(
                        "storeOwnerUid" to ownerUid,
                        "memberUids" to memberUids,
                        "name" to p.name,
                        "categoryId" to p.categoryId,
                        "subCategory" to p.subCategory,
                        "sku" to p.sku,
                        "barcode" to p.barcode,
                        "unit" to p.unit,
                        "wholesaleUnit" to p.wholesaleUnit,
                        "unitsPerWholesale" to p.unitsPerWholesale,
                        "purchasePrice" to p.purchasePrice,
                        "purchaseCurrency" to p.purchaseCurrency,
                        "weightedAvgCostUsd" to p.weightedAvgCostUsd,
                        "retailPrice" to p.retailPrice,
                        "wholesalePrice" to p.wholesalePrice,
                        "saleCurrency" to p.saleCurrency,
                        "quantity" to p.quantity,
                        "minStockAlert" to p.minStockAlert,
                        "defaultSupplierId" to p.defaultSupplierId,
                        "notes" to p.notes,
                        "createdBy" to p.createdBy.ifBlank { ownerUid },
                        "deleted" to p.deleted
                    ).apply { withTimestamps() }
                }
            }
            "exchange_rates" -> dao.getLatestExchangeRate()?.takeIf { it.id == entityId }?.let { r ->
                mutableMapOf<String, Any>(
                    "storeOwnerUid" to ownerUid,
                    "memberUids" to memberUids,
                    "rateSypPerUsd" to r.rateSypPerUsd,
                    "rateDate" to r.rateDate,
                    "note" to r.note,
                    "createdBy" to r.createdBy.ifBlank { ownerUid }
                ).apply { withTimestamps() }
            }
            "customers" -> dao.getCustomerById(entityId)?.let { c ->
                if (existsRemotely && !isAdminUser) {
                    mapOf(
                        "balanceUsd" to c.balanceUsd,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                } else {
                    mutableMapOf<String, Any>(
                        "storeOwnerUid" to ownerUid,
                        "memberUids" to memberUids,
                        "name" to c.name,
                        "phone" to c.phone,
                        "address" to c.address,
                        "creditLimitUsd" to c.creditLimitUsd,
                        "balanceUsd" to c.balanceUsd,
                        "notes" to c.notes,
                        "createdBy" to c.createdBy.ifBlank { ownerUid },
                        "deleted" to c.deleted
                    ).apply { withTimestamps() }
                }
            }
            "suppliers" -> dao.getSupplierById(entityId)?.let { s ->
                mutableMapOf<String, Any>(
                    "storeOwnerUid" to ownerUid,
                    "reportViewerUids" to reportViewerUids,
                    "name" to s.name,
                    "phone" to s.phone,
                    "address" to s.address,
                    "balanceUsd" to s.balanceUsd,
                    "notes" to s.notes,
                    "createdBy" to s.createdBy.ifBlank { ownerUid },
                    "deleted" to s.deleted
                ).apply { withTimestamps() }
            }
            "invoices" -> dao.getInvoiceById(entityId)?.let { inv ->
                if (existsRemotely && !isAdminUser) {
                    mapOf(
                        "status" to inv.status,
                        "deleted" to inv.deleted,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                } else {
                    mutableMapOf<String, Any>(
                        "storeOwnerUid" to ownerUid,
                        "memberUids" to memberUids,
                        "invoiceNumber" to inv.invoiceNumber,
                        "invoiceType" to inv.invoiceType,
                        "partyId" to inv.partyId,
                        "partyName" to inv.partyName,
                        "paymentMethod" to inv.paymentMethod,
                        "currency" to inv.currency,
                        "exchangeRateSnapshot" to inv.exchangeRateSnapshot,
                        "subtotalUsd" to inv.subtotalUsd,
                        "discountUsd" to inv.discountUsd,
                        "totalUsd" to inv.totalUsd,
                        "paidUsd" to inv.paidUsd,
                        "remainingUsd" to inv.remainingUsd,
                        "totalProfitUsd" to inv.totalProfitUsd,
                        "status" to inv.status,
                        "notes" to inv.notes,
                        "deviceName" to inv.deviceName,
                        "dateKey" to inv.dateKey,
                        "monthKey" to inv.monthKey,
                        "operationId" to inv.operationId.ifBlank { inv.id },
                        "createdBy" to inv.createdBy.ifBlank { ownerUid },
                        "createdByName" to inv.createdByName.ifBlank { "المتجر" },
                        "deleted" to inv.deleted
                    ).apply { withTimestamps() }
                }
            }
            "expenses" -> dao.getExpenseById(entityId)?.let { e ->
                mutableMapOf<String, Any>(
                    "storeOwnerUid" to ownerUid,
                    "reportViewerUids" to reportViewerUids,
                    "category" to e.category,
                    "title" to e.title,
                    "amount" to e.amount,
                    "currency" to e.currency,
                    "exchangeRateSnapshot" to e.exchangeRateSnapshot,
                    "amountUsd" to e.amountUsd,
                    "expenseDate" to e.expenseDate,
                    "note" to e.note,
                    "entryType" to e.entryType,
                    "createdBy" to e.createdBy.ifBlank { ownerUid },
                    "deleted" to e.deleted
                ).apply { withTimestamps() }
            }
            "daily_summaries" -> dao.getDailySummary(entityId)?.let { d ->
                mapOf(
                    "storeOwnerUid" to ownerUid,
                    "reportViewerUids" to reportViewerUids,
                    "dateKey" to d.dateKey,
                    "salesUsd" to d.salesUsd,
                    "purchasesUsd" to d.purchasesUsd,
                    "grossProfitUsd" to d.grossProfitUsd,
                    "expensesUsd" to d.expensesUsd,
                    "withdrawalsUsd" to d.withdrawalsUsd,
                    "lossesUsd" to d.lossesUsd,
                    "netProfitUsd" to d.netProfitUsd,
                    "cashReceivedUsd" to d.cashReceivedUsd,
                    "invoiceCount" to d.invoiceCount,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            }
            "monthly_summaries" -> dao.getMonthlySummary(entityId)?.let { m ->
                mapOf(
                    "storeOwnerUid" to ownerUid,
                    "reportViewerUids" to reportViewerUids,
                    "monthKey" to m.monthKey,
                    "salesUsd" to m.salesUsd,
                    "purchasesUsd" to m.purchasesUsd,
                    "grossProfitUsd" to m.grossProfitUsd,
                    "expensesUsd" to m.expensesUsd,
                    "withdrawalsUsd" to m.withdrawalsUsd,
                    "lossesUsd" to m.lossesUsd,
                    "netProfitUsd" to m.netProfitUsd,
                    "invoiceCount" to m.invoiceCount,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            }
            "invoice_items" -> dao.getInvoiceItemById(entityId)?.let { item ->
                mutableMapOf<String, Any>(
                    "storeOwnerUid" to ownerUid,
                    "memberUids" to memberUids,
                    "invoiceId" to item.invoiceId,
                    "productId" to item.productId,
                    "productName" to item.productName,
                    "unit" to item.unit,
                    "quantity" to item.quantity,
                    "unitCostUsdSnapshot" to item.unitCostUsdSnapshot,
                    "unitPriceUsdSnapshot" to item.unitPriceUsdSnapshot,
                    "discountUsd" to item.discountUsd,
                    "lineTotalUsd" to item.lineTotalUsd,
                    "lineProfitUsd" to item.lineProfitUsd,
                    "createdBy" to item.createdBy.ifBlank { ownerUid }
                ).apply { withTimestamps() }
            }
            "stock_movements" -> dao.getStockMovementById(entityId)?.let { mov ->
                mutableMapOf<String, Any>(
                    "storeOwnerUid" to ownerUid,
                    "memberUids" to memberUids,
                    "productId" to mov.productId,
                    "productName" to mov.productName,
                    "movementType" to mov.movementType,
                    "quantityDelta" to mov.quantityDelta,
                    "unitCostUsd" to mov.unitCostUsd,
                    "referenceId" to mov.referenceId,
                    "note" to mov.note,
                    "createdBy" to mov.createdBy.ifBlank { ownerUid },
                    "createdByName" to mov.createdByName.ifBlank { "المتجر" }
                ).apply { withTimestamps() }
            }
            "payments" -> dao.getPaymentById(entityId)?.let { pay ->
                mutableMapOf<String, Any>(
                    "storeOwnerUid" to ownerUid,
                    "memberUids" to memberUids,
                    "partyType" to pay.partyType,
                    "partyId" to pay.partyId,
                    "partyName" to pay.partyName,
                    "invoiceId" to pay.invoiceId,
                    "amountUsd" to pay.amountUsd,
                    "currency" to pay.currency,
                    "exchangeRateSnapshot" to pay.exchangeRateSnapshot,
                    "note" to pay.note,
                    "createdBy" to pay.createdBy.ifBlank { ownerUid }
                ).apply { withTimestamps() }
            }
            "audit_logs" -> dao.getAuditLogById(entityId)?.let { log ->
                mutableMapOf<String, Any>(
                    "storeOwnerUid" to ownerUid,
                    "actorUid" to log.actorUid.ifBlank { ownerUid },
                    "actorName" to log.actorName.ifBlank { "المستخدم" },
                    "deviceModel" to log.deviceModel.ifBlank { "Android" },
                    "actionType" to log.actionType,
                    "entityType" to log.entityType,
                    "entityId" to log.entityId,
                    "summary" to log.summary
                ).apply { withTimestamps() }
            }
            else -> null
        }
    }

    private fun parseMemberSnapshot(doc: DocumentSnapshot): StoreMemberEntity {
        val now = System.currentTimeMillis()
        return StoreMemberEntity(
            id = doc.id,
            storeOwnerUid = doc.getString("storeOwnerUid").orEmpty(),
            email = doc.getString("email").orEmpty(),
            displayName = doc.getString("displayName").orEmpty(),
            role = doc.getString("role") ?: "worker",
            active = doc.getBoolean("active") ?: true,
            devicePrefix = doc.getString("devicePrefix") ?: "W1",
            inviteCode = doc.getString("inviteCode").orEmpty(),
            canCreateSale = doc.getBoolean("canCreateSale") ?: true,
            canViewCostPrice = doc.getBoolean("canViewCostPrice") ?: false,
            canViewProfit = doc.getBoolean("canViewProfit") ?: false,
            canEditPrices = doc.getBoolean("canEditPrices") ?: false,
            canDeleteInvoice = doc.getBoolean("canDeleteInvoice") ?: false,
            canViewReports = doc.getBoolean("canViewReports") ?: false,
            createdAt = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: now,
            updatedAt = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: now
        )
    }

    /**
     * Persists ONLY non-secret backup metadata to the Admin-restricted admin_config/backup doc.
     * Recovery passphrase and OAuth access tokens are NEVER sent to Firestore.
     */
    suspend fun saveAdminBackupConfigMetadata(
        backupAccountEmail: String,
        backupFolderId: String,
        autoBackupEnabled: Boolean,
        scheduleHour: Int,
        wifiOnly: Boolean,
        retentionCount: Int,
        lastBackupAt: Long,
        lastBackupSizeBytes: Long
    ) {
        val user = auth.currentUser ?: return
        val settings = dao.getSettings()
        val ownerUid = settings?.ownerUid?.ifBlank { user.uid } ?: user.uid
        val docRef = storeRef.collection("admin_config").document("backup")
        val path = "stores/$STORE_ID/admin_config/backup"
        try {
            val payload = mapOf(
                "storeOwnerUid" to ownerUid,
                "updatedByUid" to user.uid,
                "backupAccountEmail" to backupAccountEmail,
                "backupFolderId" to backupFolderId,
                "autoBackupEnabled" to autoBackupEnabled,
                "scheduleHour" to scheduleHour,
                "wifiOnly" to wifiOnly,
                "retentionCount" to retentionCount,
                "lastBackupAt" to lastBackupAt,
                "lastBackupSizeBytes" to lastBackupSizeBytes,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload, SetOptions.merge()).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
        }
    }

    suspend fun pushAdminBackupOperationLog(log: BackupOperationLogEntity) {
        val user = auth.currentUser ?: return
        val settings = dao.getSettings()
        val ownerUid = settings?.ownerUid?.ifBlank { user.uid } ?: user.uid
        val path = "stores/$STORE_ID/backup_logs/${log.id}"
        try {
            val payload = mapOf(
                "storeOwnerUid" to ownerUid,
                "actorUid" to user.uid,
                "operationType" to log.operationType,
                "triggerSource" to log.triggerSource,
                "status" to log.status,
                "fileName" to log.fileName,
                "driveFileId" to log.driveFileId,
                "sizeBytes" to log.sizeBytes,
                "checksumSha256" to log.checksumSha256,
                "backupAccountEmail" to log.backupAccountEmail,
                "formatVersion" to log.formatVersion,
                "summary" to log.summary,
                "errorMessage" to log.errorMessage,
                "createdAt" to FieldValue.serverTimestamp()
            )
            storeRef.collection("backup_logs").document(log.id).set(payload).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
        }
    }

    /**
     * Performs a live server round-trip check against Cloud Firestore (Source.SERVER)
     * to verify active database connectivity and report latency + offline persistence state.
     */
    suspend fun testFirestoreConnection(
        databaseId: String,
        persistenceEnabled: Boolean
    ): FirestoreConnectionStatus = withContext(Dispatchers.IO) {
        if (!isFirebaseCloudEnabled()) {
            return@withContext FirestoreConnectionStatus.Error(
                databaseId = databaseId,
                checkedAt = System.currentTimeMillis(),
                message = "الاتصال السحابي (Firebase) معطل حالياً — يعمل التطبيق محلياً بنسبة 100% عبر SQLite"
            )
        }
        val user = auth.currentUser
            ?: return@withContext FirestoreConnectionStatus.Error(
                databaseId = databaseId,
                checkedAt = System.currentTimeMillis(),
                message = "يجب تسجيل الدخول بحساب Google أولاً لاختبار الاتصال بقاعدة البيانات السحابية"
            )
        val memberPath = "stores/$STORE_ID/members/${user.uid}"
        val start = System.currentTimeMillis()
        try {
            val snap = withTimeout(8000L) {
                storeRef.collection("members").document(user.uid).get(Source.SERVER).await()
            }
            val latencyMs = (System.currentTimeMillis() - start).coerceAtLeast(1L)
            val isServer = !snap.metadata.isFromCache
            preferences.recordSyncTime()
            preferences.setCloudLastError("")
            FirestoreConnectionStatus.Connected(
                latencyMs = latencyMs,
                databaseId = databaseId,
                storeExists = snap.exists(),
                persistenceEnabled = persistenceEnabled,
                checkedAt = System.currentTimeMillis(),
                message = if (isServer) {
                    "متصل فعلياً بقاعدة بيانات Firebase Firestore (${latencyMs} ms)"
                } else {
                    "تم التحقق من الاتصال عبر Firestore (${latencyMs} ms)"
                }
            )
        } catch (_: TimeoutCancellationException) {
            val msg = "انقطع الاتصال بخادم Firebase — التطبيق مستمر بالعمل محلياً على SQLite"
            preferences.setCloudLastError(msg)
            FirestoreConnectionStatus.OfflineCached(
                databaseId = databaseId,
                persistenceEnabled = persistenceEnabled,
                checkedAt = System.currentTimeMillis(),
                message = msg
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseFirestoreException) {
            handleFirestoreError(e, OperationType.GET, memberPath)
            val msg = when (e.code) {
                FirebaseFirestoreException.Code.UNAVAILABLE,
                FirebaseFirestoreException.Code.DEADLINE_EXCEEDED -> {
                    "لا يتوفر إنترنت حالياً أو الخدمة متوقفة خارجياً — SQLite تعمل محلياً بشكل طبيعي"
                }
                FirebaseFirestoreException.Code.PERMISSION_DENIED -> {
                    "تم الوصول إلى الخادم ولكن تم رفض الصلاحية (PERMISSION_DENIED)"
                }
                else -> e.localizedMessage ?: "فشل اختبار الاتصال بقاعدة البيانات"
            }
            preferences.setCloudLastError(msg)
            when (e.code) {
                FirebaseFirestoreException.Code.UNAVAILABLE,
                FirebaseFirestoreException.Code.DEADLINE_EXCEEDED -> FirestoreConnectionStatus.OfflineCached(
                    databaseId = databaseId,
                    persistenceEnabled = persistenceEnabled,
                    checkedAt = System.currentTimeMillis(),
                    message = msg
                )
                else -> FirestoreConnectionStatus.Error(
                    databaseId = databaseId,
                    checkedAt = System.currentTimeMillis(),
                    message = msg
                )
            }
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, memberPath)
            val msg = e.localizedMessage ?: "تعذّر الاتصال بخدمة Firebase"
            preferences.setCloudLastError(msg)
            FirestoreConnectionStatus.Error(
                databaseId = databaseId,
                checkedAt = System.currentTimeMillis(),
                message = msg
            )
        }
    }

    /**
     * Compresses all store accounting tables with GZIP+Base64 and uploads a lightweight text snapshot
     * into Firestore (`compressed_snapshots`), strictly text/JSON only.
     */
    suspend fun compressAndUploadStoreDataToFirebase(actorName: String): Result<CompressedSnapshotSummary> =
        withContext(Dispatchers.IO) {
            if (!isFirebaseCloudEnabled()) {
                return@withContext Result.failure(IllegalStateException("خدمة Firebase متوقفة حالياً من إدارة الاتصال السحابي"))
            }
            val user = auth.currentUser
                ?: return@withContext Result.failure(IllegalStateException("يجب تسجيل الدخول بحساب Google في إدارة الاتصال السحابي أولاً"))
            val member = dao.getMember(user.uid)
            val isBootstrap = user.email.equals(BOOTSTRAP_ADMIN_EMAIL, ignoreCase = true) && user.isEmailVerified
            if (member?.role != "admin" && !isBootstrap) {
                return@withContext Result.failure(SecurityException("ضغط ورفع البيانات مخصص لمدير المتجر فقط"))
            }

            val snapshotId = "snap_" + UUID.randomUUID().toString().replace("-", "").take(16)
            val path = "stores/$STORE_ID/compressed_snapshots/$snapshotId"
            try {
                val settings = dao.getSettings()
                val ownerUid = settings?.ownerUid?.ifBlank { user.uid } ?: user.uid
                val categories = dao.getAllCategoriesList()
                val products = dao.getAllProductsList()
                val rates = dao.getAllExchangeRatesList()
                val customers = dao.getAllCustomersList()
                val suppliers = dao.getAllSuppliersList()
                val invoices = dao.getAllInvoicesList()
                val invoiceItems = dao.getAllInvoiceItemsList()
                val movements = dao.getAllStockMovementsList()
                val payments = dao.getAllPaymentsList()
                val debts = dao.getAllDebtsList()
                val expenses = dao.getAllExpensesList()
                val daily = dao.getAllDailySummariesList()
                val monthly = dao.getAllMonthlySummariesList()

                val payload = FullAccountingBackupPayload(
                    formatVersion = BackupCryptoEngine.FORMAT_VERSION,
                    exportedAt = System.currentTimeMillis(),
                    storeId = STORE_ID,
                    settings = settings,
                    members = dao.getAllMembersList().map { it.copy(inviteCode = "") },
                    categories = categories,
                    products = products,
                    exchangeRates = rates,
                    customers = customers,
                    suppliers = suppliers,
                    invoices = invoices,
                    invoiceItems = invoiceItems,
                    stockMovements = movements,
                    payments = payments,
                    debts = debts,
                    expenses = expenses,
                    dailySummaries = daily,
                    monthlySummaries = monthly,
                    auditLogs = emptyList()
                )
                val compactJson = Json { ignoreUnknownKeys = true; prettyPrint = false }
                val jsonText = compactJson.encodeToString(payload)
                val compressed = FirebaseTextCompressor.compressTextUtf8(jsonText)
                if (compressed.compressedBase64.length > FirebaseTextCompressor.MAX_FIRESTORE_BASE64_CHARS) {
                    return@withContext Result.failure(
                        IllegalStateException("حجم اللقطة المضغوطة يتجاوز الحد المسموح لوثيقة Firestore؛ استخدم Google Drive للنسخ الضخمة")
                    )
                }

                val recordCount = categories.size + products.size + customers.size + suppliers.size +
                    invoices.size + invoiceItems.size + payments.size + debts.size + expenses.size
                val tsName = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val fileName = "almamo_compressed_$tsName.json"
                val safeActor = actorName.trim().ifBlank { "مدير المتجر" }.take(120)

                val docData = mapOf(
                    "storeOwnerUid" to ownerUid,
                    "fileName" to fileName,
                    "fileExtension" to "json",
                    "mimeType" to "application/json",
                    "encoding" to "gzip+base64",
                    "sourceType" to "FIRESTORE_COMPRESSED_SYNC",
                    "rawBytes" to compressed.rawBytes,
                    "compressedBytes" to compressed.compressedBytes,
                    "compressionRatioPercent" to compressed.compressionRatioPercent,
                    "recordCount" to recordCount,
                    "checksumSha256" to compressed.checksumSha256,
                    "payloadText" to compressed.compressedBase64,
                    "createdBy" to user.uid,
                    "createdByName" to safeActor,
                    "createdAt" to FieldValue.serverTimestamp()
                )
                val docRef = storeRef.collection("compressed_snapshots").document(snapshotId)
                docRef.set(docData).await()
                val verifiedOnServer = runCatching {
                    withTimeout(8000L) {
                        val check = docRef.get(Source.SERVER).await()
                        check.exists() && !check.metadata.isFromCache
                    }
                }.getOrDefault(false)
                preferences.recordSyncTime()

                Result.success(
                    CompressedSnapshotSummary(
                        id = snapshotId,
                        fileName = fileName,
                        fileExtension = "json",
                        mimeType = "application/json",
                        sourceType = "FIRESTORE_COMPRESSED_SYNC",
                        rawBytes = compressed.rawBytes,
                        compressedBytes = compressed.compressedBytes,
                        compressionRatioPercent = compressed.compressionRatioPercent,
                        recordCount = recordCount,
                        checksumSha256 = compressed.checksumSha256,
                        createdByName = safeActor,
                        createdAt = System.currentTimeMillis(),
                        verifiedFromServer = verifiedOnServer
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.CREATE, path)
                Result.failure(e)
            }
        }

    /**
     * Validates a user-selected file as strictly text-only (explicitly blocking images and PDFs),
     * compresses its UTF-8 content with GZIP+Base64, and uploads it to Firestore.
     */
    suspend fun uploadTextOnlyFileToFirebase(
        fileName: String,
        mimeType: String?,
        rawBytes: ByteArray,
        actorName: String
    ): Result<CompressedSnapshotSummary> = withContext(Dispatchers.IO) {
        if (!isFirebaseCloudEnabled()) {
            return@withContext Result.failure(IllegalStateException("خدمة Firebase متوقفة حالياً من إدارة الاتصال السحابي"))
        }
        val user = auth.currentUser
            ?: return@withContext Result.failure(IllegalStateException("يجب تسجيل الدخول بحساب Google أولاً"))
        val member = dao.getMember(user.uid)
        val isBootstrap = user.email.equals(BOOTSTRAP_ADMIN_EMAIL, ignoreCase = true) && user.isEmailVerified
        if (member?.role != "admin" && !isBootstrap) {
            return@withContext Result.failure(SecurityException("رفع الملفات النصية إلى Firebase مخصص لمدير المتجر فقط"))
        }

        val validated = FirebaseTextCompressor.validateTextOnlyFile(fileName, mimeType, rawBytes)
            .getOrElse { return@withContext Result.failure(it) }

        val compressed = FirebaseTextCompressor.compressTextUtf8(validated.textContent)
        if (compressed.compressedBase64.length > FirebaseTextCompressor.MAX_FIRESTORE_BASE64_CHARS) {
            return@withContext Result.failure(
                IllegalArgumentException("حجم الملف بعد الضغط يتجاوز الحد الأقصى لوثيقة Firestore (800 KB Base64)")
            )
        }

        val snapshotId = "txt_" + UUID.randomUUID().toString().replace("-", "").take(16)
        val path = "stores/$STORE_ID/compressed_snapshots/$snapshotId"
        return@withContext try {
            val ownerUid = dao.getSettings()?.ownerUid?.ifBlank { user.uid } ?: user.uid
            val lineCount = validated.textContent.lines().size
            val safeActor = actorName.trim().ifBlank { "مدير المتجر" }.take(120)
            val safeName = validated.fileName.take(180)
            val docData = mapOf(
                "storeOwnerUid" to ownerUid,
                "fileName" to safeName,
                "fileExtension" to validated.fileExtension,
                "mimeType" to validated.normalizedMimeType,
                "encoding" to "gzip+base64",
                "sourceType" to "TEXT_FILE_UPLOAD",
                "rawBytes" to compressed.rawBytes,
                "compressedBytes" to compressed.compressedBytes,
                "compressionRatioPercent" to compressed.compressionRatioPercent,
                "recordCount" to lineCount,
                "checksumSha256" to compressed.checksumSha256,
                "payloadText" to compressed.compressedBase64,
                "createdBy" to user.uid,
                "createdByName" to safeActor,
                "createdAt" to FieldValue.serverTimestamp()
            )
            val docRef = storeRef.collection("compressed_snapshots").document(snapshotId)
            docRef.set(docData).await()
            val verifiedOnServer = runCatching {
                withTimeout(8000L) {
                    val check = docRef.get(Source.SERVER).await()
                    check.exists() && !check.metadata.isFromCache
                }
            }.getOrDefault(false)
            preferences.recordSyncTime()

            Result.success(
                CompressedSnapshotSummary(
                    id = snapshotId,
                    fileName = safeName,
                    fileExtension = validated.fileExtension,
                    mimeType = validated.normalizedMimeType,
                    sourceType = "TEXT_FILE_UPLOAD",
                    rawBytes = compressed.rawBytes,
                    compressedBytes = compressed.compressedBytes,
                    compressionRatioPercent = compressed.compressionRatioPercent,
                    recordCount = lineCount,
                    checksumSha256 = compressed.checksumSha256,
                    createdByName = safeActor,
                    createdAt = System.currentTimeMillis(),
                    verifiedFromServer = verifiedOnServer
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun fetchCompressedSnapshots(): Result<List<CompressedSnapshotSummary>> =
        fetchCompressedSnapshotsInternal(source = Source.DEFAULT)

    suspend fun verifyCompressedSnapshotsOnServer(): Result<List<CompressedSnapshotSummary>> =
        fetchCompressedSnapshotsInternal(source = Source.SERVER)

    private suspend fun fetchCompressedSnapshotsInternal(
        source: Source
    ): Result<List<CompressedSnapshotSummary>> = withContext(Dispatchers.IO) {
        if (!isFirebaseCloudEnabled()) {
            return@withContext Result.failure(IllegalStateException("خدمة Firebase متوقفة حالياً من إدارة الاتصال السحابي"))
        }
        val path = "stores/$STORE_ID/compressed_snapshots"
        try {
            requireUser()
            val snap = if (source == Source.SERVER) {
                withTimeout(10_000L) {
                    storeRef.collection("compressed_snapshots").get(Source.SERVER).await()
                }
            } else {
                storeRef.collection("compressed_snapshots").get().await()
            }
            val fromServer = !snap.metadata.isFromCache
            val list = snap.documents.map { doc ->
                CompressedSnapshotSummary(
                    id = doc.id,
                    fileName = doc.getString("fileName").orEmpty(),
                    fileExtension = doc.getString("fileExtension") ?: "txt",
                    mimeType = doc.getString("mimeType") ?: "text/plain",
                    sourceType = doc.getString("sourceType") ?: "TEXT_FILE_UPLOAD",
                    rawBytes = doc.getLong("rawBytes") ?: 0L,
                    compressedBytes = doc.getLong("compressedBytes") ?: 0L,
                    compressionRatioPercent = (doc.getLong("compressionRatioPercent") ?: 0L).toInt(),
                    recordCount = (doc.getLong("recordCount") ?: 0L).toInt(),
                    checksumSha256 = doc.getString("checksumSha256").orEmpty(),
                    createdByName = doc.getString("createdByName").orEmpty(),
                    createdAt = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        ?.toDate()?.time ?: System.currentTimeMillis(),
                    verifiedFromServer = fromServer
                )
            }.sortedByDescending { it.createdAt }
            Result.success(list)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    suspend fun downloadDecompressedSnapshotText(snapshotId: String): Result<Pair<String, String>> =
        withContext(Dispatchers.IO) {
            if (!isFirebaseCloudEnabled()) {
                return@withContext Result.failure(IllegalStateException("خدمة Firebase متوقفة حالياً"))
            }
            val path = "stores/$STORE_ID/compressed_snapshots/$snapshotId"
            try {
                requireUser()
                val docRef = storeRef.collection("compressed_snapshots").document(snapshotId)
                val doc = runCatching {
                    withTimeout(6000L) { docRef.get(Source.SERVER).await() }
                }.getOrElse {
                    docRef.get().await()
                }
                if (!doc.exists()) {
                    return@withContext Result.failure(IllegalArgumentException("الملف غير موجود في Firebase"))
                }
                val fileName = doc.getString("fileName") ?: "snapshot.txt"
                val encoded = doc.getString("payloadText").orEmpty()
                val text = FirebaseTextCompressor.decompressFromBase64Gzip(encoded)
                Result.success(fileName to text)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.GET, path)
                Result.failure(e)
            }
        }

    fun buildFirebaseConsoleUrl(
        projectId: String,
        databaseId: String,
        snapshotId: String? = null
    ): String {
        val dbSegment = databaseId.ifBlank { "-default-" }
        val basePath = "~2Fstores~2F$STORE_ID~2Fcompressed_snapshots"
        val fullPath = if (!snapshotId.isNullOrBlank()) "$basePath~2F$snapshotId" else basePath
        return "https://console.firebase.google.com/project/$projectId/firestore/databases/$dbSegment/data/$fullPath"
    }

    /**
     * One-click duplicate-free migration from Firestore into SQLite.
     * Creates a safety backup first, keeps all Firebase data untouched, and never creates duplicates.
     */
    suspend fun migrateFirestoreToSqliteOnce(
        localSafBackupManager: LocalSafBackupManager?,
        actorName: String
    ): Result<FirestoreMigrationReport> = withContext(Dispatchers.IO) {
        if (!isFirebaseCloudEnabled()) {
            return@withContext Result.failure(IllegalStateException("يرجى تفعيل Firebase أولاً داخل إدارة الاتصال السحابي"))
        }
        val user = auth.currentUser
            ?: return@withContext Result.failure(IllegalStateException("يرجى تسجيل الدخول بحساب Google السحابي أولاً"))

        try {
            val safetyName = run {
                val safTree = preferences.localSafTreeUri.first()
                if (safTree.isNotBlank() && localSafBackupManager != null) {
                    val safRes = localSafBackupManager.createLocalBackup("PRE_MIGRATION")
                    safRes.getOrNull()?.fileName
                        ?: localSafBackupManager.createInternalSafetySnapshot("PRE_MIGRATION").getOrNull()?.name
                        ?: "internal_safety.db"
                } else {
                    localSafBackupManager?.createInternalSafetySnapshot("PRE_MIGRATION")?.getOrNull()?.name
                        ?: "internal_safety.db"
                }
            }

            val beforeRecords = AlMamoDatabase.getTotalRecordCount(dao)

            val remoteStore = runCatching { storeRef.get().await() }.getOrNull()
            val remoteCategories = pullCollection("categories", ::parseCategory).orEmpty()
            val remoteProducts = pullCollection("products", ::parseProduct).orEmpty()
            val remoteRates = pullCollection("exchange_rates", ::parseExchangeRate).orEmpty()
            val remoteCustomers = pullCollection("customers", ::parseCustomer).orEmpty()
            val remoteSuppliers = pullCollection("suppliers", ::parseSupplier).orEmpty()
            val remoteInvoices = pullCollection("invoices", ::parseInvoice).orEmpty()
            val remoteInvoiceItems = pullCollection("invoice_items", ::parseInvoiceItem).orEmpty()
            val remoteMovements = pullCollection("stock_movements", ::parseStockMovement).orEmpty()
            val remotePayments = pullCollection("payments", ::parsePayment).orEmpty()
            val remoteExpenses = pullCollection("expenses", ::parseExpense).orEmpty()
            val remoteDaily = pullCollection("daily_summaries", ::parseDailySummary).orEmpty()
            val remoteMonthly = pullCollection("monthly_summaries", ::parseMonthlySummary).orEmpty()
            val remoteAudits = pullCollection("audit_logs", ::parseAuditLog).orEmpty()
            val remoteMembers = pullCollection("members", ::parseMemberSnapshot).orEmpty()

            var impCat = 0
            var impProd = 0
            var impCust = 0
            var impSup = 0
            var impInv = 0
            var impItems = 0
            var impPay = 0
            var impExp = 0
            var impEmp = 0
            val now = System.currentTimeMillis()

            AlMamoDatabase.dbWriteGateMutex.withLock {
                database.withTransaction {
                    val existingCatIds = dao.getAllCategoriesList().map { it.id }.toHashSet()
                    val newCats = remoteCategories.filter { it.id !in existingCatIds }.map { it.copy(syncStatus = "SYNCED") }
                    if (newCats.isNotEmpty()) {
                        dao.upsertCategories(newCats)
                        impCat = newCats.size
                    }

                    val existingProdIds = dao.getAllProductsList().map { it.id }.toHashSet()
                    val newProds = remoteProducts.filter { it.id !in existingProdIds }.map { it.copy(syncStatus = "SYNCED") }
                    if (newProds.isNotEmpty()) {
                        dao.upsertProducts(newProds)
                        impProd = newProds.size
                    }

                    val existingRateIds = dao.getAllExchangeRatesList().map { it.id }.toHashSet()
                    val newRates = remoteRates.filter { it.id !in existingRateIds }.map { it.copy(syncStatus = "SYNCED") }
                    if (newRates.isNotEmpty()) dao.upsertExchangeRates(newRates)

                    val existingCustIds = dao.getAllCustomersList().map { it.id }.toHashSet()
                    val newCusts = remoteCustomers.filter { it.id !in existingCustIds }.map { it.copy(syncStatus = "SYNCED") }
                    if (newCusts.isNotEmpty()) {
                        dao.upsertCustomers(newCusts)
                        impCust = newCusts.size
                    }

                    val existingSupIds = dao.getAllSuppliersList().map { it.id }.toHashSet()
                    val newSups = remoteSuppliers.filter { it.id !in existingSupIds }.map { it.copy(syncStatus = "SYNCED") }
                    if (newSups.isNotEmpty()) {
                        dao.upsertSuppliers(newSups)
                        impSup = newSups.size
                    }

                    val existingInvoices = dao.getAllInvoicesList()
                    val existingInvIds = existingInvoices.map { it.id }.toHashSet()
                    val existingInvNums = existingInvoices.mapNotNull { it.invoiceNumber.takeIf(String::isNotBlank) }.toHashSet()
                    val existingOpIds = existingInvoices.mapNotNull { it.operationId.takeIf(String::isNotBlank) }.toHashSet()
                    val newInvoices = remoteInvoices.filter { inv ->
                        inv.id !in existingInvIds &&
                            (inv.invoiceNumber.isBlank() || inv.invoiceNumber !in existingInvNums) &&
                            (inv.operationId.isBlank() || inv.operationId !in existingOpIds)
                    }.map { it.copy(syncStatus = "SYNCED") }
                    if (newInvoices.isNotEmpty()) {
                        dao.upsertInvoices(newInvoices)
                        impInv = newInvoices.size
                    }

                    val existingItemIds = dao.getAllInvoiceItemsList().map { it.id }.toHashSet()
                    val newItems = remoteInvoiceItems.filter { it.id !in existingItemIds }.map { it.copy(syncStatus = "SYNCED") }
                    if (newItems.isNotEmpty()) {
                        dao.insertInvoiceItems(newItems)
                        impItems = newItems.size
                    }

                    val existingMovIds = dao.getAllStockMovementsList().map { it.id }.toHashSet()
                    val newMovs = remoteMovements.filter { it.id !in existingMovIds }.map { it.copy(syncStatus = "SYNCED") }
                    if (newMovs.isNotEmpty()) dao.upsertStockMovements(newMovs)

                    val existingPayIds = dao.getAllPaymentsList().map { it.id }.toHashSet()
                    val newPays = remotePayments.filter { it.id !in existingPayIds }.map { it.copy(syncStatus = "SYNCED") }
                    if (newPays.isNotEmpty()) {
                        dao.upsertPayments(newPays)
                        impPay = newPays.size
                    }

                    val existingExpIds = dao.getAllExpensesList().map { it.id }.toHashSet()
                    val newExps = remoteExpenses.filter { it.id !in existingExpIds }.map { it.copy(syncStatus = "SYNCED") }
                    if (newExps.isNotEmpty()) {
                        dao.upsertExpenses(newExps)
                        impExp = newExps.size
                    }

                    val existingDailyIds = dao.getAllDailySummariesList().map { it.id }.toHashSet()
                    val newDaily = remoteDaily.filter { it.id !in existingDailyIds }.map { it.copy(syncStatus = "SYNCED") }
                    if (newDaily.isNotEmpty()) dao.upsertDailySummaries(newDaily)

                    val existingMonthlyIds = dao.getAllMonthlySummariesList().map { it.id }.toHashSet()
                    val newMonthly = remoteMonthly.filter { it.id !in existingMonthlyIds }.map { it.copy(syncStatus = "SYNCED") }
                    if (newMonthly.isNotEmpty()) dao.upsertMonthlySummaries(newMonthly)

                    val existingAuditIds = dao.getAllAuditLogsList().map { it.id }.toHashSet()
                    val newAudits = remoteAudits.filter { it.id !in existingAuditIds }.map { it.copy(syncStatus = "SYNCED") }
                    if (newAudits.isNotEmpty()) dao.upsertAuditLogs(newAudits)

                    val existingMemberIds = dao.getAllMembersList().map { it.id }.toHashSet()
                    val newMembers = remoteMembers.filter { it.id !in existingMemberIds }.map { it.copy(syncStatus = "SYNCED") }
                    if (newMembers.isNotEmpty()) {
                        dao.upsertMembers(newMembers)
                        impEmp = newMembers.size
                    }

                    if (remoteStore != null && remoteStore.exists()) {
                        val localSettings = dao.getSettings()
                        if (localSettings == null) {
                            dao.upsertSettings(
                                StoreSettingsEntity(
                                    id = "almamo_main",
                                    ownerUid = remoteStore.getString("ownerUid").orEmpty(),
                                    storeName = remoteStore.getString("storeName") ?: "متجر خردوات المامو",
                                    ownerName = remoteStore.getString("ownerName") ?: "أحمد نوار المامو",
                                    phone = remoteStore.getString("phone").orEmpty(),
                                    address = remoteStore.getString("address").orEmpty(),
                                    receiptFooter = remoteStore.getString("receiptFooter") ?: "شكراً لزيارتكم متجر خردوات المامو",
                                    primaryCurrency = remoteStore.getString("primaryCurrency") ?: "SYP",
                                    numeralStyle = remoteStore.getString("numeralStyle") ?: "ARABIC",
                                    profitPercentMode = remoteStore.getString("profitPercentMode") ?: "MARKUP_ON_COST",
                                    archiveAfterDays = (remoteStore.getLong("archiveAfterDays") ?: 180L).toInt(),
                                    updatedAt = now,
                                    syncStatus = "SYNCED"
                                )
                            )
                        }
                    }

                    val totalImported = impCat + impProd + impCust + impSup + impInv + impItems + impPay + impExp + impEmp
                    dao.insertAuditLog(
                        AuditLogEntity(
                            id = UUID.randomUUID().toString(),
                            actorUid = user.uid,
                            actorName = actorName.ifBlank { "مدير المتجر" },
                            deviceModel = android.os.Build.MODEL ?: "Android",
                            actionType = "MIGRATE_FIRESTORE_TO_SQLITE",
                            entityType = "database",
                            entityId = STORE_ID,
                            summary = "ترحيل من Firebase إلى SQLite دون تكرار ($totalImported سجل جديد • نسخة أمان: $safetyName)",
                            createdAt = now,
                            updatedAt = now,
                            createdBy = user.uid,
                            syncStatus = "LOCAL"
                        )
                    )
                    dao.insertNotification(
                        AppNotificationEntity(
                            id = UUID.randomUUID().toString(),
                            category = "MIGRATION",
                            title = "اكتمل الترحيل إلى SQLite",
                            message = "تم ترحيل $impProd صنف و $impInv فاتورة من Firebase دون تكرار أو حذف سحابي",
                            severity = "INFO",
                            createdAt = now
                        )
                    )
                }
            }

            val afterRecords = AlMamoDatabase.getTotalRecordCount(dao)
            preferences.setFirestoreMigratedAt(now)
            preferences.setCloudLastError("")

            val reportMsg = "تم الترحيل إلى SQLite بنجاح: $impProd صنف، $impInv فاتورة، $impCust زبون، $impExp مصروف (الإجمالي المحلي: $afterRecords سجل)"
            Result.success(
                FirestoreMigrationReport(
                    beforeLocalRecords = beforeRecords,
                    afterLocalRecords = afterRecords,
                    importedCategories = impCat,
                    importedProducts = impProd,
                    importedCustomers = impCust,
                    importedSuppliers = impSup,
                    importedInvoices = impInv,
                    importedInvoiceItems = impItems,
                    importedPayments = impPay,
                    importedExpenses = impExp,
                    importedEmployees = impEmp,
                    safetyBackupFileName = safetyName,
                    migratedAt = now,
                    message = reportMsg
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, "stores/$STORE_ID")
            val msg = e.localizedMessage ?: "تعذّر الترحيل من Firebase إلى SQLite"
            preferences.setCloudLastError(msg)
            Result.failure(e)
        }
    }

    /**
     * Resets all operational store data locally (SQLite) and optionally remotely (Firestore if enabled & signed in).
     */
    suspend fun resetAllStoreData(
        actorName: String,
        clearLocalFiles: Boolean,
        context: Context
    ): Result<DataResetReport> = withContext(Dispatchers.IO) {
        val cloudActive = isFirebaseCloudEnabled() && auth.currentUser != null
        val user = auth.currentUser
        val actorUid = user?.uid ?: preferences.activeLocalUserId.first()

        var remoteDeletedCount = 0
        var cloudCleared = false

        if (cloudActive && user != null) {
            cloudCleared = true
            val collectionsToReset = listOf(
                "categories",
                "products",
                "exchange_rates",
                "customers",
                "suppliers",
                "invoices",
                "invoice_items",
                "stock_movements",
                "payments",
                "expenses",
                "daily_summaries",
                "monthly_summaries",
                "compressed_snapshots"
            )
            for (collection in collectionsToReset) {
                try {
                    val snap = withTimeout(8000L) {
                        storeRef.collection(collection).get(Source.SERVER).await()
                    }
                    val docs = snap.documents
                    for (chunk in docs.chunked(350)) {
                        val batch = db.batch()
                        for (doc in chunk) {
                            batch.delete(doc.reference)
                        }
                        withTimeout(8000L) { batch.commit().await() }
                        remoteDeletedCount += chunk.size
                    }
                } catch (e: CancellationException) {
                    if (e is TimeoutCancellationException) {
                        cloudCleared = false
                    } else {
                        throw e
                    }
                } catch (e: Exception) {
                    handleFirestoreError(e, OperationType.DELETE, "stores/$STORE_ID/$collection")
                    cloudCleared = false
                }
            }
        }

        val existingSettings = dao.getSettings()
        val existingAdmins = dao.getAllMembersList().filter { it.role == "admin" || it.isDefaultLocal }
        val now = System.currentTimeMillis()
        AlMamoDatabase.dbWriteGateMutex.withLock {
            database.withTransaction {
                dao.clearInvoiceItems()
                dao.clearInvoices()
                dao.clearStockMovements()
                dao.clearPayments()
                dao.clearDebts()
                dao.clearExpenses()
                dao.clearDailySummaries()
                dao.clearMonthlySummaries()
                dao.clearProducts()
                dao.clearCategories()
                dao.clearCustomers()
                dao.clearSuppliers()
                dao.clearExchangeRates()
                dao.clearCapitalEntries()
                dao.clearCashMovements()
                dao.clearNotifications()
                dao.clearAuditLogs()
                dao.clearSyncQueue()
                dao.clearBackupLogs()
                dao.clearNonAdminUsers()

                val preservedSettings = (existingSettings ?: StoreSettingsEntity()).copy(
                    id = "almamo_main",
                    ownerUid = existingSettings?.ownerUid?.ifBlank { actorUid } ?: actorUid,
                    updatedAt = now,
                    syncStatus = "LOCAL"
                )
                dao.upsertSettings(preservedSettings)

                if (dao.countUsers() == 0) {
                    val preservedAdmin = existingAdmins.firstOrNull()?.copy(
                        active = true,
                        deleted = false,
                        role = "admin",
                        updatedAt = now,
                        syncStatus = "LOCAL"
                    ) ?: StoreMemberEntity(
                        id = AlMamoDatabase.DEFAULT_LOCAL_ADMIN_ID,
                        storeOwnerUid = AlMamoDatabase.DEFAULT_LOCAL_ADMIN_ID,
                        email = "",
                        displayName = preservedSettings.ownerName.ifBlank { "مدير المتجر" },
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
                        createdAt = now,
                        updatedAt = now,
                        createdBy = AlMamoDatabase.DEFAULT_LOCAL_ADMIN_ID,
                        syncStatus = "LOCAL"
                    )
                    dao.upsertMember(preservedAdmin)
                }

                dao.insertAuditLog(
                    AuditLogEntity(
                        id = UUID.randomUUID().toString(),
                        actorUid = actorUid,
                        actorName = actorName.ifBlank { "مدير المتجر" },
                        deviceModel = android.os.Build.MODEL ?: "Android",
                        actionType = "DATA_RESET",
                        entityType = "stores",
                        entityId = STORE_ID,
                        summary = "تم حذف كافة بيانات المتجر محلياً مع الإبقاء على حساب المدير وإعدادات المتجر",
                        createdAt = now,
                        updatedAt = now,
                        createdBy = actorUid,
                        syncStatus = "LOCAL"
                    )
                )
            }
        }
        runCatching {
            preferences.resetInvoiceCounter()
            preferences.markLocalDataDirty(false)
        }

        var localFilesDeleted = 0
        if (clearLocalFiles) {
            listOf("invoices", "archives", "exports").forEach { dirName ->
                val dir = File(context.filesDir, dirName)
                if (dir.exists()) {
                    dir.walkBottomUp().forEach { f ->
                        if (f != dir && f.delete()) localFilesDeleted++
                    }
                }
            }
        }

        val msg = when {
            cloudActive && cloudCleared -> "تم حذف كافة بيانات المتجر مع الإبقاء على حساب المدير ($remoteDeletedCount سجل سحابي)"
            cloudActive -> "تم حذف كافة بيانات SQLite مع الإبقاء على حساب المدير (تعذّر مسح السحابة)"
            else -> "تم حذف كافة بيانات قاعدة بيانات SQLite مع الإبقاء على حساب المدير والإعدادات"
        }
        Result.success(
            DataResetReport(
                localCleared = true,
                cloudCleared = cloudCleared,
                remoteDeletedDocsCount = remoteDeletedCount,
                localFilesDeletedCount = localFilesDeleted,
                message = msg
            )
        )
    }
}
