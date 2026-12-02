package com.example.backup

import android.accounts.Account
import android.accounts.AccountManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.tasks.await

sealed interface DriveAuthOutcome {
    data class Authorized(val email: String, val accessToken: String, val expiresAtMillis: Long) : DriveAuthOutcome
    data class NeedsConsent(val email: String, val pendingIntent: PendingIntent) : DriveAuthOutcome
    data class Failed(val message: String) : DriveAuthOutcome
}

class DriveConsentRequiredException(
    val email: String,
    val pendingIntent: PendingIntent
) : IllegalStateException("يلزم منح إذن الوصول إلى Google Drive لحساب النسخ الاحتياطي")

/**
 * Handles Google Drive OAuth authorization for an independent secondary Google account
 * using Android's system Account Chooser + Google Identity AuthorizationClient (drive.file scope).
 * Completely separate from Firebase Authentication so the Store Admin's login session is untouched.
 */
class GoogleDriveAuthHelper(
    private val context: Context,
    private val vault: KeystoreBackupVault
) {
    private val authorizationClient by lazy { Identity.getAuthorizationClient(context.applicationContext) }

    fun buildChooseBackupAccountIntent(currentBackupEmail: String?): Intent {
        val currentAccount = currentBackupEmail?.takeIf { it.isNotBlank() }?.let {
            Account(it, GOOGLE_ACCOUNT_TYPE)
        }
        @Suppress("DEPRECATION")
        return AccountManager.newChooseAccountIntent(
            currentAccount,
            null,
            arrayOf(GOOGLE_ACCOUNT_TYPE),
            null,
            null,
            null,
            null
        )
    }

    suspend fun authorizeBackupAccount(backupEmail: String): DriveAuthOutcome {
        val cleanEmail = backupEmail.trim()
        if (cleanEmail.isBlank()) {
            return DriveAuthOutcome.Failed("يرجى اختيار حساب Google مخصص للنسخ الاحتياطي")
        }
        return try {
            val request = AuthorizationRequest.Builder()
                .setRequestedScopes(listOf(Scope(DRIVE_FILE_SCOPE)))
                .setAccount(Account(cleanEmail, GOOGLE_ACCOUNT_TYPE))
                .build()

            val result = try {
                authorizationClient.authorize(request).await()
            } catch (_: Exception) {
                // Retry interactively without binding a pre-cached Account object
                val interactiveReq = AuthorizationRequest.Builder()
                    .setRequestedScopes(listOf(Scope(DRIVE_FILE_SCOPE)))
                    .build()
                authorizationClient.authorize(interactiveReq).await()
            }
            if (result.hasResolution()) {
                val pendingIntent = result.pendingIntent
                    ?: return DriveAuthOutcome.Failed("تعذّر فتح شاشة موافقة Google Drive")
                DriveAuthOutcome.NeedsConsent(cleanEmail, pendingIntent)
            } else {
                val token = result.accessToken.orEmpty()
                if (token.isBlank()) {
                    DriveAuthOutcome.Failed("لم يتم استلام رمز وصول صالح من Google Drive")
                } else {
                    val expiresAt = System.currentTimeMillis() + DEFAULT_TOKEN_TTL_MILLIS
                    vault.setBackupAccount(cleanEmail, vault.currentConfig().backupFolderId)
                    vault.cacheAccessToken(token, expiresAt)
                    DriveAuthOutcome.Authorized(cleanEmail, token, expiresAt)
                }
            }
        } catch (e: Exception) {
            DriveAuthOutcome.Failed(e.localizedMessage ?: "فشل تفويض حساب Google Drive")
        }
    }

    fun handleConsentResultIntent(backupEmail: String, data: Intent?): DriveAuthOutcome {
        val cleanEmail = backupEmail.trim()
        if (data == null) {
            return DriveAuthOutcome.Failed("تم إلغاء تفويض حساب النسخ الاحتياطي")
        }
        return try {
            val authResult = authorizationClient.getAuthorizationResultFromIntent(data)
            val token = authResult.accessToken.orEmpty()
            if (token.isBlank()) {
                DriveAuthOutcome.Failed("لم يمنح الحساب رمز وصول إلى Google Drive")
            } else {
                val expiresAt = System.currentTimeMillis() + DEFAULT_TOKEN_TTL_MILLIS
                vault.setBackupAccount(cleanEmail, vault.currentConfig().backupFolderId)
                vault.cacheAccessToken(token, expiresAt)
                DriveAuthOutcome.Authorized(cleanEmail, token, expiresAt)
            }
        } catch (e: Exception) {
            DriveAuthOutcome.Failed(e.localizedMessage ?: "تعذّر إتمام تفويض Google Drive")
        }
    }

    suspend fun getValidAccessToken(backupEmail: String): Result<String> {
        val cleanEmail = backupEmail.trim()
        if (cleanEmail.isBlank()) {
            return Result.failure(IllegalStateException("لا يوجد حساب Google Drive مرتبط للنسخ الاحتياطي"))
        }
        vault.getValidCachedAccessToken()?.let { cached ->
            return Result.success(cached)
        }
        return when (val outcome = authorizeBackupAccount(cleanEmail)) {
            is DriveAuthOutcome.Authorized -> Result.success(outcome.accessToken)
            is DriveAuthOutcome.NeedsConsent -> Result.failure(
                DriveConsentRequiredException(outcome.email, outcome.pendingIntent)
            )
            is DriveAuthOutcome.Failed -> Result.failure(IllegalStateException(outcome.message))
        }
    }

    companion object {
        const val GOOGLE_ACCOUNT_TYPE = "com.google"
        const val DRIVE_FILE_SCOPE = "https://www.googleapis.com/auth/drive.file"
        private const val DEFAULT_TOKEN_TTL_MILLIS = 50L * 60L * 1000L
    }
}
