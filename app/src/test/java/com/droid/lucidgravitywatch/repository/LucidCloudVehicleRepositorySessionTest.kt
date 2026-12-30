package com.droid.lucidgravitywatch.repository

import com.droid.lucidgravitywatch.model.LucidRegion
import com.droid.lucidgravitywatch.model.LucidSession
import com.droid.lucidgravitywatch.network.GRPC_UNAUTHENTICATED
import com.droid.lucidgravitywatch.network.LucidApiException
import com.droid.lucidgravitywatch.network.LucidGrpcTransport
import com.droid.lucidgravitywatch.network.LucidSessionExpiredException
import com.droid.lucidgravitywatch.network.OkHttpLucidGrpcTransport
import com.droid.lucidgravitywatch.protocol.LucidProtobufCodec
import com.droid.lucidgravitywatch.storage.InMemorySessionStore
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Sign-in session handling: token refresh, rejected sessions and sign-out. */
class LucidCloudVehicleRepositorySessionTest {

    private data class Call(val method: String, val bearerToken: String?, val payload: ByteArray)

    private class ScriptedTransport : LucidGrpcTransport {
        val calls = mutableListOf<Call>()
        /** Answers each call; the default accepts everything with an empty response. */
        var handler: (Call) -> ByteArray = { ByteArray(0) }

        override suspend fun unaryCall(
            region: LucidRegion,
            serviceMethod: String,
            requestProtobuf: ByteArray,
            bearerToken: String?,
            extraHeaders: Map<String, String>
        ): ByteArray {
            val call = Call(serviceMethod, bearerToken, requestProtobuf)
            calls += call
            return handler(call)
        }

        fun methods(): List<String> = calls.map { it.method.substringAfterLast('/') }
    }

    private fun nowSec(): Int = (System.currentTimeMillis() / 1000L).toInt()

    private fun session(
        idToken: String = "id-token-1",
        refreshToken: String = "refresh-token-1",
        expiresInSec: Int = 3600
    ) = LucidSession(
        uid = "user-01",
        idToken = idToken,
        refreshToken = refreshToken,
        gigyaJwt = "gigya-token",
        expiryTimeSec = nowSec() + expiresInSec,
        userEmail = "driver@lucidmotors.com",
        firstName = "Elena",
        lastName = "Vance",
        region = LucidRegion.US
    )

    /** GetNewJWTTokenResponse { SessionInfo session_info = 1 { id_token = 1; expiry_time_sec = 2; } }. */
    private fun newTokenResponse(idToken: String, expiresInSec: Int = 3600): ByteArray {
        val sessionInfo = LucidProtobufCodec.ProtoWriter().apply {
            writeStringField(1, idToken)
            writeIntField(2, nowSec() + expiresInSec)
        }.toByteArray()
        return LucidProtobufCodec.ProtoWriter().apply { writeBytesField(1, sessionInfo) }.toByteArray()
    }

    private fun unauthenticated() = LucidApiException(GRPC_UNAUTHENTICATED, "token rejected")

    @Test
    fun expiredIdToken_isRefreshedBeforeTheCall_andTheNewTokenIsSavedAndUsed() = runTest {
        val store = InMemorySessionStore().apply { saveSession(session(expiresInSec = -10)) }
        val transport = ScriptedTransport().apply {
            handler = { call ->
                if (call.method == LucidCloudVehicleRepository.METHOD_GET_NEW_JWT_TOKEN) {
                    newTokenResponse("id-token-2")
                } else {
                    ByteArray(0)
                }
            }
        }

        LucidCloudVehicleRepository(transport, store).fetchVehicles()

        assertEquals(listOf("GetNewJWTToken", "GetUserVehicles"), transport.methods())
        assertEquals("id-token-2", transport.calls[1].bearerToken)
        assertEquals("id-token-2", store.loadSession()?.idToken)
        assertEquals("refresh-token-1", store.loadSession()?.refreshToken)
    }

    @Test
    fun validIdToken_isNotRefreshed() = runTest {
        val store = InMemorySessionStore().apply { saveSession(session()) }
        val transport = ScriptedTransport()

        LucidCloudVehicleRepository(transport, store).fetchVehicles()

        assertEquals(listOf("GetUserVehicles"), transport.methods())
    }

