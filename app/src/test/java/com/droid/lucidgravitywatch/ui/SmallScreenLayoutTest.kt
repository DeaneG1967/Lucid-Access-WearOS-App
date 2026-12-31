package com.droid.lucidgravitywatch.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
import com.droid.lucidgravitywatch.viewmodel.CommandOutcome
import com.droid.lucidgravitywatch.viewmodel.CommandResult
import com.droid.lucidgravitywatch.viewmodel.GravityWatchUiState
import com.droid.lucidgravitywatch.viewmodel.WatchPage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * What fits on the smallest common watch (192 dp round, a Pixel Watch) and with large system
 * text. Drawn with real text measurement, because these tests are about room.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w192dp-h192dp-small-notlong-round-watch-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SmallScreenLayoutTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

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
        vin = "50EA1GBA7RA000002",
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

    private fun show(state: GravityWatchUiState, fontScale: Float = 1f) {
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(LocalDensity.current.density, fontScale)
            ) {
                LucidGravityWatchTheme {
                    GravityWatchScreen(uiState = state, onSelectRegion = {}, onLogin = { _, _, _ -> })
                }
            }
        }
        composeTestRule.waitForIdle()
    }

    /** True when the text with [tag] is cut: more lines than allowed, or wider than its box. */
    private fun isCut(tag: String): Boolean {
        val results = mutableListOf<TextLayoutResult>()
        composeTestRule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult].action!!(results)
        return results.single().hasVisualOverflow
    }

    /** True when the text shown as [text] is cut or wrapped. */
    private fun isCutOrWrapped(text: String): Boolean {
        val results = mutableListOf<TextLayoutResult>()
        composeTestRule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult].action!!(results)
        return results.single().let { it.hasVisualOverflow || it.lineCount > 1 }
    }

    @Test
    fun details_aRecentCommandShowsItsWholeOutcome() {
        show(
            state(WatchPage.SETTINGS).copy(
                recentCommands = listOf(
                    CommandOutcome("Opening Rear Trunk", CommandResult.UNCONFIRMED),
                    CommandOutcome("Honking Horn", CommandResult.FAILED)
                )
            )
        )

        // The outcome is what the row is for: it used to be cut down to an ellipsis.
        assertFalse(isCutOrWrapped("Unconfirmed"))
        assertFalse(isCutOrWrapped("Opening Rear Trunk"))
        // Too long for one line, so the outcome is under the label; a short row stays one line.
        val long = composeTestRule.onNodeWithTag("command_0").getUnclippedBoundsInRoot()
        val short = composeTestRule.onNodeWithTag("command_1").getUnclippedBoundsInRoot()
        assertTrue(long.bottom - long.top > short.bottom - short.top)
    }

    @Test
    @Config(qualifiers = "+de")
    fun details_aRecentCommandShowsItsWholeOutcome_inGerman() {
        show(
            state(WatchPage.SETTINGS).copy(
                recentCommands = listOf(CommandOutcome("Closing Rear Trunk", CommandResult.UNCONFIRMED))
            )
        )

        val results = mutableListOf<TextLayoutResult>()
        composeTestRule.onAllNodes(hasAnyAncestor(hasTestTag("command_0")), useUnmergedTree = true)
            .fetchSemanticsNodes().forEach { node ->
                node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
            }
        assertTrue("label and outcome", results.size == 2)
        assertTrue(results.none { it.hasVisualOverflow })
    }

    @Test
    @Config(qualifiers = "+es")
    fun noCarScreen_theTwoButtonsAreWhole_inSpanish() {
        show(GravityWatchUiState(isAuthenticated = true, errorMessage = "No internet"))

        assertFalse(isCutOrWrapped("Actualizar"))
        assertFalse(isCutOrWrapped("Cerrar sesión"))
    }

    @Test
    fun home_aTwoLineErrorStaysAboveTheButtons() {
        show(state(WatchPage.HOME).copy(errorMessage = "Lucid Cloud is busy. Try again in a moment."))

        val text = composeTestRule.onNodeWithTag("vehicle_status_text").getUnclippedBoundsInRoot()
        val button = composeTestRule.onNodeWithTag("primary_lock_toggle_button").getUnclippedBoundsInRoot()
        assertFalse("the error is cut", isCut("vehicle_status_text"))
        assertTrue("error ends at ${text.bottom}, the buttons start at ${button.top}", text.bottom <= button.top)
    }

    @Test
    fun home_aTwoLineErrorStaysAboveTheButtons_withLargeText() {
        show(state(WatchPage.HOME).copy(errorMessage = "Lucid Cloud is busy. Try again in a moment."), fontScale = 1.24f)

        val text = composeTestRule.onNodeWithTag("vehicle_status_text").getUnclippedBoundsInRoot()
        val button = composeTestRule.onNodeWithTag("primary_lock_toggle_button").getUnclippedBoundsInRoot()
        assertFalse("the error is cut", isCut("vehicle_status_text"))
        assertTrue("error ends at ${text.bottom}, the buttons start at ${button.top}", text.bottom <= button.top)
    }

    @Test
    fun home_theWakeInstructionIsWhole_withLargeText() {
        show(
            state(WatchPage.HOME, gravity.copy(powerState = PowerState.SLEEP)).copy(wakeOnOpen = false),
            fontScale = 1.24f
        )

        composeTestRule.onNodeWithText("Car asleep · tap to wake").assertIsDisplayed()
        assertFalse(isCut("vehicle_status_text"))
    }

    @Test
    fun home_theSilentCarWakeLineIsWhole_withLargeText() {
        show(state(WatchPage.HOME).copy(isReportOld = true, wakeOnOpen = false), fontScale = 1.24f)

        composeTestRule.onNodeWithTag("vehicle_status_text").assertTextEquals("No recent report · tap to wake")
        val text = composeTestRule.onNodeWithTag("vehicle_status_text").getUnclippedBoundsInRoot()
        val button = composeTestRule.onNodeWithTag("primary_lock_toggle_button").getUnclippedBoundsInRoot()
        assertFalse("the line is cut", isCut("vehicle_status_text"))
        assertTrue("line ends at ${text.bottom}, the buttons start at ${button.top}", text.bottom <= button.top)
    }

    @Test
    fun home_theSilentCarWakeLineIsWhole_withADoorOpen() {
        val doorsOpen = gravity.copy(frontLeftDoor = DoorState.OPEN, rearRightDoor = DoorState.AJAR)
        for (scale in listOf(1f, 1.24f)) {
            composeTestRule.activityRule.scenario.recreate()
            show(state(WatchPage.HOME, doorsOpen).copy(isReportOld = true, wakeOnOpen = false), fontScale = scale)

            val text = composeTestRule.onNodeWithTag("vehicle_status_text").getUnclippedBoundsInRoot()
            val button = composeTestRule.onNodeWithTag("primary_lock_toggle_button").getUnclippedBoundsInRoot()
            assertFalse("the line is cut at text size $scale", isCut("vehicle_status_text"))
            assertTrue(
                "at text size $scale the line ends at ${text.bottom}, the buttons start at ${button.top}",
                text.bottom <= button.top
            )
        }
    }

    @Test
    fun climate_theTargetIsNeverCutToAnotherNumber() {
        show(state(WatchPage.CLIMATE), fontScale = 1.24f)

        // No room for "70°F" here: the unit letter goes, the number stays whole.
        composeTestRule.onNodeWithTag("climate_target_value", useUnmergedTree = true).assertTextEquals("70°")
        assertFalse(isCut("climate_target_value"))
    }

    @Test
    fun climate_aHalfDegreeTargetIsWhole() {
        show(
            state(WatchPage.CLIMATE, gravity.copy(targetTempCelsius = 21.5)).copy(useFahrenheit = false),
            fontScale = 1.24f
        )

        composeTestRule.onNodeWithTag("climate_target_value", useUnmergedTree = true).assertTextEquals("21.5°")
        assertFalse(isCut("climate_target_value"))
    }

    /** The four corners of the node with [tag] are on a round screen of this size. */
    private fun isOnRoundScreen(tag: String): Boolean {
        val box = composeTestRule.onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot()
        val radius = 96f
        return listOf(box.left, box.right).all { x ->
            listOf(box.top, box.bottom).all { y ->
                val dx = x.value - radius
                val dy = y.value - radius
                dx * dx + dy * dy <= radius * radius
            }
        }
    }

    @Test
    fun home_theDemoMarkIsWhole_aboveTheChargeLevel_andMovesNothing() {
        // The fullest the top of the home screen gets: large text and a two-line error.
        val shown = androidx.compose.runtime.mutableStateOf(
            state(WatchPage.HOME).copy(errorMessage = "Lucid Cloud is busy. Try again in a moment.")
        )
        composeTestRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.24f)) {
                LucidGravityWatchTheme {
                    GravityWatchScreen(uiState = shown.value, onSelectRegion = {}, onLogin = { _, _, _ -> })
                }
            }
        }
        composeTestRule.waitForIdle()
        val levelWithout = composeTestRule.onNodeWithTag("charge_level_text", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val lockWithout = composeTestRule.onNodeWithTag("primary_lock_toggle_button").getUnclippedBoundsInRoot()
        composeTestRule.onNodeWithTag("demo_marker").assertDoesNotExist()

        shown.value = shown.value.copy(isDemoSession = true)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("demo_marker").assertIsDisplayed()
        assertFalse("the mark is cut", isCut("demo_marker"))
        assertTrue("the mark is off the round screen", isOnRoundScreen("demo_marker"))
        val mark = composeTestRule.onNodeWithTag("demo_marker").getUnclippedBoundsInRoot()
        val battery = composeTestRule.onNodeWithTag("battery_status_icon", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("mark ends at ${mark.bottom}, the battery starts at ${battery.top}", mark.bottom <= battery.top)
        // Nothing else has moved for it, and the two-line error still fits under it.
        val level = composeTestRule.onNodeWithTag("charge_level_text", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val lock = composeTestRule.onNodeWithTag("primary_lock_toggle_button").getUnclippedBoundsInRoot()
        assertTrue(level.top == levelWithout.top && lock.top == lockWithout.top)
        val text = composeTestRule.onNodeWithTag("vehicle_status_text").getUnclippedBoundsInRoot()
        assertFalse("the error is cut", isCut("vehicle_status_text"))
        assertTrue(text.bottom <= lock.top)
    }

    @Test
    @Config(qualifiers = "+fr")
    fun home_theDemoMarkIsWhole_inFrench() {
        show(state(WatchPage.HOME).copy(isDemoSession = true))

        composeTestRule.onNodeWithTag("demo_marker").assertTextEquals("DÉMO")
        assertFalse(isCut("demo_marker"))
        assertTrue(isOnRoundScreen("demo_marker"))
    }

    private val allDoorsOpen = gravity.copy(
        frontLeftDoor = DoorState.OPEN,
        frontRightDoor = DoorState.OPEN,
        rearLeftDoor = DoorState.OPEN,
        rearRightDoor = DoorState.OPEN
    )

    @Test
    @Config(qualifiers = "+fr")
    fun home_fourOpenDoorsAreAllNamed_inFrench() {
        // The longest the line gets: every door, in the language with the longest word for it.
        show(state(WatchPage.HOME, allDoorsOpen))

        composeTestRule.onNodeWithTag("vehicle_status_text").assertTextEquals("Ouvertes : FL FR RL RR")
        assertFalse("a door is cut off", isCut("vehicle_status_text"))
        val text = composeTestRule.onNodeWithTag("vehicle_status_text").getUnclippedBoundsInRoot()
        val button = composeTestRule.onNodeWithTag("primary_lock_toggle_button").getUnclippedBoundsInRoot()
        assertTrue("the line ends at ${text.bottom}, the buttons start at ${button.top}", text.bottom <= button.top)
        assertTrue("the line is off the round screen", isOnRoundScreen("vehicle_status_text"))
    }

    @Test
    @Config(qualifiers = "+fr")
    fun home_fourOpenDoorsAreAllNamed_nextToTheCarSwitch_withLargeText() {
        // An account with two cars has the switch button to the left of the line.
        show(
            state(WatchPage.HOME, allDoorsOpen).copy(vehicles = listOf(allDoorsOpen, air)),
            fontScale = 1.24f
        )

        composeTestRule.onNodeWithTag("swap_vehicle_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("vehicle_status_text").assertTextEquals("Ouvertes : FL FR RL RR")
        assertFalse("a door is cut off", isCut("vehicle_status_text"))
        val text = composeTestRule.onNodeWithTag("vehicle_status_text").getUnclippedBoundsInRoot()
        val button = composeTestRule.onNodeWithTag("primary_lock_toggle_button").getUnclippedBoundsInRoot()
        assertTrue("the line ends at ${text.bottom}, the buttons start at ${button.top}", text.bottom <= button.top)
    }

    @Test
    @Config(qualifiers = "+fr")
    fun home_sleepingCarWithFourOpenDoors_namesThemAboveTheWakeLine_withLargeText() {
        // Two lines where there is one otherwise, next to the car switch, on the smallest screen.
        val asleep = allDoorsOpen.copy(powerState = PowerState.SLEEP)
        show(
            state(WatchPage.HOME, asleep).copy(vehicles = listOf(asleep, air), wakeOnOpen = false),
            fontScale = 1.24f
        )

        composeTestRule.onNodeWithTag("swap_vehicle_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("vehicle_status_text")
            .assertTextEquals("Ouvertes : FL FR RL RR\nVéhicule en veille · réveiller")
        assertFalse("a door or the wake line is cut off", isCut("vehicle_status_text"))
        val text = composeTestRule.onNodeWithTag("vehicle_status_text").getUnclippedBoundsInRoot()
        val button = composeTestRule.onNodeWithTag("primary_lock_toggle_button").getUnclippedBoundsInRoot()
        assertTrue("the lines end at ${text.bottom}, the buttons start at ${button.top}", text.bottom <= button.top)
        assertTrue("a line is off the round screen", linesAreOnRoundScreen("vehicle_status_text"))
        assertTrue("the car switch is off the round screen", isOnRoundScreen("swap_vehicle_button"))
    }

    @Test
    fun home_ambientPrompt_fitsOnSmallRoundScreen_withLargeText() {
        show(
            state(WatchPage.HOME).copy(isInteractive = false, isAmbient = true),
            fontScale = 1.24f
        )

        composeTestRule.onNodeWithTag("vehicle_status_text").assertTextEquals("Tap screen to wake app")
        assertFalse("the ambient prompt is cut off", isCut("vehicle_status_text"))
        val text = composeTestRule.onNodeWithTag("vehicle_status_text").getUnclippedBoundsInRoot()
        val button = composeTestRule.onNodeWithTag("primary_lock_toggle_button").getUnclippedBoundsInRoot()
        assertTrue("the lines end at ${text.bottom}, the buttons start at ${button.top}", text.bottom <= button.top)
        assertTrue("a line is off the round screen", linesAreOnRoundScreen("vehicle_status_text"))
    }

    @Test
    fun home_noRecentReportTapToWake_fitsOnSmallRoundScreen_withLargeText() {
        show(
            state(WatchPage.HOME).copy(isReportOld = true, hasLiveReports = false, isWakingVehicle = false),
            fontScale = 1.24f
        )

        composeTestRule.onNodeWithTag("vehicle_status_text").assertTextEquals("No recent report · tap to wake")
        assertFalse("the silent-report prompt is cut off", isCut("vehicle_status_text"))
        val text = composeTestRule.onNodeWithTag("vehicle_status_text").getUnclippedBoundsInRoot()
        val button = composeTestRule.onNodeWithTag("primary_lock_toggle_button").getUnclippedBoundsInRoot()
        assertTrue("the lines end at ${text.bottom}, the buttons start at ${button.top}", text.bottom <= button.top)
        assertTrue("a line is off the round screen", linesAreOnRoundScreen("vehicle_status_text"))
    }

    /**
     * Each line of the text with [tag] is on a round screen of this size, corner by corner. For a
     * centred text of two lines the box as a whole says too little: its corners belong to no line.
     */
    private fun linesAreOnRoundScreen(tag: String): Boolean {
        val node = composeTestRule.onNodeWithTag(tag, useUnmergedTree = true)
        val box = node.getUnclippedBoundsInRoot()
        val results = mutableListOf<TextLayoutResult>()
        node.fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(results)
        val layout = results.single()
        val pxPerDp = composeTestRule.density.density
        val radius = 96f
        return (0 until layout.lineCount).all { line ->
            listOf(layout.getLineLeft(line), layout.getLineRight(line)).all { x ->
                listOf(layout.getLineTop(line), layout.getLineBottom(line)).all { y ->
                    val dx = box.left.value + x / pxPerDp - radius
                    val dy = box.top.value + y / pxPerDp - radius
                    dx * dx + dy * dy <= radius * radius
                }
            }
        }
    }
}
