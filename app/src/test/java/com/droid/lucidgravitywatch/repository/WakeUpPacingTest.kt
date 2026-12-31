package com.droid.lucidgravitywatch.repository

import com.droid.lucidgravitywatch.model.GravityVehicleSnapshot
import com.droid.lucidgravitywatch.model.LockState
import com.droid.lucidgravitywatch.model.LucidRegion
import com.droid.lucidgravitywatch.model.LucidSession
import com.droid.lucidgravitywatch.model.PowerState
import com.droid.lucidgravitywatch.network.LucidApiException
import com.droid.lucidgravitywatch.network.LucidGrpcTransport
import com.droid.lucidgravitywatch.network.MAX_RETRY_AFTER_MS
import com.droid.lucidgravitywatch.protocol.LucidProtobufCodec
import com.droid.lucidgravitywatch.storage.InMemorySessionStore
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * The pace of wake-ups is kept by the repository, which the app's screen, the tile and the
 * complication share and which outlives the screen: closing the app and opening it again does not
 * start the count anew.
 */
class WakeUpPacingTest {

    private class Transport : LucidGrpcTransport {
        val methods = mutableListOf<String>()
        var vehiclesResponseBytes: ByteArray = ByteArray(0)
        /** Thrown by the next WakeupVehicle call, then cleared. */
        var nextWakeError: Throwable? = null
        /** Thrown by the next GetUserVehicles call, then cleared. */
        var nextListError: Throwable? = null

        val wakeUps: Int
            get() = methods.count { it.endsWith("/WakeupVehicle") }

        override suspend fun unaryCall(
            region: LucidRegion,
            serviceMethod: String,
            requestProtobuf: ByteArray,
            bearerToken: String?,
            extraHeaders: Map<String, String>
        ): ByteArray {
            methods += serviceMethod
            if (serviceMethod.endsWith("/WakeupVehicle")) {
                nextWakeError?.let {
                    nextWakeError = null
                    throw it
                }
            }
            if (serviceMethod.endsWith("/GetUserVehicles")) {
                nextListError?.let {
                    nextListError = null
                    throw it
                }
            }
            return if (serviceMethod.endsWith("/GetUserVehicles")) vehiclesResponseBytes else ByteArray(0)
        }
    }

    private var nowMs = 1_000_000L
    private val transport = Transport()
    private val repo: LucidCloudVehicleRepository
    private val car: GravityVehicleSnapshot

