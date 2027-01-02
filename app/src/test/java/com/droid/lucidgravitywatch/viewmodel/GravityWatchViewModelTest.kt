package com.droid.lucidgravitywatch.viewmodel

import com.droid.lucidgravitywatch.model.BatteryPreconStatus
import com.droid.lucidgravitywatch.model.ChargeState
import com.droid.lucidgravitywatch.model.DefrostState
import com.droid.lucidgravitywatch.model.DoorState
import com.droid.lucidgravitywatch.model.GravityVehicleSnapshot
import com.droid.lucidgravitywatch.model.ClimateSeat
import com.droid.lucidgravitywatch.model.HvacPower
import com.droid.lucidgravitywatch.model.LockState
import com.droid.lucidgravitywatch.model.LucidRegion
import com.droid.lucidgravitywatch.model.LucidSession
import com.droid.lucidgravitywatch.model.PowerState
import com.droid.lucidgravitywatch.model.SeatClimateKind
import com.droid.lucidgravitywatch.model.SeatClimateMode
import com.droid.lucidgravitywatch.model.SteeringHeaterStatus
import com.droid.lucidgravitywatch.model.SteeringWheelHeaterLevel
import com.droid.lucidgravitywatch.model.WindowState
import com.droid.lucidgravitywatch.model.VehicleModel
import com.droid.lucidgravitywatch.model.WalkawayState
import com.droid.lucidgravitywatch.network.LucidApiException
import com.droid.lucidgravitywatch.network.LucidSessionExpiredException
import com.droid.lucidgravitywatch.repository.LucidVehicleRepository
import com.droid.lucidgravitywatch.repository.WakeHeldBackException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import com.droid.lucidgravitywatch.model.GearPosition
import com.droid.lucidgravitywatch.network.checkSendDeadline
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GravityWatchViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    private class FakeLucidVehicleRepository : LucidVehicleRepository {
        var restoreGate: CompletableDeferred<Unit>? = null
        var restoreCalls = 0
        var unavailableReads = 0
        override suspend fun restoreSession(): LucidSession? {
            restoreCalls++
            if (restoreCalls <= unavailableReads) {
                throw com.droid.lucidgravitywatch.storage.SecretUnavailableException(IllegalStateException())
            }
            restoreGate?.await()
            return currentSession
        }
        var currentSession: LucidSession? = null
        var useFahrenheit: Boolean = true
        var requireLock: Boolean = true
        var wakeOnOpenPref: Boolean = true
        var diagnosticLogPref: Boolean = false
        var diagnosticLogErased = 0
        var milesPref: Boolean = true
        var batteryPreconCommands = mutableListOf<BatteryPreconStatus>()
        /** Sessions passed to revokeSession (the remote sign-out). */
        val revokedSessions = mutableListOf<LucidSession>()
        /** Thrown by the next fetchVehicles call, then cleared. */
        var nextVehiclesFetchError: Throwable? = null
        /** Thrown by the next honkHorn call, then cleared. */
        var nextHornError: Throwable? = null
        /** Thrown by revokeSession when set. */
        var revokeError: Throwable? = null
        val lockStatesSent = mutableListOf<LockState>()
        var trunkCommandCount: Int = 0
        var chargePortCommandCount: Int = 0
        val windowCommandsSent = mutableListOf<Boolean>()
        val defrostCommandsSent = mutableListOf<DefrostState>()
        val maxAcCommandsSent = mutableListOf<Boolean>()
        val batteryPreconCommandsSent = mutableListOf<BatteryPreconStatus>()
        var shouldFailRequests: Boolean = false
        var flashedLightsCount: Int = 0
        var honkedHornCount: Int = 0
        var fetchVehiclesCount: Int = 0
        var fetchStateCount: Int = 0
        /** The next setMaxAc call fails, then this is cleared. */
        var maxAcFailsOnce = false
        /** Thrown by the next fetchVehicleState call, then cleared. */
        var nextStateFetchError: Throwable? = null
        /** Thrown by every fetchVehicleState call while set. */
        var everyStateFetchError: Throwable? = null
        /** When > 0, each fetchVehicleState call returns a report this much newer (an online car). */
        var advanceReportOnStateFetchMs: Long = 0L
        /** When true, WakeupVehicle is accepted but the car's state does not change. */
        var wakeHasNoEffect: Boolean = false
        var wakeCount: Int = 0
        var frunkCommandCount: Int = 0
        var climateCommandCount: Int = 0
        var chargingCommandCount: Int = 0
        var nextChargingError: Throwable? = null
        val steeringLevelsSent = mutableListOf<SteeringWheelHeaterLevel>()
        val rearHeatSent = mutableListOf<SeatClimateMode?>()
        val passengerVentSent = mutableListOf<SeatClimateMode?>()
        /** Behave like a Lucid Air: Max AC and Max Defrost also turn climate on, Max AC cools the driver seat. */
        var airClimateSideEffects = false
        var deferCloudStateUpdateOnCommand: Boolean = false
        var fetchGate: CompletableDeferred<Unit>? = null
        var currentSelectedVehicleId: String? = "veh-gravity-01"
        var extraVehicles: List<GravityVehicleSnapshot> = emptyList()
        var snapshot = GravityVehicleSnapshot(
            vehicleId = "veh-gravity-01",
            vin = "50EA1GBA7RA000101",
            nickname = "Lucid Gravity GT",
            model = VehicleModel.GRAVITY,
            variantName = "Grand Touring",
            paintColorName = "Aurora Green",
            powerState = PowerState.SLEEP,
            lockState = LockState.LOCKED,
            walkawayState = WalkawayState.ACTIVE,
            frunkState = DoorState.CLOSED,
            rearTrunkState = DoorState.CLOSED,
            chargePortState = DoorState.CLOSED,
            frontLeftDoor = DoorState.CLOSED,
            frontRightDoor = DoorState.CLOSED,
            rearLeftDoor = DoorState.CLOSED,
            rearRightDoor = DoorState.CLOSED,
            batteryPercent = 78.0,
            remainingRangeKm = 540.0,
            batteryKwh = 95.0,
            batteryCapacityKwh = 120.0,
            batteryPreconStatus = BatteryPreconStatus.OFF,
            chargeState = ChargeState.CABLE_CONNECTED,
            chargeLimitPercent = 80,
            chargeRateKw = 0.0,
            chargeRateMph = 0.0,
            sessionMinutesRemaining = 0,
            interiorTempCelsius = 20.0,
            exteriorTempCelsius = 15.0,
            targetTempCelsius = 21.0,
            windowState = WindowState.CLOSED,
            hvacPower = HvacPower.OFF,
            defrostState = DefrostState.OFF,
            maxAcEnabled = false,
            driverSeatHeatMode = SeatClimateMode.OFF,
            driverSeatVentMode = SeatClimateMode.OFF,
            passengerSeatHeatMode = SeatClimateMode.OFF,
            steeringHeaterLevel = SteeringWheelHeaterLevel.OFF,
            odometerKm = 1850.0,
            softwareVersion = "2.5.10",
            lastUpdatedMs = 1792113000000L
        )

        override fun getActiveSession(): LucidSession? = currentSession
        var demo: Boolean = false
        override fun isDemoSession(): Boolean = demo
        override fun isFahrenheitPreferred(): Boolean = useFahrenheit
        override fun setFahrenheitPreferred(fahrenheit: Boolean) {
            useFahrenheit = fahrenheit
        }

        override fun isScreenLockRequired(): Boolean = requireLock
        override fun setScreenLockRequired(required: Boolean) {
            requireLock = required
        }

        var seenWithoutLock: Boolean = false
        override fun wasSeenWithoutScreenLock(): Boolean = seenWithoutLock
        override fun setSeenWithoutScreenLock(seen: Boolean) {
            seenWithoutLock = seen
        }

        override fun isMilesPreferred(): Boolean = milesPref
        override fun setMilesPreferred(miles: Boolean) {
            milesPref = miles
        }

        override fun isWakeOnOpenEnabled(): Boolean = wakeOnOpenPref
        override fun setWakeOnOpenEnabled(enabled: Boolean) {
            wakeOnOpenPref = enabled
        }

        override fun isDiagnosticLogEnabled(): Boolean = diagnosticLogPref
        override fun setDiagnosticLogEnabled(enabled: Boolean) {
            diagnosticLogPref = enabled
        }

        override fun eraseDiagnosticLog() {
            diagnosticLogPref = false
            diagnosticLogErased++
        }

        override fun getSelectedVehicleId(): String? = currentSelectedVehicleId
        override fun setSelectedVehicleId(vehicleId: String) {
            currentSelectedVehicleId = vehicleId
        }

        var loginGate: CompletableDeferred<Unit>? = null
        var loginCalls = 0
        override suspend fun login(
            email: String,
            password: String,
            region: LucidRegion
        ): List<GravityVehicleSnapshot> {
            loginCalls++
            loginGate?.await()
            if (shouldFailRequests) throw IllegalStateException("Login failed")
            currentSession = LucidSession(
                uid = "u-1",
                idToken = "token-1",
                refreshToken = "ref-1",
                gigyaJwt = "gig-1",
                expiryTimeSec = ((System.currentTimeMillis() / 1000L) + 3600L).toInt(),
                userEmail = email,
                firstName = "Taylor",
                lastName = "Chen",
                region = region
            )
            return listOf(snapshot) + extraVehicles
        }

        /** This many of the next fetchVehicles calls answer with no cars at all. */
        var emptyListAnswers: Int = 0
        /** When set, each fetchVehicleState call returns the report time this gives (an online car). */
        var reportClock: (() -> Long)? = null

        override suspend fun fetchVehicles(): List<GravityVehicleSnapshot> {
            fetchVehiclesCount++
            fetchGate?.await()
            if (emptyListAnswers > 0) {
                emptyListAnswers--
                return emptyList()
            }
            nextVehiclesFetchError?.let {
                nextVehiclesFetchError = null
                throw it
            }
            if (shouldFailRequests) throw IllegalStateException("Fetch failed")
            return listOf(snapshot) + extraVehicles
        }

        override suspend fun fetchVehicleState(vehicle: GravityVehicleSnapshot): GravityVehicleSnapshot {
            fetchStateCount++
            fetchGate?.await()
            nextStateFetchError?.let {
                nextStateFetchError = null
                throw it
            }
            everyStateFetchError?.let { throw it }
            if (shouldFailRequests) throw IllegalStateException("Fetch failed")
            if (advanceReportOnStateFetchMs > 0L) {
                snapshot = snapshot.copy(lastUpdatedMs = snapshot.lastUpdatedMs + advanceReportOnStateFetchMs)
            }
            reportClock?.let { snapshot = snapshot.copy(lastUpdatedMs = it()) }
            return (listOf(snapshot) + extraVehicles).first { it.vehicleId == vehicle.vehicleId }
        }

        /** Thrown by the next wakeVehicle call, then cleared: the request never reaches the car. */
        var nextWakeError: Throwable? = null
        /** Thrown by every wakeVehicle call while set. */
        var everyWakeError: Throwable? = null
        var failedWakeCount: Int = 0
        /** Holds wakeVehicle open until completed. */
        var wakeGate: CompletableDeferred<Unit>? = null

        override suspend fun wakeVehicle(vehicle: GravityVehicleSnapshot): GravityVehicleSnapshot {
            wakeGate?.await()
            if (shouldFailRequests) throw IllegalStateException("Wake failed")
            nextWakeError?.let {
                nextWakeError = null
                failedWakeCount++
                throw it
            }
            everyWakeError?.let {
                failedWakeCount++
                throw it
            }
            wakeCount++
            if (!wakeHasNoEffect) {
                snapshot = snapshot.copy(powerState = PowerState.CLOUD_1)
            }
            return snapshot
        }

        var lockGate: CompletableDeferred<Unit>? = null
        /** Thrown by the next setDoorLocks call, then cleared. */
        var nextLockError: Throwable? = null
        /** Whether the car acts on a lock command whose answer is lost to [nextLockError]. */
        var lockTakesEffectDespiteError: Boolean = false

        override suspend fun setDoorLocks(
            vehicle: GravityVehicleSnapshot,
            lockState: LockState
        ): GravityVehicleSnapshot {
            lockGate?.await()
            // As the real transport does, at the last point before the command goes out.
            checkSendDeadline()
            lockStatesSent += lockState
            nextLockError?.let {
                nextLockError = null
                if (lockTakesEffectDespiteError) snapshot = snapshot.copy(lockState = lockState)
                throw it
            }
            if (!deferCloudStateUpdateOnCommand) {
                snapshot = snapshot.copy(lockState = lockState)
            }
            return vehicle.copy(lockState = lockState)
        }

        override suspend fun setFrunkState(
            vehicle: GravityVehicleSnapshot,
            doorState: DoorState
        ): GravityVehicleSnapshot {
            frunkCommandCount++
            if (!deferCloudStateUpdateOnCommand) {
                snapshot = snapshot.copy(frunkState = doorState)
            }
            return vehicle.copy(frunkState = doorState)
        }

        override suspend fun setRearTrunkState(
            vehicle: GravityVehicleSnapshot,
            doorState: DoorState
        ): GravityVehicleSnapshot {
            trunkCommandCount++
            if (!deferCloudStateUpdateOnCommand) {
                snapshot = snapshot.copy(rearTrunkState = doorState)
            }
            return vehicle.copy(rearTrunkState = doorState)
        }

        override suspend fun setChargePortState(
            vehicle: GravityVehicleSnapshot,
            doorState: DoorState
        ): GravityVehicleSnapshot {
            chargePortCommandCount++
            snapshot = snapshot.copy(chargePortState = doorState)
            return snapshot
        }

        override suspend fun setCabinTemperature(
            vehicle: GravityVehicleSnapshot,
            temperatureCelsius: Double?
        ): GravityVehicleSnapshot {
            climateCommandCount++
            if (deferCloudStateUpdateOnCommand) return vehicle
            snapshot = if (temperatureCelsius == null) {
                // On the Air, climate off also turns the seat cooling off
                snapshot.copy(
                    hvacPower = HvacPower.OFF,
                    driverSeatVentMode = if (airClimateSideEffects) SeatClimateMode.OFF else snapshot.driverSeatVentMode,
                    passengerSeatVentMode = if (airClimateSideEffects) SeatClimateMode.OFF else snapshot.passengerSeatVentMode
                )
            } else {
                snapshot.copy(
                    targetTempCelsius = temperatureCelsius,
                    hvacPower = HvacPower.PRECONDITION
                )
            }
            return snapshot
        }

        override suspend fun setDefrost(
            vehicle: GravityVehicleSnapshot,
            defrostState: DefrostState
        ): GravityVehicleSnapshot {
            defrostCommandsSent += defrostState
            snapshot = snapshot.copy(defrostState = defrostState)
            if (defrostState == DefrostState.ON && airClimateSideEffects) {
                snapshot = snapshot.copy(hvacPower = HvacPower.PRECONDITION)
            }
            return snapshot
        }

        var windowReply: GravityVehicleSnapshot? = null
        override suspend fun setAllWindows(
            vehicle: GravityVehicleSnapshot,
            vent: Boolean
        ): GravityVehicleSnapshot {
            windowCommandsSent += vent
            snapshot = windowReply ?: snapshot.copy(windowState = if (vent) WindowState.OPEN else WindowState.CLOSED)
            return snapshot
        }

        override suspend fun setAcCurrentLimit(
            vehicle: GravityVehicleSnapshot,
            amps: Int
        ): GravityVehicleSnapshot {
            snapshot = snapshot.copy(sessionAcCurrentLimitAmps = amps)
            return snapshot
        }

        override suspend fun setMaxAc(
            vehicle: GravityVehicleSnapshot,
            enabled: Boolean
        ): GravityVehicleSnapshot {
            maxAcCommandsSent += enabled
            if (maxAcFailsOnce) {
                maxAcFailsOnce = false
                throw IllegalStateException("Max AC failed")
            }
            snapshot = snapshot.copy(maxAcEnabled = enabled)
            if (enabled && airClimateSideEffects) {
                snapshot = snapshot.copy(hvacPower = HvacPower.PRECONDITION, driverSeatVentMode = SeatClimateMode.HIGH)
            }
            return snapshot
        }

        /** The front seat levels of each seat request, in order: driver heat, driver vent, passenger heat. */
        val frontSeatsSent = mutableListOf<List<SeatClimateMode?>>()
        /** Thrown by the next setSeatClimate call, then cleared: the car's seats stay as they are. */
        var nextSeatError: Throwable? = null
        /** False: a seat or steering wheel request is accepted, and the car stays as it was. */
        var seatsTakeEffect = true
        var steeringTakesEffect = true
        /** Thrown by the next setSteeringWheelHeater call, then cleared: the heater stays as it is. */
        var nextSteeringError: Throwable? = null

        override suspend fun setSeatClimate(
            vehicle: GravityVehicleSnapshot,
            driverHeat: SeatClimateMode?,
            driverVent: SeatClimateMode?,
            passengerHeat: SeatClimateMode?,
            rearHeat: SeatClimateMode?,
            passengerVent: SeatClimateMode?
        ): GravityVehicleSnapshot {
            frontSeatsSent += listOf(listOf(driverHeat, driverVent, passengerHeat))
            rearHeatSent += listOf(rearHeat)
            passengerVentSent += listOf(passengerVent)
            nextSeatError?.let {
                nextSeatError = null
                throw it
            }
            if (!seatsTakeEffect) return snapshot
            snapshot = snapshot.copy(
                driverSeatHeatMode = driverHeat ?: snapshot.driverSeatHeatMode,
                driverSeatVentMode = driverVent ?: snapshot.driverSeatVentMode,
                passengerSeatHeatMode = passengerHeat ?: snapshot.passengerSeatHeatMode,
                rearSeatHeatMode = rearHeat ?: snapshot.rearSeatHeatMode,
                passengerSeatVentMode = passengerVent ?: snapshot.passengerSeatVentMode
            )
            return snapshot
        }

        override suspend fun setSteeringWheelHeater(
            vehicle: GravityVehicleSnapshot,
            level: SteeringWheelHeaterLevel
        ): GravityVehicleSnapshot {
            steeringLevelsSent += level
            nextSteeringError?.let {
                nextSteeringError = null
                throw it
            }
            if (!steeringTakesEffect) return snapshot
            snapshot = snapshot.copy(
                steeringHeaterLevel = if (snapshot.hasOnOffSteeringHeater) snapshot.steeringHeaterLevel else level,
                steeringHeaterStatus = if (level == SteeringWheelHeaterLevel.OFF) {
                    SteeringHeaterStatus.OFF
                } else {
                    SteeringHeaterStatus.ON
                }
            )
            return snapshot
        }

        override suspend fun setBatteryPreconditioning(
            vehicle: GravityVehicleSnapshot,
            status: BatteryPreconStatus
        ): GravityVehicleSnapshot {
            batteryPreconCommandsSent += status
            if (deferCloudStateUpdateOnCommand) return vehicle
            snapshot = snapshot.copy(batteryPreconStatus = status)
            return snapshot
        }

        override suspend fun setChargeLimit(
            vehicle: GravityVehicleSnapshot,
            limitPercent: Int
        ): GravityVehicleSnapshot {
            if (deferCloudStateUpdateOnCommand) return vehicle
            snapshot = snapshot.copy(chargeLimitPercent = limitPercent)
            return snapshot
        }

        override suspend fun setChargingActive(
            vehicle: GravityVehicleSnapshot,
            active: Boolean
        ): GravityVehicleSnapshot {
            chargingCommandCount++
            nextChargingError?.let {
                nextChargingError = null
                throw it
            }
            if (deferCloudStateUpdateOnCommand) return vehicle
            snapshot = snapshot.copy(
                chargeState = if (active) ChargeState.CHARGING else ChargeState.CHARGING_STOPPED
            )
            return snapshot
        }

        override suspend fun flashLights(vehicle: GravityVehicleSnapshot) {
            if (shouldFailRequests) throw IllegalStateException("Flash failed")
            flashedLightsCount++
        }

        /** Holds honkHorn open until completed. */
        var hornGate: CompletableDeferred<Unit>? = null

        override suspend fun honkHorn(vehicle: GravityVehicleSnapshot) {
            hornGate?.await()
            nextHornError?.let {
                nextHornError = null
                throw it
            }
            if (shouldFailRequests) throw IllegalStateException("Horn failed")
            honkedHornCount++
        }

        override fun logout() {
            currentSession = null
        }

        override suspend fun revokeSession(session: LucidSession) {
            revokedSessions += session
            revokeError?.let { throw it }
        }
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun rapidSignInIsCoalescedAndLogoutCancelsPendingAttempt() = runTest {
        val repo = FakeLucidVehicleRepository()
        val gate = CompletableDeferred<Unit>()
        repo.loginGate = gate
        val vm = GravityWatchViewModel(repo)
        repeat(2) { vm.login("test@example.com", "example") }
        runCurrent()
        assertEquals(1, repo.loginCalls)
        vm.logout()
        gate.complete(Unit)
        runCurrent()
        assertFalse(vm.uiState.value.isAuthenticated)
        assertNull(vm.uiState.value.errorMessage)
        assertNull(repo.getActiveSession())
        vm.login("test@example.com", "example")
        runCurrent()
        assertTrue(vm.uiState.value.isAuthenticated)
        assertEquals(2, repo.loginCalls)
    }

    @Test
    fun loginAndControls_updateUiStateProperly() = runTest {
        val repo = FakeLucidVehicleRepository()
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isAuthenticated)

        // Blank credentials validation
        viewModel.login("", "", LucidRegion.US)
        assertNotNull(viewModel.uiState.value.errorMessage)
        viewModel.clearMessages()
        assertNull(viewModel.uiState.value.errorMessage)

        viewModel.selectRegion(LucidRegion.EU)
        assertEquals(LucidRegion.EU, viewModel.uiState.value.selectedRegion)

        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.isAuthenticated)
        assertNotNull(viewModel.uiState.value.activeVehicle)
        assertEquals(LockState.LOCKED, viewModel.uiState.value.activeVehicle?.lockState)

        // UI preferences and dial switching
        viewModel.openPage(WatchPage.CLIMATE)
        assertEquals(WatchPage.CLIMATE, viewModel.uiState.value.currentPage)
        viewModel.openPage(WatchPage.HOME)
        assertEquals(WatchPage.HOME, viewModel.uiState.value.currentPage)
        viewModel.toggleTemperatureUnit()
        assertFalse(viewModel.uiState.value.useFahrenheit)
        viewModel.toggleWatchBezelFrame()
        assertFalse(viewModel.uiState.value.watchBezelFrameEnabled)
        viewModel.selectVehicle("veh-gravity-01")

        // Car is asleep -> controls frozen and commands are ignored
        assertEquals("Car asleep", viewModel.uiState.value.controlsLockedReason)
        viewModel.toggleFrunk()
        advanceUntilIdle()
        assertEquals(0, repo.frunkCommandCount)

        // Wake vehicle -> controls unfreeze once Lucid Cloud reports the car awake
        viewModel.wakeVehicle()
        advanceUntilIdle()
        assertEquals(1, repo.wakeCount)
        viewModel.refreshVehicles()
        advanceUntilIdle()
        assertEquals(PowerState.CLOUD_1, viewModel.uiState.value.activeVehicle?.powerState)
        assertFalse(viewModel.uiState.value.areControlsLocked)

        // Toggle lock -> UNLOCKED and back -> LOCKED
        viewModel.toggleLock()
        advanceUntilIdle()
        assertEquals(LockState.UNLOCKED, viewModel.uiState.value.activeVehicle?.lockState)
        viewModel.toggleLock()
        advanceUntilIdle()
        assertEquals(LockState.LOCKED, viewModel.uiState.value.activeVehicle?.lockState)

        // Toggle Frunk -> OPEN and back -> CLOSED
        viewModel.toggleFrunk()
        advanceUntilIdle()
        assertEquals(DoorState.OPEN, viewModel.uiState.value.activeVehicle?.frunkState)
        viewModel.toggleFrunk()
        advanceUntilIdle()
        assertEquals(DoorState.CLOSED, viewModel.uiState.value.activeVehicle?.frunkState)

        // Toggle Rear Trunk -> OPEN and back -> CLOSED
        viewModel.toggleRearTrunk()
        advanceUntilIdle()
        assertEquals(DoorState.OPEN, viewModel.uiState.value.activeVehicle?.rearTrunkState)
        viewModel.toggleRearTrunk()
        advanceUntilIdle()
        assertEquals(DoorState.CLOSED, viewModel.uiState.value.activeVehicle?.rearTrunkState)

        // A Gravity's charge port door is manual: no command is sent, so nothing waits on the car
        repo.snapshot = repo.snapshot.copy(chargeState = ChargeState.NOT_CONNECTED)
        viewModel.refreshVehicles()
        advanceUntilIdle()
        viewModel.toggleChargePort()
        advanceUntilIdle()
        assertEquals(DoorState.CLOSED, viewModel.uiState.value.activeVehicle?.chargePortState)
        assertNull(viewModel.uiState.value.controlsLockedReason)

        // Toggle Charge Port on an Air -> OPEN and back -> CLOSED (unplugged; the port can't move on a cable)
        repo.snapshot = repo.snapshot.copy(model = VehicleModel.AIR)
        viewModel.refreshVehicles()
        advanceUntilIdle()
        viewModel.toggleChargePort()
        advanceUntilIdle()
        assertEquals(DoorState.OPEN, viewModel.uiState.value.activeVehicle?.chargePortState)
        viewModel.toggleChargePort()
        advanceUntilIdle()
        assertEquals(DoorState.CLOSED, viewModel.uiState.value.activeVehicle?.chargePortState)

        // With a cable connected, port commands are not sent
        repo.snapshot = repo.snapshot.copy(chargeState = ChargeState.CABLE_CONNECTED)
        viewModel.refreshVehicles()
        advanceUntilIdle()
        viewModel.toggleChargePort()
        advanceUntilIdle()
        assertEquals(DoorState.CLOSED, viewModel.uiState.value.activeVehicle?.chargePortState)
        repo.snapshot = repo.snapshot.copy(model = VehicleModel.GRAVITY)
        viewModel.refreshVehicles()
        advanceUntilIdle()

        // Toggle Climate Precondition -> PRECONDITION and back -> OFF
        viewModel.toggleClimatePrecondition()
        advanceUntilIdle()
        assertEquals(HvacPower.PRECONDITION, viewModel.uiState.value.activeVehicle?.hvacPower)
        viewModel.toggleClimatePrecondition()
        advanceUntilIdle()
        assertEquals(HvacPower.OFF, viewModel.uiState.value.activeVehicle?.hvacPower)

        // Setting the cabin temperature also turns climate on (SetCabinTemperature carries power)
        viewModel.setCabinTargetTemperature(22.0)
        advanceUntilIdle()
        assertEquals(22.0, viewModel.uiState.value.activeVehicle?.targetTempCelsius ?: 0.0, 0.01)
        assertEquals(HvacPower.PRECONDITION, viewModel.uiState.value.activeVehicle?.hvacPower)
        assertFalse(viewModel.uiState.value.areControlsLocked)

        // Toggle Defrost -> ON and back -> OFF
        viewModel.toggleDefrost()
        advanceUntilIdle()
        assertEquals(DefrostState.ON, viewModel.uiState.value.activeVehicle?.defrostState)
        viewModel.toggleDefrost()
        advanceUntilIdle()
        assertEquals(DefrostState.OFF, viewModel.uiState.value.activeVehicle?.defrostState)

        // Vent all windows, then close them
        viewModel.setAllWindows(vent = true)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.activeVehicle!!.windowsOpen)
        viewModel.setAllWindows(vent = false)
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.activeVehicle!!.windowsOpen)

        // Toggle Max AC -> on and back -> off
        viewModel.toggleMaxAc()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.activeVehicle!!.maxAcEnabled)
        viewModel.toggleMaxAc()
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.activeVehicle!!.maxAcEnabled)

        // Steering wheel tap on a car with heater levels -> LEVEL_3 (taps go High first)
        viewModel.tapSteeringWheel()
        advanceUntilIdle()
        assertEquals(
            SteeringWheelHeaterLevel.LEVEL_3,
            viewModel.uiState.value.activeVehicle?.steeringHeaterLevel
        )

        // Charge rate 40 A, clamped to the 10 A minimum below it
        viewModel.setChargeCurrentLimit(40)
        advanceUntilIdle()
        assertEquals(40, viewModel.uiState.value.activeVehicle!!.sessionAcCurrentLimitAmps)
        viewModel.setChargeCurrentLimit(4)
        advanceUntilIdle()
        assertEquals(GravityWatchViewModel.MIN_CHARGE_CURRENT_AMPS, viewModel.uiState.value.activeVehicle!!.sessionAcCurrentLimitAmps)
        assertFalse(viewModel.uiState.value.areControlsLocked)

        // Adjust Charge Limit to 90%
        viewModel.setChargeLimit(90)
        advanceUntilIdle()
        assertEquals(90, viewModel.uiState.value.activeVehicle?.chargeLimitPercent)

        // Toggle Charging -> CHARGING and back -> STOPPED
        viewModel.toggleCharging()
        advanceUntilIdle()
        assertEquals(ChargeState.CHARGING, viewModel.uiState.value.activeVehicle?.chargeState)
        viewModel.toggleCharging()
        advanceUntilIdle()
        assertEquals(ChargeState.CHARGING_STOPPED, viewModel.uiState.value.activeVehicle?.chargeState)

        // Toggle Battery Preconditioning -> ON and back -> OFF
        viewModel.toggleBatteryPreconditioning()
        advanceUntilIdle()
        assertEquals(
            BatteryPreconStatus.ON,
            viewModel.uiState.value.activeVehicle?.batteryPreconStatus
        )
        viewModel.toggleBatteryPreconditioning()
        advanceUntilIdle()
        assertEquals(
            BatteryPreconStatus.OFF,
            viewModel.uiState.value.activeVehicle?.batteryPreconStatus
        )

        // Flash lights & honk horn
        viewModel.flashLights()
        advanceUntilIdle()
        assertEquals(1, repo.flashedLightsCount)

        viewModel.honkHorn()
        advanceUntilIdle()
        assertEquals(1, repo.honkedHornCount)

        // Error handling branch
        repo.shouldFailRequests = true
        viewModel.wakeVehicle()
        advanceUntilIdle()
        assertNotNull(viewModel.uiState.value.errorMessage)

        // Logout
        viewModel.logout()
        assertFalse(viewModel.uiState.value.isAuthenticated)
    }

    @Test
    fun oldPollCannotUndoPostCommandStateOrFreshness() = runTest {
        for (failure in listOf(false, true)) {
            val repo = awakeUnlockableRepo()
            val vm = GravityWatchViewModel(repo)
            vm.login("test@example.com", "fake")
            runCurrent()
            val gate = CompletableDeferred<Unit>()
            repo.fetchGate = gate
            vm.setInteractivePowerState(true)
            runCurrent()
            val before = repo.snapshot
            repo.fetchGate = null
            vm.toggleLock()
            runCurrent()
            assertEquals(LockState.UNLOCKED, vm.uiState.value.activeVehicle?.lockState)
            repo.snapshot = before
            repo.shouldFailRequests = failure
            gate.complete(Unit)
            runCurrent()
            assertEquals(LockState.UNLOCKED, vm.uiState.value.activeVehicle?.lockState)
            assertTrue(vm.uiState.value.hasFreshTelemetry)
            assertFalse(vm.uiState.value.areControlsLocked)
            vm.suspendPolling()
        }
    }

    @Test
    fun changingCarsOrSigningOutCancelsWorkWaitingToSend() = runTest {
        for (transition in listOf("select", "refresh", "logout")) {
            val repo = awakeUnlockableRepo()
            val second = repo.snapshot.copy(vehicleId = "second")
            repo.extraVehicles = listOf(second)
            val vm = GravityWatchViewModel(repo)
            vm.login("test@example.com", "fake")
            runCurrent()
            val gate = CompletableDeferred<Unit>()
            repo.lockGate = gate
            vm.toggleLock()
            runCurrent()
            assertTrue(vm.uiState.value.isCommandPending)
            when (transition) {
                "select" -> vm.selectVehicle(second.vehicleId)
                "refresh" -> {
                    repo.snapshot = second
                    repo.extraVehicles = emptyList()
                    vm.refreshVehicles()
                }
                else -> vm.logout()
            }
            runCurrent()
            gate.complete(Unit)
            runCurrent()
            assertTrue(transition, repo.lockStatesSent.isEmpty())
            assertFalse(vm.uiState.value.isCommandPending)
            assertNull(vm.uiState.value.awaitingVehicleStateLabel)
            if (transition != "logout") assertEquals(second.vehicleId, vm.uiState.value.activeVehicle?.vehicleId)
        }
    }

    @Test
    fun multipleVehicles_requireOneTimeSelection_andSwapResetsPendingState() = runTest {
        val repo = FakeLucidVehicleRepository().apply {
            currentSelectedVehicleId = null
            snapshot = snapshot.copy(powerState = PowerState.CLOUD_1)
            extraVehicles = listOf(
                snapshot.copy(vehicleId = "veh-air-02", nickname = "PE GT", model = VehicleModel.AIR)
            )
        }
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        advanceUntilIdle()

        // No saved choice with two vehicles -> selector shown, nothing controllable
        assertTrue(viewModel.uiState.value.needsVehicleSelection)
        assertNull(viewModel.uiState.value.activeVehicle)
        viewModel.toggleFrunk()
        advanceUntilIdle()
        assertEquals(0, repo.frunkCommandCount)

        // One-time choice is saved and survives refreshes
        viewModel.selectVehicle("veh-air-02")
        assertEquals("veh-air-02", repo.currentSelectedVehicleId)
        assertFalse(viewModel.uiState.value.needsVehicleSelection)
        assertEquals("PE GT", viewModel.uiState.value.activeVehicle?.nickname)
        viewModel.refreshVehicles()
        advanceUntilIdle()
        assertEquals("veh-air-02", viewModel.uiState.value.activeVehicle?.vehicleId)

        // Swap button reopens the selector; cancel keeps the current car
        viewModel.openVehicleSelector()
        assertTrue(viewModel.uiState.value.needsVehicleSelection)
        viewModel.cancelVehicleSelection()
        assertFalse(viewModel.uiState.value.needsVehicleSelection)
        assertEquals("veh-air-02", viewModel.uiState.value.activeVehicle?.vehicleId)

        // Swapping while a command awaits confirmation drops it and unfreezes the new car
        repo.deferCloudStateUpdateOnCommand = true
        viewModel.toggleFrunk()
        runCurrent()
        assertTrue(viewModel.uiState.value.areControlsLocked)
        viewModel.openVehicleSelector()
        viewModel.selectVehicle("veh-gravity-01")
        assertEquals("veh-gravity-01", repo.currentSelectedVehicleId)
        assertFalse(viewModel.uiState.value.areControlsLocked)
    }

    @Test
    fun chargingCar_inSleepCharge_withAdvancingReports_isReachable_andNotWokenRepeatedly() = runTest {
        // Seen live on a Gravity: SLEEP_CHARGE throughout, but a new report every 1-3 seconds
        val repo = FakeLucidVehicleRepository().apply {
            snapshot = snapshot.copy(powerState = PowerState.SLEEP_CHARGE, chargeState = ChargeState.EVSE_NOT_READY)
            advanceReportOnStateFetchMs = 1_500L
            wakeHasNoEffect = true
        }
        val viewModel = GravityWatchViewModel.Factory(repo) { testScheduler.currentTime }
            .create(GravityWatchViewModel::class.java)
        try {
            viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
            runCurrent()

            viewModel.setInteractivePowerState(true)
            runCurrent()
            // First poll only sets the baseline report time -> one wake request, still frozen
            assertEquals(1, repo.wakeCount)
            assertEquals("Waking car…", viewModel.uiState.value.controlsLockedReason)

            // One new report is not enough...
            advanceTimeBy(1_000L)
            runCurrent()
            assertTrue(viewModel.uiState.value.areControlsLocked)

            // ...two new reports 1.5 s apart make the car reachable while it still says SLEEP_CHARGE
            advanceTimeBy(1_000L)
            runCurrent()
            assertEquals(PowerState.SLEEP_CHARGE, viewModel.uiState.value.activeVehicle?.powerState)
            assertTrue(viewModel.uiState.value.hasLiveReports)
            assertFalse(viewModel.uiState.value.areControlsLocked)
            assertFalse(viewModel.uiState.value.isWakingVehicle)
            assertEquals(GravityWatchViewModel.IDLE_POLL_INTERVAL_MS, viewModel.uiState.value.currentPollIntervalMs)

            // While the reports keep coming, no further wake requests are sent
            advanceTimeBy(90_000L)
            runCurrent()
            assertEquals(1, repo.wakeCount)
            assertFalse(viewModel.uiState.value.areControlsLocked)

            // If the car stops reporting, it is no longer treated as reachable and is woken again
            repo.advanceReportOnStateFetchMs = 0L
            advanceTimeBy(GravityWatchViewModel.LIVE_REPORT_STALE_AFTER_MS + 3_000L)
            runCurrent()
            assertFalse(viewModel.uiState.value.hasLiveReports)
            assertEquals("Waking car…", viewModel.uiState.value.controlsLockedReason)
            assertEquals(2, repo.wakeCount)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun sleepingCar_occasionalCheckIns_doNotCountAsLiveReports() = runTest {
        val repo = FakeLucidVehicleRepository().apply {
            wakeHasNoEffect = true // stays in SLEEP
        }
        val viewModel = GravityWatchViewModel.Factory(repo) { testScheduler.currentTime }
            .create(GravityWatchViewModel::class.java)
        try {
            viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
            runCurrent()
            viewModel.setInteractivePowerState(true)
            runCurrent()
            advanceTimeBy(20_000L)
            runCurrent()
            assertEquals("Waking car…", viewModel.uiState.value.controlsLockedReason)

            // A single check-in moves the report time once -> still not reachable
            repo.snapshot = repo.snapshot.copy(lastUpdatedMs = repo.snapshot.lastUpdatedMs + 150_000L)
            advanceTimeBy(5_000L)
            runCurrent()
            assertFalse(viewModel.uiState.value.hasLiveReports)
            assertTrue(viewModel.uiState.value.areControlsLocked)

            // The next check-in minutes later is too far apart to count either
            repo.snapshot = repo.snapshot.copy(lastUpdatedMs = repo.snapshot.lastUpdatedMs + 150_000L)
            advanceTimeBy(5_000L)
            runCurrent()
            assertFalse(viewModel.uiState.value.hasLiveReports)
            assertEquals("Waking car…", viewModel.uiState.value.controlsLockedReason)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun undocumentedAndUnknownPowerStates_doNotLeaveTheWatchWaiting() = runTest {
        // State 13 (seen on a Gravity) is treated as awake without needing reports
        val gravity = FakeLucidVehicleRepository().apply {
            snapshot = snapshot.copy(powerState = PowerState.UNDOCUMENTED_13, powerStateCode = 13)
        }
        val gravityVm = GravityWatchViewModel.Factory(gravity) { testScheduler.currentTime }
            .create(GravityWatchViewModel::class.java)
        try {
            gravityVm.login("owner@lucidmotors.com", "password123", LucidRegion.US)
            gravityVm.setInteractivePowerState(true)
            runCurrent()
            assertFalse(gravityVm.uiState.value.areControlsLocked)
            assertEquals(0, gravity.wakeCount)
        } finally {
            gravityVm.suspendPolling()
        }

        // An unrecognised value becomes UNKNOWN; live reports still make the car reachable
        val unknown = FakeLucidVehicleRepository().apply {
            snapshot = snapshot.copy(powerState = PowerState.UNKNOWN, powerStateCode = 42)
            advanceReportOnStateFetchMs = 2_000L
            wakeHasNoEffect = true
        }
        val unknownVm = GravityWatchViewModel.Factory(unknown) { testScheduler.currentTime }
            .create(GravityWatchViewModel::class.java)
        try {
            unknownVm.login("owner@lucidmotors.com", "password123", LucidRegion.US)
            unknownVm.setInteractivePowerState(true)
            runCurrent()
            advanceTimeBy(3_000L) // baseline poll + two new reports
            runCurrent()
            assertFalse(unknownVm.uiState.value.areControlsLocked)
            assertEquals(42, unknownVm.uiState.value.activeVehicle?.powerStateCode)
        } finally {
            unknownVm.suspendPolling()
        }
    }

    @Test
    fun singleVehicle_withNoSavedChoice_isUsedAutomatically() = runTest {
        val repo = FakeLucidVehicleRepository().apply {
            currentSelectedVehicleId = null
            snapshot = snapshot.copy(powerState = PowerState.CLOUD_1)
        }
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        try {
            viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
            runCurrent()

            assertFalse(viewModel.uiState.value.needsVehicleSelection)
            assertEquals("veh-gravity-01", viewModel.uiState.value.activeVehicle?.vehicleId)
            assertFalse(viewModel.uiState.value.areControlsLocked)

            viewModel.setInteractivePowerState(true)
            runCurrent()
            assertEquals(1, repo.fetchStateCount) // polls the single car directly
            viewModel.honkHorn()
            runCurrent()
            assertEquals(1, repo.honkedHornCount)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun resumeDuringColdRestoreStartsOneListReadAndOnePollingLoop() = runTest {
        val repo = awakeUnlockableRepo()
        repo.login("test@example.com", "fake", LucidRegion.US)
        val gate = CompletableDeferred<Unit>()
        repo.restoreGate = gate
        val vm = GravityWatchViewModel(repo)
        vm.setInteractivePowerState(true)
        vm.setInteractivePowerState(true)
        runCurrent()
        assertTrue(vm.uiState.value.isRestoringSession)
        assertEquals(0, repo.fetchVehiclesCount)
        gate.complete(Unit)
        runCurrent()
        assertFalse(vm.uiState.value.isRestoringSession)
        assertTrue(vm.uiState.value.isAuthenticated)
        assertEquals(1, repo.restoreCalls)
        assertEquals(1, repo.fetchVehiclesCount)
        advanceTimeBy(GravityWatchViewModel.IDLE_POLL_INTERVAL_MS)
        runCurrent()
        assertEquals(1, repo.fetchStateCount)
        vm.suspendPolling()
    }

    @Test
    fun restoredSession_fetchesVehicleListOnce_beforePollingTheCar() = runTest {
        val repo = FakeLucidVehicleRepository().apply {
            snapshot = snapshot.copy(powerState = PowerState.CLOUD_1)
        }
        repo.login("owner@lucidmotors.com", "password123", LucidRegion.US) // saved session
        val listGate = CompletableDeferred<Unit>()
        repo.fetchGate = listGate

        // App start: restoring the session starts the vehicle-list fetch...
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        // ...and becoming interactive must not start a second one while it is in flight
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            assertEquals(1, repo.fetchVehiclesCount)

            repo.fetchGate = null
            listGate.complete(Unit)
            runCurrent()
            assertEquals(1, repo.fetchVehiclesCount)
            assertNotNull(viewModel.uiState.value.activeVehicle)

            // Later polls use the per-car state call
            advanceTimeBy(GravityWatchViewModel.IDLE_POLL_INTERVAL_MS)
            runCurrent()
            assertEquals(1, repo.fetchVehiclesCount)
            assertTrue(repo.fetchStateCount >= 1)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun vehicleSelector_doesNotRefetchVehicleList_whileWaitingForAChoice() = runTest {
        // Found during the Apple Watch port: the selector re-fetched GetUserVehicles every poll
        val repo = FakeLucidVehicleRepository().apply {
            currentSelectedVehicleId = null
            snapshot = snapshot.copy(powerState = PowerState.CLOUD_1)
            extraVehicles = listOf(
                snapshot.copy(vehicleId = "veh-air-02", nickname = "PE GT", model = VehicleModel.AIR)
            )
        }
        repo.login("owner@lucidmotors.com", "password123", LucidRegion.US) // saved session
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            assertTrue(viewModel.uiState.value.needsVehicleSelection)
            assertEquals(1, repo.fetchVehiclesCount)

            // A minute on the selector: no more list fetches, and no car to poll
            advanceTimeBy(60_000L)
            runCurrent()
            assertEquals(1, repo.fetchVehiclesCount)
            assertEquals(0, repo.fetchStateCount)

            // Picking a car starts polling that car's state
            viewModel.selectVehicle("veh-air-02")
            advanceTimeBy(GravityWatchViewModel.IDLE_POLL_INTERVAL_MS)
            runCurrent()
            assertEquals(1, repo.fetchVehiclesCount)
            assertTrue(repo.fetchStateCount >= 1)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun interactivePolling_wakesSleepingCar_pollsFastAfterCommand_slowsInAmbient_andStopsWhenSuspended() = runTest {
        val repo = FakeLucidVehicleRepository().apply {
            deferCloudStateUpdateOnCommand = true
        }
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        runCurrent()

        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        // Car is asleep, but the watch is not interactive yet -> not woken, controls frozen
        assertEquals(0, repo.wakeCount)
        assertEquals("Car asleep", viewModel.uiState.value.controlsLockedReason)

        // 1. Interactive -> polls the selected car (GetVehicleState) immediately, yellow dot while in flight
        val gate = CompletableDeferred<Unit>()
        repo.fetchGate = gate
        viewModel.setInteractivePowerState(true)
        runCurrent()
        assertTrue(viewModel.uiState.value.isPolling)
        assertEquals(1, repo.fetchStateCount)
        assertEquals(0, repo.fetchVehiclesCount)

        // Poll finds the car asleep -> wake sent, polling every second while waking
        repo.fetchGate = null
        gate.complete(Unit)
        runCurrent()
        assertFalse(viewModel.uiState.value.isPolling)
        assertEquals(1, repo.wakeCount)
        assertEquals("Waking car…", viewModel.uiState.value.controlsLockedReason)
        assertEquals(1_000L, viewModel.uiState.value.currentPollIntervalMs)

        // 2. Next poll sees the car awake -> controls unfreeze, idle polling every 3 seconds
        advanceTimeBy(1_000L)
        runCurrent()
        assertEquals(2, repo.fetchStateCount)
        assertFalse(viewModel.uiState.value.areControlsLocked)
        assertEquals(3_000L, viewModel.uiState.value.currentPollIntervalMs)

        advanceTimeBy(2_999L)
        runCurrent()
        assertEquals(2, repo.fetchStateCount)
        advanceTimeBy(1L)
        runCurrent()
        assertEquals(3, repo.fetchStateCount)

        // 3. Press Frunk -> command sent, controls freeze, immediate check, then every second
        viewModel.toggleFrunk()
        runCurrent()
        assertEquals(1, repo.frunkCommandCount)
        assertEquals(4, repo.fetchStateCount) // post-command fetch
        assertEquals("Opening Frunk…", viewModel.uiState.value.controlsLockedReason)
        assertEquals(1_000L, viewModel.uiState.value.currentPollIntervalMs)
        // No optimistic update: the displayed state is what Lucid Cloud reports
        assertEquals(DoorState.CLOSED, viewModel.uiState.value.activeVehicle?.frunkState)

        // Further presses are ignored while frozen
        viewModel.toggleFrunk()
        runCurrent()
        assertEquals(1, repo.frunkCommandCount)

        advanceTimeBy(1_000L)
        runCurrent()
        assertEquals(5, repo.fetchStateCount)
        assertTrue(viewModel.uiState.value.areControlsLocked)

        // Cloud now reflects frunk OPEN -> the next one-second poll unfreezes the controls
        repo.snapshot = repo.snapshot.copy(frunkState = DoorState.OPEN, batteryPercent = 82.0)
        advanceTimeBy(1_000L)
        runCurrent()
        assertEquals(6, repo.fetchStateCount)
        assertEquals(DoorState.OPEN, viewModel.uiState.value.activeVehicle?.frunkState)
        assertEquals(82.0, viewModel.uiState.value.activeVehicle?.batteryPercent ?: 0.0, 0.01)
        assertFalse(viewModel.uiState.value.areControlsLocked)

        // After the 10-second fast window, polling returns to every 3 seconds
        advanceTimeBy(GravityWatchViewModel.FAST_POLL_WINDOW_MS)
        runCurrent()
        assertEquals(3_000L, viewModel.uiState.value.currentPollIntervalMs)
        val idleCount = repo.fetchStateCount
        advanceTimeBy(3_000L)
        runCurrent()
        assertEquals(idleCount + 1, repo.fetchStateCount)

        // 4. Ambient (display dimmed) -> polls every 30 seconds without the yellow dot
        viewModel.setInteractivePowerState(false)
        runCurrent()
        assertTrue(viewModel.uiState.value.isAmbient)
        assertFalse(viewModel.uiState.value.isPolling)
        advanceTimeBy(3_000L) // the pending interactive tick must be rescheduled
        runCurrent()
        val ambientCount = repo.fetchStateCount
        assertEquals(30_000L, viewModel.uiState.value.currentPollIntervalMs)

        // Exactly one poll per 30 seconds from here on, with no yellow dot while in flight
        advanceTimeBy(30_000L)
        runCurrent()
        assertEquals(ambientCount + 1, repo.fetchStateCount)
        val ambientGate = CompletableDeferred<Unit>()
        repo.fetchGate = ambientGate
        advanceTimeBy(30_000L)
        runCurrent()
        assertEquals(ambientCount + 2, repo.fetchStateCount)
        assertFalse(viewModel.uiState.value.isPolling)
        repo.fetchGate = null
        ambientGate.complete(Unit)
        runCurrent()

        // 5. Suspending polling (activity stopped) stops the loop entirely
        viewModel.suspendPolling()
        runCurrent()
        assertFalse(viewModel.uiState.value.isInteractive)
        assertFalse(viewModel.uiState.value.isAmbient)
        val suspendedCount = repo.fetchStateCount
        advanceTimeBy(120_000L)
        runCurrent()
        assertEquals(suspendedCount, repo.fetchStateCount)
        // Only GetVehicleState was polled; the vehicle list came from login
        assertEquals(0, repo.fetchVehiclesCount)
    }

    @Test
    fun rateLimitDoesNotAccelerateAmbientOrAllowImmediateResume() = runTest {
        val repo = awakeUnlockableRepo()
        val vm = GravityWatchViewModel(repo)
        vm.login("test@example.com", "fake")
        runCurrent()
        repo.nextStateFetchError = LucidApiException(8, "slow down")
        vm.setInteractivePowerState(true)
        runCurrent()
        vm.setInteractivePowerState(false)
        runCurrent()
        assertEquals(30_000L, vm.uiState.value.currentPollIntervalMs)
        advanceTimeBy(29_999)
        runCurrent()
        assertEquals(1, repo.fetchStateCount)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(2, repo.fetchStateCount)
        vm.setInteractivePowerState(true)
        runCurrent()
        assertEquals(2, repo.fetchStateCount)
        advanceTimeBy(15_000)
        runCurrent()
        assertEquals(3, repo.fetchStateCount)
        vm.suspendPolling()
    }

    @Test
    fun rateLimitedPoll_showsShortMessage_andBacksOffUntilBackoffEnds() = runTest {
        val repo = FakeLucidVehicleRepository().apply {
            snapshot = snapshot.copy(powerState = PowerState.CLOUD_1)
        }
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()

        repo.nextStateFetchError = LucidApiException(8, "Lucid Cloud API Error (8): gRPC status code 8")
        viewModel.setInteractivePowerState(true)
        runCurrent()
        assertTrue(viewModel.uiState.value.isRateLimited)
        assertEquals("Rate limited, retrying", viewModel.uiState.value.errorMessage)
        assertTrue(viewModel.uiState.value.areControlsLocked)
        assertEquals(GravityWatchViewModel.RATE_LIMITED_POLL_INTERVAL_MS, viewModel.uiState.value.currentPollIntervalMs)

        // Next (slow) poll succeeds -> message clears, but polling stays slow until the backoff ends
        advanceTimeBy(GravityWatchViewModel.RATE_LIMITED_POLL_INTERVAL_MS)
        runCurrent()
        assertFalse(viewModel.uiState.value.isRateLimited)
        assertNull(viewModel.uiState.value.errorMessage)
        assertFalse(viewModel.uiState.value.areControlsLocked)
        assertEquals(GravityWatchViewModel.RATE_LIMITED_POLL_INTERVAL_MS, viewModel.uiState.value.currentPollIntervalMs)

        advanceTimeBy(GravityWatchViewModel.RATE_LIMIT_BACKOFF_MS)
        runCurrent()
        assertEquals(GravityWatchViewModel.IDLE_POLL_INTERVAL_MS, viewModel.uiState.value.currentPollIntervalMs)
        viewModel.suspendPolling()
    }

    @Test
    fun frunkCommand_notConfirmedByCar_unfreezesControlsWithErrorAfterTimeout() = runTest {
        val repo = FakeLucidVehicleRepository().apply {
            deferCloudStateUpdateOnCommand = true
            snapshot = snapshot.copy(powerState = PowerState.CLOUD_1)
        }
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            assertFalse(viewModel.uiState.value.areControlsLocked)

            viewModel.toggleFrunk()
            runCurrent()
            assertEquals("Opening Frunk…", viewModel.uiState.value.controlsLockedReason)

            advanceTimeBy(GravityWatchViewModel.STATE_CONFIRMATION_TIMEOUT_MS - 1)
            runCurrent()
            assertTrue(viewModel.uiState.value.areControlsLocked)

            advanceTimeBy(1L)
            runCurrent()
            assertFalse(viewModel.uiState.value.areControlsLocked)
            assertEquals("Opening Frunk not confirmed by car", viewModel.uiState.value.errorMessage)
            assertEquals(DoorState.CLOSED, viewModel.uiState.value.activeVehicle?.frunkState)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun climateCommand_keepsControlsFrozenUntilCarReportsClimateOn() = runTest {
        val repo = FakeLucidVehicleRepository().apply {
            deferCloudStateUpdateOnCommand = true
            snapshot = snapshot.copy(powerState = PowerState.CLOUD_1)
        }
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()

            viewModel.setCabinTargetTemperature(23.0)
            runCurrent()
            assertEquals(1, repo.climateCommandCount)
            assertEquals("Starting Climate…", viewModel.uiState.value.controlsLockedReason)

            // A poll that still shows climate off keeps the controls frozen
            advanceTimeBy(GravityWatchViewModel.FAST_POLL_INTERVAL_MS)
            runCurrent()
            assertTrue(viewModel.uiState.value.areControlsLocked)

            // The car reports climate on at roughly the requested temperature -> confirmed
            repo.snapshot = repo.snapshot.copy(hvacPower = HvacPower.ON, targetTempCelsius = 23.0)
            advanceTimeBy(GravityWatchViewModel.FAST_POLL_INTERVAL_MS)
            runCurrent()
            assertFalse(viewModel.uiState.value.areControlsLocked)
            assertNull(viewModel.uiState.value.errorMessage)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun airSteeringHeater_togglesOnAndOff_usingLevel2ForOn() = runTest {
        val repo = FakeLucidVehicleRepository().apply {
            snapshot = snapshot.copy(
                model = VehicleModel.AIR,
                powerState = PowerState.CLOUD_1,
                steeringHeaterLevel = SteeringWheelHeaterLevel.UNKNOWN,
                steeringHeaterStatus = SteeringHeaterStatus.OFF
            )
        }
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        advanceUntilIdle()

        viewModel.tapSteeringWheel()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.activeVehicle!!.isSteeringHeaterOn)
        assertFalse(viewModel.uiState.value.areControlsLocked)

        viewModel.tapSteeringWheel()
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.activeVehicle!!.isSteeringHeaterOn)
        assertEquals(
            listOf(SteeringWheelHeaterLevel.LEVEL_2, SteeringWheelHeaterLevel.OFF),
            repo.steeringLevelsSent
        )
    }

    private fun seatTestRepo() = FakeLucidVehicleRepository().apply {
        snapshot = snapshot.copy(
            powerState = PowerState.CLOUD_1,
            driverSeatHeatMode = SeatClimateMode.OFF,
            driverSeatVentMode = SeatClimateMode.OFF,
            passengerSeatHeatMode = SeatClimateMode.OFF,
            passengerSeatVentMode = SeatClimateMode.OFF,
            rearSeatHeatMode = SeatClimateMode.OFF,
            hasHeatedRearSeats = true,
            hasVentilatedFrontSeats = true
        )
    }

    @Test
    fun seatTaps_areQueuedAndSentAsOneCommandOnceTapsStop() = runTest {
        val repo = seatTestRepo()
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        advanceUntilIdle()

        // Driver: Off -> High -> Med. Rear: Off -> High. Shown at once, nothing sent yet.
        viewModel.tapSeat(ClimateSeat.DRIVER, SeatClimateKind.HEAT)
        viewModel.tapSeat(ClimateSeat.DRIVER, SeatClimateKind.HEAT)
        viewModel.tapSeat(ClimateSeat.REAR, SeatClimateKind.HEAT)
        val draft = viewModel.uiState.value.seatDraft!!
        assertEquals(SeatClimateMode.MEDIUM, draft.driverHeat)
        assertEquals(SeatClimateMode.HIGH, draft.rearHeat)
        advanceTimeBy(GravityWatchViewModel.SEAT_TAP_SETTLE_MS - 500)
        runCurrent()
        assertTrue(repo.rearHeatSent.isEmpty())

        // Another tap restarts the wait
        viewModel.tapSeat(ClimateSeat.PASSENGER, SeatClimateKind.COOL)
        advanceTimeBy(GravityWatchViewModel.SEAT_TAP_SETTLE_MS - 100)
        runCurrent()
        assertTrue(repo.rearHeatSent.isEmpty())

        advanceUntilIdle()
        assertEquals(listOf(SeatClimateMode.HIGH), repo.rearHeatSent)
        assertEquals(listOf(SeatClimateMode.HIGH), repo.passengerVentSent)
        val car = viewModel.uiState.value.activeVehicle!!
        assertEquals(SeatClimateMode.MEDIUM, car.driverSeatHeatMode)
        assertEquals(SeatClimateMode.HIGH, car.rearSeatHeatMode)
        assertEquals(SeatClimateMode.HIGH, car.passengerSeatVentMode)
        // Confirmed by the car: the draft is gone and the controls are free again
        assertNull(viewModel.uiState.value.seatDraft)
        assertFalse(viewModel.uiState.value.areControlsLocked)
    }

    @Test
    fun seatTaps_backToTheCarsLevel_sendNothing() = runTest {
        val repo = seatTestRepo()
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        advanceUntilIdle()

        // High, Med, Low, Off: a full cycle ends where the car already is
        repeat(4) { viewModel.tapSeat(ClimateSeat.DRIVER, SeatClimateKind.HEAT) }
        advanceUntilIdle()
        assertTrue(repo.rearHeatSent.isEmpty())
        assertNull(viewModel.uiState.value.seatDraft)
    }

    @Test
    fun coolingAHeatedSeat_turnsItsHeatOff() = runTest {
        val repo = seatTestRepo().apply {
            snapshot = snapshot.copy(driverSeatHeatMode = SeatClimateMode.HIGH)
        }
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        advanceUntilIdle()

        viewModel.tapSeat(ClimateSeat.DRIVER, SeatClimateKind.COOL)
        advanceUntilIdle()
        val car = viewModel.uiState.value.activeVehicle!!
        assertEquals(SeatClimateMode.HIGH, car.driverSeatVentMode)
        assertEquals(SeatClimateMode.OFF, car.driverSeatHeatMode)
        // Unchanged rear heat and passenger cooling are not sent
        assertEquals(listOf<SeatClimateMode?>(null), repo.rearHeatSent)
        assertEquals(listOf<SeatClimateMode?>(null), repo.passengerVentSent)
    }

    private fun airClimateRepo(climateOn: Boolean = false) = seatTestRepo().apply {
        airClimateSideEffects = true
        snapshot = snapshot.copy(
            hvacPower = if (climateOn) HvacPower.ON else HvacPower.OFF,
            maxAcEnabled = false,
            defrostState = DefrostState.OFF
        )
    }

    @Test
    fun maxAcOff_leavesClimateAsItIs_andNeverSwitchesItOff() = runTest {
        val repo = airClimateRepo()
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        advanceUntilIdle()

        viewModel.toggleMaxAc()
        advanceUntilIdle()
        var car = viewModel.uiState.value.activeVehicle!!
        assertTrue(car.maxAcEnabled)
        assertTrue(car.hvacPower.isActive)
        assertEquals(SeatClimateMode.HIGH, car.driverSeatVentMode)

        // Off: only Max AC is told to stop. Climate stays as the car has it, as in Lucid's app:
        // the watch cannot know who is in the car by now, so it never sends "climate off" itself.
        val climateCommandsBefore = repo.climateCommandCount
        viewModel.toggleMaxAc()
        advanceUntilIdle()
        car = viewModel.uiState.value.activeVehicle!!
        assertFalse(car.maxAcEnabled)
        assertTrue(car.hvacPower.isActive)
        assertEquals(climateCommandsBefore, repo.climateCommandCount)
        assertFalse(viewModel.uiState.value.areControlsLocked)
        assertNull(viewModel.uiState.value.errorMessage)
    }

    @Test
    fun maxAcOff_leavesClimateOn_whenItWasOnBefore() = runTest {
        val repo = airClimateRepo(climateOn = true)
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        advanceUntilIdle()

        viewModel.toggleMaxAc()
        advanceUntilIdle()
        val climateCommandsBefore = repo.climateCommandCount
        viewModel.toggleMaxAc()
        advanceUntilIdle()
        val car = viewModel.uiState.value.activeVehicle!!
        assertFalse(car.maxAcEnabled)
        assertTrue(car.hvacPower.isActive)
        assertEquals(climateCommandsBefore, repo.climateCommandCount)
    }

    @Test
    fun maxAcOff_leavesClimateOn_whenTheUserChangedClimateMeanwhile() = runTest {
        val repo = airClimateRepo()
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        advanceUntilIdle()

        viewModel.toggleMaxAc()
        advanceUntilIdle()
        viewModel.setCabinTargetTemperature(20.0)
        advanceUntilIdle()
        viewModel.toggleMaxAc()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.activeVehicle!!.hvacPower.isActive)
    }

    @Test
    fun defrostOff_leavesClimateAsItIs_andNeverSwitchesItOff() = runTest {
        val repo = airClimateRepo()
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        advanceUntilIdle()

        viewModel.toggleDefrost()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.activeVehicle!!.hvacPower.isActive)
        val climateCommandsBefore = repo.climateCommandCount
        viewModel.toggleDefrost()
        advanceUntilIdle()
        assertEquals(DefrostState.OFF, viewModel.uiState.value.activeVehicle!!.defrostState)
        assertTrue(viewModel.uiState.value.activeVehicle!!.hvacPower.isActive)
        assertEquals(climateCommandsBefore, repo.climateCommandCount)

        // The same when defrost was turned on elsewhere
        repo.snapshot = repo.snapshot.copy(defrostState = DefrostState.ON, hvacPower = HvacPower.PRECONDITION)
        viewModel.refreshVehicles()
        advanceUntilIdle()
        viewModel.toggleDefrost()
        advanceUntilIdle()
        assertEquals(DefrostState.OFF, viewModel.uiState.value.activeVehicle!!.defrostState)
        assertTrue(viewModel.uiState.value.activeVehicle!!.hvacPower.isActive)
    }

    @Test
    fun startCharging_releasesControlsAtPreparing_butKeepsPollingFastUntilCharging() = runTest {
        val repo = FakeLucidVehicleRepository().apply {
            snapshot = snapshot.copy(powerState = PowerState.CLOUD_1, chargeState = ChargeState.CABLE_CONNECTED)
            deferCloudStateUpdateOnCommand = true
        }
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        advanceUntilIdle()
        viewModel.setInteractivePowerState(true)
        try {
            runCurrent()
            viewModel.toggleCharging()
            runCurrent()
            assertTrue(viewModel.uiState.value.areControlsLocked)

            // The car starts preparing: the command is taken, the controls are free again...
            repo.snapshot = repo.snapshot.copy(chargeState = ChargeState.CHARGER_PREPARATION)
            advanceTimeBy(GravityWatchViewModel.FAST_POLL_INTERVAL_MS)
            runCurrent()
            assertFalse(viewModel.uiState.value.areControlsLocked)

            // ...but polling stays fast past the usual window while it prepares
            advanceTimeBy(GravityWatchViewModel.FAST_POLL_WINDOW_MS + 5_000)
            runCurrent()
            assertEquals(GravityWatchViewModel.FAST_POLL_INTERVAL_MS, viewModel.uiState.value.currentPollIntervalMs)

            // Charging: back to the normal interval
            repo.snapshot = repo.snapshot.copy(chargeState = ChargeState.CHARGING)
            advanceTimeBy(GravityWatchViewModel.FAST_POLL_INTERVAL_MS)
            runCurrent()
            assertEquals(GravityWatchViewModel.IDLE_POLL_INTERVAL_MS, viewModel.uiState.value.currentPollIntervalMs)
        } finally {
            viewModel.suspendPolling()
        }
    }

    /** Dean's 12:14 wake: state 12 then MONITOR, with a false port OPEN for ~7 s of report time. */
    @Test
    fun gravityWake_keepsPollingFastAndPortClosedUntilReportsSettle() = runTest {
        val repo = FakeLucidVehicleRepository().apply {
            snapshot = snapshot.copy(
                powerState = PowerState.SLEEP,
                frunkState = DoorState.UNKNOWN,
                rearTrunkState = DoorState.UNKNOWN,
                chargePortState = DoorState.CLOSED,
                chargeState = ChargeState.NOT_CONNECTED
            )
            wakeHasNoEffect = true
        }
        val wakeMs = repo.snapshot.lastUpdatedMs + 200_000L
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        advanceUntilIdle()
        viewModel.setInteractivePowerState(true)
        try {
            runCurrent()
            assertEquals(1, repo.wakeCount)
            assertEquals(GravityWatchViewModel.FAST_POLL_INTERVAL_MS, viewModel.uiState.value.currentPollIntervalMs)

            fun step(power: PowerState, frunk: DoorState, trunk: DoorState, port: DoorState, atMs: Long) {
                repo.snapshot = repo.snapshot.copy(
                    powerState = power,
                    powerStateCode = power.protoValue,
                    frunkState = frunk,
                    rearTrunkState = trunk,
                    chargePortState = port,
                    lastUpdatedMs = wakeMs + atMs
                )
                advanceTimeBy(GravityWatchViewModel.FAST_POLL_INTERVAL_MS)
                runCurrent()
            }

            // State 12 is "awake", which used to end fast polling; the OPEN is a placeholder
            step(PowerState.UNDOCUMENTED_12, DoorState.UNKNOWN, DoorState.UNKNOWN, DoorState.OPEN, 0)
            assertTrue(viewModel.uiState.value.areControlsLocked)
            viewModel.setLock(LockState.UNLOCKED)
            runCurrent()
            assertTrue(repo.lockStatesSent.isEmpty())
            assertEquals(DoorState.CLOSED, viewModel.uiState.value.activeVehicle?.chargePortState)
            assertEquals(GravityWatchViewModel.FAST_POLL_INTERVAL_MS, viewModel.uiState.value.currentPollIntervalMs)

            // Frunk and trunk known, port still falsely OPEN: still held, still fast
            step(PowerState.MONITOR, DoorState.CLOSED, DoorState.CLOSED, DoorState.OPEN, 4_088)
            assertEquals(DoorState.CLOSED, viewModel.uiState.value.activeVehicle?.chargePortState)
            assertEquals(GravityWatchViewModel.FAST_POLL_INTERVAL_MS, viewModel.uiState.value.currentPollIntervalMs)

            // The car reports CLOSED: settled, back to the idle interval
            step(PowerState.MONITOR, DoorState.CLOSED, DoorState.CLOSED, DoorState.CLOSED, 7_253)
            assertFalse(viewModel.uiState.value.areControlsLocked)
            assertEquals(DoorState.CLOSED, viewModel.uiState.value.activeVehicle?.chargePortState)
            assertEquals(GravityWatchViewModel.IDLE_POLL_INTERVAL_MS, viewModel.uiState.value.currentPollIntervalMs)

            // A port opened later is shown on the next poll
            repo.snapshot = repo.snapshot.copy(chargePortState = DoorState.OPEN, lastUpdatedMs = wakeMs + 9_000)
            advanceTimeBy(GravityWatchViewModel.IDLE_POLL_INTERVAL_MS)
            runCurrent()
            assertEquals(DoorState.OPEN, viewModel.uiState.value.activeVehicle?.chargePortState)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun gravityWake_neverSettling_fastPollingStopsAtCap() = runTest {
        val repo = FakeLucidVehicleRepository().apply {
            snapshot = snapshot.copy(powerState = PowerState.SLEEP, chargeState = ChargeState.NOT_CONNECTED)
            wakeHasNoEffect = true
        }
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        advanceUntilIdle()
        viewModel.setInteractivePowerState(true)
        try {
            runCurrent()
            // Stuck in state 12: never settles
            repo.snapshot = repo.snapshot.copy(
                powerState = PowerState.UNDOCUMENTED_12,
                powerStateCode = 12,
                chargePortState = DoorState.OPEN
            )
            repo.advanceReportOnStateFetchMs = 1_000L
            advanceTimeBy(GravityWatchViewModel.FAST_POLL_INTERVAL_MS)
            runCurrent()
            assertEquals(GravityWatchViewModel.FAST_POLL_INTERVAL_MS, viewModel.uiState.value.currentPollIntervalMs)

            advanceTimeBy(GravityWatchViewModel.WAKE_SETTLE_MAX_MS)
            runCurrent()
            assertEquals(GravityWatchViewModel.IDLE_POLL_INTERVAL_MS, viewModel.uiState.value.currentPollIntervalMs)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun startCharging_isIgnoredWithoutChargeCable() = runTest {
        val repo = FakeLucidVehicleRepository().apply {
            snapshot = snapshot.copy(powerState = PowerState.CLOUD_1, chargeState = ChargeState.NOT_CONNECTED)
        }
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        advanceUntilIdle()

        viewModel.toggleCharging()
        advanceUntilIdle()
        assertEquals(0, repo.chargingCommandCount)
        assertFalse(viewModel.uiState.value.areControlsLocked)
    }

    @Test
    fun commandConfirmedWhileScreenWasOff_showsConfirmedStateOnReturn_withoutTimeoutError() = runTest {
        val repo = FakeLucidVehicleRepository().apply {
            deferCloudStateUpdateOnCommand = true
            snapshot = snapshot.copy(powerState = PowerState.CLOUD_1)
        }
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            viewModel.toggleFrunk()
            runCurrent()

            // Wrist lowered: the activity stops and polling is suspended
            advanceTimeBy(5_000L)
            viewModel.suspendPolling()
            runCurrent()
            // The car opens the frunk while the screen is off
            repo.snapshot = repo.snapshot.copy(frunkState = DoorState.OPEN)

            // Five minutes with the screen off: the timeout does not run down
            advanceTimeBy(5 * 60_000L)
            runCurrent()
            assertNull(viewModel.uiState.value.errorMessage)
            assertEquals("Opening Frunk…", viewModel.uiState.value.controlsLockedReason)

            // Raising the wrist polls immediately and confirms
            viewModel.setInteractivePowerState(true)
            runCurrent()
            assertEquals(DoorState.OPEN, viewModel.uiState.value.activeVehicle?.frunkState)
            assertFalse(viewModel.uiState.value.areControlsLocked)
            assertNull(viewModel.uiState.value.errorMessage)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun confirmationTimeout_countsOnlyTimeWhileAppIsPolling() = runTest {
        val repo = FakeLucidVehicleRepository().apply {
            deferCloudStateUpdateOnCommand = true // the car never confirms
            snapshot = snapshot.copy(powerState = PowerState.CLOUD_1)
        }
        val viewModel = GravityWatchViewModel(repo, elapsedRealtimeMs = { testScheduler.currentTime })
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            viewModel.toggleFrunk()
            runCurrent()

            // Stop partway through a second and repeat the stop after the app has gone idle.
            advanceTimeBy(30_375L)
            viewModel.suspendPolling()
            advanceTimeBy(90_000L)
            viewModel.suspendPolling()
            runCurrent()
            assertTrue(viewModel.uiState.value.areControlsLocked)
            assertNull(viewModel.uiState.value.errorMessage)

            // Exactly 14,625 ms remain, including time spent in ambient mode.
            viewModel.setInteractivePowerState(true)
            runCurrent()
            advanceTimeBy(7_000L)
            viewModel.setInteractivePowerState(false)
            advanceTimeBy(7_624L)
            runCurrent()
            assertTrue(viewModel.uiState.value.areControlsLocked)
            advanceTimeBy(1L)
            runCurrent()
            // The wait is over. (The screen is dimmed here, so it reads "Reading car status…".)
            assertNull(viewModel.uiState.value.commandLockedReason)
            assertEquals("Opening Frunk not confirmed by car", viewModel.uiState.value.errorMessage)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun failedTelemetryFetch_freezesControlsUntilNextSuccessfulFetch() = runTest {
        val repo = FakeLucidVehicleRepository().apply {
            snapshot = snapshot.copy(powerState = PowerState.CLOUD_1)
        }
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.areControlsLocked)

        repo.shouldFailRequests = true
        viewModel.refreshVehicles()
        advanceUntilIdle()
        assertEquals("Reading car status…", viewModel.uiState.value.controlsLockedReason)
        viewModel.honkHorn()
        advanceUntilIdle()
        assertEquals(0, repo.honkedHornCount)

        repo.shouldFailRequests = false
        viewModel.refreshVehicles()
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.areControlsLocked)
        viewModel.honkHorn()
        advanceUntilIdle()
        assertEquals(1, repo.honkedHornCount)
    }

    @Test
    fun logout_signsOutOnTheWatchAtOnce_thenEndsTheSessionAtLucid() = runTest {
        val repo = FakeLucidVehicleRepository()
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        advanceUntilIdle()
        val signedIn = repo.currentSession
        assertNotNull(signedIn)

        viewModel.logout()

        // Signed out locally without waiting for the network...
        assertFalse(viewModel.uiState.value.isAuthenticated)
        assertNull(repo.currentSession)
        assertTrue(repo.revokedSessions.isEmpty())
        // ...then Lucid is told to end that session.
        advanceUntilIdle()
        assertEquals(listOf(signedIn), repo.revokedSessions)
    }

    @Test
    fun logout_staysSignedOutWithoutAnError_whenLucidCannotBeReached() = runTest {
        val repo = FakeLucidVehicleRepository().apply { revokeError = IllegalStateException("offline") }
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        advanceUntilIdle()

        viewModel.logout()
        advanceUntilIdle()

        assertEquals(1, repo.revokedSessions.size)
        assertFalse(viewModel.uiState.value.isAuthenticated)
        assertNull(viewModel.uiState.value.errorMessage)
    }

    @Test
    fun expiredSignIn_returnsToTheSignInScreenWithAMessage_andStopsPolling() = runTest {
        val repo = FakeLucidVehicleRepository().apply {
            snapshot = snapshot.copy(powerState = PowerState.CLOUD_1)
        }
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            assertTrue(viewModel.uiState.value.isAuthenticated)

            repo.nextStateFetchError = LucidSessionExpiredException()
            advanceTimeBy(GravityWatchViewModel.IDLE_POLL_INTERVAL_MS + 1)
            runCurrent()

            assertFalse(viewModel.uiState.value.isAuthenticated)
            assertEquals(GravityWatchViewModel.SESSION_EXPIRED_MESSAGE, viewModel.uiState.value.errorMessage)
            assertNull(repo.currentSession)
            assertTrue(viewModel.uiState.value.vehicles.isEmpty())

            // Nothing keeps asking Lucid with a session that no longer works.
            val fetches = repo.fetchStateCount + repo.fetchVehiclesCount
            advanceTimeBy(60_000L)
            runCurrent()
            assertEquals(fetches, repo.fetchStateCount + repo.fetchVehiclesCount)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun expiredSignIn_duringACommand_returnsToTheSignInScreen() = runTest {
        val repo = FakeLucidVehicleRepository().apply {
            snapshot = snapshot.copy(powerState = PowerState.CLOUD_1)
        }
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.areControlsLocked)

        repo.nextHornError = LucidSessionExpiredException()
        viewModel.honkHorn()
        advanceUntilIdle()

        assertEquals(0, repo.honkedHornCount)
        assertFalse(viewModel.uiState.value.isAuthenticated)
        assertNull(repo.currentSession)
        assertEquals(GravityWatchViewModel.SESSION_EXPIRED_MESSAGE, viewModel.uiState.value.errorMessage)
    }

    private fun awakeUnlockableRepo() = FakeLucidVehicleRepository().apply {
        snapshot = snapshot.copy(
            model = VehicleModel.AIR,
            powerState = PowerState.CLOUD_1,
            lockState = LockState.LOCKED,
            chargeState = ChargeState.NOT_CONNECTED
        )
    }

    @Test
    fun watchWithoutScreenLock_mayNotOpenTheCar_butMayStillCloseAndLockIt() = runTest {
        val repo = awakeUnlockableRepo()
        val viewModel = GravityWatchViewModel.Factory(repo, isDeviceSecure = { false })
            .create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.requireScreenLock)
        assertFalse(viewModel.uiState.value.areControlsLocked)

        // Every command that opens the car up is refused, with the reason on screen.
        val openingCommands = listOf<() -> Unit>(
            viewModel::toggleLock,
            viewModel::toggleFrunk,
            viewModel::toggleRearTrunk,
            viewModel::toggleChargePort,
            { viewModel.setAllWindows(true) }
        )
        openingCommands.forEach { command ->
            viewModel.clearMessages()
            command()
            advanceUntilIdle()
            assertEquals(GravityWatchViewModel.SCREEN_LOCK_NEEDED_MESSAGE, viewModel.uiState.value.errorMessage)
            assertFalse(viewModel.uiState.value.areControlsLocked)
        }
        assertTrue(repo.lockStatesSent.isEmpty())
        assertEquals(0, repo.frunkCommandCount)
        assertEquals(0, repo.trunkCommandCount)
        assertEquals(0, repo.chargePortCommandCount)
        assertTrue(repo.windowCommandsSent.isEmpty())

        // Securing the car is never blocked.
        repo.snapshot = repo.snapshot.copy(
            lockState = LockState.UNLOCKED,
            frunkState = DoorState.OPEN,
            windowState = WindowState.OPEN
        )
        viewModel.refreshVehicles()
        advanceUntilIdle()
        viewModel.clearMessages()
        viewModel.toggleLock()
        advanceUntilIdle()
        viewModel.toggleFrunk()
        advanceUntilIdle()
        viewModel.setAllWindows(false)
        advanceUntilIdle()
        assertEquals(listOf(LockState.LOCKED), repo.lockStatesSent)
        assertEquals(1, repo.frunkCommandCount)
        assertEquals(listOf(false), repo.windowCommandsSent)
        assertNull(viewModel.uiState.value.errorMessage)
    }

    @Test
    fun watchWithScreenLock_mayOpenTheCar() = runTest {
        val repo = awakeUnlockableRepo()
        val viewModel = GravityWatchViewModel.Factory(repo, isDeviceSecure = { true })
            .create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        advanceUntilIdle()

        viewModel.toggleLock()
        advanceUntilIdle()

        assertEquals(listOf(LockState.UNLOCKED), repo.lockStatesSent)
    }

    @Test
    fun screenLockRequirement_canBeTurnedOffInSettings_andIsRemembered() = runTest {
        val repo = awakeUnlockableRepo()
        val viewModel = GravityWatchViewModel.Factory(repo, isDeviceSecure = { false })
            .create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        advanceUntilIdle()

        viewModel.toggleScreenLockRequired()
        assertFalse(viewModel.uiState.value.requireScreenLock)
        assertFalse(repo.requireLock)

        viewModel.toggleLock()
        advanceUntilIdle()
        assertEquals(listOf(LockState.UNLOCKED), repo.lockStatesSent)

        // The choice outlives a sign-out.
        viewModel.logout()
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.requireScreenLock)
    }

    @Test
    fun commandError_staysOnScreenThroughSuccessfulPolls_thenClears() = runTest {
        val repo = FakeLucidVehicleRepository().apply {
            snapshot = snapshot.copy(powerState = PowerState.CLOUD_1)
        }
        val viewModel = GravityWatchViewModel.Factory(repo) { testScheduler.currentTime }
            .create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()

            repo.nextHornError = LucidApiException(14, "unavailable")
            viewModel.honkHorn()
            runCurrent()
            assertEquals("Honking horn not confirmed by car", viewModel.uiState.value.errorMessage)

            // Polls keep succeeding; the error is still there to be read.
            val fetchesBefore = repo.fetchStateCount
            advanceTimeBy(GravityWatchViewModel.COMMAND_ERROR_HOLD_MS - 1_000L)
            runCurrent()
            assertTrue(repo.fetchStateCount > fetchesBefore)
            assertEquals("Honking horn not confirmed by car", viewModel.uiState.value.errorMessage)

            // After the hold the next successful poll clears it.
            advanceTimeBy(1_000L + GravityWatchViewModel.IDLE_POLL_INTERVAL_MS)
            runCurrent()
            assertNull(viewModel.uiState.value.errorMessage)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun commandFeedback_reportsConfirmedFailedAndNeverConfirmedCommands() = runTest {
        val repo = FakeLucidVehicleRepository().apply {
            snapshot = snapshot.copy(powerState = PowerState.CLOUD_1)
        }
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        val feedback = mutableListOf<CommandFeedback>()
        val collector = launch { viewModel.commandFeedback.collect { feedback += it } }
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()

            // The car does what was asked.
            viewModel.setFrunkOpen(true)
            runCurrent()
            assertEquals(listOf(CommandFeedback.CONFIRMED), feedback)

            // Lucid refuses the command.
            repo.nextHornError = LucidApiException(14, "unavailable")
            viewModel.honkHorn()
            runCurrent()
            assertEquals(listOf(CommandFeedback.CONFIRMED, CommandFeedback.FAILED), feedback)

            // The command is accepted but the car never reports the change.
            repo.deferCloudStateUpdateOnCommand = true
            viewModel.setFrunkOpen(false)
            runCurrent()
            assertEquals(2, feedback.size)
            advanceTimeBy(GravityWatchViewModel.STATE_CONFIRMATION_TIMEOUT_MS)
            runCurrent()
            assertEquals(
                listOf(CommandFeedback.CONFIRMED, CommandFeedback.FAILED, CommandFeedback.FAILED),
                feedback
            )
        } finally {
            viewModel.suspendPolling()
            collector.cancel()
        }
    }

    @Test
    fun explicitCommands_sendNothingWhenTheCarIsAlreadyInThatState() = runTest {
        val repo = awakeUnlockableRepo().apply {
            snapshot = snapshot.copy(chargeState = ChargeState.CABLE_CONNECTED)
        }
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.areControlsLocked)

        // Locked, frunk and trunk closed, plugged in but not charging.
        viewModel.setLock(LockState.LOCKED)
        viewModel.setFrunkOpen(false)
        viewModel.setRearTrunkOpen(false)
        viewModel.setCharging(false)
        viewModel.setLock(LockState.UNKNOWN)
        advanceUntilIdle()

        assertTrue(repo.lockStatesSent.isEmpty())
        assertEquals(0, repo.frunkCommandCount)
        assertEquals(0, repo.trunkCommandCount)
        assertEquals(0, repo.chargingCommandCount)
        assertFalse(viewModel.uiState.value.areControlsLocked)
        assertNull(viewModel.uiState.value.errorMessage)

        // The same calls with a state the car is not in are sent.
        viewModel.setLock(LockState.UNLOCKED)
        advanceUntilIdle()
        viewModel.setRearTrunkOpen(true)
        advanceUntilIdle()
        assertEquals(listOf(LockState.UNLOCKED), repo.lockStatesSent)
        assertEquals(1, repo.trunkCommandCount)
    }

    @Test
    fun comingBackToTheApp_withAnOldCarState_freezesControlsUntilItIsRefreshed() = runTest {
        val repo = FakeLucidVehicleRepository().apply {
            snapshot = snapshot.copy(powerState = PowerState.CLOUD_1)
        }
        val viewModel = GravityWatchViewModel.Factory(repo) { testScheduler.currentTime }
            .create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            assertFalse(viewModel.uiState.value.areControlsLocked)

            // A short look away keeps the controls usable on return.
            viewModel.suspendPolling()
            advanceTimeBy(GravityWatchViewModel.TELEMETRY_STALE_AFTER_MS - 1_000L)
            repo.fetchGate = CompletableDeferred()
            viewModel.setInteractivePowerState(true)
            runCurrent()
            assertFalse(viewModel.uiState.value.areControlsLocked)
            repo.fetchGate?.complete(Unit)
            repo.fetchGate = null
            runCurrent()

            // Away for a minute: someone may have unlocked or opened the car meanwhile.
            viewModel.suspendPolling()
            advanceTimeBy(60_000L)
            repo.snapshot = repo.snapshot.copy(lockState = LockState.UNLOCKED)
            val gate = CompletableDeferred<Unit>()
            repo.fetchGate = gate
            viewModel.setInteractivePowerState(true)
            runCurrent()
            assertEquals("Reading car status…", viewModel.uiState.value.controlsLockedReason)
            viewModel.toggleLock()
            runCurrent()
            assertTrue(repo.lockStatesSent.isEmpty())

            gate.complete(Unit)
            repo.fetchGate = null
            runCurrent()
            assertFalse(viewModel.uiState.value.areControlsLocked)
            assertEquals(LockState.UNLOCKED, viewModel.uiState.value.activeVehicle?.lockState)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun httpLevelFailure_isShownWithItsHttpCode() = runTest {
        val repo = FakeLucidVehicleRepository().apply {
            snapshot = snapshot.copy(powerState = PowerState.CLOUD_1)
        }
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        advanceUntilIdle()

        repo.nextVehiclesFetchError = LucidApiException(2, "Lucid Cloud HTTP 500", httpStatus = 500)
        viewModel.refreshVehicles()
        advanceUntilIdle()
        assertEquals("Cloud error HTTP 500", viewModel.uiState.value.errorMessage)

        repo.nextVehiclesFetchError = LucidApiException(13, "unreadable")
        viewModel.refreshVehicles()
        advanceUntilIdle()
        assertEquals("Bad reply from cloud", viewModel.uiState.value.errorMessage)
    }

    @Test
    fun hungPoll_isAbandoned_andPollingCarriesOn() = runTest {
        val repo = FakeLucidVehicleRepository().apply {
            snapshot = snapshot.copy(powerState = PowerState.CLOUD_1)
        }
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            assertFalse(viewModel.uiState.value.areControlsLocked)

            // The next request gets no answer at all.
            repo.fetchGate = CompletableDeferred()
            advanceTimeBy(GravityWatchViewModel.IDLE_POLL_INTERVAL_MS)
            runCurrent()
            val fetchesWhileHung = repo.fetchStateCount
            advanceTimeBy(GravityWatchViewModel.POLL_TIMEOUT_MS - 1)
            runCurrent()
            assertNull(viewModel.uiState.value.errorMessage)

            advanceTimeBy(1)
            runCurrent()
            assertEquals("Network timed out", viewModel.uiState.value.errorMessage)
            assertEquals("Reading car status…", viewModel.uiState.value.controlsLockedReason)

            // The loop was not stuck behind it: the next poll goes out and succeeds.
            repo.fetchGate = null
            advanceTimeBy(GravityWatchViewModel.IDLE_POLL_INTERVAL_MS)
            runCurrent()
            assertTrue(repo.fetchStateCount > fetchesWhileHung)
            assertNull(viewModel.uiState.value.errorMessage)
            assertFalse(viewModel.uiState.value.areControlsLocked)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun pollsThatKeepFailing_areSpacedOut_andGoBackToNormalOnSuccess() = runTest {
        val repo = FakeLucidVehicleRepository().apply {
            snapshot = snapshot.copy(powerState = PowerState.CLOUD_1)
        }
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()

            // Lucid Cloud is down for two minutes. Unthrottled that is 40 polls.
            repo.shouldFailRequests = true
            val before = repo.fetchStateCount
            advanceTimeBy(120_000L)
            runCurrent()
            val failedPolls = repo.fetchStateCount - before
            assertTrue("polled $failedPolls times while failing", failedPolls in 5..9)
            assertEquals(
                GravityWatchViewModel.MAX_FAILURE_BACKOFF_MS,
                viewModel.uiState.value.currentPollIntervalMs
            )

            // Back up: the next poll succeeds and the normal pace returns.
            repo.shouldFailRequests = false
            advanceTimeBy(GravityWatchViewModel.MAX_FAILURE_BACKOFF_MS)
            runCurrent()
            assertNull(viewModel.uiState.value.errorMessage)
            val recovered = repo.fetchStateCount
            advanceTimeBy(GravityWatchViewModel.IDLE_POLL_INTERVAL_MS * 3)
            runCurrent()
            assertEquals(recovered + 3, repo.fetchStateCount)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun onePollLostToThePassingFault_isAskedAgainInASecond_withoutFreezingOrAnError() = runTest {
        val repo = FakeLucidVehicleRepository().apply {
            snapshot = snapshot.copy(powerState = PowerState.CLOUD_1)
        }
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            // Balanced polling waits three seconds between polls.
            assertEquals(GravityWatchViewModel.IDLE_POLL_INTERVAL_MS, viewModel.uiState.value.currentPollIntervalMs)

            // Lucid Cloud drops one request.
            repo.nextStateFetchError = LucidApiException(14, "unavailable")
            val before = repo.fetchStateCount
            advanceTimeBy(GravityWatchViewModel.IDLE_POLL_INTERVAL_MS)
            runCurrent()
            assertEquals(before + 1, repo.fetchStateCount)
            assertNull(viewModel.uiState.value.errorMessage)
            assertFalse(viewModel.uiState.value.areControlsLocked)

            // It is asked again a second later, not three, and that answer is taken as usual.
            advanceTimeBy(GravityWatchViewModel.FAST_POLL_INTERVAL_MS)
            runCurrent()
            assertEquals(before + 2, repo.fetchStateCount)
            assertNull(viewModel.uiState.value.errorMessage)
            assertFalse(viewModel.uiState.value.areControlsLocked)
            assertEquals(GravityWatchViewModel.IDLE_POLL_INTERVAL_MS, viewModel.uiState.value.currentPollIntervalMs)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun twoPollsLostInARow_areReported_andFreezeTheControls() = runTest {
        val repo = FakeLucidVehicleRepository().apply {
            snapshot = snapshot.copy(powerState = PowerState.CLOUD_1)
        }
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()

            repo.nextStateFetchError = java.io.IOException("connection reset")
            advanceTimeBy(GravityWatchViewModel.IDLE_POLL_INTERVAL_MS)
            runCurrent()
            assertNull(viewModel.uiState.value.errorMessage)

            repo.nextStateFetchError = java.io.IOException("connection reset")
            advanceTimeBy(GravityWatchViewModel.FAST_POLL_INTERVAL_MS)
            runCurrent()
            assertEquals("Network error", viewModel.uiState.value.errorMessage)
            assertEquals("Reading car status…", viewModel.uiState.value.controlsLockedReason)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun aRefusedPoll_isReportedAtOnce() = runTest {
        val repo = FakeLucidVehicleRepository().apply {
            snapshot = snapshot.copy(powerState = PowerState.CLOUD_1)
        }
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()

            // Not a passing fault: asking again would only be refused again.
            repo.nextStateFetchError = LucidApiException(7, "permission denied")
            advanceTimeBy(GravityWatchViewModel.IDLE_POLL_INTERVAL_MS)
            runCurrent()
            assertEquals("Not permitted", viewModel.uiState.value.errorMessage)
            assertEquals("Reading car status…", viewModel.uiState.value.controlsLockedReason)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun aLostPoll_doesNotKeepOldStateUsablePastItsAge() = runTest {
        val repo = FakeLucidVehicleRepository().apply {
            snapshot = snapshot.copy(powerState = PowerState.CLOUD_1)
        }
        var now = 0L
        val viewModel = GravityWatchViewModel.Factory(repo, elapsedRealtimeMs = { now })
            .create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            assertFalse(viewModel.uiState.value.areControlsLocked)

            // One request is lost without a word to the wearer...
            repo.nextStateFetchError = java.net.SocketTimeoutException("timeout")
            advanceTimeBy(GravityWatchViewModel.IDLE_POLL_INTERVAL_MS)
            runCurrent()
            assertFalse(viewModel.uiState.value.areControlsLocked)
            assertNull(viewModel.uiState.value.errorMessage)

            // ...but the state it left on screen still ages: no command is sent on it once it is
            // older than the limit.
            now = GravityWatchViewModel.TELEMETRY_STALE_AFTER_MS + 1
            viewModel.honkHorn()
            runCurrent()
            assertEquals(0, repo.honkedHornCount)
            assertEquals("Reading car status…", viewModel.uiState.value.controlsLockedReason)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun unlockWhoseAnswerIsLost_butTheCarUnlocks_isReportedConfirmed_notFailed() = runTest {
        val repo = awakeUnlockableRepo()
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        val feedback = mutableListOf<CommandFeedback>()
        val collector = launch { viewModel.commandFeedback.collect { feedback += it } }
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()

            // Lucid took the command, the car unlocks, but the answer never reaches the watch.
            repo.nextLockError = java.net.SocketTimeoutException("timeout")
            repo.lockTakesEffectDespiteError = true
            viewModel.setLock(LockState.UNLOCKED)
            runCurrent()

            assertEquals(listOf(LockState.UNLOCKED), repo.lockStatesSent)
            assertEquals(LockState.UNLOCKED, viewModel.uiState.value.activeVehicle?.lockState)
            assertEquals(listOf(CommandFeedback.CONFIRMED), feedback)
            assertNull(viewModel.uiState.value.errorMessage)
            assertFalse(viewModel.uiState.value.areControlsLocked)
            assertEquals(
                CommandOutcome("Unlocking doors", CommandResult.CONFIRMED),
                viewModel.uiState.value.recentCommands.first()
            )
        } finally {
            viewModel.suspendPolling()
            collector.cancel()
        }
    }

    @Test
    fun unlockWhoseAnswerIsLost_andTheCarStaysLocked_isReportedNotConfirmed_afterAShorterWait() = runTest {
        val repo = awakeUnlockableRepo()
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        val feedback = mutableListOf<CommandFeedback>()
        val collector = launch { viewModel.commandFeedback.collect { feedback += it } }
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()

            repo.nextLockError = java.io.IOException("stream was reset")
            viewModel.setLock(LockState.UNLOCKED)
            runCurrent()

            // Not called a failure yet: the car is watched, at the fast pace.
            assertTrue(feedback.isEmpty())
            assertNull(viewModel.uiState.value.errorMessage)
            assertEquals("Unlocking doors…", viewModel.uiState.value.controlsLockedReason)
            assertEquals(
                GravityWatchViewModel.FAST_POLL_INTERVAL_MS,
                viewModel.uiState.value.currentPollIntervalMs
            )

            advanceTimeBy(GravityWatchViewModel.UNANSWERED_COMMAND_CONFIRMATION_MS)
            runCurrent()
            assertEquals(listOf(CommandFeedback.FAILED), feedback)
            assertEquals("Unlocking doors not confirmed by car", viewModel.uiState.value.errorMessage)
            assertFalse(viewModel.uiState.value.areControlsLocked)
            assertEquals(
                CommandOutcome("Unlocking doors", CommandResult.UNCONFIRMED),
                viewModel.uiState.value.recentCommands.first()
            )
            // Sent once: a command is never repeated by the app.
            assertEquals(listOf(LockState.UNLOCKED), repo.lockStatesSent)
        } finally {
            viewModel.suspendPolling()
            collector.cancel()
        }
    }

    @Test
    fun unlockThatLucidRefuses_orThatNeverLeftTheWatch_isStillReportedFailedAtOnce() = runTest {
        val repo = awakeUnlockableRepo()
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()

            repo.nextLockError = LucidApiException(7, "permission denied")
            viewModel.setLock(LockState.UNLOCKED)
            runCurrent()
            assertEquals("Unlocking doors failed: Not permitted", viewModel.uiState.value.errorMessage)
            assertFalse(viewModel.uiState.value.areControlsLocked)

            viewModel.clearMessages()
            repo.nextLockError = java.net.UnknownHostException("no route")
            viewModel.setLock(LockState.UNLOCKED)
            runCurrent()
            assertEquals("Unlocking doors failed: No internet", viewModel.uiState.value.errorMessage)
            assertFalse(viewModel.uiState.value.areControlsLocked)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun wakeRequestThatFails_isSentAgainInSeconds_notAfterHalfAMinute() = runTest {
        val repo = FakeLucidVehicleRepository()
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        // Fails the wake-up that opening the app sends.
        repo.nextWakeError = java.io.IOException("connection reset")
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            assertEquals(1, repo.failedWakeCount)
            assertEquals(0, repo.wakeCount)
            assertEquals("Waking car…", viewModel.uiState.value.controlsLockedReason)

            advanceTimeBy(GravityWatchViewModel.WAKE_FAILED_RETRY_MS + GravityWatchViewModel.FAST_POLL_INTERVAL_MS)
            runCurrent()
            assertEquals(1, repo.wakeCount)
            assertFalse(viewModel.uiState.value.areControlsLocked)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun unlockAnsweredByAGatewayError_isWatchedForItsEffect_notCalledFailed() = runTest {
        val repo = awakeUnlockableRepo()
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        val feedback = mutableListOf<CommandFeedback>()
        val collector = launch { viewModel.commandFeedback.collect { feedback += it } }
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()

            // A gateway in front of Lucid's service gave up (HTTP 504); the service had the command.
            repo.nextLockError = LucidApiException(14, "Lucid Cloud HTTP 504", httpStatus = 504)
            repo.lockTakesEffectDespiteError = true
            viewModel.setLock(LockState.UNLOCKED)
            runCurrent()

            assertEquals(listOf(CommandFeedback.CONFIRMED), feedback)
            assertNull(viewModel.uiState.value.errorMessage)
            assertEquals(LockState.UNLOCKED, viewModel.uiState.value.activeVehicle?.lockState)
        } finally {
            viewModel.suspendPolling()
            collector.cancel()
        }
    }

    @Test
    fun chargingCarOnBalancedPolling_staysReachable_andIsWokenOnce() = runTest {
        // SLEEP_CHARGE throughout, a new report every 1.5 s of car time.
        val start = 1792113000000L
        val repo = FakeLucidVehicleRepository().apply {
            snapshot = snapshot.copy(powerState = PowerState.SLEEP_CHARGE, chargeState = ChargeState.CHARGING)
            wakeHasNoEffect = true
            reportClock = { start + (testScheduler.currentTime / 1_500L) * 1_500L }
        }
        val viewModel = GravityWatchViewModel.Factory(repo) { testScheduler.currentTime }
            .create(GravityWatchViewModel::class.java)
        try {
            viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
            runCurrent()
            viewModel.setInteractivePowerState(true)
            runCurrent()
            advanceTimeBy(5_000L)
            runCurrent()
            assertTrue(viewModel.uiState.value.hasLiveReports)
            assertEquals(1, repo.wakeCount)

            // Three minutes on screen at the balanced 3-second pace.
            repeat(60) {
                advanceTimeBy(GravityWatchViewModel.IDLE_POLL_INTERVAL_MS)
                runCurrent()
                assertTrue("live after ${testScheduler.currentTime} ms", viewModel.uiState.value.hasLiveReports)
                assertFalse(viewModel.uiState.value.areControlsLocked)
            }
            assertEquals(GravityWatchViewModel.IDLE_POLL_INTERVAL_MS, viewModel.uiState.value.currentPollIntervalMs)
            assertEquals(1, repo.wakeCount)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun sleepingCarsCheckInsMinutesApart_areNotLiveReports_howeverSlowlyTheWatchReads() {
        var clock = 0L
        val tracker = LiveReportTracker { clock }
        // Read every ten seconds; the car checks in every two and a half minutes.
        var report = 1_000L
        assertFalse(tracker.observe("car", report))
        repeat(3) {
            repeat(15) {
                clock += 10_000L
                assertFalse(tracker.observe("car", report))
            }
            report += 150_000L
            assertFalse(tracker.observe("car", report))
        }
    }

    @Test
    fun oneEmptyVehicleList_doesNotDropTheCarOrItsPendingCommand() = runTest {
        val repo = awakeUnlockableRepo().apply { deferCloudStateUpdateOnCommand = true }
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            viewModel.setLock(LockState.UNLOCKED)
            runCurrent()
            assertEquals("Unlocking doors…", viewModel.uiState.value.controlsLockedReason)

            // Lucid answers one list request with no cars at all.
            repo.emptyListAnswers = 1
            viewModel.refreshVehicles()
            runCurrent()
            assertEquals("veh-gravity-01", viewModel.uiState.value.activeVehicle?.vehicleId)
            assertEquals("Unlocking doors…", viewModel.uiState.value.controlsLockedReason)

            // The car keeps being polled, and the command is confirmed when it unlocks.
            repo.snapshot = repo.snapshot.copy(lockState = LockState.UNLOCKED)
            advanceTimeBy(GravityWatchViewModel.IDLE_POLL_INTERVAL_MS)
            runCurrent()
            assertEquals(LockState.UNLOCKED, viewModel.uiState.value.activeVehicle?.lockState)
            assertFalse(viewModel.uiState.value.areControlsLocked)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun twoEmptyVehicleListsInARow_areBelieved() = runTest {
        val repo = awakeUnlockableRepo()
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()

        // Not polling here: nothing shows the car is still there between the two lists.
        repo.emptyListAnswers = 2
        viewModel.refreshVehicles()
        runCurrent()
        assertEquals(1, viewModel.uiState.value.vehicles.size)
        viewModel.refreshVehicles()
        runCurrent()
        assertTrue(viewModel.uiState.value.vehicles.isEmpty())
        assertNull(viewModel.uiState.value.activeVehicle)
    }

    @Test
    fun carThatActsJustBeforeTheDeadline_isConfirmed_notReportedUnconfirmed() = runTest {
        val repo = awakeUnlockableRepo().apply { deferCloudStateUpdateOnCommand = true }
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        val feedback = mutableListOf<CommandFeedback>()
        val collector = launch { viewModel.commandFeedback.collect { feedback += it } }
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()

            viewModel.setLock(LockState.UNLOCKED)
            runCurrent()
            // The car unlocks 43.5 s after the command, between balanced polls and before the deadline.
            advanceTimeBy(43_500L)
            runCurrent()
            assertEquals("Unlocking doors…", viewModel.uiState.value.controlsLockedReason)
            repo.snapshot = repo.snapshot.copy(lockState = LockState.UNLOCKED)
            advanceTimeBy(GravityWatchViewModel.STATE_CONFIRMATION_TIMEOUT_MS - 43_500L)
            runCurrent()

            assertEquals(listOf(CommandFeedback.CONFIRMED), feedback)
            assertNull(viewModel.uiState.value.errorMessage)
            assertFalse(viewModel.uiState.value.areControlsLocked)
        } finally {
            viewModel.suspendPolling()
            collector.cancel()
        }
    }

    @Test
    fun wakeRequestThatFailsLate_doesNotMarkTheCommandUnderWayAsFailed() = runTest {
        // A charging car: asleep by its state, reachable by its reports.
        val repo = FakeLucidVehicleRepository().apply {
            snapshot = snapshot.copy(powerState = PowerState.SLEEP_CHARGE, chargeState = ChargeState.CHARGING)
            advanceReportOnStateFetchMs = 1_500L
            wakeGate = CompletableDeferred()
            deferCloudStateUpdateOnCommand = true
        }
        val viewModel = GravityWatchViewModel.Factory(repo) { testScheduler.currentTime }
            .create(GravityWatchViewModel::class.java)
        val feedback = mutableListOf<CommandFeedback>()
        val collector = launch { viewModel.commandFeedback.collect { feedback += it } }
        try {
            viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
            runCurrent()
            viewModel.setInteractivePowerState(true)
            runCurrent()
            // The wake-up request hangs; meanwhile the reports show the car is online.
            advanceTimeBy(3_000L)
            runCurrent()
            assertFalse(viewModel.uiState.value.areControlsLocked)

            viewModel.stopCharging()
            runCurrent()
            assertEquals("Stopping Charge…", viewModel.uiState.value.controlsLockedReason)
            // The wake-up request, long forgotten, now times out...
            repo.nextWakeError = java.net.SocketTimeoutException("timeout")
            repo.wakeGate?.complete(Unit)
            runCurrent()
            assertNull(viewModel.uiState.value.errorMessage)

            // ...and the car then does what the command asked.
            repo.snapshot = repo.snapshot.copy(chargeState = ChargeState.CHARGING_STOPPED)
            advanceTimeBy(GravityWatchViewModel.FAST_POLL_INTERVAL_MS)
            runCurrent()
            assertEquals(listOf(CommandFeedback.CONFIRMED), feedback)
            assertNull(viewModel.uiState.value.errorMessage)
        } finally {
            viewModel.suspendPolling()
            collector.cancel()
        }
    }

    @Test
    fun carThatDoesNotWake_isNotSentWakeUpsForever() = runTest {
        val repo = FakeLucidVehicleRepository().apply { wakeHasNoEffect = true }
        var now = 0L
        val viewModel = GravityWatchViewModel.Factory(repo, elapsedRealtimeMs = { now })
            .create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            assertEquals("Waking car…", viewModel.uiState.value.controlsLockedReason)

            // The app stays on screen for ten minutes next to a car that is out of coverage.
            advanceTimeBy(600_000L)
            runCurrent()
            assertEquals(GravityWatchViewModel.MAX_AUTO_WAKE_ATTEMPTS, repo.wakeCount)
            assertEquals("Car asleep", viewModel.uiState.value.controlsLockedReason)
            assertTrue(viewModel.uiState.value.canWakeManually)
            // ...and it is no longer polled every second.
            assertEquals(
                GravityWatchViewModel.IDLE_POLL_INTERVAL_MS,
                viewModel.uiState.value.currentPollIntervalMs
            )

            // Asking by hand always sends a wake-up.
            viewModel.wakeVehicle()
            runCurrent()
            assertEquals(GravityWatchViewModel.MAX_AUTO_WAKE_ATTEMPTS + 1, repo.wakeCount)
            assertEquals("Waking car…", viewModel.uiState.value.controlsLockedReason)
            assertFalse(viewModel.uiState.value.canWakeManually)

            // Looking at the watch again a moment later does not start a new round...
            advanceTimeBy(600_000L)
            runCurrent()
            val afterManual = repo.wakeCount
            viewModel.setInteractivePowerState(false)
            runCurrent()
            now += 10_000L
            viewModel.setInteractivePowerState(true)
            runCurrent()
            assertEquals(afterManual, repo.wakeCount)
            assertTrue(viewModel.uiState.value.canWakeManually)

            // ...coming back to it after more than a minute does.
            viewModel.setInteractivePowerState(false)
            runCurrent()
            now += GravityWatchViewModel.AUTO_WAKE_NEW_ROUND_AFTER_MS + 1_000L
            viewModel.setInteractivePowerState(true)
            runCurrent()
            assertEquals(afterManual + 1, repo.wakeCount)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun wakeOnOpenOff_leavesTheCarAsleepUntilTheUserAsks() = runTest {
        val repo = FakeLucidVehicleRepository().apply {
            wakeOnOpenPref = false
            wakeHasNoEffect = true
        }
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            advanceTimeBy(120_000L)
            runCurrent()
            assertFalse(viewModel.uiState.value.wakeOnOpen)
            assertEquals(0, repo.wakeCount)
            assertEquals("Car asleep", viewModel.uiState.value.controlsLockedReason)
            assertTrue(viewModel.uiState.value.canWakeManually)

            // One tap, one wake-up; when it does not help the status goes back to "Car asleep".
            viewModel.wakeVehicle()
            runCurrent()
            assertEquals(1, repo.wakeCount)
            assertEquals("Waking car…", viewModel.uiState.value.controlsLockedReason)
            advanceTimeBy(120_000L)
            runCurrent()
            assertEquals(1, repo.wakeCount)
            assertEquals("Car asleep", viewModel.uiState.value.controlsLockedReason)

            // The setting can be switched back on, and is stored.
            viewModel.toggleWakeOnOpen()
            assertTrue(viewModel.uiState.value.wakeOnOpen)
            assertTrue(repo.wakeOnOpenPref)
            advanceTimeBy(GravityWatchViewModel.IDLE_POLL_INTERVAL_MS)
            runCurrent()
            assertEquals(2, repo.wakeCount)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun distanceUnit_isRestoredToggledAndRemembered() = runTest {
        val repo = FakeLucidVehicleRepository().apply { milesPref = false }
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.useMiles)

        viewModel.toggleDistanceUnit()
        assertTrue(viewModel.uiState.value.useMiles)
        assertTrue(repo.milesPref)

        // The choice is kept through sign-in and sign-out.
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        advanceUntilIdle()
        viewModel.logout()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.useMiles)
    }


    @Test
    fun carInstallingSoftware_isNotWokenByItself_butCanBeWokenByHand() = runTest {
        val repo = FakeLucidVehicleRepository().apply {
            wakeHasNoEffect = true
            snapshot = snapshot.copy(powerState = PowerState.SLEEP_UPDATE)
        }
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(120_000L)
            runCurrent()

            assertEquals(0, repo.wakeCount)
            assertEquals("Car updating", viewModel.uiState.value.controlsLockedReason)
            assertFalse(viewModel.uiState.value.isWakingVehicle)
            assertTrue(viewModel.uiState.value.canWakeManually)

            viewModel.wakeVehicle()
            runCurrent()
            assertEquals(1, repo.wakeCount)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun refreshTappedAgainWhileTheListIsBeingFetched_doesNotAskAgain() = runTest {
        val repo = FakeLucidVehicleRepository()
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        val before = repo.fetchVehiclesCount
        val gate = CompletableDeferred<Unit>()
        repo.fetchGate = gate

        repeat(4) { viewModel.refreshVehicles() }
        runCurrent()
        assertEquals(before + 1, repo.fetchVehiclesCount)

        repo.fetchGate = null
        gate.complete(Unit)
        runCurrent()
        // Once it has finished, Refresh works again.
        viewModel.refreshVehicles()
        runCurrent()
        assertEquals(before + 2, repo.fetchVehiclesCount)
    }


    @Test
    fun rateLimitedCommand_delaysTheNextScheduledRead() = runTest {
        val repo = awakeUnlockableRepo()
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            val before = repo.fetchStateCount
            repo.nextHornError = LucidApiException(8, "rate limited")
            viewModel.honkHorn()
            runCurrent()
            advanceTimeBy(GravityWatchViewModel.RATE_LIMITED_POLL_INTERVAL_MS - 1)
            runCurrent()
            assertEquals(before, repo.fetchStateCount)
            advanceTimeBy(1)
            runCurrent()
            assertEquals(before + 1, repo.fetchStateCount)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun startChargingThatFails_doesNotKeepPollingEverySecond() = runTest {
        val repo = FakeLucidVehicleRepository().apply {
            snapshot = snapshot.copy(powerState = PowerState.CLOUD_1, chargeState = ChargeState.CABLE_CONNECTED)
            nextChargingError = IllegalStateException("rejected")
        }
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            viewModel.setCharging(true)
            runCurrent()
            assertEquals(1, repo.chargingCommandCount)
            assertEquals(GravityWatchViewModel.IDLE_POLL_INTERVAL_MS, viewModel.uiState.value.currentPollIntervalMs)
            val before = repo.fetchStateCount
            advanceTimeBy(GravityWatchViewModel.IDLE_POLL_INTERVAL_MS - 1)
            runCurrent()
            assertEquals(before, repo.fetchStateCount)

            // Past the usual ten seconds of fast polling after a command; the two minutes kept
            // for a charge that is starting are not due, because nothing is starting.
            advanceTimeBy(GravityWatchViewModel.COMMAND_ERROR_HOLD_MS + 5_000L)
            runCurrent()
            assertEquals(GravityWatchViewModel.IDLE_POLL_INTERVAL_MS, viewModel.uiState.value.currentPollIntervalMs)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun carListAskedForWhileACarIsShown_isNotDroppedBecauseOfAPoll() = runTest {
        val repo = awakeUnlockableRepo()
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            assertEquals(1, viewModel.uiState.value.vehicles.size)

            // The list request is slow; a second car has been added to the account.
            val gate = CompletableDeferred<Unit>()
            repo.fetchGate = gate
            viewModel.openVehicleSelector()
            runCurrent()
            repo.fetchGate = null
            repo.extraVehicles = listOf(repo.snapshot.copy(vehicleId = "veh-air-02", nickname = "Second car"))

            // Polls would be due meanwhile. One finishing first used to make the list be dropped.
            advanceTimeBy(GravityWatchViewModel.IDLE_POLL_INTERVAL_MS * 2)
            runCurrent()
            gate.complete(Unit)
            runCurrent()

            assertEquals(2, viewModel.uiState.value.vehicles.size)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun pollStartedBeforeACommand_cannotUndoWhatTheCommandChanged() = runTest {
        // Battery preconditioning does not restart the polling loop, so the parked poll really
        // does come back after the command and has to be recognised as out of date.
        val repo = awakeUnlockableRepo()
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            val gate = CompletableDeferred<Unit>()
            repo.fetchGate = gate
            viewModel.setInteractivePowerState(true)
            runCurrent()
            val polls = repo.fetchStateCount
            assertTrue(polls > 0)
            val before = repo.snapshot
            repo.fetchGate = null

            viewModel.toggleBatteryPreconditioning()
            runCurrent()
            val after = viewModel.uiState.value.activeVehicle?.batteryPreconStatus
            assertTrue(after != before.batteryPreconStatus)

            // The parked poll now answers with the state from before the command.
            repo.snapshot = before
            gate.complete(Unit)
            runCurrent()

            assertEquals(after, viewModel.uiState.value.activeVehicle?.batteryPreconStatus)
            assertTrue(viewModel.uiState.value.hasFreshTelemetry)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun aCloseThatFailed_isNotReportedAsConfirmed() = runTest {
        val repo = FakeLucidVehicleRepository().apply {
            deferCloudStateUpdateOnCommand = true
            snapshot = snapshot.copy(powerState = PowerState.CLOUD_1, frunkState = DoorState.OPEN)
        }
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()

            viewModel.toggleFrunk()
            runCurrent()
            assertEquals("Closing Frunk…", viewModel.uiState.value.controlsLockedReason)

            // The car reports that the close failed: that is not a closed frunk.
            repo.snapshot = repo.snapshot.copy(frunkState = DoorState.CLOSE_ERROR)
            advanceTimeBy(GravityWatchViewModel.STATE_CONFIRMATION_TIMEOUT_MS - 1)
            runCurrent()
            assertEquals("Closing Frunk…", viewModel.uiState.value.controlsLockedReason)

            advanceTimeBy(1L)
            runCurrent()
            assertEquals("Closing Frunk not confirmed by car", viewModel.uiState.value.errorMessage)

            // It is shown as open, and closing can be tried again.
            assertEquals(true, viewModel.uiState.value.activeVehicle?.frunkState?.isOpen)
            val sent = repo.frunkCommandCount
            viewModel.setFrunkOpen(false)
            runCurrent()
            assertEquals(sent + 1, repo.frunkCommandCount)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun switchingToACarKnownOnlyFromAnOldList_holdsTheControls_andReadsItAtOnce() = runTest {
        val repo = FakeLucidVehicleRepository().apply {
            snapshot = snapshot.copy(powerState = PowerState.CLOUD_1)
            extraVehicles = listOf(
                snapshot.copy(vehicleId = "veh-air-02", nickname = "PE GT", model = VehicleModel.AIR, lockState = LockState.LOCKED)
            )
        }
        val viewModel = GravityWatchViewModel.Factory(repo) { testScheduler.currentTime }
            .create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            // Ten minutes on the first car: polls read that car only, the list is not read again.
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(10 * 60_000L)
            runCurrent()
            assertTrue(viewModel.uiState.value.hasFreshTelemetry)
            // The other car was unlocked meanwhile. The watch still has it as locked.
            repo.extraVehicles = repo.extraVehicles.map { it.copy(lockState = LockState.UNLOCKED) }
            val reads = repo.fetchStateCount

            viewModel.selectVehicle("veh-air-02")

            // Ten-minute-old state is not shown as current, and nothing can be sent on it...
            assertFalse(viewModel.uiState.value.hasFreshTelemetry)
            assertTrue(viewModel.uiState.value.areControlsLocked)
            // ...and the car is read now, not at the next tick.
            runCurrent()
            assertEquals(reads + 1, repo.fetchStateCount)
            assertTrue(viewModel.uiState.value.hasFreshTelemetry)
            assertEquals(LockState.UNLOCKED, viewModel.uiState.value.activeVehicle?.lockState)
            assertFalse(viewModel.uiState.value.areControlsLocked)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun switchingCarsWhileTheListIsStillBeingFetched_doesNotHoldUpTheNextRead() = runTest {
        val repo = FakeLucidVehicleRepository().apply {
            snapshot = snapshot.copy(powerState = PowerState.CLOUD_1)
            extraVehicles = listOf(snapshot.copy(vehicleId = "veh-air-02", nickname = "PE GT", model = VehicleModel.AIR))
        }
        val viewModel = GravityWatchViewModel.Factory(repo) { testScheduler.currentTime }
            .create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(60_000L)
            runCurrent()

            // The selector asks for the list, and Lucid is slow to answer.
            val gate = CompletableDeferred<Unit>()
            repo.fetchGate = gate
            viewModel.openVehicleSelector()
            runCurrent()
            viewModel.selectVehicle("veh-air-02")
            repo.fetchGate = null
            val reads = repo.fetchStateCount
            runCurrent()

            // The list request was made void by the choice: the new car is read without it.
            assertEquals(reads + 1, repo.fetchStateCount)
            assertTrue(viewModel.uiState.value.hasFreshTelemetry)
            assertEquals("veh-air-02", viewModel.uiState.value.activeVehicle?.vehicleId)
            gate.complete(Unit)
            runCurrent()
            assertEquals("veh-air-02", viewModel.uiState.value.activeVehicle?.vehicleId)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun wakingAnUpdatingCarByHand_keepsSayingSo_untilTheAttemptIsOver() = runTest {
        val repo = FakeLucidVehicleRepository().apply {
            wakeHasNoEffect = true
            snapshot = snapshot.copy(powerState = PowerState.SLEEP_UPDATE)
        }
        val viewModel = GravityWatchViewModel.Factory(repo) { testScheduler.currentTime }
            .create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(5_000L)
            runCurrent()
            assertEquals("Car updating", viewModel.uiState.value.controlsLockedReason)

            viewModel.wakeVehicle()
            runCurrent()
            assertEquals(1, repo.wakeCount)
            assertTrue(viewModel.uiState.value.isWakingVehicle)

            // Polls keep answering "updating" while the wake-up is tried: the screen keeps saying
            // that it is being tried, and further taps do not send more wake-ups.
            advanceTimeBy(5_000L)
            runCurrent()
            assertTrue(viewModel.uiState.value.isWakingVehicle)
            viewModel.wakeVehicle()
            runCurrent()
            assertEquals(1, repo.wakeCount)

            // The attempt is over: back to "Car updating", and it can be asked again.
            advanceTimeBy(GravityWatchViewModel.WAKE_RETRY_INTERVAL_MS)
            runCurrent()
            assertFalse(viewModel.uiState.value.isWakingVehicle)
            assertEquals("Car updating", viewModel.uiState.value.controlsLockedReason)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun carClockSetBack_reportsCountAgain_soTheCarIsNotTakenForSilent() = runTest {
        val repo = FakeLucidVehicleRepository().apply {
            snapshot = snapshot.copy(powerState = PowerState.SLEEP_CHARGE, chargeState = ChargeState.EVSE_NOT_READY)
            advanceReportOnStateFetchMs = 1_500L
            wakeHasNoEffect = true
        }
        val viewModel = GravityWatchViewModel.Factory(repo) { testScheduler.currentTime }
            .create(GravityWatchViewModel::class.java)
        try {
            viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
            runCurrent()
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(30_000L)
            runCurrent()
            assertTrue(viewModel.uiState.value.hasLiveReports)
            val wakes = repo.wakeCount

            // The car's clock is set back an hour; it keeps reporting every poll.
            repo.snapshot = repo.snapshot.copy(lastUpdatedMs = repo.snapshot.lastUpdatedMs - 3_600_000L)
            advanceTimeBy(120_000L)
            runCurrent()

            // Two reports on the new clock and the car counts as reporting again. At most one
            // wake-up goes out in between; before, every report was taken for an old one.
            assertTrue(viewModel.uiState.value.hasLiveReports)
            assertFalse(viewModel.uiState.value.areControlsLocked)
            assertTrue(repo.wakeCount <= wakes + 1)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun maxAcThatNeverCameOn_doesNotTurnClimateOffLater() = runTest {
        val repo = airClimateRepo()
        val viewModel = GravityWatchViewModel.Factory(repo) { testScheduler.currentTime }
            .create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(5_000L)
            runCurrent()

            // Max AC is asked for with climate off, and the command fails.
            repo.maxAcFailsOnce = true
            viewModel.toggleMaxAc()
            advanceTimeBy(30_000L)
            runCurrent()
            assertFalse(viewModel.uiState.value.activeVehicle!!.maxAcEnabled)

            // Later someone in the car turns climate on, then Max AC.
            repo.snapshot = repo.snapshot.copy(hvacPower = HvacPower.ON, maxAcEnabled = true)
            advanceTimeBy(30_000L)
            runCurrent()
            assertTrue(viewModel.uiState.value.activeVehicle!!.maxAcEnabled)

            // Max AC off from the watch ends Max AC only: climate was not turned on by the watch.
            val climateCommands = repo.climateCommandCount
            viewModel.toggleMaxAc()
            advanceTimeBy(30_000L)
            runCurrent()
            val car = viewModel.uiState.value.activeVehicle!!
            assertFalse(car.maxAcEnabled)
            assertTrue(car.hvacPower.isActive)
            assertEquals(climateCommands, repo.climateCommandCount)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun maxAcEndedInTheCar_doesNotTurnClimateOffLater() = runTest {
        val repo = airClimateRepo()
        val viewModel = GravityWatchViewModel.Factory(repo) { testScheduler.currentTime }
            .create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(5_000L)
            runCurrent()
            viewModel.toggleMaxAc()
            advanceTimeBy(30_000L)
            runCurrent()
            assertTrue(viewModel.uiState.value.activeVehicle!!.maxAcEnabled)

            // Max AC is ended in the car, climate stays on; later it is started again in the car.
            repo.snapshot = repo.snapshot.copy(maxAcEnabled = false)
            advanceTimeBy(30_000L)
            runCurrent()
            repo.snapshot = repo.snapshot.copy(maxAcEnabled = true)
            advanceTimeBy(30_000L)
            runCurrent()

            val climateCommands = repo.climateCommandCount
            viewModel.toggleMaxAc()
            advanceTimeBy(30_000L)
            runCurrent()
            assertTrue(viewModel.uiState.value.activeVehicle!!.hvacPower.isActive)
            assertEquals(climateCommands, repo.climateCommandCount)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun chargeRate_isNotSentWithoutACable_andItsRangeFollowsTheSupply() = runTest {
        val repo = FakeLucidVehicleRepository().apply {
            snapshot = snapshot.copy(
                powerState = PowerState.CLOUD_1,
                chargeState = ChargeState.NOT_CONNECTED,
                sessionAcCurrentLimitAmps = 0
            )
        }
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        advanceUntilIdle()

        // No session to set a rate for: the car could never confirm it.
        viewModel.setChargeCurrentLimit(32)
        runCurrent()
        assertEquals(0, repo.snapshot.sessionAcCurrentLimitAmps)
        assertFalse(viewModel.uiState.value.areControlsLocked)

        val car = repo.snapshot
        assertFalse(GravityWatchViewModel.canSetChargeRate(car))
        assertTrue(GravityWatchViewModel.canSetChargeRate(car.copy(chargeState = ChargeState.CABLE_CONNECTED)))
        // An 8 A supply offers the lowest rate that can be set, not the full 80 A.
        assertEquals(10, GravityWatchViewModel.maxChargeCurrentAmps(car.copy(acCurrentLimitAmps = 8)))
        assertEquals(48, GravityWatchViewModel.maxChargeCurrentAmps(car.copy(acCurrentLimitAmps = 48)))
        assertEquals(80, GravityWatchViewModel.maxChargeCurrentAmps(car.copy(acCurrentLimitAmps = 0)))
        assertEquals(80, GravityWatchViewModel.maxChargeCurrentAmps(car.copy(acCurrentLimitAmps = 96)))
    }

    @Test fun missingWindowPositionsCannotConfirmClose() = runTest {
        val repo = awakeUnlockableRepo()
        repo.snapshot = repo.snapshot.copy(windowState = WindowState.OPEN)
        val vm = GravityWatchViewModel(repo)
        vm.login("test@example.com", "fake")
        runCurrent()
        val codec = com.droid.lucidgravitywatch.protocol.LucidProtobufCodec
        val response = codec.buildGetVehicleStateResponseBytesForTest(repo.snapshot.vehicleId)
        val decoded = codec.decodeGetVehicleStateResponse(response, repo.snapshot)
        repo.windowReply = decoded
        vm.setAllWindows(false)
        runCurrent()
        assertEquals(WindowState.UNKNOWN, decoded.windowState)
        assertEquals(listOf(false), repo.windowCommandsSent)
        assertNotNull("await explicit window evidence", vm.uiState.value.awaitingVehicleStateLabel)
    }

    @Test fun rejectedReadsDoNotExtendCommandEligibility() = runTest {
        val repo = awakeUnlockableRepo()
        val vm = GravityWatchViewModel.Factory(repo) { testScheduler.currentTime }.create(GravityWatchViewModel::class.java)
        vm.login("test@example.com", "fake")
        runCurrent()
        vm.setInteractivePowerState(true)
        runCurrent()
        repeat(7) {
            repo.nextStateFetchError = com.droid.lucidgravitywatch.repository.SupersededRead()
            advanceTimeBy(3000)
            runCurrent()
        }
        vm.honkHorn()
        runCurrent()
        vm.suspendPolling()
        assertEquals("commands after 21 seconds without accepted reads", 0, repo.honkedHornCount)
    }

    @Test(expected = java.io.IOException::class)
    fun mismatchedVehicleReplyIsRejected() {
        val car = awakeUnlockableRepo().snapshot
        val codec = com.droid.lucidgravitywatch.protocol.LucidProtobufCodec
        codec.decodeGetVehicleStateResponse(codec.buildGetVehicleStateResponseBytesForTest("other"), car)
    }

    @Test fun selectorRespectsRateLimit() = runTest {
        val repo = awakeUnlockableRepo()
        repo.extraVehicles = listOf(repo.snapshot.copy(vehicleId = "second"))
        val vm = GravityWatchViewModel(repo)
        vm.login("test@example.com", "fake")
        runCurrent()
        repo.nextStateFetchError = LucidApiException(8, "slow down")
        vm.setInteractivePowerState(true)
        runCurrent()
        assertTrue(vm.uiState.value.isRateLimited)
        val before = repo.fetchVehiclesCount
        repeat(6) { vm.openVehicleSelector(); runCurrent(); vm.selectVehicle(repo.snapshot.vehicleId); runCurrent() }
        vm.suspendPolling()
        assertEquals("list calls in cooldown", 0, repo.fetchVehiclesCount-before)
    }

    @Test
    fun normalPollingAlwaysUsesBalancedThreeSecondInterval() {
        assertEquals(3_000L, PollSchedule.interval(true, false, false, 0))
        assertEquals(1_000L, PollSchedule.interval(true, false, true, 0))
        assertEquals(15_000L, PollSchedule.interval(true, true, true, 0))
        assertEquals(30_000L, PollSchedule.interval(false, true, true, 0))
        assertEquals(30_000L, PollSchedule.interval(true, false, false, 7))
    }

    @Test
    fun recentCommandsAreBoundedAndClearedOnLogout() = runTest {
        val vm = GravityWatchViewModel(awakeUnlockableRepo())
        vm.login("test@example.com", "fake")
        runCurrent()
        repeat(6) {
            vm.honkHorn()
            runCurrent()
            advanceTimeBy(GravityWatchViewModel.SIGNAL_COOLDOWN_MS + 1)
        }
        assertEquals(5, vm.uiState.value.recentCommands.size)
        assertEquals(CommandResult.ACCEPTED, vm.uiState.value.recentCommands.first().result)
        vm.logout()
        assertTrue(vm.uiState.value.recentCommands.isEmpty())
        runCurrent()
    }

    @Test
    fun individualPositionsFollowWireOrderAndKeepMissingReadingsUnknown() {
        val codec = com.droid.lucidgravitywatch.protocol.LucidProtobufCodec
        val car = awakeUnlockableRepo().snapshot
        fun message(block: com.droid.lucidgravitywatch.protocol.LucidProtobufCodec.ProtoWriter.() -> Unit) =
            com.droid.lucidgravitywatch.protocol.LucidProtobufCodec.ProtoWriter().apply(block).toByteArray()
        val positions = message {
            writeIntField(1, 1)
            writeIntField(2, 12)
            writeIntField(3, 5)
        }
        val body = message { writeBytesField(16, positions) }
        val state = message { writeBytesField(4, body) }
        val reply = message { writeBytesField(2, state) }
        val decoded = codec.decodeGetVehicleStateResponse(reply, car)
        assertEquals(WindowState.PARTIAL, decoded.windowState)
        assertEquals(listOf("CLOSED", "VENTED", "OPEN", "UNKNOWN"), decoded.windowPositions.map { it.name })
    }

    @Test
    fun interruptedConfirmationRecoversWithoutResendingOnBothModels() = runTest {
        for (model in listOf(VehicleModel.AIR, VehicleModel.GRAVITY)) {
            val repo = awakeUnlockableRepo()
            repo.snapshot = repo.snapshot.copy(model = model)
            val vm = GravityWatchViewModel.Factory(repo) { testScheduler.currentTime }
                .create(GravityWatchViewModel::class.java)
            vm.login("test@example.com", "fake")
            runCurrent()
            vm.setInteractivePowerState(true)
            runCurrent()
            repo.deferCloudStateUpdateOnCommand = true
            repo.nextStateFetchError = java.net.UnknownHostException()
            vm.setLock(LockState.UNLOCKED)
            runCurrent()
            assertTrue(vm.uiState.value.areControlsLocked)
            repo.nextStateFetchError = java.net.SocketException("connection reset")
            advanceTimeBy(2000)
            runCurrent()
            assertTrue(vm.uiState.value.areControlsLocked)
            repo.snapshot = repo.snapshot.copy(lockState = LockState.UNLOCKED, lastUpdatedMs = 100000L)
            advanceTimeBy(8000)
            runCurrent()
            assertEquals(listOf(LockState.UNLOCKED), repo.lockStatesSent)
            assertEquals(CommandResult.CONFIRMED, vm.uiState.value.recentCommands.first().result)
            vm.suspendPolling()
            vm.logout()
            runCurrent()
        }
    }

    @Test
    fun reportHistoryExpiresAndDoesNotCrossCarsOrClockResets() {
        var clock = 0L
        val tracker = LiveReportTracker { clock }
        assertFalse(tracker.observe("air", 1000))
        assertFalse(tracker.observe("air", 2000))
        assertTrue(tracker.observe("air", 3000))
        clock += GravityWatchViewModel.LIVE_REPORT_STALE_AFTER_MS + 1
        assertFalse(tracker.observe("air", 3000))
        assertFalse(tracker.observe("gravity", 4000))
        assertFalse(tracker.observe("gravity", 5000))
        assertTrue(tracker.observe("gravity", 6000))
        assertFalse(tracker.observe("gravity", 1000))
        tracker.reset()
        assertFalse(tracker.observe("gravity", 2000))
    }


    @Test
    fun partialReportsCannotConfirmPickerDefaults() = runTest {
        for (climate in listOf(false, true)) {
            val repo = awakeUnlockableRepo()
            repo.snapshot = repo.snapshot.copy(chargeLimitPercent = 90, targetTempCelsius = 24.0)
            val vm = GravityWatchViewModel.Factory(repo) { testScheduler.currentTime }
                .create(GravityWatchViewModel::class.java)
            vm.login("test@example.com", "fake")
            runCurrent()
            vm.setInteractivePowerState(true)
            runCurrent()
            repo.deferCloudStateUpdateOnCommand = true
            // Only charge state and HVAC power. Neither requested setting is present.
            repo.snapshot = com.droid.lucidgravitywatch.protocol.LucidProtobufCodec.decodeGetVehicleStateResponse(
                byteArrayOf(18, 9, 66, 2, 8, 2, -118, 1, 2, 8, 3), repo.snapshot
            )
            assertEquals(80, repo.snapshot.chargeLimitPercent)
            assertEquals(21.0, repo.snapshot.targetTempCelsius, 0.001)
            if (climate) vm.setCabinTargetTemperature(21.0) else vm.setChargeLimit(80)
            runCurrent()
            assertTrue(vm.uiState.value.areControlsLocked)
            assertTrue(vm.uiState.value.recentCommands.isEmpty())
            repo.snapshot = repo.snapshot.copy(hasChargeLimit = true, hasCabinTarget = true)
            advanceTimeBy(2000)
            runCurrent()
            assertEquals(CommandResult.CONFIRMED, vm.uiState.value.recentCommands.first().result)
            vm.suspendPolling()
            vm.logout()
            runCurrent()
        }
    }

    @Test
    fun transientRestoreRetriesAndOffersManualRecoveryWithoutAnotherLogin() = runTest {
        val repo = awakeUnlockableRepo()
        repo.login("test@example.com", "fake", LucidRegion.US)
        repo.unavailableReads = 3
        val vm = GravityWatchViewModel(repo)
        advanceUntilIdle()
        assertEquals(3, repo.restoreCalls)
        assertTrue(vm.uiState.value.restoreUnavailable)
        vm.retryRestore()
        advanceUntilIdle()
        assertEquals(4, repo.restoreCalls)
        assertTrue(vm.uiState.value.isAuthenticated)
        assertFalse(vm.uiState.value.restoreUnavailable)
    }

    @Test
    fun carThatIsDriven_refusesWhatOpensOrStartlesIt_butStillLocksClosesAndHeats() = runTest {
        val drivenCars = listOf<(GravityVehicleSnapshot) -> GravityVehicleSnapshot>(
            { it.copy(powerState = PowerState.DRIVE, gearPosition = GearPosition.DRIVE, speedMps = 30.0) },
            { it.copy(powerState = PowerState.DRIVE, gearPosition = GearPosition.REVERSE) },
            { it.copy(powerState = PowerState.DRIVE, gearPosition = GearPosition.NEUTRAL) },
            // Rolling, whatever the gear says.
            { it.copy(powerState = PowerState.CLOUD_1, gearPosition = GearPosition.PARK, speedMps = 2.0) },
            // Switched on to drive and silent about its gear.
            { it.copy(powerState = PowerState.DRIVE) }
        )
        for (driven in drivenCars) {
            val repo = awakeUnlockableRepo().apply {
                snapshot = driven(snapshot.copy(windowState = WindowState.CLOSED))
            }
            val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
            viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
            advanceUntilIdle()
            assertFalse(viewModel.uiState.value.areControlsLocked)
            assertEquals(GravityWatchViewModel.CAR_MOVING_MESSAGE, viewModel.uiState.value.drivingHazardReason)

            val refused = listOf<() -> Unit>(
                { viewModel.setLock(LockState.UNLOCKED) },
                { viewModel.setFrunkOpen(true) },
                { viewModel.setRearTrunkOpen(true) },
                { viewModel.setChargePortOpen(true) },
                { viewModel.setAllWindows(true) },
                viewModel::honkHorn,
                viewModel::flashLights
            )
            refused.forEach { command ->
                viewModel.clearMessages()
                command()
                advanceUntilIdle()
                assertEquals(GravityWatchViewModel.CAR_MOVING_MESSAGE, viewModel.uiState.value.errorMessage)
                assertFalse(viewModel.uiState.value.areControlsLocked)
            }
            // The windows do not go up either: an arm may be on the sill.
            repo.snapshot = repo.snapshot.copy(windowState = WindowState.OPEN)
            viewModel.refreshVehicles()
            advanceUntilIdle()
            viewModel.clearMessages()
            viewModel.setAllWindows(false)
            advanceUntilIdle()
            assertEquals(GravityWatchViewModel.CAR_MOVING_MESSAGE, viewModel.uiState.value.errorMessage)

            assertTrue(repo.lockStatesSent.isEmpty())
            assertEquals(0, repo.frunkCommandCount)
            assertEquals(0, repo.trunkCommandCount)
            assertEquals(0, repo.chargePortCommandCount)
            assertTrue(repo.windowCommandsSent.isEmpty())
            assertEquals(0, repo.honkedHornCount)
            assertEquals(0, repo.flashedLightsCount)
            assertEquals(0, repo.wakeCount)

            // What makes the car safer, or changes nothing outside it, still works.
            repo.snapshot = repo.snapshot.copy(lockState = LockState.UNLOCKED, frunkState = DoorState.OPEN)
            viewModel.refreshVehicles()
            advanceUntilIdle()
            viewModel.clearMessages()
            viewModel.setLock(LockState.LOCKED)
            advanceUntilIdle()
            viewModel.setFrunkOpen(false)
            advanceUntilIdle()
            viewModel.toggleClimatePrecondition()
            advanceUntilIdle()
            assertEquals(listOf(LockState.LOCKED), repo.lockStatesSent)
            assertEquals(1, repo.frunkCommandCount)
            assertEquals(1, repo.climateCommandCount)
            assertNull(viewModel.uiState.value.errorMessage)
            viewModel.suspendPolling()
        }
    }

    @Test
    fun carSwitchedOnInPark_orAwakeAndParked_isNotTakenAsDriven() = runTest {
        val parkedCars = listOf<(GravityVehicleSnapshot) -> GravityVehicleSnapshot>(
            { it.copy(powerState = PowerState.DRIVE, gearPosition = GearPosition.PARK, speedMps = 0.0) },
            { it.copy(powerState = PowerState.CLOUD_1, gearPosition = GearPosition.PARK) },
            { it.copy(powerState = PowerState.CLOUD_1) }
        )
        for (parked in parkedCars) {
            val repo = awakeUnlockableRepo().apply { snapshot = parked(snapshot) }
            val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
            viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
            advanceUntilIdle()
            assertNull(viewModel.uiState.value.drivingHazardReason)
            viewModel.setLock(LockState.UNLOCKED)
            advanceUntilIdle()
            assertEquals(listOf(LockState.UNLOCKED), repo.lockStatesSent)
            viewModel.suspendPolling()
        }
    }

    @Test
    fun carThatWentSilentWhileAwake_takesNoCommand_untilItReportsAgain() = runTest {
        // The last report says "awake, parked, locked" and is ten minutes old. The car may have
        // driven off since, and a car that has stopped reporting gets nothing Lucid Cloud
        // accepts for it: no command is sent on that report's word, not a lock either.
        val wallStart = 1_800_000_000_000L
        val repo = awakeUnlockableRepo().apply {
            snapshot = snapshot.copy(lastUpdatedMs = wallStart - 10 * 60_000L)
            wakeOnOpenPref = false
        }
        val viewModel = GravityWatchViewModel.Factory(
            repo,
            elapsedRealtimeMs = { testScheduler.currentTime },
            wallClockMs = { wallStart + testScheduler.currentTime }
        ).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        viewModel.setInteractivePowerState(true)
        runCurrent()
        try {
            assertEquals(GravityWatchViewModel.NO_RECENT_REPORT_MESSAGE, viewModel.uiState.value.controlsLockedReason)
            assertEquals(GravityWatchViewModel.NO_RECENT_REPORT_MESSAGE, viewModel.uiState.value.drivingHazardReason)
            assertTrue(viewModel.uiState.value.canWakeManually)

            viewModel.setLock(LockState.UNLOCKED)
            runCurrent()
            viewModel.setRearTrunkOpen(true)
            runCurrent()
            repo.snapshot = repo.snapshot.copy(lockState = LockState.UNLOCKED)
            viewModel.refreshVehicles()
            runCurrent()
            viewModel.setLock(LockState.LOCKED)
            runCurrent()
            assertTrue(repo.lockStatesSent.isEmpty())
            assertEquals(0, repo.trunkCommandCount)
            // A tap on a held button wakes nothing: the line is the button for that.
            assertEquals(0, repo.wakeCount)

            // The car reports again, parked: the next tap goes through.
            repo.reportClock = { wallStart + testScheduler.currentTime }
            advanceTimeBy(20_000)
            runCurrent()
            assertNull(viewModel.uiState.value.controlsLockedReason)
            assertNull(viewModel.uiState.value.drivingHazardReason)
            assertFalse(viewModel.uiState.value.isWakingVehicle)
            viewModel.setLock(LockState.LOCKED)
            runCurrent()
            assertEquals(listOf(LockState.LOCKED), repo.lockStatesSent)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun silentCarWithOldReport_autoWakesWhenWakeOnOpenEnabled_andAllowsManualWakeWhenNot() = runTest {
        val wallStart = 1_800_000_000_000L
        val repo = awakeUnlockableRepo().apply {
            wakeOnOpenPref = false
            snapshot = snapshot.copy(lastUpdatedMs = wallStart - 10 * 60_000L)
        }
        val viewModel = GravityWatchViewModel.Factory(
            repo,
            elapsedRealtimeMs = { testScheduler.currentTime },
            wallClockMs = { wallStart + testScheduler.currentTime }
        ).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        viewModel.setInteractivePowerState(true)
        runCurrent()
        try {
            // With wakeOnOpen off: does not auto-wake, and offers manual tap-to-wake.
            assertEquals(0, repo.wakeCount)
            assertEquals(GravityWatchViewModel.NO_RECENT_REPORT_MESSAGE, viewModel.uiState.value.drivingHazardReason)
            assertTrue(viewModel.uiState.value.canWakeManually)
            assertFalse(viewModel.uiState.value.isWakingVehicle)

            // Tapping "No recent report · tap to wake" sends a wake-up and enters waking state.
            viewModel.wakeVehicle()
            runCurrent()
            assertEquals(1, repo.wakeCount)
            assertTrue(viewModel.uiState.value.isWakingVehicle)
            assertFalse(viewModel.uiState.value.canWakeManually)

            // If the car still doesn't answer after the wake hold, manual tap-to-wake returns.
            advanceTimeBy(GravityWatchViewModel.WAKE_RETRY_INTERVAL_MS + 1_000L)
            runCurrent()
            assertFalse(viewModel.uiState.value.isWakingVehicle)
            assertTrue(viewModel.uiState.value.canWakeManually)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun watchClockThatIsWrong_doesNotHoldBackACarThatKeepsReporting() = runTest {
        // The watch's clock is an hour ahead of Lucid's: every report looks an hour old. The car
        // sends a new one every few seconds, and that is what counts.
        val carStart = 1_800_000_000_000L
        val repo = awakeUnlockableRepo().apply {
            reportClock = { carStart + (testScheduler.currentTime / 1_500L) * 1_500L }
        }
        val viewModel = GravityWatchViewModel.Factory(
            repo,
            elapsedRealtimeMs = { testScheduler.currentTime },
            wallClockMs = { carStart + 3_600_000L + testScheduler.currentTime }
        ).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        viewModel.setInteractivePowerState(true)
        runCurrent()
        try {
            advanceTimeBy(12_000)
            runCurrent()
            assertTrue(viewModel.uiState.value.isReportOld)
            assertTrue(viewModel.uiState.value.hasLiveReports)
            assertNull(viewModel.uiState.value.drivingHazardReason)
            viewModel.setLock(LockState.UNLOCKED)
            runCurrent()
            assertEquals(listOf(LockState.UNLOCKED), repo.lockStatesSent)
        } finally {
            viewModel.suspendPolling()
        }
    }

    private fun kotlinx.coroutines.test.TestScope.signedInWithClock(
        repo: FakeLucidVehicleRepository,
        wallStart: Long
    ) = GravityWatchViewModel.Factory(
        repo,
        elapsedRealtimeMs = { testScheduler.currentTime },
        wallClockMs = { wallStart + testScheduler.currentTime }
    ).create(GravityWatchViewModel::class.java).also {
        it.login("owner@lucidmotors.com", "password123", LucidRegion.US)
    }

    @Test
    fun oldReportThatSaysInGear_isASilentCarToo_andIsWoken() = runTest {
        // The signal was lost while driving (into a garage); the car then parked and went to
        // sleep. Lucid Cloud still holds "in Drive, 12 m/s", three hours old. Named "Car is in
        // gear" this car was never woken and had no line to tap: stuck, like the awake one was.
        val wallStart = 1_800_000_000_000L
        val repo = awakeUnlockableRepo().apply {
            snapshot = snapshot.copy(
                powerState = PowerState.DRIVE, gearPosition = GearPosition.DRIVE, speedMps = 12.0,
                lastUpdatedMs = wallStart - 3 * 3_600_000L
            )
        }
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            assertEquals(GravityWatchViewModel.NO_RECENT_REPORT_MESSAGE, viewModel.uiState.value.drivingHazardReason)
            assertEquals(1, repo.wakeCount)
            assertTrue(viewModel.uiState.value.isWakingVehicle)
            // What opens the car stays refused: nothing is known about it now.
            viewModel.setLock(LockState.UNLOCKED)
            runCurrent()
            assertTrue(repo.lockStatesSent.isEmpty())

            // No answer: after the usual attempts the line is the button that wakes it.
            advanceTimeBy(600_000)
            runCurrent()
            assertEquals(GravityWatchViewModel.MAX_AUTO_WAKE_ATTEMPTS, repo.wakeCount)
            assertTrue(viewModel.uiState.value.canWakeManually)
            assertEquals(GravityWatchViewModel.NO_RECENT_REPORT_MESSAGE, viewModel.uiState.value.drivingHazardReason)

            // It answers, parked: everything is back.
            repo.snapshot = repo.snapshot.copy(
                powerState = PowerState.CLOUD_1, gearPosition = GearPosition.PARK, speedMps = 0.0
            )
            repo.reportClock = { wallStart + testScheduler.currentTime }
            viewModel.wakeVehicle()
            advanceTimeBy(5_000)
            runCurrent()
            assertNull(viewModel.uiState.value.drivingHazardReason)
            assertFalse(viewModel.uiState.value.isWakingVehicle)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun carThatReportsBeingDrivenNow_isStillCarIsInGear_andIsNotWoken() = runTest {
        val wallStart = 1_800_000_000_000L
        val repo = awakeUnlockableRepo().apply {
            snapshot = snapshot.copy(powerState = PowerState.DRIVE, gearPosition = GearPosition.DRIVE, speedMps = 12.0)
            reportClock = { wallStart + (testScheduler.currentTime / 1_500L) * 1_500L }
        }
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(60_000)
            runCurrent()
            assertEquals(GravityWatchViewModel.CAR_MOVING_MESSAGE, viewModel.uiState.value.drivingHazardReason)
            assertFalse(viewModel.uiState.value.canWakeManually)
            assertEquals(0, repo.wakeCount)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun wakeUpRefusedForRateLimit_isNotAskedAgainInAHurry() = runTest {
        // Lucid's allowance is the account's: the phone app draws on it too. A wake-up refused
        // for asking too often used to be sent again after 5 and after 10 seconds, and once
        // more each time the watch was looked at.
        val wallStart = 1_800_000_000_000L
        for (asleep in listOf(false, true)) {
            val repo = awakeUnlockableRepo().apply {
                snapshot = if (asleep) {
                    snapshot.copy(powerState = PowerState.SLEEP)
                } else {
                    snapshot.copy(lastUpdatedMs = wallStart - 3 * 3_600_000L)
                }
                wakeHasNoEffect = true
                nextWakeError = LucidApiException(8, "RESOURCE_EXHAUSTED")
            }
            val viewModel = signedInWithClock(repo, wallStart)
            runCurrent()
            // Always stopped: a failed assertion must not leave the polling loop running.
            try {
                viewModel.setInteractivePowerState(true)
                runCurrent()
                assertEquals(1, repo.failedWakeCount)
                assertEquals(
                    GravityWatchViewModel.RATE_LIMITED_POLL_INTERVAL_MS,
                    viewModel.uiState.value.currentPollIntervalMs
                )
                val fetchesBefore = repo.fetchStateCount

                // For the whole pause nothing more is sent, also when the wearer looks away and back.
                repeat(5) {
                    advanceTimeBy(9_000)
                    runCurrent()
                    viewModel.setInteractivePowerState(false)
                    runCurrent()
                    viewModel.setInteractivePowerState(true)
                    runCurrent()
                }
                assertEquals("asleep=$asleep", 1, repo.failedWakeCount)
                assertEquals("asleep=$asleep", 0, repo.wakeCount)
                // ...and the car is not polled every second meanwhile.
                assertTrue("asleep=$asleep", repo.fetchStateCount - fetchesBefore <= 12)

                // The pause over (a minute after the refusal), the automatic wake-up is tried again, once.
                advanceTimeBy(GravityWatchViewModel.RATE_LIMIT_BACKOFF_MS - 45_000L + 16_000L)
                runCurrent()
                assertEquals("asleep=$asleep", 1, repo.wakeCount)
            } finally {
                viewModel.suspendPolling()
            }
        }
    }

    @Test
    fun wakeUpRefusedForRateLimit_aTapSendsNothingUntilThePauseIsOver_andIsToldWhy() = runTest {
        val wallStart = 1_800_000_000_000L
        val repo = awakeUnlockableRepo().apply {
            snapshot = snapshot.copy(powerState = PowerState.SLEEP)
            wakeHasNoEffect = true
            wakeOnOpenPref = false
        }
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            repo.nextWakeError = LucidApiException(8, "RESOURCE_EXHAUSTED")
            viewModel.wakeVehicle()
            runCurrent()
            assertEquals(1, repo.failedWakeCount)
            // Nothing is waking the car, and the line does not say that something is.
            assertFalse(viewModel.uiState.value.isWakingVehicle)
            assertEquals("Car asleep", viewModel.uiState.value.controlsLockedReason)
            assertEquals("Wake failed: Rate limited, retrying", viewModel.uiState.value.errorMessage)

            // Tapping again and again sends nothing for the whole pause, and each tap is told why.
            repeat(11) {
                advanceTimeBy(5_000)
                runCurrent()
                viewModel.clearMessages()
                viewModel.wakeVehicle()
                runCurrent()
                assertEquals("Wake failed: Rate limited, retrying", viewModel.uiState.value.errorMessage)
            }
            assertEquals(1, repo.failedWakeCount)
            assertEquals(0, repo.wakeCount)

            // The pause over (a minute after the refusal), a tap is a wake-up again.
            advanceTimeBy(5_000)
            runCurrent()
            viewModel.clearMessages()
            viewModel.wakeVehicle()
            runCurrent()
            assertEquals(1, repo.wakeCount)
            assertTrue(viewModel.uiState.value.isWakingVehicle)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun wakeUpRefusedForRateLimit_doesNotSayWakingCarWhileNothingIsSent() = runTest {
        // With "Wake car on open" on, the line used to read "Waking car…" for the rest of the
        // pause, and was no button meanwhile, although Lucid had refused the only wake-up sent.
        val wallStart = 1_800_000_000_000L
        val repo = awakeUnlockableRepo().apply {
            snapshot = snapshot.copy(powerState = PowerState.SLEEP)
            wakeHasNoEffect = true
            nextWakeError = LucidApiException(8, "RESOURCE_EXHAUSTED")
        }
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            assertEquals(1, repo.failedWakeCount)
            repeat(11) {
                advanceTimeBy(5_000)
                runCurrent()
                assertFalse(viewModel.uiState.value.isWakingVehicle)
                assertEquals("Car asleep", viewModel.uiState.value.controlsLockedReason)
                assertEquals(0, repo.wakeCount)
            }
            // The pause over, the app tries again by itself, and says so.
            advanceTimeBy(21_000)
            runCurrent()
            assertEquals(1, repo.wakeCount)
            assertTrue(viewModel.uiState.value.isWakingVehicle)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun wakeUpHeldBackAfterARefusalBeforeThisScreenOpened_isNotSent_andThePauseGoesOn() = runTest {
        // Lucid refused a wake-up, the app was closed and opened again 20 seconds later. The new
        // screen knows nothing of it; the repository does, and sends nothing for the 40 s left.
        val wallStart = 1_800_000_000_000L
        val repo = awakeUnlockableRepo().apply {
            snapshot = snapshot.copy(powerState = PowerState.SLEEP)
            wakeHasNoEffect = true
            nextWakeError = WakeHeldBackException(waitMs = 40_000L, refusedByLucid = true)
        }
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            assertEquals(1, repo.failedWakeCount)
            assertFalse(viewModel.uiState.value.isWakingVehicle)
            assertEquals("Wake failed: Rate limited, retrying", viewModel.uiState.value.errorMessage)
            // Polling slows down as after the refusal itself.
            assertEquals(
                GravityWatchViewModel.RATE_LIMITED_POLL_INTERVAL_MS,
                viewModel.uiState.value.currentPollIntervalMs
            )

            // Looking away and back does not start a wake-up either.
            advanceTimeBy(20_000)
            runCurrent()
            viewModel.setInteractivePowerState(false)
            runCurrent()
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(19_000)
            runCurrent()
            assertEquals(0, repo.wakeCount)

            advanceTimeBy(17_000)
            runCurrent()
            assertEquals(1, repo.wakeCount)

            // The wake-up that was held back was no attempt: all the automatic ones are still made.
            advanceTimeBy(600_000)
            runCurrent()
            assertEquals(GravityWatchViewModel.MAX_AUTO_WAKE_ATTEMPTS, repo.wakeCount)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun wakeUpAlreadyOnItsWayToTheCar_isNotSentTwice_andTheLineSaysWaking() = runTest {
        // A wake-up Lucid accepted 10 seconds ago (the app was closed and opened again, or a
        // command took one with it): that one is waited for, as if this screen had sent it.
        val wallStart = 1_800_000_000_000L
        val repo = awakeUnlockableRepo().apply {
            snapshot = snapshot.copy(powerState = PowerState.SLEEP)
            wakeHasNoEffect = true
            nextWakeError = WakeHeldBackException(waitMs = 20_000L, refusedByLucid = false)
        }
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            assertTrue(viewModel.uiState.value.isWakingVehicle)
            assertNull(viewModel.uiState.value.errorMessage)

            advanceTimeBy(19_000)
            runCurrent()
            assertEquals(0, repo.wakeCount)
            assertTrue(viewModel.uiState.value.isWakingVehicle)

            // The car did not answer that one: the next attempt follows at the usual pace.
            advanceTimeBy(3_000)
            runCurrent()
            assertEquals(1, repo.wakeCount)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun wakeUpThatKeepsFailing_isAskedAgainOnceInSeconds_thenAtTheUsualPace() = runTest {
        // One failed request is repeated after five seconds (Lucid Cloud drops one now and then).
        // When it fails again, three in twelve seconds per look, and four more per tap, only add
        // to whatever is wrong: the next waits half a minute, like one that was sent.
        val wallStart = 1_800_000_000_000L
        val repo = FakeLucidVehicleRepository().apply {
            everyWakeError = java.io.IOException("connection reset")
        }
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            assertEquals(1, repo.failedWakeCount)
            assertEquals("Waking car…", viewModel.uiState.value.controlsLockedReason)

            advanceTimeBy(GravityWatchViewModel.WAKE_FAILED_RETRY_MS + GravityWatchViewModel.FAST_POLL_INTERVAL_MS)
            runCurrent()
            assertEquals(2, repo.failedWakeCount)
            // Nothing is on its way to the car: the line says "asleep" and can be tapped...
            assertFalse(viewModel.uiState.value.isWakingVehicle)
            assertEquals("Car asleep", viewModel.uiState.value.controlsLockedReason)
            assertTrue(viewModel.uiState.value.canWakeManually)
            // ...and a tap during the wait sends nothing and is told why.
            viewModel.clearMessages()
            viewModel.wakeVehicle()
            runCurrent()
            assertEquals(2, repo.failedWakeCount)
            assertEquals("Wake failed: Network error", viewModel.uiState.value.errorMessage)

            advanceTimeBy(20_000)
            runCurrent()
            assertEquals(2, repo.failedWakeCount)
            advanceTimeBy(15_000)
            runCurrent()
            assertEquals(3, repo.failedWakeCount)

            // Three automatic attempts, as for a car that does not answer; then it is the wearer's.
            advanceTimeBy(600_000)
            runCurrent()
            assertEquals(GravityWatchViewModel.MAX_AUTO_WAKE_ATTEMPTS, repo.failedWakeCount)
            assertEquals(0, repo.wakeCount)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun wakeUpThatLucidRefusesOutright_isNotRepeatedUnasked() = runTest {
        // "Not permitted" (or no such car, not supported) gets the same answer five seconds later.
        val wallStart = 1_800_000_000_000L
        val repo = FakeLucidVehicleRepository().apply {
            everyWakeError = LucidApiException(7, "PERMISSION_DENIED")
        }
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            assertEquals(1, repo.failedWakeCount)
            assertFalse(viewModel.uiState.value.isWakingVehicle)
            assertEquals("Wake failed: Not permitted", viewModel.uiState.value.errorMessage)

            advanceTimeBy(600_000)
            runCurrent()
            assertEquals(1, repo.failedWakeCount)
            assertTrue(viewModel.uiState.value.canWakeManually)

            // The wearer can ask again; that one is not followed by automatic ones either.
            viewModel.wakeVehicle()
            runCurrent()
            assertEquals(2, repo.failedWakeCount)
            advanceTimeBy(600_000)
            runCurrent()
            assertEquals(2, repo.failedWakeCount)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun silentCarWhoseLastReportSaysUpdating_isNotWokenUnasked_andTakesNoCommand() = runTest {
        // A car that is being flashed is a likely one to send nothing for five minutes. Its old
        // report says "Updating" (awake), which used to make it a silent car like any other:
        // three wake-ups on open.
        val wallStart = 1_800_000_000_000L
        val repo = awakeUnlockableRepo().apply {
            snapshot = snapshot.copy(
                powerState = PowerState.LIVE_UPDATE,
                lastUpdatedMs = wallStart - 3 * 3_600_000L,
                lockState = LockState.UNLOCKED,
                hvacPower = HvacPower.ON
            )
            wakeHasNoEffect = true
        }
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(120_000)
            runCurrent()
            assertEquals(0, repo.wakeCount)
            assertFalse(viewModel.uiState.value.isWakingVehicle)
            assertEquals("Car updating", viewModel.uiState.value.controlsLockedReason)

            // Nothing is sent to it, and a tap on a held button does not wake it.
            viewModel.setClimate(false)
            runCurrent()
            viewModel.setLock(LockState.LOCKED)
            advanceTimeBy(5_000)
            runCurrent()
            assertEquals(0, repo.climateCommandCount)
            assertTrue(repo.lockStatesSent.isEmpty())
            assertEquals(0, repo.wakeCount)

            // The report may be an old one from a car that finished long ago: the wearer can ask.
            assertTrue(viewModel.uiState.value.canWakeManually)
            viewModel.wakeVehicle()
            runCurrent()
            assertEquals(1, repo.wakeCount)
            // That one wake-up is not followed by automatic ones.
            advanceTimeBy(600_000)
            runCurrent()
            assertEquals(1, repo.wakeCount)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun nearlyEmptyCar_isNotWokenByOpeningTheApp_onlyWhenTheWearerAsks() = runTest {
        // Awake, a car draws on its drive battery, and one left empty can no longer be woken by
        // anything. Opening the app to see how much is left must not be what uses it up.
        val repo = FakeLucidVehicleRepository().apply {
            snapshot = snapshot.copy(batteryPercent = 4.0, chargeState = ChargeState.NOT_CONNECTED)
            wakeHasNoEffect = true
        }
        val viewModel = signedIn(repo)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(120_000)
            runCurrent()
            assertEquals(0, repo.wakeCount)
            assertEquals("Car asleep", viewModel.uiState.value.controlsLockedReason)
            assertFalse(viewModel.uiState.value.isWakingVehicle)
            // Looking away and back does not wake it either.
            viewModel.setInteractivePowerState(false)
            runCurrent()
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(120_000)
            runCurrent()
            assertEquals(0, repo.wakeCount)

            // The line is a button, as for any sleeping car: one tap, one wake-up, and no
            // automatic ones after it.
            assertTrue(viewModel.uiState.value.canWakeManually)
            viewModel.wakeVehicle()
            runCurrent()
            assertEquals(1, repo.wakeCount)
            assertEquals("Waking car…", viewModel.uiState.value.controlsLockedReason)
            advanceTimeBy(600_000)
            runCurrent()
            assertEquals(1, repo.wakeCount)
            assertEquals("Car asleep", viewModel.uiState.value.controlsLockedReason)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun carAboveTheLowBatteryMark_orCharging_orWithNoReading_isWokenOnOpenAsBefore() = runTest {
        val base = FakeLucidVehicleRepository().snapshot
        val cars = mapOf(
            "just above the mark" to base.copy(batteryPercent = 5.5, chargeState = ChargeState.NOT_CONNECTED),
            // Charging: what it draws awake comes from the charger.
            "low and charging" to base.copy(batteryPercent = 3.0, chargeState = ChargeState.CHARGING),
            // A level kept from an earlier report, or the zero that stands for "no reading".
            "no reading in this report" to base.copy(batteryPercent = 0.0, hasBatteryReading = false)
        )
        for ((name, car) in cars) {
            val repo = FakeLucidVehicleRepository().apply {
                snapshot = car
                wakeHasNoEffect = true
            }
            val viewModel = signedIn(repo)
            runCurrent()
            try {
                viewModel.setInteractivePowerState(true)
                runCurrent()
                assertEquals(name, 1, repo.wakeCount)
            } finally {
                viewModel.suspendPolling()
            }
        }
    }

    @Test
    fun rateLimitAnswerThatAsksForALongerWait_isGivenIt_andALaterRefusalDoesNotCutItShort() = runTest {
        val wallStart = 1_800_000_000_000L
        val repo = awakeUnlockableRepo().apply {
            reportClock = { wallStart + testScheduler.currentTime }
        }
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            // Lucid asks for three minutes with the refusal; the app's own pause is one.
            repo.nextStateFetchError = LucidApiException(8, "RESOURCE_EXHAUSTED", retryAfterMs = 180_000L)
            advanceTimeBy(GravityWatchViewModel.IDLE_POLL_INTERVAL_MS)
            runCurrent()
            assertTrue(viewModel.uiState.value.isRateLimited)

            // A command refused 100 seconds in, with no wait named, starts the usual minute.
            // That must not end the three minutes at 160 seconds.
            advanceTimeBy(100_000)
            runCurrent()
            repo.nextHornError = LucidApiException(8, "RESOURCE_EXHAUSTED")
            viewModel.honkHorn()
            runCurrent()

            // 15 seconds before the three minutes are over, reads still come at the slow pace.
            advanceTimeBy(65_000)
            runCurrent()
            val slow = repo.fetchStateCount
            advanceTimeBy(9_000)
            runCurrent()
            assertTrue(repo.fetchStateCount - slow <= 1)

            // Over: the usual pace is back.
            advanceTimeBy(20_000)
            runCurrent()
            val usual = repo.fetchStateCount
            advanceTimeBy(9_000)
            runCurrent()
            assertEquals(3, repo.fetchStateCount - usual)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun vehicleListRefusedWithALongWait_slowsTheStateReadsForTheUsualMinuteOnly() = runTest {
        // Lucid limits GetUserVehicles to about five calls a minute and GetVehicleState not at
        // all, as far as is known. Four minutes asked for with a refused list are for the list:
        // the car's state is read at the usual pace again after the minute every refusal costs.
        val wallStart = 1_800_000_000_000L
        val repo = awakeUnlockableRepo().apply {
            reportClock = { wallStart + testScheduler.currentTime }
        }
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            advanceTimeBy(20_000)
            runCurrent()
            repo.nextVehiclesFetchError = LucidApiException(8, "RESOURCE_EXHAUSTED", retryAfterMs = 240_000L)
            viewModel.refreshVehicles()
            runCurrent()
            assertTrue(viewModel.uiState.value.isRateLimited)

            // Inside the minute: the slow pace.
            advanceTimeBy(30_000)
            runCurrent()
            val slow = repo.fetchStateCount
            advanceTimeBy(9_000)
            runCurrent()
            assertTrue(repo.fetchStateCount - slow <= 1)

            // After it, three minutes before the list may be asked for again: the usual pace.
            advanceTimeBy(30_000)
            runCurrent()
            val usual = repo.fetchStateCount
            advanceTimeBy(9_000)
            runCurrent()
            assertEquals(3, repo.fetchStateCount - usual)
            assertFalse(viewModel.uiState.value.isRateLimited)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun wakeUpRefusedWithALongWait_holdsWakeUpsThatLong_butTheStateReadsOnlyTheUsualMinute() = runTest {
        val wallStart = 1_800_000_000_000L
        val repo = FakeLucidVehicleRepository().apply {
            wakeHasNoEffect = true
            reportClock = { wallStart + testScheduler.currentTime }
            nextWakeError = LucidApiException(8, "RESOURCE_EXHAUSTED", retryAfterMs = 240_000L)
        }
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            assertEquals(1, repo.failedWakeCount)
            assertEquals(0, repo.wakeCount)

            // Two minutes in: the minute of slow reads is over, the wait for wake-ups is not.
            advanceTimeBy(120_000)
            runCurrent()
            val usual = repo.fetchStateCount
            advanceTimeBy(9_000)
            runCurrent()
            assertEquals(3, repo.fetchStateCount - usual)
            assertEquals(0, repo.wakeCount)
            // A tap is told why it has to wait, and sends nothing.
            viewModel.clearMessages()
            viewModel.wakeVehicle()
            runCurrent()
            assertEquals("Wake failed: Rate limited, retrying", viewModel.uiState.value.errorMessage)
            assertEquals(0, repo.wakeCount)
            assertEquals(1, repo.failedWakeCount)

            // After the four minutes a tap wakes the car.
            advanceTimeBy(115_000)
            runCurrent()
            viewModel.wakeVehicle()
            runCurrent()
            assertEquals(1, repo.wakeCount)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun appLeftOnTheScreen_wakesTheCarByItselfOnlyInTheFirstTenMinutes() = runTest {
        // A watch that keeps the app in front: every look used to start three more wake-ups,
        // for as long as the app stayed there.
        val wallStart = 1_800_000_000_000L
        val repo = FakeLucidVehicleRepository().apply { wakeHasNoEffect = true }
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        val round = GravityWatchViewModel.MAX_AUTO_WAKE_ATTEMPTS
        fun lookAwayAndBack() {
            viewModel.setInteractivePowerState(false)
            advanceTimeBy(GravityWatchViewModel.AUTO_WAKE_NEW_ROUND_AFTER_MS + 1_000L)
            runCurrent()
            viewModel.setInteractivePowerState(true)
            runCurrent()
        }
        try {
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(300_000)
            runCurrent()
            assertEquals(round, repo.wakeCount)

            // Five minutes in, a look after a minute away starts another round.
            lookAwayAndBack()
            advanceTimeBy(120_000)
            runCurrent()
            assertEquals(2 * round, repo.wakeCount)

            // Eleven minutes in, it does not: the line is there to tap.
            advanceTimeBy(240_000)
            runCurrent()
            lookAwayAndBack()
            advanceTimeBy(120_000)
            runCurrent()
            assertEquals(2 * round, repo.wakeCount)
            assertEquals("Car asleep", viewModel.uiState.value.controlsLockedReason)
            assertTrue(viewModel.uiState.value.canWakeManually)

            // A tap wakes the car, and is followed by the app's own attempts again.
            viewModel.wakeVehicle()
            advanceTimeBy(120_000)
            runCurrent()
            assertEquals(3 * round + 1, repo.wakeCount)

            // An hour later a look does nothing...
            advanceTimeBy(3_600_000)
            runCurrent()
            lookAwayAndBack()
            advanceTimeBy(120_000)
            runCurrent()
            assertEquals(3 * round + 1, repo.wakeCount)

            // ...and the app opened again (it left the screen, and came back) wakes the car.
            viewModel.suspendPolling()
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(120_000)
            runCurrent()
            assertEquals(4 * round + 1, repo.wakeCount)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun detailsPageWake_isSentToACarThatReadsAsAwake_andIsListedUnderRecent() = runTest {
        // A car that went quiet less than five minutes ago still reads as awake: the status line
        // offers no "tap to wake" for it. The Details page asks nothing of the report.
        val wallStart = 1_800_000_000_000L
        val repo = awakeUnlockableRepo().apply {
            reportClock = { wallStart + testScheduler.currentTime }
        }
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(5_000)
            runCurrent()
            assertFalse(viewModel.uiState.value.canWakeManually)
            assertEquals(0, repo.wakeCount)

            viewModel.wakeVehicle(fromDetails = true)
            runCurrent()
            assertEquals(1, repo.wakeCount)
            assertTrue(viewModel.uiState.value.isWakeRequestUnderWay)
            assertEquals(
                CommandOutcome(GravityWatchViewModel.WAKE_LABEL, CommandResult.ACCEPTED),
                viewModel.uiState.value.recentCommands.first()
            )
            // The home screen does not call an awake car "waking", and holds no control for it.
            assertNull(viewModel.uiState.value.controlsLockedReason)

            // A second tap while that one is on its way sends nothing.
            advanceTimeBy(10_000)
            runCurrent()
            viewModel.wakeVehicle(fromDetails = true)
            runCurrent()
            assertEquals(1, repo.wakeCount)

            // Half a minute after the request it is over, and nothing followed it.
            advanceTimeBy(25_000)
            runCurrent()
            assertFalse(viewModel.uiState.value.isWakeRequestUnderWay)
            advanceTimeBy(300_000)
            runCurrent()
            assertEquals(1, repo.wakeCount)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun detailsPageWake_worksWhileTheCarCannotBeRead() = runTest {
        // Every read fails (Lucid sends something the app cannot make sense of): the status
        // line has only the error to show, and no wake-up to offer.
        val wallStart = 1_800_000_000_000L
        val repo = awakeUnlockableRepo().apply {
            reportClock = { wallStart + testScheduler.currentTime }
        }
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            repo.everyStateFetchError = LucidApiException(13, "unreadable")
            advanceTimeBy(30_000)
            runCurrent()
            assertFalse(viewModel.uiState.value.hasFreshTelemetry)
            assertFalse(viewModel.uiState.value.canWakeManually)
            assertEquals(0, repo.wakeCount)

            viewModel.wakeVehicle(fromDetails = true)
            runCurrent()
            assertEquals(1, repo.wakeCount)
            assertEquals(CommandResult.ACCEPTED, viewModel.uiState.value.recentCommands.first().result)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun detailsPageWake_thatFails_saysSo_andKeepsToThePauseAfterARateLimit() = runTest {
        val wallStart = 1_800_000_000_000L
        val repo = awakeUnlockableRepo().apply {
            reportClock = { wallStart + testScheduler.currentTime }
        }
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(5_000)
            runCurrent()
            repo.nextWakeError = LucidApiException(8, "RESOURCE_EXHAUSTED")
            viewModel.wakeVehicle(fromDetails = true)
            runCurrent()
            assertEquals(1, repo.failedWakeCount)
            assertEquals("Wake failed: Rate limited, retrying", viewModel.uiState.value.errorMessage)
            assertFalse(viewModel.uiState.value.isWakeRequestUnderWay)
            assertEquals(
                CommandOutcome(GravityWatchViewModel.WAKE_LABEL, CommandResult.FAILED),
                viewModel.uiState.value.recentCommands.first()
            )

            // Tapping the row again during the minute sends nothing, and says why.
            advanceTimeBy(30_000)
            runCurrent()
            viewModel.clearMessages()
            viewModel.wakeVehicle(fromDetails = true)
            runCurrent()
            assertEquals(0, repo.wakeCount)
            assertEquals(1, repo.failedWakeCount)
            assertEquals("Wake failed: Rate limited, retrying", viewModel.uiState.value.errorMessage)

            advanceTimeBy(31_000)
            runCurrent()
            viewModel.wakeVehicle(fromDetails = true)
            runCurrent()
            assertEquals(1, repo.wakeCount)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun silentCar_isWokenFirst_andTakesTheCommandOnceItReports() = runTest {
        // "Wake car on open" is off, the car is silent and unlocked, the wearer taps the lock.
        // Sent along with a wake-up, that lock went to a car that was not listening yet.
        val wallStart = 1_800_000_000_000L
        val repo = awakeUnlockableRepo().apply {
            snapshot = snapshot.copy(lastUpdatedMs = wallStart - 3 * 3_600_000L, lockState = LockState.UNLOCKED)
            wakeOnOpenPref = false
            wakeHasNoEffect = true
        }
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            viewModel.setLock(LockState.LOCKED)
            runCurrent()
            assertTrue(repo.lockStatesSent.isEmpty())
            assertEquals(0, repo.wakeCount)

            // The line wakes it. Nothing is sent while the car has not answered.
            viewModel.wakeVehicle()
            runCurrent()
            assertEquals(1, repo.wakeCount)
            assertEquals("Waking car…", viewModel.uiState.value.controlsLockedReason)
            viewModel.setLock(LockState.LOCKED)
            runCurrent()
            assertTrue(repo.lockStatesSent.isEmpty())

            // It reports: the same tap is sent, with no second wake-up.
            repo.reportClock = { wallStart + testScheduler.currentTime }
            advanceTimeBy(2_000)
            runCurrent()
            assertNull(viewModel.uiState.value.controlsLockedReason)
            viewModel.setLock(LockState.LOCKED)
            runCurrent()
            assertEquals(listOf(LockState.LOCKED), repo.lockStatesSent)
            assertEquals(1, repo.wakeCount)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun commandToACarThatIsReporting_sendsNoWakeUp() = runTest {
        val wallStart = 1_800_000_000_000L
        val repo = awakeUnlockableRepo().apply {
            snapshot = snapshot.copy(lockState = LockState.UNLOCKED)
            reportClock = { wallStart + (testScheduler.currentTime / 1_500L) * 1_500L }
        }
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(12_000)
            runCurrent()
            viewModel.setLock(LockState.LOCKED)
            runCurrent()
            assertEquals(listOf(LockState.LOCKED), repo.lockStatesSent)
            assertEquals(0, repo.wakeCount)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun silentCarThatDoesNotAnswer_isLeftToTheWearer_afterTheUsualAttempts() = runTest {
        // Out of coverage, or a wake-up that does not get through.
        val wallStart = 1_800_000_000_000L
        val repo = awakeUnlockableRepo().apply {
            snapshot = snapshot.copy(lastUpdatedMs = wallStart - 3 * 3_600_000L)
        }
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            assertTrue(viewModel.uiState.value.isWakingVehicle)
            assertFalse(viewModel.uiState.value.canWakeManually)

            advanceTimeBy(600_000)
            runCurrent()
            assertEquals(GravityWatchViewModel.MAX_AUTO_WAKE_ATTEMPTS, repo.wakeCount)
            assertFalse(viewModel.uiState.value.isWakingVehicle)
            assertEquals(GravityWatchViewModel.NO_RECENT_REPORT_MESSAGE, viewModel.uiState.value.drivingHazardReason)
            assertTrue(viewModel.uiState.value.canWakeManually)
            // ...and it is no longer polled every second.
            assertEquals(GravityWatchViewModel.IDLE_POLL_INTERVAL_MS, viewModel.uiState.value.currentPollIntervalMs)

            // The line is a button: one tap, one wake-up.
            viewModel.wakeVehicle()
            runCurrent()
            assertEquals(GravityWatchViewModel.MAX_AUTO_WAKE_ATTEMPTS + 1, repo.wakeCount)
            assertTrue(viewModel.uiState.value.isWakingVehicle)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun silentCar_withWakeOnOpenOff_isWokenByATapOnly() = runTest {
        val wallStart = 1_800_000_000_000L
        val repo = awakeUnlockableRepo().apply {
            snapshot = snapshot.copy(lastUpdatedMs = wallStart - 3 * 3_600_000L)
            wakeOnOpenPref = false
        }
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(60_000)
            runCurrent()
            assertEquals(0, repo.wakeCount)
            assertTrue(viewModel.uiState.value.canWakeManually)

            repo.reportClock = { wallStart + testScheduler.currentTime }
            viewModel.wakeVehicle()
            advanceTimeBy(3_000)
            runCurrent()
            assertEquals(1, repo.wakeCount)
            assertNull(viewModel.uiState.value.drivingHazardReason)
            assertFalse(viewModel.uiState.value.canWakeManually)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun silentCar_isWokenOnOpen_andRecoversWhenItReports() = runTest {
        val wallStart = 1_800_000_000_000L
        val repo = awakeUnlockableRepo().apply {
            snapshot = snapshot.copy(lastUpdatedMs = wallStart - 3 * 3_600_000L)
        }
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            assertEquals(1, repo.wakeCount)
            assertTrue(viewModel.uiState.value.isWakingVehicle)
            repo.reportClock = { wallStart + testScheduler.currentTime }
            advanceTimeBy(3_000)
            runCurrent()
            assertNull(viewModel.uiState.value.drivingHazardReason)
            assertFalse(viewModel.uiState.value.isWakingVehicle)
            advanceTimeBy(120_000)
            runCurrent()
            assertEquals(1, repo.wakeCount)
        } finally {
            viewModel.suspendPolling()
        }
    }

    private fun signedIn(repo: FakeLucidVehicleRepository): GravityWatchViewModel =
        GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java).also {
            it.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        }

    @Test
    fun climateButtons_sendWhatTheUserSaw_andNothingWhenTheCarIsAlreadyThere() = runTest {
        // The watch showed everything off, the user goes to turn it on, and the car (someone in
        // it) turned it on a moment earlier. "On" must not become "off".
        val repo = awakeUnlockableRepo().apply {
            snapshot = snapshot.copy(
                hvacPower = HvacPower.ON,
                defrostState = DefrostState.ON,
                maxAcEnabled = true,
                batteryPreconStatus = BatteryPreconStatus.ON
            )
        }
        val viewModel = signedIn(repo)
        advanceUntilIdle()

        viewModel.setClimate(true)
        viewModel.setDefrost(true)
        viewModel.setMaxAc(true)
        viewModel.setBatteryPreconditioning(true)
        advanceUntilIdle()
        assertEquals(0, repo.climateCommandCount)
        assertTrue(repo.defrostCommandsSent.isEmpty())
        assertTrue(repo.maxAcCommandsSent.isEmpty())
        assertTrue(repo.batteryPreconCommandsSent.isEmpty())
        assertFalse(viewModel.uiState.value.areControlsLocked)
        assertNull(viewModel.uiState.value.errorMessage)

        // Named "off", it is sent as off.
        viewModel.setDefrost(false)
        advanceUntilIdle()
        viewModel.setMaxAc(false)
        advanceUntilIdle()
        viewModel.setBatteryPreconditioning(false)
        advanceUntilIdle()
        assertEquals(listOf(DefrostState.OFF), repo.defrostCommandsSent)
        assertEquals(listOf(false), repo.maxAcCommandsSent)
        assertEquals(listOf(BatteryPreconStatus.OFF), repo.batteryPreconCommandsSent)
        // And off again does nothing.
        viewModel.setDefrost(false)
        viewModel.setMaxAc(false)
        advanceUntilIdle()
        assertEquals(1, repo.defrostCommandsSent.size)
        assertEquals(1, repo.maxAcCommandsSent.size)
    }

    @Test
    fun keepClimate_isNotSwappedForPreconditioning_byASetTemperature() = runTest {
        val repo = awakeUnlockableRepo().apply { snapshot = snapshot.copy(hvacPower = HvacPower.KEEP_TEMP) }
        val viewModel = signedIn(repo)
        advanceUntilIdle()

        viewModel.setCabinTargetTemperature(24.0)
        advanceUntilIdle()
        assertEquals(0, repo.climateCommandCount)
        assertEquals(GravityWatchViewModel.KEEP_CLIMATE_ON_MESSAGE, viewModel.uiState.value.errorMessage)
        assertEquals(HvacPower.KEEP_TEMP, viewModel.uiState.value.activeVehicle!!.hvacPower)

        // A temperature that is not a number is never sent, whatever the mode.
        repo.snapshot = repo.snapshot.copy(hvacPower = HvacPower.OFF)
        viewModel.refreshVehicles()
        advanceUntilIdle()
        viewModel.setCabinTargetTemperature(Double.NaN)
        viewModel.setCabinTargetTemperature(Double.POSITIVE_INFINITY)
        advanceUntilIdle()
        assertEquals(0, repo.climateCommandCount)
    }

    @Test
    fun windows_areNeverMovedOnAGuess_orWhenTheyAreAlreadyThere() = runTest {
        val repo = awakeUnlockableRepo().apply { snapshot = snapshot.copy(windowState = WindowState.UNKNOWN) }
        val viewModel = signedIn(repo)
        advanceUntilIdle()

        viewModel.setAllWindows(true)
        viewModel.setAllWindows(false)
        advanceUntilIdle()
        assertTrue(repo.windowCommandsSent.isEmpty())

        for ((state, vent) in listOf(WindowState.OPEN to true, WindowState.PARTIAL to true, WindowState.CLOSED to false)) {
            repo.snapshot = repo.snapshot.copy(windowState = state)
            viewModel.refreshVehicles()
            advanceUntilIdle()
            viewModel.setAllWindows(vent)
            advanceUntilIdle()
            assertTrue("$state, vent=$vent", repo.windowCommandsSent.isEmpty())
        }
        assertFalse(viewModel.uiState.value.areControlsLocked)
    }

    @Test
    fun climateOff_isConfirmedByAReportThatSaysOff_notByOneThatSaysNothing() = runTest {
        val repo = awakeUnlockableRepo().apply {
            snapshot = snapshot.copy(hvacPower = HvacPower.PRECONDITION)
            deferCloudStateUpdateOnCommand = true
        }
        val viewModel = signedIn(repo)
        runCurrent()
        viewModel.setInteractivePowerState(true)
        runCurrent()
        try {
            viewModel.setClimate(false)
            runCurrent()
            assertEquals(1, repo.climateCommandCount)
            assertTrue(viewModel.uiState.value.areControlsLocked)

            // The car names no climate state for a moment: that is not "off".
            repo.snapshot = repo.snapshot.copy(hvacPower = HvacPower.UNKNOWN)
            advanceTimeBy(GravityWatchViewModel.FAST_POLL_INTERVAL_MS * 3)
            runCurrent()
            assertTrue(viewModel.uiState.value.areControlsLocked)

            repo.snapshot = repo.snapshot.copy(hvacPower = HvacPower.OFF)
            advanceTimeBy(GravityWatchViewModel.FAST_POLL_INTERVAL_MS * 2)
            runCurrent()
            assertFalse(viewModel.uiState.value.areControlsLocked)
            assertNull(viewModel.uiState.value.errorMessage)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun carThatIsDriven_keepsItsDefrostAndItsClimate() = runTest {
        val repo = awakeUnlockableRepo().apply {
            snapshot = snapshot.copy(
                powerState = PowerState.DRIVE,
                gearPosition = GearPosition.DRIVE,
                speedMps = 25.0,
                hvacPower = HvacPower.ON,
                defrostState = DefrostState.ON
            )
        }
        val viewModel = signedIn(repo)
        advanceUntilIdle()

        viewModel.setDefrost(false)
        advanceUntilIdle()
        assertEquals(GravityWatchViewModel.CAR_MOVING_MESSAGE, viewModel.uiState.value.errorMessage)
        viewModel.clearMessages()
        viewModel.setClimate(false)
        advanceUntilIdle()
        assertEquals(GravityWatchViewModel.CAR_MOVING_MESSAGE, viewModel.uiState.value.errorMessage)
        assertTrue(repo.defrostCommandsSent.isEmpty())
        assertEquals(0, repo.climateCommandCount)

        // Turning defrost or climate on is never held back.
        repo.snapshot = repo.snapshot.copy(defrostState = DefrostState.OFF)
        viewModel.refreshVehicles()
        advanceUntilIdle()
        viewModel.clearMessages()
        viewModel.setDefrost(true)
        advanceUntilIdle()
        assertEquals(listOf(DefrostState.ON), repo.defrostCommandsSent)
        assertNull(viewModel.uiState.value.errorMessage)
    }

    @Test
    fun leavingTheSeatPage_takesBackSeatTapsThatWereNotSentYet() = runTest {
        val repo = seatTestRepo()
        val viewModel = signedIn(repo)
        runCurrent()
        viewModel.openPage(WatchPage.SEAT_HEAT)
        viewModel.tapSeat(ClimateSeat.DRIVER, SeatClimateKind.HEAT)
        runCurrent()
        assertNotNull(viewModel.uiState.value.seatDraft)

        // Back before the taps are sent: nothing goes to the car, now or later.
        advanceTimeBy(GravityWatchViewModel.SEAT_TAP_SETTLE_MS - 200)
        viewModel.openPage(WatchPage.CLIMATE)
        advanceTimeBy(GravityWatchViewModel.SEAT_TAP_SETTLE_MS * 3)
        runCurrent()
        assertNull(viewModel.uiState.value.seatDraft)
        assertTrue(repo.rearHeatSent.isEmpty())
        assertFalse(viewModel.uiState.value.areControlsLocked)

        // Staying on the page sends them, as before.
        viewModel.openPage(WatchPage.SEAT_HEAT)
        viewModel.tapSeat(ClimateSeat.DRIVER, SeatClimateKind.HEAT)
        advanceTimeBy(GravityWatchViewModel.SEAT_TAP_SETTLE_MS + 100)
        runCurrent()
        assertEquals(1, repo.rearHeatSent.size)
        viewModel.suspendPolling()
    }

    @Test
    fun backAfterALongAbsence_theAppStartsOnItsHomeScreen_andOpenQuestionsAreClosed() = runTest {
        val repo = awakeUnlockableRepo()
        val viewModel = GravityWatchViewModel.Factory(repo, elapsedRealtimeMs = { testScheduler.currentTime })
            .create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        viewModel.setInteractivePowerState(true)
        runCurrent()
        try {
            viewModel.openPage(WatchPage.FLONK)
            val epoch = viewModel.uiState.value.promptEpoch

            // A glance away: the page stays, questions that were open are closed.
            viewModel.setInteractivePowerState(false)
            assertEquals(epoch + 1, viewModel.uiState.value.promptEpoch)
            advanceTimeBy(20_000)
            viewModel.setInteractivePowerState(true)
            runCurrent()
            assertEquals(WatchPage.FLONK, viewModel.uiState.value.currentPage)

            // Away for minutes (screen off, or the app left): back on the home screen, where no
            // single tap honks.
            viewModel.suspendPolling()
            assertEquals(epoch + 2, viewModel.uiState.value.promptEpoch)
            advanceTimeBy(GravityWatchViewModel.RETURN_HOME_AFTER_MS + 1_000)
            viewModel.setInteractivePowerState(true)
            runCurrent()
            assertEquals(WatchPage.HOME, viewModel.uiState.value.currentPage)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun commandThatCouldNotLeaveTheWatchInTime_isGivenUp_andNeverSentLate() = runTest {
        // "Unlock" is confirmed, the network stalls, the user looks away. A minute later the
        // connection comes back. The command must not go out then.
        val repo = awakeUnlockableRepo()
        val gate = CompletableDeferred<Unit>()
        repo.lockGate = gate
        val viewModel = GravityWatchViewModel.Factory(repo, elapsedRealtimeMs = { testScheduler.currentTime })
            .create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        viewModel.setLock(LockState.UNLOCKED)
        runCurrent()
        assertTrue(viewModel.uiState.value.areControlsLocked)

        advanceTimeBy(GravityWatchViewModel.COMMAND_SEND_WINDOW_MS + 40_000L)
        gate.complete(Unit)
        runCurrent()
        assertTrue(repo.lockStatesSent.isEmpty())
        assertEquals("Unlocking doors failed: Not sent in time", viewModel.uiState.value.errorMessage)
        // A plain failure: nothing was sent, so there is nothing to watch the car for.
        assertNull(viewModel.uiState.value.awaitingVehicleStateLabel)
        assertEquals(LockState.LOCKED, viewModel.uiState.value.activeVehicle!!.lockState)
        viewModel.suspendPolling()
    }

    @Test
    fun commandThatLeavesTheWatchWithinItsTime_isSent() = runTest {
        val repo = awakeUnlockableRepo()
        val gate = CompletableDeferred<Unit>()
        repo.lockGate = gate
        val viewModel = GravityWatchViewModel.Factory(repo, elapsedRealtimeMs = { testScheduler.currentTime })
            .create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        viewModel.setLock(LockState.UNLOCKED)
        runCurrent()
        advanceTimeBy(GravityWatchViewModel.COMMAND_SEND_WINDOW_MS - 1_000L)
        gate.complete(Unit)
        runCurrent()
        assertEquals(listOf(LockState.UNLOCKED), repo.lockStatesSent)
        viewModel.suspendPolling()
    }

    @Test
    fun backHoursAfterACommand_itsFateIsSaidAtOnce_notAfterTheRestOfItsWaitingTime() = runTest {
        for (carLockedMeanwhile in listOf(false, true)) {
            val repo = FakeLucidVehicleRepository().apply {
                deferCloudStateUpdateOnCommand = true
                snapshot = snapshot.copy(powerState = PowerState.CLOUD_1, lockState = LockState.UNLOCKED)
            }
            val viewModel = GravityWatchViewModel(repo, elapsedRealtimeMs = { testScheduler.currentTime })
            viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
            runCurrent()
            try {
                viewModel.setInteractivePowerState(true)
                runCurrent()
                viewModel.setLock(LockState.LOCKED)
                runCurrent()
                // The wrist goes down before the car has confirmed.
                advanceTimeBy(2_000L)
                viewModel.suspendPolling()
                advanceTimeBy(3 * 3_600_000L)
                if (carLockedMeanwhile) repo.snapshot = repo.snapshot.copy(lockState = LockState.LOCKED)

                // Hours later: one read, and the answer. No "Locking doors…" holding the
                // controls for the 43 seconds that were left.
                viewModel.setInteractivePowerState(true)
                runCurrent()
                advanceTimeBy(500L)
                runCurrent()
                assertNull("locked meanwhile: $carLockedMeanwhile", viewModel.uiState.value.awaitingVehicleStateLabel)
                assertFalse(viewModel.uiState.value.areControlsLocked)
                if (carLockedMeanwhile) {
                    assertNull(viewModel.uiState.value.errorMessage)
                    assertEquals(LockState.LOCKED, viewModel.uiState.value.activeVehicle!!.lockState)
                } else {
                    // The owner who walked away believing the car locked is told it did not.
                    assertEquals("Locking doors not confirmed by car", viewModel.uiState.value.errorMessage)
                    assertEquals(LockState.UNLOCKED, viewModel.uiState.value.activeVehicle!!.lockState)
                }
            } finally {
                viewModel.suspendPolling()
            }
        }
    }

    @Test
    fun chargePortWithNoReading_isNotSentOpenOrClose() = runTest {
        val repo = awakeUnlockableRepo().apply {
            snapshot = snapshot.copy(chargePortState = DoorState.UNKNOWN)
        }
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.areControlsLocked)

        // The port would be taken for closed and "open" sent, to a port that may be open.
        viewModel.toggleChargePort()
        viewModel.setChargePortOpen(true)
        viewModel.setChargePortOpen(false)
        advanceUntilIdle()
        assertEquals(0, repo.chargePortCommandCount)
        assertFalse(viewModel.uiState.value.areControlsLocked)

        // With a reading the same tap goes through.
        repo.snapshot = repo.snapshot.copy(chargePortState = DoorState.CLOSED)
        viewModel.refreshVehicles()
        advanceUntilIdle()
        viewModel.toggleChargePort()
        advanceUntilIdle()
        assertEquals(1, repo.chargePortCommandCount)
    }

    @Test
    fun reportWithoutLockAndDoorReadings_doesNotConfirmACommand() = runTest {
        val repo = awakeUnlockableRepo().apply {
            snapshot = snapshot.copy(lockState = LockState.UNLOCKED)
        }
        val viewModel = GravityWatchViewModel.Factory(repo) { testScheduler.currentTime }
            .create(GravityWatchViewModel::class.java)
        val feedback = mutableListOf<CommandFeedback>()
        val collector = launch { viewModel.commandFeedback.collect { feedback += it } }
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()

            val commands = listOf<Pair<String, () -> Unit>>(
                "Locking doors" to { viewModel.setLock(LockState.LOCKED) },
                "Opening Frunk" to { viewModel.setFrunkOpen(true) },
                "Opening Rear Trunk" to { viewModel.setRearTrunkOpen(true) },
                "Opening Charge Port" to { viewModel.setChargePortOpen(true) }
            )
            for ((label, send) in commands) {
                // The car's reports leave the body section out: the lock and the doors in them
                // are carried over from an earlier report, under a new report time.
                repo.snapshot = repo.snapshot.copy(hasBodyReading = false)
                send()
                runCurrent()
                advanceTimeBy(5_000)
                runCurrent()
                // The value matches what was asked, but the car has not said so in this report.
                assertEquals(label, viewModel.uiState.value.awaitingVehicleStateLabel)
                assertTrue(label, feedback.isEmpty())

                // A report that does carry the section confirms it.
                repo.snapshot = repo.snapshot.copy(hasBodyReading = true)
                advanceTimeBy(3_000)
                runCurrent()
                assertNull(label, viewModel.uiState.value.awaitingVehicleStateLabel)
                assertEquals(label, listOf(CommandFeedback.CONFIRMED), feedback)
                assertEquals(CommandOutcome(label, CommandResult.CONFIRMED), viewModel.uiState.value.recentCommands.first())
                feedback.clear()
            }
        } finally {
            viewModel.suspendPolling()
            collector.cancel()
        }
    }

    @Test
    fun doneVibration_comesWithTheCarsOwnConfirmation_orForFlashAndHonk_notForMereAcceptance() = runTest {
        val repo = FakeLucidVehicleRepository().apply {
            snapshot = snapshot.copy(powerState = PowerState.CLOUD_1)
        }
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        val feedback = mutableListOf<CommandFeedback>()
        val collector = launch { viewModel.commandFeedback.collect { feedback += it } }
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()

            // Lucid Cloud takes the request for battery preconditioning: that is "accepted", not
            // the car's confirmation, and is not reported as done.
            repo.deferCloudStateUpdateOnCommand = true
            viewModel.toggleBatteryPreconditioning()
            runCurrent()
            assertEquals("Starting Battery Precon", viewModel.uiState.value.awaitingVehicleStateLabel)
            assertTrue(viewModel.uiState.value.recentCommands.isEmpty())
            assertTrue(feedback.isEmpty())
            // The car reports that it is warming its battery: now it is done.
            repo.snapshot = repo.snapshot.copy(batteryPreconStatus = BatteryPreconStatus.ON)
            advanceTimeBy(GravityWatchViewModel.FAST_POLL_INTERVAL_MS)
            runCurrent()
            assertNull(viewModel.uiState.value.awaitingVehicleStateLabel)
            assertEquals(
                CommandOutcome("Starting Battery Precon", CommandResult.CONFIRMED),
                viewModel.uiState.value.recentCommands.first()
            )
            assertEquals(listOf(CommandFeedback.CONFIRMED), feedback)
            repo.deferCloudStateUpdateOnCommand = false

            // Flash and honk change nothing the car reports: accepted is all there is.
            viewModel.honkHorn()
            runCurrent()
            assertEquals(List(2) { CommandFeedback.CONFIRMED }, feedback)
            advanceTimeBy(GravityWatchViewModel.SIGNAL_COOLDOWN_MS + 1)
            viewModel.flashLights()
            runCurrent()
            assertEquals(List(3) { CommandFeedback.CONFIRMED }, feedback)

            // A command the car confirms by reporting the new state.
            viewModel.setFrunkOpen(true)
            runCurrent()
            assertEquals(List(4) { CommandFeedback.CONFIRMED }, feedback)
        } finally {
            viewModel.suspendPolling()
            collector.cancel()
        }
    }

    @Test
    fun batteryPreconditioningTheCarNeverStarts_isReportedAsNotConfirmed() = runTest {
        // Lucid Cloud says OK and the car does nothing. This used to end as "Accepted", in
        // silence, with the toggle still off.
        val repo = FakeLucidVehicleRepository().apply {
            snapshot = snapshot.copy(powerState = PowerState.CLOUD_1)
            deferCloudStateUpdateOnCommand = true
        }
        val viewModel = GravityWatchViewModel.Factory(repo, elapsedRealtimeMs = { testScheduler.currentTime })
            .create(GravityWatchViewModel::class.java)
        val feedback = mutableListOf<CommandFeedback>()
        val collector = launch { viewModel.commandFeedback.collect { feedback += it } }
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            viewModel.setBatteryPreconditioning(true)
            runCurrent()
            assertEquals(listOf(BatteryPreconStatus.ON), repo.batteryPreconCommandsSent)

            advanceTimeBy(GravityWatchViewModel.STATE_CONFIRMATION_TIMEOUT_MS + 2_000)
            runCurrent()
            assertEquals("Starting Battery Precon not confirmed by car", viewModel.uiState.value.errorMessage)
            assertEquals(
                CommandOutcome("Starting Battery Precon", CommandResult.UNCONFIRMED),
                viewModel.uiState.value.recentCommands.first()
            )
            assertEquals(listOf(CommandFeedback.FAILED), feedback)
        } finally {
            viewModel.suspendPolling()
            collector.cancel()
        }
    }

    @Test
    fun chargeThatWasStarting_andEndsInAFault_isReported() = runTest {
        // "Starting Charge" is confirmed, with the "done" vibration, when the car reports a
        // starting stage. A session that then fails only changed a word on the charging page.
        val repo = FakeLucidVehicleRepository().apply {
            snapshot = snapshot.copy(powerState = PowerState.CLOUD_1, chargeState = ChargeState.CABLE_CONNECTED)
            deferCloudStateUpdateOnCommand = true
        }
        val viewModel = GravityWatchViewModel.Factory(repo, elapsedRealtimeMs = { testScheduler.currentTime })
            .create(GravityWatchViewModel::class.java)
        val feedback = mutableListOf<CommandFeedback>()
        val collector = launch { viewModel.commandFeedback.collect { feedback += it } }
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            viewModel.setCharging(true)
            runCurrent()
            repo.snapshot = repo.snapshot.copy(chargeState = ChargeState.ESTABLISHING_SESSION)
            advanceTimeBy(GravityWatchViewModel.FAST_POLL_INTERVAL_MS)
            runCurrent()
            assertEquals(listOf(CommandFeedback.CONFIRMED), feedback)
            assertNull(viewModel.uiState.value.errorMessage)

            // Ten seconds later the charger gives up.
            advanceTimeBy(10_000)
            runCurrent()
            repo.snapshot = repo.snapshot.copy(chargeState = ChargeState.EVSE_MALFUNCTION)
            advanceTimeBy(GravityWatchViewModel.FAST_POLL_INTERVAL_MS)
            runCurrent()
            assertEquals("Starting Charge failed: Charger Fault", viewModel.uiState.value.errorMessage)
            assertEquals(listOf(CommandFeedback.CONFIRMED, CommandFeedback.FAILED), feedback)

            // Said once: the fault is still there on the next reads.
            viewModel.clearMessages()
            advanceTimeBy(10_000)
            runCurrent()
            assertNull(viewModel.uiState.value.errorMessage)
            assertEquals(2, feedback.size)
        } finally {
            viewModel.suspendPolling()
            collector.cancel()
        }
    }

    @Test
    fun chargeThatStarts_isNotReportedAsFailed() = runTest {
        val repo = FakeLucidVehicleRepository().apply {
            snapshot = snapshot.copy(powerState = PowerState.CLOUD_1, chargeState = ChargeState.CABLE_CONNECTED)
            deferCloudStateUpdateOnCommand = true
        }
        val viewModel = GravityWatchViewModel.Factory(repo, elapsedRealtimeMs = { testScheduler.currentTime })
            .create(GravityWatchViewModel::class.java)
        val feedback = mutableListOf<CommandFeedback>()
        val collector = launch { viewModel.commandFeedback.collect { feedback += it } }
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            viewModel.setCharging(true)
            runCurrent()
            repo.snapshot = repo.snapshot.copy(chargeState = ChargeState.CHARGER_PREPARATION)
            advanceTimeBy(GravityWatchViewModel.FAST_POLL_INTERVAL_MS)
            runCurrent()
            repo.snapshot = repo.snapshot.copy(chargeState = ChargeState.CHARGING)
            advanceTimeBy(30_000)
            runCurrent()
            assertNull(viewModel.uiState.value.errorMessage)
            assertEquals(listOf(CommandFeedback.CONFIRMED), feedback)
        } finally {
            viewModel.suspendPolling()
            collector.cancel()
        }
    }

    @Test
    fun seatTapsThatCannotBeSent_areNotDroppedInSilence() = runTest {
        // The read that comes between the last tap and the send fails: the controls freeze,
        // and the taps were given up with a log line. The diagram went back to the car's
        // levels, as if "seat heat off" had gone through.
        val repo = FakeLucidVehicleRepository().apply {
            snapshot = snapshot.copy(powerState = PowerState.CLOUD_1, driverSeatHeatMode = SeatClimateMode.HIGH)
        }
        val viewModel = GravityWatchViewModel.Factory(repo, elapsedRealtimeMs = { testScheduler.currentTime })
            .create(GravityWatchViewModel::class.java)
        val feedback = mutableListOf<CommandFeedback>()
        val collector = launch { viewModel.commandFeedback.collect { feedback += it } }
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            // Tapped half a second before the next read, which fails.
            advanceTimeBy(GravityWatchViewModel.IDLE_POLL_INTERVAL_MS - 500)
            runCurrent()
            viewModel.tapSeat(ClimateSeat.DRIVER, SeatClimateKind.HEAT)
            runCurrent()
            // Not a fault that is asked again in silence: the controls freeze at once.
            repo.everyStateFetchError = LucidApiException(7, "denied")
            advanceTimeBy(GravityWatchViewModel.SEAT_TAP_SETTLE_MS + 100)
            runCurrent()
            assertFalse(viewModel.uiState.value.hasFreshTelemetry)
            assertTrue(repo.frontSeatsSent.isEmpty())
            assertEquals("Setting Seats failed: Not sent in time", viewModel.uiState.value.errorMessage)
            assertEquals(listOf(CommandFeedback.FAILED), feedback)
        } finally {
            viewModel.suspendPolling()
            collector.cancel()
        }
    }

    @Test
    fun carWithUnknownLockState_canBeLocked_butNeverUnlocked() = runTest {
        val repo = awakeUnlockableRepo().apply {
            snapshot = snapshot.copy(lockState = LockState.UNKNOWN)
            deferCloudStateUpdateOnCommand = true
        }
        val viewModel = GravityWatchViewModel.Factory(repo) { testScheduler.currentTime }
            .create(GravityWatchViewModel::class.java)
        val feedback = mutableListOf<CommandFeedback>()
        val collector = launch { viewModel.commandFeedback.collect { feedback += it } }
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            assertFalse(viewModel.uiState.value.areControlsLocked)

            // Unlocking a car that has not said whether it is locked: nothing is sent.
            viewModel.setLock(LockState.UNLOCKED)
            runCurrent()
            assertTrue(repo.lockStatesSent.isEmpty())
            assertFalse(viewModel.uiState.value.areControlsLocked)

            // Locking it is sent, whichever way the button is wired (a toggle locks too).
            viewModel.toggleLock()
            runCurrent()
            assertEquals(listOf(LockState.LOCKED), repo.lockStatesSent)
            assertEquals("Locking doors", viewModel.uiState.value.awaitingVehicleStateLabel)

            // Still unknown: not confirmed. Only the car reporting LOCKED confirms it.
            advanceTimeBy(5_000)
            runCurrent()
            assertEquals("Locking doors", viewModel.uiState.value.awaitingVehicleStateLabel)
            assertTrue(feedback.isEmpty())
            repo.snapshot = repo.snapshot.copy(lockState = LockState.LOCKED)
            advanceTimeBy(3_000)
            runCurrent()
            assertNull(viewModel.uiState.value.awaitingVehicleStateLabel)
            assertEquals(listOf(CommandFeedback.CONFIRMED), feedback)
            assertEquals(
                CommandOutcome("Locking doors", CommandResult.CONFIRMED),
                viewModel.uiState.value.recentCommands.first()
            )
        } finally {
            viewModel.suspendPolling()
            collector.cancel()
        }
    }

    @Test
    fun carThatReportsNoPowerState_isNotCalledAsleep_andCanStillBeWoken() = runTest {
        val repo = FakeLucidVehicleRepository().apply {
            snapshot = snapshot.copy(powerState = PowerState.UNKNOWN)
            wakeOnOpenPref = false
            wakeHasNoEffect = true
        }
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            advanceTimeBy(10_000L)
            runCurrent()

            // Nothing says the car sleeps: the line does not claim it, and the controls stay frozen.
            assertEquals("Status unknown", viewModel.uiState.value.controlsLockedReason)
            assertTrue(viewModel.uiState.value.canWakeManually)
            assertEquals(0, repo.wakeCount)

            // The tap-to-wake offer works as for a sleeping car.
            viewModel.wakeVehicle()
            runCurrent()
            assertEquals(1, repo.wakeCount)
            assertEquals("Waking car…", viewModel.uiState.value.controlsLockedReason)

            // A car that does report a sleep state is still "asleep".
            repo.snapshot = repo.snapshot.copy(powerState = PowerState.SLEEP)
            advanceTimeBy(120_000L)
            runCurrent()
            assertEquals("Car asleep", viewModel.uiState.value.controlsLockedReason)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun carThatReportsNoPowerState_isWokenOnOpenLikeASleepingCar() = runTest {
        val repo = FakeLucidVehicleRepository().apply {
            snapshot = snapshot.copy(powerState = PowerState.UNKNOWN)
        }
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            assertEquals(1, repo.wakeCount)
            advanceTimeBy(5_000L)
            runCurrent()
            assertEquals(PowerState.CLOUD_1, viewModel.uiState.value.activeVehicle?.powerState)
            assertNull(viewModel.uiState.value.controlsLockedReason)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun commandError_isStillThereWhenTheWearerLooksAgain_itsHoldCountsOnlyTimeOnScreen() = runTest {
        val repo = FakeLucidVehicleRepository().apply {
            snapshot = snapshot.copy(powerState = PowerState.CLOUD_1)
        }
        val viewModel = GravityWatchViewModel.Factory(repo) { testScheduler.currentTime }
            .create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()

            repo.nextHornError = LucidApiException(14, "unavailable")
            viewModel.honkHorn()
            runCurrent()
            val message = "Honking horn not confirmed by car"
            assertEquals(message, viewModel.uiState.value.errorMessage)

            // On screen for four seconds, then the wrist goes down and the screen dims.
            advanceTimeBy(4_000L)
            runCurrent()
            viewModel.setInteractivePowerState(false)

            // A minute dimmed, well past the ten seconds: the slow polls succeed, the message stays.
            val fetchesBefore = repo.fetchStateCount
            advanceTimeBy(60_000L)
            runCurrent()
            assertTrue(repo.fetchStateCount > fetchesBefore)
            assertEquals(message, viewModel.uiState.value.errorMessage)

            // The watch goes back to its face for five minutes.
            viewModel.suspendPolling()
            advanceTimeBy(300_000L)
            runCurrent()
            assertEquals(message, viewModel.uiState.value.errorMessage)

            // The wearer looks again: the car is read at once, and the message is there to be
            // read for the six seconds that were left.
            viewModel.setInteractivePowerState(true)
            runCurrent()
            assertTrue(viewModel.uiState.value.hasFreshTelemetry)
            assertEquals(message, viewModel.uiState.value.errorMessage)
            advanceTimeBy(5_000L)
            runCurrent()
            assertEquals(message, viewModel.uiState.value.errorMessage)

            // After that the next successful poll clears it, as before.
            advanceTimeBy(1_000L + GravityWatchViewModel.IDLE_POLL_INTERVAL_MS)
            runCurrent()
            assertNull(viewModel.uiState.value.errorMessage)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun dimmedScreen_neverShowsOldStateAsCurrent_evenWhenNoTimerRan() = runTest {
        val repo = awakeUnlockableRepo()
        // The watch's uptime clock, moved by hand: it runs on while the app does not.
        var now = 0L
        val viewModel = GravityWatchViewModel.Factory(repo, elapsedRealtimeMs = { now })
            .create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            assertNull(viewModel.uiState.value.controlsLockedReason)
            assertEquals(LockState.LOCKED, viewModel.uiState.value.activeVehicle?.lockState)

            // The screen dims (always-on display). From this moment what is drawn says it is not
            // the car's state now: no timer has to fire for that.
            viewModel.setInteractivePowerState(false)
            assertEquals(GravityWatchViewModel.AMBIENT_MESSAGE, viewModel.uiState.value.controlsLockedReason)
            assertTrue(viewModel.uiState.value.areControlsLocked)
            assertFalse(viewModel.uiState.value.canWakeManually)

            // Two hours pass in which Wear OS never runs the app: no poll, no expiry timer.
            now += 2 * 3_600_000L
            assertEquals(GravityWatchViewModel.AMBIENT_MESSAGE, viewModel.uiState.value.controlsLockedReason)

            // The wearer looks again. Until the car has been read the old state stays marked,
            // and no command goes out on it.
            val honksBefore = repo.honkedHornCount
            viewModel.setInteractivePowerState(true)
            assertFalse(viewModel.uiState.value.hasFreshTelemetry)
            assertEquals("Reading car status…", viewModel.uiState.value.controlsLockedReason)
            viewModel.honkHorn()
            assertEquals(honksBefore, repo.honkedHornCount)
            runCurrent()
            assertTrue(viewModel.uiState.value.hasFreshTelemetry)
            assertNull(viewModel.uiState.value.controlsLockedReason)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun dimmedScreen_staysMarkedWhileSlowPollsSucceed_andIsCurrentAgainAtOnceWhenWatched() = runTest {
        val repo = seatTestRepo()
        val viewModel = GravityWatchViewModel.Factory(repo) { testScheduler.currentTime }
            .create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            assertNull(viewModel.uiState.value.controlsLockedReason)

            // A seat tap, and the wrist goes down before it is sent: it is sent all the same.
            viewModel.tapSeat(ClimateSeat.DRIVER, SeatClimateKind.HEAT)
            viewModel.setInteractivePowerState(false)
            assertEquals(GravityWatchViewModel.AMBIENT_MESSAGE, viewModel.uiState.value.controlsLockedReason)
            assertNull(viewModel.uiState.value.commandLockedReason)
            advanceTimeBy(GravityWatchViewModel.SEAT_TAP_SETTLE_MS)
            runCurrent()
            assertEquals(SeatClimateMode.HIGH, repo.snapshot.driverSeatHeatMode)

            // Dimmed for a while: the slow polls succeed and their state is kept, but the screen
            // does not present it as the car's state now.
            val fetchesBefore = repo.fetchStateCount
            advanceTimeBy(95_000L)
            runCurrent()
            assertTrue(repo.fetchStateCount > fetchesBefore)
            assertTrue(viewModel.uiState.value.hasFreshTelemetry)
            assertNull(viewModel.uiState.value.awaitingVehicleStateLabel)
            assertEquals(GravityWatchViewModel.AMBIENT_MESSAGE, viewModel.uiState.value.controlsLockedReason)

            // Looked at again a few seconds after such a poll: the state is recent, and shown.
            viewModel.setInteractivePowerState(true)
            assertNull(viewModel.uiState.value.controlsLockedReason)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun lockConfirmedWhileADoorOrTheFrunkIsOpen_namesWhatIsOpen_insteadOfAPlainSuccess() = runTest {
        val repo = awakeUnlockableRepo().apply {
            snapshot = snapshot.copy(
                lockState = LockState.UNLOCKED,
                frontLeftDoor = DoorState.AJAR,
                frunkState = DoorState.OPEN
            )
        }
        val viewModel = GravityWatchViewModel.Factory(repo) { testScheduler.currentTime }
            .create(GravityWatchViewModel::class.java)
        val feedback = mutableListOf<CommandFeedback>()
        val collector = launch { viewModel.commandFeedback.collect { feedback += it } }
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()

            // The car locks, and says so, with a door ajar and the frunk open.
            viewModel.setLock(LockState.LOCKED)
            runCurrent()
            assertEquals(listOf(LockState.LOCKED), repo.lockStatesSent)
            assertEquals(LockState.LOCKED, viewModel.uiState.value.activeVehicle?.lockState)
            assertNull(viewModel.uiState.value.awaitingVehicleStateLabel)
            // Not a plain success: what is open is named, with the vibration that asks for a look.
            assertEquals("Open: FL, Frunk", viewModel.uiState.value.errorMessage)
            assertEquals(listOf(CommandFeedback.FAILED), feedback)
            // The lock command itself was confirmed, and is recorded as such.
            assertEquals(
                CommandOutcome("Locking doors", CommandResult.CONFIRMED),
                viewModel.uiState.value.recentCommands.first()
            )
            // The notice outlives the polls that follow, like a command's error.
            advanceTimeBy(5_000L)
            runCurrent()
            assertEquals("Open: FL, Frunk", viewModel.uiState.value.errorMessage)

            // With everything shut a Lock is a plain success.
            repo.snapshot = repo.snapshot.copy(
                lockState = LockState.UNLOCKED,
                frontLeftDoor = DoorState.CLOSED,
                frunkState = DoorState.CLOSED
            )
            advanceTimeBy(15_000L)
            runCurrent()
            assertNull(viewModel.uiState.value.errorMessage)
            feedback.clear()
            viewModel.setLock(LockState.LOCKED)
            runCurrent()
            assertNull(viewModel.uiState.value.errorMessage)
            assertEquals(listOf(CommandFeedback.CONFIRMED), feedback)

            // Unlocking with a door open has nothing to add.
            repo.snapshot = repo.snapshot.copy(frontLeftDoor = DoorState.OPEN)
            advanceTimeBy(5_000L)
            runCurrent()
            feedback.clear()
            viewModel.setLock(LockState.UNLOCKED)
            runCurrent()
            assertNull(viewModel.uiState.value.errorMessage)
            assertEquals(listOf(CommandFeedback.CONFIRMED), feedback)
        } finally {
            viewModel.suspendPolling()
            collector.cancel()
        }
    }

    private fun storedSession() = LucidSession(
        uid = "u-1",
        idToken = "token-1",
        refreshToken = "ref-1",
        gigyaJwt = "gig-1",
        expiryTimeSec = Int.MAX_VALUE,
        userEmail = "owner@lucidmotors.com",
        firstName = "Taylor",
        lastName = "Chen",
        region = LucidRegion.US
    )

    @Test
    fun watchWithoutScreenLock_theLockRequirementCannotBeTurnedOff_withoutThePassword() = runTest {
        // The watch still holds the owner's sign-in and has no screen lock: whoever picks it up
        // opens the app without entering anything.
        val repo = awakeUnlockableRepo().apply { currentSession = storedSession() }
        val viewModel = GravityWatchViewModel.Factory(repo, isDeviceSecure = { false })
            .create(GravityWatchViewModel::class.java)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.isAuthenticated)
        assertFalse(viewModel.uiState.value.areControlsLocked)

        viewModel.toggleScreenLockRequired()

        assertTrue(viewModel.uiState.value.requireScreenLock)
        assertTrue(repo.requireLock)
        assertEquals(
            GravityWatchViewModel.LOCK_SETTING_NEEDS_SIGN_IN_MESSAGE,
            viewModel.uiState.value.errorMessage
        )
        viewModel.clearMessages()
        viewModel.toggleLock()
        advanceUntilIdle()
        assertTrue(repo.lockStatesSent.isEmpty())
        assertEquals(GravityWatchViewModel.SCREEN_LOCK_NEEDED_MESSAGE, viewModel.uiState.value.errorMessage)
    }

    @Test
    fun screenLockSetAfterTheWatchWasSeenWithoutOne_opensNothing_untilThePasswordIsEntered() = runTest {
        var secure = false
        val repo = awakeUnlockableRepo().apply { currentSession = storedSession() }
        val viewModel = GravityWatchViewModel.Factory(repo, isDeviceSecure = { secure })
            .create(GravityWatchViewModel::class.java)
        advanceUntilIdle()
        assertTrue(repo.seenWithoutLock)

        // Whoever holds the watch sets a PIN of their own.
        secure = true
        val openingCommands = listOf<() -> Unit>(
            viewModel::toggleLock,
            viewModel::toggleFrunk,
            viewModel::toggleRearTrunk,
            viewModel::toggleChargePort,
            { viewModel.setAllWindows(true) }
        )
        openingCommands.forEach { command ->
            viewModel.clearMessages()
            command()
            advanceUntilIdle()
            // The watch has a lock, so "lock needed" would not tell the owner what to do.
            assertEquals(
                GravityWatchViewModel.SCREEN_LOCK_NOT_TRUSTED_MESSAGE,
                viewModel.uiState.value.errorMessage
            )
        }
        viewModel.toggleScreenLockRequired()
        assertTrue(repo.requireLock)
        assertTrue(repo.lockStatesSent.isEmpty())
        assertEquals(0, repo.frunkCommandCount)
        assertEquals(0, repo.trunkCommandCount)
        assertEquals(0, repo.chargePortCommandCount)
        assertTrue(repo.windowCommandsSent.isEmpty())

        // Nor after the app is started anew: what was seen is stored.
        val restarted = GravityWatchViewModel.Factory(repo, isDeviceSecure = { secure })
            .create(GravityWatchViewModel::class.java)
        advanceUntilIdle()
        assertTrue(restarted.uiState.value.isAuthenticated)
        restarted.toggleLock()
        advanceUntilIdle()
        restarted.toggleScreenLockRequired()
        assertTrue(repo.lockStatesSent.isEmpty())
        assertTrue(repo.requireLock)
        assertEquals(
            GravityWatchViewModel.LOCK_SETTING_NEEDS_SIGN_IN_MESSAGE,
            restarted.uiState.value.errorMessage
        )

        // The owner signs out and in again with the password: the lock on the watch is theirs.
        restarted.logout()
        advanceUntilIdle()
        assertTrue(repo.seenWithoutLock)
        restarted.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        advanceUntilIdle()
        assertFalse(repo.seenWithoutLock)
        restarted.toggleLock()
        advanceUntilIdle()
        assertEquals(listOf(LockState.UNLOCKED), repo.lockStatesSent)
    }

    @Test
    fun watchWithoutScreenLock_theOwnerMayTurnTheRequirementOff_forTenMinutesAfterThePassword() = runTest {
        var now = 1_000_000L
        val repo = awakeUnlockableRepo()
        val viewModel = GravityWatchViewModel.Factory(repo, isDeviceSecure = { false }) { now }
            .create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        advanceUntilIdle()
        // Signing in does not hide that the watch has no lock.
        assertTrue(repo.seenWithoutLock)

        now += GravityWatchViewModel.LOCK_SETTING_AFTER_SIGN_IN_MS - 1
        viewModel.toggleScreenLockRequired()

        assertFalse(viewModel.uiState.value.requireScreenLock)
        assertFalse(repo.requireLock)
        assertNull(viewModel.uiState.value.errorMessage)

        // Turning it on is always possible; off again is still within the ten minutes.
        viewModel.toggleScreenLockRequired()
        assertTrue(repo.requireLock)
        viewModel.toggleScreenLockRequired()
        assertFalse(repo.requireLock)
    }

    @Test
    fun watchWithoutScreenLock_tenMinutesAfterThePassword_theRequirementStaysOn() = runTest {
        var now = 1_000_000L
        val repo = awakeUnlockableRepo()
        val viewModel = GravityWatchViewModel.Factory(repo, isDeviceSecure = { false }) { now }
            .create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        advanceUntilIdle()

        now += GravityWatchViewModel.LOCK_SETTING_AFTER_SIGN_IN_MS
        viewModel.toggleScreenLockRequired()

        assertTrue(viewModel.uiState.value.requireScreenLock)
        assertTrue(repo.requireLock)
        assertEquals(
            GravityWatchViewModel.LOCK_SETTING_NEEDS_SIGN_IN_MESSAGE,
            viewModel.uiState.value.errorMessage
        )

        // The ten minutes are not stored: an app started anew, with the clock back where the
        // password was entered, has none.
        now = 1_000_000L
        assertNotNull(repo.currentSession)
        val restarted = GravityWatchViewModel.Factory(repo, isDeviceSecure = { false }) { now }
            .create(GravityWatchViewModel::class.java)
        advanceUntilIdle()
        restarted.toggleScreenLockRequired()
        assertTrue(repo.requireLock)
    }

    @Test
    fun watchWithItsOwnersScreenLock_theRequirementCanBeTurnedOffAtAnyTime() = runTest {
        // A stored sign-in, a watch that has had its lock all along: no password needed.
        val repo = awakeUnlockableRepo().apply { currentSession = storedSession() }
        val viewModel = GravityWatchViewModel.Factory(repo, isDeviceSecure = { true })
            .create(GravityWatchViewModel::class.java)
        advanceUntilIdle()
        assertFalse(repo.seenWithoutLock)

        viewModel.toggleLock()
        advanceUntilIdle()
        assertEquals(listOf(LockState.UNLOCKED), repo.lockStatesSent)

        viewModel.toggleScreenLockRequired()
        assertFalse(viewModel.uiState.value.requireScreenLock)
        assertFalse(repo.requireLock)
        assertNull(viewModel.uiState.value.errorMessage)
    }

    @Test
    fun requirementTurnedOffByTheOwner_staysOff_andCanAlwaysBeTurnedOn() = runTest {
        // The owner chose to use a watch without a lock: that choice keeps working...
        val repo = awakeUnlockableRepo().apply {
            currentSession = storedSession()
            requireLock = false
        }
        val viewModel = GravityWatchViewModel.Factory(repo, isDeviceSecure = { false })
            .create(GravityWatchViewModel::class.java)
        advanceUntilIdle()

        viewModel.toggleLock()
        advanceUntilIdle()
        assertEquals(listOf(LockState.UNLOCKED), repo.lockStatesSent)

        // ...and anyone may turn the protection on. Off again needs the password.
        viewModel.toggleScreenLockRequired()
        assertTrue(repo.requireLock)
        viewModel.toggleScreenLockRequired()
        assertTrue(repo.requireLock)
        assertEquals(
            GravityWatchViewModel.LOCK_SETTING_NEEDS_SIGN_IN_MESSAGE,
            viewModel.uiState.value.errorMessage
        )
    }

    @Test
    fun screenLockRemovedWhileTheAppIsOpen_isNoticedWhenTheWatchIsLookedAtAgain() = runTest {
        var secure = true
        val repo = awakeUnlockableRepo().apply { currentSession = storedSession() }
        val viewModel = GravityWatchViewModel.Factory(repo, isDeviceSecure = { secure })
            .create(GravityWatchViewModel::class.java)
        advanceUntilIdle()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            assertFalse(repo.seenWithoutLock)

            // The lock is taken off the watch and the app looked at, with nothing tapped; then a
            // new PIN is set.
            viewModel.setInteractivePowerState(false)
            secure = false
            viewModel.setInteractivePowerState(true)
            runCurrent()
            assertTrue(repo.seenWithoutLock)
            secure = true

            viewModel.toggleLock()
            runCurrent()
            assertTrue(repo.lockStatesSent.isEmpty())
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun demoSession_isMarkedInTheUiState_fromSignInAndFromAStoredSession_untilSignOut() = runTest {
        val repo = awakeUnlockableRepo().apply { demo = true }
        val viewModel = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.isDemoSession)

        viewModel.login("demo@lucidcars.app", "password123", LucidRegion.US)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.isDemoSession)

        // The app is started again with the demo session still stored.
        val restarted = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        advanceUntilIdle()
        assertTrue(restarted.uiState.value.isAuthenticated)
        assertTrue(restarted.uiState.value.isDemoSession)

        restarted.logout()
        advanceUntilIdle()
        assertFalse(restarted.uiState.value.isDemoSession)

        // A real account is not marked.
        repo.demo = false
        restarted.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        advanceUntilIdle()
        assertTrue(restarted.uiState.value.isAuthenticated)
        assertFalse(restarted.uiState.value.isDemoSession)
    }

    @Test
    fun hornAndLights_areHeldBackForOneSecond_afterEitherWasSent() = runTest {
        val repo = awakeUnlockableRepo()
        val viewModel = signedIn(repo)
        runCurrent()
        assertFalse(viewModel.uiState.value.isSignalCoolingDown)

        viewModel.honkHorn()
        runCurrent()
        assertEquals(1, repo.honkedHornCount)
        // The command is over and the controls are free: only the pause holds the next one back.
        assertFalse(viewModel.uiState.value.areControlsLocked)
        assertTrue(viewModel.uiState.value.isSignalCoolingDown)
        assertEquals("Honking horn…", viewModel.uiState.value.signalCooldownLabel)

        // A sleeve brushing the page: nothing more is sent, and nothing is called an error.
        repeat(4) {
            viewModel.honkHorn()
            viewModel.flashLights()
            runCurrent()
            advanceTimeBy(200)
        }
        advanceTimeBy(GravityWatchViewModel.SIGNAL_COOLDOWN_MS - 800 - 100)
        viewModel.honkHorn()
        viewModel.flashLights()
        runCurrent()
        assertEquals(1, repo.honkedHornCount)
        assertEquals(0, repo.flashedLightsCount)
        assertNull(viewModel.uiState.value.errorMessage)
        assertTrue(viewModel.uiState.value.isSignalCoolingDown)
        assertEquals("Honking horn…", viewModel.uiState.value.signalCooldownLabel)

        // One second after the honk: the lights flash, and that holds the horn back in turn.
        advanceTimeBy(200)
        runCurrent()
        assertFalse(viewModel.uiState.value.isSignalCoolingDown)
        assertNull(viewModel.uiState.value.signalCooldownLabel)
        viewModel.flashLights()
        runCurrent()
        assertEquals(1, repo.flashedLightsCount)
        assertEquals("Flashing headlights…", viewModel.uiState.value.signalCooldownLabel)
        viewModel.honkHorn()
        runCurrent()
        assertEquals(1, repo.honkedHornCount)

        advanceTimeBy(GravityWatchViewModel.SIGNAL_COOLDOWN_MS + 100)
        runCurrent()
        viewModel.honkHorn()
        runCurrent()
        assertEquals(2, repo.honkedHornCount)
    }

    @Test
    fun hornThatFailed_holdsTheNextOneBackToo_fromWhenItWasAnswered() = runTest {
        val repo = awakeUnlockableRepo()
        val viewModel = signedIn(repo)
        runCurrent()

        // Lucid Cloud takes eight seconds to answer, and then with an error: the horn may have
        // sounded all the same.
        val gate = CompletableDeferred<Unit>()
        repo.hornGate = gate
        repo.nextHornError = LucidApiException(14, "unavailable")
        viewModel.honkHorn()
        runCurrent()
        assertTrue(viewModel.uiState.value.isSignalCoolingDown)
        advanceTimeBy(8_000)
        gate.complete(Unit)
        runCurrent()
        assertEquals("Honking horn not confirmed by car", viewModel.uiState.value.errorMessage)
        assertFalse(viewModel.uiState.value.areControlsLocked)

        // The five seconds count from the answer, not from the tap.
        repo.hornGate = null
        advanceTimeBy(GravityWatchViewModel.SIGNAL_COOLDOWN_MS - 100)
        viewModel.honkHorn()
        viewModel.flashLights()
        runCurrent()
        assertEquals(0, repo.honkedHornCount)
        assertEquals(0, repo.flashedLightsCount)

        advanceTimeBy(200)
        runCurrent()
        viewModel.honkHorn()
        runCurrent()
        assertEquals(1, repo.honkedHornCount)
    }

    @Test
    fun hornPause_endsWithTheCarOrTheSignIn_itWasFor() = runTest {
        val other = FakeLucidVehicleRepository().snapshot.copy(
            vehicleId = "veh-air-02", nickname = "Air", powerState = PowerState.CLOUD_1
        )
        val repo = awakeUnlockableRepo().apply { extraVehicles = listOf(other) }
        val viewModel = signedIn(repo)
        runCurrent()

        viewModel.honkHorn()
        runCurrent()
        assertTrue(viewModel.uiState.value.isSignalCoolingDown)

        // Another car is chosen: the pause was the first car's.
        viewModel.selectVehicle(other.vehicleId)
        runCurrent()
        assertFalse(viewModel.uiState.value.isSignalCoolingDown)
        viewModel.honkHorn()
        runCurrent()
        assertEquals(2, repo.honkedHornCount)
        assertTrue(viewModel.uiState.value.isSignalCoolingDown)

        // Signed out and in again: no pause is left over, and none ends a later one early.
        viewModel.logout()
        runCurrent()
        assertFalse(viewModel.uiState.value.isSignalCoolingDown)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        advanceTimeBy(GravityWatchViewModel.SIGNAL_COOLDOWN_MS - 200)
        viewModel.flashLights()
        runCurrent()
        assertEquals(1, repo.flashedLightsCount)
        advanceTimeBy(400)
        runCurrent()
        assertTrue(viewModel.uiState.value.isSignalCoolingDown)
    }

    @Test
    fun seatRequest_carriesOnlyTheSeatsTheWearerChanged_notTheOnesTheDraftRemembers() = runTest {
        // The driver's seat heat is on High. A passenger taps their own seat on the watch, and in
        // the second and a half before that is sent the driver turns theirs off in the car.
        val repo = seatTestRepo().apply {
            snapshot = snapshot.copy(driverSeatHeatMode = SeatClimateMode.HIGH)
        }
        val viewModel = signedIn(repo)
        runCurrent()
        viewModel.tapSeat(ClimateSeat.PASSENGER, SeatClimateKind.HEAT)
        runCurrent()
        assertEquals(SeatClimateMode.HIGH, viewModel.uiState.value.seatDraft!!.driverHeat)

        repo.snapshot = repo.snapshot.copy(driverSeatHeatMode = SeatClimateMode.OFF)
        viewModel.refreshVehicles()
        runCurrent()
        assertEquals(SeatClimateMode.OFF, viewModel.uiState.value.activeVehicle!!.driverSeatHeatMode)

        advanceTimeBy(GravityWatchViewModel.SEAT_TAP_SETTLE_MS + 100)
        runCurrent()

        // One request, for the passenger's seat heat and nothing else.
        assertEquals(listOf(listOf(null, null, SeatClimateMode.HIGH)), repo.frontSeatsSent)
        assertEquals(listOf<SeatClimateMode?>(null), repo.rearHeatSent)
        assertEquals(listOf<SeatClimateMode?>(null), repo.passengerVentSent)
        // The driver's seat stays off, and the command is confirmed although that seat is not
        // where the draft had it.
        val car = viewModel.uiState.value.activeVehicle!!
        assertEquals(SeatClimateMode.OFF, car.driverSeatHeatMode)
        assertEquals(SeatClimateMode.HIGH, car.passengerSeatHeatMode)
        assertNull(viewModel.uiState.value.errorMessage)
        assertNull(viewModel.uiState.value.seatDraft)
        assertFalse(viewModel.uiState.value.areControlsLocked)
        assertEquals(
            CommandOutcome("Setting Seats", CommandResult.CONFIRMED),
            viewModel.uiState.value.recentCommands.first()
        )
    }

    @Test
    fun seatCommand_isConfirmedByTheSeatsItSet_whateverAnotherSeatDoesMeanwhile() = runTest {
        val repo = seatTestRepo().apply {
            snapshot = snapshot.copy(driverSeatHeatMode = SeatClimateMode.HIGH)
        }
        val viewModel = signedIn(repo)
        runCurrent()
        viewModel.tapSeat(ClimateSeat.PASSENGER, SeatClimateKind.HEAT)
        // The driver turns their seat down in the car. The watch has not read that when it sends.
        repo.snapshot = repo.snapshot.copy(driverSeatHeatMode = SeatClimateMode.LOW)
        advanceTimeBy(GravityWatchViewModel.SEAT_TAP_SETTLE_MS + 100)
        runCurrent()

        assertEquals(listOf(listOf(null, null, SeatClimateMode.HIGH)), repo.frontSeatsSent)
        val car = viewModel.uiState.value.activeVehicle!!
        assertEquals(SeatClimateMode.LOW, car.driverSeatHeatMode)
        assertEquals(SeatClimateMode.HIGH, car.passengerSeatHeatMode)
        assertFalse(viewModel.uiState.value.areControlsLocked)
        assertEquals(
            CommandOutcome("Setting Seats", CommandResult.CONFIRMED),
            viewModel.uiState.value.recentCommands.first()
        )
        // And it is not called unconfirmed later.
        advanceTimeBy(GravityWatchViewModel.STATE_CONFIRMATION_TIMEOUT_MS + 1_000)
        runCurrent()
        assertNull(viewModel.uiState.value.errorMessage)
    }

    @Test
    fun seatRequest_leavesOutASeatTappedBackToWhereItWas_andOneTheCarHasReachedByItself() = runTest {
        val repo = seatTestRepo().apply {
            snapshot = snapshot.copy(driverSeatVentMode = SeatClimateMode.LOW)
        }
        val viewModel = signedIn(repo)
        runCurrent()
        // Rear: all the way round, back to Off. Passenger: High. Driver: heat on High, which
        // takes the driver's cooling off with it.
        repeat(4) { viewModel.tapSeat(ClimateSeat.REAR, SeatClimateKind.HEAT) }
        viewModel.tapSeat(ClimateSeat.PASSENGER, SeatClimateKind.HEAT)
        viewModel.tapSeat(ClimateSeat.DRIVER, SeatClimateKind.HEAT)
        // The passenger sets their seat to High in the car as well, before the watch sends.
        repo.snapshot = repo.snapshot.copy(passengerSeatHeatMode = SeatClimateMode.HIGH)
        viewModel.refreshVehicles()
        runCurrent()
        advanceTimeBy(GravityWatchViewModel.SEAT_TAP_SETTLE_MS + 100)
        runCurrent()

        assertEquals(listOf(listOf(SeatClimateMode.HIGH, SeatClimateMode.OFF, null)), repo.frontSeatsSent)
        assertEquals(listOf<SeatClimateMode?>(null), repo.rearHeatSent)
        assertEquals(listOf<SeatClimateMode?>(null), repo.passengerVentSent)
        assertNull(viewModel.uiState.value.seatDraft)
        assertFalse(viewModel.uiState.value.areControlsLocked)

        // Nothing left that differs from the car: nothing is sent at all.
        repeat(4) { viewModel.tapSeat(ClimateSeat.PASSENGER, SeatClimateKind.HEAT) }
        advanceTimeBy(GravityWatchViewModel.SEAT_TAP_SETTLE_MS + 100)
        runCurrent()
        assertEquals(1, repo.frontSeatsSent.size)
        assertNull(viewModel.uiState.value.seatDraft)
    }

    @Test
    fun seatHeatTurnedOn_takesThatSeatsCoolingOff_alsoWhenItCameOnInTheCarMeanwhile() = runTest {
        val repo = seatTestRepo()
        val viewModel = signedIn(repo)
        runCurrent()
        viewModel.tapSeat(ClimateSeat.DRIVER, SeatClimateKind.HEAT)
        // The driver switches their seat to cooling in the car before the watch sends.
        repo.snapshot = repo.snapshot.copy(driverSeatVentMode = SeatClimateMode.MEDIUM)
        viewModel.refreshVehicles()
        runCurrent()
        advanceTimeBy(GravityWatchViewModel.SEAT_TAP_SETTLE_MS + 100)
        runCurrent()

        // Heat on and cooling off for the driver's seat, as one request: never heat on top of cooling.
        assertEquals(listOf(listOf(SeatClimateMode.HIGH, SeatClimateMode.OFF, null)), repo.frontSeatsSent)
        val car = viewModel.uiState.value.activeVehicle!!
        assertEquals(SeatClimateMode.HIGH, car.driverSeatHeatMode)
        assertEquals(SeatClimateMode.OFF, car.driverSeatVentMode)
        assertFalse(viewModel.uiState.value.areControlsLocked)
    }

    @Test
    fun seatsSetButSteeringWheelRefused_theMessageNamesTheSteeringWheel_notTheWholeAction() = runTest {
        val repo = seatTestRepo()
        val viewModel = signedIn(repo)
        runCurrent()
        repo.nextSteeringError = LucidApiException(7, "permission denied")
        viewModel.tapSeat(ClimateSeat.DRIVER, SeatClimateKind.HEAT)
        viewModel.tapSteeringWheel()
        assertEquals(SteeringWheelHeaterLevel.LEVEL_3, viewModel.uiState.value.steeringDraft)
        advanceTimeBy(GravityWatchViewModel.SEAT_TAP_SETTLE_MS + 100)
        runCurrent()

        // Each request went out once; the seats were taken, the steering wheel refused.
        assertEquals(listOf(listOf(SeatClimateMode.HIGH, null, null)), repo.frontSeatsSent)
        assertEquals(listOf(SteeringWheelHeaterLevel.LEVEL_3), repo.steeringLevelsSent)
        assertEquals("Steering Heat On failed: Not permitted", viewModel.uiState.value.errorMessage)
        assertEquals(
            CommandOutcome("Steering Heat On", CommandResult.FAILED),
            viewModel.uiState.value.recentCommands.first()
        )
        // Nothing is left waiting: the controls are free and the taps are gone.
        assertFalse(viewModel.uiState.value.areControlsLocked)
        assertNull(viewModel.uiState.value.awaitingVehicleStateLabel)
        assertNull(viewModel.uiState.value.seatDraft)
        assertNull(viewModel.uiState.value.steeringDraft)

        // The seat that was set shows with the next read, and the steering wheel can be tried again.
        viewModel.refreshVehicles()
        runCurrent()
        assertEquals(SeatClimateMode.HIGH, viewModel.uiState.value.activeVehicle!!.driverSeatHeatMode)
        viewModel.tapSteeringWheel()
        advanceTimeBy(GravityWatchViewModel.SEAT_TAP_SETTLE_MS + 100)
        runCurrent()
        assertEquals(2, repo.steeringLevelsSent.size)
        assertEquals(1, repo.frontSeatsSent.size)
        assertEquals(
            CommandOutcome("Steering Heat On", CommandResult.CONFIRMED),
            viewModel.uiState.value.recentCommands.first()
        )
    }

    @Test
    fun seatRequestRefused_theWholeActionIsReportedFailed_andTheSteeringWheelIsNotSent() = runTest {
        val repo = seatTestRepo()
        val viewModel = signedIn(repo)
        runCurrent()
        repo.nextSeatError = LucidApiException(7, "permission denied")
        viewModel.tapSeat(ClimateSeat.DRIVER, SeatClimateKind.HEAT)
        viewModel.tapSteeringWheel()
        advanceTimeBy(GravityWatchViewModel.SEAT_TAP_SETTLE_MS + 100)
        runCurrent()

        assertEquals(1, repo.frontSeatsSent.size)
        assertTrue(repo.steeringLevelsSent.isEmpty())
        assertEquals("Setting Seats & Wheel failed: Not permitted", viewModel.uiState.value.errorMessage)
        assertEquals(
            CommandOutcome("Setting Seats & Wheel", CommandResult.FAILED),
            viewModel.uiState.value.recentCommands.first()
        )
        assertFalse(viewModel.uiState.value.areControlsLocked)
        assertNull(viewModel.uiState.value.seatDraft)
        assertNull(viewModel.uiState.value.steeringDraft)

        // The steering wheel alone, refused: named as before.
        repo.nextSteeringError = LucidApiException(7, "permission denied")
        viewModel.tapSteeringWheel()
        advanceTimeBy(GravityWatchViewModel.SEAT_TAP_SETTLE_MS + 100)
        runCurrent()
        assertEquals("Steering Heat On failed: Not permitted", viewModel.uiState.value.errorMessage)
        assertFalse(viewModel.uiState.value.areControlsLocked)
    }

    @Test
    fun seatsSetAndSteeringWheelRequestUnanswered_theCarIsWatched_andNothingStaysFrozen() = runTest {
        val repo = seatTestRepo()
        val viewModel = GravityWatchViewModel.Factory(repo, elapsedRealtimeMs = { testScheduler.currentTime })
            .create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        viewModel.setInteractivePowerState(true)
        runCurrent()
        try {
            repo.nextSteeringError = java.net.SocketTimeoutException("timeout")
            viewModel.tapSeat(ClimateSeat.DRIVER, SeatClimateKind.HEAT)
            viewModel.tapSteeringWheel()
            advanceTimeBy(GravityWatchViewModel.SEAT_TAP_SETTLE_MS + 100)
            runCurrent()

            // No answer is not a refusal: the car is watched, as for any command.
            assertEquals(1, repo.frontSeatsSent.size)
            assertEquals(1, repo.steeringLevelsSent.size)
            assertNull(viewModel.uiState.value.errorMessage)
            assertTrue(viewModel.uiState.value.areControlsLocked)

            advanceTimeBy(GravityWatchViewModel.UNANSWERED_COMMAND_CONFIRMATION_MS + 2_000)
            runCurrent()
            // The car shows the seat and not the steering wheel: the steering wheel is what was
            // not confirmed, here and in the recent commands list.
            assertEquals("Steering Heat On not confirmed by car", viewModel.uiState.value.errorMessage)
            assertEquals(
                CommandOutcome("Steering Heat On", CommandResult.UNCONFIRMED),
                viewModel.uiState.value.recentCommands.first()
            )
            assertNull(viewModel.uiState.value.awaitingVehicleStateLabel)
            assertNull(viewModel.uiState.value.seatDraft)
            assertNull(viewModel.uiState.value.steeringDraft)
            // The seat is shown as the car reports it: set.
            assertEquals(SeatClimateMode.HIGH, viewModel.uiState.value.activeVehicle!!.driverSeatHeatMode)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun missingScreenLockStoredWhileTheAppIsRunning_isHonoured_untilThePasswordIsEntered() = runTest {
        val repo = awakeUnlockableRepo().apply { currentSession = storedSession() }
        val viewModel = GravityWatchViewModel.Factory(repo, isDeviceSecure = { true })
            .create(GravityWatchViewModel::class.java)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.isAuthenticated)

        // The app is left running in the background. The lock is taken off the watch, the tile is
        // redrawn and stores what it saw, and a new PIN is set before the app is looked at again.
        repo.seenWithoutLock = true

        viewModel.toggleLock()
        advanceUntilIdle()
        assertTrue(repo.lockStatesSent.isEmpty())
        assertEquals(
            GravityWatchViewModel.SCREEN_LOCK_NOT_TRUSTED_MESSAGE,
            viewModel.uiState.value.errorMessage
        )
        viewModel.clearMessages()
        viewModel.toggleScreenLockRequired()
        assertTrue(repo.requireLock)
        assertEquals(
            GravityWatchViewModel.LOCK_SETTING_NEEDS_SIGN_IN_MESSAGE,
            viewModel.uiState.value.errorMessage
        )

        // The owner signs out and in again with the password: the lock on the watch is theirs.
        viewModel.logout()
        advanceUntilIdle()
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        advanceUntilIdle()
        assertFalse(repo.seenWithoutLock)
        viewModel.toggleLock()
        advanceUntilIdle()
        assertEquals(listOf(LockState.UNLOCKED), repo.lockStatesSent)
    }

    @Test
    fun screenLockReplacedWhileNothingWasLooking_opensNothing_untilThePasswordIsEntered() = runTest {
        // The owner signed in on a watch with a lock; the canary set up then is intact.
        val canary = com.droid.lucidgravitywatch.storage.FakeLockCanary(armed = true)
        val repo = awakeUnlockableRepo().apply { currentSession = storedSession() }
        val viewModel = GravityWatchViewModel.Factory(repo, isDeviceSecure = { true }, lockCanary = canary)
            .create(GravityWatchViewModel::class.java)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.isAuthenticated)
        assertFalse(repo.seenWithoutLock)
        assertTrue(canary.armed)

        // Somebody takes the lock off and sets a PIN of their own. Nothing of the app ran in
        // between: the watch has a lock whenever the app looks, and nothing was stored.
        canary.stateWhenArmed = com.droid.lucidgravitywatch.storage.LockCanary.State.BROKEN
        val openingCommands = listOf<() -> Unit>(
            viewModel::toggleLock,
            viewModel::toggleFrunk,
            viewModel::toggleRearTrunk,
            viewModel::toggleChargePort,
            { viewModel.setAllWindows(true) }
        )
        openingCommands.forEach { command ->
            viewModel.clearMessages()
            command()
            advanceUntilIdle()
            assertEquals(
                GravityWatchViewModel.SCREEN_LOCK_NOT_TRUSTED_MESSAGE,
                viewModel.uiState.value.errorMessage
            )
        }
        assertTrue(repo.seenWithoutLock)
        // The canary has done its work.
        assertFalse(canary.armed)
        viewModel.clearMessages()
        viewModel.toggleScreenLockRequired()
        assertTrue(repo.requireLock)
        assertEquals(
            GravityWatchViewModel.LOCK_SETTING_NEEDS_SIGN_IN_MESSAGE,
            viewModel.uiState.value.errorMessage
        )
        assertTrue(repo.lockStatesSent.isEmpty())
        assertEquals(0, repo.frunkCommandCount)
        assertEquals(0, repo.trunkCommandCount)
        assertEquals(0, repo.chargePortCommandCount)
        assertTrue(repo.windowCommandsSent.isEmpty())

        // Nor after the app is started anew, although the canary is gone: it is stored.
        val restarted = GravityWatchViewModel.Factory(repo, isDeviceSecure = { true }, lockCanary = canary)
            .create(GravityWatchViewModel::class.java)
        advanceUntilIdle()
        restarted.toggleLock()
        advanceUntilIdle()
        assertTrue(repo.lockStatesSent.isEmpty())
        assertEquals(
            GravityWatchViewModel.SCREEN_LOCK_NOT_TRUSTED_MESSAGE,
            restarted.uiState.value.errorMessage
        )

        // The owner signs out and in again with the password: a new canary, and the lock counts.
        canary.stateWhenArmed = com.droid.lucidgravitywatch.storage.LockCanary.State.INTACT
        restarted.logout()
        advanceUntilIdle()
        restarted.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        advanceUntilIdle()
        assertFalse(repo.seenWithoutLock)
        assertTrue(canary.armed)
        restarted.toggleLock()
        advanceUntilIdle()
        assertEquals(listOf(LockState.UNLOCKED), repo.lockStatesSent)
    }

    @Test
    fun brokenLockCanary_isNoticedWhenTheAppStarts_andWhenTheWatchIsLookedAtAgain() = runTest {
        val broken = com.droid.lucidgravitywatch.storage.LockCanary.State.BROKEN
        // At start, with nothing tapped.
        val atStart = com.droid.lucidgravitywatch.storage.FakeLockCanary(stateWhenArmed = broken, armed = true)
        val firstRepo = awakeUnlockableRepo().apply { currentSession = storedSession() }
        GravityWatchViewModel.Factory(firstRepo, isDeviceSecure = { true }, lockCanary = atStart)
            .create(GravityWatchViewModel::class.java)
        advanceUntilIdle()
        assertTrue(firstRepo.seenWithoutLock)
        assertFalse(atStart.armed)

        // While the app is running in the background.
        val canary = com.droid.lucidgravitywatch.storage.FakeLockCanary(armed = true)
        val repo = awakeUnlockableRepo().apply { currentSession = storedSession() }
        val viewModel = GravityWatchViewModel.Factory(repo, isDeviceSecure = { true }, lockCanary = canary)
            .create(GravityWatchViewModel::class.java)
        advanceUntilIdle()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            assertFalse(repo.seenWithoutLock)

            viewModel.setInteractivePowerState(false)
            canary.stateWhenArmed = broken
            viewModel.setInteractivePowerState(true)
            runCurrent()
            assertTrue(repo.seenWithoutLock)
            assertFalse(canary.armed)

            viewModel.toggleLock()
            runCurrent()
            assertTrue(repo.lockStatesSent.isEmpty())
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun intactOrUnavailableLockCanary_changesNothing() = runTest {
        val unavailable = com.droid.lucidgravitywatch.storage.LockCanary.State.UNAVAILABLE
        listOf(
            com.droid.lucidgravitywatch.storage.FakeLockCanary(armed = true),
            com.droid.lucidgravitywatch.storage.FakeLockCanary(armed = false),
            com.droid.lucidgravitywatch.storage.FakeLockCanary(stateWhenArmed = unavailable, armed = true)
        ).forEach { canary ->
            val wasArmed = canary.armed
            val repo = awakeUnlockableRepo().apply { currentSession = storedSession() }
            val viewModel = GravityWatchViewModel.Factory(repo, isDeviceSecure = { true }, lockCanary = canary)
                .create(GravityWatchViewModel::class.java)
            advanceUntilIdle()

            viewModel.toggleLock()
            advanceUntilIdle()
            assertEquals(listOf(LockState.UNLOCKED), repo.lockStatesSent)
            assertNull(viewModel.uiState.value.errorMessage)
            viewModel.toggleScreenLockRequired()
            assertFalse(repo.requireLock)

            assertFalse(repo.seenWithoutLock)
            assertEquals(0, canary.disarmCalls)
            assertEquals(wasArmed, canary.armed)
        }

        // A watch without a lock is refused as before, whatever the canary says; it is removed,
        // because the next sign-in with the password sets up a new one.
        val canary = com.droid.lucidgravitywatch.storage.FakeLockCanary(armed = true)
        val repo = awakeUnlockableRepo().apply { currentSession = storedSession() }
        val viewModel = GravityWatchViewModel.Factory(repo, isDeviceSecure = { false }, lockCanary = canary)
            .create(GravityWatchViewModel::class.java)
        advanceUntilIdle()
        viewModel.toggleLock()
        advanceUntilIdle()
        assertTrue(repo.lockStatesSent.isEmpty())
        assertEquals(GravityWatchViewModel.SCREEN_LOCK_NEEDED_MESSAGE, viewModel.uiState.value.errorMessage)
        assertTrue(repo.seenWithoutLock)
        assertFalse(canary.armed)
    }

    @Test
    fun lockCanary_isArmedByAPasswordSignInOnAWatchWithAScreenLock_andRemovedAtSignOut() = runTest {
        val canary = com.droid.lucidgravitywatch.storage.FakeLockCanary()
        val repo = awakeUnlockableRepo()
        val viewModel = GravityWatchViewModel.Factory(repo, isDeviceSecure = { true }, lockCanary = canary)
            .create(GravityWatchViewModel::class.java)
        advanceUntilIdle()
        // Nothing to watch over while signed out.
        assertEquals(0, canary.armCalls)
        assertEquals(0, canary.stateCalls)

        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        advanceUntilIdle()
        assertEquals(1, canary.armCalls)
        assertTrue(canary.armed)
        assertFalse(repo.seenWithoutLock)

        // A sign-in restored from storage arms nothing: the lock there now may not be the owner's.
        val restarted = GravityWatchViewModel.Factory(repo, isDeviceSecure = { true }, lockCanary = canary)
            .create(GravityWatchViewModel::class.java)
        advanceUntilIdle()
        assertTrue(restarted.uiState.value.isAuthenticated)
        assertEquals(1, canary.armCalls)

        restarted.logout()
        advanceUntilIdle()
        assertFalse(canary.armed)
    }

    @Test
    fun lockCanary_isNotArmedByAPasswordSignInOnAWatchWithoutAScreenLock() = runTest {
        // One left armed by an earlier sign-in that ended without the app's doing.
        val canary = com.droid.lucidgravitywatch.storage.FakeLockCanary(armed = true)
        val repo = awakeUnlockableRepo()
        val viewModel = GravityWatchViewModel.Factory(repo, isDeviceSecure = { false }, lockCanary = canary)
            .create(GravityWatchViewModel::class.java)
        advanceUntilIdle()

        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.isAuthenticated)
        assertEquals(0, canary.armCalls)
        assertFalse(canary.armed)
        assertTrue(repo.seenWithoutLock)
    }

    @Test
    fun lockCanaryThatIsNotIntactRightAfterArming_isRemoved_andDoesNotLockTheOwnerOut() = runTest {
        val broken = com.droid.lucidgravitywatch.storage.LockCanary.State.BROKEN
        val unavailable = com.droid.lucidgravitywatch.storage.LockCanary.State.UNAVAILABLE
        // A watch whose Keystore makes the key but then reports it wrongly, and one that cannot
        // make it at all.
        listOf(
            com.droid.lucidgravitywatch.storage.FakeLockCanary(stateWhenArmed = broken),
            com.droid.lucidgravitywatch.storage.FakeLockCanary(stateWhenArmed = unavailable),
            com.droid.lucidgravitywatch.storage.FakeLockCanary().apply { canBeArmed = false }
        ).forEach { canary ->
            val repo = awakeUnlockableRepo()
            val viewModel = GravityWatchViewModel.Factory(repo, isDeviceSecure = { true }, lockCanary = canary)
                .create(GravityWatchViewModel::class.java)
            advanceUntilIdle()

            viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
            advanceUntilIdle()

            assertEquals(1, canary.armCalls)
            assertFalse(canary.armed)
            assertFalse(repo.seenWithoutLock)

            // Looked at once, right after arming, and found wanting: whatever it would say from
            // here on is not heard.
            canary.stateWhenArmed = broken
            viewModel.toggleLock()
            advanceUntilIdle()
            assertEquals(listOf(LockState.UNLOCKED), repo.lockStatesSent)
            assertFalse(repo.seenWithoutLock)
            viewModel.toggleScreenLockRequired()
            assertFalse(repo.requireLock)
        }
    }

    @Test
    fun seatsAndWheelNotConfirmed_theMessageNamesTheHalfTheCarDoesNotShow() = runTest {
        // Both requests are accepted. What the car shows afterwards decides what is called
        // unconfirmed: the seats alone, or (with neither shown) the action as a whole.
        for ((carKeepsWheel, expected) in listOf(true to "Setting Seats", false to "Setting Seats & Wheel")) {
            // The car does not take the seat level (and, in the second round, not the steering
            // wheel either).
            val repo = seatTestRepo().apply {
                seatsTakeEffect = false
                steeringTakesEffect = carKeepsWheel
            }
            val viewModel = GravityWatchViewModel.Factory(repo, elapsedRealtimeMs = { testScheduler.currentTime })
                .create(GravityWatchViewModel::class.java)
            viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
            runCurrent()
            viewModel.setInteractivePowerState(true)
            runCurrent()
            try {
                viewModel.tapSeat(ClimateSeat.DRIVER, SeatClimateKind.HEAT)
                viewModel.tapSteeringWheel()
                advanceTimeBy(GravityWatchViewModel.SEAT_TAP_SETTLE_MS + 100)
                runCurrent()
                assertEquals(1, repo.frontSeatsSent.size)
                assertEquals(1, repo.steeringLevelsSent.size)
                assertNull(viewModel.uiState.value.errorMessage)

                advanceTimeBy(GravityWatchViewModel.STATE_CONFIRMATION_TIMEOUT_MS + 2_000)
                runCurrent()
                assertEquals("$expected not confirmed by car", viewModel.uiState.value.errorMessage)
                assertEquals(
                    CommandOutcome(expected, CommandResult.UNCONFIRMED),
                    viewModel.uiState.value.recentCommands.first()
                )
                assertNull(viewModel.uiState.value.awaitingVehicleStateLabel)
                assertFalse(viewModel.uiState.value.areControlsLocked)
            } finally {
                viewModel.suspendPolling()
            }
        }
    }

    @Test
    fun diagnosticLog_isOffUntilSwitchedOn_andIsStored() = runTest {
        val repo = awakeUnlockableRepo()
        val viewModel = signedIn(repo)
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.diagnosticLog)
        assertFalse(repo.diagnosticLogPref)

        viewModel.toggleDiagnosticLog()
        assertTrue(viewModel.uiState.value.diagnosticLog)
        assertTrue(repo.diagnosticLogPref)

        viewModel.toggleDiagnosticLog()
        assertFalse(viewModel.uiState.value.diagnosticLog)
        assertFalse(repo.diagnosticLogPref)
        assertEquals(0, repo.diagnosticLogErased)

        // A setting that was left on is on again in the next run.
        repo.diagnosticLogPref = true
        val next = GravityWatchViewModel.Factory(repo).create(GravityWatchViewModel::class.java)
        advanceUntilIdle()
        assertTrue(next.uiState.value.diagnosticLog)
    }

    @Test
    fun diagnosticLog_goesWithTheWearersSignOut_andStaysThroughASignInThatExpired() = runTest {
        // Expired by itself: what led up to it is what the log is for.
        val repo = FakeLucidVehicleRepository().apply { snapshot = snapshot.copy(powerState = PowerState.CLOUD_1) }
        val viewModel = signedIn(repo)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            viewModel.toggleDiagnosticLog()
            repo.nextStateFetchError = LucidSessionExpiredException()
            advanceTimeBy(GravityWatchViewModel.IDLE_POLL_INTERVAL_MS + 1)
            runCurrent()
            assertFalse(viewModel.uiState.value.isAuthenticated)
            assertTrue(viewModel.uiState.value.diagnosticLog)
            assertTrue(repo.diagnosticLogPref)
            assertEquals(0, repo.diagnosticLogErased)

            // Signed out by the wearer: the watch may be handed on, and the log goes.
            viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
            runCurrent()
            assertTrue(viewModel.uiState.value.isAuthenticated)
            viewModel.logout()
            runCurrent()
            assertFalse(viewModel.uiState.value.diagnosticLog)
            assertFalse(repo.diagnosticLogPref)
            assertEquals(1, repo.diagnosticLogErased)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun diagnosticLog_saysWhatTheCarReportsAndWhyTheControlsAreHeld_withoutNamingTheCarOrTheAccount() = runTest {
        val lines = java.util.Collections.synchronizedList(mutableListOf<String>())
        com.droid.lucidgravitywatch.util.AppLog.sink = { _, tag, message -> lines += "$tag: $message" }
        // A Gravity that is asleep and does not answer the wake-ups.
        val repo = FakeLucidVehicleRepository().apply { wakeHasNoEffect = true }
        val viewModel = signedIn(repo)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            advanceTimeBy(4 * GravityWatchViewModel.WAKE_RETRY_INTERVAL_MS)
            runCurrent()

            val log = lines.toList()
            // The car as it reports itself, once per change and not once per poll.
            val carLines = log.filter { it.startsWith("LucidVM: car: ") }
            assertTrue(carLines.toString(), carLines.any { "power=SLEEP(1)" in it && "lock=LOCKED" in it && "frunk=CLOSED" in it })
            assertTrue("one line per change, not per poll: ${carLines.size}", carLines.size <= 3)
            // What the screen says and holds.
            assertTrue(log.any { it.startsWith("LucidVM: screen: ") && "controls=held \"Waking car…\"" in it })
            assertTrue(log.any { it.startsWith("LucidVM: screen: ") && "controls=held \"Car asleep\"" in it && "canTapToWake=Y" in it })
            // Each wake-up that was sent, and why no more are.
            assertEquals(GravityWatchViewModel.MAX_AUTO_WAKE_ATTEMPTS, log.count { "sent unasked" in it && "Wake-up" in it })
            assertTrue(log.any { "No wake-up sent unasked: ${GravityWatchViewModel.MAX_AUTO_WAKE_ATTEMPTS} sent already" in it })

            // Nothing that names the car or the account: the file is handed to somebody else.
            val secrets = listOf(
                repo.snapshot.vehicleId, repo.snapshot.vin, repo.snapshot.nickname,
                "owner@lucidmotors.com", "password123"
            )
            for (secret in secrets) {
                assertTrue("the log names $secret", log.none { secret in it })
            }
        } finally {
            com.droid.lucidgravitywatch.util.AppLog.sink = null
            viewModel.suspendPolling()
        }
    }

    @Test
    fun diagnosticLog_asksNothingMoreOfLucid() = runTest {
        // The same minute of an app left open on a sleeping car, with the log off and on:
        // the same reads and the same wake-ups. The log records; it sends nothing.
        suspend fun requestsInAMinute(logOn: Boolean): List<Int> {
            val repo = FakeLucidVehicleRepository().apply { wakeHasNoEffect = true }
            val viewModel = signedIn(repo)
            runCurrent()
            try {
                if (logOn) viewModel.toggleDiagnosticLog()
                viewModel.setInteractivePowerState(true)
                runCurrent()
                advanceTimeBy(60_000L)
                runCurrent()
                return listOf(repo.fetchVehiclesCount, repo.fetchStateCount, repo.wakeCount)
            } finally {
                viewModel.suspendPolling()
            }
        }
        assertEquals(requestsInAMinute(logOn = false), requestsInAMinute(logOn = true))
    }

    @Test
    fun carThatReportsNoFrunkOrTrunkState_canStillBeLocked_andTheScreenSaysWhyTheRestIsHeld() = runTest {
        // A Gravity a moment after it woke: awake, its doors unlocked, the frunk and the trunk
        // not reported yet. The home screen holds what opens the car until they are.
        val repo = awakeUnlockableRepo().apply {
            snapshot = snapshot.copy(
                lockState = LockState.UNLOCKED,
                frunkState = DoorState.UNKNOWN,
                rearTrunkState = DoorState.UNKNOWN
            )
        }
        val viewModel = signedIn(repo)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            val state = viewModel.uiState.value
            assertTrue(state.hatchesUnknown)
            // Not one of the reasons that hold every command: locking goes through.
            assertNull(state.controlsLockedReason)

            viewModel.setLock(LockState.LOCKED)
            runCurrent()
            assertEquals(listOf(LockState.LOCKED), repo.lockStatesSent)

            // Nothing is sent for a frunk or a trunk whose state is not known.
            viewModel.setFrunkOpen(true)
            viewModel.setRearTrunkOpen(true)
            runCurrent()
            assertEquals(0, repo.frunkCommandCount)
            assertEquals(0, repo.trunkCommandCount)

            repo.snapshot = repo.snapshot.copy(frunkState = DoorState.CLOSED, rearTrunkState = DoorState.CLOSED)
            advanceTimeBy(GravityWatchViewModel.IDLE_POLL_INTERVAL_MS + 1)
            runCurrent()
            assertFalse(viewModel.uiState.value.hatchesUnknown)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun diagnosticLog_followsACommandFromTheTapToTheCarsAnswer() = runTest {
        val lines = java.util.Collections.synchronizedList(mutableListOf<String>())
        com.droid.lucidgravitywatch.util.AppLog.sink = { _, tag, message -> lines += "$tag: $message" }
        // Lucid Cloud takes the command; the car does nothing.
        val repo = awakeUnlockableRepo().apply { deferCloudStateUpdateOnCommand = true }
        val viewModel = signedIn(repo)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            viewModel.setLock(LockState.UNLOCKED)
            runCurrent()
            assertEquals(listOf(LockState.UNLOCKED), repo.lockStatesSent)
            advanceTimeBy(GravityWatchViewModel.STATE_CONFIRMATION_TIMEOUT_MS + 5_000L)
            runCurrent()
            assertEquals("Unlocking doors not confirmed by car", viewModel.uiState.value.errorMessage)

            val log = lines.toList()
            // The tap, with what the car said of itself at that moment.
            assertTrue(log.toString(), log.any {
                "Command \"Unlocking doors\" requested; car power=CLOUD_1(" in it && "lock=LOCKED bodySection=Y" in it
            })
            assertTrue(log.any { "Command \"Unlocking doors\" accepted by Lucid Cloud" in it })
            assertTrue(log.any { it.startsWith("LucidVM: screen: ") && "controls=held \"Unlocking doors…\"" in it })
            // The end of the wait, with what the car says then.
            assertTrue(log.any { "not confirmed: \"Unlocking doors\"; car power=CLOUD_1(" in it && "lock=LOCKED" in it })
            assertTrue(log.any { it.startsWith("LucidVM: screen: ") && "message=\"Unlocking doors not confirmed by car\"" in it })
        } finally {
            com.droid.lucidgravitywatch.util.AppLog.sink = null
            viewModel.suspendPolling()
        }
    }

    @Test
    fun carThatStopsReporting_holdsItsControlsWithinSeconds_andTakesTheCommandWhenItReportsAgain() = runTest {
        // Seen on a watch: the car was unlocked, then sent nothing for a minute. A lock tapped
        // 22 s into that minute was accepted by Lucid Cloud and never reached the car. So was,
        // on another day, an unlock tapped 15 s into such a minute.
        val wallStart = 1_800_000_000_000L
        val repo = awakeUnlockableRepo().apply {
            snapshot = snapshot.copy(lockState = LockState.UNLOCKED)
            reportClock = { wallStart + (testScheduler.currentTime / 1_500L) * 1_500L }
        }
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(12_000)
            runCurrent()
            assertNull(viewModel.uiState.value.controlsLockedReason)

            // Its reports stop.
            val last = wallStart + testScheduler.currentTime
            repo.reportClock = { last }
            advanceTimeBy(4_000)
            runCurrent()
            // One report late is no silence yet.
            assertNull(viewModel.uiState.value.controlsLockedReason)
            advanceTimeBy(6_000)
            runCurrent()
            // 10 s on. By the older test it still counts as reporting; it is held all the same.
            assertTrue(viewModel.uiState.value.hasLiveReports)
            assertTrue(viewModel.uiState.value.isCarQuiet)
            assertEquals(GravityWatchViewModel.NO_RECENT_REPORT_MESSAGE, viewModel.uiState.value.controlsLockedReason)
            assertTrue(viewModel.uiState.value.canWakeManually)
            viewModel.setLock(LockState.LOCKED)
            runCurrent()
            assertTrue(repo.lockStatesSent.isEmpty())
            // This early nothing is sent to wake it unasked.
            assertEquals(0, repo.wakeCount)

            // The reports come back: the tap goes through.
            repo.reportClock = { wallStart + testScheduler.currentTime }
            advanceTimeBy(4_000)
            runCurrent()
            assertFalse(viewModel.uiState.value.isCarQuiet)
            assertNull(viewModel.uiState.value.controlsLockedReason)
            viewModel.setLock(LockState.LOCKED)
            runCurrent()
            assertEquals(listOf(LockState.LOCKED), repo.lockStatesSent)
            assertEquals(0, repo.wakeCount)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun carWhoseAwakeReportIsTwoMinutesOld_takesNoCommandWhenTheAppIsOpened_untilItIsWoken() = runTest {
        // Seen on a watch: the last report said "awake, locked" and was 135 s old; the car was on
        // its way to sleep. The unlock was accepted by Lucid Cloud and the car never got it.
        val wallStart = 1_800_000_000_000L
        val repo = awakeUnlockableRepo().apply {
            snapshot = snapshot.copy(powerState = PowerState.MONITOR, lastUpdatedMs = wallStart - 135_000L)
            wakeOnOpenPref = false
            wakeHasNoEffect = true
        }
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            // Held at the first read: the wearer taps within a second or two of raising the wrist.
            assertFalse(viewModel.uiState.value.isReportOld)
            assertEquals(GravityWatchViewModel.NO_RECENT_REPORT_MESSAGE, viewModel.uiState.value.controlsLockedReason)
            viewModel.setLock(LockState.UNLOCKED)
            runCurrent()
            assertTrue(repo.lockStatesSent.isEmpty())

            assertTrue(viewModel.uiState.value.canWakeManually)
            viewModel.wakeVehicle()
            runCurrent()
            assertEquals(1, repo.wakeCount)
            assertEquals("Waking car…", viewModel.uiState.value.controlsLockedReason)

            repo.reportClock = { wallStart + testScheduler.currentTime }
            advanceTimeBy(3_000)
            runCurrent()
            assertNull(viewModel.uiState.value.controlsLockedReason)
            viewModel.setLock(LockState.UNLOCKED)
            runCurrent()
            assertEquals(listOf(LockState.UNLOCKED), repo.lockStatesSent)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun quietCarThatDoesNotAnswerATap_givesTheLineBack_untilTheAppsOwnWakeUpsFollow() = runTest {
        // The wake-up the wearer tapped for is over and the car is still quiet, for less than a
        // minute: no wake-up of the app's own follows yet, so "Waking car…" must not stay up
        // with nothing behind it.
        val wallStart = 1_800_000_000_000L
        val repo = awakeUnlockableRepo().apply {
            snapshot = snapshot.copy(lastUpdatedMs = wallStart - 20_000L)
            wakeHasNoEffect = true
        }
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            assertEquals(GravityWatchViewModel.NO_RECENT_REPORT_MESSAGE, viewModel.uiState.value.controlsLockedReason)
            assertEquals(0, repo.wakeCount)
            viewModel.wakeVehicle()
            runCurrent()
            assertEquals("Waking car…", viewModel.uiState.value.controlsLockedReason)

            advanceTimeBy(GravityWatchViewModel.WAKE_RETRY_INTERVAL_MS + 4_000L)
            runCurrent()
            assertEquals(1, repo.wakeCount)
            assertFalse(viewModel.uiState.value.isWakingVehicle)
            assertEquals(GravityWatchViewModel.NO_RECENT_REPORT_MESSAGE, viewModel.uiState.value.controlsLockedReason)
            assertTrue(viewModel.uiState.value.canWakeManually)

            // A minute of silence: the app's own wake-ups follow, at the usual pace and number.
            advanceTimeBy(10_000)
            runCurrent()
            assertEquals(2, repo.wakeCount)
            assertEquals("Waking car…", viewModel.uiState.value.controlsLockedReason)
            advanceTimeBy(150_000)
            runCurrent()
            assertEquals(1 + GravityWatchViewModel.MAX_AUTO_WAKE_ATTEMPTS, repo.wakeCount)
            assertEquals(GravityWatchViewModel.NO_RECENT_REPORT_MESSAGE, viewModel.uiState.value.controlsLockedReason)
            assertTrue(viewModel.uiState.value.canWakeManually)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun carThatReportsEveryFourAndAHalfSeconds_isNeverTakenForOneThatStopped() = runTest {
        // Slower than any car seen so far (one to three seconds): its buttons stay its own.
        val wallStart = 1_800_000_000_000L
        val repo = awakeUnlockableRepo().apply {
            reportClock = { wallStart + (testScheduler.currentTime / 4_500L) * 4_500L }
        }
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            repeat(60) {
                advanceTimeBy(1_000)
                runCurrent()
                assertFalse("after ${it + 1} s", viewModel.uiState.value.isCarQuiet)
                assertNull("after ${it + 1} s", viewModel.uiState.value.controlsLockedReason)
            }
            assertEquals(0, repo.wakeCount)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun watchClockTwoMinutesAhead_holdsTheControlsForAReadOrTwo_andWakesNothing() = runTest {
        // Every report looks two minutes old from this watch. The car sends a new one every few
        // seconds: once the watch has seen that, the clocks no longer count. And a report that
        // only looks old is no reason for a wake-up.
        val carStart = 1_800_000_000_000L
        val repo = awakeUnlockableRepo().apply {
            reportClock = { carStart + (testScheduler.currentTime / 1_500L) * 1_500L }
        }
        val viewModel = GravityWatchViewModel.Factory(
            repo,
            elapsedRealtimeMs = { testScheduler.currentTime },
            wallClockMs = { carStart + 120_000L + testScheduler.currentTime }
        ).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            assertEquals(GravityWatchViewModel.NO_RECENT_REPORT_MESSAGE, viewModel.uiState.value.controlsLockedReason)
            advanceTimeBy(2 * GravityWatchViewModel.IDLE_POLL_INTERVAL_MS)
            runCurrent()
            assertNull(viewModel.uiState.value.controlsLockedReason)
            assertEquals(0, repo.wakeCount)
            viewModel.setLock(LockState.UNLOCKED)
            runCurrent()
            assertEquals(listOf(LockState.UNLOCKED), repo.lockStatesSent)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun chargingCarThatReadsAsleep_staysReachableByItsReports_whateverTheirAge() = runTest {
        // SLEEP_CHARGE is not an awake state: the rule on silence is for cars whose report
        // says "awake", and this one is judged by its reports arriving, as before.
        val carStart = 1_800_000_000_000L
        val repo = awakeUnlockableRepo().apply {
            snapshot = snapshot.copy(powerState = PowerState.SLEEP_CHARGE, lockState = LockState.UNLOCKED)
            wakeOnOpenPref = false
            reportClock = { carStart + (testScheduler.currentTime / 1_500L) * 1_500L }
        }
        val viewModel = GravityWatchViewModel.Factory(
            repo,
            elapsedRealtimeMs = { testScheduler.currentTime },
            wallClockMs = { carStart + 60_000L + testScheduler.currentTime }
        ).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(12_000)
            runCurrent()
            assertTrue(viewModel.uiState.value.hasLiveReports)
            assertTrue(viewModel.uiState.value.isVehicleReachable)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun watchClockAhead_andACarThatReportsSlowly_isNotWokenOnOpen() = runTest {
        // The car's reports are 4.5 s apart, so two reads in a row show the same one, and the
        // watch's clock makes it look two minutes old. It is watched for ten seconds before a
        // wake-up, and a new report arrives well within those.
        val carStart = 1_800_000_000_000L
        val repo = awakeUnlockableRepo().apply {
            reportClock = { carStart + (testScheduler.currentTime / 4_500L) * 4_500L }
        }
        val viewModel = GravityWatchViewModel.Factory(
            repo,
            elapsedRealtimeMs = { testScheduler.currentTime },
            wallClockMs = { carStart + 120_000L + testScheduler.currentTime }
        ).create(GravityWatchViewModel::class.java)
        viewModel.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(30_000)
            runCurrent()
            assertEquals(0, repo.wakeCount)
            assertNull(viewModel.uiState.value.controlsLockedReason)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun carWhoseAwakeReportIsTwoMinutesOld_isWokenOnOpen_onceTheWatchHasWatchedItForTenSeconds() = runTest {
        // "Wake car on open" is on. The car is on its way to sleep; in a few minutes it would
        // report "asleep" and be woken on open anyway. It is woken now, since it takes no command.
        val wallStart = 1_800_000_000_000L
        val repo = awakeUnlockableRepo().apply {
            snapshot = snapshot.copy(powerState = PowerState.MONITOR, lastUpdatedMs = wallStart - 135_000L)
            wakeHasNoEffect = true
        }
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            assertEquals(GravityWatchViewModel.NO_RECENT_REPORT_MESSAGE, viewModel.uiState.value.controlsLockedReason)
            assertEquals(0, repo.wakeCount)
            advanceTimeBy(9_000)
            runCurrent()
            assertEquals(0, repo.wakeCount)
            advanceTimeBy(4_000)
            runCurrent()
            assertEquals(1, repo.wakeCount)
            assertEquals("Waking car…", viewModel.uiState.value.controlsLockedReason)

            // It answers: the buttons are back, and nothing more is sent.
            repo.reportClock = { wallStart + testScheduler.currentTime }
            advanceTimeBy(3_000)
            runCurrent()
            assertNull(viewModel.uiState.value.controlsLockedReason)
            assertFalse(viewModel.uiState.value.isWakingVehicle)
            advanceTimeBy(60_000)
            runCurrent()
            assertEquals(1, repo.wakeCount)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun carSeenAgainAfterAMinuteOfSilence_isWokenAtOnce_whenTheWatchSawThatReportBefore() = runTest {
        // The wearer looked a minute ago and the report was the same one: the ten seconds of
        // watching are long over.
        val wallStart = 1_800_000_000_000L
        val repo = awakeUnlockableRepo().apply {
            snapshot = snapshot.copy(powerState = PowerState.MONITOR, lastUpdatedMs = wallStart - 40_000L)
            wakeHasNoEffect = true
        }
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            assertEquals(0, repo.wakeCount)
            viewModel.setInteractivePowerState(false)
            advanceTimeBy(50_000)
            runCurrent()
            assertEquals(0, repo.wakeCount)

            viewModel.setInteractivePowerState(true)
            runCurrent()
            assertEquals(1, repo.wakeCount)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun quietCarWhoseLastReportSaysDriving_isNotWokenUnasked_beforeFiveMinutes() = runTest {
        // On the road without a signal a wake-up does not reach it either. After five minutes
        // it is taken for parked and asleep, as before.
        val wallStart = 1_800_000_000_000L
        val repo = awakeUnlockableRepo().apply {
            snapshot = snapshot.copy(
                powerState = PowerState.DRIVE, gearPosition = GearPosition.DRIVE, speedMps = 12.0,
                lastUpdatedMs = wallStart - 135_000L
            )
            wakeHasNoEffect = true
        }
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(60_000)
            runCurrent()
            assertEquals(GravityWatchViewModel.NO_RECENT_REPORT_MESSAGE, viewModel.uiState.value.controlsLockedReason)
            assertEquals(0, repo.wakeCount)
            assertTrue(viewModel.uiState.value.canWakeManually)

            advanceTimeBy(120_000)
            runCurrent()
            assertTrue(repo.wakeCount >= 1)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun diagnosticLog_countsTheRegularReads_withTheAgeOfTheCarsNewestReportAtEach() = runTest {
        // What tells a car that listens from one that has stopped: the first keeps its newest
        // report a few seconds old, the second's grows older with every read.
        val lines = java.util.Collections.synchronizedList(mutableListOf<String>())
        val ages = java.util.Collections.synchronizedList(mutableListOf<Long>())
        val wallStart = 1_800_000_000_000L
        val repo = awakeUnlockableRepo().apply {
            reportClock = { wallStart + (testScheduler.currentTime / 1_500L) * 1_500L }
        }
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            com.droid.lucidgravitywatch.util.AppLog.sink = { _, tag, message -> lines += "$tag: $message" }
            val named = java.util.Collections.synchronizedSet(mutableSetOf<String>())
            com.droid.lucidgravitywatch.util.AppLog.routineSink = { what, value, unit ->
                named += "$what [$unit]"
                ages += value
            }
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(12_000)
            runCurrent()
            assertTrue(ages.toString(), ages.size >= 3)
            assertTrue(ages.toString(), ages.all { it in 0L..1L })
            assertEquals(setOf("poll completed, report age [s]"), named.toSet())
            // None of them is a line of its own.
            assertTrue(lines.toString(), lines.none { "poll completed" in it })

            // Its reports stop: the age goes up read by read.
            val last = wallStart + testScheduler.currentTime
            repo.reportClock = { last }
            ages.clear()
            advanceTimeBy(9_500)
            runCurrent()
            assertEquals(ages.toString(), ages.sorted(), ages.toList())
            assertTrue(ages.toString(), ages.last() >= 9L)
        } finally {
            com.droid.lucidgravitywatch.util.AppLog.sink = null
            viewModel.suspendPolling()
        }
    }

    // ---- A lock or unlock that the car never got is sent a second time, once ----

    /** A car that reports every 1.5 s, on a watch whose clock agrees with it. */
    private fun kotlinx.coroutines.test.TestScope.reportingCar(wallStart: Long, lock: LockState) =
        awakeUnlockableRepo().apply {
            snapshot = snapshot.copy(lockState = lock)
            reportClock = { wallStart + (testScheduler.currentTime / 1_500L) * 1_500L }
        }

    @Test
    fun lockTappedInTheFirstSecondsOfASilence_isSentASecondTime_whenTheCarReportsAgain() = runTest {
        // Seen on a watch, three times: the car stops reporting for about a minute, a lock or
        // unlock tapped before the watch can know is accepted by Lucid Cloud and never reaches
        // the car, and the car then goes on as if nothing had been asked of it.
        val wallStart = 1_800_000_000_000L
        val repo = reportingCar(wallStart, LockState.UNLOCKED)
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(12_000)
            runCurrent()
            // Its reports stop. Two seconds on nothing shows yet, and the tap goes out.
            val last = wallStart + testScheduler.currentTime
            repo.reportClock = { last }
            advanceTimeBy(2_000)
            runCurrent()
            repo.deferCloudStateUpdateOnCommand = true
            viewModel.setLock(LockState.LOCKED)
            runCurrent()
            assertEquals(listOf(LockState.LOCKED), repo.lockStatesSent)

            // Half a minute of silence: nothing more is sent into it, and no wake-up either.
            advanceTimeBy(30_000)
            runCurrent()
            assertEquals(listOf(LockState.LOCKED), repo.lockStatesSent)
            assertTrue(viewModel.uiState.value.isCarQuiet)
            assertEquals("Locking doors…", viewModel.uiState.value.controlsLockedReason)
            assertEquals(0, repo.wakeCount)

            // The car reports again, still unlocked: now it gets the lock.
            repo.reportClock = { wallStart + (testScheduler.currentTime / 1_500L) * 1_500L }
            repo.deferCloudStateUpdateOnCommand = false
            advanceTimeBy(8_000)
            runCurrent()
            assertEquals(listOf(LockState.LOCKED, LockState.LOCKED), repo.lockStatesSent)
            assertEquals(LockState.LOCKED, viewModel.uiState.value.activeVehicle?.lockState)
            assertNull(viewModel.uiState.value.controlsLockedReason)
            assertNull(viewModel.uiState.value.errorMessage)
            assertEquals(CommandResult.CONFIRMED, viewModel.uiState.value.recentCommands.first().result)
            assertEquals(0, repo.wakeCount)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun silenceLongerThanTheWait_extendsIt_andTheLockIsSentWhenTheCarIsBack() = runTest {
        // The car is silent for 55 s after the tap: longer than the 45 s a command is waited
        // for. "Not confirmed" at 45 s would come ten seconds before the car could be asked.
        val wallStart = 1_800_000_000_000L
        val repo = reportingCar(wallStart, LockState.UNLOCKED).apply { wakeOnOpenPref = false }
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(12_000)
            runCurrent()
            val last = wallStart + testScheduler.currentTime
            repo.reportClock = { last }
            advanceTimeBy(2_000)
            runCurrent()
            repo.deferCloudStateUpdateOnCommand = true
            viewModel.setLock(LockState.LOCKED)
            runCurrent()

            advanceTimeBy(50_000)
            runCurrent()
            // Past the 45 s: still waiting, nothing said yet, nothing more sent.
            assertEquals("Locking doors…", viewModel.uiState.value.controlsLockedReason)
            assertNull(viewModel.uiState.value.errorMessage)
            assertEquals(listOf(LockState.LOCKED), repo.lockStatesSent)

            advanceTimeBy(5_000)
            repo.reportClock = { wallStart + (testScheduler.currentTime / 1_500L) * 1_500L }
            repo.deferCloudStateUpdateOnCommand = false
            advanceTimeBy(10_000)
            runCurrent()
            assertEquals(listOf(LockState.LOCKED, LockState.LOCKED), repo.lockStatesSent)
            assertEquals(LockState.LOCKED, viewModel.uiState.value.activeVehicle?.lockState)
            assertNull(viewModel.uiState.value.controlsLockedReason)
            assertNull(viewModel.uiState.value.errorMessage)
            assertEquals(0, repo.wakeCount)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun carThatNeverComesBack_endsInNotConfirmed_afterOneExtension_withNothingSentAgain() = runTest {
        val wallStart = 1_800_000_000_000L
        val repo = reportingCar(wallStart, LockState.UNLOCKED).apply { wakeOnOpenPref = false }
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(12_000)
            runCurrent()
            val last = wallStart + testScheduler.currentTime
            repo.reportClock = { last }
            advanceTimeBy(2_000)
            runCurrent()
            repo.deferCloudStateUpdateOnCommand = true
            viewModel.setLock(LockState.LOCKED)
            runCurrent()

            advanceTimeBy(88_000)
            runCurrent()
            assertEquals("Locking doors…", viewModel.uiState.value.controlsLockedReason)
            advanceTimeBy(4_000)
            runCurrent()
            // Twice 45 s, and that is all.
            assertEquals("Locking doors not confirmed by car", viewModel.uiState.value.errorMessage)
            assertEquals(listOf(LockState.LOCKED), repo.lockStatesSent)
            assertEquals(0, repo.wakeCount)

            // A car that comes back after that is sent nothing: the wearer was told, and asks.
            repo.reportClock = { wallStart + (testScheduler.currentTime / 1_500L) * 1_500L }
            advanceTimeBy(15_000)
            runCurrent()
            assertEquals(listOf(LockState.LOCKED), repo.lockStatesSent)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun carThatReportsAllAlong_andShowsNothingAfterSixSeconds_getsTheLockOnceMore_andNeverAThird() = runTest {
        val wallStart = 1_800_000_000_000L
        val repo = reportingCar(wallStart, LockState.UNLOCKED)
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(12_000)
            runCurrent()
            repo.deferCloudStateUpdateOnCommand = true
            viewModel.setLock(LockState.LOCKED)
            runCurrent()

            // A car that got it shows it within four seconds: nothing is sent again that soon.
            advanceTimeBy(5_000)
            runCurrent()
            assertEquals(listOf(LockState.LOCKED), repo.lockStatesSent)

            advanceTimeBy(4_000)
            runCurrent()
            assertEquals(listOf(LockState.LOCKED, LockState.LOCKED), repo.lockStatesSent)
            assertEquals("Locking doors…", viewModel.uiState.value.controlsLockedReason)

            // The second is not carried out either: it is watched for 20 s, and that is the end.
            advanceTimeBy(15_000)
            runCurrent()
            assertEquals("Locking doors…", viewModel.uiState.value.controlsLockedReason)
            advanceTimeBy(8_000)
            runCurrent()
            assertEquals("Locking doors not confirmed by car", viewModel.uiState.value.errorMessage)
            assertNull(viewModel.uiState.value.controlsLockedReason)
            advanceTimeBy(60_000)
            runCurrent()
            assertEquals(listOf(LockState.LOCKED, LockState.LOCKED), repo.lockStatesSent)
            assertEquals(0, repo.wakeCount)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun lockThatTheCarCarriesOut_isSentOnce() = runTest {
        val wallStart = 1_800_000_000_000L
        val repo = reportingCar(wallStart, LockState.UNLOCKED)
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(12_000)
            runCurrent()
            viewModel.setLock(LockState.LOCKED)
            advanceTimeBy(60_000)
            runCurrent()
            assertEquals(listOf(LockState.LOCKED), repo.lockStatesSent)
            assertEquals(LockState.LOCKED, viewModel.uiState.value.activeVehicle?.lockState)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun lockThatLucidCloudRefuses_isNotSentASecondTime() = runTest {
        val wallStart = 1_800_000_000_000L
        val repo = reportingCar(wallStart, LockState.UNLOCKED)
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(12_000)
            runCurrent()
            repo.deferCloudStateUpdateOnCommand = true
            repo.nextLockError = LucidApiException(grpcStatus = 7, message = "refused")
            viewModel.setLock(LockState.LOCKED)
            advanceTimeBy(60_000)
            runCurrent()
            assertEquals(listOf(LockState.LOCKED), repo.lockStatesSent)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun unlockThatTheCarNeverGot_isSentASecondTime_whileTheWatchStayedLookedAt() = runTest {
        val wallStart = 1_800_000_000_000L
        val repo = reportingCar(wallStart, LockState.LOCKED)
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(12_000)
            runCurrent()
            repo.deferCloudStateUpdateOnCommand = true
            viewModel.setLock(LockState.UNLOCKED)
            runCurrent()
            advanceTimeBy(5_000)
            runCurrent()
            assertEquals(listOf(LockState.UNLOCKED), repo.lockStatesSent)
            repo.deferCloudStateUpdateOnCommand = false
            advanceTimeBy(4_000)
            runCurrent()
            assertEquals(listOf(LockState.UNLOCKED, LockState.UNLOCKED), repo.lockStatesSent)
            assertEquals(LockState.UNLOCKED, viewModel.uiState.value.activeVehicle?.lockState)
            assertNull(viewModel.uiState.value.errorMessage)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun unlock_isNotSentASecondTime_onceTheWatchWasLowered_evenWhenItIsRaisedAgain() = runTest {
        // The car is not opened behind its owner's back: whoever looks at the watch next did
        // not ask for it.
        val wallStart = 1_800_000_000_000L
        val repo = reportingCar(wallStart, LockState.LOCKED)
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(12_000)
            runCurrent()
            repo.deferCloudStateUpdateOnCommand = true
            viewModel.setLock(LockState.UNLOCKED)
            runCurrent()
            advanceTimeBy(2_000)
            viewModel.setInteractivePowerState(false)
            advanceTimeBy(1_000)
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(60_000)
            runCurrent()
            assertEquals(listOf(LockState.UNLOCKED), repo.lockStatesSent)
            // It ended as it did before there was a second request: after the usual 45 s.
            val outcome = viewModel.uiState.value.recentCommands.first()
            assertEquals("Unlocking doors", outcome.label)
            assertEquals(CommandResult.UNCONFIRMED, outcome.result)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun unlock_isNotSentASecondTime_toACarThatIsBeingDrivenByThen() = runTest {
        val wallStart = 1_800_000_000_000L
        val repo = reportingCar(wallStart, LockState.LOCKED)
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(12_000)
            runCurrent()
            repo.deferCloudStateUpdateOnCommand = true
            viewModel.setLock(LockState.UNLOCKED)
            runCurrent()
            // Somebody got in with the key and drove off.
            repo.snapshot = repo.snapshot.copy(powerState = PowerState.DRIVE, gearPosition = GearPosition.DRIVE, speedMps = 5.0)
            advanceTimeBy(60_000)
            runCurrent()
            assertEquals(listOf(LockState.UNLOCKED), repo.lockStatesSent)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun unlock_isNotSentASecondTime_laterThanTwentySecondsAfterTheTap_aLockStillIs() = runTest {
        val wallStart = 1_800_000_000_000L
        for (target in listOf(LockState.UNLOCKED, LockState.LOCKED)) {
            val repo = reportingCar(wallStart, if (target == LockState.LOCKED) LockState.UNLOCKED else LockState.LOCKED)
                .apply { wakeOnOpenPref = false }
            val viewModel = signedInWithClock(repo, wallStart)
            runCurrent()
            try {
                viewModel.setInteractivePowerState(true)
                advanceTimeBy(12_000)
                runCurrent()
                val start = testScheduler.currentTime
                val last = wallStart + start
                repo.reportClock = { last }
                advanceTimeBy(2_000)
                runCurrent()
                repo.deferCloudStateUpdateOnCommand = true
                viewModel.setLock(target)
                runCurrent()
                // Silent for 25 s after the tap, then back. Whoever unlocked a car that long
                // ago may have opened it with the key and locked it again since.
                advanceTimeBy(25_000)
                runCurrent()
                repo.reportClock = { last + (testScheduler.currentTime - start) / 1_500L * 1_500L }
                repo.deferCloudStateUpdateOnCommand = false
                advanceTimeBy(8_000)
                runCurrent()
                val expected = if (target == LockState.LOCKED) listOf(target, target) else listOf(target)
                assertEquals("$target", expected, repo.lockStatesSent)
            } finally {
                viewModel.suspendPolling()
            }
        }
    }

    @Test
    fun lock_isNotSentASecondTime_whenTheAppComesBackMinutesAfterTheTap() = runTest {
        val wallStart = 1_800_000_000_000L
        val repo = reportingCar(wallStart, LockState.UNLOCKED)
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(12_000)
            runCurrent()
            repo.deferCloudStateUpdateOnCommand = true
            viewModel.setLock(LockState.LOCKED)
            runCurrent()
            advanceTimeBy(2_000)
            // The app is left with the lock unconfirmed, and opened again ten minutes later.
            viewModel.suspendPolling()
            advanceTimeBy(10 * 60_000)
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(30_000)
            runCurrent()
            assertEquals(listOf(LockState.LOCKED), repo.lockStatesSent)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun diagnosticLog_saysWhenALockIsSentASecondTime_andWhy() = runTest {
        val lines = java.util.Collections.synchronizedList(mutableListOf<String>())
        val wallStart = 1_800_000_000_000L
        val repo = reportingCar(wallStart, LockState.UNLOCKED)
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            com.droid.lucidgravitywatch.util.AppLog.sink = { _, tag, message -> lines += "$tag: $message" }
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(12_000)
            runCurrent()
            repo.deferCloudStateUpdateOnCommand = true
            viewModel.setLock(LockState.LOCKED)
            runCurrent()
            repo.deferCloudStateUpdateOnCommand = false
            advanceTimeBy(9_000)
            runCurrent()

            val log = lines.toList()
            assertEquals(log.toString(), 1, log.count { "Command \"Locking doors\" sent a second time: the car is reporting and shows no effect" in it })
            assertEquals(1, log.count { "Command \"Locking doors\" accepted by Lucid Cloud the second time" in it })
            assertTrue(log.any { "Confirmed by car: doors Locked" in it })
        } finally {
            com.droid.lucidgravitywatch.util.AppLog.sink = null
            viewModel.suspendPolling()
        }
    }

    @Test
    fun lockLeftUnconfirmed_isSentASecondTime_whenTheWearerLooksAgainWithinTwoMinutes_andNotLater() = runTest {
        // The lock is tapped, the app is left before the car answers, and the car never got
        // it. A look at the watch a minute later finds the car unlocked and locks it; a look
        // after two minutes says "not confirmed", and leaves the asking to the wearer.
        val wallStart = 1_800_000_000_000L
        for ((awayMs, sentAgain) in listOf(60_000L to true, 117_000L to false)) {
            val repo = reportingCar(wallStart, LockState.UNLOCKED)
            val viewModel = signedInWithClock(repo, wallStart)
            runCurrent()
            try {
                viewModel.setInteractivePowerState(true)
                advanceTimeBy(12_000)
                runCurrent()
                repo.deferCloudStateUpdateOnCommand = true
                viewModel.setLock(LockState.LOCKED)
                runCurrent()
                advanceTimeBy(2_000)
                viewModel.suspendPolling()
                advanceTimeBy(awayMs)
                repo.deferCloudStateUpdateOnCommand = false
                viewModel.setInteractivePowerState(true)
                advanceTimeBy(20_000)
                runCurrent()
                val expected = if (sentAgain) listOf(LockState.LOCKED, LockState.LOCKED) else listOf(LockState.LOCKED)
                assertEquals("away for ${awayMs / 1000} s", expected, repo.lockStatesSent)
                if (sentAgain) assertEquals(LockState.LOCKED, viewModel.uiState.value.activeVehicle?.lockState)
            } finally {
                viewModel.suspendPolling()
            }
        }
    }

    @Test
    fun controlsStayHeld_whileTheSecondRequestIsInFlight_evenWhenTheCarAlreadyShowsTheState() = runTest {
        // The first unlock got to the car late, just as the second went out on a slow
        // connection. Released now, the controls would take a "Lock" that the second unlock,
        // still in flight, could then undo.
        val wallStart = 1_800_000_000_000L
        val repo = reportingCar(wallStart, LockState.LOCKED)
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(12_000)
            runCurrent()
            repo.deferCloudStateUpdateOnCommand = true
            viewModel.setLock(LockState.UNLOCKED)
            runCurrent()
            advanceTimeBy(5_000)
            runCurrent()
            // The second request is held up on its way.
            val gate = CompletableDeferred<Unit>()
            repo.lockGate = gate
            advanceTimeBy(4_000)
            runCurrent()
            // Meanwhile the car shows "unlocked" after all.
            repo.snapshot = repo.snapshot.copy(lockState = LockState.UNLOCKED)
            advanceTimeBy(3_000)
            runCurrent()
            assertEquals(LockState.UNLOCKED, viewModel.uiState.value.activeVehicle?.lockState)
            assertEquals("Unlocking doors…", viewModel.uiState.value.controlsLockedReason)
            viewModel.setLock(LockState.LOCKED)
            runCurrent()
            assertEquals(listOf(LockState.UNLOCKED), repo.lockStatesSent)

            // It gets through: now the controls are free, and "Lock" is taken.
            gate.complete(Unit)
            runCurrent()
            assertNull(viewModel.uiState.value.controlsLockedReason)
            assertEquals(CommandResult.CONFIRMED, viewModel.uiState.value.recentCommands.first().result)
            repo.lockGate = null
            repo.deferCloudStateUpdateOnCommand = false
            viewModel.setLock(LockState.LOCKED)
            advanceTimeBy(3_000)
            runCurrent()
            assertEquals(listOf(LockState.UNLOCKED, LockState.UNLOCKED, LockState.LOCKED), repo.lockStatesSent)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun secondRequestThatIsSlowToLeave_isWaitedFor_fromItsAnswer_notFromTheDecision() = runTest {
        // On a slow connection the second lock takes ten seconds to be answered. Counted from
        // the decision, its 20 s would be half gone: "not confirmed" with the lock on its way.
        val wallStart = 1_800_000_000_000L
        val repo = reportingCar(wallStart, LockState.UNLOCKED)
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(12_000)
            runCurrent()
            repo.deferCloudStateUpdateOnCommand = true
            viewModel.setLock(LockState.LOCKED)
            runCurrent()
            advanceTimeBy(5_000)
            runCurrent()
            val gate = CompletableDeferred<Unit>()
            repo.lockGate = gate
            advanceTimeBy(14_000)
            runCurrent()
            // Decided some ten seconds ago, not answered yet.
            assertEquals(listOf(LockState.LOCKED), repo.lockStatesSent)
            gate.complete(Unit)
            runCurrent()
            assertEquals(listOf(LockState.LOCKED, LockState.LOCKED), repo.lockStatesSent)

            advanceTimeBy(15_000)
            runCurrent()
            assertEquals("Locking doors…", viewModel.uiState.value.controlsLockedReason)
            assertNull(viewModel.uiState.value.errorMessage)
            advanceTimeBy(8_000)
            runCurrent()
            assertEquals("Locking doors not confirmed by car", viewModel.uiState.value.errorMessage)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun secondRequestThatLucidCloudRefuses_endsTheWaitAtOnce() = runTest {
        val wallStart = 1_800_000_000_000L
        val repo = reportingCar(wallStart, LockState.UNLOCKED)
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(12_000)
            runCurrent()
            repo.deferCloudStateUpdateOnCommand = true
            viewModel.setLock(LockState.LOCKED)
            runCurrent()
            advanceTimeBy(5_000)
            runCurrent()
            repo.nextLockError = LucidApiException(grpcStatus = 7, message = "refused")
            advanceTimeBy(5_000)
            runCurrent()
            assertEquals(listOf(LockState.LOCKED, LockState.LOCKED), repo.lockStatesSent)
            // Nothing to wait for: said within moments, not after another 20 s.
            assertEquals("Locking doors not confirmed by car", viewModel.uiState.value.errorMessage)
            assertNull(viewModel.uiState.value.controlsLockedReason)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun secondUnlockStillOnTheWatch_doesNotLeaveIt_onceTheWatchIsLowered() = runTest {
        // Decided while the wearer was looking; the connection is slow; the wrist goes down.
        val wallStart = 1_800_000_000_000L
        val repo = reportingCar(wallStart, LockState.LOCKED)
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(12_000)
            runCurrent()
            repo.deferCloudStateUpdateOnCommand = true
            viewModel.setLock(LockState.UNLOCKED)
            runCurrent()
            advanceTimeBy(5_000)
            runCurrent()
            val gate = CompletableDeferred<Unit>()
            repo.lockGate = gate
            advanceTimeBy(4_000)
            runCurrent()
            viewModel.setInteractivePowerState(false)
            runCurrent()
            gate.complete(Unit)
            advanceTimeBy(30_000)
            runCurrent()
            assertEquals(listOf(LockState.UNLOCKED), repo.lockStatesSent)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun secondUnlockStillOnTheWatch_doesNotLeaveIt_laterThanTwentySecondsAfterTheTap() = runTest {
        val wallStart = 1_800_000_000_000L
        val repo = reportingCar(wallStart, LockState.LOCKED)
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(12_000)
            runCurrent()
            repo.deferCloudStateUpdateOnCommand = true
            viewModel.setLock(LockState.UNLOCKED)
            runCurrent()
            advanceTimeBy(5_000)
            runCurrent()
            val gate = CompletableDeferred<Unit>()
            repo.lockGate = gate
            // Held up until 22 s after the tap.
            advanceTimeBy(17_000)
            runCurrent()
            gate.complete(Unit)
            runCurrent()
            advanceTimeBy(2_000)
            runCurrent()
            assertEquals(listOf(LockState.UNLOCKED), repo.lockStatesSent)
            assertEquals(CommandResult.UNCONFIRMED, viewModel.uiState.value.recentCommands.first().result)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun unlock_isNotSentASecondTime_whileTheFrunkOrTheTrunkIsNotKnown() = runTest {
        val wallStart = 1_800_000_000_000L
        val repo = reportingCar(wallStart, LockState.LOCKED)
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(12_000)
            runCurrent()
            repo.deferCloudStateUpdateOnCommand = true
            viewModel.setLock(LockState.UNLOCKED)
            runCurrent()
            repo.snapshot = repo.snapshot.copy(frunkState = DoorState.UNKNOWN)
            advanceTimeBy(60_000)
            runCurrent()
            assertEquals(listOf(LockState.UNLOCKED), repo.lockStatesSent)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun lock_isNotSentASecondTime_whileADoorIsOpen_andIsOnceItIsShut() = runTest {
        // Somebody is at the car. They may have unlocked it since the tap.
        val wallStart = 1_800_000_000_000L
        val repo = reportingCar(wallStart, LockState.UNLOCKED)
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(12_000)
            runCurrent()
            repo.deferCloudStateUpdateOnCommand = true
            viewModel.setLock(LockState.LOCKED)
            runCurrent()
            repo.snapshot = repo.snapshot.copy(frontLeftDoor = DoorState.OPEN)
            advanceTimeBy(15_000)
            runCurrent()
            assertEquals(listOf(LockState.LOCKED), repo.lockStatesSent)

            repo.snapshot = repo.snapshot.copy(frontLeftDoor = DoorState.CLOSED)
            repo.deferCloudStateUpdateOnCommand = false
            advanceTimeBy(5_000)
            runCurrent()
            assertEquals(listOf(LockState.LOCKED, LockState.LOCKED), repo.lockStatesSent)
            assertEquals(LockState.LOCKED, viewModel.uiState.value.activeVehicle?.lockState)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun carThatReadsAsleepWhileCharging_getsNoSecondRequest_forItWouldBringASecondWakeUp() = runTest {
        // A command to a car that reads "asleep" takes a wake-up with it (the repository's
        // doing). Its reports keep coming while it charges, so it counts as reachable.
        val wallStart = 1_800_000_000_000L
        val repo = reportingCar(wallStart, LockState.UNLOCKED).apply {
            snapshot = snapshot.copy(powerState = PowerState.SLEEP_CHARGE)
            wakeOnOpenPref = false
        }
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(12_000)
            runCurrent()
            assertTrue(viewModel.uiState.value.isVehicleReachable)
            repo.deferCloudStateUpdateOnCommand = true
            viewModel.setLock(LockState.LOCKED)
            advanceTimeBy(60_000)
            runCurrent()
            assertEquals(listOf(LockState.LOCKED), repo.lockStatesSent)
            assertEquals(0, repo.wakeCount)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun noWakeUpIsSentUnasked_whileACommandWaitsForTheCar() = runTest {
        // The screen is kept on during the wait, so the watch counts as looked at for as long
        // as it lasts. A car silent for a minute would be woken by that alone, with the wrist
        // down: before the screen was kept on, the watch had dimmed by then and sent nothing.
        val wallStart = 1_800_000_000_000L
        val repo = reportingCar(wallStart, LockState.UNLOCKED)
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(12_000)
            runCurrent()
            val last = wallStart + testScheduler.currentTime
            repo.reportClock = { last }
            advanceTimeBy(2_000)
            runCurrent()
            repo.deferCloudStateUpdateOnCommand = true
            viewModel.setLock(LockState.LOCKED)
            runCurrent()
            // Silent for 85 s by now, the wait still running (45 s, and 45 s more).
            advanceTimeBy(83_000)
            runCurrent()
            assertEquals("Locking doors…", viewModel.uiState.value.controlsLockedReason)
            assertEquals(0, repo.wakeCount)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun watchLoweredAndRaised_whileTheSecondLockIsInFlight_doesNotStartItsWaitEarly() = runTest {
        val wallStart = 1_800_000_000_000L
        val repo = reportingCar(wallStart, LockState.UNLOCKED)
        val viewModel = signedInWithClock(repo, wallStart)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(12_000)
            runCurrent()
            repo.deferCloudStateUpdateOnCommand = true
            viewModel.setLock(LockState.LOCKED)
            runCurrent()
            advanceTimeBy(5_000)
            runCurrent()
            val gate = CompletableDeferred<Unit>()
            repo.lockGate = gate
            advanceTimeBy(4_000)
            runCurrent()
            viewModel.setInteractivePowerState(false)
            advanceTimeBy(2_000)
            viewModel.setInteractivePowerState(true)
            // 14 s more on a connection that does not move: the request has neither left nor
            // failed (it is given up 20 s after it was decided).
            advanceTimeBy(14_000)
            runCurrent()
            assertEquals("Locking doors…", viewModel.uiState.value.controlsLockedReason)
            assertNull(viewModel.uiState.value.errorMessage)

            gate.complete(Unit)
            runCurrent()
            assertEquals(listOf(LockState.LOCKED, LockState.LOCKED), repo.lockStatesSent)
            advanceTimeBy(15_000)
            runCurrent()
            assertEquals("Locking doors…", viewModel.uiState.value.controlsLockedReason)
            advanceTimeBy(8_000)
            runCurrent()
            assertEquals("Locking doors not confirmed by car", viewModel.uiState.value.errorMessage)
        } finally {
            viewModel.suspendPolling()
        }
    }

    /** A view model on a clock that can be put forward: the watch's processor slept meanwhile. */
    private fun kotlinx.coroutines.test.TestScope.signedInOnAWatchThatSleeps(
        repo: FakeLucidVehicleRepository,
        sleptMs: () -> Long
    ): GravityWatchViewModel {
        val wallStart = 1_800_000_000_000L
        return GravityWatchViewModel.Factory(
            repo,
            elapsedRealtimeMs = { testScheduler.currentTime + sleptMs() },
            wallClockMs = { wallStart + testScheduler.currentTime + sleptMs() }
        ).create(GravityWatchViewModel::class.java).also {
            it.login("owner@lucidmotors.com", "password123", LucidRegion.US)
        }
    }

    @Test
    fun wakeUpOnAWatchThatDimmed_isFollowedByTheNextAfterThirtySecondsOfRealTime() = runTest {
        // Log of 2027-01-01: the watch dimmed during a wake, its processor slept, and the 30 s
        // after the wake-up took 86 s. Three looks at the watch in that time sent nothing.
        var slept = 0L
        val repo = FakeLucidVehicleRepository().apply { wakeHasNoEffect = true }
        val viewModel = signedInOnAWatchThatSleeps(repo) { slept }
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            assertEquals(1, repo.wakeCount)

            advanceTimeBy(5_000)
            runCurrent()
            viewModel.setInteractivePowerState(false)
            runCurrent()
            // 40 s in which no timer of the app moves.
            slept += 40_000L
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(2_000)
            runCurrent()
            assertEquals(2, repo.wakeCount)
            assertEquals("Waking car…", viewModel.uiState.value.controlsLockedReason)

            // Never sooner than that: with the processor awake throughout it is 30 s, as before.
            advanceTimeBy(GravityWatchViewModel.WAKE_RETRY_INTERVAL_MS - 4_000L)
            runCurrent()
            assertEquals(2, repo.wakeCount)
            advanceTimeBy(6_000)
            runCurrent()
            assertEquals(3, repo.wakeCount)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun wakeUpOnAWatchThatDimmed_givesTheLineBackToTapAfterThirtySecondsOfRealTime() = runTest {
        // In the same log the line read "Waking car…" and took no tap for those 86 s.
        var slept = 0L
        val repo = FakeLucidVehicleRepository().apply {
            wakeHasNoEffect = true
            wakeOnOpenPref = false
        }
        val viewModel = signedInOnAWatchThatSleeps(repo) { slept }
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            runCurrent()
            assertEquals(0, repo.wakeCount)
            viewModel.wakeVehicle()
            runCurrent()
            assertEquals(1, repo.wakeCount)
            assertFalse(viewModel.uiState.value.canWakeManually)

            advanceTimeBy(5_000)
            runCurrent()
            viewModel.setInteractivePowerState(false)
            runCurrent()
            slept += 40_000L
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(2_000)
            runCurrent()
            assertEquals(1, repo.wakeCount)
            assertEquals("Car asleep", viewModel.uiState.value.controlsLockedReason)
            assertTrue(viewModel.uiState.value.canWakeManually)
            viewModel.wakeVehicle()
            runCurrent()
            assertEquals(2, repo.wakeCount)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun looksAtAWatchThatKeepsDimming_areOneRoundOfWakeUps_thenTheLineIsThereToTap() = runTest {
        // Log of 2027-01-01: a car that did not answer, a watch that dimmed every few seconds,
        // and four wake-ups that were each "1 of 3", because every look began the count anew.
        val repo = FakeLucidVehicleRepository().apply { wakeHasNoEffect = true }
        val viewModel = signedInWithClock(repo, 1_800_000_000_000L)
        runCurrent()
        fun dimFor(ms: Long) {
            viewModel.setInteractivePowerState(false)
            advanceTimeBy(ms)
            runCurrent()
            viewModel.setInteractivePowerState(true)
            runCurrent()
        }
        val logged = mutableListOf<String>()
        val sinkBefore = com.droid.lucidgravitywatch.util.AppLog.sink
        com.droid.lucidgravitywatch.util.AppLog.sink = { _, _, message -> logged += message }
        try {
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(10_000)
            runCurrent()
            assertEquals(1, repo.wakeCount)

            dimFor(25_000)
            advanceTimeBy(5_000)
            runCurrent()
            assertEquals(2, repo.wakeCount)
            dimFor(25_000)
            advanceTimeBy(5_000)
            runCurrent()
            assertEquals(3, repo.wakeCount)
            assertEquals(
                listOf("Wake-up 1 of 3 sent unasked", "Wake-up 2 of 3 sent unasked", "Wake-up 3 of 3 sent unasked"),
                logged.filter { it.startsWith("Wake-up ") }
            )

            // The three are used up: further looks send nothing, and the line can be tapped.
            dimFor(40_000)
            advanceTimeBy(5_000)
            runCurrent()
            dimFor(40_000)
            advanceTimeBy(5_000)
            runCurrent()
            assertEquals(3, repo.wakeCount)
            assertEquals("Car asleep", viewModel.uiState.value.controlsLockedReason)
            assertTrue(viewModel.uiState.value.canWakeManually)
            viewModel.wakeVehicle()
            runCurrent()
            assertEquals(4, repo.wakeCount)
        } finally {
            com.droid.lucidgravitywatch.util.AppLog.sink = sinkBefore
            viewModel.suspendPolling()
        }
    }

    /** What the log says of the wake-ups sent unasked, while [block] runs. */
    private inline fun wakeUpsLogged(block: (List<String>) -> Unit) {
        val logged = mutableListOf<String>()
        val sinkBefore = com.droid.lucidgravitywatch.util.AppLog.sink
        com.droid.lucidgravitywatch.util.AppLog.sink = { _, _, message ->
            if (message.startsWith("Wake-up ")) logged += message
        }
        try {
            block(logged)
        } finally {
            com.droid.lucidgravitywatch.util.AppLog.sink = sinkBefore
        }
    }

    private fun kotlinx.coroutines.test.TestScope.signedInOnTheTestClock(repo: FakeLucidVehicleRepository) =
        GravityWatchViewModel.Factory(repo) { testScheduler.currentTime }
            .create(GravityWatchViewModel::class.java)
            .also { it.login("owner@lucidmotors.com", "password123", LucidRegion.US) }

    @Test
    fun fewSecondsOfReportsAfterAWakeUp_fromACarThatStillSaysAsleep_areNotItsAnswer() = runTest {
        // Log of 2027-01-01, 19:32: Lucid accepted the wake-up, the car (not plugged in) stayed
        // in SLEEP, sent new reports for ten seconds and went silent. They passed for a car that
        // is online: the controls were free, the count of wake-ups began anew, and the next one
        // waited 52 s, until the reports were 30 s old.
        val repo = FakeLucidVehicleRepository().apply {
            snapshot = snapshot.copy(chargeState = ChargeState.NOT_CONNECTED)
            wakeHasNoEffect = true
        }
        val viewModel = signedInOnTheTestClock(repo)
        runCurrent()
        wakeUpsLogged { logged ->
            try {
                viewModel.setInteractivePowerState(true)
                runCurrent()
                assertEquals(1, repo.wakeCount)

                advanceTimeBy(8_000)
                runCurrent()
                repo.advanceReportOnStateFetchMs = 1_500L
                advanceTimeBy(10_000)
                runCurrent()
                // The reports arrive, and the car is still the sleeping car it says it is.
                assertTrue(viewModel.uiState.value.hasLiveReports)
                assertFalse(viewModel.uiState.value.isVehicleReachable)
                assertEquals("Waking car…", viewModel.uiState.value.controlsLockedReason)

                repo.advanceReportOnStateFetchMs = 0L
                advanceTimeBy(10_000)
                runCurrent()
                // 28 s after the wake-up: the next is not due yet.
                assertEquals("Waking car…", viewModel.uiState.value.controlsLockedReason)
                assertEquals(1, repo.wakeCount)

                advanceTimeBy(5_000)
                runCurrent()
                assertEquals(2, repo.wakeCount)
                assertEquals(listOf("Wake-up 1 of 3 sent unasked", "Wake-up 2 of 3 sent unasked"), logged)
            } finally {
                viewModel.suspendPolling()
            }
        }
    }

    @Test
    fun carThatAnswersEveryWakeUpWithAFewReports_isSentThree_thenTheLineIsThereToTap() = runTest {
        // Each burst of reports used to begin the count anew: such a car was sent a wake-up
        // every 50 s for as long as the app stayed in front.
        val repo = FakeLucidVehicleRepository().apply {
            snapshot = snapshot.copy(chargeState = ChargeState.NOT_CONNECTED)
            wakeHasNoEffect = true
        }
        val viewModel = signedInOnTheTestClock(repo)
        runCurrent()
        fun reportsForTenSeconds() {
            advanceTimeBy(5_000)
            runCurrent()
            repo.advanceReportOnStateFetchMs = 1_500L
            advanceTimeBy(10_000)
            runCurrent()
            repo.advanceReportOnStateFetchMs = 0L
        }
        wakeUpsLogged { logged ->
            try {
                viewModel.setInteractivePowerState(true)
                runCurrent()
                assertEquals(1, repo.wakeCount)
                reportsForTenSeconds()
                advanceTimeBy(18_000)
                runCurrent()
                assertEquals(2, repo.wakeCount)
                reportsForTenSeconds()
                advanceTimeBy(18_000)
                runCurrent()
                assertEquals(3, repo.wakeCount)
                reportsForTenSeconds()
                advanceTimeBy(120_000)
                runCurrent()

                assertEquals(3, repo.wakeCount)
                assertEquals(
                    listOf("Wake-up 1 of 3 sent unasked", "Wake-up 2 of 3 sent unasked", "Wake-up 3 of 3 sent unasked"),
                    logged
                )
                assertEquals("Car asleep", viewModel.uiState.value.controlsLockedReason)
                assertTrue(viewModel.uiState.value.canWakeManually)
                viewModel.wakeVehicle()
                runCurrent()
                assertEquals(4, repo.wakeCount)
            } finally {
                viewModel.suspendPolling()
            }
        }
    }

    @Test
    fun carThatSaysAsleepUnplugged_andKeepsReporting_hasItsControlsAfterTwentySeconds() = runTest {
        // Not seen so far: a car that is online, says SLEEP and is not plugged in. It is not
        // locked out, and it is sent the one wake-up of the opening and no other.
        val repo = FakeLucidVehicleRepository().apply {
            snapshot = snapshot.copy(chargeState = ChargeState.NOT_CONNECTED)
            advanceReportOnStateFetchMs = 1_500L
            wakeHasNoEffect = true
        }
        val viewModel = signedInOnTheTestClock(repo)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(15_000)
            runCurrent()
            assertTrue(viewModel.uiState.value.hasLiveReports)
            assertEquals("Waking car…", viewModel.uiState.value.controlsLockedReason)

            advanceTimeBy(10_000)
            runCurrent()
            assertTrue(viewModel.uiState.value.isVehicleReachable)
            assertFalse(viewModel.uiState.value.areControlsLocked)

            // From here on it is judged as before: a pause in its reports does not take it back.
            repo.advanceReportOnStateFetchMs = 0L
            advanceTimeBy(12_000)
            runCurrent()
            assertTrue(viewModel.uiState.value.isVehicleReachable)
            repo.advanceReportOnStateFetchMs = 1_500L
            advanceTimeBy(90_000)
            runCurrent()
            assertEquals(1, repo.wakeCount)
            assertFalse(viewModel.uiState.value.areControlsLocked)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun chargingCarWhoseReportsPauseWhenAWakeUpWouldBeDue_isSentNone() = runTest {
        // A Gravity that charges reports SLEEP_CHARGE throughout and is online. It is believed
        // as soon as its reports are live, and a pause in them, also one that runs across the
        // 30 s after the wake-up of the opening, changes nothing for it.
        val repo = FakeLucidVehicleRepository().apply {
            snapshot = snapshot.copy(powerState = PowerState.SLEEP_CHARGE, chargeState = ChargeState.CHARGING)
            advanceReportOnStateFetchMs = 1_500L
            wakeHasNoEffect = true
        }
        val viewModel = signedInOnTheTestClock(repo)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(5_000)
            runCurrent()
            assertEquals(1, repo.wakeCount)
            assertFalse(viewModel.uiState.value.areControlsLocked)

            advanceTimeBy(17_000)
            runCurrent()
            repo.advanceReportOnStateFetchMs = 0L
            advanceTimeBy(20_000)
            runCurrent()
            // 42 s after the wake-up, 20 s into the pause.
            assertTrue(viewModel.uiState.value.isVehicleReachable)
            assertFalse(viewModel.uiState.value.areControlsLocked)
            repo.advanceReportOnStateFetchMs = 1_500L
            advanceTimeBy(60_000)
            runCurrent()
            assertEquals(1, repo.wakeCount)
        } finally {
            viewModel.suspendPolling()
        }
    }

    @Test
    fun carWithACableIn_thatSaysPlainAsleep_isBelievedByItsReportsAtOnce() = runTest {
        val repo = FakeLucidVehicleRepository().apply {
            snapshot = snapshot.copy(powerState = PowerState.SLEEP, chargeState = ChargeState.EVSE_NOT_READY)
            advanceReportOnStateFetchMs = 1_500L
            wakeHasNoEffect = true
        }
        val viewModel = signedInOnTheTestClock(repo)
        runCurrent()
        try {
            viewModel.setInteractivePowerState(true)
            advanceTimeBy(5_000)
            runCurrent()
            assertTrue(viewModel.uiState.value.isVehicleReachable)
            assertFalse(viewModel.uiState.value.areControlsLocked)
        } finally {
            viewModel.suspendPolling()
        }
    }
}
