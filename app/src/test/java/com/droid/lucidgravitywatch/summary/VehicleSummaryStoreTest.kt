package com.droid.lucidgravitywatch.summary

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.droid.lucidgravitywatch.model.LockState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class)
class VehicleSummaryStoreTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private val summary = VehicleSummary(
        vehicleId = "veh-1",
        nickname = "Gravity Dream",
        batteryPercent = 78,
        rangeKm = 540.4,
        lockState = LockState.UNLOCKED,
        isCharging = true,
        isPluggedIn = true,
        updatedAtMs = 1_792_113_000_000L
    )

    @Test
    fun summary_isKeptAcrossAppRuns_andRemovedOnClear() {
        val store = SharedPreferencesVehicleSummaryStore(context)
        assertNull(store.load())

        store.save(summary)
        assertEquals(summary, SharedPreferencesVehicleSummaryStore(context).load())

        store.clear()
        assertNull(SharedPreferencesVehicleSummaryStore(context).load())
    }

    @Test
    fun expiredSignInMark_isKeptAcrossAppRuns_andLeftAloneByClear() {
        val store = SharedPreferencesVehicleSummaryStore(context)
        assertNull(store.loadExpiredSignIn())

        store.save(summary)
        store.saveExpiredSignIn("0123456789abcdef")
        assertEquals("0123456789abcdef", SharedPreferencesVehicleSummaryStore(context).loadExpiredSignIn())

        // The summary goes when another car is chosen; the sign-in is still the one refused.
        store.clear()
        assertEquals("0123456789abcdef", SharedPreferencesVehicleSummaryStore(context).loadExpiredSignIn())

        store.saveExpiredSignIn(null)
        assertNull(SharedPreferencesVehicleSummaryStore(context).loadExpiredSignIn())
    }

    @Test
    fun summaryJson_roundTrips_andIgnoresGarbage() {
        assertEquals(summary, VehicleSummary.fromJson(summary.toJson()))
        assertNull(VehicleSummary.fromJson("{"))
        assertNull(VehicleSummary.fromJson("{}"))
        // An unknown lock state from a future version reads as unknown, not as a crash.
        val odd = summary.toJson().replace("UNLOCKED", "HALF_LOCKED")
        assertEquals(LockState.UNKNOWN, VehicleSummary.fromJson(odd)?.lockState)
    }

    @Test
    fun openDoorFlag_isStored_andASummarySavedWithoutItReadsAsShut() {
        val open = summary.copy(lockState = LockState.LOCKED, hasOpenClosure = true)
        assertEquals(open, VehicleSummary.fromJson(open.toJson()))
        // Written by a version that did not know the flag.
        val legacy = org.json.JSONObject(open.toJson()).apply { remove("hasOpenClosure") }.toString()
        assertEquals(false, VehicleSummary.fromJson(legacy)?.hasOpenClosure)
        assertEquals(LockState.LOCKED, VehicleSummary.fromJson(legacy)?.lockState)
    }
}
