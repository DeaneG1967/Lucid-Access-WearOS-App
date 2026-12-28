package com.droid.lucidgravitywatch.network

import com.droid.lucidgravitywatch.model.LockState
import com.droid.lucidgravitywatch.model.LucidRegion
import com.droid.lucidgravitywatch.protocol.LucidProtobufCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class OkHttpLucidGrpcTransportTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun unaryCall_sendsGrpcFramedProtobufWithoutContentLengthHeaderAndParsesResponse() = runTest {
        val expectedReplyProto = LucidProtobufCodec.encodeWakeupVehicleRequest("veh-ack-01")
        val framedReply = LucidProtobufCodec.encodeGrpcFrame(expectedReplyProto)

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("content-type", "application/grpc")
                .addHeader("grpc-status", "0")
                .setBody(Buffer().write(framedReply))
        )

        val transport = OkHttpLucidGrpcTransport(
            baseUrlOverride = server.url("/").toString()
        )
        val reqProto = LucidProtobufCodec.encodeDoorLocksControlRequest(
            vehicleId = "veh-gravity-01",
            lockState = LockState.LOCKED
        )

        val actualReply = transport.unaryCall(
            region = LucidRegion.US,
            serviceMethod = "/mobilegateway.protos.VehicleStateService/DoorLocksControl",
            requestProtobuf = reqProto,
            bearerToken = "live-jwt-token-123"
        )

        assertArrayEquals(expectedReplyProto, actualReply)

        val recorded = server.takeRequest()
        assertEquals("/mobilegateway.protos.VehicleStateService/DoorLocksControl", recorded.path)
        assertEquals("Bearer live-jwt-token-123", recorded.getHeader("authorization"))
        assertEquals("application/grpc", recorded.getHeader("content-type"))
        assertEquals("trailers", recorded.getHeader("te"))
        assertNull(recorded.getHeader("Content-Length"))
        assertNull(recorded.getHeader("Accept-Encoding"))

        val sentBytes = recorded.body.readByteArray()
        val unwrappedReq = LucidProtobufCodec.decodeGrpcFrame(sentBytes)
        assertArrayEquals(reqProto, unwrappedReq)
    }

    @Test(expected = LucidApiException::class)
    fun unaryCall_nonZeroGrpcStatus_throwsLucidApiException() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("content-type", "application/grpc+proto")
                .addHeader("grpc-status", "16")
                .addHeader("grpc-message", "UNAUTHENTICATED%3A%20Invalid%20token")
                .setBody(Buffer().write(LucidProtobufCodec.encodeGrpcFrame(ByteArray(0))))
        )

        val transport = OkHttpLucidGrpcTransport(
            baseUrlOverride = server.url("/").toString()
        )
        transport.unaryCall(
            region = LucidRegion.US,
            serviceMethod = "/mobilegateway.protos.LoginSession/GetUserVehicles",
            requestProtobuf = ByteArray(0),
            bearerToken = "expired-token"
        )
    }

    private suspend fun callExpectingFailure(response: MockResponse): LucidApiException {
        server.enqueue(response)
        val transport = OkHttpLucidGrpcTransport(baseUrlOverride = server.url("/").toString())
        try {
            transport.unaryCall(
                region = LucidRegion.US,
                serviceMethod = "/mobilegateway.protos.LoginSession/GetUserVehicles",
                requestProtobuf = ByteArray(0),
                bearerToken = "token"
            )
        } catch (err: LucidApiException) {
            return err
        }
        throw AssertionError("expected LucidApiException")
    }

    @Test
    fun httpErrors_areReportedWithTheMatchingGrpcStatus_notTheHttpNumber() = runTest {
        val expected = mapOf(
            401 to GrpcStatus.UNAUTHENTICATED,
            403 to GrpcStatus.PERMISSION_DENIED,
            404 to GrpcStatus.UNIMPLEMENTED,
            429 to GrpcStatus.RESOURCE_EXHAUSTED,
            500 to GrpcStatus.UNKNOWN,
            502 to GrpcStatus.UNAVAILABLE,
            503 to GrpcStatus.UNAVAILABLE,
            504 to GrpcStatus.UNAVAILABLE
        )
        for ((http, grpc) in expected) {
            val err = callExpectingFailure(MockResponse().setResponseCode(http))
            assertEquals("HTTP $http", grpc, err.grpcStatus)
            assertEquals(http, err.httpStatus)
        }
    }

    @Test
    fun httpError_carryingAGrpcStatus_reportsThatStatus() = runTest {
        val err = callExpectingFailure(
            MockResponse().setResponseCode(500).addHeader("grpc-status", "8")
        )
        assertEquals(GrpcStatus.RESOURCE_EXHAUSTED, err.grpcStatus)
        assertEquals(500, err.httpStatus)
    }

    @Test
    fun grpcError_keepsItsStatus_andHasNoHttpStatus() = runTest {
        val err = callExpectingFailure(
            MockResponse()
                .setResponseCode(200)
                .addHeader("content-type", "application/grpc")
                .addHeader("grpc-status", "16")
        )
        assertEquals(GrpcStatus.UNAUTHENTICATED, err.grpcStatus)
        assertNull(err.httpStatus)
    }

    @Test
    fun responseCutShort_isAnError_notAPartialResult() = runTest {
        val message = LucidProtobufCodec.encodeWakeupVehicleRequest("veh-gravity-01")
        val frame = LucidProtobufCodec.encodeGrpcFrame(message)
        val err = callExpectingFailure(
            MockResponse()
                .setResponseCode(200)
                .addHeader("content-type", "application/grpc")
                .addHeader("grpc-status", "0")
                .setBody(Buffer().write(frame, 0, frame.size - 3))
        )
        assertEquals(GrpcStatus.INTERNAL, err.grpcStatus)
    }

    @Test
    fun answerFromSomethingOtherThanLucid_isReportedAsUnavailable() = runTest {
        // A Wi-Fi sign-in page answers 200 with HTML.
        val err = callExpectingFailure(
            MockResponse()
                .setResponseCode(200)
                .addHeader("content-type", "text/html")
                .setBody("<html>Sign in to Wi-Fi</html>")
        )
        assertEquals(GrpcStatus.UNAVAILABLE, err.grpcStatus)
    }

    @Test
    fun cancellingTheCaller_abortsTheRequest() {
        // The server takes the request and never answers.
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val canceled = CountDownLatch(1)
        val client = OkHttpLucidGrpcTransport.defaultOkHttpClient().newBuilder()
            .eventListener(object : EventListener() {
                override fun canceled(call: Call) {
                    canceled.countDown()
                }
            })
            .build()
        val transport = OkHttpLucidGrpcTransport(client, baseUrlOverride = server.url("/").toString())

        runBlocking {
            val pending = async(Dispatchers.Default) {
                transport.unaryCall(
                    region = LucidRegion.US,
                    serviceMethod = "/mobilegateway.protos.VehicleStateService/GetVehicleState",
                    requestProtobuf = ByteArray(0),
                    bearerToken = "token"
                )
            }
            assertTrue("request never reached the server", server.takeRequest(10, TimeUnit.SECONDS) != null)
            pending.cancelAndJoin()
        }

        assertTrue("the HTTP call was left running", canceled.await(10, TimeUnit.SECONDS))
    }

    @Test
    fun defaultClient_givesUpWithinHalfAMinute() {
        val client = OkHttpLucidGrpcTransport.defaultOkHttpClient()
        assertEquals(10_000, client.connectTimeoutMillis)
        assertEquals(15_000, client.readTimeoutMillis)
        assertEquals(25_000, client.callTimeoutMillis)
    }


    @Test
    fun answerWithNoMessageAndNoStatus_isAnError_notAnEmptySuccess() = runTest {
        // Taken as a success, this would report a command as accepted, or an account as empty.
        val err = callExpectingFailure(
            MockResponse()
                .setResponseCode(200)
                .addHeader("content-type", "application/grpc")
        )
        assertEquals(GrpcStatus.INTERNAL, err.grpcStatus)
    }

    @Test
    fun redirect_isAnError_andTheRequestIsNotSentAgain() = runTest {
        // Followed, the request (a sign-in carries the password) would go to the new address.
        server.enqueue(
            MockResponse()
                .setResponseCode(307)
                .addHeader("Location", server.url("/elsewhere").toString())
        )
        // What the new address would answer, if it were asked.
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("content-type", "application/grpc")
                .addHeader("grpc-status", "0")
                .setBody(Buffer().write(LucidProtobufCodec.encodeGrpcFrame(ByteArray(0))))
        )
        val transport = OkHttpLucidGrpcTransport(baseUrlOverride = server.url("/").toString())
        try {
            transport.unaryCall(
                region = LucidRegion.US,
                serviceMethod = "/mobilegateway.protos.LoginSession/Login",
                requestProtobuf = ByteArray(0),
                bearerToken = null
            )
            throw AssertionError("expected LucidApiException")
        } catch (err: LucidApiException) {
            assertEquals(307, err.httpStatus)
        }
        assertEquals(1, server.requestCount)
    }
}
