package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AlMamoDatabase
import com.example.data.preferences.AppPreferences
import com.example.data.repository.StoreRepository
import com.example.ui.screens.auth.DeviceBiometricHelper
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = AlMamoApp::class)
class AuthBiometricLoginTest {

    private lateinit var context: Context
    private lateinit var app: AlMamoApp
    private lateinit var preferences: AppPreferences
    private lateinit var db: AlMamoDatabase
    private lateinit var repository: StoreRepository

    @Before
    fun setUp() = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        app = context as AlMamoApp
        app.isWarmupComplete.first { it }
        preferences = app.container.preferences
        preferences.setPin(null)
        db = Room.inMemoryDatabaseBuilder(context, AlMamoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = StoreRepository(db, preferences)
        repository.ensureDefaultLocalAdmin()
        Unit
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun freshInstall_adminStartsUnconfiguredWithNoWeakPasswordFallback() = runBlocking {
        assertFalse(preferences.verifyAdminPasswordStrict(""))
        assertFalse(preferences.verifyAdminPasswordStrict("1234"))
        assertFalse(preferences.verifyAdminPasswordStrict("admin"))
    }

    @Test
    fun saveAdminPassword_hashesPasswordAndEnablesBiometricState() = runBlocking {
        preferences.saveAdminPassword("Mamo#9876", enableBiometric = true)

        assertTrue(preferences.adminPasswordConfigured.first())
        assertTrue(preferences.biometricEnabled.first())
        assertTrue(preferences.biometricAdminReady.first())
        assertTrue(preferences.verifyAdminPasswordStrict("Mamo#9876"))
        assertFalse(preferences.verifyAdminPasswordStrict("wrongpass"))
    }

    @Test
    fun enrollAdminBiometricWithSealedSecret_enablesBiometricWithoutWeakFallback() = runBlocking {
        preferences.enrollAdminBiometricWithSealedSecret()

        assertTrue(preferences.adminPasswordConfigured.first())
        assertTrue(preferences.biometricEnabled.first())
        assertTrue(preferences.biometricAdminReady.first())
        assertFalse(preferences.verifyAdminPasswordStrict(""))
        assertFalse(preferences.verifyAdminPasswordStrict("0000"))
        assertFalse(preferences.verifyAdminPasswordStrict("1234"))
    }

    @Test
    fun updateLocalMemberPin_storesHashedPinAndVerifiesAdminMember() = runBlocking {
        repository.updateLocalMemberPin(AlMamoDatabase.DEFAULT_LOCAL_ADMIN_ID, "741852")

        val admin = db.dao().getMember(AlMamoDatabase.DEFAULT_LOCAL_ADMIN_ID)
        assertNotNull(admin)
        assertTrue(admin!!.localPinHash.isNotBlank())
        assertNotEquals("741852", admin.localPinHash)
        assertTrue(repository.verifyEmployeePin(admin, "741852"))
        assertFalse(repository.verifyEmployeePin(admin, "000000"))
    }

    @Test
    fun deviceBiometricHelper_checksAvailabilityWithoutCrashing() {
        val avail = DeviceBiometricHelper.checkAvailability(context)
        assertTrue(avail in DeviceBiometricHelper.Availability.entries)
    }

    @Test
    fun securitySettings_disablingBiometricKeepsAdminPasswordAndSupportsPasswordFallback() = runBlocking {
        preferences.saveAdminPassword("Mamo@2026", enableBiometric = true)
        assertTrue(preferences.biometricPasswordFallbackEnabled.first())
        assertFalse(preferences.lockOnBackground.first())

        preferences.setBiometricEnabled(false)
        assertFalse(preferences.biometricEnabled.first())
        assertTrue(preferences.adminPasswordConfigured.first())
        assertTrue(preferences.verifyAdminPasswordStrict("Mamo@2026"))

        preferences.setBiometricPasswordFallback(false)
        assertFalse(preferences.biometricPasswordFallbackEnabled.first())
        preferences.setBiometricPasswordFallback(true)
        assertTrue(preferences.biometricPasswordFallbackEnabled.first())

        preferences.setLockOnBackground(true)
        assertTrue(preferences.lockOnBackground.first())
        preferences.setLockOnBackground(false)
    }

    @Test
    fun employeeLockIsolation_requiresEmployeePinAndRejectsAdminOrBlankPin() = runBlocking {
        repository.updateLocalMemberPin(AlMamoDatabase.DEFAULT_LOCAL_ADMIN_ID, "998877")
        val worker = repository.saveLocalEmployee(
            existingId = null,
            displayName = "سامي موظف الصندوق",
            role = "worker",
            devicePrefix = "W2",
            rawPin = "5544",
            active = true,
            canCreateSale = true,
            canViewCostPrice = false,
            canViewProfit = false,
            canEditPrices = false,
            canDeleteInvoice = false,
            canViewReports = false,
            actorUid = AlMamoDatabase.DEFAULT_LOCAL_ADMIN_ID,
            actorName = "أحمد نوار المامو"
        )

        assertTrue(repository.verifyEmployeePin(worker, "5544"))
        assertFalse(repository.verifyEmployeePin(worker, "998877"))
        assertFalse(repository.verifyEmployeePin(worker, ""))
    }
}
