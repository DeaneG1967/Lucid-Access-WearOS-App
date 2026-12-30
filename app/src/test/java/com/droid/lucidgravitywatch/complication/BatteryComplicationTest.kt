package com.droid.lucidgravitywatch.complication

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.NoDataComplicationData
import androidx.wear.watchface.complications.data.RangedValueComplicationData
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import com.droid.lucidgravitywatch.LucidServices
import com.droid.lucidgravitywatch.model.LockState
import com.droid.lucidgravitywatch.model.LucidRegion
import com.droid.lucidgravitywatch.model.LucidSession
import com.droid.lucidgravitywatch.network.LucidApiException
import com.droid.lucidgravitywatch.network.LucidGrpcTransport
import com.droid.lucidgravitywatch.repository.LucidCloudVehicleRepository
import com.droid.lucidgravitywatch.storage.InMemorySessionStore
import com.droid.lucidgravitywatch.summary.InMemoryVehicleSummaryStore
import com.droid.lucidgravitywatch.summary.VehicleSummary
import com.droid.lucidgravitywatch.summary.VehicleSummaryTracker
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class)
class BatteryComplicationTest {

    private val summary = VehicleSummary(
        vehicleId = "veh-1",
        nickname = "Gravity Dream",
        batteryPercent = 78,
        rangeKm = 540.0,
        lockState = LockState.LOCKED,
        isCharging = true,
        isPluggedIn = true,
        updatedAtMs = System.currentTimeMillis(),
        reportedAtMs = System.currentTimeMillis()
    )

    @After
    fun tearDown() {
        LucidServices.setForTest(null)
    }

    @Test
    fun rangedValue_showsTheBatteryLevelAsAGauge() {
        val data = BatteryComplication.dataFor(summary, ComplicationType.RANGED_VALUE, icon = null, tapAction = null)

        data as RangedValueComplicationData
        assertEquals(78f, data.value, 0f)
        assertEquals(0f, data.min, 0f)
        assertEquals(100f, data.max, 0f)
    }

    @Test
    fun shortText_showsTheBatteryLevel_orDashesWithoutData() {
        assertTrue(
            BatteryComplication.dataFor(summary, ComplicationType.SHORT_TEXT, null, null) is ShortTextComplicationData
        )
        assertTrue(
            BatteryComplication.dataFor(null, ComplicationType.SHORT_TEXT, null, null) is ShortTextComplicationData
        )
        assertTrue(
            BatteryComplication.dataFor(null, ComplicationType.RANGED_VALUE, null, null) is NoDataComplicationData
        )
        // Types the manifest does not offer get nothing.
        assertNull(BatteryComplication.dataFor(summary, ComplicationType.LONG_TEXT, null, null))
    }

    @Test
    fun description_saysWhatAScreenReaderNeeds() {
        assertEquals("Car battery 78 percent, charging, locked", BatteryComplication.description(summary))
        assertEquals(
            "Car battery 40 percent, unlocked",
            BatteryComplication.description(
                summary.copy(batteryPercent = 40, isCharging = false, lockState = LockState.UNLOCKED)
            )
        )
        assertEquals("Car battery unknown. Open Lucid Access.", BatteryComplication.description(null))
    }

    /** A transport that must not be reached: the stored summary is fresh. */
    private class UnreachableTransport : LucidGrpcTransport {
        var calls = 0
        override suspend fun unaryCall(
            region: LucidRegion,
            serviceMethod: String,
            requestProtobuf: ByteArray,
            bearerToken: String?,
            extraHeaders: Map<String, String>
        ): ByteArray {
            calls++
            throw LucidApiException(14, "unavailable")
        }
    }

    private fun installServices(signedIn: Boolean, stored: VehicleSummary?): UnreachableTransport {
        val sessionStore = InMemorySessionStore()
        if (signedIn) {
            sessionStore.setSelectedVehicleId(stored?.vehicleId)
            sessionStore.saveSession(
                LucidSession(
                    uid = "user-01",
                    idToken = "id-token",
                    refreshToken = "refresh-token",
                    gigyaJwt = "gigya",
                    expiryTimeSec = ((System.currentTimeMillis() / 1000L) + 3600L).toInt(),
                    userEmail = "driver@lucidmotors.com",
                    firstName = "Elena",
                    lastName = "Vance",
                    region = LucidRegion.US
                )
            )
        }
        val summaryStore = InMemoryVehicleSummaryStore().apply { stored?.let(::save) }
        val tracker = VehicleSummaryTracker(summaryStore)
        val transport = UnreachableTransport()
        LucidServices.setForTest(
            LucidServices(
                sessionStore = sessionStore,
                repository = LucidCloudVehicleRepository(transport, sessionStore, vehicleStateObserver = tracker),
                summaryTracker = tracker
            )
        )
        return transport
    }

