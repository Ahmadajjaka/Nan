package com.example.backup

import android.util.Base64
import com.example.data.local.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

@Serializable
data class FullAccountingBackupPayload(
    val formatVersion: Int = 2,
    val exportedAt: Long = System.currentTimeMillis(),
    val storeId: String = "almamo_main",
    val settings: StoreSettingsEntity? = null,
    val members: List<StoreMemberEntity> = emptyList(),
    val categories: List<CategoryEntity> = emptyList(),
    val products: List<ProductEntity> = emptyList(),
    val exchangeRates: List<ExchangeRateEntity> = emptyList(),
    val customers: List<CustomerEntity> = emptyList(),
    val suppliers: List<SupplierEntity> = emptyList(),
    val invoices: List<InvoiceEntity> = emptyList(),
    val invoiceItems: List<InvoiceItemEntity> = emptyList(),
    val stockMovements: List<StockMovementEntity> = emptyList(),
    val payments: List<PaymentEntity> = emptyList(),
    val debts: List<DebtEntity> = emptyList(),
    val expenses: List<ExpenseEntity> = emptyList(),
    val dailySummaries: List<DailySummaryEntity> = emptyList(),
    val monthlySummaries: List<MonthlySummaryEntity> = emptyList(),
    val auditLogs: List<AuditLogEntity> = emptyList()
) {
    fun totalRecordCount(): Int {
        return (if (settings != null) 1 else 0) +
            members.size +
            categories.size +
            products.size +
            exchangeRates.size +
            customers.size +
            suppliers.size +
            invoices.size +
            invoiceItems.size +
            stockMovements.size +
            payments.size +
            debts.size +
            expenses.size +
            dailySummaries.size +
            monthlySummaries.size +
            auditLogs.size
    }

    fun recordCountsMap(): Map<String, Int> = mapOf(
        "categories" to categories.size,
        "products" to products.size,
        "exchangeRates" to exchangeRates.size,
        "customers" to customers.size,
        "suppliers" to suppliers.size,
        "invoices" to invoices.size,
        "invoiceItems" to invoiceItems.size,
        "stockMovements" to stockMovements.size,
        "payments" to payments.size,
        "debts" to debts.size,
        "expenses" to expenses.size,
        "dailySummaries" to dailySummaries.size,
        "monthlySummaries" to monthlySummaries.size,
        "auditLogs" to auditLogs.size,
        "members" to members.size
    )
}

@Serializable
data class BackupManifest(
    val formatVersion: Int = 2,
    val storeId: String = "almamo_main",
    val storeName: String = "متجر خردوات المامو",
    val createdAt: Long = System.currentTimeMillis(),
    val totalRecords: Int = 0,
    val recordCounts: Map<String, Int> = emptyMap(),
    val accountingJsonSha256: String = ""
)

@Serializable
data class EncryptedBackupHeader(
    val magic: String = BackupCryptoEngine.HEADER_MAGIC,
    val formatVersion: Int = BackupCryptoEngine.FORMAT_VERSION,
    val kdf: String = "PBKDF2WithHmacSHA256",
    val iterations: Int = BackupCryptoEngine.PBKDF2_ITERATIONS,
    val saltBase64: String,
    val dekWrapIvBase64: String,
    val wrappedDekBase64: String,
    val dataIvBase64: String,
    val plaintextZipSha256: String,
    val cipherSha256: String,
    val createdAt: Long,
    val storeId: String,
    val storeName: String,
    val totalRecords: Int,
    val zipSizeBytes: Long,
    val recordCounts: Map<String, Int>
)

data class ZipPackageResult(
    val zipFile: File,
    val manifest: BackupManifest,
    val zipSha256: String
)

data class DecryptedBackupBundle(
    val header: EncryptedBackupHeader,
    val manifest: BackupManifest,
    val payload: FullAccountingBackupPayload
)

/**
 * Pure AES-256-GCM + PBKDF2-HMAC-SHA256 + ZIP + SHA-256 integrity backup engine.
 * Archive binary format (.almamo.enc):
 *   [12-byte magic "ALMAMOENC02\n"] [4-byte int headerLen] [headerJson UTF-8] [raw AES-256-GCM ciphertext]
 */
