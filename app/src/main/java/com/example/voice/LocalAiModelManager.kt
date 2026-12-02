package com.example.voice

import android.content.Context
import android.net.Uri
import android.os.StatFs
import com.example.data.preferences.AppPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

data class LocalAiModelSpec(
    val id: String,
    val nameAr: String,
    val typeAr: String,
    val recommendationBadgeAr: String,
    val recommendedTier: Boolean,
    val sizeLabelAr: String,
    val expectedBytes: Long,
    val functionDescriptionAr: String,
    val downloadUrl: String,
    val isBuiltInAlwaysActive: Boolean = false
)

sealed class ModelInstallState {
    data object NotDownloaded : ModelInstallState()
    data class Downloading(
        val bytesRead: Long,
        val totalBytes: Long,
        val percent: Int
    ) : ModelInstallState()
    data object Extracting : ModelInstallState()
    data class Ready(
        val sizeOnDiskBytes: Long,
        val installDir: File,
        val installedAt: Long
    ) : ModelInstallState()
    data class Error(val messageAr: String) : ModelInstallState()
}

/**
 * Manages permanent on-device AI/speech models stored inside app filesDir/local_ai_models.
 * Supports HTTP streaming download with progress/cancel, safe ZIP extraction, local SAF ZIP import,
 * activation, deletion, and free storage checks.
 */
