package com.example.utils

import android.util.Base64
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.math.roundToInt

data class ValidatedTextFile(
    val fileName: String,
    val fileExtension: String,
    val normalizedMimeType: String,
    val textContent: String,
    val rawBytesCount: Int
)

data class CompressedTextPayload(
    val compressedBase64: String,
    val rawBytes: Long,
    val compressedBytes: Long,
    val compressionRatioPercent: Int,
    val checksumSha256: String
)

object FirebaseTextCompressor {

    const val MAX_RAW_TEXT_BYTES = 10 * 1024 * 1024 // 10 MB
    const val MAX_FIRESTORE_BASE64_CHARS = 800_000  // Keeps total Firestore document well under 1 MiB limit

    val ALLOWED_TEXT_EXTENSIONS = setOf("txt", "json", "csv", "log", "md", "xml")
    val FORBIDDEN_NON_TEXT_EXTENSIONS = setOf(
        "pdf", "png", "jpg", "jpeg", "webp", "gif", "bmp", "heic", "heif", "svg",
        "tiff", "tif", "ico", "mp4", "mp3", "wav", "zip", "rar", "7z", "apk", "exe",
        "doc", "docx", "xls", "xlsx", "ppt", "pptx"
    )

    fun validateTextOnlyFile(
        fileName: String,
        mimeType: String?,
        rawBytes: ByteArray
    ): Result<ValidatedTextFile> {
        val cleanName = fileName.trim().ifBlank { "text_upload.txt" }
        val lowerMime = mimeType?.trim()?.lowercase().orEmpty()
        val ext = cleanName.substringAfterLast('.', "").lowercase()

        if (lowerMime.startsWith("image/") || lowerMime.contains("pdf") || lowerMime.startsWith("video/") || lowerMime.startsWith("audio/")) {
            return Result.failure(
                IllegalArgumentException("مرفوض: يُسمح برفع الملفات النصية فقط (.txt, .json, .csv) ولا يُسمح بالصور أو ملفات PDF")
            )
        }

        if (ext in FORBIDDEN_NON_TEXT_EXTENSIONS) {
            return Result.failure(
                IllegalArgumentException("مرفوض: الامتداد .$ext غير مسموح — يُسمح برفع الملفات النصية فقط وليس الصور أو PDF")
            )
        }

        if (ext.isNotEmpty() && ext !in ALLOWED_TEXT_EXTENSIONS) {
            return Result.failure(
                IllegalArgumentException("مرفوض: الامتداد .$ext غير مدعوم. الامتدادات النصية المسموحة: txt, json, csv, log, md, xml")
            )
        }

        if (rawBytes.isEmpty()) {
            return Result.failure(IllegalArgumentException("الملف المختار فارغ"))
        }

        if (rawBytes.size > MAX_RAW_TEXT_BYTES) {
            return Result.failure(IllegalArgumentException("حجم الملف النصي يتجاوز الحد المسموح (10 MB)"))
        }

        if (hasBinaryOrMediaSignature(rawBytes)) {
            return Result.failure(
                IllegalArgumentException("مرفوض: محتوى الملف ليس نصاً (تم اكتشاف ترويسة صورة أو PDF أو بيانات ثنائية)")
            )
        }

        val decodedText = try {
            val decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            decoder.decode(ByteBuffer.wrap(rawBytes)).toString()
        } catch (_: Exception) {
            return Result.failure(
                IllegalArgumentException("مرفوض: الملف لا يحتوي على نص UTF-8 صالح")
            )
        }

        if (decodedText.isBlank()) {
            return Result.failure(IllegalArgumentException("الملف النصي لا يحتوي على محتوى مقروء"))
        }

        val resolvedExt = ext.ifBlank {
            when {
                lowerMime.contains("json") -> "json"
                lowerMime.contains("csv") -> "csv"
                else -> "txt"
            }
        }
        val normalizedMime = when (resolvedExt) {
            "json" -> "application/json"
            "csv" -> "text/csv"
            else -> "text/plain"
        }

        return Result.success(
            ValidatedTextFile(
                fileName = cleanName,
                fileExtension = resolvedExt,
                normalizedMimeType = normalizedMime,
                textContent = decodedText,
                rawBytesCount = rawBytes.size
            )
        )
    }

    private fun hasBinaryOrMediaSignature(bytes: ByteArray): Boolean {
        // %PDF-
        if (bytes.size >= 5 &&
            bytes[0] == 0x25.toByte() &&
            bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x44.toByte() &&
            bytes[3] == 0x46.toByte() &&
            bytes[4] == 0x2D.toByte()
        ) return true

        // PNG: 89 50 4E 47
        if (bytes.size >= 4 &&
            bytes[0] == 0x89.toByte() &&
            bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() &&
            bytes[3] == 0x47.toByte()
        ) return true

        // JPEG: FF D8 FF
        if (bytes.size >= 3 &&
            bytes[0] == 0xFF.toByte() &&
            bytes[1] == 0xD8.toByte() &&
            bytes[2] == 0xFF.toByte()
        ) return true

        // GIF8
        if (bytes.size >= 4 &&
            bytes[0] == 'G'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == '8'.code.toByte()
        ) return true

        // WEBP: RIFF....WEBP
        if (bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() &&
            bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() &&
            bytes[11] == 'P'.code.toByte()
        ) return true

        // BMP: BM
        if (bytes.size >= 2 &&
            bytes[0] == 0x42.toByte() &&
            bytes[1] == 0x4D.toByte()
        ) return true

        // Null byte check in first 8KB
        val sampleLimit = minOf(bytes.size, 8192)
        for (i in 0 until sampleLimit) {
            if (bytes[i] == 0.toByte()) return true
        }
        return false
    }

    fun compressTextUtf8(text: String): CompressedTextPayload {
        val raw = text.toByteArray(Charsets.UTF_8)
        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos).use { gzip ->
            gzip.write(raw)
        }
        val gzipBytes = baos.toByteArray()
        val encoded = Base64.encodeToString(gzipBytes, Base64.NO_WRAP)
        val sha256 = MessageDigest.getInstance("SHA-256")
            .digest(raw)
            .joinToString("") { "%02x".format(it) }

        val rawLen = raw.size.toLong().coerceAtLeast(1L)
        val compLen = gzipBytes.size.toLong()
        val savedPercent = (((rawLen - compLen).toDouble() / rawLen.toDouble()) * 100.0)
            .roundToInt()
            .coerceIn(0, 100)

        return CompressedTextPayload(
            compressedBase64 = encoded,
            rawBytes = rawLen,
            compressedBytes = compLen,
            compressionRatioPercent = savedPercent,
            checksumSha256 = sha256
        )
    }

    fun decompressFromBase64Gzip(encodedBase64: String): String {
        val gzipBytes = Base64.decode(encodedBase64, Base64.DEFAULT)
        GZIPInputStream(ByteArrayInputStream(gzipBytes)).use { gis ->
            return gis.readBytes().toString(Charsets.UTF_8)
        }
    }
}
