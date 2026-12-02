package com.example.di

import android.app.Activity
import android.content.Context
import com.example.R
import com.example.backup.BackupCryptoEngine
import com.example.backup.GoogleDriveApiClient
import com.example.backup.GoogleDriveAuthHelper
import com.example.backup.GoogleDriveBackupRepository
import com.example.backup.KeystoreBackupVault
import com.example.backup.LocalSafBackupManager
import com.example.data.local.AlMamoDatabase
import com.example.data.preferences.AppPreferences
import com.example.data.remote.AuthManager
import com.example.data.remote.FirestoreSyncRepository
import com.example.data.repository.AuthRepository
import com.example.data.repository.StoreRepository
import com.example.utils.BackupAndArchiveManager
import com.example.utils.EscPosPrinterManager
import com.example.utils.PdfInvoiceGenerator
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.FirebaseFirestore
import java.lang.ref.WeakReference

class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext

    @Volatile
    private var activeActivityRef: WeakReference<Activity>? = null

    fun registerActiveActivity(activity: Activity?) {
        activeActivityRef = activity?.let { WeakReference(it) }
    }

    fun unregisterActiveActivity(activity: Activity) {
        if (activeActivityRef?.get() === activity) {
            activeActivityRef = null
        }
    }

    fun currentActiveActivity(): Activity? {
        val act = activeActivityRef?.get() ?: return null
        return if (act.isFinishing || act.isDestroyed) null else act
    }

    val database: AlMamoDatabase
        get() = AlMamoDatabase.getInstance(appContext)
    val preferences: AppPreferences by lazy { AppPreferences(appContext) }
    val firestoreDatabaseId: String by lazy {
        appContext.getString(R.string.firestore_database_id)
    }
    val firebaseProjectId: String by lazy {
        runCatching { FirebaseApp.getInstance().options.projectId }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: "gen-lang-client-0298566366"
    }
    @Volatile
    var isFirestorePersistenceEnabled: Boolean = false
    val firestore: FirebaseFirestore by lazy {
        FirebaseFirestore.getInstance(firestoreDatabaseId)
    }
    val authManager: AuthManager by lazy { AuthManager(appContext) }
    val storeRepository: StoreRepository by lazy { StoreRepository({ database }, preferences) }
    val syncRepository: FirestoreSyncRepository by lazy {
        FirestoreSyncRepository(firestore, { database }, preferences)
    }
    val authRepository: AuthRepository by lazy { AuthRepository(authManager, syncRepository) }
    val pdfGenerator: PdfInvoiceGenerator by lazy {
        PdfInvoiceGenerator(appContext, ::currentActiveActivity)
    }
    val escPosPrinter: EscPosPrinterManager by lazy { EscPosPrinterManager(appContext) }
    val localAiModelManager: com.example.voice.LocalAiModelManager by lazy {
        com.example.voice.LocalAiModelManager(appContext, preferences)
    }
    val backupManager: BackupAndArchiveManager by lazy {
        BackupAndArchiveManager(appContext, { database }, preferences)
    }
    val localSafBackupManager: LocalSafBackupManager by lazy {
        LocalSafBackupManager(appContext, { database }, preferences)
    }
    val backupVault: KeystoreBackupVault by lazy { KeystoreBackupVault(appContext) }
    val driveAuthHelper: GoogleDriveAuthHelper by lazy { GoogleDriveAuthHelper(appContext, backupVault) }
    val driveApiClient: GoogleDriveApiClient by lazy { GoogleDriveApiClient() }
    val driveBackupRepository: GoogleDriveBackupRepository by lazy {
        GoogleDriveBackupRepository(
            context = appContext,
            dbProvider = { database },
            preferences = preferences,
            authManager = authManager,
            syncRepository = syncRepository,
            vault = backupVault,
            driveAuth = driveAuthHelper,
            driveApi = driveApiClient,
            cryptoEngine = BackupCryptoEngine()
        )
    }
}
