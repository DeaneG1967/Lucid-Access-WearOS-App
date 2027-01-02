package com.droid.lucidgravitywatch.ui

import android.app.Activity
import android.app.Application
import android.app.RemoteInput
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.droid.lucidgravitywatch.model.BatteryPreconStatus
import com.droid.lucidgravitywatch.model.ChargeState
import com.droid.lucidgravitywatch.model.DefrostState
import com.droid.lucidgravitywatch.model.DoorState
import com.droid.lucidgravitywatch.model.GravityVehicleSnapshot
import com.droid.lucidgravitywatch.model.ClimateSeat
import com.droid.lucidgravitywatch.model.HvacPower
import com.droid.lucidgravitywatch.model.LockState
import com.droid.lucidgravitywatch.model.LucidRegion
import com.droid.lucidgravitywatch.model.PowerState
import com.droid.lucidgravitywatch.model.SeatClimateKind
import com.droid.lucidgravitywatch.model.SeatClimateMode
import com.droid.lucidgravitywatch.model.SteeringWheelHeaterLevel
import com.droid.lucidgravitywatch.model.WindowState
import com.droid.lucidgravitywatch.model.VehicleModel
import com.droid.lucidgravitywatch.model.WalkawayState
import com.droid.lucidgravitywatch.theme.AuroraGreen
import com.droid.lucidgravitywatch.theme.CrimsonAlert
import com.droid.lucidgravitywatch.theme.CryoBlue
import com.droid.lucidgravitywatch.theme.LucidGravityWatchTheme
import com.droid.lucidgravitywatch.theme.LucidSilver
import com.droid.lucidgravitywatch.theme.ThermalAmber
import com.droid.lucidgravitywatch.viewmodel.GravityWatchUiState
import com.droid.lucidgravitywatch.viewmodel.WatchPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.junit.Assert.assertFalse
import com.droid.lucidgravitywatch.viewmodel.GravityWatchViewModel

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class)
class GravityWatchAppUiTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    // Simulates the system Wear keyboard returning text to the RemoteInput launcher.
    private fun enterRemoteInput(fieldTag: String, inputKey: String, text: String) {
        composeTestRule.onNodeWithTag(fieldTag).performClick()
        val shadowActivity = shadowOf(composeTestRule.activity)
        val started = shadowActivity.nextStartedActivityForResult
        val results = Intent()
        RemoteInput.addResultsToIntent(
            arrayOf(RemoteInput.Builder(inputKey).build()),
            results,
            Bundle().apply { putCharSequence(inputKey, text) }
        )
        shadowActivity.receiveResult(started.intent, Activity.RESULT_OK, results)
        composeTestRule.waitForIdle()
    }

    private val sampleGravity = GravityVehicleSnapshot(
        windowState = WindowState.CLOSED,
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
        batteryPercent = 84.0,
        remainingRangeKm = 580.0,
        batteryKwh = 100.8,
        batteryCapacityKwh = 120.0,
        batteryPreconStatus = BatteryPreconStatus.OFF,
        chargeState = ChargeState.CABLE_CONNECTED,
        chargeLimitPercent = 85,
        chargeRateKw = 19.2,
        chargeRateMph = 58.0,
        sessionMinutesRemaining = 18,
        interiorTempCelsius = 21.0,
        exteriorTempCelsius = 16.0,
        targetTempCelsius = 21.0,
        hvacPower = HvacPower.PRECONDITION,
        defrostState = DefrostState.OFF,
        maxAcEnabled = false,
        driverSeatHeatMode = SeatClimateMode.LOW,
        driverSeatVentMode = SeatClimateMode.OFF,
        passengerSeatHeatMode = SeatClimateMode.OFF,
        steeringHeaterLevel = SteeringWheelHeaterLevel.LEVEL_1,
        odometerKm = 3200.0,
        softwareVersion = "2.5.12",
        lastUpdatedMs = 1792113000000L
    )

    @Test
    fun loginView_submitsEmailPasswordAndRegion() {
        var submittedEmail = ""
        var submittedPassword = ""
        var submittedRegion = LucidRegion.US

        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = GravityWatchUiState(
                        isAuthenticated = false,
                        selectedRegion = LucidRegion.EU
                    ),
                    onSelectRegion = {},
                    onLogin = { email, pass, region ->
                        submittedEmail = email
                        submittedPassword = pass
                        submittedRegion = region
                    }
                )
            }
        }

        composeTestRule.onNodeWithText("LUCID ACCESS").assertIsDisplayed()
        // Step 1: "Lucid account email" entry box is displayed without password box underneath
        composeTestRule.onNodeWithTag("login_email_input").assertIsDisplayed()
        composeTestRule.onNodeWithTag("login_password_input").assertDoesNotExist()
        // Nobody signs in without having been told what the app is.
        composeTestRule.onNodeWithText(SIGN_IN_NOTICE).performScrollTo().assertIsDisplayed()

        enterRemoteInput("login_email_input", LOGIN_EMAIL_INPUT_KEY, "pilot@lucidmotors.com")

        // Step 2: "Lucid account email" entry box is replaced by "Lucid account password" entry box
        composeTestRule.onNodeWithTag("login_email_input").assertDoesNotExist()
        composeTestRule.onNodeWithTag("login_password_input").assertIsDisplayed()

        composeTestRule.onNodeWithText("pilot@lucidmotors.com").assertIsDisplayed()
        composeTestRule.onNodeWithTag("login_notice").performScrollTo().assertIsDisplayed()
        enterRemoteInput("login_password_input", LOGIN_PASSWORD_INPUT_KEY, "Gravity2026!")
        composeTestRule.onNodeWithText("Gravity2026!").assertDoesNotExist()

        assertEquals("pilot@lucidmotors.com", submittedEmail)
        assertEquals("Gravity2026!", submittedPassword)
        assertEquals(LucidRegion.EU, submittedRegion)
    }

    @Test
    fun simplifiedDashboard_showsChargeLevelClosuresAndDrilldownButtons() {
        var frunkClicked = false
        var lockClicked = false
        var trunkClicked = false
        val frunkTargets = mutableListOf<Boolean>()
        val lockTargets = mutableListOf<LockState>()
        val trunkTargets = mutableListOf<Boolean>()
        val openedPages = mutableListOf<WatchPage>()
        val currentVehicle = mutableStateOf(sampleGravity)

        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = GravityWatchUiState(
                        isAuthenticated = true,
                        hasFreshTelemetry = true,
                        vehicles = listOf(currentVehicle.value),
                        selectedVehicleId = currentVehicle.value.vehicleId
                    ),
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> },
                    onSetFrunkOpen = {
                        frunkClicked = true
                        frunkTargets += it
                    },
                    onSetLock = {
                        lockClicked = true
                        lockTargets += it
                        currentVehicle.value = currentVehicle.value.copy(lockState = LockState.UNLOCKED)
                    },
                    onSetRearTrunkOpen = {
                        trunkClicked = true
                        trunkTargets += it
                    },
                    onOpenPage = { openedPages += it }
                )
            }
        }

        // Verify charge level at top; sampleGravity has chargeRateKw = 19.2 (> 0.1kW) and sessionMinutesRemaining = 18
        composeTestRule.onNodeWithTag("charge_level_text").assertIsDisplayed()
        composeTestRule.onNodeWithText("84%").assertIsDisplayed()
        composeTestRule.onNodeWithTag("charging_bolt_icon").assertIsDisplayed()
        composeTestRule.onNodeWithText("19 kW · 18m left").assertIsDisplayed()

        // Charging power text on the main screen is display-only (not clickable to stop charging)
        composeTestRule.onNodeWithText("19 kW · 18m left").assertHasNoClickAction()
        composeTestRule.onNodeWithTag("confirmation_popup_overlay").assertDoesNotExist()

        // When charging power > -0.1 and sessionMinutesRemaining == 65535 -> appends " · -- left"
        currentVehicle.value = currentVehicle.value.copy(
            chargeState = ChargeState.CABLE_CONNECTED,
            chargeRateKw = 0.0,
            sessionMinutesRemaining = 65535
        )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("charging_bolt_icon").assertIsDisplayed()
        composeTestRule.onNodeWithText("0 kW · -- left").assertIsDisplayed()

        // When plugged in with charging power between -0.1kW and 0.1kW (and time != 65535) -> shows lightning bolt + "0 kW"
        currentVehicle.value = currentVehicle.value.copy(
            chargeState = ChargeState.CABLE_CONNECTED,
            chargeRateKw = 0.05,
            sessionMinutesRemaining = 18
        )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("charging_bolt_icon").assertIsDisplayed()
        composeTestRule.onNodeWithText("0 kW").assertIsDisplayed()

        // When API returns EVSE_NOT_READY (proto 25) -> treated same as CABLE_CONNECTED with red lightning bolt + "0 kW"
        assertEquals(ChargeState.EVSE_NOT_READY, ChargeState.fromProto(25))
        currentVehicle.value = currentVehicle.value.copy(
            chargeState = ChargeState.fromProto(25),
            chargeRateKw = 0.0
        )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("charging_bolt_icon").assertIsDisplayed()
        composeTestRule.onNodeWithText("0 kW").assertIsDisplayed()

        // When RangeXChange discharging (< -0.1kW) -> shows lightning bolt + "-9 kW (V2X)"
        currentVehicle.value = currentVehicle.value.copy(
            chargeState = ChargeState.DISCHARGING,
            chargeRateKw = -9.4
        )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("charging_bolt_icon").assertIsDisplayed()
        composeTestRule.onNodeWithText("-9 kW (V2X)").assertIsDisplayed()

        // When unplugged and charging power within [-0.1, 0.1] -> shows vehicle nickname
        currentVehicle.value = currentVehicle.value.copy(
            chargeState = ChargeState.NOT_CONNECTED,
            chargeRateKw = 0.0
        )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("charging_bolt_icon").assertDoesNotExist()
        composeTestRule.onNodeWithText("GRAVITY GT").assertIsDisplayed()

        composeTestRule.onNodeWithTag("swap_vehicle_button").assertDoesNotExist()

        // Verify Locked state initially shown on Door Lock/Unlock button
        composeTestRule.onNodeWithContentDescription("Doors Locked - Tap to Unlock").assertIsDisplayed()

        // 1. Frunk button requires confirmation ("Open Frunk?" when closed, "Close Frunk?" when open)
        composeTestRule.onNodeWithTag("overview_frunk_button").performClick()
        org.junit.Assert.assertFalse(frunkClicked)
        composeTestRule.onNodeWithText("Open Frunk?").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Cancel").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Confirm").assertIsDisplayed()
        composeTestRule.onNodeWithText("Cancel").assertDoesNotExist()
        composeTestRule.onNodeWithText("Confirm").assertDoesNotExist()
        // Cancel (X icon button) does not send command
        composeTestRule.onNodeWithTag("confirmation_cancel_button").performClick()
        org.junit.Assert.assertFalse(frunkClicked)
        // Confirm (Checkmark icon button) sends command
        composeTestRule.onNodeWithTag("overview_frunk_button").performClick()
        composeTestRule.mainClock.advanceTimeBy(600)
        composeTestRule.onNodeWithTag("confirmation_confirm_button").performClick()
        assertTrue(frunkClicked)
        assertEquals(listOf(true), frunkTargets)

        // When Frunk is open, pressing Frunk shows "Close Frunk?"
        currentVehicle.value = currentVehicle.value.copy(frunkState = DoorState.OPEN)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("overview_frunk_button").performClick()
        composeTestRule.onNodeWithText("Close Frunk?").assertIsDisplayed()
        composeTestRule.onNodeWithTag("confirmation_cancel_button").performClick()

        // 2. Unlocking asks first ("Unlock Doors?"); locking is a single tap
        composeTestRule.onNodeWithTag("primary_lock_toggle_button").performClick()
        org.junit.Assert.assertFalse(lockClicked)
        composeTestRule.onNodeWithText("Unlock Doors?").assertIsDisplayed()
        composeTestRule.mainClock.advanceTimeBy(600)
        composeTestRule.onNodeWithTag("confirmation_confirm_button").performClick()
        assertTrue(lockClicked)
        composeTestRule.onNodeWithContentDescription("Doors Unlocked - Tap to Lock").assertIsDisplayed()
        assertEquals(listOf(LockState.UNLOCKED), lockTargets)

        lockClicked = false
        composeTestRule.onNodeWithTag("primary_lock_toggle_button").performClick()
        assertTrue(lockClicked)
        assertEquals(listOf(LockState.UNLOCKED, LockState.LOCKED), lockTargets)
        composeTestRule.onNodeWithTag("confirmation_popup_overlay").assertDoesNotExist()

        // 3. Trunk button requires confirmation ("Open Trunk?" when closed, "Close Trunk?" when open)
        composeTestRule.onNodeWithTag("overview_trunk_button").performClick()
        org.junit.Assert.assertFalse(trunkClicked)
        composeTestRule.onNodeWithText("Open Trunk?").assertIsDisplayed()
        composeTestRule.mainClock.advanceTimeBy(600)
        composeTestRule.onNodeWithTag("confirmation_confirm_button").performClick()
        assertTrue(trunkClicked)

        currentVehicle.value = currentVehicle.value.copy(rearTrunkState = DoorState.OPEN)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("overview_trunk_button").performClick()
        composeTestRule.onNodeWithText("Close Trunk?").assertIsDisplayed()
        composeTestRule.onNodeWithTag("confirmation_cancel_button").performClick()
        assertEquals(listOf(true), trunkTargets)

        // The question on screen decides what is sent, even if the car's state changes under it:
        // "Close Trunk?" answered after the trunk has closed must never open it again.
        composeTestRule.onNodeWithTag("overview_trunk_button").performClick()
        composeTestRule.onNodeWithText("Close Trunk?").assertIsDisplayed()
        currentVehicle.value = currentVehicle.value.copy(rearTrunkState = DoorState.CLOSED)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Close Trunk?").assertIsDisplayed()
        composeTestRule.mainClock.advanceTimeBy(600)
        composeTestRule.onNodeWithTag("confirmation_confirm_button").performClick()
        assertEquals(listOf(true, false), trunkTargets)

        // 4. Horn and lights moved off the home screen; the bottom row opens the drill-down pages
        composeTestRule.onNodeWithTag("overview_horn_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("overview_lights_button").assertDoesNotExist()
        // Climate button displays interior temperature (21.0°C -> 70° in Fahrenheit mode)
        composeTestRule.onNodeWithText("70°").assertIsDisplayed()
        composeTestRule.onNodeWithTag("nav_charging_button").performClick()
        composeTestRule.onNodeWithTag("nav_climate_button").performClick()
        composeTestRule.onNodeWithTag("nav_flonk_button").performClick()
        assertEquals(listOf(WatchPage.CHARGING, WatchPage.CLIMATE, WatchPage.FLONK), openedPages)
    }

    @Test
    fun simplifiedDashboard_freezesControlsAndShowsReasonUntilCarAwakeAndStatusKnown() {
        var frunkClicked = false
        var hornClicked = false
        val openedPages = mutableListOf<WatchPage>()
        val uiState = mutableStateOf(
            GravityWatchUiState(
                isAuthenticated = true,
                hasFreshTelemetry = true,
                isWakingVehicle = true,
                vehicles = listOf(sampleGravity.copy(powerState = PowerState.SLEEP)),
                selectedVehicleId = sampleGravity.vehicleId
            )
        )
        val showFlonk = mutableStateOf(false)

        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = uiState.value.copy(
                        currentPage = if (showFlonk.value) WatchPage.FLONK else WatchPage.HOME
                    ),
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> },
                    onSetFrunkOpen = { frunkClicked = true },
                    onHonkHorn = { hornClicked = true },
                    onOpenPage = { openedPages += it }
                )
            }
        }

        composeTestRule.onNodeWithText("Waking car…").assertIsDisplayed()
        composeTestRule.onNodeWithTag("overview_frunk_button").performClick()
        composeTestRule.onNodeWithTag("confirmation_popup_overlay").assertDoesNotExist()
        // Bottom row of navigation buttons are also frozen until controlsEnabled is true
        composeTestRule.onNodeWithTag("nav_charging_button").performClick()
        composeTestRule.onNodeWithTag("nav_climate_button").performClick()
        composeTestRule.onNodeWithTag("nav_flonk_button").performClick()
        assertTrue(openedPages.isEmpty())
        // Drill-down pages freeze their controls the same way
        showFlonk.value = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("page_status_text").assertIsDisplayed()
        composeTestRule.onNodeWithTag("flonk_horn_button").performClick()
        org.junit.Assert.assertFalse(hornClicked)
        showFlonk.value = false

        // Car awake and status known -> controls work and the status line is replaced
        uiState.value = uiState.value.copy(
            isWakingVehicle = false,
            vehicles = listOf(sampleGravity)
        )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("vehicle_status_text").assertDoesNotExist()
        composeTestRule.onNodeWithTag("overview_frunk_button").performClick()
        composeTestRule.mainClock.advanceTimeBy(600)
        composeTestRule.onNodeWithTag("confirmation_confirm_button").performClick()
        assertTrue(frunkClicked)
        composeTestRule.onNodeWithTag("nav_charging_button").performClick()
        assertEquals(listOf(WatchPage.CHARGING), openedPages)
    }

    @Test
    fun vehicleSelector_shownWhenNoVehicleChosen_andSwapButtonOpensIt() {
        val secondCar = sampleGravity.copy(vehicleId = "veh-air-pe", nickname = "PE GT", vin = "50EA1GBA7RA000002")
        val uiState = mutableStateOf(
            GravityWatchUiState(
                isAuthenticated = true,
                hasFreshTelemetry = true,
                vehicles = listOf(sampleGravity, secondCar)
            )
        )
        var selectedId: String? = null
        var swapClicked = false

        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = uiState.value,
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> },
                    onSelectVehicle = { id ->
                        selectedId = id
                        uiState.value = uiState.value.copy(selectedVehicleId = id, isSelectingVehicle = false)
                    },
                    onOpenVehicleSelector = {
                        swapClicked = true
                        uiState.value = uiState.value.copy(isSelectingVehicle = true)
                    }
                )
            }
        }

        // No vehicle chosen yet -> selector lists both cars, no Cancel
        composeTestRule.onNodeWithTag("vehicle_selector").assertIsDisplayed()
        composeTestRule.onNodeWithText("VIN …000002", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("vehicle_selector_cancel").assertDoesNotExist()

        composeTestRule.onNodeWithTag("vehicle_option_veh-air-pe").performClick()
        assertEquals("veh-air-pe", selectedId)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("vehicle_selector").assertDoesNotExist()

        // Dashboard shows the swap button, which reopens the selector with a Cancel option
        composeTestRule.onNodeWithTag("swap_vehicle_button").performClick()
        assertTrue(swapClicked)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("vehicle_selector").assertIsDisplayed()
        composeTestRule.onNodeWithTag("vehicle_selector_cancel").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun simplifiedDashboard_showsYellowPollingDotOnlyWhilePollingInInteractiveState() {
        val isPollingState = mutableStateOf(true)

        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = GravityWatchUiState(
                        isAuthenticated = true,
                        isInteractive = true,
                        isPolling = isPollingState.value,
                        vehicles = listOf(sampleGravity),
                        selectedVehicleId = sampleGravity.vehicleId
                    ),
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> }
                )
            }
        }

        composeTestRule.onNodeWithTag("polling_indicator_dot").assertIsDisplayed()

        isPollingState.value = false
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("polling_indicator_dot").assertDoesNotExist()
    }

    private fun dashboardState(page: WatchPage, vehicle: GravityVehicleSnapshot = sampleGravity) =
        GravityWatchUiState(
            isAuthenticated = true,
            hasFreshTelemetry = true,
            vehicles = listOf(vehicle),
            selectedVehicleId = vehicle.vehicleId,
            currentPage = page
        )

    @Test
    fun changingCarClosesConfirmationButNewTelemetryForSameCarKeepsIt() {
        val car = mutableStateOf(sampleGravity)
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = dashboardState(WatchPage.HOME, car.value),
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> }
                )
            }
        }
        composeTestRule.onNodeWithTag("primary_lock_toggle_button").performClick()
        composeTestRule.onNodeWithText("Unlock Doors?").assertIsDisplayed()
        car.value = car.value.copy(batteryPercent = 44.0)
        composeTestRule.onNodeWithText("Unlock Doors?").assertIsDisplayed()
        car.value = car.value.copy(vehicleId = "another-car")
        composeTestRule.onNodeWithTag("confirmation_confirm_button").assertDoesNotExist()
    }

    @Test
    fun climatePage_showsTemperatures_togglesClimate_andSetsTargetOnlyOnConfirm() {
        var climateToggled = 0
        val targets = mutableListOf<Double>()
        val pages = mutableListOf<WatchPage>()

        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = dashboardState(WatchPage.CLIMATE),
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> },
                    onSetClimate = { climateToggled++ },
                    onSetTargetTemperature = { targets += it },
                    onOpenPage = { pages += it }
                )
            }
        }

        // 21 °C inside and target, shown in °F; climate is preconditioning
        composeTestRule.onNodeWithTag("climate_unit_toggle").assertIsDisplayed()
        composeTestRule.onNodeWithTag("climate_power_toggle").performClick()
        assertEquals(1, climateToggled)

        // Target editor: +/- only change the displayed value until confirm
        composeTestRule.onNodeWithTag("climate_target_row").performClick()
        composeTestRule.onNodeWithTag("target_temp_editor").assertIsDisplayed()
        composeTestRule.onNodeWithText("70°F").assertIsDisplayed()
        composeTestRule.onNodeWithTag("target_temp_increase").performClick()
        composeTestRule.onNodeWithTag("target_temp_increase").performClick()
        composeTestRule.onNodeWithText("72°F").assertIsDisplayed()
        assertTrue(targets.isEmpty())
        composeTestRule.mainClock.advanceTimeBy(600)
        composeTestRule.onNodeWithTag("target_temp_confirm").performClick()
        assertEquals(1, targets.size)
        assertEquals(22.22, targets.single(), 0.01)
        composeTestRule.onNodeWithTag("target_temp_editor").assertDoesNotExist()

        // Cancel discards the edit
        composeTestRule.onNodeWithTag("climate_target_row").performClick()
        composeTestRule.onNodeWithTag("target_temp_decrease").performClick()
        composeTestRule.onNodeWithTag("target_temp_cancel").performClick()
        assertEquals(1, targets.size)

        // Seat heat/cooling buttons sit further down the list and open the seat diagrams
        composeTestRule.onNodeWithTag("climate_page").performTouchInput { swipeUp() }
        composeTestRule.onNodeWithTag("climate_seat_heat_button").performScrollTo().performClick()
        assertEquals(listOf(WatchPage.SEAT_HEAT), pages)
        // sampleGravity has no ventilated seats
        composeTestRule.onNodeWithTag("climate_seat_cooling_button").assertDoesNotExist()
    }

    @Test
    fun climatePage_withTheBatteryNearlyEmpty_asksBeforeItStartsWhatDrawsOnIt_notBeforeItStopsIt() {
        // 4 % and no charger: half an hour of preconditioning can be the difference between a
        // car that drives to a charger and one that does not.
        val lowCar = sampleGravity.copy(
            batteryPercent = 4.0, chargeState = ChargeState.NOT_CONNECTED, hvacPower = HvacPower.OFF
        )
        val state = mutableStateOf(dashboardState(WatchPage.CLIMATE, lowCar))
        val sent = mutableListOf<String>()
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = state.value,
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> },
                    onSetClimate = { sent += "climate $it" },
                    onSetTargetTemperature = { sent += "target" },
                    onSetDefrost = { sent += "defrost $it" },
                    onSetMaxAc = { sent += "maxac $it" }
                )
            }
        }
        fun answer(yes: Boolean) {
            composeTestRule.onNodeWithText("Battery at 4%. Start anyway?").assertIsDisplayed()
            composeTestRule.onNodeWithTag("confirmation_vehicle", useUnmergedTree = true).assertTextEquals("Gravity GT")
            composeTestRule.mainClock.advanceTimeBy(600)
            composeTestRule.onNodeWithTag(if (yes) "confirmation_confirm_button" else "confirmation_cancel_button")
                .performClick()
            composeTestRule.onNodeWithTag("confirmation_popup_overlay").assertDoesNotExist()
        }

        // Climate: nothing is sent until "yes", and nothing at all on "no".
        composeTestRule.onNodeWithTag("climate_power_toggle").performClick()
        assertTrue(sent.isEmpty())
        answer(yes = false)
        assertTrue(sent.isEmpty())
        composeTestRule.onNodeWithTag("climate_power_toggle").performClick()
        answer(yes = true)
        assertEquals(listOf("climate true"), sent)

        // Defrost and Max A/C the same.
        composeTestRule.onNodeWithTag("climate_defrost_toggle").performClick()
        assertEquals(1, sent.size)
        answer(yes = true)
        composeTestRule.onNodeWithTag("climate_max_ac_toggle").performClick()
        assertEquals(2, sent.size)
        answer(yes = true)
        assertEquals(listOf("climate true", "defrost true", "maxac true"), sent)

        // With climate off, a ✓ in the temperature picker starts climate: asked about as well.
        composeTestRule.onNodeWithTag("climate_target_row").performClick()
        composeTestRule.mainClock.advanceTimeBy(600)
        composeTestRule.onNodeWithTag("target_temp_confirm").performClick()
        assertEquals(3, sent.size)
        answer(yes = true)
        assertEquals("target", sent.last())

        // Turning things off is never asked about: that is the direction that saves the battery.
        sent.clear()
        state.value = dashboardState(
            WatchPage.CLIMATE,
            lowCar.copy(hvacPower = HvacPower.PRECONDITION, defrostState = DefrostState.ON, maxAcEnabled = true)
        )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("climate_power_toggle").performClick()
        composeTestRule.onNodeWithTag("climate_defrost_toggle").performClick()
        composeTestRule.onNodeWithTag("climate_max_ac_toggle").performClick()
        // Climate is on: a new target only changes it.
        composeTestRule.onNodeWithTag("climate_target_row").performClick()
        composeTestRule.mainClock.advanceTimeBy(600)
        composeTestRule.onNodeWithTag("target_temp_confirm").performClick()
        composeTestRule.onNodeWithTag("confirmation_popup_overlay").assertDoesNotExist()
        assertEquals(listOf("climate false", "defrost false", "maxac false", "target"), sent)
    }

    @Test
    fun climatePage_startsWithoutAQuestion_whenTheCarIsCharging_orHasMoreThanFivePercent_orNoReading() {
        val state = mutableStateOf(dashboardState(WatchPage.CLIMATE))
        val sent = mutableListOf<Boolean>()
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = state.value,
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> },
                    onSetClimate = { sent += it }
                )
            }
        }
        val off = sampleGravity.copy(hvacPower = HvacPower.OFF, chargeState = ChargeState.NOT_CONNECTED)
        listOf(
            // Charging: the charger carries the load.
            off.copy(batteryPercent = 3.0, chargeState = ChargeState.CHARGING),
            off.copy(batteryPercent = 6.0),
            // A report without a battery level: a zero that stands for "not known".
            off.copy(batteryPercent = 0.0, hasBatteryReading = false)
        ).forEachIndexed { index, car ->
            state.value = dashboardState(WatchPage.CLIMATE, car)
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("climate_power_toggle").performClick()
            composeTestRule.onNodeWithTag("confirmation_popup_overlay").assertDoesNotExist()
            assertEquals(index + 1, sent.size)
        }
        assertTrue(sent.all { it })
    }

    @Test
    fun climatePage_lowBatteryQuestion_closesWhenTheControlsFreeze() {
        val lowCar = sampleGravity.copy(
            batteryPercent = 5.0, chargeState = ChargeState.NOT_CONNECTED, hvacPower = HvacPower.OFF
        )
        val state = mutableStateOf(dashboardState(WatchPage.CLIMATE, lowCar))
        var started = 0
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = state.value,
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> },
                    onSetClimate = { started++ }
                )
            }
        }
        composeTestRule.onNodeWithTag("climate_power_toggle").performClick()
        composeTestRule.onNodeWithText("Battery at 5%. Start anyway?").assertIsDisplayed()
        // The car's state is no longer known: a "yes" would act on a report that is gone.
        state.value = state.value.copy(hasFreshTelemetry = false)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("confirmation_popup_overlay").assertDoesNotExist()
        state.value = state.value.copy(hasFreshTelemetry = true)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("confirmation_popup_overlay").assertDoesNotExist()
        assertEquals(0, started)
    }

    @Test
    fun detailsPage_withTheBatteryNearlyEmpty_asksBeforeBatteryPreconditioningStarts() {
        val lowCar = sampleGravity.copy(batteryPercent = 4.0, chargeState = ChargeState.NOT_CONNECTED)
        val state = mutableStateOf(dashboardState(WatchPage.SETTINGS, lowCar))
        val sent = mutableListOf<Boolean>()
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = state.value,
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> },
                    onSetBatteryPrecon = { sent += it }
                )
            }
        }

        composeTestRule.onNodeWithTag("details_battery_precon").performScrollTo().performClick()
        composeTestRule.onNodeWithText("Battery at 4%. Start anyway?").assertIsDisplayed()
        assertTrue(sent.isEmpty())
        composeTestRule.mainClock.advanceTimeBy(600)
        composeTestRule.onNodeWithTag("confirmation_cancel_button").performClick()
        assertTrue(sent.isEmpty())

        composeTestRule.onNodeWithTag("details_battery_precon").performScrollTo().performClick()
        composeTestRule.mainClock.advanceTimeBy(600)
        composeTestRule.onNodeWithTag("confirmation_confirm_button").performClick()
        assertEquals(listOf(true), sent)

        // Stopping it is not asked about.
        state.value = dashboardState(WatchPage.SETTINGS, lowCar.copy(batteryPreconStatus = BatteryPreconStatus.ON))
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("details_battery_precon").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("confirmation_popup_overlay").assertDoesNotExist()
        assertEquals(listOf(true, false), sent)
    }

    @Test
    fun climatePage_movingTheWindowsAsksFirst_bothWays() {
        val vehicle = mutableStateOf(sampleGravity)
        val choices = mutableListOf<Boolean>()
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = dashboardState(WatchPage.CLIMATE, vehicle.value),
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> },
                    onSetAllWindows = { choices += it }
                )
            }
        }

        // Closed: venting asks first; cancel sends nothing
        composeTestRule.onNodeWithTag("climate_windows_button").performClick()
        composeTestRule.onNodeWithText("Crack Windows?").assertIsDisplayed()
        composeTestRule.onNodeWithTag("confirmation_cancel_button").performClick()
        assertTrue(choices.isEmpty())
        composeTestRule.onNodeWithTag("climate_windows_button").performClick()
        composeTestRule.mainClock.advanceTimeBy(600)
        composeTestRule.onNodeWithTag("confirmation_confirm_button").performClick()
        assertEquals(listOf(true), choices)

        // Open: closing asks too (a window going up can catch a hand); cancel sends nothing
        vehicle.value = sampleGravity.copy(windowState = WindowState.OPEN)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("climate_windows_button").performClick()
        composeTestRule.onNodeWithText("Close Windows?").assertIsDisplayed()
        composeTestRule.onNodeWithTag("confirmation_cancel_button").performClick()
        assertEquals(listOf(true), choices)
        composeTestRule.onNodeWithTag("climate_windows_button").performClick()
        composeTestRule.mainClock.advanceTimeBy(600)
        composeTestRule.onNodeWithTag("confirmation_confirm_button").performClick()
        assertEquals(listOf(true, false), choices)
        composeTestRule.onNodeWithTag("confirmation_popup_overlay").assertDoesNotExist()
    }

    @Test
    fun seatHeatPage_tapsSeatsAndWheel_andBackGoesToClimate() {
        val taps = mutableListOf<Pair<ClimateSeat, SeatClimateKind>>()
        var wheelTaps = 0
        val pages = mutableListOf<WatchPage>()
        val vehicle = sampleGravity.copy(hasHeatedRearSeats = true, hasVentilatedFrontSeats = true)

        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = dashboardState(WatchPage.SEAT_HEAT, vehicle),
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> },
                    onOpenPage = { pages += it },
                    onTapSeat = { seat, kind -> taps += seat to kind },
                    onTapSteeringWheel = { wheelTaps++ }
                )
            }
        }

        composeTestRule.onNodeWithTag("seat_heat_page").assertIsDisplayed()
        composeTestRule.onNodeWithTag("seat_zone_driver").performClick()
        composeTestRule.onNodeWithTag("seat_zone_passenger").performClick()
        composeTestRule.onNodeWithTag("seat_zone_rear").performClick()
        composeTestRule.onNodeWithTag("seat_zone_steering_wheel").performClick()
        assertEquals(
            listOf(
                ClimateSeat.DRIVER to SeatClimateKind.HEAT,
                ClimateSeat.PASSENGER to SeatClimateKind.HEAT,
                ClimateSeat.REAR to SeatClimateKind.HEAT
            ),
            taps
        )
        assertEquals(1, wheelTaps)

        composeTestRule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        assertEquals(listOf(WatchPage.CLIMATE), pages)
    }

    @Test
    fun seatHeatPage_withTheBatteryNearlyEmpty_asksBeforeTheFirstHeatIsTurnedOn_once() {
        val taps = mutableListOf<ClimateSeat>()
        var wheelTaps = 0
        // 4 % and no charger. The driver's seat is on Low, everything else is off.
        val lowCar = sampleGravity.copy(
            batteryPercent = 4.0, chargeState = ChargeState.NOT_CONNECTED, hasHeatedRearSeats = true,
            steeringHeaterLevel = SteeringWheelHeaterLevel.OFF
        )
        val state = mutableStateOf(dashboardState(WatchPage.SEAT_HEAT, lowCar))
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = state.value,
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> },
                    onTapSeat = { seat, _ -> taps += seat },
                    onTapSteeringWheel = { wheelTaps++ }
                )
            }
        }

        // Low -> Off turns heat off: never asked about.
        composeTestRule.onNodeWithTag("seat_zone_driver").performClick()
        composeTestRule.onNodeWithTag("confirmation_popup_overlay").assertDoesNotExist()
        assertEquals(listOf(ClimateSeat.DRIVER), taps)

        // Off -> High on the passenger's seat: asked first, and "no" sends nothing.
        composeTestRule.onNodeWithTag("seat_zone_passenger").performClick()
        composeTestRule.onNodeWithText("Battery at 4%. Start anyway?").assertIsDisplayed()
        assertEquals(1, taps.size)
        composeTestRule.mainClock.advanceTimeBy(600)
        composeTestRule.onNodeWithTag("confirmation_cancel_button").performClick()
        composeTestRule.onNodeWithTag("confirmation_popup_overlay").assertDoesNotExist()
        assertEquals(1, taps.size)

        // The steering wheel the same; "yes" taps it.
        composeTestRule.onNodeWithTag("seat_zone_steering_wheel").performClick()
        composeTestRule.onNodeWithText("Battery at 4%. Start anyway?").assertIsDisplayed()
        assertEquals(0, wheelTaps)
        composeTestRule.mainClock.advanceTimeBy(600)
        composeTestRule.onNodeWithTag("confirmation_confirm_button").performClick()
        assertEquals(1, wheelTaps)

        // Agreed once: the other seats on this visit are not asked about again.
        composeTestRule.onNodeWithTag("seat_zone_passenger").performClick()
        composeTestRule.onNodeWithTag("seat_zone_rear").performClick()
        composeTestRule.onNodeWithTag("confirmation_popup_overlay").assertDoesNotExist()
        assertEquals(listOf(ClimateSeat.DRIVER, ClimateSeat.PASSENGER, ClimateSeat.REAR), taps)
    }

    @Test
    fun seatPages_areNotAskedAbout_whenTheCarIsCharging_andSeatCoolingIsAskedAboutLikeHeat() {
        val taps = mutableListOf<SeatClimateKind>()
        val lowCar = sampleGravity.copy(
            batteryPercent = 4.0, chargeState = ChargeState.NOT_CONNECTED, hasVentilatedFrontSeats = true
        )
        // Charging: the charger carries the load.
        val state = mutableStateOf(
            dashboardState(WatchPage.SEAT_HEAT, lowCar.copy(chargeState = ChargeState.CHARGING))
        )
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = state.value,
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> },
                    onTapSeat = { _, kind -> taps += kind }
                )
            }
        }
        composeTestRule.onNodeWithTag("seat_zone_passenger").performClick()
        composeTestRule.onNodeWithTag("confirmation_popup_overlay").assertDoesNotExist()
        assertEquals(listOf(SeatClimateKind.HEAT), taps)

        // Seat cooling, not charging: asked about like heat. "No" sends nothing.
        state.value = dashboardState(WatchPage.SEAT_COOLING, lowCar)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("seat_zone_passenger").performClick()
        composeTestRule.onNodeWithText("Battery at 4%. Start anyway?").assertIsDisplayed()
        assertEquals(1, taps.size)
        composeTestRule.mainClock.advanceTimeBy(600)
        composeTestRule.onNodeWithTag("confirmation_cancel_button").performClick()
        composeTestRule.onNodeWithTag("confirmation_popup_overlay").assertDoesNotExist()
        assertEquals(1, taps.size)

        // "Yes" taps the seat, and the driver's seat after it is not asked about again.
        composeTestRule.onNodeWithTag("seat_zone_passenger").performClick()
        composeTestRule.mainClock.advanceTimeBy(600)
        composeTestRule.onNodeWithTag("confirmation_confirm_button").performClick()
        composeTestRule.onNodeWithTag("seat_zone_driver").performClick()
        composeTestRule.onNodeWithTag("confirmation_popup_overlay").assertDoesNotExist()
        assertEquals(listOf(SeatClimateKind.HEAT, SeatClimateKind.COOL, SeatClimateKind.COOL), taps)
    }

    @Test
    fun seatCoolingPage_showsFrontSeatsOnly() {
        val taps = mutableListOf<Pair<ClimateSeat, SeatClimateKind>>()
        val vehicle = sampleGravity.copy(hasHeatedRearSeats = true, hasVentilatedFrontSeats = true)

        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = dashboardState(WatchPage.SEAT_COOLING, vehicle),
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> },
                    onTapSeat = { seat, kind -> taps += seat to kind }
                )
            }
        }

        composeTestRule.onNodeWithTag("seat_cooling_page").assertIsDisplayed()
        composeTestRule.onNodeWithTag("seat_zone_rear").assertDoesNotExist()
        composeTestRule.onNodeWithTag("seat_zone_steering_wheel").assertDoesNotExist()
        composeTestRule.onNodeWithTag("seat_zone_driver").performClick()
        assertEquals(listOf(ClimateSeat.DRIVER to SeatClimateKind.COOL), taps)
    }

    @Test
    fun chargingPage_startStopNeedsCable_stopAsksFirst_andLimitSetsOnConfirm() {
        // An Air: its charge port door is powered, so the port pill is a control
        val vehicle = mutableStateOf(
            sampleGravity.copy(model = VehicleModel.AIR, chargeState = ChargeState.NOT_CONNECTED, chargeRateKw = 0.0)
        )
        var chargingToggled = 0
        var portToggled = 0
        val chargingTargets = mutableListOf<Boolean>()
        val portTargets = mutableListOf<Boolean>()
        val limits = mutableListOf<Int>()
        val rates = mutableListOf<Int>()

        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = dashboardState(WatchPage.CHARGING, vehicle.value),
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> },
                    onSetCharging = {
                        chargingToggled++
                        chargingTargets += it
                    },
                    onSetChargePortOpen = {
                        portToggled++
                        portTargets += it
                    },
                    onSetChargeLimit = { limits += it },
                    onSetChargeCurrentLimit = { rates += it }
                )
            }
        }

        // Unplugged: the charge port is offered, start/stop is not
        composeTestRule.onNodeWithTag("charging_start_stop").assertDoesNotExist()
        composeTestRule.onNodeWithTag("charging_port_toggle").performClick()
        assertEquals(1, portToggled)
        assertEquals(listOf(true), portTargets)

        // Plugged in: the port is no longer offered; Start Charging fires immediately
        vehicle.value = vehicle.value.copy(chargeState = ChargeState.CABLE_CONNECTED)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("charging_port_toggle").assertDoesNotExist()
        composeTestRule.onNodeWithText("Start Charging").performClick()
        assertEquals(1, chargingToggled)

        // Charging: Stop Charging asks for confirmation first
        vehicle.value = vehicle.value.copy(chargeState = ChargeState.CHARGING, chargeRateKw = 11.0)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Stop Charging").performClick()
        composeTestRule.onNodeWithText("Stop Charging?").assertIsDisplayed()
        assertEquals(1, chargingToggled)
        assertEquals(listOf(true), chargingTargets)
        // The charge ends by itself while the question is up: "yes" still means stop, never start.
        vehicle.value = vehicle.value.copy(chargeState = ChargeState.CABLE_CONNECTED, chargeRateKw = 0.0)
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(600)
        composeTestRule.onNodeWithTag("confirmation_confirm_button").performClick()
        assertEquals(2, chargingToggled)
        assertEquals(listOf(true, false), chargingTargets)
        vehicle.value = vehicle.value.copy(chargeState = ChargeState.CHARGING, chargeRateKw = 11.0)
        composeTestRule.waitForIdle()

        // Charge limit 85% -> 86% on confirm
        composeTestRule.onNodeWithTag("charging_limit_row").performClick()
        composeTestRule.onNodeWithTag("charge_limit_increase").performClick()
        composeTestRule.mainClock.advanceTimeBy(600)
        composeTestRule.onNodeWithTag("charge_limit_confirm").performClick()
        assertEquals(listOf(86), limits)

        // Charge rate: unknown (--) starts the editor at the lowest, 10 A; plus once -> 15 A
        // (5 A steps). More than the car reports (nothing) is asked about before it is sent.
        composeTestRule.onNodeWithTag("charging_rate_row").performClick()
        composeTestRule.onNodeWithText("10 A").assertIsDisplayed()
        composeTestRule.onNodeWithTag("charge_rate_increase").performClick()
        composeTestRule.mainClock.advanceTimeBy(600)
        composeTestRule.onNodeWithTag("charge_rate_confirm").performClick()
        assertTrue(rates.isEmpty())
        // The car's own rate is not known and may be higher: the question does not say "raise".
        composeTestRule.onNodeWithText("Set Rate to 15 A?").assertIsDisplayed()
        composeTestRule.mainClock.advanceTimeBy(600)
        composeTestRule.onNodeWithTag("confirmation_confirm_button").performClick()
        assertEquals(listOf(15), rates)

        // Touching the top of the arc picks the middle of the range: 10..80 A -> 45 A
        composeTestRule.onNodeWithTag("charging_rate_row").performClick()
        composeTestRule.onNodeWithTag("charge_rate_arc").performTouchInput {
            val radius = minOf(width, height) / 2f - VALUE_ARC_INSET.toPx()
            down(Offset(centerX, centerY - radius))
            up()
        }
        composeTestRule.mainClock.advanceTimeBy(600)
        composeTestRule.onNodeWithTag("charge_rate_confirm").performClick()
        composeTestRule.onNodeWithText("Set Rate to 45 A?").assertIsDisplayed()
        composeTestRule.mainClock.advanceTimeBy(600)
        composeTestRule.onNodeWithTag("confirmation_confirm_button").performClick()
        assertEquals(listOf(15, 45), rates)

        // -/+ snap to multiples of 5 A from an in-between rate: 23 A, minus -> 20 A
        vehicle.value = vehicle.value.copy(sessionAcCurrentLimitAmps = 23)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("charging_rate_row").performClick()
        composeTestRule.onNodeWithTag("charge_rate_decrease").performClick()
        composeTestRule.mainClock.advanceTimeBy(600)
        composeTestRule.onNodeWithTag("charge_rate_confirm").performClick()
        // Less current is sent at once, without a question.
        composeTestRule.onNodeWithTag("confirmation_popup_overlay").assertDoesNotExist()
        assertEquals(listOf(15, 45, 20), rates)

        // V2X_mode (READY_TO_DISCHARGE / DISCHARGING): bottom action pill is hidden
        vehicle.value = vehicle.value.copy(chargeState = ChargeState.READY_TO_DISCHARGE, chargeRateKw = 0.0)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("charging_start_stop").assertDoesNotExist()
        composeTestRule.onNodeWithTag("charging_port_toggle").assertDoesNotExist()
        composeTestRule.onNodeWithTag("charging_port_status").assertDoesNotExist()

        vehicle.value = vehicle.value.copy(chargeState = ChargeState.DISCHARGING, chargeRateKw = -9.4)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("charging_start_stop").assertDoesNotExist()
        composeTestRule.onNodeWithTag("charging_port_toggle").assertDoesNotExist()
        composeTestRule.onNodeWithTag("charging_port_status").assertDoesNotExist()
    }

    @Test
    fun chargingPage_gravityShowsPortStateWithoutOfferingACommand() {
        // The Gravity's charge port door is manual: the pill only reports its state
        val vehicle = mutableStateOf(sampleGravity.copy(chargeState = ChargeState.NOT_CONNECTED, chargeRateKw = 0.0))
        var portToggled = 0

        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = dashboardState(WatchPage.CHARGING, vehicle.value),
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> },
                    onSetChargePortOpen = { portToggled++ }
                )
            }
        }

        composeTestRule.onNodeWithTag("charging_port_toggle").assertDoesNotExist()
        composeTestRule.onNodeWithTag("charging_port_status").assertHasNoClickAction()
        composeTestRule.onNodeWithText("Port Closed").assertIsDisplayed()
        composeTestRule.onNodeWithTag("charging_port_status").performClick()
        assertEquals(0, portToggled)

        vehicle.value = vehicle.value.copy(chargePortState = DoorState.OPEN)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Port Open").assertIsDisplayed()
    }

    @Test
    fun flonkPage_flashesAndHonksWithoutConfirmation() {
        var honked = false
        var flashed = false
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = dashboardState(WatchPage.FLONK),
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> },
                    onHonkHorn = { honked = true },
                    onFlashLights = { flashed = true }
                )
            }
        }
        composeTestRule.onNodeWithText("FLONK").assertDoesNotExist()
        composeTestRule.onNodeWithText("Flonk").assertDoesNotExist()
        composeTestRule.onNodeWithTag("flonk_lights_button").performClick()
        composeTestRule.onNodeWithTag("flonk_horn_button").performClick()
        assertTrue(flashed)
        assertTrue(honked)
        composeTestRule.onNodeWithTag("confirmation_popup_overlay").assertDoesNotExist()
    }

    @Test
    fun batteryLevel_opensSettings_evenWhileControlsAreFrozen() {
        val openedPages = mutableListOf<WatchPage>()
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    // No fresh telemetry: every car control is frozen.
                    uiState = dashboardState(WatchPage.HOME).copy(hasFreshTelemetry = false),
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> },
                    onOpenPage = { openedPages += it }
                )
            }
        }

        composeTestRule.onNodeWithTag("settings_entry").performClick()
        assertEquals(listOf(WatchPage.SETTINGS), openedPages)
        // The level readout inside it is still there to read.
        composeTestRule.onNodeWithTag("charge_level_text").assertIsDisplayed()
    }

    @Test
    fun settingsPage_changesUnitsAndScreenLock_andSignsOutOnlyAfterConfirming() {
        var unitToggles = 0
        var screenLockToggles = 0
        var wakeOnOpenToggles = 0
        var diagnosticLogToggles = 0
        var signOuts = 0
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = dashboardState(WatchPage.SETTINGS).copy(userEmail = "owner@lucidmotors.com"),
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> },
                    onToggleTemperatureUnit = { unitToggles++ },
                    onToggleScreenLockRequired = { screenLockToggles++ },
                    onToggleWakeOnOpen = { wakeOnOpenToggles++ },
                    onToggleDiagnosticLog = { diagnosticLogToggles++ },
                    onLogout = { signOuts++ }
                )
            }
        }

        composeTestRule.onNodeWithTag("settings_page").assertIsDisplayed()
        composeTestRule.onNodeWithTag("details_windows").assertTextEquals("Windows", "All closed")
        composeTestRule.onNodeWithTag("settings_poll_profile").assertDoesNotExist()
        composeTestRule.onNodeWithTag("settings_temperature_unit").performScrollTo().performClick()
        assertEquals(1, unitToggles)
        composeTestRule.onNodeWithTag("settings_screen_lock").performScrollTo().performClick()
        assertEquals(1, screenLockToggles)
        composeTestRule.onNodeWithTag("settings_wake_on_open").performScrollTo().performClick()
        assertEquals(1, wakeOnOpenToggles)
        // The diagnostic log is off as the app ships, and one tap asks for it.
        composeTestRule.onNodeWithTag("settings_diagnostic_log").performScrollTo()
            .assertIsDisplayed().assertIsOff().performClick()
        assertEquals(1, diagnosticLogToggles)
        composeTestRule.onNodeWithTag("settings_account").performScrollTo().assertIsDisplayed()

        // Sign out asks first; cancelling keeps the user signed in.
        composeTestRule.onNodeWithTag("settings_sign_out").performScrollTo().performClick()
        composeTestRule.onNodeWithText("Sign Out?").assertIsDisplayed()
        composeTestRule.onNodeWithTag("confirmation_cancel_button").performClick()
        assertEquals(0, signOuts)
        composeTestRule.onNodeWithTag("confirmation_popup_overlay").assertDoesNotExist()

        composeTestRule.onNodeWithTag("settings_sign_out").performScrollTo().performClick()
        composeTestRule.mainClock.advanceTimeBy(600)
        composeTestRule.onNodeWithTag("confirmation_confirm_button").performClick()
        assertEquals(1, signOuts)
    }

    @Test
    fun commandFeedback_usesConfirmAndRejectVibrations_withAFallbackOnOlderWatches() {
        assertEquals(
            android.view.HapticFeedbackConstants.CONFIRM,
            hapticConstantFor(com.droid.lucidgravitywatch.viewmodel.CommandFeedback.CONFIRMED, sdkInt = 34)
        )
        assertEquals(
            android.view.HapticFeedbackConstants.REJECT,
            hapticConstantFor(com.droid.lucidgravitywatch.viewmodel.CommandFeedback.FAILED, sdkInt = 34)
        )
        assertEquals(
            android.view.HapticFeedbackConstants.VIRTUAL_KEY,
            hapticConstantFor(com.droid.lucidgravitywatch.viewmodel.CommandFeedback.CONFIRMED, sdkInt = 28)
        )
        assertEquals(
            android.view.HapticFeedbackConstants.LONG_PRESS,
            hapticConstantFor(com.droid.lucidgravitywatch.viewmodel.CommandFeedback.FAILED, sdkInt = 28)
        )
    }

    @Test
    fun carAsleepStatus_isAButtonThatWakesTheCar_whileWakingItIsNot() {
        val asleep = sampleGravity.copy(powerState = PowerState.SLEEP)
        val state = mutableStateOf(dashboardState(WatchPage.HOME, asleep))
        var wakeRequests = 0
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = state.value,
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> },
                    onWakeVehicle = { wakeRequests++ }
                )
            }
        }

        composeTestRule.onNodeWithText("Car asleep · tap to wake").performClick()
        assertEquals(1, wakeRequests)

        // While a wake-up is under way there is nothing to tap.
        state.value = state.value.copy(isWakingVehicle = true)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Waking car…").assertIsDisplayed().assertHasNoClickAction()
    }

    @Test
    fun detailsPage_showsRangeOdometerDoorsAndSoftware_inTheChosenUnit() {
        val vehicle = sampleGravity.copy(
            remainingRangeKm = 540.0,
            odometerKm = 12_345.0,
            softwareVersion = "2.5.10",
            frontLeftDoor = DoorState.CLOSED,
            frontRightDoor = DoorState.CLOSED,
            rearLeftDoor = DoorState.CLOSED,
            rearRightDoor = DoorState.OPEN
        )
        val state = mutableStateOf(dashboardState(WatchPage.SETTINGS, vehicle).copy(useMiles = true))
        var distanceToggles = 0
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = state.value,
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> },
                    onToggleDistanceUnit = { distanceToggles++ }
                )
            }
        }

        composeTestRule.onNodeWithText("336 mi").assertIsDisplayed()
        composeTestRule.onNodeWithText("7,671 mi").assertIsDisplayed()
        composeTestRule.onNodeWithText("Open: RR").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("2.5.10").performScrollTo().assertIsDisplayed()

        composeTestRule.onNodeWithTag("settings_distance_unit").performScrollTo().performClick()
        assertEquals(1, distanceToggles)
        state.value = state.value.copy(useMiles = false)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("540 km").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("12,345 km").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun detailsPage_displaysTirePressuresInPsiOrBar_andShowsDashesWhenUnknown() {
        val vehicle = sampleGravity.copy(
            frontLeftTirePressureBar = 3.45,
            frontRightTirePressureBar = 3.52,
            rearLeftTirePressureBar = Double.NaN,
            rearRightTirePressureBar = 0.0
        )
        val state = mutableStateOf(dashboardState(WatchPage.SETTINGS, vehicle).copy(usePsi = true))
        var pressureToggles = 0
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = state.value,
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> },
                    onTogglePressureUnit = { pressureToggles++ }
                )
            }
        }

        composeTestRule.onNodeWithTag("tire_fl").performScrollTo().assertTextEquals("Front left", "50 PSI")
        composeTestRule.onNodeWithTag("tire_fr").performScrollTo().assertTextEquals("Front right", "51 PSI")
        composeTestRule.onNodeWithTag("tire_rl").performScrollTo().assertTextEquals("Rear left", "--")
        composeTestRule.onNodeWithTag("tire_rr").performScrollTo().assertTextEquals("Rear right", "--")

        composeTestRule.onNodeWithTag("settings_pressure_unit").performScrollTo()
            .assertTextEquals("Pressure", "PSI")
            .performClick()
        assertEquals(1, pressureToggles)

        state.value = state.value.copy(usePsi = false)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_pressure_unit").performScrollTo().assertTextEquals("Pressure", "Bar")
        composeTestRule.onNodeWithTag("tire_fl").performScrollTo().assertTextEquals("Front left", "3.45 Bar")
        composeTestRule.onNodeWithTag("tire_fr").performScrollTo().assertTextEquals("Front right", "3.52 Bar")
        composeTestRule.onNodeWithTag("tire_rl").performScrollTo().assertTextEquals("Rear left", "--")
        composeTestRule.onNodeWithTag("tire_rr").performScrollTo().assertTextEquals("Rear right", "--")
    }

    @Test
    fun detailsPage_displaysBatteryHealthOrDashesOutside20To110Range() {
        assertEquals("--", formatBatteryHealth(Double.NaN))
        assertEquals("--", formatBatteryHealth(19.9))
        assertEquals("20%", formatBatteryHealth(20.0))
        assertEquals("95%", formatBatteryHealth(95.2))
        assertEquals("110%", formatBatteryHealth(110.0))
        assertEquals("--", formatBatteryHealth(110.1))

        val state = mutableStateOf(
            dashboardState(WatchPage.SETTINGS, sampleGravity.copy(batteryHealthPercent = 96.4))
        )
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(uiState = state.value, onSelectRegion = {}, onLogin = { _, _, _ -> })
            }
        }
        composeTestRule.onNodeWithTag("details_battery_health").performScrollTo()
            .assertTextEquals("Battery Health", "96%")

        state.value = dashboardState(WatchPage.SETTINGS, sampleGravity.copy(batteryHealthPercent = 15.0))
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("details_battery_health").performScrollTo()
            .assertTextEquals("Battery Health", "--")

        state.value = dashboardState(WatchPage.SETTINGS, sampleGravity.copy(batteryHealthPercent = 115.0))
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("details_battery_health").performScrollTo()
            .assertTextEquals("Battery Health", "--")
    }

    @Test
    fun detailsPage_batteryPreconditioning_isAControlOnlyWhileTheCarCanBeControlled() {
        val state = mutableStateOf(dashboardState(WatchPage.SETTINGS))
        var preconToggles = 0
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = state.value,
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> },
                    onSetBatteryPrecon = { preconToggles++ }
                )
            }
        }

        composeTestRule.onNodeWithTag("details_battery_precon").performScrollTo()
            .assertTextEquals("Precondition Battery", "Warm the battery for faster DC charging")
            .performClick()
        assertEquals(1, preconToggles)

        // Active state updates both label and detail text.
        val activeCar = sampleGravity.copy(batteryPreconStatus = BatteryPreconStatus.ON)
        state.value = state.value.copy(vehicles = listOf(activeCar))
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("details_battery_precon").performScrollTo()
            .assertTextEquals("Preconditioning Battery", "Warming the battery for faster DC charging")

        // Car state unknown: the row stays, the command is not offered.
        state.value = state.value.copy(hasFreshTelemetry = false)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("details_battery_precon").performScrollTo().performClick()
        assertEquals(1, preconToggles)
    }

    @Test
    fun detailsPage_alwaysOffersAWakeUp_andSaysWhatBecameOfIt() {
        // The car reads as awake and the home screen has no "tap to wake" for it.
        val state = mutableStateOf(dashboardState(WatchPage.SETTINGS))
        var wakes = 0
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = state.value,
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> },
                    onWakeVehicleFromDetails = { wakes++ }
                )
            }
        }

        composeTestRule.onNodeWithTag("details_wake_car").performScrollTo()
            .assertTextEquals("Wake car", "sends one wake request")
            .performClick()
        assertEquals(1, wakes)

        state.value = state.value.copy(isWakeRequestUnderWay = true)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("details_wake_car").performScrollTo()
            .assertTextEquals("Wake car", "Waking car…")

        // A failure is said on the row, where the tap was: the status line is out of sight.
        state.value = state.value.copy(
            isWakeRequestUnderWay = false,
            errorMessage = "Wake failed: Rate limited, retrying"
        )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("details_wake_car").performScrollTo()
            .assertTextEquals("Wake car", "Wake failed: Rate limited, retrying")

        // The row stays a button while the car's state is unknown: that is what it is for.
        state.value = state.value.copy(hasFreshTelemetry = false, errorMessage = null)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("details_wake_car").performScrollTo().performClick()
        assertEquals(2, wakes)
    }

    @Test
    fun distancesAndDoors_areFormattedForReading() {
        assertEquals("--", formatDistance(0.0, useMiles = true))
        assertEquals("--", formatDistance(Double.NaN, useMiles = false))
        assertEquals("1 km", formatDistance(0.6, useMiles = false))
        assertEquals("62 mi", formatDistance(100.0, useMiles = true))

        assertEquals("All closed", describeDoors(sampleGravity))
        assertEquals(
            "Open: FL RR",
            describeDoors(sampleGravity.copy(frontLeftDoor = DoorState.OPEN, rearRightDoor = DoorState.AJAR))
        )
        assertEquals(
            "--",
            describeDoors(
                sampleGravity.copy(
                    frontLeftDoor = DoorState.UNKNOWN,
                    frontRightDoor = DoorState.UNKNOWN,
                    rearLeftDoor = DoorState.UNKNOWN,
                    rearRightDoor = DoorState.UNKNOWN
                )
            )
        )
    }

    @Test
    fun drilldownPage_backReturnsHome() {
        val page = mutableStateOf(WatchPage.CHARGING)
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = dashboardState(page.value),
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> },
                    onOpenPage = { page.value = it }
                )
            }
        }
        composeTestRule.onNodeWithTag("charging_page").assertIsDisplayed()
        composeTestRule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        composeTestRule.waitForIdle()
        assertEquals(WatchPage.HOME, page.value)
        composeTestRule.onNodeWithTag("nav_charging_button").assertIsDisplayed()
    }

    @Test
    fun drilldownPage_swipeRightReturnsHome() {
        val page = mutableStateOf(WatchPage.CLIMATE)
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = dashboardState(page.value),
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> },
                    onOpenPage = { page.value = it }
                )
            }
        }
        composeTestRule.onRoot().performTouchInput { swipeRight() }
        composeTestRule.waitForIdle()
        assertEquals(WatchPage.HOME, page.value)
    }

    @Test
    fun loginPasswordStep_swipeRightReturnsToEmailEntry() {
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = GravityWatchUiState(),
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> }
                )
            }
        }
        enterRemoteInput("login_email_input", LOGIN_EMAIL_INPUT_KEY, "pilot@lucidmotors.com")
        composeTestRule.onNodeWithTag("login_password_input").assertIsDisplayed()

        composeTestRule.onRoot().performTouchInput { swipeRight() }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("login_password_input").assertDoesNotExist()
        composeTestRule.onNodeWithTag("login_email_input").assertIsDisplayed()
        composeTestRule.onNodeWithText("pilot@lucidmotors.com").assertIsDisplayed()
    }

    @Test
    fun temperatureDisplayColor_matchesThresholdsInFahrenheitAndCentigrade() {
        // Centigrade thresholds: <15C CryoBlue, 15..29C White, 30..39C ThermalAmber, >=40C CrimsonAlert
        assertEquals(CryoBlue, temperatureDisplayColor(14.4, useFahrenheit = false))
        assertEquals(androidx.compose.ui.graphics.Color.White, temperatureDisplayColor(15.0, useFahrenheit = false))
        assertEquals(androidx.compose.ui.graphics.Color.White, temperatureDisplayColor(29.4, useFahrenheit = false))
        assertEquals(ThermalAmber, temperatureDisplayColor(30.0, useFahrenheit = false))
        assertEquals(ThermalAmber, temperatureDisplayColor(39.4, useFahrenheit = false))
        assertEquals(CrimsonAlert, temperatureDisplayColor(40.0, useFahrenheit = false))

        // Fahrenheit thresholds: <60F CryoBlue, 60..84F White, 85..103F ThermalAmber, >=104F CrimsonAlert
        assertEquals(CryoBlue, temperatureDisplayColor((59.0 - 32.0) * 5.0 / 9.0, useFahrenheit = true))
        assertEquals(androidx.compose.ui.graphics.Color.White, temperatureDisplayColor((60.0 - 32.0) * 5.0 / 9.0, useFahrenheit = true))
        assertEquals(androidx.compose.ui.graphics.Color.White, temperatureDisplayColor((84.0 - 32.0) * 5.0 / 9.0, useFahrenheit = true))
        assertEquals(ThermalAmber, temperatureDisplayColor((85.0 - 32.0) * 5.0 / 9.0, useFahrenheit = true))
        assertEquals(ThermalAmber, temperatureDisplayColor((103.0 - 32.0) * 5.0 / 9.0, useFahrenheit = true))
        assertEquals(CrimsonAlert, temperatureDisplayColor((104.0 - 32.0) * 5.0 / 9.0, useFahrenheit = true))
    }

    @Test
    fun formatMainScreenChargingPower_appendsRemainingTimeOrUnknownPlaceholder() {
        // No time reported is not "0m left".
        assertEquals(
            "19 kW",
            formatMainScreenChargingPower(sampleGravity.copy(chargeRateKw = 19.2, sessionMinutesRemaining = 0))
        )
        assertEquals(
            "19 kW · 18m left",
            formatMainScreenChargingPower(sampleGravity.copy(chargeRateKw = 19.2, sessionMinutesRemaining = 18))
        )
        assertEquals(
            "19 kW · 5m left",
            formatMainScreenChargingPower(sampleGravity.copy(chargeRateKw = 19.2, sessionMinutesRemaining = 5))
        )
        assertEquals(
            "11 kW · 2h 5m left",
            formatMainScreenChargingPower(sampleGravity.copy(chargeRateKw = 11.4, sessionMinutesRemaining = 125))
        )
        assertEquals(
            "19 kW · 3h 25m left",
            formatMainScreenChargingPower(sampleGravity.copy(chargeRateKw = 19.2, sessionMinutesRemaining = 205))
        )
        assertEquals(
            "19 kW · -- left",
            formatMainScreenChargingPower(sampleGravity.copy(chargeRateKw = 19.2, sessionMinutesRemaining = 65535))
        )
        assertEquals(
            "0 kW · -- left",
            formatMainScreenChargingPower(sampleGravity.copy(chargeRateKw = 0.0, sessionMinutesRemaining = 65535))
        )
        assertEquals(
            "0 kW",
            formatMainScreenChargingPower(sampleGravity.copy(chargeRateKw = 0.05, sessionMinutesRemaining = 18))
        )
        assertEquals(
            "-9 kW (V2X)",
            formatMainScreenChargingPower(sampleGravity.copy(chargeState = ChargeState.DISCHARGING, chargeRateKw = -9.4, sessionMinutesRemaining = 65535))
        )
        assertEquals(
            "-9 kW (V2X)",
            formatMainScreenChargingPower(sampleGravity.copy(chargeState = ChargeState.DISCHARGING, chargeRateKw = -9.4, sessionMinutesRemaining = 18))
        )
        // V2X_mode appends (V2X) and omits time remaining even when power is 0 or positive or sentinel is 65535
        assertEquals(
            "0 kW (V2X)",
            formatMainScreenChargingPower(sampleGravity.copy(chargeState = ChargeState.READY_TO_DISCHARGE, chargeRateKw = 0.0, sessionMinutesRemaining = 65535))
        )
        assertEquals(
            "0 kW (V2X)",
            formatMainScreenChargingPower(sampleGravity.copy(chargeState = ChargeState.DISCHARGING, chargeRateKw = 0.0, sessionMinutesRemaining = 65535))
        )
        assertEquals(
            "5 kW (V2X)",
            formatMainScreenChargingPower(sampleGravity.copy(chargeState = ChargeState.READY_TO_DISCHARGE, chargeRateKw = 5.0, sessionMinutesRemaining = 18))
        )
    }

    @Test
    fun v2xMode_drivesBluePowerColorAndProto17And19() {
        assertEquals(ChargeState.READY_TO_DISCHARGE, ChargeState.fromProto(17))
        assertEquals(ChargeState.DISCHARGING, ChargeState.fromProto(19))
        assertTrue(ChargeState.READY_TO_DISCHARGE.isV2xMode)
        assertTrue(ChargeState.DISCHARGING.isV2xMode)
        org.junit.Assert.assertFalse(ChargeState.CABLE_CONNECTED.isV2xMode)
        org.junit.Assert.assertFalse(ChargeState.CHARGING.isV2xMode)

        assertEquals(
            CryoBlue,
            mainScreenChargingPowerColor(sampleGravity.copy(chargeState = ChargeState.READY_TO_DISCHARGE, chargeRateKw = 0.0))
        )
        assertEquals(
            CryoBlue,
            mainScreenChargingPowerColor(sampleGravity.copy(chargeState = ChargeState.DISCHARGING, chargeRateKw = -9.4))
        )
        assertEquals(
            LucidSilver,
            mainScreenChargingPowerColor(sampleGravity.copy(chargeState = ChargeState.CABLE_CONNECTED, chargeRateKw = -1.0))
        )
        assertEquals(
            AuroraGreen,
            mainScreenChargingPowerColor(sampleGravity.copy(chargeState = ChargeState.CHARGING, chargeRateKw = 11.0))
        )

        // Charging screen summary color uses V2X_mode rather than negative power
        assertEquals(
            CryoBlue,
            chargingSummaryColor(sampleGravity.copy(chargeState = ChargeState.READY_TO_DISCHARGE, chargeRateKw = 0.0))
        )
        assertEquals(
            CryoBlue,
            chargingSummaryColor(sampleGravity.copy(chargeState = ChargeState.DISCHARGING, chargeRateKw = -9.4))
        )
        assertEquals(
            LucidSilver,
            chargingSummaryColor(sampleGravity.copy(chargeState = ChargeState.CABLE_CONNECTED, chargeRateKw = -1.0))
        )
        assertEquals(
            AuroraGreen,
            chargingSummaryColor(sampleGravity.copy(chargeState = ChargeState.CHARGING, chargeRateKw = 11.0))
        )
    }

    @Test
    fun chargingSummary_displaysDischargingV2xWhenNegativePower() {
        assertEquals(
            "Discharging (V2X) · -9 kW",
            chargingSummary(sampleGravity.copy(chargeState = ChargeState.DISCHARGING, chargeRateKw = -9.4))
        )
        assertEquals(
            "Charging · 19 kW · 18m left",
            chargingSummary(sampleGravity.copy(chargeState = ChargeState.CHARGING, chargeRateKw = 19.2, sessionMinutesRemaining = 18))
        )
        assertEquals(
            "Charging · 19 kW",
            chargingSummary(sampleGravity.copy(chargeState = ChargeState.CHARGING, chargeRateKw = 19.2, sessionMinutesRemaining = 65535))
        )
    }

    @Test
    fun resolveChargingButtonRingVisible_blocksTransitionToVisibleWhileWakingCar() {
        // Hidden -> Open while waking: stays hidden
        org.junit.Assert.assertFalse(
            resolveChargingButtonRingVisible(
                previouslyVisible = false,
                isChargePortOpen = true,
                isWakingCar = true
            )
        )
        // Hidden -> Open once awake: becomes visible
        assertTrue(
            resolveChargingButtonRingVisible(
                previouslyVisible = false,
                isChargePortOpen = true,
                isWakingCar = false
            )
        )
        // Already visible -> Open while waking: stays visible
        assertTrue(
            resolveChargingButtonRingVisible(
                previouslyVisible = true,
                isChargePortOpen = true,
                isWakingCar = true
            )
        )
        // Already visible -> Closed while waking: hides
        org.junit.Assert.assertFalse(
            resolveChargingButtonRingVisible(
                previouslyVisible = true,
                isChargePortOpen = false,
                isWakingCar = true
            )
        )
    }

    @Test
    fun isMainScreenWakingCar_coversWakeSettlingAndSilentCarWake() {
        val awakeCar = sampleGravity.copy(powerState = PowerState.CLOUD_1, chargePortState = DoorState.OPEN)
        val sleepingCar = sampleGravity.copy(powerState = PowerState.SLEEP, chargePortState = DoorState.OPEN)

        // Sleeping car being woken
        assertTrue(
            isMainScreenWakingCar(
                GravityWatchUiState(
                    vehicles = listOf(sleepingCar),
                    selectedVehicleId = sleepingCar.vehicleId,
                    hasFreshTelemetry = true,
                    isWakingVehicle = true
                )
            )
        )
        // Newly woken Gravity still settling placeholder reports ("Waking car…" still shown)
        assertTrue(
            isMainScreenWakingCar(
                GravityWatchUiState(
                    vehicles = listOf(awakeCar),
                    selectedVehicleId = awakeCar.vehicleId,
                    hasFreshTelemetry = true,
                    isWakingVehicle = false,
                    isWakeSettling = true
                )
            )
        )
        // Silent car ("No recent report") being woken even though old report says awake
        assertTrue(
            isMainScreenWakingCar(
                GravityWatchUiState(
                    vehicles = listOf(awakeCar),
                    selectedVehicleId = awakeCar.vehicleId,
                    hasFreshTelemetry = true,
                    isReportOld = true,
                    hasLiveReports = false,
                    isWakingVehicle = true
                )
            )
        )
        // Settled awake car: no longer waking
        org.junit.Assert.assertFalse(
            isMainScreenWakingCar(
                GravityWatchUiState(
                    vehicles = listOf(awakeCar),
                    selectedVehicleId = awakeCar.vehicleId,
                    hasFreshTelemetry = true,
                    isWakingVehicle = false,
                    isWakeSettling = false
                )
            )
        )
    }


    @Test
    fun firstLoad_saysWhyThereIsNoCar_andOffersTheWayOutAtOnce() {
        val uiState = mutableStateOf(GravityWatchUiState(isAuthenticated = true, isLoading = true))
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(uiState = uiState.value, onSelectRegion = {}, onLogin = { _, _, _ -> })
            }
        }
        // Still fetching: no reason to show yet, and no buttons for the first seconds.
        composeTestRule.onNodeWithText("Contacting Cloud…").assertIsDisplayed()
        composeTestRule.onNodeWithTag("empty_refresh_button").assertDoesNotExist()

        // The fetch failed: say so and offer Refresh and Sign Out without the wait.
        uiState.value = GravityWatchUiState(isAuthenticated = true, errorMessage = "No internet")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("No internet").assertIsDisplayed()
        composeTestRule.onNodeWithTag("empty_refresh_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("empty_logout_button").assertIsDisplayed()

        // The fetch worked and the account has no car.
        uiState.value = GravityWatchUiState(isAuthenticated = true, hasFreshTelemetry = true)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("No car on this Lucid account").assertIsDisplayed()
        composeTestRule.onNodeWithTag("empty_logout_button").assertIsDisplayed()
    }

    @Test
    fun nickname_opensTheCarList_onlyWhenThereIsMoreThanOneCar() {
        val secondCar = sampleGravity.copy(vehicleId = "veh-air-pe", nickname = "PE GT", vin = "50EA1GBA7RA000002")
        val oneCar = dashboardState(
            WatchPage.HOME,
            sampleGravity.copy(chargeState = ChargeState.NOT_CONNECTED, chargeRateKw = 0.0)
        )
        val uiState = mutableStateOf(oneCar)
        var opened = 0
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = uiState.value,
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> },
                    onOpenVehicleSelector = { opened++ }
                )
            }
        }
        composeTestRule.onNodeWithTag("vehicle_nickname_text").assertHasNoClickAction()

        uiState.value = oneCar.copy(vehicles = oneCar.vehicles + secondCar)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("vehicle_nickname_text").performClick()
        assertEquals(1, opened)
    }

    @Test
    fun screenReader_hearsTheStateOfFrunkAndTrunk_andSignOutIsNotASwitch() {
        val uiState = mutableStateOf(dashboardState(WatchPage.HOME))
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(uiState = uiState.value, onSelectRegion = {}, onLogin = { _, _, _ -> })
            }
        }
        composeTestRule.onNodeWithContentDescription("Frunk closed - Tap to open").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Trunk closed - Tap to open").assertIsDisplayed()

        uiState.value = dashboardState(
            WatchPage.HOME,
            sampleGravity.copy(frunkState = DoorState.OPEN, rearTrunkState = DoorState.AJAR)
        )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithContentDescription("Frunk open - Tap to close").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Trunk open - Tap to close").assertIsDisplayed()

        uiState.value = dashboardState(WatchPage.SETTINGS)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithContentDescription("Sign Out").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Wake car on open").performScrollTo().assertIsDisplayed().assertIsOn()
    }

    @Test
    fun detailsPage_keepsTheUnofficialAppNoticeReadableAfterSignIn() {
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = dashboardState(WatchPage.SETTINGS),
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> }
                )
            }
        }
        composeTestRule.onNodeWithText(ABOUT_NOTICE).performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "es")
    fun spanishUnlockPromptNamesTheVehicle() {
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = dashboardState(WatchPage.HOME),
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> }
                )
            }
        }
        composeTestRule.onNodeWithTag("primary_lock_toggle_button").performClick()
        composeTestRule.onNodeWithText("¿Desbloquear?").assertIsDisplayed()
        composeTestRule.onNodeWithTag("confirmation_vehicle", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun ageRejectsMissingAndFutureReadings() {
        assertEquals(null, readingAge(1000L, null))
        assertEquals(null, readingAge(1000L, 61_001L))
        assertEquals(60L, readingAge(61_000L, 1000L))
    }

    @Test
    fun reportTimeAFewSecondsAheadOfTheWatchClock_isJustMade_notUnknown() {
        // Lucid's clock against a watch that runs three seconds behind.
        assertEquals(0L, readingAge(1000L, 4000L))
        assertEquals(0L, readingAge(1000L, 61_000L))
    }

    @Test
    @Config(qualifiers = "de")
    fun failedFirstRead_isSaidInTheWatchLanguage() {
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = GravityWatchUiState(isAuthenticated = true, errorMessage = "No internet"),
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> }
                )
            }
        }
        composeTestRule.onNodeWithTag("empty_status_text").assertTextEquals("Kein Internet")
    }

    @Test
    fun unknownClosuresDoNotSuggestActions() {
        val state = dashboardState(WatchPage.HOME, sampleGravity.copy(
            frunkState = DoorState.UNKNOWN, rearTrunkState = DoorState.UNKNOWN, lockState = LockState.LOCKED
        ))
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(uiState = state, onSelectRegion = {}, onLogin = { _, _, _ -> })
            }
        }
        composeTestRule.onNodeWithText("?").assertDoesNotExist()
        listOf("Frunk state unknown", "Trunk state unknown").forEach {
            composeTestRule.onNodeWithContentDescription(it).assertIsDisplayed().assertIsNotEnabled()
        }
        listOf(
            "overview_frunk_button",
            "primary_lock_toggle_button",
            "overview_trunk_button",
            "nav_charging_button",
            "nav_climate_button",
            "nav_flonk_button"
        ).forEach { tag ->
            composeTestRule.onNodeWithTag(tag).assertIsNotEnabled()
        }
    }


    @Test
    fun chargingHidesPlaceholdersButShowsAnActualZero() {
        val state = mutableStateOf(sampleGravity.copy(hasBatteryReading = false, batteryPercent = 0.0))
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(uiState = dashboardState(WatchPage.CHARGING, state.value),
                    onSelectRegion = {}, onLogin = { _, _, _ -> })
            }
        }
        composeTestRule.onNodeWithTag("charging_battery").assertTextEquals("--")
        state.value = state.value.copy(hasBatteryReading = true)
        composeTestRule.onNodeWithTag("charging_battery").assertTextEquals("0%")
    }

    @Test
    fun carThatIsDriven_offersNothingThatOpensOrStartlesIt_andSaysWhy() {
        val car = mutableStateOf(sampleGravity.copy(lockState = LockState.LOCKED))
        val page = mutableStateOf(WatchPage.HOME)
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = dashboardState(page.value, car.value),
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> }
                )
            }
        }
        // Parked: the question is asked. The car then drives off: the question goes away.
        composeTestRule.onNodeWithTag("primary_lock_toggle_button").performClick()
        composeTestRule.onNodeWithText("Unlock Doors?").assertIsDisplayed()
        car.value = car.value.copy(
            powerState = PowerState.DRIVE,
            gearPosition = com.droid.lucidgravitywatch.model.GearPosition.DRIVE,
            speedMps = 20.0
        )
        composeTestRule.onNodeWithTag("confirmation_confirm_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("vehicle_status_text").assertTextEquals("Car is in gear")
        composeTestRule.onNodeWithTag("primary_lock_toggle_button").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("overview_frunk_button").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("overview_trunk_button").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("nav_flonk_button").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("nav_climate_button").assertIsEnabled()

        // While moving, lock/unlock and flash/honk stay disabled even if unlocked; closing an open frunk stays available.
        car.value = car.value.copy(lockState = LockState.UNLOCKED, frunkState = DoorState.OPEN)
        composeTestRule.onNodeWithTag("primary_lock_toggle_button").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("nav_flonk_button").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("overview_frunk_button").assertIsEnabled()

        page.value = WatchPage.FLONK
        composeTestRule.onNodeWithTag("flonk_horn_button").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("flonk_lights_button").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("page_status_text").assertTextEquals("Car is in gear")
    }

    @Test
    fun question_ignoresTheSecondHalfOfADoubleTap_andGoesAwayWhenNobodyAnswers() {
        val lockTargets = mutableListOf<LockState>()
        val state = mutableStateOf(dashboardState(WatchPage.HOME, sampleGravity.copy(lockState = LockState.LOCKED)))
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = state.value,
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> },
                    onSetLock = { lockTargets += it }
                )
            }
        }
        // A double tap on the lock: the second tap lands where the tick appears. It does nothing.
        composeTestRule.onNodeWithTag("primary_lock_toggle_button").performClick()
        composeTestRule.onNodeWithTag("confirmation_confirm_button").performClick()
        assertTrue(lockTargets.isEmpty())
        composeTestRule.onNodeWithText("Unlock Doors?").assertIsDisplayed()
        // Half a second later the tick answers.
        composeTestRule.mainClock.advanceTimeBy(CONFIRM_ARM_DELAY_MS + 50)
        composeTestRule.onNodeWithTag("confirmation_confirm_button").performClick()
        assertEquals(listOf(LockState.UNLOCKED), lockTargets)

        // A question nobody answers goes away by itself.
        composeTestRule.onNodeWithTag("primary_lock_toggle_button").performClick()
        composeTestRule.onNodeWithText("Unlock Doors?").assertIsDisplayed()
        composeTestRule.mainClock.advanceTimeBy(CONFIRM_TIMEOUT_MS + 100)
        composeTestRule.onNodeWithTag("confirmation_popup_overlay").assertDoesNotExist()

        // And one that is open when the watch is no longer looked at is closed.
        composeTestRule.onNodeWithTag("primary_lock_toggle_button").performClick()
        composeTestRule.onNodeWithText("Unlock Doors?").assertIsDisplayed()
        state.value = state.value.copy(promptEpoch = state.value.promptEpoch + 1)
        composeTestRule.onNodeWithTag("confirmation_popup_overlay").assertDoesNotExist()
        assertEquals(1, lockTargets.size)
    }

    @Test
    fun climatePage_namesTheDirectionItShows_andAsksBeforeKeepClimateIsStopped() {
        val climate = mutableListOf<Boolean>()
        val defrost = mutableListOf<Boolean>()
        val maxAc = mutableListOf<Boolean>()
        val car = mutableStateOf(
            sampleGravity.copy(hvacPower = HvacPower.KEEP_TEMP, defrostState = DefrostState.ON, maxAcEnabled = false)
        )
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = dashboardState(WatchPage.CLIMATE, car.value),
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> },
                    onSetClimate = { climate += it },
                    onSetDefrost = { defrost += it },
                    onSetMaxAc = { maxAc += it }
                )
            }
        }
        composeTestRule.onNodeWithTag("climate_defrost_toggle").performClick()
        composeTestRule.onNodeWithTag("climate_max_ac_toggle").performClick()
        assertEquals(listOf(false), defrost)
        assertEquals(listOf(true), maxAc)

        // Keep Climate holds the cabin for whoever is in the car: stopping it asks first.
        composeTestRule.onNodeWithTag("climate_power_toggle").performClick()
        assertTrue(climate.isEmpty())
        composeTestRule.onNodeWithText("Stop Keep Climate?").assertIsDisplayed()
        composeTestRule.onNodeWithTag("confirmation_cancel_button").performClick()
        assertTrue(climate.isEmpty())
        composeTestRule.onNodeWithTag("climate_power_toggle").performClick()
        composeTestRule.mainClock.advanceTimeBy(600)
        composeTestRule.onNodeWithTag("confirmation_confirm_button").performClick()
        assertEquals(listOf(false), climate)

        // Ordinary preconditioning stops on one tap, as before.
        car.value = car.value.copy(hvacPower = HvacPower.PRECONDITION)
        composeTestRule.onNodeWithTag("climate_power_toggle").performClick()
        assertEquals(listOf(false, false), climate)
    }

    @Test
    fun aDoorOrChargeStateWithNoReading_isNotCalledClosedOrUnplugged() {
        // Three doors closed and one that reports nothing: that is not "All closed".
        assertEquals("--", describeDoors(sampleGravity.copy(rearRightDoor = DoorState.UNKNOWN)))
        // An open door is named; nothing is claimed about the one with no reading.
        assertEquals(
            "Open: FL",
            describeDoors(sampleGravity.copy(frontLeftDoor = DoorState.OPEN, rearRightDoor = DoorState.UNKNOWN))
        )
        assertEquals("All closed", describeDoors(sampleGravity))

        assertEquals("--", chargingSummary(sampleGravity.copy(chargeState = ChargeState.UNKNOWN, chargeRateKw = 0.0)))
        assertEquals(
            "Unplugged",
            chargingSummary(sampleGravity.copy(chargeState = ChargeState.NOT_CONNECTED, chargeRateKw = 0.0))
        )
    }

    @Test
    fun chargePortWithNoReading_isNotOfferedAsClosed() {
        // An Air (powered port door) that has not said whether the port is open.
        val vehicle = mutableStateOf(
            sampleGravity.copy(
                model = VehicleModel.AIR,
                chargeState = ChargeState.NOT_CONNECTED,
                chargeRateKw = 0.0,
                chargePortState = DoorState.UNKNOWN
            )
        )
        val portTargets = mutableListOf<Boolean>()
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = dashboardState(WatchPage.CHARGING, vehicle.value),
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> },
                    onSetChargePortOpen = { portTargets += it }
                )
            }
        }
        composeTestRule.onNodeWithTag("charging_port_toggle").assertIsNotEnabled()
        composeTestRule.onNodeWithContentDescription("Charge port state unknown").assertIsDisplayed()
        composeTestRule.onNodeWithTag("charging_port_toggle").performClick()
        assertTrue(portTargets.isEmpty())

        // Once the car says it is closed, the pill opens it.
        vehicle.value = vehicle.value.copy(chargePortState = DoorState.CLOSED)
        composeTestRule.onNodeWithTag("charging_port_toggle").assertIsEnabled().performClick()
        assertEquals(listOf(true), portTargets)
    }

    @Test
    fun lockButtonWithUnknownLockState_locksOnTap_andNeverAsksToUnlock() {
        val car = mutableStateOf(sampleGravity.copy(lockState = LockState.UNKNOWN))
        val lockTargets = mutableListOf<LockState>()
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = dashboardState(WatchPage.HOME, car.value),
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> },
                    onSetLock = { lockTargets += it }
                )
            }
        }
        composeTestRule.onNodeWithContentDescription("Door lock state unknown - Tap to Lock")
            .assertIsDisplayed().assertIsEnabled()
        composeTestRule.onNodeWithTag("primary_lock_toggle_button").performClick()
        composeTestRule.onNodeWithTag("confirmation_confirm_button").assertDoesNotExist()
        assertEquals(listOf(LockState.LOCKED), lockTargets)

        // While the car is moving, lock/unlock and flash/honk are disabled regardless of lock state.
        car.value = car.value.copy(
            powerState = PowerState.DRIVE,
            gearPosition = com.droid.lucidgravitywatch.model.GearPosition.DRIVE,
            speedMps = 20.0
        )
        composeTestRule.onNodeWithTag("primary_lock_toggle_button").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("nav_flonk_button").assertIsNotEnabled()
        car.value = car.value.copy(lockState = LockState.LOCKED)
        composeTestRule.onNodeWithTag("primary_lock_toggle_button").assertIsNotEnabled()
    }

    @Test
    fun carWithUnknownPowerState_isNotShownAsAsleep_andTheLineStillWakesIt() {
        val silent = sampleGravity.copy(powerState = PowerState.UNKNOWN)
        var wakeRequests = 0
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = dashboardState(WatchPage.HOME, silent),
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> },
                    onWakeVehicle = { wakeRequests++ }
                )
            }
        }
        composeTestRule.onNodeWithText("Car asleep · tap to wake").assertDoesNotExist()
        composeTestRule.onNodeWithText("Status unknown · tap to wake").assertIsDisplayed().performClick()
        assertEquals(1, wakeRequests)
    }

    @Test
    fun silentCarWithOldReport_offersTapToWake_andShowsWakingWhileWakeRuns() {
        var wakeRequests = 0
        val state = mutableStateOf(
            dashboardState(WatchPage.HOME).copy(
                isReportOld = true,
                hasLiveReports = false,
                isWakingVehicle = false
            )
        )
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = state.value,
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> },
                    onWakeVehicle = { wakeRequests++ }
                )
            }
        }
        composeTestRule.onNodeWithTag("vehicle_status_text")
            .assertTextEquals("No recent report · tap to wake")
            .performClick()
        assertEquals(1, wakeRequests)

        state.value = state.value.copy(isWakingVehicle = true)
        composeTestRule.onNodeWithTag("vehicle_status_text")
            .assertTextEquals("Waking car…")
    }

    @Test
    fun silentCar_lineIsTheButtonThatWakesIt_andSaysWakingMeanwhile() {
        // The newest report says "awake" and is old: the car went to sleep without saying so.
        val state = mutableStateOf(dashboardState(WatchPage.HOME).copy(isReportOld = true, wakeOnOpen = false))
        var wakeRequests = 0
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = state.value,
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> },
                    onWakeVehicle = { wakeRequests++ }
                )
            }
        }
        // Nothing that opens the car on an old report's word.
        composeTestRule.onNodeWithTag("primary_lock_toggle_button").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("vehicle_status_text")
            .assertTextEquals("No recent report · tap to wake").performClick()
        assertEquals(1, wakeRequests)

        // While the wake-up is under way the line says so, and there is nothing to tap.
        state.value = state.value.copy(isWakingVehicle = true)
        composeTestRule.onNodeWithTag("vehicle_status_text").assertTextEquals("Waking car…").assertHasNoClickAction()

        // Reports that keep arriving outweigh the watch's clock: no line, nothing held back.
        state.value = state.value.copy(isWakingVehicle = false, hasLiveReports = true)
        composeTestRule.onNodeWithTag("vehicle_status_text").assertDoesNotExist()
        composeTestRule.onNodeWithTag("primary_lock_toggle_button").assertIsEnabled()
    }

    @Test
    fun silentCar_withADoorOpen_namesTheDoorAboveTheWakeLine() {
        val doorsOpen = sampleGravity.copy(frontLeftDoor = DoorState.OPEN, rearRightDoor = DoorState.AJAR)
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = dashboardState(WatchPage.HOME, doorsOpen).copy(isReportOld = true, wakeOnOpen = false),
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> }
                )
            }
        }
        composeTestRule.onNodeWithTag("vehicle_status_text")
            .assertTextEquals("Open: FL RR\nNo recent report · tap to wake")
    }

    @Test
    fun oldReportThatSaysInGear_isShownAsNoRecentReport_andCanBeWoken() {
        // "In Drive" three hours ago is not "in Drive" now: see the view model test of that name.
        val drove = sampleGravity.copy(
            powerState = PowerState.DRIVE,
            gearPosition = com.droid.lucidgravitywatch.model.GearPosition.DRIVE,
            speedMps = 12.0
        )
        val state = mutableStateOf(dashboardState(WatchPage.HOME, drove).copy(isReportOld = true, wakeOnOpen = false))
        var wakeRequests = 0
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = state.value,
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> },
                    onWakeVehicle = { wakeRequests++ }
                )
            }
        }
        composeTestRule.onNodeWithTag("vehicle_status_text")
            .assertTextEquals("No recent report · tap to wake").performClick()
        assertEquals(1, wakeRequests)

        // The same car reporting now is being driven: said so, and not offered a wake-up.
        state.value = state.value.copy(isReportOld = false)
        composeTestRule.onNodeWithTag("vehicle_status_text").assertTextEquals("Car is in gear").assertHasNoClickAction()
    }

    @Test
    fun dimmedScreen_saysReadingCarStatus_dimsTheControls_andShowsNoAges() {
        val state = mutableStateOf(
            dashboardState(WatchPage.HOME).copy(isInteractive = true, readAtElapsedMs = android.os.SystemClock.elapsedRealtime())
        )
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(uiState = state.value, onSelectRegion = {}, onLogin = { _, _, _ -> })
            }
        }
        composeTestRule.onNodeWithTag("vehicle_status_text").assertDoesNotExist()
        composeTestRule.onNodeWithTag("primary_lock_toggle_button").assertIsEnabled()

        // The screen dims with the state seconds old: it is no longer presented as current.
        state.value = state.value.copy(isInteractive = false, isAmbient = true)
        composeTestRule.onNodeWithTag("vehicle_status_text").assertTextEquals("Tap screen to wake app")
        composeTestRule.onNodeWithTag("primary_lock_toggle_button").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("overview_frunk_button").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("nav_climate_button").assertIsNotEnabled()

        // Details gives no ages on a screen that is not refreshed.
        state.value = state.value.copy(currentPage = WatchPage.SETTINGS)
        composeTestRule.onNodeWithTag("read_age").performScrollTo().assertTextEquals("Cloud read", "Stale")
        composeTestRule.onNodeWithTag("report_age").assertTextEquals("Report age", "--")

        // Watched again: ages are back.
        state.value = state.value.copy(isInteractive = true, isAmbient = false)
        composeTestRule.onNodeWithTag("read_age").assertTextEquals("Cloud read", "0 s ago")
    }

    @Test
    fun lockedCarWithSomethingOpen_saysSoWhereverItSaysLocked() {
        assertEquals(null, sampleGravity.openClosuresText)
        // No reading is not "open".
        assertEquals(
            null,
            sampleGravity.copy(frontLeftDoor = DoorState.UNKNOWN, frunkState = DoorState.UNKNOWN).openClosuresText
        )
        assertEquals("Open: Trunk", sampleGravity.copy(rearTrunkState = DoorState.OPEN).openClosuresText)
        val open = sampleGravity.copy(
            lockState = LockState.LOCKED,
            frontLeftDoor = DoorState.AJAR,
            rearRightDoor = DoorState.OPEN,
            frunkState = DoorState.OPEN,
            rearTrunkState = DoorState.CLOSE_ERROR
        )
        assertEquals("Open: FL RR, Frunk, Trunk", open.openClosuresText)

        // The tile has room for one word: not "Locked". The complication's spoken text has both.
        val summary = com.droid.lucidgravitywatch.summary.VehicleSummary.from(open, nowMs = 1_792_113_000_000L)
        assertTrue(summary.hasOpenClosure)
        val shut = com.droid.lucidgravitywatch.summary.VehicleSummary.from(sampleGravity, nowMs = 1_792_113_000_000L)
        assertTrue(!shut.hasOpenClosure)
        assertTrue(summary.differsVisiblyFrom(shut.copy(batteryPercent = summary.batteryPercent, rangeKm = summary.rangeKm)))
        fun tileLine(value: com.droid.lucidgravitywatch.summary.VehicleSummary) =
            com.droid.lucidgravitywatch.tile.VehicleTileContent.from(value, true, true, java.util.Locale.US).footnote
        assertTrue(tileLine(summary), tileLine(summary).startsWith("Car open · "))
        assertTrue(tileLine(shut), tileLine(shut).startsWith("Locked · "))
        assertTrue(
            tileLine(summary.copy(lockState = LockState.UNLOCKED)),
            tileLine(summary.copy(lockState = LockState.UNLOCKED)).startsWith("Unlocked · ")
        )
        val spoken = com.droid.lucidgravitywatch.complication.BatteryComplication.description(summary)
        assertTrue(spoken, spoken.endsWith(", locked, car open"))

        // The home screen: the notice after a Lock, and the lock button's spoken label.
        val state = mutableStateOf(dashboardState(WatchPage.HOME, open).copy(errorMessage = open.openClosuresText))
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(uiState = state.value, onSelectRegion = {}, onLogin = { _, _, _ -> })
            }
        }
        composeTestRule.onNodeWithTag("vehicle_status_text").assertTextEquals("Open: FL RR, Frunk, Trunk")
        composeTestRule.onNodeWithContentDescription("Doors Locked - Tap to Unlock. Open: FL RR, Frunk, Trunk")
            .assertIsDisplayed()

        // Everything shut: "locked" stands alone again.
        state.value = dashboardState(WatchPage.HOME, sampleGravity)
        composeTestRule.onNodeWithContentDescription("Doors Locked - Tap to Unlock").assertIsDisplayed()
    }

    @Test
    fun settingsPage_saysAtTheSwitch_whyTheLockRequirementStaysOn() {
        val state = mutableStateOf(dashboardState(WatchPage.SETTINGS))
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(uiState = state.value, onSelectRegion = {}, onLogin = { _, _, _ -> })
            }
        }
        composeTestRule.onNodeWithTag("settings_screen_lock").performScrollTo()
            .assertTextContains("to unlock or open the car")

        // The view model refused to turn it off. The page's status line is at the top, out of
        // sight from here, so the row itself says what to do.
        state.value = state.value.copy(
            errorMessage = com.droid.lucidgravitywatch.viewmodel.GravityWatchViewModel.LOCK_SETTING_NEEDS_SIGN_IN_MESSAGE
        )
        composeTestRule.onNodeWithTag("settings_screen_lock").assertIsDisplayed()
            .assertTextContains("Sign in again to turn this off")
            .assertIsOn()

        // Another error leaves the row as it is.
        state.value = state.value.copy(errorMessage = "No internet")
        composeTestRule.onNodeWithTag("settings_screen_lock").assertTextContains("to unlock or open the car")
    }

    @Test
    fun lockRefusals_areShownInWords_onTheHomeScreen() {
        val state = mutableStateOf(
            dashboardState(WatchPage.HOME).copy(
                errorMessage = com.droid.lucidgravitywatch.viewmodel.GravityWatchViewModel.SCREEN_LOCK_NOT_TRUSTED_MESSAGE
            )
        )
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(uiState = state.value, onSelectRegion = {}, onLogin = { _, _, _ -> })
            }
        }
        composeTestRule.onNodeWithTag("vehicle_status_text").assertTextEquals("Watch lock is new. Sign in again.")
    }

    @Test
    fun demoSession_isMarkedOnTheHomeScreen_andARealOneIsNot() {
        val state = mutableStateOf(dashboardState(WatchPage.HOME))
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(uiState = state.value, onSelectRegion = {}, onLogin = { _, _, _ -> })
            }
        }
        composeTestRule.onNodeWithTag("demo_marker").assertDoesNotExist()

        state.value = state.value.copy(isDemoSession = true)
        composeTestRule.onNodeWithTag("demo_marker").assertIsDisplayed().assertTextEquals("DEMO")

        // It stays while the status line is in use.
        state.value = state.value.copy(errorMessage = "No internet")
        composeTestRule.onNodeWithTag("demo_marker").assertIsDisplayed()
        composeTestRule.onNodeWithTag("vehicle_status_text").assertTextEquals("No internet")
    }

    @Test
    fun flonkPage_bothButtonsAreOff_forTheMomentAfterAHonkOrAFlash() {
        var honks = 0
        var flashes = 0
        val state = mutableStateOf(
            dashboardState(WatchPage.FLONK).copy(
                isSignalCoolingDown = true,
                signalCooldownLabel = "Honking horn…"
            )
        )
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = state.value,
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> },
                    onHonkHorn = { honks++ },
                    onFlashLights = { flashes++ }
                )
            }
        }
        // Still there, dimmed, showing the active signal message, and a tap does nothing.
        composeTestRule.onNodeWithTag("page_status_text").assertTextEquals("Honking horn…")
        composeTestRule.onNodeWithTag("flonk_horn_button").assertIsDisplayed().assertIsNotEnabled()
        composeTestRule.onNodeWithTag("flonk_lights_button").assertIsDisplayed().assertIsNotEnabled()
        composeTestRule.onNodeWithTag("flonk_horn_button").performClick()
        composeTestRule.onNodeWithTag("flonk_lights_button").performClick()
        assertEquals(0, honks)
        assertEquals(0, flashes)

        state.value = state.value.copy(signalCooldownLabel = "Flashing headlights…")
        composeTestRule.onNodeWithTag("page_status_text").assertTextEquals("Flashing lights…")

        state.value = state.value.copy(isSignalCoolingDown = false, signalCooldownLabel = null)
        composeTestRule.onNodeWithTag("page_status_text").assertDoesNotExist()
        composeTestRule.onNodeWithTag("flonk_horn_button").assertIsEnabled().performClick()
        composeTestRule.onNodeWithTag("flonk_lights_button").assertIsEnabled().performClick()
        assertEquals(1, honks)
        assertEquals(1, flashes)
    }

    @Test
    fun homeScreen_saysWhichDoorsAreOpen_whenItsStatusLineHasNothingMorePressing() {
        var wakes = 0
        val doorsOpen = sampleGravity.copy(frontLeftDoor = DoorState.OPEN, rearRightDoor = DoorState.AJAR)
        val state = mutableStateOf(dashboardState(WatchPage.HOME, doorsOpen))
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = state.value,
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> },
                    onWakeVehicle = { wakes++ }
                )
            }
        }
        fun statusColor(): androidx.compose.ui.graphics.Color {
            val results = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            composeTestRule.onNodeWithTag("vehicle_status_text", useUnmergedTree = true).fetchSemanticsNode()
                .config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult].action!!(results)
            return results.single().layoutInput.style.color
        }
        val yellow = androidx.compose.ui.graphics.Color(0xFFFFEA00)

        // Locked, plugged in, two doors open: the doors are named in place of the charging power.
        // Yellow as a status, not red as an error, and not a button.
        composeTestRule.onNodeWithTag("vehicle_status_text").assertTextEquals("Open: FL RR").assertHasNoClickAction()
        assertEquals(yellow, statusColor())
        composeTestRule.onNodeWithTag("charging_bolt_icon").assertDoesNotExist()
        composeTestRule.onNodeWithTag("vehicle_status_text").performClick()
        assertEquals(0, wakes)

        // Unlocked and unplugged: in place of the car's name.
        state.value = dashboardState(
            WatchPage.HOME,
            doorsOpen.copy(lockState = LockState.UNLOCKED, chargeState = ChargeState.NOT_CONNECTED, chargeRateKw = 0.0)
        )
        composeTestRule.onNodeWithTag("vehicle_status_text").assertTextEquals("Open: FL RR")
        composeTestRule.onNodeWithTag("vehicle_nickname_text").assertDoesNotExist()

        // All doors closed: the line is the car's again. The frunk and the trunk have their
        // rings, and a door without a reading is not called open.
        for (shut in listOf(
            sampleGravity,
            sampleGravity.copy(frunkState = DoorState.OPEN, rearTrunkState = DoorState.OPEN),
            sampleGravity.copy(frontRightDoor = DoorState.UNKNOWN)
        )) {
            state.value = dashboardState(WatchPage.HOME, shut)
            composeTestRule.onNodeWithTag("vehicle_status_text").assertDoesNotExist()
            composeTestRule.onNodeWithTag("vehicle_nickname_text").assertIsDisplayed()
        }

        // Everything else that uses the line comes first: an error (in red), frozen controls, a
        // car that is being driven, a dimmed screen.
        state.value = dashboardState(WatchPage.HOME, doorsOpen).copy(errorMessage = "No internet")
        composeTestRule.onNodeWithTag("vehicle_status_text").assertTextEquals("No internet")
        assertEquals(CrimsonAlert, statusColor())
        state.value = dashboardState(WatchPage.HOME, doorsOpen).copy(awaitingVehicleStateLabel = "Locking doors")
        composeTestRule.onNodeWithTag("vehicle_status_text").assertTextEquals("Locking doors…")
        state.value = dashboardState(
            WatchPage.HOME,
            doorsOpen.copy(
                powerState = PowerState.DRIVE,
                gearPosition = com.droid.lucidgravitywatch.model.GearPosition.DRIVE,
                speedMps = 3.0
            )
        )
        composeTestRule.onNodeWithTag("vehicle_status_text").assertTextEquals("Car is in gear")
        state.value = dashboardState(WatchPage.HOME, doorsOpen).copy(isAmbient = true)
        composeTestRule.onNodeWithTag("vehicle_status_text").assertTextEquals("Tap screen to wake app")

        // A sleeping car's line stays the button that wakes it. A car sleeps for hours, so the
        // open doors are not left to wait for it: they stand above that line, in yellow.
        state.value = dashboardState(WatchPage.HOME, doorsOpen.copy(powerState = PowerState.SLEEP))
            .copy(wakeOnOpen = false)
        composeTestRule.onNodeWithTag("vehicle_status_text")
            .assertTextEquals("Open: FL RR\nCar asleep · tap to wake").performClick()
        assertEquals(1, wakes)
        assertEquals(yellow, statusColor())
        // The same for a car that reports no power state.
        state.value = dashboardState(WatchPage.HOME, doorsOpen.copy(powerState = PowerState.UNKNOWN))
            .copy(wakeOnOpen = false)
        composeTestRule.onNodeWithTag("vehicle_status_text")
            .assertTextEquals("Open: FL RR\nStatus unknown · tap to wake")
        // Asleep with every door shut: the one line, as before.
        state.value = dashboardState(WatchPage.HOME, sampleGravity.copy(powerState = PowerState.SLEEP))
            .copy(wakeOnOpen = false)
        composeTestRule.onNodeWithTag("vehicle_status_text").assertTextEquals("Car asleep · tap to wake")
        // While the car is being woken the line is "Waking car…": the doors wait for its report.
        state.value = dashboardState(WatchPage.HOME, doorsOpen.copy(powerState = PowerState.SLEEP))
            .copy(wakeOnOpen = false, isWakingVehicle = true)
        composeTestRule.onNodeWithTag("vehicle_status_text").assertTextEquals("Waking car…")
    }

    @Test
    fun chargeLimitEditor_asksBeforeItSendsALimit_whenTheCarReportedNone() {
        val limits = mutableListOf<Int>()
        // No limit in any report yet: the pill reads "--" and the editor opens on a stand-in.
        val car = sampleGravity.copy(chargeState = ChargeState.CABLE_CONNECTED, chargeLimitPercent = 80, hasChargeLimit = false)
        val state = mutableStateOf(dashboardState(WatchPage.CHARGING, car))
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = state.value,
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> },
                    onSetChargeLimit = { limits += it }
                )
            }
        }

        // A ✓ on the value the editor opened with is not sent as if the wearer had chosen it.
        composeTestRule.onNodeWithTag("charging_limit_row").performClick()
        composeTestRule.mainClock.advanceTimeBy(600)
        composeTestRule.onNodeWithTag("charge_limit_confirm").performClick()
        composeTestRule.onNodeWithText("Set Limit to 80%?").assertIsDisplayed()
        assertTrue(limits.isEmpty())
        composeTestRule.onNodeWithTag("confirmation_cancel_button").performClick()
        composeTestRule.onNodeWithTag("confirmation_popup_overlay").assertDoesNotExist()
        assertTrue(limits.isEmpty())

        // "Yes" sends it.
        composeTestRule.onNodeWithTag("charging_limit_row").performClick()
        composeTestRule.onNodeWithTag("charge_limit_increase").performClick()
        composeTestRule.mainClock.advanceTimeBy(600)
        composeTestRule.onNodeWithTag("charge_limit_confirm").performClick()
        composeTestRule.onNodeWithText("Set Limit to 81%?").assertIsDisplayed()
        composeTestRule.mainClock.advanceTimeBy(600)
        composeTestRule.onNodeWithTag("confirmation_confirm_button").performClick()
        assertEquals(listOf(81), limits)

        // A limit the car reports is changed without a question, as before.
        state.value = dashboardState(WatchPage.CHARGING, car.copy(chargeLimitPercent = 81, hasChargeLimit = true))
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("charging_limit_row").performClick()
        composeTestRule.onNodeWithTag("charge_limit_increase").performClick()
        composeTestRule.mainClock.advanceTimeBy(600)
        composeTestRule.onNodeWithTag("charge_limit_confirm").performClick()
        composeTestRule.onNodeWithTag("confirmation_popup_overlay").assertDoesNotExist()
        assertEquals(listOf(81, 82), limits)
    }

    @Test
    fun chargeRateEditor_ignoresTheSecondHalfOfADoubleTap_andAsksBeforeItRaisesTheRate() {
        val rates = mutableListOf<Int>()
        // Charging at 16 A on a supply that could give 48 A: the owner turned the rate down.
        val car = sampleGravity.copy(
            chargeState = ChargeState.CHARGING,
            chargeRateKw = 3.6,
            sessionAcCurrentLimitAmps = 16,
            acCurrentLimitAmps = 48
        )
        val state = mutableStateOf(dashboardState(WatchPage.CHARGING, car))
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = state.value,
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> },
                    onSetChargeCurrentLimit = { rates += it }
                )
            }
        }
        fun openEditorAndPickTheTopOfTheRange() {
            composeTestRule.onNodeWithTag("charging_rate_row").performClick()
            composeTestRule.onNodeWithText("16 A").assertIsDisplayed()
            // A touch at the end of the arc at the screen edge: the highest rate, in one stroke.
            composeTestRule.onNodeWithTag("charge_rate_arc").performTouchInput {
                val radius = minOf(width, height) / 2f - VALUE_ARC_INSET.toPx()
                val end = Math.toRadians(45.0)
                down(Offset(centerX + radius * kotlin.math.cos(end).toFloat(), centerY + radius * kotlin.math.sin(end).toFloat()))
                up()
            }
            composeTestRule.onNodeWithText("48 A").assertIsDisplayed()
        }

        // The tick of an editor that has only just opened does nothing: a double tap on the
        // field cannot send whatever the editor opened with.
        composeTestRule.onNodeWithTag("charging_rate_row").performClick()
        composeTestRule.onNodeWithTag("charge_rate_confirm").performClick()
        composeTestRule.onNodeWithTag("charge_rate_editor").assertIsDisplayed()
        assertTrue(rates.isEmpty())
        composeTestRule.onNodeWithTag("charge_rate_cancel").performClick()

        // Raising the rate asks first, naming the rate. "No" sends nothing.
        openEditorAndPickTheTopOfTheRange()
        composeTestRule.mainClock.advanceTimeBy(600)
        composeTestRule.onNodeWithTag("charge_rate_confirm").performClick()
        composeTestRule.onNodeWithText("Raise Rate to 48 A?").assertIsDisplayed()
        assertTrue(rates.isEmpty())
        composeTestRule.onNodeWithTag("confirmation_cancel_button").performClick()
        composeTestRule.onNodeWithTag("confirmation_popup_overlay").assertDoesNotExist()
        assertTrue(rates.isEmpty())

        // The question closes when the controls freeze, and when the watch is no longer looked at.
        openEditorAndPickTheTopOfTheRange()
        composeTestRule.mainClock.advanceTimeBy(600)
        composeTestRule.onNodeWithTag("charge_rate_confirm").performClick()
        composeTestRule.onNodeWithText("Raise Rate to 48 A?").assertIsDisplayed()
        state.value = state.value.copy(awaitingVehicleStateLabel = "Stopping Charge")
        composeTestRule.onNodeWithTag("confirmation_popup_overlay").assertDoesNotExist()
        state.value = state.value.copy(awaitingVehicleStateLabel = null)
        composeTestRule.onNodeWithTag("confirmation_popup_overlay").assertDoesNotExist()
        openEditorAndPickTheTopOfTheRange()
        composeTestRule.mainClock.advanceTimeBy(600)
        composeTestRule.onNodeWithTag("charge_rate_confirm").performClick()
        composeTestRule.onNodeWithText("Raise Rate to 48 A?").assertIsDisplayed()
        state.value = state.value.copy(promptEpoch = state.value.promptEpoch + 1)
        composeTestRule.onNodeWithTag("confirmation_popup_overlay").assertDoesNotExist()
        assertTrue(rates.isEmpty())

        // "Yes" sends it, once.
        openEditorAndPickTheTopOfTheRange()
        composeTestRule.mainClock.advanceTimeBy(600)
        composeTestRule.onNodeWithTag("charge_rate_confirm").performClick()
        composeTestRule.mainClock.advanceTimeBy(600)
        composeTestRule.onNodeWithTag("confirmation_confirm_button").performClick()
        assertEquals(listOf(48), rates)

        // The same rate again, or a lower one, goes out without a question.
        composeTestRule.onNodeWithTag("charging_rate_row").performClick()
        composeTestRule.onNodeWithTag("charge_rate_decrease").performClick()
        composeTestRule.mainClock.advanceTimeBy(600)
        composeTestRule.onNodeWithTag("charge_rate_confirm").performClick()
        composeTestRule.onNodeWithTag("confirmation_popup_overlay").assertDoesNotExist()
        assertEquals(listOf(48, 15), rates)
    }

    @Test
    fun awakeCarWithNoFrunkOrTrunkReading_saysWhyTheButtonsAreHeld_andCanStillBeLocked() {
        // A Gravity a moment after waking: the buttons that open the car and the other pages wait
        // for the frunk and the trunk to be reported. Held with nothing on the screen to say so,
        // the watch passed for one that ignores its taps.
        val car = mutableStateOf(sampleGravity.copy(
            frunkState = DoorState.UNKNOWN, rearTrunkState = DoorState.UNKNOWN, lockState = LockState.UNLOCKED
        ))
        val lockTargets = mutableListOf<LockState>()
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = dashboardState(WatchPage.HOME, car.value),
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> },
                    onSetLock = { lockTargets += it }
                )
            }
        }
        composeTestRule.onNodeWithTag("vehicle_status_text").assertTextEquals("Reading car status…")
        listOf("overview_frunk_button", "overview_trunk_button", "nav_charging_button", "nav_climate_button", "nav_flonk_button")
            .forEach { tag -> composeTestRule.onNodeWithTag(tag).assertIsNotEnabled() }

        // Locking needs neither hatch and can only make the car safer: one tap, as always.
        composeTestRule.onNodeWithTag("primary_lock_toggle_button").assertIsEnabled().performClick()
        assertEquals(listOf(LockState.LOCKED), lockTargets)

        // Unlocking opens the car, and waits like the rest.
        car.value = car.value.copy(lockState = LockState.LOCKED)
        composeTestRule.onNodeWithTag("primary_lock_toggle_button").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("vehicle_status_text").assertTextEquals("Reading car status…")

        // Both reported: the line goes, and everything is offered again.
        car.value = car.value.copy(frunkState = DoorState.CLOSED, rearTrunkState = DoorState.CLOSED)
        composeTestRule.onNodeWithTag("vehicle_status_text").assertDoesNotExist()
        composeTestRule.onNodeWithTag("primary_lock_toggle_button").assertIsEnabled()
        composeTestRule.onNodeWithTag("nav_climate_button").assertIsEnabled()
    }

    @Test
    fun handingTheLogOver_isOfferedOnlyWhileTheLogIsOn_andEachRowSaysWhatBecameOfItsTap() {
        var shown by mutableStateOf(dashboardState(WatchPage.SETTINGS))
        var share by mutableStateOf<com.droid.lucidgravitywatch.util.LogShareState>(
            com.droid.lucidgravitywatch.util.LogShareState.Idle
        )
        var pagesAsked = 0
        var phoneAsked = 0
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = shown,
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> },
                    logShare = share,
                    onOpenLogPage = { pagesAsked++ },
                    onSendLogToPhone = { phoneAsked++ }
                )
            }
        }
        // Off, as the app ships: nothing to hand over, and no rows for it.
        composeTestRule.onNodeWithTag("settings_diagnostic_log").performScrollTo().assertIsOff()
        composeTestRule.onNodeWithTag("settings_log_page").assertDoesNotExist()
        composeTestRule.onNodeWithTag("settings_log_to_phone").assertDoesNotExist()

        shown = shown.copy(diagnosticLog = true)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("settings_log_page").performScrollTo()
            .assertTextContains("Show log on Wi-Fi").assertTextContains("read it in a browser on the same Wi-Fi")
            .performClick()
        assertEquals(1, pagesAsked)
        composeTestRule.onNodeWithTag("settings_log_to_phone").performScrollTo()
            .assertTextContains("Send log to phone").assertTextContains("recent lines, as an e-mail draft")
            .performClick()
        assertEquals(1, phoneAsked)

        // What became of the tap is said in the row that was tapped, and only there.
        val said = listOf(
            com.droid.lucidgravitywatch.util.LogShareState.FindingWifi to ("settings_log_page" to "Connecting to Wi-Fi…"),
            com.droid.lucidgravitywatch.util.LogShareState.NoWifi to ("settings_log_page" to "No Wi-Fi connection"),
            com.droid.lucidgravitywatch.util.LogShareState.AskingPhone to ("settings_log_to_phone" to "Asking the phone…"),
            com.droid.lucidgravitywatch.util.LogShareState.OnPhone to ("settings_log_to_phone" to "Draft opened on the phone"),
            com.droid.lucidgravitywatch.util.LogShareState.NoPhone to ("settings_log_to_phone" to "The phone did not take it"),
            com.droid.lucidgravitywatch.util.LogShareState.NothingRecorded to ("settings_log_to_phone" to "Nothing recorded yet")
        )
        for ((state, where) in said) {
            share = state
            composeTestRule.waitForIdle()
            val (row, text) = where
            composeTestRule.onNodeWithTag(row).performScrollTo().assertTextContains(text)
            val other = if (row == "settings_log_page") "settings_log_to_phone" else "settings_log_page"
            val otherText = if (row == "settings_log_page") "recent lines, as an e-mail draft" else "read it in a browser on the same Wi-Fi"
            composeTestRule.onNodeWithTag(other).performScrollTo().assertTextContains(otherText)
        }

        // While one is being asked for, a second tap on it asks for nothing more.
        share = com.droid.lucidgravitywatch.util.LogShareState.FindingWifi
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_log_page").performScrollTo().assertIsNotEnabled()
        share = com.droid.lucidgravitywatch.util.LogShareState.AskingPhone
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_log_to_phone").performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun openLogPage_showsItsAddressInTwoWholeParts_andOneTapClosesIt() {
        var share by mutableStateOf<com.droid.lucidgravitywatch.util.LogShareState>(
            com.droid.lucidgravitywatch.util.LogShareState.PageOpen("192.168.50.37:8080/k7q2")
        )
        var closes = 0
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = dashboardState(WatchPage.SETTINGS).copy(diagnosticLog = true),
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> },
                    logShare = share,
                    onCloseLogPage = {
                        closes++
                        share = com.droid.lucidgravitywatch.util.LogShareState.Idle
                    }
                )
            }
        }

        composeTestRule.onNodeWithTag("log_page_overlay").assertIsDisplayed()
        composeTestRule.onNodeWithText("On the same Wi-Fi, open").assertIsDisplayed()
        // The overlay reads as one thing to a screen reader; its parts are looked at one by one here.
        composeTestRule.onNodeWithTag("log_page_host", useUnmergedTree = true)
            .assertIsDisplayed().assertTextEquals("192.168.50.37:8080")
        composeTestRule.onNodeWithTag("log_page_code", useUnmergedTree = true)
            .assertIsDisplayed().assertTextEquals("/k7q2")
        composeTestRule.onNodeWithText("closes by itself after 2 min").assertIsDisplayed()

        composeTestRule.onNodeWithTag("log_page_close").assertIsDisplayed().performClick()

        assertEquals(1, closes)
        composeTestRule.onNodeWithTag("log_page_overlay").assertDoesNotExist()
    }

    @Test
    fun carThatStoppedReporting_holdsEveryButton_andItsLineWakesIt() {
        // The last report says "awake" and is seconds old, but no new one arrives: what is sent
        // to this car now is accepted by Lucid Cloud and lost. By the slower test
        // (hasLiveReports) it still counts as there.
        val state = mutableStateOf(
            dashboardState(WatchPage.HOME).copy(isCarQuiet = true, hasLiveReports = true, wakeOnOpen = false)
        )
        var wakeRequests = 0
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = state.value,
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> },
                    onWakeVehicle = { wakeRequests++ }
                )
            }
        }
        composeTestRule.onNodeWithTag("primary_lock_toggle_button").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("vehicle_status_text")
            .assertTextEquals("No recent report · tap to wake").performClick()
        assertEquals(1, wakeRequests)

        state.value = state.value.copy(isWakingVehicle = true)
        composeTestRule.onNodeWithTag("vehicle_status_text").assertTextEquals("Waking car…").assertHasNoClickAction()

        // It reports again: nothing is held.
        state.value = state.value.copy(isWakingVehicle = false, isCarQuiet = false)
        composeTestRule.onNodeWithTag("vehicle_status_text").assertDoesNotExist()
        composeTestRule.onNodeWithTag("primary_lock_toggle_button").assertIsEnabled()
    }

    @Test
    fun commandThatWaitsForTheCar_keepsTheScreenOn_untilTheWaitIsOver() {
        var awaiting by mutableStateOf(false)
        lateinit var view: android.view.View
        composeTestRule.setContent {
            view = androidx.compose.ui.platform.LocalView.current
            CommandScreenHold(awaitingCar = awaiting)
        }
        composeTestRule.runOnIdle { assertFalse(view.keepScreenOn) }

        awaiting = true
        composeTestRule.runOnIdle { assertTrue(view.keepScreenOn) }
        // Well into the wait, still on.
        composeTestRule.mainClock.advanceTimeBy(60_000)
        composeTestRule.runOnIdle { assertTrue(view.keepScreenOn) }

        awaiting = false
        composeTestRule.runOnIdle { assertFalse(view.keepScreenOn) }
    }

    @Test
    fun waitThatFailsToEnd_doesNotKeepTheScreenOnForGood() {
        lateinit var view: android.view.View
        composeTestRule.setContent {
            view = androidx.compose.ui.platform.LocalView.current
            CommandScreenHold(awaitingCar = true)
        }
        composeTestRule.runOnIdle { assertTrue(view.keepScreenOn) }

        composeTestRule.mainClock.advanceTimeBy(GravityWatchViewModel.COMMAND_SCREEN_ON_MAX_MS + 1_000)

        composeTestRule.runOnIdle { assertFalse(view.keepScreenOn) }
    }

    @Test
    fun screenStaysOn_untilTheLastPartThatAskedForItIsGone() {
        // The diagnostic log's page and a command that waits for the car can both be up.
        var first by mutableStateOf(true)
        var second by mutableStateOf(true)
        lateinit var view: android.view.View
        composeTestRule.setContent {
            view = androidx.compose.ui.platform.LocalView.current
            if (first) KeepScreenOn()
            if (second) KeepScreenOn()
        }
        composeTestRule.runOnIdle { assertTrue(view.keepScreenOn) }

        first = false
        composeTestRule.runOnIdle { assertTrue(view.keepScreenOn) }

        second = false
        composeTestRule.runOnIdle { assertFalse(view.keepScreenOn) }
    }
}
