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
}
