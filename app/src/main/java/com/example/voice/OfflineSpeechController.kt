package com.example.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener as VoskRecognitionListener
import org.vosk.android.SpeechService
import java.io.File

sealed class VoiceCaptureStatus {
    data object Idle : VoiceCaptureStatus()
    data object Listening : VoiceCaptureStatus()
    data object Reviewing : VoiceCaptureStatus()
    data class Error(val messageAr: String, val offlinePackHint: Boolean = false) : VoiceCaptureStatus()
}

/**
 * Dual-engine local speech recognition controller:
 * 1) Offline Vosk engine whenever a downloaded Arabic model is installed in filesDir/local_ai_models.
 * 2) Flexible Android SpeechRecognizer fallback (without forcing EXTRA_PREFER_OFFLINE so system voice input works reliably).
 * Supports direct text input anytime for 100% offline NLU execution.
 */
class OfflineSpeechController(
    private val appContext: Context,
    private val modelDirProvider: () -> File? = { null },
    private val modelNameProvider: () -> String = { "" }
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var androidRecognizer: SpeechRecognizer? = null
    private var voskModel: Model? = null
    private var voskRecognizer: Recognizer? = null
    private var voskSpeechService: SpeechService? = null
    private var voskLoadJob: Job? = null
    private var voskCommittedText: String = ""

    private val _status = MutableStateFlow<VoiceCaptureStatus>(VoiceCaptureStatus.Idle)
    val status: StateFlow<VoiceCaptureStatus> = _status.asStateFlow()

    private val _transcript = MutableStateFlow("")
    val transcript: StateFlow<String> = _transcript.asStateFlow()

    private val _amplitude = MutableStateFlow(0f)
    val amplitude: StateFlow<Float> = _amplitude.asStateFlow()

    private val _activeEngineLabel = MutableStateFlow("محرك الصوت التلقائي")
    val activeEngineLabel: StateFlow<String> = _activeEngineLabel.asStateFlow()

    val isAvailableOnDevice: Boolean
        get() = modelDirProvider() != null || SpeechRecognizer.isRecognitionAvailable(appContext)

    fun setManualTranscript(newText: String) {
        _transcript.value = newText
        if (_status.value is VoiceCaptureStatus.Idle || _status.value is VoiceCaptureStatus.Error) {
            _status.value = VoiceCaptureStatus.Reviewing
        }
    }

    fun startListening(languageTag: String = "ar-SY") {
        destroyRecognizer()
        _transcript.value = ""
        _amplitude.value = 0.12f
        voskCommittedText = ""

        val voskDir = modelDirProvider()
        if (voskDir != null && voskDir.exists()) {
            val label = modelNameProvider().ifBlank { "نموذج Vosk أوفلاين" }
            _activeEngineLabel.value = "$label (أوفلاين 100%)"
            startVoskListening(voskDir, languageTag)
        } else {
            _activeEngineLabel.value = "محرك صوت النظام"
            startAndroidSpeechListening(languageTag)
        }
    }

    private fun startVoskListening(modelDir: File, fallbackLangTag: String) {
        _status.value = VoiceCaptureStatus.Listening
        voskLoadJob = scope.launch(Dispatchers.IO) {
            val loaded = runCatching {
                val model = Model(modelDir.absolutePath)
                val recognizer = Recognizer(model, 16000.0f)
                val service = SpeechService(recognizer, 16000.0f)
                Triple(model, recognizer, service)
            }
            scope.launch(Dispatchers.Main.immediate) {
                loaded.onSuccess { (model, recognizer, service) ->
                    voskModel = model
                    voskRecognizer = recognizer
                    voskSpeechService = service
                    _status.value = VoiceCaptureStatus.Listening
                    _amplitude.value = 0.35f
                    service.startListening(object : VoskRecognitionListener {
                        override fun onPartialResult(hypothesis: String?) {
                            val partial = parseVoskField(hypothesis, "partial")
                            if (partial.isNotBlank()) {
                                val combined = listOf(voskCommittedText, partial).filter { it.isNotBlank() }.joinToString(" ")
                                _transcript.value = combined
                                _amplitude.value = (0.35f + (partial.length % 5) * 0.13f).coerceIn(0.2f, 1.0f)
                            }
                        }

                        override fun onResult(hypothesis: String?) {
                            val text = parseVoskField(hypothesis, "text")
                            if (text.isNotBlank()) {
                                voskCommittedText = listOf(voskCommittedText, text).filter { it.isNotBlank() }.joinToString(" ")
                                _transcript.value = voskCommittedText
                            }
                            _amplitude.value = 0.2f
                        }

                        override fun onFinalResult(hypothesis: String?) {
                            val text = parseVoskField(hypothesis, "text")
                            if (text.isNotBlank()) {
                                voskCommittedText = listOf(voskCommittedText, text).filter { it.isNotBlank() }.joinToString(" ")
                                _transcript.value = voskCommittedText
                            }
                            _amplitude.value = 0f
                            _status.value = VoiceCaptureStatus.Reviewing
                        }

                        override fun onError(exception: Exception?) {
                            _amplitude.value = 0f
                            _status.value = VoiceCaptureStatus.Error(
                                messageAr = "تعذّر تشغيل الميكروفون عبر Vosk — تأكد من صلاحية الميكروفون أو عدّل النص يدوياً",
                                offlinePackHint = false
                            )
                        }

                        override fun onTimeout() {
                            _amplitude.value = 0f
                            _status.value = VoiceCaptureStatus.Reviewing
                        }
                    })
                }.onFailure {
                    // Fallback gracefully to system SpeechRecognizer if native Vosk fails to load
                    _activeEngineLabel.value = "محرك صوت النظام (احتياطي)"
                    startAndroidSpeechListening(fallbackLangTag)
                }
            }
        }
    }

    private fun startAndroidSpeechListening(languageTag: String) {
        if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
            _status.value = VoiceCaptureStatus.Error(
                messageAr = "لا يوجد نموذج صوتي أوفلاين محمّل ولا محرك صوت نظامي على هذا الجهاز — يمكنك تحميل نموذج عربي محلي من إدارة النماذج أو كتابة الأمر أدناه.",
                offlinePackHint = true
            )
            return
        }

        val sr = runCatching { SpeechRecognizer.createSpeechRecognizer(appContext) }.getOrNull()
        if (sr == null) {
            _status.value = VoiceCaptureStatus.Error(
                messageAr = "تعذّر تهيئة الميكروفون — حمّل نموذجاً صوتياً أوفلاين من إدارة النماذج أو اكتب الأمر مباشرة.",
                offlinePackHint = true
            )
            return
        }

        androidRecognizer = sr
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                _status.value = VoiceCaptureStatus.Listening
            }

            override fun onBeginningOfSpeech() {
                _status.value = VoiceCaptureStatus.Listening
            }

            override fun onRmsChanged(rmsdB: Float) {
                val normalized = ((rmsdB + 2f) / 12f).coerceIn(0.08f, 1f)
                _amplitude.value = normalized
            }

            override fun onBufferReceived(buffer: ByteArray?) = Unit

            override fun onEndOfSpeech() {
                _amplitude.value = 0f
                _status.value = VoiceCaptureStatus.Reviewing
            }

            override fun onError(error: Int) {
                _amplitude.value = 0f
                val needModelHint = error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ||
                    error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ||
                    error == SpeechRecognizer.ERROR_NETWORK ||
                    error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT ||
                    error == SpeechRecognizer.ERROR_CLIENT
                val msg = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH -> "لم يتم التقاط كلام واضح — أعد المحاولة أو حمّل نموذجاً أوفلاين أو اكتب الأمر أدناه"
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "انتهت مهلة الانتظار دون صوت — اضغط إعادة التسجيل"
                    SpeechRecognizer.ERROR_AUDIO -> "تعذّر الوصول إلى الميكروفون"
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "يرجى منح صلاحية الميكروفون للاستماع الصوتي"
                    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
                    SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE,
                    SpeechRecognizer.ERROR_NETWORK,
                    SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                        "محرك النظام يحتاج اتصالاً أو حزمة لغة غير متوفرة — يُنصح بتحميل نموذج الصوت المحلي (Vosk) ليعمل دائماً بدون إنترنت"
                    else -> "تعذّر التقاط الصوت من النظام — يمكنك تحميل نموذج Vosk المحلي أو كتابة الأمر أدناه"
                }
                _status.value = VoiceCaptureStatus.Error(
                    messageAr = msg,
                    offlinePackHint = needModelHint
                )
            }

            override fun onResults(results: Bundle?) {
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val best = matches?.firstOrNull().orEmpty().trim()
                if (best.isNotEmpty()) {
                    _transcript.value = best
                }
                _amplitude.value = 0f
                _status.value = VoiceCaptureStatus.Reviewing
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val partial = matches?.firstOrNull().orEmpty().trim()
                if (partial.isNotEmpty()) {
                    _transcript.value = partial
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })

        // Do NOT force EXTRA_PREFER_OFFLINE=true here so devices without Google's proprietary offline pack don't fail immediately
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, languageTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
        }
        _status.value = VoiceCaptureStatus.Listening
        runCatching {
            sr.startListening(intent)
        }.onFailure {
            _status.value = VoiceCaptureStatus.Error(
                messageAr = "تعذّر بدء الاستماع الصوتي — يمكنك تحميل نموذج Vosk الأوفلاين أو كتابة الأمر أدناه",
                offlinePackHint = true
            )
        }
    }

    fun stopListening() {
        runCatching { voskSpeechService?.stop() }
        runCatching { androidRecognizer?.stopListening() }
        _amplitude.value = 0f
        _status.value = VoiceCaptureStatus.Reviewing
    }

    fun destroyRecognizer() {
        voskLoadJob?.cancel()
        voskLoadJob = null
        runCatching { voskSpeechService?.stop() }
        runCatching { voskSpeechService?.shutdown() }
        voskSpeechService = null
        runCatching { voskRecognizer?.close() }
        voskRecognizer = null
        runCatching { voskModel?.close() }
        voskModel = null
        runCatching { androidRecognizer?.destroy() }
        androidRecognizer = null
        _amplitude.value = 0f
    }

    private fun parseVoskField(jsonStr: String?, key: String): String {
        if (jsonStr.isNullOrBlank()) return ""
        return runCatching {
            JSONObject(jsonStr).optString(key, "").trim()
        }.getOrDefault("")
    }
}