class BackupCryptoEngine {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = false
    }
    private val secureRandom = SecureRandom()

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun sha256Hex(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(8192)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                md.update(buf, 0, read)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    fun packagePayloadToZip(
        payload: FullAccountingBackupPayload,
        zipDestFile: File
    ): ZipPackageResult {
        val dataJsonBytes = json.encodeToString(payload).toByteArray(Charsets.UTF_8)
        val accountingSha = sha256Hex(dataJsonBytes)
        val manifest = BackupManifest(
            formatVersion = FORMAT_VERSION,
            storeId = payload.storeId,
            storeName = payload.settings?.storeName ?: "متجر خردوات المامو",
            createdAt = payload.exportedAt,
            totalRecords = payload.totalRecordCount(),
            recordCounts = payload.recordCountsMap(),
            accountingJsonSha256 = accountingSha
        )
        val manifestBytes = json.encodeToString(manifest).toByteArray(Charsets.UTF_8)

        zipDestFile.parentFile?.mkdirs()
        ZipOutputStream(FileOutputStream(zipDestFile)).use { zip ->
            val manifestEntry = ZipEntry(ENTRY_MANIFEST).apply { time = payload.exportedAt }
            zip.putNextEntry(manifestEntry)
            zip.write(manifestBytes)
            zip.closeEntry()

            val dataEntry = ZipEntry(ENTRY_ACCOUNTING_DATA).apply { time = payload.exportedAt }
            zip.putNextEntry(dataEntry)
            zip.write(dataJsonBytes)
            zip.closeEntry()
        }

        val zipSha = sha256Hex(zipDestFile)
        return ZipPackageResult(zipDestFile, manifest, zipSha)
    }

    fun encryptZipArchive(
        zipPackage: ZipPackageResult,
        passphrase: String,
        outputFile: File
    ): EncryptedBackupHeader {
        require(passphrase.length >= 6) { "عبارة الاسترداد يجب أن تكون 6 أحرف على الأقل" }
        val zipBytes = zipPackage.zipFile.readBytes()
        require(sha256Hex(zipBytes) == zipPackage.zipSha256) { "فشل التحقق الأولي من سلامة الأرشيف قبل التشفير" }

        val salt = ByteArray(16).also { secureRandom.nextBytes(it) }
        val dekBytes = ByteArray(32).also { secureRandom.nextBytes(it) }
        val wrapIv = ByteArray(12).also { secureRandom.nextBytes(it) }
        val dataIv = ByteArray(12).also { secureRandom.nextBytes(it) }

        val kek = deriveKek(passphrase, salt, PBKDF2_ITERATIONS)
        val dekKey = SecretKeySpec(dekBytes, "AES")

        val wrapCipher = Cipher.getInstance("AES/GCM/NoPadding")
        wrapCipher.init(Cipher.ENCRYPT_MODE, kek, GCMParameterSpec(128, wrapIv))
        val wrappedDek = wrapCipher.doFinal(dekBytes)

        val dataCipher = Cipher.getInstance("AES/GCM/NoPadding")
        dataCipher.init(Cipher.ENCRYPT_MODE, dekKey, GCMParameterSpec(128, dataIv))
        val ciphertext = dataCipher.doFinal(zipBytes)

        val cipherSha = sha256Hex(ciphertext)
        val header = EncryptedBackupHeader(
            saltBase64 = Base64.encodeToString(salt, Base64.NO_WRAP),
            dekWrapIvBase64 = Base64.encodeToString(wrapIv, Base64.NO_WRAP),
            wrappedDekBase64 = Base64.encodeToString(wrappedDek, Base64.NO_WRAP),
            dataIvBase64 = Base64.encodeToString(dataIv, Base64.NO_WRAP),
            plaintextZipSha256 = zipPackage.zipSha256,
            cipherSha256 = cipherSha,
            createdAt = zipPackage.manifest.createdAt,
            storeId = zipPackage.manifest.storeId,
            storeName = zipPackage.manifest.storeName,
            totalRecords = zipPackage.manifest.totalRecords,
            zipSizeBytes = zipBytes.size.toLong(),
            recordCounts = zipPackage.manifest.recordCounts
        )
        val headerBytes = json.encodeToString(header).toByteArray(Charsets.UTF_8)

        outputFile.parentFile?.mkdirs()
        DataOutputStream(FileOutputStream(outputFile)).use { out ->
            out.write(FILE_MAGIC_BYTES)
            out.writeInt(headerBytes.size)
            out.write(headerBytes)
            out.write(ciphertext)
        }
        return header
    }

    fun inspectHeaderOnly(encryptedFile: File): EncryptedBackupHeader {
        DataInputStream(FileInputStream(encryptedFile)).use { input ->
            val magic = ByteArray(FILE_MAGIC_BYTES.size)
            input.readFully(magic)
            if (!magic.contentEquals(FILE_MAGIC_BYTES)) {
                throw IllegalArgumentException("تنسيق ملف النسخة الاحتياطية غير مدعوم")
            }
            val headerLen = input.readInt()
            if (headerLen <= 0 || headerLen > 1_048_576) {
                throw IllegalArgumentException("ترويسة النسخة الاحتياطية غير صالحة")
            }
            val headerBytes = ByteArray(headerLen)
            input.readFully(headerBytes)
            val header = json.decodeFromString<EncryptedBackupHeader>(headerBytes.toString(Charsets.UTF_8))
            if (header.formatVersion > FORMAT_VERSION || header.formatVersion < 1) {
                throw IllegalArgumentException("إصدار النسخة الاحتياطية غير متوافق (${header.formatVersion})")
            }
            return header
        }
    }

    fun decryptAndVerifyArchive(
        encryptedFile: File,
        passphrase: String
    ): DecryptedBackupBundle {
        require(passphrase.isNotBlank()) { "يرجى إدخال عبارة استرداد التشفير" }

        val (header, ciphertext) = DataInputStream(FileInputStream(encryptedFile)).use { input ->
            val magic = ByteArray(FILE_MAGIC_BYTES.size)
            input.readFully(magic)
            if (!magic.contentEquals(FILE_MAGIC_BYTES)) {
                throw IllegalArgumentException("تنسيق ملف النسخة الاحتياطية غير صالح")
            }
            val headerLen = input.readInt()
            if (headerLen <= 0 || headerLen > 1_048_576) {
                throw IllegalArgumentException("ترويسة النسخة الاحتياطية تالفة")
            }
            val headerBytes = ByteArray(headerLen)
            input.readFully(headerBytes)
            val parsed = json.decodeFromString<EncryptedBackupHeader>(headerBytes.toString(Charsets.UTF_8))
            val remaining = input.readBytes()
            parsed to remaining
        }

        if (header.formatVersion > FORMAT_VERSION || header.formatVersion < 1) {
            throw IllegalArgumentException("إصدار النسخة (${header.formatVersion}) غير مدعوم في هذا الإصدار")
        }

        val actualCipherSha = sha256Hex(ciphertext)
        if (!actualCipherSha.equals(header.cipherSha256, ignoreCase = true)) {
            throw IllegalStateException("فشل التحقق من بصمة الملف المشفّر (SHA-256) — الملف تالف أو ناقص")
        }

        val salt = Base64.decode(header.saltBase64, Base64.NO_WRAP)
        val wrapIv = Base64.decode(header.dekWrapIvBase64, Base64.NO_WRAP)
        val wrappedDek = Base64.decode(header.wrappedDekBase64, Base64.NO_WRAP)
        val dataIv = Base64.decode(header.dataIvBase64, Base64.NO_WRAP)

        val kek = deriveKek(passphrase, salt, header.iterations)
        val dekBytes = try {
            val unwrapCipher = Cipher.getInstance("AES/GCM/NoPadding")
            unwrapCipher.init(Cipher.DECRYPT_MODE, kek, GCMParameterSpec(128, wrapIv))
            unwrapCipher.doFinal(wrappedDek)
        } catch (_: AEADBadTagException) {
            throw SecurityException("عبارة استرداد التشفير غير صحيحة")
        }

        val zipBytes = try {
            val dataCipher = Cipher.getInstance("AES/GCM/NoPadding")
            dataCipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(dekBytes, "AES"), GCMParameterSpec(128, dataIv))
            dataCipher.doFinal(ciphertext)
        } catch (_: AEADBadTagException) {
            throw IllegalStateException("فشل فك التشفير — البيانات تالفة")
        }

        val actualZipSha = sha256Hex(zipBytes)
        if (!actualZipSha.equals(header.plaintextZipSha256, ignoreCase = true)) {
            throw IllegalStateException("فشل التحقق من سلامة الأرشيف المضغوط (SHA-256)")
        }

        var manifestBytes: ByteArray? = null
        var dataBytes: ByteArray? = null
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                while (true) {
                    val read = zis.read(buf)
                    if (read <= 0) break
                    out.write(buf, 0, read)
                }
                when (entry.name) {
                    ENTRY_MANIFEST -> manifestBytes = out.toByteArray()
                    ENTRY_ACCOUNTING_DATA -> dataBytes = out.toByteArray()
                }
                zis.closeEntry()
            }
        }

        val rawManifest = manifestBytes ?: throw IllegalStateException("ملف manifest.json مفقود داخل النسخة")
        val rawData = dataBytes ?: throw IllegalStateException("ملف accounting_data.json مفقود داخل النسخة")

        val manifest = json.decodeFromString<BackupManifest>(rawManifest.toString(Charsets.UTF_8))
        val actualDataSha = sha256Hex(rawData)
        if (!actualDataSha.equals(manifest.accountingJsonSha256, ignoreCase = true)) {
            throw IllegalStateException("تطابق SHA-256 لبيانات المحاسبة غير صحيح")
        }

        val payload = json.decodeFromString<FullAccountingBackupPayload>(rawData.toString(Charsets.UTF_8))
        return DecryptedBackupBundle(header = header, manifest = manifest, payload = payload)
    }

    private fun deriveKek(passphrase: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, 256)
        val secret = factory.generateSecret(spec)
        return SecretKeySpec(secret.encoded, "AES")
    }

    companion object {
        const val HEADER_MAGIC = "ALMAMO_ENC_V1"
        const val FORMAT_VERSION = 2
        const val PBKDF2_ITERATIONS = 120_000
        private val FILE_MAGIC_BYTES = "ALMAMOENC02\n".toByteArray(Charsets.US_ASCII)
        private const val ENTRY_MANIFEST = "manifest.json"
        private const val ENTRY_ACCOUNTING_DATA = "accounting_data.json"
    }
}
