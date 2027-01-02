package com.droid.lucidgravitywatch.repository

import com.droid.lucidgravitywatch.model.BatteryPreconStatus
import com.droid.lucidgravitywatch.model.DefrostState
import com.droid.lucidgravitywatch.model.DoorState
import com.droid.lucidgravitywatch.model.LockState
import com.droid.lucidgravitywatch.model.LucidRegion
import com.droid.lucidgravitywatch.model.LucidSession
import com.droid.lucidgravitywatch.model.PowerState
import com.droid.lucidgravitywatch.model.SeatClimateMode
import com.droid.lucidgravitywatch.model.SteeringWheelHeaterLevel
import com.droid.lucidgravitywatch.model.VehicleModel
import com.droid.lucidgravitywatch.network.LucidGrpcTransport
import com.droid.lucidgravitywatch.protocol.LucidProtobufCodec
import com.droid.lucidgravitywatch.storage.InMemorySessionStore
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LucidCloudVehicleRepositoryTest {

    private class FakeGrpcTransport : LucidGrpcTransport {
        val recordedCalls = mutableListOf<Triple<LucidRegion, String, String?>>()
        val recordedPayloads = mutableListOf<ByteArray>()
        var loginResponseBytes: ByteArray = ByteArray(0)
        var vehiclesResponseBytes: ByteArray = ByteArray(0)

        override suspend fun unaryCall(
            region: LucidRegion,
            serviceMethod: String,
            requestProtobuf: ByteArray,
            bearerToken: String?,
            extraHeaders: Map<String, String>
        ): ByteArray {
            recordedCalls.add(Triple(region, serviceMethod, bearerToken))
            recordedPayloads.add(requestProtobuf)
            return when (serviceMethod) {
                "/mobilegateway.protos.LoginSession/Login" -> loginResponseBytes
                "/mobilegateway.protos.LoginSession/GetUserVehicles" -> vehiclesResponseBytes
                else -> ByteArray(0)
            }
        }
    }

    @Test
    fun login_persistsSessionAndSelectsGravityVehicle() = runTest {
        val transport = FakeGrpcTransport()
        val sessionStore = InMemorySessionStore()
        transport.loginResponseBytes = LucidProtobufCodec.buildLoginResponseBytesForTest(
            uid = "user-01",
            idToken = "jwt-token-live",
            refreshToken = "refresh-token-live",
            gigyaJwt = "gigya-token",
            expiryTimeSec = ((System.currentTimeMillis() / 1000L) + 3600L).toInt(),
            email = "driver@lucidmotors.com",
            firstName = "Elena",
            lastName = "Vance",
            vehicleId = "veh-gravity-777",
            vin = "50EA1GBA7RA000777",
            nickname = "Gravity Dream",
            modelCode = 2, // MODEL_GRAVITY
            powerCode = 1, // POWER_STATE_SLEEP
            lockCode = 2 // LOCK_STATE_LOCKED
        )

        val repo = LucidCloudVehicleRepository(transport, sessionStore)
        val vehicles = repo.login(
            email = "driver@lucidmotors.com",
            password = "secretPassword",
            region = LucidRegion.US
        )

        assertEquals(1, vehicles.size)
        assertEquals("veh-gravity-777", vehicles.first().vehicleId)
        assertEquals(VehicleModel.GRAVITY, vehicles.first().model)

        val savedSession = sessionStore.loadSession()
        assertNotNull(savedSession)
        assertEquals("jwt-token-live", savedSession?.idToken)
        assertEquals("veh-gravity-777", sessionStore.getSelectedVehicleId())
    }

    @Test
    fun commandsOnSleepingVehicle_automaticallyWakeUpVehicleFirst() = runTest {
        val transport = FakeGrpcTransport()
        val sessionStore = InMemorySessionStore()
        val futureExpiry = ((System.currentTimeMillis() / 1000L) + 3600L).toInt()
        sessionStore.saveSession(
            LucidSession(
                uid = "user-01",
                idToken = "jwt-token-live",
                refreshToken = "refresh-token-live",
                gigyaJwt = "gigya-token",
                expiryTimeSec = futureExpiry,
                userEmail = "driver@lucidmotors.com",
                firstName = "Elena",
                lastName = "Vance",
                region = LucidRegion.US
            )
        )
        transport.vehiclesResponseBytes = LucidProtobufCodec.buildGetUserVehiclesResponseBytesForTest(
            vehicleId = "veh-gravity-777",
            vin = "50EA1GBA7RA000777",
            nickname = "Gravity Dream",
            modelCode = 2,
            powerCode = 1, // SLEEP -> must trigger WakeupVehicle first!
            lockCode = 2
        )

        val repo = LucidCloudVehicleRepository(transport, sessionStore)
        val initialVehicles = repo.fetchVehicles()
        val sleepingGravity = initialVehicles.first()
        assertEquals(PowerState.SLEEP, sleepingGravity.powerState)

        transport.recordedCalls.clear()
        repo.setDoorLocks(sleepingGravity, LockState.UNLOCKED)

        assertTrue(transport.recordedCalls.size >= 2)
        assertEquals(
            "/mobilegateway.protos.VehicleStateService/WakeupVehicle",
            transport.recordedCalls[0].second
        )
        assertEquals(
            "/mobilegateway.protos.VehicleStateService/DoorLocksControl",
            transport.recordedCalls[1].second
        )
    }

    @Test
    fun allClosureAndClimateCommands_invokeCorrectLucidGrpcEndpoints() = runTest {
        val transport = FakeGrpcTransport()
        val sessionStore = InMemorySessionStore()
        val futureExpiry = ((System.currentTimeMillis() / 1000L) + 3600L).toInt()
        sessionStore.saveSession(
            LucidSession(
                uid = "user-01",
                idToken = "jwt-token-live",
                refreshToken = "refresh-token-live",
                gigyaJwt = "gigya-token",
                expiryTimeSec = futureExpiry,
                userEmail = "driver@lucidmotors.com",
                firstName = "Elena",
                lastName = "Vance",
                region = LucidRegion.EU
            )
        )
        transport.vehiclesResponseBytes = LucidProtobufCodec.buildGetUserVehiclesResponseBytesForTest(
            vehicleId = "veh-gravity-eu",
            vin = "50EA1GBA7RA000999",
            nickname = "Gravity Touring",
            modelCode = 2,
            powerCode = 9, // CLOUD_1 (awake)
            lockCode = 2
        )

        val repo = LucidCloudVehicleRepository(transport, sessionStore)
        val gravity = repo.fetchVehicles().first()
        transport.recordedCalls.clear()

        repo.setFrunkState(gravity, DoorState.OPEN)
        repo.setRearTrunkState(gravity, DoorState.OPEN)
        repo.setChargePortState(gravity, DoorState.OPEN)
        repo.setCabinTemperature(gravity, 21.5)
        repo.setDefrost(gravity, DefrostState.ON)
        repo.setSeatClimate(gravity, SeatClimateMode.HIGH, SeatClimateMode.OFF, SeatClimateMode.MEDIUM)
        repo.setSteeringWheelHeater(gravity, SteeringWheelHeaterLevel.LEVEL_2)
        repo.setBatteryPreconditioning(gravity, BatteryPreconStatus.ON)
        repo.setChargeLimit(gravity, 80)
        repo.setChargingActive(gravity, true)

        val methods = transport.recordedCalls.map { it.second }
        assertTrue(methods.contains("/mobilegateway.protos.VehicleStateService/FrontCargoControl"))
        assertTrue(methods.contains("/mobilegateway.protos.VehicleStateService/RearCargoControl"))
        assertTrue(methods.contains("/mobilegateway.protos.VehicleStateService/ControlChargePort"))
        assertTrue(methods.contains("/mobilegateway.protos.VehicleStateService/SetCabinTemperature"))
        assertTrue(methods.contains("/mobilegateway.protos.VehicleStateService/HvacDefrostControl"))
        assertTrue(methods.contains("/mobilegateway.protos.VehicleStateService/SeatClimateControl"))
        assertTrue(methods.contains("/mobilegateway.protos.VehicleStateService/SteeringWheelHeater"))
        assertTrue(methods.contains("/mobilegateway.protos.VehicleStateService/SetBatteryPrecon"))
        assertTrue(methods.contains("/mobilegateway.protos.VehicleStateService/SetChargeLimit"))
        assertTrue(methods.contains("/mobilegateway.protos.VehicleStateService/ChargeControl"))

        repo.logout()
        assertNull(sessionStore.loadSession())
    }

    @Test
    fun aCommandDoesNotWakeACarThatIsAsleepInstallingSoftware() = runTest {
        val transport = FakeGrpcTransport()
        val sessionStore = InMemorySessionStore()
        sessionStore.saveSession(
            LucidSession(
                uid = "user-01",
                idToken = "jwt-token-live",
                refreshToken = "refresh-token-live",
                gigyaJwt = "gigya-token",
                expiryTimeSec = ((System.currentTimeMillis() / 1000L) + 3600L).toInt(),
                userEmail = "driver@lucidmotors.com",
                firstName = "Elena",
                lastName = "Vance",
                region = LucidRegion.US
            )
        )
        transport.vehiclesResponseBytes = LucidProtobufCodec.buildGetUserVehiclesResponseBytesForTest(
            vehicleId = "veh-gravity-777",
            vin = "50EA1GBA7RA000777",
            nickname = "Gravity Dream",
            modelCode = 2,
            powerCode = 8, // SLEEP_UPDATE
            lockCode = 2
        )
        val repo = LucidCloudVehicleRepository(transport, sessionStore)
        val updating = repo.fetchVehicles().first()
        assertEquals(PowerState.SLEEP_UPDATE, updating.powerState)

        transport.recordedCalls.clear()
        repo.setDoorLocks(updating, LockState.UNLOCKED)

        val methods = transport.recordedCalls.map { it.second }
        assertFalse(methods.any { it.endsWith("/WakeupVehicle") })
        assertTrue(methods.any { it.endsWith("/DoorLocksControl") })
    }

    @Test
    fun realAccountWithTheDemoAddress_isNotTheDemo_itsCommandsAreSent() = runTest {
        // Only the token this app gives its own demo session marks the demo. An account whose
        // e-mail happens to be the demo address is a real one: its car must get its commands.
        val transport = FakeGrpcTransport()
        val sessionStore = InMemorySessionStore()
        sessionStore.saveSession(
            LucidSession(
                uid = "user-01",
                idToken = "jwt-token-live",
                refreshToken = "refresh-token-live",
                gigyaJwt = "gigya-token",
                expiryTimeSec = ((System.currentTimeMillis() / 1000L) + 3600L).toInt(),
                userEmail = LucidCloudVehicleRepository.DEMO_REVIEWER_EMAIL.uppercase(),
                firstName = "Elena",
                lastName = "Vance",
                region = LucidRegion.US
            )
        )
        transport.vehiclesResponseBytes = LucidProtobufCodec.buildGetUserVehiclesResponseBytesForTest(
            vehicleId = "veh-gravity-777",
            vin = "50EA1GBA7RA000777",
            nickname = "Gravity Dream",
            modelCode = 2,
            powerCode = 9, // CLOUD_1 (awake)
            lockCode = 3
        )
        val repo = LucidCloudVehicleRepository(transport, sessionStore)

        assertFalse(repo.isDemoSession())
        val car = repo.fetchVehicles().first()
        assertEquals("veh-gravity-777", car.vehicleId)
        transport.recordedCalls.clear()
        repo.setDoorLocks(car, LockState.LOCKED)

        assertEquals(
            listOf("/mobilegateway.protos.VehicleStateService/DoorLocksControl"),
            transport.recordedCalls.map { it.second }
        )
        assertEquals("jwt-token-live", transport.recordedCalls.single().third)
    }

    @Test
    fun demoSignIn_isMarkedAsDemo_andSendsNothing() = runTest {
        val transport = FakeGrpcTransport()
        val repo = LucidCloudVehicleRepository(transport, InMemorySessionStore())
        assertFalse(repo.isDemoSession())

        val car = repo.login(
            LucidCloudVehicleRepository.DEMO_REVIEWER_EMAIL,
            LucidCloudVehicleRepository.DEMO_REVIEWER_PASSWORD,
            LucidRegion.US
        ).single()
        repo.setDoorLocks(car, LockState.UNLOCKED)

        assertTrue(repo.isDemoSession())
        assertTrue(transport.recordedCalls.isEmpty())

        repo.logout()
        assertFalse(repo.isDemoSession())
    }

    @Test
    fun isDemoSignIn_isTrueOnlyForWhatSignInTreatsAsTheDemo() = runTest {
        // A watch without a screen lock is signed in to the demo only. What this says is the demo
        // must send nothing, and everything else must be an ordinary sign-in.
        val transport = FakeGrpcTransport()
        val repo = LucidCloudVehicleRepository(transport, InMemorySessionStore())
        val email = LucidCloudVehicleRepository.DEMO_REVIEWER_EMAIL
        val password = LucidCloudVehicleRepository.DEMO_REVIEWER_PASSWORD

        assertTrue(repo.isDemoSignIn(email, password))
        assertTrue(repo.isDemoSignIn(" ${email.uppercase()} ", password))
        assertFalse(repo.isDemoSignIn(email, "$password "))
        assertFalse(repo.isDemoSignIn(email, password.lowercase()))
        assertFalse(repo.isDemoSignIn("owner@example.com", password))
        assertFalse(repo.isDemoSignIn(email, ""))

        repo.login(" ${email.uppercase()} ", password, LucidRegion.US)
        assertTrue(repo.isDemoSession())
        assertTrue(transport.recordedCalls.isEmpty())
        repo.logout()

        runCatching { repo.login(email, "$password ", LucidRegion.US) }
        assertFalse(repo.isDemoSession())
        assertEquals(1, transport.recordedCalls.size)
    }

    @Test
    fun carWithoutAnId_isSentNoCommandAndNoWakeUp() = runTest {
        val transport = FakeGrpcTransport()
        val sessionStore = InMemorySessionStore()
        sessionStore.saveSession(
            LucidSession(
                uid = "user-01",
                idToken = "jwt-token-live",
                refreshToken = "refresh-token-live",
                gigyaJwt = "gigya-token",
                expiryTimeSec = ((System.currentTimeMillis() / 1000L) + 3600L).toInt(),
                userEmail = "driver@lucidmotors.com",
                firstName = "Elena",
                lastName = "Vance",
                region = LucidRegion.US
            )
        )
        transport.vehiclesResponseBytes = LucidProtobufCodec.buildGetUserVehiclesResponseBytesForTest(
            vehicleId = "veh-gravity-777",
            vin = "50EA1GBA7RA000777",
            nickname = "Gravity Dream",
            modelCode = 2,
            powerCode = 1, // SLEEP: a command would send a wake-up first
            lockCode = 2
        )
        val repo = LucidCloudVehicleRepository(transport, sessionStore)
        val car = repo.fetchVehicles().first()
        transport.recordedCalls.clear()

        // The same car without its id (empty, or blank): a request for it would name no car.
        for (noId in listOf(car.copy(vehicleId = ""), car.copy(vehicleId = "  "))) {
            val commands = listOf<suspend () -> Unit>(
                { repo.setDoorLocks(noId, LockState.UNLOCKED) },
                { repo.setFrunkState(noId, DoorState.OPEN) },
                { repo.setRearTrunkState(noId, DoorState.OPEN) },
                { repo.setChargePortState(noId, DoorState.OPEN) },
                { repo.setAllWindows(noId, vent = true) },
                { repo.setCabinTemperature(noId, 21.5) },
                { repo.setDefrost(noId, DefrostState.ON) },
                { repo.setMaxAc(noId, true) },
                { repo.setSeatClimate(noId, SeatClimateMode.HIGH, null, null) },
                { repo.setSteeringWheelHeater(noId, SteeringWheelHeaterLevel.LEVEL_2) },
                { repo.setBatteryPreconditioning(noId, BatteryPreconStatus.ON) },
                { repo.setChargeLimit(noId, 80) },
                { repo.setAcCurrentLimit(noId, 32) },
                { repo.setChargingActive(noId, true) },
                { repo.flashLights(noId) },
                { repo.honkHorn(noId) },
                { repo.wakeVehicle(noId) }
            )
            for ((index, command) in commands.withIndex()) {
                try {
                    command()
                    throw AssertionError("command $index was not refused")
                } catch (refused: com.droid.lucidgravitywatch.network.LucidApiException) {
                    // Shown as "Vehicle not found".
                    assertEquals(com.droid.lucidgravitywatch.network.GrpcStatus.NOT_FOUND, refused.grpcStatus)
                }
            }
        }
        // Nothing went out: no command, and no wake-up ahead of one.
        assertTrue(transport.recordedCalls.isEmpty())

        // With its id, the same car is woken and sent the command.
        repo.setDoorLocks(car, LockState.LOCKED)
        assertEquals(
            listOf(
                "/mobilegateway.protos.VehicleStateService/WakeupVehicle",
                "/mobilegateway.protos.VehicleStateService/DoorLocksControl"
            ),
            transport.recordedCalls.map { it.second }
        )
    }

    @Test
    fun demoCar_reportsAnewAtEveryRead_soItNeverReadsAsACarThatStoppedReporting() = runTest {
        // The app holds the controls of a car whose newest report is more than a few seconds
        // old. The demo car kept the time of its last command for a report time.
        val repo = LucidCloudVehicleRepository(FakeGrpcTransport(), InMemorySessionStore())
        val car = repo.login(
            LucidCloudVehicleRepository.DEMO_REVIEWER_EMAIL,
            LucidCloudVehicleRepository.DEMO_REVIEWER_PASSWORD,
            LucidRegion.US
        ).single()

        val before = System.currentTimeMillis()
        val read = repo.fetchVehicleState(car)
        assertTrue(read.lastUpdatedMs >= before)
        val listed = repo.fetchVehicles().single()
        assertTrue(listed.lastUpdatedMs >= read.lastUpdatedMs)
        // What the demo car was told to do is kept.
        repo.setDoorLocks(listed, LockState.UNLOCKED)
        assertEquals(LockState.UNLOCKED, repo.fetchVehicleState(listed).lockState)
    }
}
