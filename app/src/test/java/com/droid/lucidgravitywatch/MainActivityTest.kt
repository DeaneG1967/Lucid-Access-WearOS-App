package com.droid.lucidgravitywatch

import android.app.Application
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.droid.lucidgravitywatch.model.LucidRegion
import com.droid.lucidgravitywatch.network.LucidGrpcTransport
import com.droid.lucidgravitywatch.repository.LucidCloudVehicleRepository
import com.droid.lucidgravitywatch.storage.InMemorySessionStore
import com.droid.lucidgravitywatch.summary.InMemoryVehicleSummaryStore
import com.droid.lucidgravitywatch.summary.VehicleSummaryTracker
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class)
class MainActivityTest {

    private class UnreachableTransport : LucidGrpcTransport {
        override suspend fun unaryCall(
            region: LucidRegion,
            serviceMethod: String,
            requestProtobuf: ByteArray,
            bearerToken: String?,
            extraHeaders: Map<String, String>
        ): ByteArray = throw java.io.IOException("no network in this test")
    }

    @Before
    fun setUp() {
        val sessionStore = InMemorySessionStore()
        val tracker = VehicleSummaryTracker(InMemoryVehicleSummaryStore())
        LucidServices.setForTest(
            LucidServices(
                sessionStore = sessionStore,
                repository = LucidCloudVehicleRepository(UnreachableTransport(), sessionStore, vehicleStateObserver = tracker),
                summaryTracker = tracker
            )
        )
    }

    @After
    fun tearDown() {
        LucidServices.setForTest(null)
    }

    private fun touch(flags: Int): MotionEvent {
        val now = SystemClock.uptimeMillis()
        val pointer = MotionEvent.PointerProperties().apply {
            id = 0
            toolType = MotionEvent.TOOL_TYPE_FINGER
        }
        val position = MotionEvent.PointerCoords().apply {
            x = 100f
            y = 100f
            pressure = 1f
            size = 1f
        }
        return MotionEvent.obtain(
            now, now, MotionEvent.ACTION_DOWN, 1, arrayOf(pointer), arrayOf(position),
            0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, flags
        )
    }

    @Test
    fun tapsThroughAnotherAppsWindow_areDropped() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val root = activity.window.decorView

        assertTrue(root.filterTouchesWhenObscured)
        // The system marks a touch that came through a window of another app drawn on top.
        assertFalse(root.onFilterTouchEventForSecurity(touch(MotionEvent.FLAG_WINDOW_IS_OBSCURED)))
        assertTrue(root.onFilterTouchEventForSecurity(touch(0)))
    }

    @Test
    fun focusChangeThatArrivesAfterTheAppWasStopped_doesNotStartPollingAgain() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val viewModel = androidx.lifecycle.ViewModelProvider(activity)[
            com.droid.lucidgravitywatch.viewmodel.GravityWatchViewModel::class.java
        ]
        controller.pause().stop()
        assertFalse(viewModel.uiState.value.isAmbient)

        // Android does not promise that the loss of focus is told before onStop.
        activity.onWindowFocusChanged(false)

        // "Ambient" is on screen but dimmed, and the app polls in that state: a stopped app
        // taken for it would go on asking Lucid every 30 seconds with nobody looking.
        assertFalse(viewModel.uiState.value.isAmbient)
        assertFalse(viewModel.uiState.value.isInteractive)
    }

    @Test
    fun appScreen_isGivenTheLockCanaryTheTileAndTheComplicationShare() {
        // A stored sign-in on a watch that has a lock, and a canary that says the lock was
        // taken off in between.
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        org.robolectric.Shadows.shadowOf(
            context.getSystemService(android.content.Context.KEYGUARD_SERVICE) as android.app.KeyguardManager
        ).setIsDeviceSecure(true)
        val sessionStore = InMemorySessionStore()
        sessionStore.saveSession(
            com.droid.lucidgravitywatch.model.LucidSession(
                uid = "user-01",
                idToken = "id-token",
                refreshToken = "refresh-token",
                gigyaJwt = "gigya",
                expiryTimeSec = Int.MAX_VALUE,
                userEmail = "driver@lucidmotors.com",
                firstName = "Elena",
                lastName = "Vance",
                region = LucidRegion.US
            )
        )
        val canary = com.droid.lucidgravitywatch.storage.FakeLockCanary(
            stateWhenArmed = com.droid.lucidgravitywatch.storage.LockCanary.State.BROKEN,
            armed = true
        )
        val tracker = VehicleSummaryTracker(InMemoryVehicleSummaryStore())
        LucidServices.setForTest(
            LucidServices(
                sessionStore = sessionStore,
                repository = LucidCloudVehicleRepository(UnreachableTransport(), sessionStore, vehicleStateObserver = tracker),
                summaryTracker = tracker,
                lockCanary = canary
            )
        )

        Robolectric.buildActivity(MainActivity::class.java).setup()
        // The stored sign-in is read on another thread; the screen goes on from there.
        // (The JVM's clock: the watch's clock stands still in a test.)
        val deadline = System.nanoTime() + 10_000_000_000L
        while (!sessionStore.wasSeenWithoutScreenLock() && System.nanoTime() < deadline) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }

        assertTrue(sessionStore.wasSeenWithoutScreenLock())
        assertFalse(canary.armed)
    }
}