    @Test
    fun rejectedIdToken_isRefreshedAndTheCallIsRepeatedOnce() = runTest {
        val store = InMemorySessionStore().apply { saveSession(session()) }
        val transport = ScriptedTransport().apply {
            handler = { call ->
                when {
                    call.method == LucidCloudVehicleRepository.METHOD_GET_NEW_JWT_TOKEN -> newTokenResponse("id-token-2")
                    call.bearerToken == "id-token-1" -> throw unauthenticated()
                    else -> ByteArray(0)
                }
            }
        }

        LucidCloudVehicleRepository(transport, store).fetchVehicles()

        assertEquals(listOf("GetUserVehicles", "GetNewJWTToken", "GetUserVehicles"), transport.methods())
        assertEquals("id-token-2", transport.calls.last().bearerToken)
        assertEquals("id-token-2", store.loadSession()?.idToken)
    }

    @Test
    fun sessionRejectedAgainAfterRefresh_isReportedAsExpired() = runTest {
        val store = InMemorySessionStore().apply { saveSession(session()) }
        val transport = ScriptedTransport().apply {
            handler = { call ->
                if (call.method == LucidCloudVehicleRepository.METHOD_GET_NEW_JWT_TOKEN) {
                    newTokenResponse("id-token-2")
                } else {
                    throw unauthenticated()
                }
            }
        }

        try {
            LucidCloudVehicleRepository(transport, store).fetchVehicles()
            fail("expected LucidSessionExpiredException")
        } catch (err: LucidSessionExpiredException) {
            // Two attempts, no endless retrying.
            assertEquals(listOf("GetUserVehicles", "GetNewJWTToken", "GetUserVehicles"), transport.methods())
        }
    }

    @Test
    fun refreshReplyWithoutAToken_isABadReply_notAnExpiredSession() = runTest {
        val store = InMemorySessionStore().apply { saveSession(session(expiresInSec = -10)) }
        // Accepted, but empty: no session_info at all, then one without an ID token.
        val emptyInfo = LucidProtobufCodec.ProtoWriter().apply { writeBytesField(1, ByteArray(0)) }.toByteArray()
        for (reply in listOf(ByteArray(0), emptyInfo)) {
            val transport = ScriptedTransport().apply { handler = { reply } }
            try {
                LucidCloudVehicleRepository(transport, store).fetchVehicles()
                fail("expected LucidApiException")
            } catch (err: LucidSessionExpiredException) {
                fail("a reply without a token says nothing about the sign-in")
            } catch (err: LucidApiException) {
                assertEquals(listOf("GetNewJWTToken"), transport.methods())
            }
            assertEquals("id-token-1", store.loadSession()?.idToken)
        }
    }

    @Test
    fun rejectedRefreshToken_isReportedAsExpired() = runTest {
        val store = InMemorySessionStore().apply { saveSession(session(expiresInSec = -10)) }
        val transport = ScriptedTransport().apply { handler = { throw unauthenticated() } }

        try {
            LucidCloudVehicleRepository(transport, store).fetchVehicles()
            fail("expected LucidSessionExpiredException")
        } catch (err: LucidSessionExpiredException) {
            assertEquals(listOf("GetNewJWTToken"), transport.methods())
        }
    }

    @Test
    fun otherErrors_areNotTreatedAsAnExpiredSession_andAreNotRetried() = runTest {
        val store = InMemorySessionStore().apply { saveSession(session()) }
        val transport = ScriptedTransport().apply { handler = { throw LucidApiException(14, "unavailable") } }

        try {
            LucidCloudVehicleRepository(transport, store).fetchVehicles()
            fail("expected LucidApiException")
        } catch (err: LucidApiException) {
            assertTrue(err !is LucidSessionExpiredException)
            assertEquals(14, err.grpcStatus)
            assertEquals(listOf("GetUserVehicles"), transport.methods())
        }
    }

    @Test
    fun noSession_isReportedAsExpired_withoutContactingLucid() = runTest {
        val transport = ScriptedTransport()

        try {
            LucidCloudVehicleRepository(transport, InMemorySessionStore()).fetchVehicles()
            fail("expected LucidSessionExpiredException")
        } catch (err: LucidSessionExpiredException) {
            assertTrue(transport.calls.isEmpty())
        }
    }

