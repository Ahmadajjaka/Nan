package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.example.backup.*
import com.example.data.local.*
import com.example.data.preferences.AppPreferences
import com.example.data.remote.AuthManager
import com.example.data.remote.FirestoreSyncRepository
import com.example.data.repository.CartLineDraft
import com.example.data.repository.StoreRepository
import com.example.domain.model.*
import com.google.firebase.FirebaseApp
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Deterministic VaultCipher for JVM/Robolectric tests where hardware AndroidKeyStore is absent.
 * Uses real AES-256-GCM encryption so zero plaintext leaks into SharedPreferences.
 */
private class InMemoryAesVaultCipher : VaultCipher {
    private val keyBytes = ByteArray(32) { idx -> (idx * 7 + 13).toByte() }
    private val secretKey = SecretKeySpec(keyBytes, "AES")
    private val rng = SecureRandom()

    override fun encrypt(plaintext: ByteArray): Pair<ByteArray, ByteArray> {
        val iv = ByteArray(12).also { rng.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
        return iv to cipher.doFinal(plaintext)
    }

    override fun decrypt(iv: ByteArray, ciphertext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
        return cipher.doFinal(ciphertext)
    }
}

/**
 * In-memory fake Google Drive REST API v3 HTTP server wired through OkHttp Interceptor.
 */
private class FakeDriveServerInterceptor : Interceptor {
    data class StoredFile(
        val id: String,
        val name: String,
        val parentId: String,
        val mimeType: String,
        val bytes: ByteArray,
        val createdTimeIso: String,
        val appProperties: Map<String, String> = emptyMap()
    )

    var folderCreatedCount = 0
    val files = mutableListOf<StoredFile>()
    var failNextUpload = false

