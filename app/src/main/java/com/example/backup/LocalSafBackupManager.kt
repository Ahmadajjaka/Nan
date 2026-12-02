package com.example.backup

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.example.data.local.*
import com.example.data.preferences.AppPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class LocalSafBackupFile(
    val uri: Uri,
    val fileName: String,
    val sizeBytes: Long,
    val lastModifiedMillis: Long
)

data class BackupInspectionReport(
    val uri: Uri,
    val stagedFile: File,
    val fileName: String,
    val sizeBytes: Long,
    val lastModifiedMillis: Long,
    val isValidSqliteHeader: Boolean,
    val integrityOk: Boolean,
    val integrityDetails: String,
    val schemaVersion: Int,
    val isVersionCompatible: Boolean,
    val hasRequiredTables: Boolean,
    val productCount: Int,
    val invoiceCount: Int,
    val customerCount: Int,
    val supplierCount: Int,
    val checksumSha256: String,
    val summaryMessage: String
) {
    val canRestore: Boolean
        get() = isValidSqliteHeader && integrityOk && isVersionCompatible && hasRequiredTables
}

data class LocalBackupDashboardStats(
    val sqliteHealthy: Boolean = true,
    val integrityDetails: String = "ok",
    val schemaVersion: Int = AlMamoDatabase.SCHEMA_VERSION,
    val journalMode: String = "wal",
    val foreignKeysEnabled: Boolean = true,
    val dbSizeBytes: Long = 0L,
    val dbPath: String = "",
    val totalRecordsCount: Int = 0,
    val productCount: Int = 0,
    val invoiceCount: Int = 0,
    val customerCount: Int = 0,
    val supplierCount: Int = 0,
    val safTreeUri: String = "",
    val safFolderLabel: String = "",
    val hasSafPermission: Boolean = false,
    val savedBackupsCount: Int = 0,
    val lastLocalBackupAt: Long = 0L,
    val lastLocalBackupFile: String = "",
    val lastLocalBackupError: String = "",
    val autoBackupEnabled: Boolean = true,
    val backupFrequency: String = "DAILY",
    val retentionCount: Int = 14,
    val backupOnExit: Boolean = true
)

interface SafFolderStorage {
    fun persistTreePermission(treeUri: Uri): Result<String>
    fun hasValidTreePermission(treeUri: Uri): Boolean
    fun testReadWrite(treeUri: Uri): Result<String>
    fun listBackupFiles(treeUri: Uri): Result<List<LocalSafBackupFile>>
    fun writeBackupFile(treeUri: Uri, fileName: String, sourceFile: File): Result<LocalSafBackupFile>
    fun deleteFile(fileUri: Uri): Result<Unit>
    fun copyUriToFile(sourceUri: Uri, destFile: File): Result<Triple<String, Long, Long>>
}

class AndroidSafFolderStorage(private val context: Context) : SafFolderStorage {
    private val resolver: ContentResolver = context.contentResolver

    override fun persistTreePermission(treeUri: Uri): Result<String> = runCatching {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        resolver.takePersistableUriPermission(treeUri, flags)
        resolveTreeDisplayName(treeUri)
    }

    override fun hasValidTreePermission(treeUri: Uri): Boolean {
        val persisted = resolver.persistedUriPermissions.any { perm ->
            perm.uri == treeUri && perm.isReadPermission && perm.isWritePermission
        }
        if (!persisted) return false
        return runCatching {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            resolver.query(docUri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
                it.moveToFirst()
            } ?: false
        }.getOrDefault(false)
    }

