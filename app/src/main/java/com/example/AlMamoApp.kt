package com.example

import android.app.Application
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.example.backup.BackupScheduler
import com.example.di.AppContainer
import com.example.worker.SyncWorker
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.PersistentCacheSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

class AlMamoApp : Application() {
    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _isWarmupComplete = MutableStateFlow(false)
    val isWarmupComplete: StateFlow<Boolean> = _isWarmupComplete.asStateFlow()

    override fun onCreate() {
        super.onCreate()
        runCatching {
            if (FirebaseApp.getApps(this).isEmpty()) {
                FirebaseApp.initializeApp(this)
            }
        }
        container = AppContainer(this)
        runCatching {
            configureFirestoreOfflinePersistence(container.firestore)
        }
        appScope.launch {
            try {
                container.preferences.themePalette.first()
                container.storeRepository.ensureDefaultLocalAdmin()
                container.backupVault
                scheduleBackgroundTasks()
            } finally {
                _isWarmupComplete.value = true
            }
        }
    }

    /**
     * Enables Firestore disk-backed offline persistence (PersistentCacheSettings) with unlimited
     * local cache size before any read/write/listener is attached.
     */
    fun configureFirestoreOfflinePersistence(firestore: FirebaseFirestore): Boolean {
        val configured = runCatching {
            val persistentCache = PersistentCacheSettings.newBuilder()
                .setSizeBytes(FirebaseFirestoreSettings.CACHE_SIZE_UNLIMITED)
                .build()
            val settings = FirebaseFirestoreSettings.Builder()
                .setLocalCacheSettings(persistentCache)
                .build()
            firestore.firestoreSettings = settings
            true
        }.getOrElse { _ ->
            // If Firestore was already started in the process (e.g., Robolectric test reuse),
            // check whether its existing settings already carry PersistentCacheSettings.
            runCatching {
                firestore.firestoreSettings.cacheSettings is PersistentCacheSettings
            }.getOrDefault(false)
        }
        container.isFirestorePersistenceEnabled = configured
        return configured
    }

    private suspend fun scheduleBackgroundTasks() {
        val workManager = WorkManager.getInstance(this)
        val autoLocalEnabled = container.preferences.autoLocalBackupEnabled.first()
        val localFrequency = container.preferences.localBackupFrequency.first()
        BackupScheduler.schedulePeriodicLocalBackup(
            context = this,
            autoEnabled = autoLocalEnabled,
            frequency = localFrequency,
            replaceExisting = false
        )

        val firebaseEnabled = container.preferences.firebaseEnabled.first()
        if (firebaseEnabled) {
            val syncConstraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val syncWork = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
                .setConstraints(syncConstraints)
                .build()

            workManager.enqueueUniquePeriodicWork(
                "almamo_periodic_sync",
                ExistingPeriodicWorkPolicy.KEEP,
                syncWork
            )

            BackupScheduler.scheduleDailyDriveBackup(
                context = this,
                config = container.backupVault.currentConfig(),
                replaceExisting = false
            )
        } else {
            workManager.cancelUniqueWork("almamo_periodic_sync")
            workManager.cancelUniqueWork(BackupScheduler.DAILY_BACKUP_WORK_NAME)
        }
    }
}
