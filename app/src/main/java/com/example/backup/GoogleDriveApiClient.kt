package com.example.backup

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

data class DriveBackupFile(
    val id: String,
    val name: String,
    val sizeBytes: Long,
    val createdTimeMillis: Long,
    val sha256FromMeta: String = "",
    val formatVersion: Int = 2,
    val totalRecords: Int = 0
)

@Serializable
private data class DriveFileDto(
    val id: String = "",
    val name: String = "",
    val size: String? = null,
    val createdTime: String? = null,
    val modifiedTime: String? = null,
    val appProperties: Map<String, String> = emptyMap()
)

@Serializable
private data class DriveFileListResponse(
    val files: List<DriveFileDto> = emptyList()
)

@Serializable
private data class DriveCreateFolderPayload(
    val name: String,
    val mimeType: String = "application/vnd.google-apps.folder"
)

@Serializable
private data class DriveUploadMetadataPayload(
    val name: String,
    val parents: List<String>,
    val description: String,
    val appProperties: Map<String, String>
)

class DriveHttpException(val statusCode: Int, message: String) : IllegalStateException(message)

/**
 * Google Drive REST API v3 client built on OkHttp.
 * Injectable baseUrl + OkHttpClient allows deterministic MockWebServer / Interceptor verification.
 */