    @Test
    fun signingOutDuringARefresh_doesNotBringTheSessionBack() = runTest {
        val store = InMemorySessionStore().apply { saveSession(session(expiresInSec = -10)) }
        val transport = ScriptedTransport()
        val repo = LucidCloudVehicleRepository(transport, store)
        transport.handler = { call ->
            if (call.method == LucidCloudVehicleRepository.METHOD_GET_NEW_JWT_TOKEN) {
                // The user signs out while the refresh request is in flight.
                repo.logout()
                newTokenResponse("id-token-2")
            } else {
                ByteArray(0)
            }
        }

        try {
            repo.fetchVehicles()
            fail("expected LucidSessionExpiredException")
        } catch (err: LucidSessionExpiredException) {
            assertNull(store.loadSession())
            assertEquals(listOf("GetNewJWTToken"), transport.methods())
        }
    }

    @Test
    fun revokeSession_tellsLucidToEndTheSession() = runTest {
        val store = InMemorySessionStore()
        val signedIn = session()
        store.saveSession(signedIn)
        val transport = ScriptedTransport()
        val repo = LucidCloudVehicleRepository(transport, store)

        repo.logout()
        assertNull(store.loadSession())
        repo.revokeSession(signedIn)

        assertEquals(listOf("Logout"), transport.methods())
        val call = transport.calls.single()
        assertEquals(LucidCloudVehicleRepository.METHOD_LOGOUT, call.method)
        assertEquals("id-token-1", call.bearerToken)
        // LogoutRequest.notification_device_token (field 1) = the device id used at sign-in
        assertEquals(store.getDeviceId(), LucidProtobufCodec.parseRawFields(call.payload).getString(1))
        // Ending the session never re-creates it locally.
        assertNull(store.loadSession())
    }

    @Test
    fun revokeSession_sendsNothingForTheDemoAccount() = runTest {
        val store = InMemorySessionStore()
        val transport = ScriptedTransport()
        val repo = LucidCloudVehicleRepository(transport, store)
        repo.login(
            LucidCloudVehicleRepository.DEMO_REVIEWER_EMAIL,
            LucidCloudVehicleRepository.DEMO_REVIEWER_PASSWORD,
            LucidRegion.US
        )
        val demo = store.loadSession()!!

        repo.logout()
        repo.revokeSession(demo)

        assertTrue(transport.calls.isEmpty())
    }

    @Test
    fun http401FromLucid_refreshesTheTokenAndRepeatsTheCall() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            fun grpcOk(message: ByteArray) = MockResponse()
                .setResponseCode(200)
                .addHeader("content-type", "application/grpc")
                .addHeader("grpc-status", "0")
                .setBody(Buffer().write(LucidProtobufCodec.encodeGrpcFrame(message)))
            // The gateway rejects the token at the HTTP level, before the gRPC service sees it.
            server.enqueue(MockResponse().setResponseCode(401))
            server.enqueue(grpcOk(newTokenResponse("id-token-2")))
            server.enqueue(
                grpcOk(
                    LucidProtobufCodec.buildGetUserVehiclesResponseBytesForTest(
                        vehicleId = "veh-gravity-777",
                        vin = "50EA1GBA7RA000777",
                        nickname = "Gravity Dream",
                        modelCode = 2,
                        powerCode = 2,
                        lockCode = 2
                    )
                )
            )
            val store = InMemorySessionStore().apply { saveSession(session()) }
            val transport = OkHttpLucidGrpcTransport(baseUrlOverride = server.url("/").toString())

            val vehicles = LucidCloudVehicleRepository(transport, store).fetchVehicles()

