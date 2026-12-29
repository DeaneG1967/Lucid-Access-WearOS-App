package com.droid.lucidgravitywatch.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Shader
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.droid.lucidgravitywatch.model.BatteryPreconStatus
import com.droid.lucidgravitywatch.model.ChargeState
import com.droid.lucidgravitywatch.model.DefrostState
import com.droid.lucidgravitywatch.model.DoorState
import com.droid.lucidgravitywatch.model.GravityVehicleSnapshot
import com.droid.lucidgravitywatch.model.HvacPower
import com.droid.lucidgravitywatch.model.LockState
import com.droid.lucidgravitywatch.model.PowerState
import com.droid.lucidgravitywatch.model.SeatClimateMode
import com.droid.lucidgravitywatch.model.SteeringWheelHeaterLevel
import com.droid.lucidgravitywatch.model.VehicleModel
import com.droid.lucidgravitywatch.model.WalkawayState
import com.droid.lucidgravitywatch.theme.LucidGravityWatchTheme
import com.droid.lucidgravitywatch.viewmodel.GravityWatchUiState
import com.droid.lucidgravitywatch.viewmodel.WatchPage
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Draws the pictures used in the README: the app's real screens, fed with a made-up car, on a
 * 450 x 450 round display. Skipped unless LUCID_SCREENSHOT_DIR names the folder to write to:
 *
 *   LUCID_SCREENSHOT_DIR=$PWD/docs/screenshots ./gradlew testDebugUnitTest --rerun \
 *       --tests '*ReadmeScreenshots*'
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w225dp-h225dp-small-notlong-round-watch-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReadmeScreenshots {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private val outputDir: File? = System.getenv("LUCID_SCREENSHOT_DIR")?.takeIf { it.isNotBlank() }?.let(::File)

    private val gravity = GravityVehicleSnapshot(
        vehicleId = "veh-gravity-gt",
        vin = "50EA1GBA7RA000888",
        nickname = "Gravity GT",
        model = VehicleModel.GRAVITY,
        variantName = "Grand Touring",
        paintColorName = "Aurora Green",
        powerState = PowerState.CLOUD_1,
        lockState = LockState.LOCKED,
        walkawayState = WalkawayState.ACTIVE,
        frunkState = DoorState.CLOSED,
        rearTrunkState = DoorState.CLOSED,
        chargePortState = DoorState.CLOSED,
        frontLeftDoor = DoorState.CLOSED,
        frontRightDoor = DoorState.CLOSED,
        rearLeftDoor = DoorState.CLOSED,
        rearRightDoor = DoorState.CLOSED,
        batteryPercent = 72.0,
        remainingRangeKm = 498.0,
        batteryKwh = 86.4,
        batteryCapacityKwh = 120.0,
        batteryPreconStatus = BatteryPreconStatus.OFF,
        chargeState = ChargeState.NOT_CONNECTED,
        chargeLimitPercent = 80,
        chargeRateKw = 0.0,
        chargeRateMph = 0.0,
        sessionMinutesRemaining = 0,
        interiorTempCelsius = 21.0,
        exteriorTempCelsius = 16.0,
        targetTempCelsius = 21.0,
        hvacPower = HvacPower.OFF,
        defrostState = DefrostState.OFF,
        maxAcEnabled = false,
        driverSeatHeatMode = SeatClimateMode.OFF,
        driverSeatVentMode = SeatClimateMode.OFF,
        passengerSeatHeatMode = SeatClimateMode.OFF,
        steeringHeaterLevel = SteeringWheelHeaterLevel.OFF,
        odometerKm = 12_345.0,
        softwareVersion = "2.5.12",
        lastUpdatedMs = System.currentTimeMillis()
    )

    private val charging = gravity.copy(
        chargePortState = DoorState.OPEN,
        chargeState = ChargeState.CHARGING,
        powerState = PowerState.LIVE_CHARGE,
        chargeRateKw = 19.2,
        chargeRateMph = 58.0,
        sessionMinutesRemaining = 42,
        sessionAcCurrentLimitAmps = 48
    )

    private val air = gravity.copy(
        vehicleId = "veh-air",
        vin = "50EA1GBA5NA005210",
        nickname = "Air Touring",
        model = VehicleModel.AIR,
        variantName = "Touring"
    )

    private fun state(page: WatchPage, vehicle: GravityVehicleSnapshot = gravity) = GravityWatchUiState(
        isAuthenticated = true,
        hasFreshTelemetry = true,
        isInteractive = true,
        vehicles = listOf(vehicle),
        selectedVehicleId = vehicle.vehicleId,
        currentPage = page
    )

    @Test
    fun drawReadmeScreenshots() = render("")

    @Test
    @Config(qualifiers = "es-w192dp-h192dp-small-notlong-round-watch-xhdpi")
    fun spanishSmallWatch() = render("es-")

    @Test
    @Config(qualifiers = "fr-w192dp-h192dp-small-notlong-round-watch-xhdpi")
    fun frSmallWatch() = render("fr-")

    @Test
    @Config(qualifiers = "de-w192dp-h192dp-small-notlong-round-watch-xhdpi")
    fun deSmallWatch() = render("de-")

    private fun render(prefix: String) {
        assumeTrue("LUCID_SCREENSHOT_DIR is not set", outputDir != null)
        val dir = outputDir!!.apply { mkdirs() }
        val uiState = mutableStateOf(state(WatchPage.HOME))
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(uiState = uiState.value, onSelectRegion = {}, onLogin = { _, _, _ -> })
            }
        }

        fun shot(name: String, next: GravityWatchUiState? = null, prepare: () -> Unit = {}) {
            if (next != null) uiState.value = next
            composeTestRule.waitForIdle()
            prepare()
            composeTestRule.waitForIdle()
            if (prefix.isEmpty() || name in setOf("confirm-unlock", "settings", "climate")) {
                save(File(dir, "$prefix$name.png"))
            }
        }

        shot("home")
        shot("confirm-unlock") { composeTestRule.onNodeWithTag("primary_lock_toggle_button").performClick() }
        composeTestRule.onNodeWithTag("confirmation_cancel_button").performClick()
        shot("unknown-closures", state(WatchPage.HOME, gravity.copy(
            lockState = LockState.UNKNOWN, frunkState = DoorState.UNKNOWN, rearTrunkState = DoorState.UNKNOWN
        )))
        shot("wake-settling", state(WatchPage.HOME).copy(isWakeSettling = true))
        shot("missing-battery", state(WatchPage.CHARGING, gravity.copy(
            hasBatteryReading = false, hasChargeLimit = false
        )))
        shot("restore-retry", GravityWatchUiState(restoreUnavailable = true))
        shot("home-charging", state(WatchPage.HOME, charging))
        shot("multi-charging", state(WatchPage.HOME, charging).copy(vehicles = listOf(charging, air)))
        shot("charging", state(WatchPage.CHARGING, charging))
        shot(
            "home-asleep",
            state(WatchPage.HOME, gravity.copy(powerState = PowerState.SLEEP)).copy(wakeOnOpen = false)
        )
        val warm = gravity.copy(
            hvacPower = HvacPower.PRECONDITION,
            driverSeatHeatMode = SeatClimateMode.LOW,
            steeringHeaterLevel = SteeringWheelHeaterLevel.LEVEL_1
        )
        shot("climate", state(WatchPage.CLIMATE, warm))
        shot("seat-heat", state(WatchPage.SEAT_HEAT, warm))
        shot("flonk", state(WatchPage.FLONK))
        shot("details", state(WatchPage.SETTINGS))
        shot("reports", state(WatchPage.SETTINGS, gravity.copy(
            lastUpdatedMs = System.currentTimeMillis() - 720_000L
        )).copy(readAtElapsedMs = android.os.SystemClock.elapsedRealtime())) {
            composeTestRule.onNodeWithTag("window_0").performScrollTo()
        }
        shot("positions", state(WatchPage.SETTINGS, gravity.copy(
            windowState = com.droid.lucidgravitywatch.model.WindowState.PARTIAL,
            windowPositions = listOf(1, 12, 5, 0).map { com.droid.lucidgravitywatch.model.WindowPosition.fromCode(it) }
        ))) { composeTestRule.onNodeWithTag("details_software").performScrollTo() }
        shot("settings") { composeTestRule.onNodeWithTag("settings_wake_on_open").performScrollTo() }
        shot("privacy", state(WatchPage.SETTINGS).copy(privateSurfaces = true)) {
            composeTestRule.onNodeWithTag("settings_sign_out").performScrollTo()
        }
        shot(
            "vehicle-picker",
            state(WatchPage.HOME).copy(vehicles = listOf(gravity, air), isSelectingVehicle = true)
        )
        shot("sign-in", GravityWatchUiState(isInteractive = true))
    }

    /** Draws the app's content into a PNG, cut to the round display it runs on. */
    private fun save(file: File) {
        val content: View = composeTestRule.activity.findViewById(android.R.id.content)
        val square = Bitmap.createBitmap(content.width, content.height, Bitmap.Config.ARGB_8888)
        composeTestRule.runOnUiThread { content.draw(Canvas(square)) }
        val size = minOf(square.width, square.height)
        val round = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = BitmapShader(square, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
        Canvas(round).drawCircle(size / 2f, size / 2f, size / 2f, paint)
        file.outputStream().use { round.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