    override fun testReadWrite(treeUri: Uri): Result<String> = runCatching {
        val docId = DocumentsContract.getTreeDocumentId(treeUri)
        val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
        val probeName = ".almamo_rw_probe_${System.currentTimeMillis()}.tmp"
        val createdUri = DocumentsContract.createDocument(
            resolver,
            parentDocUri,
            "application/octet-stream",
            probeName
        ) ?: throw IllegalStateException("فشل إنشاء ملف اختبار داخل المجلد المختار")

        try {
            val payload = "MAMO_SAF_PROBE_OK".toByteArray(Charsets.UTF_8)
            resolver.openOutputStream(createdUri, "w")?.use { out ->
                out.write(payload)
                out.flush()
            } ?: throw IllegalStateException("تعذّر فتح مجرى الكتابة للمجلد المختار")

            val readBack = resolver.openInputStream(createdUri)?.use { it.readBytes() }
                ?: throw IllegalStateException("تعذّر فتح مجرى القراءة من المجلد المختار")

            require(readBack.contentEquals(payload)) { "تلف بيانات الاختبار أثناء القراءة من SAF" }
            "تم التحقق بنجاح: صلاحية القراءة والكتابة المستمرة مفعّلة على المجلد (${resolveTreeDisplayName(treeUri)})"
        } finally {
            runCatching { DocumentsContract.deleteDocument(resolver, createdUri) }
        }
    }

    override fun listBackupFiles(treeUri: Uri): Result<List<LocalSafBackupFile>> = runCatching {
        val parentId = DocumentsContract.getTreeDocumentId(treeUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        val results = mutableListOf<LocalSafBackupFile>()
        resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
            val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
            while (cursor.moveToNext()) {
                val docId = if (idIdx >= 0) cursor.getString(idIdx).orEmpty() else continue
                val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else continue
                if (!name.startsWith("MAMO_BACKUP_") || !name.endsWith(".db", ignoreCase = true)) continue
                val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                val lastMod = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L
                val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                results += LocalSafBackupFile(
                    uri = docUri,
                    fileName = name,
                    sizeBytes = size,
                    lastModifiedMillis = lastMod
                )
            }
        }
        results.sortedWith(compareByDescending<LocalSafBackupFile> { it.lastModifiedMillis }.thenByDescending { it.fileName })
    }

    override fun writeBackupFile(treeUri: Uri, fileName: String, sourceFile: File): Result<LocalSafBackupFile> = runCatching {
        val docId = DocumentsContract.getTreeDocumentId(treeUri)
        val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
        val targetUri = DocumentsContract.createDocument(
            resolver,
            parentDocUri,
            "application/x-sqlite3",
            fileName
        ) ?: throw IllegalStateException("تعذّر إنشاء ملف النسخة الاحتياطية في المجلد المحدد")

        try {
            resolver.openOutputStream(targetUri, "w")?.use { out ->
                FileInputStream(sourceFile).use { input ->
                    input.copyTo(out, bufferSize = 64 * 1024)
                }
                out.flush()
            } ?: throw IllegalStateException("تعذّر فتح مجرى الكتابة لملف النسخة الاحتياطية")

            val actualSize = sourceFile.length()
            LocalSafBackupFile(
                uri = targetUri,
                fileName = fileName,
                sizeBytes = actualSize,
                lastModifiedMillis = System.currentTimeMillis()
            )
        } catch (e: Exception) {
            // Never leave half-written backup files behind
            runCatching { DocumentsContract.deleteDocument(resolver, targetUri) }
            throw e
        }
    }

    override fun deleteFile(fileUri: Uri): Result<Unit> = runCatching {
        val deleted = DocumentsContract.deleteDocument(resolver, fileUri)
        if (!deleted) {
            throw IllegalStateException("تعذّر حذف ملف النسخة الاحتياطية")
        }
    }