            assertEquals("veh-gravity-777", vehicles.single().vehicleId)
            assertEquals("Bearer id-token-1", server.takeRequest().getHeader("authorization"))
            assertEquals(LucidCloudVehicleRepository.METHOD_GET_NEW_JWT_TOKEN, server.takeRequest().path)
            assertEquals("Bearer id-token-2", server.takeRequest().getHeader("authorization"))
            assertEquals("id-token-2", store.loadSession()?.idToken)
        } finally {
            server.shutdown()
        }
    }


    @Test
    fun refreshWhoseCallerGaveUp_isStillSaved_andNotAskedForTwice() = runTest {
        val store = InMemorySessionStore().apply { saveSession(session(expiresInSec = -10)) }
        val asked = kotlinx.coroutines.CompletableDeferred<Unit>()
        val answer = kotlinx.coroutines.CompletableDeferred<Unit>()
        val refreshes = java.util.concurrent.atomic.AtomicInteger()
        val transport = object : LucidGrpcTransport {
            override suspend fun unaryCall(
                region: LucidRegion,
                serviceMethod: String,
                requestProtobuf: ByteArray,
                bearerToken: String?,
                extraHeaders: Map<String, String>
            ): ByteArray {
                if (serviceMethod != LucidCloudVehicleRepository.METHOD_GET_NEW_JWT_TOKEN) return ByteArray(0)
                refreshes.incrementAndGet()
                asked.complete(Unit)
                answer.await()
                return newTokenResponse("id-token-2")
            }
        }
        val repo = LucidCloudVehicleRepository(transport, store)

        // The tile asks with an expired token and runs out of time just before Lucid answers.
        val tile = backgroundScope.launch { repo.fetchVehicles() }
        asked.await()
        tile.cancel()
        tile.join()
        answer.complete(Unit)

        // The answer is saved all the same, and the next caller does not ask for tokens again
        // with a refresh token Lucid may have retired.
        repo.fetchVehicles()
        assertEquals("id-token-2", store.loadSession()?.idToken)
        assertEquals(1, refreshes.get())
    }

    @Test
    fun signInThatCannotReadTheCars_leavesNoSessionBehind() = runTest {
        val store = InMemorySessionStore()
        val sessionInfo = LucidProtobufCodec.ProtoWriter().apply {
            writeStringField(1, "id-token-1")
            writeIntField(2, nowSec() + 3600)
        }.toByteArray()
        val loginWithoutCars = LucidProtobufCodec.ProtoWriter().apply {
            writeStringField(1, "user-01")
            writeBytesField(2, sessionInfo)
        }.toByteArray()
        val transport = ScriptedTransport().apply {
            handler = { call ->
                when (call.method) {
                    LucidCloudVehicleRepository.METHOD_LOGIN -> loginWithoutCars
                    else -> {
                        assertNull(store.loadSession())
                        throw LucidApiException(14, "unavailable")
                    }
                }
            }
        }
        val repo = LucidCloudVehicleRepository(transport, store)

        try {
            repo.login("driver@lucidmotors.com", "password", LucidRegion.US)
            fail("expected the sign-in to fail")
        } catch (err: LucidApiException) {
            assertEquals(14, err.grpcStatus)
        }
        // The screen says the sign-in failed, so the watch must not be signed in at next start.
        assertNull(store.loadSession())
        // A successful but late list reply must not undo a sign-out.
        transport.handler = { call ->
            if (call.method == LucidCloudVehicleRepository.METHOD_LOGIN) loginWithoutCars
            else {
                repo.logout()
                ByteArray(0)
            }
        }
        val late = runCatching { repo.login("test@example.com", "fake", LucidRegion.US) }
        assertTrue(late.exceptionOrNull() is kotlinx.coroutines.CancellationException)
        assertNull(store.loadSession())
    }

    @Test
    fun foregroundAndBackgroundShareTheReadCooldown() = runTest {
        val store = InMemorySessionStore().apply { saveSession(session()) }
        var now = 0L
        val transport = ScriptedTransport().apply { handler = { throw LucidApiException(8, "limited") } }
        val repository = LucidCloudVehicleRepository(transport, store, elapsedRealtimeMs = { now })
        suspend fun read() {
            try {
                repository.fetchVehicles()
                fail("expected rate limit")
            } catch (err: LucidApiException) {
                assertEquals(8, err.grpcStatus)
            }
        }
        read()
        now = 14_999L
        read()
        assertEquals(1, transport.methods().size)
        now++
        read()
        assertEquals(2, transport.methods().size)
    }

    @Test
    fun clockAheadDoesNotRefreshOnEveryRead() = runTest {
        val store = InMemorySessionStore().apply { saveSession(session(expiresInSec = -10)) }
        val transport = ScriptedTransport().apply {
            handler = { call ->
                if (call.method == LucidCloudVehicleRepository.METHOD_GET_NEW_JWT_TOKEN) {
                    newTokenResponse("id-token-2", expiresInSec = -10)
                } else {
                    ByteArray(0)
                }
            }
        }

        var elapsed = 0L
        val repo = LucidCloudVehicleRepository(transport, store, elapsedRealtimeMs = { elapsed })
        repeat(3) { repo.fetchVehicles() }
        assertEquals(1, transport.methods().count { it == "GetNewJWTToken" })
        elapsed += 300_001L
        repo.fetchVehicles()
        assertEquals(2, transport.methods().count { it == "GetNewJWTToken" })
    }
}