    init {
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
            powerCode = 1, // SLEEP
            lockCode = 2
        )
        repo = LucidCloudVehicleRepository(transport, sessionStore, elapsedRealtimeMs = { nowMs })
        car = kotlinx.coroutines.runBlocking { repo.fetchVehicles().first() }
        assertEquals(PowerState.SLEEP, car.powerState)
    }

    private suspend fun heldBack(vehicle: GravityVehicleSnapshot = car): WakeHeldBackException {
        try {
            repo.wakeVehicle(vehicle)
        } catch (held: WakeHeldBackException) {
            return held
        }
        fail("the wake-up was sent")
        throw AssertionError()
    }

    @Test
    fun wakeUpRefusedForRateLimit_noneIsSentForAMinute_whoeverAsks() = runTest {
        transport.nextWakeError = LucidApiException(8, "RESOURCE_EXHAUSTED")
        try {
            repo.wakeVehicle(car)
            fail("the refusal was swallowed")
        } catch (refused: LucidApiException) {
            assertEquals(8, refused.grpcStatus)
        }
        assertEquals(1, transport.wakeUps)

        // 20 seconds later (the app closed and opened again, a tap, another car of the account):
        // nothing goes to Lucid, and the caller is told how long is left.
        nowMs += 20_000L
        val held = heldBack()
        assertTrue(held.refusedByLucid)
        assertEquals(40_000L, held.waitMs)
        assertTrue(heldBack(car.copy(vehicleId = "veh-air-001")).refusedByLucid)
        assertEquals(1, transport.wakeUps)

        // A command to the sleeping car goes out, without the wake-up it would have taken with it.
        repo.setDoorLocks(car, LockState.LOCKED)
        assertEquals(1, transport.wakeUps)
        assertTrue(transport.methods.last().endsWith("/DoorLocksControl"))

        // The minute over, wake-ups are sent again.
        nowMs += 40_000L
        repo.wakeVehicle(car)
        assertEquals(2, transport.wakeUps)
    }

    @Test
    fun wakeUpRefusedWithAWaitAskedFor_isHeldBackThatLong_butNeverPastFiveMinutes() = runTest {
        suspend fun refused(retryAfterMs: Long) {
            transport.nextWakeError = LucidApiException(8, "RESOURCE_EXHAUSTED", retryAfterMs = retryAfterMs)
            try {
                repo.wakeVehicle(car)
                fail("the refusal was swallowed")
            } catch (err: LucidApiException) {
                assertEquals(8, err.grpcStatus)
            }
        }

        // Lucid asks for two and a half minutes: the app's own minute is not enough.
        refused(150_000L)
        nowMs += 100_000L
        assertEquals(50_000L, heldBack().waitMs)
        nowMs += 50_000L

        // A shorter wait than the app's own does not shorten it.
        refused(5_000L)
        nowMs += 30_000L
        assertEquals(30_000L, heldBack().waitMs)
        nowMs += 30_000L

        // An hour is believed for five minutes: after that the wearer can try the car again.
        refused(3_600_000L)
        assertEquals(MAX_RETRY_AFTER_MS, heldBack().waitMs)
        nowMs += MAX_RETRY_AFTER_MS
        repo.wakeVehicle(car)
        assertEquals(4, transport.wakeUps)
    }

    @Test
    fun readRefusedWithAWaitAskedFor_noReadIsSentUntilItIsOver() = runTest {
        transport.nextListError = LucidApiException(8, "RESOURCE_EXHAUSTED", retryAfterMs = 90_000L)
        try {
            repo.fetchVehicles()
            fail("the refusal was swallowed")
        } catch (err: LucidApiException) {
            assertEquals(8, err.grpcStatus)
        }
        val sent = transport.methods.size

        // The app's own pause is 15 seconds. A minute later nothing is sent yet, and the caller
        // is told how long is left.
        nowMs += 60_000L
        try {
            repo.fetchVehicles()
            fail("a read went out during the wait")
        } catch (held: LucidApiException) {
            assertEquals(8, held.grpcStatus)
            assertEquals(30_000L, held.retryAfterMs)
        }
        assertEquals(sent, transport.methods.size)

        nowMs += 30_000L
        repo.fetchVehicles()
        assertEquals(sent + 1, transport.methods.size)
    }

    @Test
    fun wakeUpAcceptedAMomentAgo_isNotSentToThatCarAgainForHalfAMinute() = runTest {
        repo.wakeVehicle(car)
        assertEquals(1, transport.wakeUps)

        nowMs += 10_000L
        val held = heldBack()
        assertFalse(held.refusedByLucid)
        assertEquals(20_000L, held.waitMs)
        // A command's own wake-up is left out too: the first one is on its way.
        repo.setDoorLocks(car, LockState.LOCKED)
        assertEquals(1, transport.wakeUps)
        assertTrue(transport.methods.last().endsWith("/DoorLocksControl"))
        // Another car of the account has had none, and gets its own.
        repo.wakeVehicle(car.copy(vehicleId = "veh-air-001"))
        assertEquals(2, transport.wakeUps)

        nowMs += 20_000L
        repo.wakeVehicle(car)
        assertEquals(3, transport.wakeUps)
    }

    @Test
    fun wakeUpThatFailed_isNotWaitedFor_theNextOneGoesOut() = runTest {
        // Nothing was accepted, so there is no wake-up on its way to the car. How soon to ask
        // again after a failure is the screen's to decide (it knows how many failed in a row).
        transport.nextWakeError = java.io.IOException("connection reset")
        try {
            repo.wakeVehicle(car)
            fail("the failure was swallowed")
        } catch (_: java.io.IOException) {
        }
        nowMs += 5_000L
        repo.wakeVehicle(car)
        assertEquals(2, transport.wakeUps)
    }

    @Test
    fun commandToASleepingCar_takesOneWakeUpWithIt_notOnePerRequest() = runTest {
        // Seats and steering wheel are two requests a moment apart; each used to wake the car.
        repo.setDoorLocks(car, LockState.UNLOCKED)
        nowMs += 1_000L
        repo.setDoorLocks(car, LockState.LOCKED)
        assertEquals(
            listOf("WakeupVehicle", "DoorLocksControl", "DoorLocksControl"),
            transport.methods.drop(1).map { it.substringAfterLast('/') }
        )
    }
}