class GoogleDriveApiClient(
    private val okHttpClient: OkHttpClient = defaultOkHttpClient(),
    private val driveBaseUrl: String = DEFAULT_DRIVE_BASE_URL,
    private val uploadBaseUrl: String = DEFAULT_UPLOAD_BASE_URL
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    suspend fun ensureBackupFolder(
        accessToken: String,
        folderName: String = BACKUP_FOLDER_NAME
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val escapedName = folderName.replace("'", "\\'")
            val query = "name = '$escapedName' and mimeType = 'application/vnd.google-apps.folder' and trashed = false"
            val url = "$driveBaseUrl/files".toHttpUrl().newBuilder()
                .addQueryParameter("q", query)
                .addQueryParameter("spaces", "drive")
                .addQueryParameter("fields", "files(id,name)")
                .addQueryParameter("pageSize", "10")
                .build()

            val searchReq = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()

            okHttpClient.newCall(searchReq).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw DriveHttpException(resp.code, "تعذّر البحث عن مجلد النسخ في Drive (${resp.code})")
                }
                val parsed = json.decodeFromString<DriveFileListResponse>(bodyStr)
                val existing = parsed.files.firstOrNull { it.id.isNotBlank() }
                if (existing != null) {
                    return@runCatching existing.id
                }
            }

            // Create folder automatically if it does not exist yet
            val createBody = json.encodeToString(
                DriveCreateFolderPayload.serializer(),
                DriveCreateFolderPayload(name = folderName)
            ).toRequestBody(JSON_MEDIA_TYPE)

            val createUrl = "$driveBaseUrl/files".toHttpUrl().newBuilder()
                .addQueryParameter("fields", "id,name")
                .build()

            val createReq = Request.Builder()
                .url(createUrl)
                .header("Authorization", "Bearer $accessToken")
                .post(createBody)
                .build()

            okHttpClient.newCall(createReq).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw DriveHttpException(resp.code, "تعذّر إنشاء مجلد $folderName في Drive (${resp.code})")
                }
                val created = json.decodeFromString<DriveFileDto>(bodyStr)
                require(created.id.isNotBlank()) { "استجابة Drive لم تحتوي معرّف المجلد" }
                created.id
            }
        }
    }

    suspend fun uploadEncryptedBackup(
        accessToken: String,
        folderId: String,
        fileName: String,
        encryptedFile: File,
        cipherSha256: String,
        formatVersion: Int,
        totalRecords: Int
    ): Result<DriveBackupFile> = withContext(Dispatchers.IO) {
        runCatching {
            require(encryptedFile.exists() && encryptedFile.length() > 0L) {
                "ملف النسخة المشفر غير موجود أو فارغ"
            }

            val metaJson = json.encodeToString(
                DriveUploadMetadataPayload.serializer(),
                DriveUploadMetadataPayload(
                    name = fileName,
                    parents = listOf(folderId),
                    description = "MAMO Accounting Encrypted Cloud Backup v$formatVersion",
                    appProperties = mapOf(
                        "almamo_sha256" to cipherSha256,
                        "almamo_version" to formatVersion.toString(),
                        "almamo_records" to totalRecords.toString()
                    )
                )
            )

            val multipartBody = MultipartBody.Builder()
                .setType("multipart/related".toMediaType())
                .addPart(metaJson.toRequestBody(JSON_MEDIA_TYPE))
                .addPart(encryptedFile.asRequestBody(OCTET_MEDIA_TYPE))
                .build()

            val uploadUrl = "$uploadBaseUrl/files".toHttpUrl().newBuilder()
                .addQueryParameter("uploadType", "multipart")
                .addQueryParameter("fields", "id,name,size,createdTime,modifiedTime,appProperties")
                .build()

            val request = Request.Builder()
                .url(uploadUrl)
                .header("Authorization", "Bearer $accessToken")
                .post(multipartBody)
                .build()

            okHttpClient.newCall(request).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw DriveHttpException(resp.code, "فشل رفع النسخة إلى Google Drive (${resp.code})")
                }
                val dto = json.decodeFromString<DriveFileDto>(bodyStr)
                require(dto.id.isNotBlank()) { "لم يعد Drive معرّف الملف المرفوع" }
                val remoteSize = dto.size?.toLongOrNull() ?: 0L
                val expectedSize = encryptedFile.length()
                if (remoteSize > 0L && remoteSize != expectedSize) {
                    throw IllegalStateException("عدم تطابق حجم الملف المرفوع ($remoteSize != $expectedSize)")
                }
                dto.toDomain(fallbackSize = expectedSize)
            }
        }
    }

    suspend fun listBackups(
        accessToken: String,
        folderId: String,
        pageSize: Int = 60
    ): Result<List<DriveBackupFile>> = withContext(Dispatchers.IO) {
        runCatching {
            val escapedFolder = folderId.replace("'", "\\'")
            val query = "'$escapedFolder' in parents and trashed = false and name contains '$BACKUP_FILE_EXTENSION'"
            val url = "$driveBaseUrl/files".toHttpUrl().newBuilder()
                .addQueryParameter("q", query)
                .addQueryParameter("orderBy", "createdTime desc")
                .addQueryParameter("pageSize", pageSize.toString())
                .addQueryParameter("fields", "files(id,name,size,createdTime,modifiedTime,appProperties)")
                .build()

            val req = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()

            okHttpClient.newCall(req).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw DriveHttpException(resp.code, "تعذّر جلب قائمة النسخ الاحتياطية (${resp.code})")
                }
                val listResp = json.decodeFromString<DriveFileListResponse>(bodyStr)
                listResp.files.map { it.toDomain() }
            }
        }
    }

    suspend fun downloadBackup(
        accessToken: String,
        fileId: String,
        destinationFile: File
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "$driveBaseUrl/files/$fileId".toHttpUrl().newBuilder()
                .addQueryParameter("alt", "media")
                .build()

            val req = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()

            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw DriveHttpException(resp.code, "فشل تنزيل النسخة من Google Drive (${resp.code})")
                }
                val body = resp.body ?: throw IllegalStateException("استجابة تنزيل فارغة")
                destinationFile.parentFile?.mkdirs()
                body.byteStream().use { input ->
                    FileOutputStream(destinationFile).use { output ->
                        input.copyTo(output)
                    }
                }
            }
            require(destinationFile.exists() && destinationFile.length() > 0L) {
                "تم تنزيل ملف فارغ من Google Drive"
            }
            destinationFile
        }
    }

    suspend fun deleteFile(accessToken: String, fileId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url("$driveBaseUrl/files/$fileId")
                .header("Authorization", "Bearer $accessToken")
                .delete()
                .build()
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful && resp.code != 404) {
                    throw DriveHttpException(resp.code, "تعذّر حذف النسخة القديمة (${resp.code})")
                }
            }
        }
    }

    /**
     * Deletes oldest backups exceeding retentionCount ONLY after caller verified latest upload.
     * Returns pair of (deletedCount, remainingCount).
     */
    suspend fun pruneOldBackups(
        accessToken: String,
        folderId: String,
        keepCount: Int = 30
    ): Result<Pair<Int, Int>> {
        val safeKeep = keepCount.coerceAtLeast(1)
        val listed = listBackups(accessToken, folderId).getOrElse { return Result.failure(it) }
        val sorted = listed.sortedByDescending { it.createdTimeMillis }
        if (sorted.size <= safeKeep) {
            return Result.success(0 to sorted.size)
        }
        val toDelete = sorted.drop(safeKeep)
        var deleted = 0
        for (old in toDelete) {
            if (deleteFile(accessToken, old.id).isSuccess) {
                deleted++
            }
        }
        return Result.success(deleted to (sorted.size - deleted))
    }

    private fun DriveFileDto.toDomain(fallbackSize: Long = 0L): DriveBackupFile {
        return DriveBackupFile(
            id = id,
            name = name,
            sizeBytes = size?.toLongOrNull() ?: fallbackSize,
            createdTimeMillis = parseRfc3339Millis(createdTime ?: modifiedTime),
            sha256FromMeta = appProperties["almamo_sha256"].orEmpty(),
            formatVersion = appProperties["almamo_version"]?.toIntOrNull() ?: 2,
            totalRecords = appProperties["almamo_records"]?.toIntOrNull() ?: 0
        )
    }

    private fun parseRfc3339Millis(raw: String?): Long {
        if (raw.isNullOrBlank()) return System.currentTimeMillis()
        val formats = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'"
        )
        for (pattern in formats) {
            val parsed = runCatching {
                SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }.parse(raw)?.time
            }.getOrNull()
            if (parsed != null) return parsed
        }
        return System.currentTimeMillis()
    }

    companion object {
        const val BACKUP_FOLDER_NAME = "MAMO_BACKUPS"
        const val BACKUP_FILE_EXTENSION = ".almamo.enc"
        const val DEFAULT_DRIVE_BASE_URL = "https://www.googleapis.com/drive/v3"
        const val DEFAULT_UPLOAD_BASE_URL = "https://www.googleapis.com/upload/drive/v3"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val OCTET_MEDIA_TYPE = "application/octet-stream".toMediaType()

        fun defaultOkHttpClient(): OkHttpClient {
            return OkHttpClient.Builder()
                .connectTimeout(25, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .writeTimeout(90, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build()
        }
    }
}