class LocalAiModelManager(
    private val appContext: Context,
    private val preferences: AppPreferences
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    val modelsRootDir: File
        get() = File(appContext.filesDir, "local_ai_models").apply { mkdirs() }

    val catalog: List<LocalAiModelSpec> = listOf(
        LocalAiModelSpec(
            id = MODEL_NLU_PRO,
            nameAr = "محرك المامو الذكي للأوامر العربية (NLU Pro)",
            typeAr = "فهم الأوامر والتنفيذ الفوري",
            recommendationBadgeAr = "مُضمّن ومُوصى به • مفعّل دائماً",
            recommendedTier = true,
            sizeLabelAr = "0 MB (مدمج)",
            expectedBytes = 0L,
            functionDescriptionAr = "يفهم الأوامر باللهجة العربية والسورية مباشرة (مثل: أضف مفك براغي سعره 100 دولار بتصنيف العدد اليدوية، عدّل السعر، أضف مصروف) وينفذها فوراً في قاعدة بيانات SQLite مع خيار تراجع سريع.",
            downloadUrl = "",
            isBuiltInAlwaysActive = true
        ),
        LocalAiModelSpec(
            id = MODEL_VOSK_AR_MGB2,
            nameAr = "النموذج الصوتي العربي القياسي (Vosk MGB2 0.4)",
            typeAr = "تعرف صوتي عربي أوفلاين (Vosk)",
            recommendationBadgeAr = "موصى به لمعظم الأجهزة",
            recommendedTier = true,
            sizeLabelAr = "~318 MB",
            expectedBytes = 318L * 1024L * 1024L,
            functionDescriptionAr = "يحوّل صوتك من الميكروفون إلى نص عربي أوفلاين بالكامل دون إنترنت أو خدمات جوجل، متوازن في الدقة والسرعة واستهلاك الذاكرة للأرقام وأسماء الخردوات.",
            downloadUrl = "https://alphacephei.com/vosk/models/vosk-model-ar-mgb2-0.4.zip"
        ),
        LocalAiModelSpec(
            id = MODEL_VOSK_AR_COMPACT,
            nameAr = "النموذج الصوتي الخفيف (Vosk Compact LinTO)",
            typeAr = "تعرف صوتي خفيف أوفلاين (Vosk)",
            recommendationBadgeAr = "خفيف وسريع للمساحة المحدودة",
            recommendedTier = false,
            sizeLabelAr = "~158 MB",
            expectedBytes = 158L * 1024L * 1024L,
            functionDescriptionAr = "أصغر حجماً وأسرع في التحميل والتشغيل على الهواتف المتوسطة أو ذات السعة التخزينية المحدودة لتلقي أوامر المتجر دون اتصال.",
            downloadUrl = "https://alphacephei.com/vosk/models/vosk-model-small-ar-tn-0.1-linto.zip"
        ),
        LocalAiModelSpec(
            id = MODEL_VOSK_AR_LARGE,
            nameAr = "النموذج الصوتي الاحترافي الموسّع (Vosk 0.22 LinTO)",
            typeAr = "تعرف صوتي فائق الدقة (Vosk)",
            recommendationBadgeAr = "أعلى دقة للهجات والأسماء المركبة",
            recommendedTier = false,
            sizeLabelAr = "~1.3 GB",
            expectedBytes = 1350L * 1024L * 1024L,
            functionDescriptionAr = "يحتوي على قاموس عربي ضخم لتحقيق أعلى دقة في التقاط أسماء الأدوات المركبة والجمل الطويلة (يُنصح به للأجهزة بذاكرة 6 GB RAM فأكثر).",
            downloadUrl = "https://alphacephei.com/vosk/models/vosk-model-ar-0.22-linto-1.1.0.zip"
        )
    )

    private val activeCalls = ConcurrentHashMap<String, Call>()
    private val activeJobs = ConcurrentHashMap<String, Job>()

    private val _installStates = MutableStateFlow<Map<String, ModelInstallState>>(emptyMap())
    val installStates: StateFlow<Map<String, ModelInstallState>> = _installStates.asStateFlow()

    private val _activeVoiceModelId = MutableStateFlow("")
    val activeVoiceModelId: StateFlow<String> = _activeVoiceModelId.asStateFlow()

    init {
        refreshAllStates()
        scope.launch {
            preferences.activeLocalVoiceModelId.collect { savedId ->
                _activeVoiceModelId.value = savedId
            }
        }
    }

    fun getAvailableStorageBytes(): Long {
        return runCatching {
            val stat = StatFs(appContext.filesDir.absolutePath)
            stat.availableBytes
        }.getOrDefault(0L)
    }

    fun refreshAllStates() {
        val currentMap = _installStates.value.toMutableMap()
        catalog.forEach { spec ->
            if (spec.isBuiltInAlwaysActive) {
                currentMap[spec.id] = ModelInstallState.Ready(
                    sizeOnDiskBytes = 0L,
                    installDir = modelsRootDir,
                    installedAt = 0L
                )
            } else {
                val existingState = currentMap[spec.id]
                val isBusy = existingState is ModelInstallState.Downloading || existingState is ModelInstallState.Extracting
                if (!isBusy) {
                    val modelDir = resolveInstalledVoskDir(spec.id)
                    if (modelDir != null) {
                        currentMap[spec.id] = ModelInstallState.Ready(
                            sizeOnDiskBytes = computeDirSize(modelDir),
                            installDir = modelDir,
                            installedAt = modelDir.lastModified()
                        )
                    } else if (existingState !is ModelInstallState.Error) {
                        currentMap[spec.id] = ModelInstallState.NotDownloaded
                    }
                }
            }
        }
        _installStates.value = currentMap
    }

    fun startDownload(modelId: String) {
        val spec = catalog.firstOrNull { it.id == modelId } ?: return
        if (spec.isBuiltInAlwaysActive || spec.downloadUrl.isBlank()) return
        if (activeJobs[modelId]?.isActive == true) return

        val avail = getAvailableStorageBytes()
        if (avail > 0 && spec.expectedBytes > 0 && avail < (spec.expectedBytes * 1.2).toLong()) {
            val needMb = (spec.expectedBytes * 1.2 / (1024.0 * 1024.0)).toLong()
            val availMb = avail / (1024L * 1024L)
            updateState(
                modelId,
                ModelInstallState.Error("المساحة الحرة غير كافية ($availMb MB متاح، ويحتاج ~$needMb MB أثناء فك الضغط)")
            )
            return
        }

        val job = scope.launch {
            val tmpZip = File(appContext.cacheDir, "dl_${modelId}_${System.currentTimeMillis()}.zip")
            try {
                updateState(modelId, ModelInstallState.Downloading(0L, spec.expectedBytes, 0))
                val req = Request.Builder().url(spec.downloadUrl).build()
                val call = httpClient.newCall(req)
                activeCalls[modelId] = call
                val response = call.execute()
                if (!response.isSuccessful) {
                    throw IllegalStateException("تعذّر التحميل من الخادم (HTTP ${response.code})")
                }
                val body = response.body ?: throw IllegalStateException("استجابة فارغة أثناء تحميل النموذج")
                val total = body.contentLength().takeIf { it > 0L } ?: spec.expectedBytes

                var downloaded = 0L
                var lastEmitTime = 0L
                body.byteStream().use { input ->
                    FileOutputStream(tmpZip).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastEmitTime >= 150L) {
                                lastEmitTime = now
                                val pct = if (total > 0L) ((downloaded * 100L) / total).toInt().coerceIn(0, 99) else 0
                                updateState(modelId, ModelInstallState.Downloading(downloaded, total, pct))
                            }
                        }
                    }
                }

                updateState(modelId, ModelInstallState.Extracting)
                val extracted = extractModelZipFile(modelId, tmpZip).getOrThrow()
                val sizeBytes = computeDirSize(extracted)
                updateState(
                    modelId,
                    ModelInstallState.Ready(
                        sizeOnDiskBytes = sizeBytes,
                        installDir = extracted,
                        installedAt = System.currentTimeMillis()
                    )
                )
                if (_activeVoiceModelId.value.isBlank() || resolveInstalledVoskDir(_activeVoiceModelId.value) == null) {
                    activateModel(modelId)
                }
            } catch (err: Throwable) {
                val cancelled = activeCalls[modelId]?.isCanceled() == true
                if (cancelled) {
                    updateState(modelId, ModelInstallState.NotDownloaded)
                } else {
                    updateState(
                        modelId,
                        ModelInstallState.Error(
                            err.localizedMessage ?: "فشل تحميل النموذج الصوتي — تحقق من الاتصال بالإنترنت وأعد المحاولة"
                        )
                    )
                }
            } finally {
                activeCalls.remove(modelId)
                activeJobs.remove(modelId)
                runCatching { tmpZip.delete() }
            }
        }
        activeJobs[modelId] = job
    }

    fun cancelDownload(modelId: String) {
        activeCalls[modelId]?.cancel()
        activeJobs[modelId]?.cancel()
        activeCalls.remove(modelId)
        activeJobs.remove(modelId)
        updateState(modelId, ModelInstallState.NotDownloaded)
    }

    suspend fun importLocalModelZip(modelId: String, uri: Uri): Result<File> {
        val spec = catalog.firstOrNull { it.id == modelId }
            ?: return Result.failure(IllegalArgumentException("نموذج غير معروف"))
        if (spec.isBuiltInAlwaysActive) {
            return Result.failure(IllegalArgumentException("هذا المحرك مدمج بالفعل ولا يحتاج استيراد"))
        }

        val tmpZip = File(appContext.cacheDir, "import_${modelId}_${System.currentTimeMillis()}.zip")
        return try {
            updateState(modelId, ModelInstallState.Extracting)
            val stream = appContext.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("تعذّر فتح ملف النموذج المختار")
            stream.use { input ->
                FileOutputStream(tmpZip).use { output ->
                    input.copyTo(output)
                }
            }
            val extracted = extractModelZipFile(modelId, tmpZip).getOrThrow()
            val sizeBytes = computeDirSize(extracted)
            updateState(
                modelId,
                ModelInstallState.Ready(
                    sizeOnDiskBytes = sizeBytes,
                    installDir = extracted,
                    installedAt = System.currentTimeMillis()
                )
            )
            activateModel(modelId)
            Result.success(extracted)
        } catch (err: Throwable) {
            updateState(modelId, ModelInstallState.Error(err.localizedMessage ?: "فشل استيراد ملف النموذج المضغوط"))
            Result.failure(err)
        } finally {
            runCatching { tmpZip.delete() }
        }
    }

    fun extractModelZipFile(modelId: String, zipFile: File): Result<File> {
        return runCatching {
            val targetRoot = File(modelsRootDir, modelId)
            val stagingDir = File(modelsRootDir, "${modelId}_staging_${System.currentTimeMillis()}")
            if (stagingDir.exists()) stagingDir.deleteRecursively()
            stagingDir.mkdirs()

            val canonicalStage = stagingDir.canonicalPath
            ZipInputStream(BufferedInputStream(FileInputStream(zipFile))).use { zis ->
                val buffer = ByteArray(16 * 1024)
                var entry = zis.nextEntry
                while (entry != null) {
                    val outFile = File(stagingDir, entry.name)
                    val canonicalOut = outFile.canonicalPath
                    if (!canonicalOut.startsWith(canonicalStage + File.separator) && canonicalOut != canonicalStage) {
                        throw SecurityException("مسار غير آمن داخل الأرشيف: ${entry.name}")
                    }
                    if (entry.isDirectory) {
                        outFile.mkdirs()
                    } else {
                        outFile.parentFile?.mkdirs()
                        FileOutputStream(outFile).use { fos ->
                            var read = zis.read(buffer)
                            while (read > 0) {
                                fos.write(buffer, 0, read)
                                read = zis.read(buffer)
                            }
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }

            // Locate actual Vosk root inside stagingDir (handles top-level wrapper folder inside ZIP)
            val sourceModelDir = findVoskRootInDirectory(stagingDir)
                ?: throw IllegalArgumentException("ملف ZIP لا يحتوي على بنية نموذج Vosk صالحة (am / conf / graph)")

            if (targetRoot.exists()) targetRoot.deleteRecursively()
            if (sourceModelDir == stagingDir) {
                if (!stagingDir.renameTo(targetRoot)) {
                    stagingDir.copyRecursively(targetRoot, overwrite = true)
                    stagingDir.deleteRecursively()
                }
            } else {
                targetRoot.mkdirs()
                sourceModelDir.listFiles()?.forEach { child ->
                    child.copyRecursively(File(targetRoot, child.name), overwrite = true)
                }
                stagingDir.deleteRecursively()
            }

            require(isValidVoskModelDir(targetRoot)) {
                "فشل التحقق من ملفات النموذج الصوتي بعد فك الضغط"
            }
            targetRoot
        }
    }

    suspend fun activateModel(modelId: String) {
        val spec = catalog.firstOrNull { it.id == modelId } ?: return
        if (spec.isBuiltInAlwaysActive) return
        if (resolveInstalledVoskDir(modelId) == null) return
        preferences.setActiveLocalVoiceModelId(modelId)
        _activeVoiceModelId.value = modelId
    }

    suspend fun deleteModel(modelId: String) {
        val spec = catalog.firstOrNull { it.id == modelId } ?: return
        if (spec.isBuiltInAlwaysActive) return
        cancelDownload(modelId)
        val dir = File(modelsRootDir, modelId)
        if (dir.exists()) {
            dir.deleteRecursively()
        }
        if (_activeVoiceModelId.value == modelId) {
            val nextReady = catalog.firstOrNull { !it.isBuiltInAlwaysActive && it.id != modelId && resolveInstalledVoskDir(it.id) != null }
            val nextId = nextReady?.id.orEmpty()
            preferences.setActiveLocalVoiceModelId(nextId)
            _activeVoiceModelId.value = nextId
        }
        updateState(modelId, ModelInstallState.NotDownloaded)
    }

    fun getActiveVoskModelDirectory(): File? {
        val preferred = _activeVoiceModelId.value.ifBlank {
            runCatching {
                kotlinx.coroutines.runBlocking { preferences.activeLocalVoiceModelId.first() }
            }.getOrDefault("")
        }
        if (preferred.isNotBlank()) {
            resolveInstalledVoskDir(preferred)?.let { return it }
        }
        return catalog.firstNotNullOfOrNull { spec ->
            if (spec.isBuiltInAlwaysActive) null else resolveInstalledVoskDir(spec.id)
        }
    }

    fun getActiveVoiceModelSpec(): LocalAiModelSpec? {
        val dir = getActiveVoskModelDirectory() ?: return null
        val id = dir.name
        return catalog.firstOrNull { it.id == id }
    }

    fun resolveInstalledVoskDir(modelId: String): File? {
        val dir = File(modelsRootDir, modelId)
        return if (isValidVoskModelDir(dir)) dir else null
    }

    private fun findVoskRootInDirectory(root: File): File? {
        if (isValidVoskModelDir(root)) return root
        val subDirs = root.listFiles()?.filter { it.isDirectory } ?: return null
        for (sub in subDirs) {
            if (isValidVoskModelDir(sub)) return sub
        }
        return null
    }

    fun isValidVoskModelDir(dir: File): Boolean {
        if (!dir.exists() || !dir.isDirectory) return false
        return File(dir, "am").exists() ||
            File(dir, "conf").exists() ||
            File(dir, "graph").exists() ||
            File(dir, "final.mdl").exists()
    }

    private fun updateState(modelId: String, state: ModelInstallState) {
        val map = _installStates.value.toMutableMap()
        map[modelId] = state
        _installStates.value = map
    }

    private fun computeDirSize(dir: File): Long {
        if (!dir.exists()) return 0L
        var sum = 0L
        dir.walkTopDown().forEach { f ->
            if (f.isFile) sum += f.length()
        }
        return sum
    }

    companion object {
        const val MODEL_NLU_PRO = "mamo_nlu_pro"
        const val MODEL_VOSK_AR_MGB2 = "vosk_ar_mgb2_0_4"
        const val MODEL_VOSK_AR_COMPACT = "vosk_ar_compact_linto"
        const val MODEL_VOSK_AR_LARGE = "vosk_ar_large_linto"
    }
}
