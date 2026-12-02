package com.example.ui.screens.auth

import android.content.Context
import android.os.Build
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/**
 * Unified device biometric / fingerprint helper compliant with Android API 24..36.
 * Supports Fingerprint / Weak Biometrics with negative fallback button, and falls back
 * gracefully to DEVICE_CREDENTIAL (screen lock PIN/pattern) on Android 11+ when biometric
 * hardware isn't enrolled.
 */
object DeviceBiometricHelper {

    enum class Availability {
        BIOMETRIC_HARDWARE,
        DEVICE_CREDENTIAL_ONLY,
        UNAVAILABLE
    }

    private const val BIOMETRIC_FLAGS =
        BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK

    fun checkAvailability(context: Context): Availability {
        val manager = BiometricManager.from(context)
        if (manager.canAuthenticate(BIOMETRIC_FLAGS) == BiometricManager.BIOMETRIC_SUCCESS) {
            return Availability.BIOMETRIC_HARDWARE
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val credFlags = BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
            if (manager.canAuthenticate(credFlags) == BiometricManager.BIOMETRIC_SUCCESS) {
                return Availability.DEVICE_CREDENTIAL_ONLY
            }
        }
        return Availability.UNAVAILABLE
    }

    fun authenticate(
        activity: FragmentActivity,
        title: String,
        subtitle: String,
        negativeButtonText: String = "استخدام كلمة المرور",
        onSuccess: () -> Unit,
        onError: (String) -> Unit = {},
        onFallbackToPassword: (String) -> Unit = {}
    ) {
        val availability = checkAvailability(activity)
        if (availability == Availability.UNAVAILABLE) {
            val msg = "لم يتم إعداد بصمة أو قفل شاشة على هذا الهاتف بعد — استخدم كلمة المرور التقليدية"
            onError(msg)
            onFallbackToPassword(msg)
            return
        }

        var failedAttempts = 0

        val prompt = BiometricPrompt(
            activity,
            ContextCompat.getMainExecutor(activity),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onSuccess()
                }

                override fun onAuthenticationFailed() {
                    failedAttempts += 1
                    if (failedAttempts >= 2) {
                        onFallbackToPassword("لم تتطابق البصمة — يمكنك إدخال كلمة المرور التقليدية")
                    }
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON) {
                        onFallbackToPassword("تم التحويل لإدخال كلمة المرور التقليدية")
                    } else if (errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
                        errorCode == BiometricPrompt.ERROR_CANCELED
                    ) {
                        onFallbackToPassword("تم إلغاء البصمة — أدخل كلمة المرور التقليدية للمتابعة")
                    } else {
                        val msg = errString.toString().ifBlank { "تعذّر التحقق بالبصمة — استخدم كلمة المرور" }
                        onError(msg)
                        onFallbackToPassword(msg)
                    }
                }
            }
        )

        val builder = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setConfirmationRequired(false)

        if (availability == Availability.BIOMETRIC_HARDWARE) {
            builder.setAllowedAuthenticators(BIOMETRIC_FLAGS)
            builder.setNegativeButtonText(negativeButtonText)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // Official Android constraint: never combine DEVICE_CREDENTIAL with setNegativeButtonText
            builder.setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
        }

        runCatching {
            prompt.authenticate(builder.build())
        }.onFailure { err ->
            val msg = err.localizedMessage ?: "تعذّر فتح نافذة البصمة — استخدم كلمة المرور"
            onError(msg)
            onFallbackToPassword(msg)
        }
    }
}