    override fun copyUriToFile(sourceUri: Uri, destFile: File): Result<Triple<String, Long, Long>> = runCatching {
        var displayName = sourceUri.lastPathSegment?.substringAfterLast('/') ?: "backup.db"
        var lastMod = System.currentTimeMillis()
        resolver.query(
            sourceUri,
            arrayOf(OpenableColumns.DISPLAY_NAME, DocumentsContract.Document.COLUMN_LAST_MODIFIED),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nIdx >= 0 && !cursor.isNull(nIdx)) {
                    displayName = cursor.getString(nIdx)
                }
                val mIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                if (mIdx >= 0 && !cursor.isNull(mIdx)) {
                    lastMod = cursor.getLong(mIdx)
                }
            }
        }
        resolver.openInputStream(sourceUri)?.use { input ->
            FileOutputStream(destFile).use { output ->
                input.copyTo(output, bufferSize = 64 * 1024)
                output.flush()
            }
        } ?: throw IllegalStateException("تعذّر قراءة ملف النسخة الاحتياطية المختار")

        Triple(displayName, destFile.length(), lastMod)
    }

    private fun resolveTreeDisplayName(treeUri: Uri): String {
        val fromDoc = runCatching {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            resolver.query(docUri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
        if (!fromDoc.isNullOrBlank()) return fromDoc
        val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrDefault(treeUri.toString())
        return docId.substringAfter(':').ifBlank { docId }
    }
}

class LocalSafBackupManager(
    private val context: Context,
    private val dbProvider: () -> AlMamoDatabase,
    private val preferences: AppPreferences,
    private val safStorage: SafFolderStorage = AndroidSafFolderStorage(context),
    private val onDatabaseRestored: () -> Unit = {}
) {
    constructor(
        context: Context,
        database: AlMamoDatabase,
        preferences: AppPreferences,
        safStorage: SafFolderStorage = AndroidSafFolderStorage(context),
        onDatabaseRestored: () -> Unit = {}
    ) : this(context, { database }, preferences, safStorage, onDatabaseRestored)

    companion object {
        const val BACKUP_PREFIX = "MAMO_BACKUP_"
        private const val SQLITE_MAGIC_HEADER = "SQLite format 3\u0000"
    }

    private val backupMutex = Mutex()
    private val database: AlMamoDatabase get() = dbProvider()
    private val dao: AlMamoDao get() = database.dao()

    fun isBackupInProgress(): Boolean = backupMutex.isLocked

    suspend fun selectAndPersistSafFolder(treeUri: Uri): Result<String> = withContext(Dispatchers.IO) {
        val labelRes = safStorage.persistTreePermission(treeUri)
        labelRes.onSuccess { label ->
            preferences.setLocalSafFolder(treeUri.toString(), label)
            dao.insertNotification(
                AppNotificationEntity(
                    id = UUID.randomUUID().toString(),
                    category = "SYSTEM",
                    title = "تم تحديد مجلد النسخ الاحتياطي المحلي",
                    message = "المجلد النشط الآن: $label",
                    severity = "INFO",
                    createdAt = System.currentTimeMillis()
                )
            )
        }
        labelRes
    }

    suspend fun testCurrentSafFolder(): Result<String> = withContext(Dispatchers.IO) {
        val rawUri = preferences.localSafTreeUri.first()
        if (rawUri.isBlank()) {
            return@withContext Result.failure(IllegalStateException("لم يتم تحديد مجلد النسخ الاحتياطي المحلي بعد"))
        }
        val treeUri = Uri.parse(rawUri)
        if (!safStorage.hasValidTreePermission(treeUri)) {
            return@withContext Result.failure(SecurityException("انتهت صلاحية الوصول إلى المجلد؛ يرجى إعادة تحديد المجلد"))
        }
        safStorage.testReadWrite(treeUri)
    }

    suspend fun listSavedBackups(): Result<List<LocalSafBackupFile>> = withContext(Dispatchers.IO) {
        val rawUri = preferences.localSafTreeUri.first()
        if (rawUri.isBlank()) {
            return@withContext Result.success(emptyList())
        }
        val treeUri = Uri.parse(rawUri)
        safStorage.listBackupFiles(treeUri)
    }

    suspend fun deleteBackupFile(file: LocalSafBackupFile): Result<Unit> = withContext(Dispatchers.IO) {
        backupMutex.withLock {
            safStorage.deleteFile(file.uri).onSuccess {
                dao.insertAuditLog(
                    AuditLogEntity(
                        id = UUID.randomUUID().toString(),
                        actorUid = preferences.activeLocalUserId.first(),
                        actorName = "إدارة النسخ الاحتياطي",
                        deviceModel = android.os.Build.MODEL ?: "Android",
                        actionType = "DELETE_LOCAL_BACKUP",
                        entityType = "backup_logs",
                        entityId = file.fileName,
                        summary = "حذف نسخة احتياطية محلية: ${file.fileName}",
                        syncStatus = "LOCAL"
                    )
                )
            }
        }
    }

    suspend fun createLocalBackup(triggerSource: String = "MANUAL"): Result<BackupOperationLogEntity> =
        withContext(Dispatchers.IO) {
            if (!backupMutex.tryLock()) {
                return@withContext Result.failure(IllegalStateException("توجد عملية نسخ احتياطي محلي جارية بالفعل"))
            }
            val now = System.currentTimeMillis()
            val stamp = SimpleDateFormat("yyyy-MM-dd_HHmmss", Locale.US).format(Date(now))
            val fileName = "${BACKUP_PREFIX}${stamp}.db"
            val stagingDir = File(context.cacheDir, "local_backup_staging").apply { mkdirs() }
            val stagedDbFile = File(stagingDir, "stage_${UUID.randomUUID()}_$fileName")

            try {
                val rawTreeUri = preferences.localSafTreeUri.first()
                if (rawTreeUri.isBlank()) {
                    throw IllegalStateException("لم يتم تحديد مجلد النسخ الاحتياطي عبر SAF بعد")
                }
                val treeUri = Uri.parse(rawTreeUri)
                if (!safStorage.hasValidTreePermission(treeUri)) {
                    throw SecurityException("صلاحية الوصول إلى مجلد النسخ الاحتياطي مفقودة؛ أعد اختيار المجلد")
                }

                // Produce a transactionally consistent SQLite snapshot
                produceConsistentSqliteSnapshot(stagedDbFile)

                // Verify staged snapshot header & integrity BEFORE touching SAF folder
                val verifyReport = inspectLocalFile(Uri.fromFile(stagedDbFile), stagedDbFile, fileName, stagedDbFile.length(), now)
                if (!verifyReport.canRestore) {
                    throw IllegalStateException("فشل فحص سلامة النسخة المولّدة: ${verifyReport.integrityDetails}")
                }

                val written = safStorage.writeBackupFile(treeUri, fileName, stagedDbFile).getOrThrow()

                val totalRecords = AlMamoDatabase.getTotalRecordCount(dao)
                val log = BackupOperationLogEntity(
                    id = UUID.randomUUID().toString(),
                    operationType = "LOCAL_BACKUP",
                    triggerSource = triggerSource,
                    status = "SUCCESS",
                    fileName = written.fileName,
                    driveFileId = written.uri.toString(),
                    sizeBytes = written.sizeBytes,
                    checksumSha256 = verifyReport.checksumSha256,
                    backupAccountEmail = preferences.localSafFolderLabel.first().ifBlank { "SAF" },
                    formatVersion = verifyReport.schemaVersion,
                    summary = "نسخة SQLite محلية متسقة ($totalRecords سجل • ${verifyReport.invoiceCount} فاتورة • ${verifyReport.productCount} صنف)",
                    createdAt = now
                )
                dao.insertBackupLog(log)
                dao.insertNotification(
                    AppNotificationEntity(
                        id = UUID.randomUUID().toString(),
                        category = "BACKUP_SUCCESS",
                        title = "تم إنشاء نسخة احتياطية محلية بنجاح",
                        message = "${written.fileName} (${written.sizeBytes / 1024} KB)",
                        severity = "INFO",
                        referenceId = log.id,
                        createdAt = now
                    )
                )
                preferences.recordLocalBackupSuccess(written.fileName, now)
                preferences.recordBackupTime(now)

                // Prune older backups ONLY after confirmed success
                val retention = preferences.localBackupRetention.first()
                safStorage.listBackupFiles(treeUri).onSuccess { allFiles ->
                    if (allFiles.size > retention) {
                        allFiles.drop(retention).forEach { oldFile ->
                            safStorage.deleteFile(oldFile.uri)
                        }
                    }
                }

                Result.success(log)
            } catch (e: Exception) {
                val reason = e.localizedMessage ?: "تعذّر إنشاء النسخة الاحتياطية المحلية"
                runCatching {
                    preferences.recordLocalBackupFailure(reason)
                    dao.insertBackupLog(
                        BackupOperationLogEntity(
                            id = UUID.randomUUID().toString(),
                            operationType = "LOCAL_BACKUP",
                            triggerSource = triggerSource,
                            status = "FAILED",
                            fileName = fileName,
                            backupAccountEmail = preferences.localSafFolderLabel.first(),
                            formatVersion = AlMamoDatabase.SCHEMA_VERSION,
                            summary = "فشل النسخ الاحتياطي المحلي (تم الحفاظ على النسخ السابقة)",
                            errorMessage = reason,
                            createdAt = now
                        )
                    )
                    dao.insertNotification(
                        AppNotificationEntity(
                            id = UUID.randomUUID().toString(),
                            category = "BACKUP_FAILED",
                            title = "تعذّر إنشاء النسخة الاحتياطية المحلية",
                            message = reason,
                            severity = "ERROR",
                            createdAt = now
                        )
                    )
                }
                Result.failure(e)
            } finally {
                stagedDbFile.delete()
                backupMutex.unlock()
            }
        }

    /**
     * Produces a consistent standalone `.db` snapshot using `VACUUM INTO` when supported (SQLite 3.27+ / API 30+),
     * with a locked `PRAGMA wal_checkpoint(TRUNCATE)` fallback for older Android runtimes.
     */
    suspend fun produceConsistentSqliteSnapshot(destFile: File) {
        if (destFile.exists()) destFile.delete()
        AlMamoDatabase.dbWriteGateMutex.withLock {
            val db = database
            AlMamoDatabase.walCheckpointTruncate(db)
            val writableDb = db.openHelper.writableDatabase
            val vacuumSupported = runCatching {
                val escapedPath = destFile.absolutePath.replace("'", "''")
                writableDb.execSQL("VACUUM INTO '$escapedPath'")
                destFile.exists() && destFile.length() > 100L
            }.getOrDefault(false)

            if (!vacuumSupported) {
                if (destFile.exists()) destFile.delete()
                val sourceDb = context.getDatabasePath(AlMamoDatabase.DB_NAME)
                require(sourceDb.exists()) { "ملف قاعدة البيانات المحلي غير موجود" }
                AlMamoDatabase.walCheckpointTruncate(db)
                sourceDb.copyTo(destFile, overwrite = true)
            }
        }
    }

    suspend fun createInternalSafetySnapshot(tag: String = "PRE_MIGRATION"): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val safetyDir = File(context.filesDir, "pre_restore_safety").apply { mkdirs() }
            val stamp = SimpleDateFormat("yyyy-MM-dd_HHmmss", Locale.US).format(Date())
            val outFile = File(safetyDir, "${tag}_$stamp.db")
            produceConsistentSqliteSnapshot(outFile)
            safetyDir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(5)?.forEach { it.delete() }
            outFile
        }
    }

    suspend fun inspectBackupUri(uri: Uri): Result<BackupInspectionReport> = withContext(Dispatchers.IO) {
        val stagingDir = File(context.cacheDir, "restore_inspection").apply { mkdirs() }
        val tempFile = File(stagingDir, "inspect_${UUID.randomUUID()}.db")
        try {
            val (name, size, lastMod) = safStorage.copyUriToFile(uri, tempFile).getOrThrow()
            val report = inspectLocalFile(uri, tempFile, name, size, lastMod)
            Result.success(report)
        } catch (e: Exception) {
            tempFile.delete()
            Result.failure(e)
        }
    }

    private fun inspectLocalFile(
        uri: Uri,
        file: File,
        fileName: String,
        sizeBytes: Long,
        lastModifiedMillis: Long
    ): BackupInspectionReport {
        val headerOk = if (file.exists() && file.length() >= 16) {
            FileInputStream(file).use { fis ->
                val buf = ByteArray(16)
                val read = fis.read(buf)
                read == 16 && String(buf, Charsets.US_ASCII) == SQLITE_MAGIC_HEADER
            }
        } else {
            false
        }

        if (!headerOk) {
            return BackupInspectionReport(
                uri = uri,
                stagedFile = file,
                fileName = fileName,
                sizeBytes = sizeBytes,
                lastModifiedMillis = lastModifiedMillis,
                isValidSqliteHeader = false,
                integrityOk = false,
                integrityDetails = "الملف المختار ليس قاعدة بيانات SQLite صالحة",
                schemaVersion = 0,
                isVersionCompatible = false,
                hasRequiredTables = false,
                productCount = 0,
                invoiceCount = 0,
                customerCount = 0,
                supplierCount = 0,
                checksumSha256 = "",
                summaryMessage = "ملف غير صالح: ترويسة SQLite مفقودة"
            )
        }

        val sha = sha256(file)
        var integrityOk = false
        var integrityDetails = "unknown"
        var version = 0
        var hasTables = false
        var products = 0
        var invoices = 0
        var customers = 0
        var suppliers = 0

        runCatching {
            SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { sq ->
                sq.rawQuery("PRAGMA integrity_check", null).use { c ->
                    val list = mutableListOf<String>()
                    while (c.moveToNext()) list += c.getString(0).orEmpty()
                    integrityDetails = list.joinToString("; ")
                    integrityOk = integrityDetails.equals("ok", ignoreCase = true)
                }
                sq.rawQuery("PRAGMA user_version", null).use { c ->
                    if (c.moveToFirst()) version = c.getInt(0)
                }
                val tableNames = mutableSetOf<String>()
                sq.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null).use { c ->
                    while (c.moveToNext()) tableNames += c.getString(0).orEmpty()
                }
                hasTables = setOf("settings", "products", "invoices", "users").all { it in tableNames }
                if (hasTables) {
                    products = querySingleCount(sq, "SELECT COUNT(*) FROM products WHERE deleted = 0")
                    invoices = querySingleCount(sq, "SELECT COUNT(*) FROM invoices WHERE deleted = 0")
                    customers = querySingleCount(sq, "SELECT COUNT(*) FROM customers WHERE deleted = 0")
                    suppliers = querySingleCount(sq, "SELECT COUNT(*) FROM suppliers WHERE deleted = 0")
                }
            }
        }.onFailure { err ->
            integrityOk = false
            integrityDetails = err.localizedMessage ?: "ملف قاعدة البيانات تالف أو مقفل"
        }

        val versionOk = version in 1..AlMamoDatabase.SCHEMA_VERSION
        val summary = when {
            !integrityOk -> "فشل فحص سلامة SQLite: $integrityDetails"
            !versionOk -> "إصدار قاعدة البيانات ($version) غير متوافق مع التطبيق (${AlMamoDatabase.SCHEMA_VERSION})"
            !hasTables -> "قاعدة البيانات المختارة لا تحتوي على جداول متجر خردوات المامو"
            else -> "نسخة سليمة ✓ • الإصدار v$version • $products صنف • $invoices فاتورة"
        }

        return BackupInspectionReport(
            uri = uri,
            stagedFile = file,
            fileName = fileName,
            sizeBytes = sizeBytes,
            lastModifiedMillis = lastModifiedMillis,
            isValidSqliteHeader = true,
            integrityOk = integrityOk,
            integrityDetails = integrityDetails,
            schemaVersion = version,
            isVersionCompatible = versionOk,
            hasRequiredTables = hasTables,
            productCount = products,
            invoiceCount = invoices,
            customerCount = customers,
            supplierCount = suppliers,
            checksumSha256 = sha,
            summaryMessage = summary
        )
    }

    private fun querySingleCount(db: SQLiteDatabase, sql: String): Int {
        return runCatching {
            db.rawQuery(sql, null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        }.getOrDefault(0)
    }

    suspend fun restoreFromBackupReport(
        report: BackupInspectionReport,
        confirmed: Boolean
    ): Result<String> = withContext(Dispatchers.IO) {
        if (!confirmed) {
            return@withContext Result.failure(IllegalStateException("يجب تأكيد عملية الاستعادة قبل المتابعة"))
        }
        if (!report.canRestore) {
            return@withContext Result.failure(IllegalStateException(report.summaryMessage))
        }

        backupMutex.withLock {
            val safetyDir = File(context.filesDir, "pre_restore_safety").apply { mkdirs() }
            val safetyFile = File(safetyDir, "PRE_RESTORE_${System.currentTimeMillis()}.db")
            val liveDbFile = context.getDatabasePath(AlMamoDatabase.DB_NAME)

            // 1. Auto-create safety backup of current database first
            runCatching {
                produceConsistentSqliteSnapshot(safetyFile)
                val rawTree = preferences.localSafTreeUri.first()
                if (rawTree.isNotBlank() && safStorage.hasValidTreePermission(Uri.parse(rawTree))) {
                    safStorage.writeBackupFile(
                        Uri.parse(rawTree),
                        "MAMO_BACKUP_PRE_RESTORE_${SimpleDateFormat("yyyy-MM-dd_HHmmss", Locale.US).format(Date())}.db",
                        safetyFile
                    )
                }
            }

            // 2. Acquire exclusive write lock to pause writes, close Room, swap file, reopen & verify
            AlMamoDatabase.dbWriteGateMutex.withLock {
                try {
                    AlMamoDatabase.closeAndResetInstance()
                    deleteSidecars(liveDbFile)
                    liveDbFile.parentFile?.mkdirs()
                    report.stagedFile.copyTo(liveDbFile, overwrite = true)

                    val reopened = AlMamoDatabase.getInstance(context)
                    val postCheck = AlMamoDatabase.runIntegrityCheck(reopened)
                    if (!postCheck.ok) {
                        throw IllegalStateException("فشل فحص سلامة القاعدة بعد الاستعادة: ${postCheck.details}")
                    }
                    // Verify core tables & ensure active local admin exists
                    AlMamoDatabase.seedInitialStructure(reopened.dao())
                    val prodCount = reopened.dao().countProducts()
                    val invCount = reopened.dao().countInvoices()

                    val now = System.currentTimeMillis()
                    reopened.dao().insertBackupLog(
                        BackupOperationLogEntity(
                            id = UUID.randomUUID().toString(),
                            operationType = "LOCAL_RESTORE",
                            triggerSource = "MANUAL",
                            status = "SUCCESS",
                            fileName = report.fileName,
                            driveFileId = report.uri.toString(),
                            sizeBytes = report.sizeBytes,
                            checksumSha256 = report.checksumSha256,
                            formatVersion = postCheck.userVersion,
                            summary = "استعادة ناجحة ($prodCount صنف • $invCount فاتورة)",
                            createdAt = now
                        )
                    )
                    reopened.dao().insertNotification(
                        AppNotificationEntity(
                            id = UUID.randomUUID().toString(),
                            category = "RESTORE",
                            title = "تمت استعادة قاعدة البيانات بنجاح",
                            message = "${report.fileName} ($prodCount صنف • $invCount فاتورة)",
                            severity = "INFO",
                            createdAt = now
                        )
                    )
                    reopened.dao().insertAuditLog(
                        AuditLogEntity(
                            id = UUID.randomUUID().toString(),
                            actorUid = preferences.activeLocalUserId.first(),
                            actorName = "استعادة النظام",
                            deviceModel = android.os.Build.MODEL ?: "Android",
                            actionType = "RESTORE_LOCAL_DB",
                            entityType = "database",
                            entityId = report.fileName,
                            summary = "استعادة قاعدة البيانات من ${report.fileName}",
                            createdAt = now,
                            updatedAt = now,
                            syncStatus = "LOCAL"
                        )
                    )
                    AlMamoDatabase.notifySessionReloaded()
                    onDatabaseRestored()
                    Result.success("تمت استعادة قاعدة البيانات بنجاح ($prodCount صنف • $invCount فاتورة)")
                } catch (e: Exception) {
                    // Rollback cleanly to safety snapshot without losing current user data
                    AlMamoDatabase.closeAndResetInstance()
                    if (safetyFile.exists() && safetyFile.length() > 100L) {
                        deleteSidecars(liveDbFile)
                        runCatching { safetyFile.copyTo(liveDbFile, overwrite = true) }
                    }
                    val recovered = AlMamoDatabase.getInstance(context)
                    val reason = e.localizedMessage ?: "فشلت الاستعادة وتم الرجوع إلى قاعدة البيانات السابقة"
                    runCatching {
                        recovered.dao().insertBackupLog(
                            BackupOperationLogEntity(
                                id = UUID.randomUUID().toString(),
                                operationType = "LOCAL_RESTORE",
                                triggerSource = "MANUAL",
                                status = "FAILED",
                                fileName = report.fileName,
                                formatVersion = report.schemaVersion,
                                summary = "فشلت الاستعادة وتم الإبقاء على قاعدة البيانات الحالية سليمة",
                                errorMessage = reason
                            )
                        )
                    }
                    AlMamoDatabase.notifySessionReloaded()
                    onDatabaseRestored()
                    Result.failure(IllegalStateException(reason, e))
                } finally {
                    report.stagedFile.delete()
                }
            }
        }
    }

    suspend fun buildDashboardStats(): LocalBackupDashboardStats = withContext(Dispatchers.IO) {
        val integrity = AlMamoDatabase.runIntegrityCheck(database)
        val dbFile = context.getDatabasePath(AlMamoDatabase.DB_NAME)
        val rawUri = preferences.localSafTreeUri.first()
        val label = preferences.localSafFolderLabel.first()
        val hasPerm = rawUri.isNotBlank() && safStorage.hasValidTreePermission(Uri.parse(rawUri))
        val backupsCount = if (hasPerm) {
            safStorage.listBackupFiles(Uri.parse(rawUri)).getOrDefault(emptyList()).size
        } else 0

        LocalBackupDashboardStats(
            sqliteHealthy = integrity.ok,
            integrityDetails = integrity.details,
            schemaVersion = integrity.userVersion,
            journalMode = integrity.journalMode,
            foreignKeysEnabled = integrity.foreignKeysEnabled,
            dbSizeBytes = AlMamoDatabase.getDatabaseTotalSizeBytes(context),
            dbPath = dbFile.absolutePath,
            totalRecordsCount = AlMamoDatabase.getTotalRecordCount(dao),
            productCount = dao.countProducts(),
            invoiceCount = dao.countInvoices(),
            customerCount = dao.countCustomers(),
            supplierCount = dao.countSuppliers(),
            safTreeUri = rawUri,
            safFolderLabel = label,
            hasSafPermission = hasPerm,
            savedBackupsCount = backupsCount,
            lastLocalBackupAt = preferences.lastLocalBackupAt.first(),
            lastLocalBackupFile = preferences.lastLocalBackupFile.first(),
            lastLocalBackupError = preferences.lastLocalBackupError.first(),
            autoBackupEnabled = preferences.autoLocalBackupEnabled.first(),
            backupFrequency = preferences.localBackupFrequency.first(),
            retentionCount = preferences.localBackupRetention.first(),
            backupOnExit = preferences.backupOnExit.first()
        )
    }

    private fun deleteSidecars(dbFile: File) {
        File(dbFile.absolutePath + "-wal").delete()
        File(dbFile.absolutePath + "-shm").delete()
        File(dbFile.absolutePath + "-journal").delete()
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { fis ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = fis.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
