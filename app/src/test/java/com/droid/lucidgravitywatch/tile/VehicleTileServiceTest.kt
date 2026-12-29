package com.droid.lucidgravitywatch.tile

import android.app.Application
import android.app.KeyguardManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import com.droid.lucidgravitywatch.LucidServices
import com.droid.lucidgravitywatch.model.LockState
import com.droid.lucidgravitywatch.model.LucidRegion
import com.droid.lucidgravitywatch.model.LucidSession
import com.droid.lucidgravitywatch.network.LucidApiException
import com.droid.lucidgravitywatch.network.LucidGrpcTransport
import com.droid.lucidgravitywatch.repository.LucidCloudVehicleRepository
import com.droid.lucidgravitywatch.storage.FakeLockCanary
import com.droid.lucidgravitywatch.storage.InMemorySessionStore
import com.droid.lucidgravitywatch.storage.LockCanary
import com.droid.lucidgravitywatch.storage.ScreenLockCheck
import com.droid.lucidgravitywatch.summary.InMemoryVehicleSummaryStore
import com.droid.lucidgravitywatch.summary.VehicleSummary
import com.droid.lucidgravitywatch.summary.VehicleSummaryTracker
import com.google.common.util.concurrent.ListenableFuture
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class)
class VehicleTileServiceTest {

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

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val sessionStore = InMemorySessionStore()
    private val transport = UnreachableTransport()
    private val lockCanary = FakeLockCanary()

    @After
    fun tearDown() {
        LucidServices.setForTest(null)
    }

    private fun installServices(signedIn: Boolean) {
        val now = System.currentTimeMillis()
        val summary = VehicleSummary(
            vehicleId = "veh-1",
            nickname = "Gravity Dream",
            batteryPercent = 78,
            rangeKm = 540.0,
            lockState = LockState.LOCKED,
            isCharging = false,
            isPluggedIn = false,
            updatedAtMs = now,
            reportedAtMs = now
        )
        if (signedIn) {
            sessionStore.setSelectedVehicleId(summary.vehicleId)
            sessionStore.saveSession(
                LucidSession(
                    uid = "user-01",
                    idToken = "id-token",
                    refreshToken = "refresh-token",
                    gigyaJwt = "gigya",
                    expiryTimeSec = ((now / 1000L) + 3600L).toInt(),
                    userEmail = "driver@lucidmotors.com",
                    firstName = "Elena",
                    lastName = "Vance",
                    region = LucidRegion.US
                )
            )
        }
        val tracker = VehicleSummaryTracker(InMemoryVehicleSummaryStore().apply { save(summary) })
        LucidServices.setForTest(
            LucidServices(
                sessionStore = sessionStore,
                repository = LucidCloudVehicleRepository(transport, sessionStore, vehicleStateObserver = tracker),
                summaryTracker = tracker,
                lockCanary = lockCanary,
                screenLockCheck = ScreenLockCheck(
                    sessionStore,
                    isDeviceSecure = { LucidServices.isDeviceSecure(context) },
                    lockCanary = lockCanary
                )
            )
        )
    }

    private fun setWatchHasScreenLock(secure: Boolean) {
        shadowOf(context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).setIsDeviceSecure(secure)
    }

    /** Asks the service for its tile the way the system does, and waits for the answer. */
    private fun requestTile(): TileBuilders.Tile {
        val service = Robolectric.buildService(VehicleTileService::class.java).create().get()
        // Protected in TileService: the system reaches it through the service's binder.
        val onTileRequest = VehicleTileService::class.java
            .getDeclaredMethod("onTileRequest", RequestBuilders.TileRequest::class.java)
            .apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val future = onTileRequest.invoke(service, RequestBuilders.TileRequest.Builder().build())
            as ListenableFuture<TileBuilders.Tile>
        return future.get(10, TimeUnit.SECONDS)
    }

    @Test
    fun drawingTheTile_notesAMissingScreenLock_whileSignedIn() {
        installServices(signedIn = true)

        setWatchHasScreenLock(true)
        assertNotNull(requestTile())
        assertFalse(sessionStore.wasSeenWithoutScreenLock())

        // The lock is taken off the watch; the app is not opened, but the system redraws the tile.
        setWatchHasScreenLock(false)
        assertNotNull(requestTile())
        assertTrue(sessionStore.wasSeenWithoutScreenLock())

        // A PIN set afterwards changes nothing about that.
        setWatchHasScreenLock(true)
        assertNotNull(requestTile())
        assertTrue(sessionStore.wasSeenWithoutScreenLock())
        assertEquals(0, transport.calls)
    }

    @Test
    fun drawingTheTile_marksNothing_whenSignedOut() {
        installServices(signedIn = false)
        setWatchHasScreenLock(false)

        assertNotNull(requestTile())

        assertFalse(sessionStore.wasSeenWithoutScreenLock())
        assertEquals(0, transport.calls)
    }

    @Test
    fun drawingTheTile_notesABrokenLockCanary_onAWatchThatHasALockAgain() {
        installServices(signedIn = true)
        setWatchHasScreenLock(true)
        lockCanary.armed = true

        assertNotNull(requestTile())
        assertFalse(sessionStore.wasSeenWithoutScreenLock())
        assertTrue(lockCanary.armed)

        // The lock was taken off and a new PIN set between two draws of the tile.
        lockCanary.stateWhenArmed = LockCanary.State.BROKEN
        assertNotNull(requestTile())
        assertTrue(sessionStore.wasSeenWithoutScreenLock())
        assertFalse(lockCanary.armed)
    }
}
