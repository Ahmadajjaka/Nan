package com.example.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.AlMamoApp
import com.example.backup.BackupScheduler
import com.example.backup.DriveConsentRequiredException
import com.example.backup.DriveHttpException
import kotlinx.coroutines.flow.first

class LocalBackupWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as AlMamoApp).container
        val prefs = container.preferences
        val enabled = prefs.autoLocalBackupEnabled.first()
        val treeUri = prefs.localSafTreeUri.first()
        if (!enabled || treeUri.isBlank()) {
            return Result.success()
        }
        val res = container.localSafBackupManager.createLocalBackup(triggerSource = "SCHEDULED")
        if (res.isSuccess) {
            return Result.success()
        }
        val errMsg = res.exceptionOrNull()?.localizedMessage ?: "فشل النسخ الاحتياطي المحلي التلقائي"
        if (runAttemptCount < 3) {
            return Result.retry()
        }
        BackupScheduler.notifyLocalBackupFailure(applicationContext, errMsg)
        return Result.failure()
    }
}

class ExitLocalBackupWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as AlMamoApp).container
        val prefs = container.preferences
        val backupOnExit = prefs.backupOnExit.first()
        val dirty = prefs.localDataDirtyForExitBackup.first()
        val treeUri = prefs.localSafTreeUri.first()
        if (!backupOnExit || !dirty || treeUri.isBlank()) {
            return Result.success()
        }
        val res = container.localSafBackupManager.createLocalBackup(triggerSource = "APP_EXIT")
        if (res.isSuccess) {
            return Result.success()
        }
        if (runAttemptCount < 2) {
            return Result.retry()
        }
        val errMsg = res.exceptionOrNull()?.localizedMessage ?: "تعذّر النسخ الاحتياطي عند إغلاق التطبيق"
        BackupScheduler.notifyLocalBackupFailure(applicationContext, errMsg)
        return Result.failure()
    }
}

class SyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as AlMamoApp).container
        if (!container.preferences.firebaseEnabled.first()) {
            return Result.success()
        }
        return if (container.authManager.currentUser != null) {
            val res = container.syncRepository.syncPendingQueueAndPull()
            if (res.isSuccess) Result.success() else Result.retry()
        } else {
            Result.success()
        }
    }
}

class DailyBackupWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result = executeDriveBackup(
        context = applicationContext,
        triggerSource = "SCHEDULED",
        attemptCount = runAttemptCount
    )
}

class DebouncedDriveBackupWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result = executeDriveBackup(
        context = applicationContext,
        triggerSource = "AUTO_CHANGE",
        attemptCount = runAttemptCount
    )
}

private suspend fun executeDriveBackup(
    context: Context,
    triggerSource: String,
    attemptCount: Int
): androidx.work.ListenableWorker.Result {
    val container = (context as AlMamoApp).container
    if (!container.preferences.firebaseEnabled.first()) {
        return androidx.work.ListenableWorker.Result.success()
    }
    val backupRepo = container.driveBackupRepository
    val config = backupRepo.vault.currentConfig()

    // Workers or unconfigured stores skip silently without failing
    if (backupRepo.assertAdminAuthorized().isFailure) {
        return androidx.work.ListenableWorker.Result.success()
    }
    if (!config.autoBackupEnabled || config.backupAccountEmail.isBlank() || !config.hasRecoveryPassphrase) {
        return androidx.work.ListenableWorker.Result.success()
    }

    val result = backupRepo.performEncryptedCloudBackup(triggerSource = triggerSource)
    if (result.isSuccess) {
        return androidx.work.ListenableWorker.Result.success()
    }

    val err = result.exceptionOrNull()
    return when {
        err is DriveConsentRequiredException -> {
            BackupScheduler.notifyBackupFailure(
                context,
                "يرجى فتح شاشة Google Drive Backup لتجديد الموافقة لحساب ${err.email}"
            )
            androidx.work.ListenableWorker.Result.failure()
        }
        err is DriveHttpException && err.statusCode in listOf(401, 403) -> {
            BackupScheduler.notifyBackupFailure(
                context,
                err.localizedMessage ?: "انتهت صلاحية تفويض حساب النسخ الاحتياطي"
            )
            androidx.work.ListenableWorker.Result.failure()
        }
        attemptCount < 3 -> {
            androidx.work.ListenableWorker.Result.retry()
        }
        else -> {
            BackupScheduler.notifyBackupFailure(
                context,
                err?.localizedMessage ?: "فشلت المحاولات التلقائية للنسخ الاحتياطي السحابي"
            )
            androidx.work.ListenableWorker.Result.failure()
        }
    }
}