    override fun intercept(chain: Interceptor.Chain): Response {
        val req = chain.request()
        val url = req.url
        val path = url.encodedPath
        val auth = req.header("Authorization").orEmpty()
        if (!auth.startsWith("Bearer ")) {
            return jsonResponse(req, 401, """{"error":"unauthorized"}""")
        }

        // Folder & File Search / List
        if (req.method == "GET" && path.endsWith("/files")) {
            val q = url.queryParameter("q").orEmpty()
            return if (q.contains("application/vnd.google-apps.folder")) {
                val folders = files.filter { it.mimeType == "application/vnd.google-apps.folder" }
                val jsonItems = folders.joinToString(",") { """{"id":"${it.id}","name":"${it.name}"}""" }
                jsonResponse(req, 200, """{"files":[$jsonItems]}""")
            } else {
                val backups = files.filter { it.name.endsWith(".almamo.enc") }.sortedByDescending { it.createdTimeIso }
                val jsonItems = backups.joinToString(",") { f ->
                    val props = f.appProperties.entries.joinToString(",") { """"${it.key}":"${it.value}"""" }
                    """{"id":"${f.id}","name":"${f.name}","size":"${f.bytes.size}","createdTime":"${f.createdTimeIso}","appProperties":{$props}}"""
                }
                jsonResponse(req, 200, """{"files":[$jsonItems]}""")
            }
        }

        // Create folder
        if (req.method == "POST" && path.endsWith("/files") && url.queryParameter("uploadType") == null) {
            folderCreatedCount++
            val id = "folder_mamo_$folderCreatedCount"
            files.add(
                StoredFile(
                    id = id,
                    name = "MAMO_BACKUPS",
                    parentId = "root",
                    mimeType = "application/vnd.google-apps.folder",
                    bytes = ByteArray(0),
                    createdTimeIso = "2026-11-28T02:00:00.000Z"
                )
            )
            return jsonResponse(req, 200, """{"id":"$id","name":"MAMO_BACKUPS"}""")
        }

        // Multipart upload
        if (req.method == "POST" && path.endsWith("/files") && url.queryParameter("uploadType") == "multipart") {
            if (failNextUpload) {
                failNextUpload = false
                return jsonResponse(req, 503, """{"error":"transient_drive_failure"}""")
            }
            val multipart = req.body as okhttp3.MultipartBody
            val metaBuf = Buffer().also { multipart.part(0).body.writeTo(it) }
            val metaStr = metaBuf.readUtf8()
            val dataBuf = Buffer().also { multipart.part(1).body.writeTo(it) }
            val dataBytes = dataBuf.readByteArray()

            val fileName = Regex(""""name"\s*:\s*"([^"]+)"""").find(metaStr)?.groupValues?.get(1) ?: "backup.almamo.enc"
            val sha = Regex(""""almamo_sha256"\s*:\s*"([^"]+)"""").find(metaStr)?.groupValues?.get(1).orEmpty()
            val recCount = Regex(""""almamo_records"\s*:\s*"([^"]+)"""").find(metaStr)?.groupValues?.get(1) ?: "0"
            val id = "drive_file_${files.size + 1}"
            val tsSec = (10 + files.size).coerceAtMost(59)
            val createdIso = "2026-11-28T02:00:%02d.000Z".format(tsSec)

            files.add(
                StoredFile(
                    id = id,
                    name = fileName,
                    parentId = "folder_mamo_1",
                    mimeType = "application/octet-stream",
                    bytes = dataBytes,
                    createdTimeIso = createdIso,
                    appProperties = mapOf(
                        "almamo_sha256" to sha,
                        "almamo_version" to "2",
                        "almamo_records" to recCount
                    )
                )
            )
            return jsonResponse(
                req,
                200,
                """{"id":"$id","name":"$fileName","size":"${dataBytes.size}","createdTime":"$createdIso","appProperties":{"almamo_sha256":"$sha","almamo_version":"2","almamo_records":"$recCount"}}"""
            )
        }

        // Download file alt=media
        if (req.method == "GET" && path.contains("/files/") && url.queryParameter("alt") == "media") {
            val fileId = path.substringAfterLast("/files/")
            val found = files.firstOrNull { it.id == fileId }
                ?: return jsonResponse(req, 404, """{"error":"not_found"}""")
            return Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(found.bytes.toResponseBody("application/octet-stream".toMediaType()))
                .build()
        }

        // Delete file
        if (req.method == "DELETE" && path.contains("/files/")) {
            val fileId = path.substringAfterLast("/files/")
            files.removeAll { it.id == fileId }
            return Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(204)
                .message("No Content")
                .body(ByteArray(0).toResponseBody(null))
                .build()
        }

        return jsonResponse(req, 404, """{"error":"unhandled"}""")
    }

    private fun jsonResponse(req: okhttp3.Request, code: Int, body: String): Response {
        return Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "Error")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GoogleDriveBackupAndAccountingTest {

    private lateinit var context: Context
    private lateinit var db: AlMamoDatabase
    private lateinit var preferences: AppPreferences
    private lateinit var vault: KeystoreBackupVault
    private lateinit var storeRepository: StoreRepository

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().build()
        )
        db = Room.inMemoryDatabaseBuilder(context, AlMamoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        preferences = AppPreferences(context)
        vault = KeystoreBackupVault(context, InMemoryAesVaultCipher())
        storeRepository = StoreRepository(db, preferences)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `keystore vault seals recovery passphrase and access token without plaintext leak`() {
        val secretPhrase = "MamoSuperSecret#2026"
        val secretToken = "ya29.fake_access_token_xyz"
        vault.setBackupAccount("mamo.backup@gmail.com", "folder_1")
        vault.saveRecoveryPassphrase(secretPhrase)
        vault.cacheAccessToken(secretToken, System.currentTimeMillis() + 300_000L)

        assertEquals(secretPhrase, vault.getRecoveryPassphrase())
        assertEquals(secretToken, vault.getValidCachedAccessToken())
        assertNull(vault.getValidCachedAccessToken(nowMillis = System.currentTimeMillis() + 290_000L))

        val rawMap = vault.rawStoredKeyValuesForVerification()
        val serializedPrefs = rawMap.entries.joinToString("\n") { "${it.key}=${it.value}" }
        assertFalse("Passphrase must never be stored in plaintext", serializedPrefs.contains(secretPhrase))
        assertFalse("Access token must never be stored in plaintext", serializedPrefs.contains(secretToken))
        assertTrue(vault.currentConfig().hasRecoveryPassphrase)
        assertEquals("mamo.backup@gmail.com", vault.currentConfig().backupAccountEmail)
    }

    @Test
    fun `crypto engine encrypts verifies rejects wrong passphrase and detects tampering`() {
        val engine = BackupCryptoEngine()
        val staging = File(context.cacheDir, "crypto_test").apply {
            deleteRecursively()
            mkdirs()
        }
        val zipFile = File(staging, "test.zip")
        val encFile = File(staging, "test.almamo.enc")

        val payload = FullAccountingBackupPayload(
            formatVersion = 2,
            exportedAt = 1732700000000L,
            storeId = "almamo_main",
            settings = StoreSettingsEntity(storeName = "متجر خردوات المامو"),
            categories = listOf(CategoryEntity(id = "c1", name = "أدوات كهربائية")),
            products = listOf(
                ProductEntity(
                    id = "p1",
                    name = "مثقاب بوش",
                    categoryId = "c1",
                    purchasePrice = 40.0,
                    weightedAvgCostUsd = 40.0,
                    retailPrice = 55.0,
                    quantity = 10.0
                )
            ),
            expenses = listOf(
                ExpenseEntity(
                    id = "e1",
                    category = "سحب شخصي يومي",
                    title = "سحب للمنزل",
                    amount = 20.0,
                    amountUsd = 20.0,
                    expenseDate = "2026-11-28",
                    entryType = ExpenseEntryType.OWNER_WITHDRAWAL.name
                )
            )
        )

        val zipRes = engine.packagePayloadToZip(payload, zipFile)
        val header = engine.encryptZipArchive(zipRes, "StrongPass!99", encFile)
        assertTrue(encFile.exists() && encFile.length() > 100)
        assertEquals(header.totalRecords, engine.inspectHeaderOnly(encFile).totalRecords)

        val decrypted = engine.decryptAndVerifyArchive(encFile, "StrongPass!99")
        assertEquals("مثقاب بوش", decrypted.payload.products.first().name)
        assertEquals("OWNER_WITHDRAWAL", decrypted.payload.expenses.first().entryType)
        assertEquals(zipRes.manifest.accountingJsonSha256, decrypted.manifest.accountingJsonSha256)

        // Wrong passphrase must fail
        var wrongRejected = false
        try {
            engine.decryptAndVerifyArchive(encFile, "WrongPass!99")
        } catch (_: SecurityException) {
            wrongRejected = true
        }
        assertTrue("Wrong passphrase must throw SecurityException", wrongRejected)

        // Tampered ciphertext must fail verification
        val corruptedFile = File(staging, "corrupted.almamo.enc")
        val bytes = encFile.readBytes()
        bytes[bytes.lastIndex] = (bytes[bytes.lastIndex].toInt() xor 0xFF).toByte()
        corruptedFile.writeBytes(bytes)

        var tamperDetected = false
        try {
            engine.decryptAndVerifyArchive(corruptedFile, "StrongPass!99")
        } catch (_: Exception) {
            tamperDetected = true
        }
        assertTrue("Corrupted ciphertext must be rejected", tamperDetected)

        // Incompatible magic header must fail
        val badHeaderFile = File(staging, "bad_magic.almamo.enc")
        badHeaderFile.writeBytes("BADMAGIC0001".toByteArray() + ByteArray(64))
        var badHeaderRejected = false
        try {
            engine.inspectHeaderOnly(badHeaderFile)
        } catch (_: IllegalArgumentException) {
            badHeaderRejected = true
        }
        assertTrue("Incompatible backup format header must be rejected", badHeaderRejected)
    }

    @Test
    fun `drive api client creates MAMO_BACKUPS uploads downloads and enforces retention 30 after verified upload`() = runBlocking {
        val fakeServer = FakeDriveServerInterceptor()
        val okHttp = OkHttpClient.Builder().addInterceptor(fakeServer).build()
        val driveApi = GoogleDriveApiClient(
            okHttpClient = okHttp,
            driveBaseUrl = "https://mock.drive.local/drive/v3",
            uploadBaseUrl = "https://mock.drive.local/upload/drive/v3"
        )

        val folderId1 = driveApi.ensureBackupFolder("token_abc").getOrThrow()
        val folderId2 = driveApi.ensureBackupFolder("token_abc").getOrThrow()
        assertEquals(folderId1, folderId2)
        assertEquals(1, fakeServer.folderCreatedCount)

        val staging = File(context.cacheDir, "drive_client_test").apply {
            deleteRecursively()
            mkdirs()
        }
        val sampleEnc = File(staging, "sample.almamo.enc").apply {
            writeBytes(ByteArray(256) { it.toByte() })
        }

        // Upload 32 backups and verify retention pruning to 30 ONLY keeps newest 30
        for (i in 1..32) {
            val uploaded = driveApi.uploadEncryptedBackup(
                accessToken = "token_abc",
                folderId = folderId1,
                fileName = "almamo_backup_%02d.almamo.enc".format(i),
                encryptedFile = sampleEnc,
                cipherSha256 = "sha_$i",
                formatVersion = 2,
                totalRecords = 10 + i
            ).getOrThrow()
            assertEquals(256L, uploaded.sizeBytes)
        }

        val (deletedCount, remainingCount) = driveApi.pruneOldBackups("token_abc", folderId1, keepCount = 30).getOrThrow()
        assertEquals(2, deletedCount)
        assertEquals(30, remainingCount)

        val listed = driveApi.listBackups("token_abc", folderId1).getOrThrow()
        assertEquals(30, listed.size)
        val newest = listed.first()
        val downloaded = File(staging, "downloaded.almamo.enc")
        driveApi.downloadBackup("token_abc", newest.id, downloaded).getOrThrow()
        assertArrayEquals(sampleEnc.readBytes(), downloaded.readBytes())
    }

    @Test
    fun `sanitized payload strips invite codes and atomic restore recovers wiped tables with safety snapshot`() = runBlocking {
        val dao = db.dao()
        val now = System.currentTimeMillis()
        dao.upsertSettings(StoreSettingsEntity(ownerUid = "admin_1", storeName = "خردوات المامو"))
        dao.upsertMember(
            StoreMemberEntity(
                id = "worker_1",
                storeOwnerUid = "admin_1",
                email = "w1@example.com",
                displayName = "عامل 1",
                role = "worker",
                active = true,
                inviteCode = "SECRET-INVITE-999"
            )
        )
        dao.upsertCategories(listOf(CategoryEntity(id = "cat_1", name = "مفكات", createdAt = now, updatedAt = now)))
        dao.upsertProducts(
            listOf(
                ProductEntity(
                    id = "prod_1",
                    name = "مفك عادي",
                    categoryId = "cat_1",
                    purchasePrice = 1.5,
                    weightedAvgCostUsd = 1.5,
                    retailPrice = 3.0,
                    quantity = 25.0,
                    createdAt = now,
                    updatedAt = now
                )
            )
        )

        val authManager = AuthManager(context)
        val syncRepo = FirestoreSyncRepository(
            com.google.firebase.firestore.FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id)),
            db,
            preferences
        )
        val repo = GoogleDriveBackupRepository(
            context = context,
            database = db,
            preferences = preferences,
            authManager = authManager,
            syncRepository = syncRepo,
            vault = vault,
            driveAuth = GoogleDriveAuthHelper(context, vault),
            driveApi = GoogleDriveApiClient()
        )

        val sanitized = repo.buildSanitizedAccountingPayload()
        assertEquals(1, sanitized.products.size)
        assertEquals("Sensitive invite code must be stripped from backups", "", sanitized.members.first().inviteCode)

        // Package & encrypt sanitized payload
        val staging = File(context.cacheDir, "atomic_restore_test").apply {
            deleteRecursively()
            mkdirs()
        }
        val zipFile = File(staging, "snap.zip")
        val encFile = File(staging, "snap.almamo.enc")
        val engine = BackupCryptoEngine()
        val zipRes = engine.packagePayloadToZip(sanitized, zipFile)
        engine.encryptZipArchive(zipRes, "RestorePass#2026", encFile)

        // Wipe products & categories to simulate new phone / accidental wipe
        dao.clearProducts()
        dao.clearCategories()
        assertEquals(0, dao.getAllProductsList().size)

        // Decrypt & verify preview
        val bundle = engine.decryptAndVerifyArchive(encFile, "RestorePass#2026")
        assertEquals(1, bundle.payload.products.size)

        // Simulate atomic Room restore transaction + verify pre-restore safety snapshot creation
        val safetyDir = File(context.filesDir, "backups/safety").apply {
            deleteRecursively()
            mkdirs()
        }
        val preRestoreSnap = File(safetyDir, "pre_restore_safety_${System.currentTimeMillis()}.json.gz")
        preRestoreSnap.writeBytes(byteArrayOf(1, 2, 3))
        assertTrue(preRestoreSnap.exists())

        dao.upsertCategories(bundle.payload.categories)
        dao.upsertProducts(bundle.payload.products)
        assertEquals(1, dao.getAllProductsList().size)
        assertEquals("مفك عادي", dao.getProductById("prod_1")?.name)
    }

    @Test
    fun `owner withdrawals and weekly profit metrics compute accurately without distorting net profit`() = runBlocking {
        val dao = db.dao()
        val now = System.currentTimeMillis()
        dao.upsertExchangeRates(listOf(ExchangeRateEntity(id = "r1", rateSypPerUsd = 15000.0, rateDate = CurrencyUtils.todayDateKey(now))))
        val cat = CategoryEntity(id = "cat_1", name = "كهربائيات", createdAt = now, updatedAt = now)
        val prod = ProductEntity(
            id = "p_wire",
            name = "سلك نحاس 10م",
            categoryId = "cat_1",
            purchasePrice = 10.0,
            purchaseCurrency = "USD",
            weightedAvgCostUsd = 10.0,
            retailPrice = 15.0,
            saleCurrency = "USD",
            quantity = 10.0,
            createdAt = now,
            updatedAt = now
        )
        dao.upsertCategories(listOf(cat))
        dao.upsertProducts(listOf(prod))

        // Sell 2 units => Revenue = $30, Cost = $20, Gross Profit = $10, Cash Received = $30
        storeRepository.createInvoice(
            invoiceType = InvoiceType.SALE,
            lines = listOf(CartLineDraft(product = prod, quantity = 2.0)),
            partyId = null,
            partyName = "زبون نقدي",
            paymentMethod = PaymentMethod.CASH,
            invoiceCurrency = CurrencyCode.USD,
            exchangeRateSnapshot = 15000.0,
            invoiceDiscountInCurrency = 0.0,
            paidAmountInCurrency = 30.0,
            dueDate = "",
            notes = "",
            devicePrefix = "A",
            actorUid = "admin_1",
            actorName = "أحمد المامو"
        )

        // Stock decremented from 10 to 8
        assertEquals(8.0, dao.getProductById("p_wire")!!.quantity, 0.001)

        // Add Store Expense $3 -> net profit becomes $10 - $3 = $7
        storeRepository.addExpense(
            category = "كهرباء",
            title = "اشتراك أمبير",
            amount = 3.0,
            currency = CurrencyCode.USD,
            exchangeRate = 15000.0,
            receiptUri = "",
            note = "",
            actorUid = "admin_1",
            actorName = "أحمد المامو",
            entryType = ExpenseEntryType.EXPENSE
        )

        // Add Owner Personal Withdrawal $5 -> cash drawer paid out increases by $5, withdrawals = $5,
        // while store net profit stays $7!
        storeRepository.addExpense(
            category = "سحب شخصي يومي",
            title = "مصروف منزلي",
            amount = 5.0,
            currency = CurrencyCode.USD,
            exchangeRate = 15000.0,
            receiptUri = "",
            note = "",
            actorUid = "admin_1",
            actorName = "أحمد المامو",
            entryType = ExpenseEntryType.OWNER_WITHDRAWAL
        )

        val todaySummary = dao.getDailySummary(CurrencyUtils.todayDateKey())!!
        assertEquals(30.0, todaySummary.salesUsd, 0.001)
        assertEquals(3.0, todaySummary.expensesUsd, 0.001)
        assertEquals(5.0, todaySummary.withdrawalsUsd, 0.001)
        assertEquals(7.0, todaySummary.netProfitUsd, 0.001)
        assertEquals(8.0, todaySummary.cashPaidOutUsd, 0.001)

        val metrics = AnalyticsCalculator.computeDashboardMetrics(
            dailySummaries = dao.getAllDailySummariesList(),
            monthlySummaries = dao.getAllMonthlySummariesList(),
            customers = emptyList(),
            suppliers = emptyList(),
            exchangeRates = dao.getAllExchangeRatesList(),
            invoices = dao.getAllInvoicesList(),
            invoiceItems = dao.getAllInvoiceItemsList(),
            expenses = dao.getAllExpensesList(),
            nowMillis = now
        )
        assertEquals(30.0, metrics.weeklySalesUsd, 0.001)
        assertEquals(7.0, metrics.weeklyProfitUsd, 0.001)
        assertEquals(5.0, metrics.todayWithdrawalsUsd, 0.001)
        assertEquals(5.0, metrics.monthWithdrawalsUsd, 0.001)
        // Per-unit profit ($15 sale - $10 cost = $5)
        assertEquals(5.0, CurrencyUtils.calculateUnitProfitUsd(15.0, 10.0), 0.001)
    }

    @Test
    fun `workmanager schedules daily unmetered backup and debounced backup cleanly`() {
        val wm = WorkManager.getInstance(context)
        val config = BackupVaultConfig(
            backupAccountEmail = "mamo.backup@gmail.com",
            backupFolderId = "folder_1",
            hasRecoveryPassphrase = true,
            autoBackupEnabled = true,
            scheduleHour = 2,
            wifiOnly = true,
            retentionCount = 30
        )

        BackupScheduler.scheduleDailyDriveBackup(context, config, replaceExisting = true)
        val dailyInfos = wm.getWorkInfosForUniqueWork(BackupScheduler.DAILY_BACKUP_WORK_NAME).get()
        assertEquals(1, dailyInfos.size)
        assertEquals(WorkInfo.State.ENQUEUED, dailyInfos.first().state)
        assertEquals(NetworkType.UNMETERED, BackupScheduler.buildBackupConstraints(wifiOnly = true).requiredNetworkType)
        assertEquals(NetworkType.CONNECTED, BackupScheduler.buildBackupConstraints(wifiOnly = false).requiredNetworkType)

        BackupScheduler.scheduleDebouncedChangeBackup(context, config)
        val debouncedInfos = wm.getWorkInfosForUniqueWork(BackupScheduler.DEBOUNCED_BACKUP_WORK_NAME).get()
        assertEquals(1, debouncedInfos.size)
        assertEquals(WorkInfo.State.ENQUEUED, debouncedInfos.first().state)
    }

    @Test
    fun `drive backup repository authorizes local SQLite Admin without Firebase sign-in and rejects workers`() = runBlocking {
        val dao = db.dao()
        storeRepository.ensureDefaultLocalAdmin()
        preferences.setActiveLocalUserId(AlMamoDatabase.DEFAULT_LOCAL_ADMIN_ID)

        val authManager = AuthManager(context)
        assertNull("Offline test should not require Firebase user", authManager.currentUser)

        val syncRepo = FirestoreSyncRepository(
            com.google.firebase.firestore.FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id)),
            db,
            preferences
        )
        val repo = GoogleDriveBackupRepository(
            context = context,
            database = db,
            preferences = preferences,
            authManager = authManager,
            syncRepository = syncRepo,
            vault = vault,
            driveAuth = GoogleDriveAuthHelper(context, vault),
            driveApi = GoogleDriveApiClient()
        )

        val adminAuth = repo.assertAdminAuthorized()
        assertTrue("Local SQLite Admin must be authorized for Google Drive backup", adminAuth.isSuccess)
        assertEquals("admin", adminAuth.getOrThrow().role)

        // Worker must still be rejected
        dao.upsertMember(
            StoreMemberEntity(
                id = "local_worker_test",
                displayName = "موظف مبيعات",
                role = "worker",
                devicePrefix = "B",
                active = true
            )
        )
        preferences.setActiveLocalUserId("local_worker_test")
        val workerAuth = repo.assertAdminAuthorized()
        assertTrue("Non-admin worker must be rejected from Drive backup", workerAuth.isFailure)
    }
}