    @Test
    fun service_answersFromTheStoredSummary_withoutContactingLucid() {
        val transport = installServices(signedIn = true, stored = summary)
        val service = Robolectric.buildService(BatteryComplicationService::class.java).create().get()

        val data = runBlocking {
            service.onComplicationRequest(ComplicationRequest(1, ComplicationType.RANGED_VALUE, false))
        }

        assertEquals(78f, (data as RangedValueComplicationData).value, 0f)
        assertEquals(0, transport.calls)
        assertTrue(data.tapAction != null)
    }

    @Test
    fun service_showsNoData_whenSignedOut() {
        val transport = installServices(signedIn = false, stored = null)
        val service = Robolectric.buildService(BatteryComplicationService::class.java).create().get()

        val data = runBlocking {
            service.onComplicationRequest(ComplicationRequest(1, ComplicationType.RANGED_VALUE, false))
        }

        assertTrue(data is NoDataComplicationData)
        assertEquals(0, transport.calls)
    }

    @Test
    fun service_offersAPreviewForBothTypes() {
        installServices(signedIn = false, stored = null)
        val service = Robolectric.buildService(BatteryComplicationService::class.java).create().get()

        assertTrue(service.getPreviewData(ComplicationType.RANGED_VALUE) is RangedValueComplicationData)
        assertTrue(service.getPreviewData(ComplicationType.SHORT_TEXT) is ShortTextComplicationData)
    }

    @Test
    fun freshCacheCannotExtendTheCarReadingLifetime() {
        val now = 9_000_000L
        for (age in listOf(-1L, 0L, 3_599_999L, 3_600_000L, now)) {
            val cached = summary.copy(updatedAtMs = now, reportedAtMs = now - age)
            assertEquals(age in 0L..3_599_999L, BatteryComplication.isCurrent(cached, now))
        }
        for (type in listOf(ComplicationType.RANGED_VALUE, ComplicationType.SHORT_TEXT)) {
            val data = BatteryComplication.dataFor(summary, type, null, null)!!
            assertEquals(summary.reportedAtMs + 3_600_000L, data.validTimeRange.endDateTimeMillis.toEpochMilli())
        }
    }

    @Test
    fun service_notesAMissingScreenLock_whileSignedIn_andNotWhenSignedOut() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val keyguard = org.robolectric.Shadows.shadowOf(
            context.getSystemService(android.content.Context.KEYGUARD_SERVICE) as android.app.KeyguardManager
        )
        fun request(signedIn: Boolean): com.droid.lucidgravitywatch.storage.SessionStore {
            installServices(signedIn = signedIn, stored = summary.takeIf { signedIn })
            val installed = LucidServices.get(context)
            // As the app builds it: the check looks at the watch's own screen lock.
            LucidServices.setForTest(
                LucidServices(
                    sessionStore = installed.sessionStore,
                    repository = installed.repository,
                    summaryTracker = installed.summaryTracker,
                    screenLockCheck = com.droid.lucidgravitywatch.storage.ScreenLockCheck(
                        installed.sessionStore,
                        isDeviceSecure = { LucidServices.isDeviceSecure(context) }
                    )
                )
            )
            val service = Robolectric.buildService(BatteryComplicationService::class.java).create().get()
            runBlocking {
                service.onComplicationRequest(ComplicationRequest(1, ComplicationType.RANGED_VALUE, false))
            }
            return installed.sessionStore
        }

        keyguard.setIsDeviceSecure(true)
        assertFalse(request(signedIn = true).wasSeenWithoutScreenLock())

        // The lock is taken off the watch; the app is not opened, but the watch face asks again.
        keyguard.setIsDeviceSecure(false)
        assertTrue(request(signedIn = true).wasSeenWithoutScreenLock())
        assertFalse(request(signedIn = false).wasSeenWithoutScreenLock())
    }
}
