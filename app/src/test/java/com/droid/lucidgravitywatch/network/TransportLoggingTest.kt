package com.droid.lucidgravitywatch.network

import com.droid.lucidgravitywatch.model.LucidRegion
import com.droid.lucidgravitywatch.protocol.LucidProtobufCodec
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import com.droid.lucidgravitywatch.util.AppLog
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TransportLoggingTest {
    @Test
    fun debugLogContainsSizesAndStatusWithoutContent() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val transport = OkHttpLucidGrpcTransport(baseUrlOverride = server.url("/").toString())
            val reply = LucidProtobufCodec.encodeGrpcFrame("reply-data".toByteArray())
            server.enqueue(MockResponse().addHeader("grpc-status", "0").setHeader("content-type", "application/grpc")
                .setBody(Buffer().write(reply)))
            server.enqueue(MockResponse().addHeader("grpc-status", "0").setHeader("content-type", "application/grpc")
                .setHeader("grpc-status", "14").setHeader("grpc-message", "private-detail"))
            suspend fun call() = transport.unaryCall(
                LucidRegion.US, "/test/Read", "query-data".toByteArray(), "sample-bearer"
            )
            ShadowLog.clear()
            assertEquals("reply-data", call().decodeToString())
            val error = runCatching { call() }.exceptionOrNull()
            assertEquals(14, (error as LucidApiException).grpcStatus)
            val log = ShadowLog.getLogsForTag("LucidGrpc").joinToString("\n") { it.msg }
            assertTrue(log.contains("request=10B"))
            assertTrue(log.contains("response=10B"))
            assertTrue(log.contains("grpc-status=14"))
            for (value in listOf("query-data", "reply-data", "sample-bearer", "private-detail")) {
                assertFalse(log.contains(value))
                assertFalse(log.contains(value.toByteArray().toHexString(), ignoreCase = true))
            }
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun stateRead_isGivenToTheLogAsRoutine_andEveryOtherCallAsLinesOfItsOwn() = runBlocking {
        val server = MockWebServer()
        server.start()
        val lines = java.util.Collections.synchronizedList(mutableListOf<String>())
        val counted = java.util.Collections.synchronizedList(mutableListOf<String>())
        try {
            AppLog.sink = { level, tag, message -> lines += "$level/$tag: $message" }
            AppLog.routineSink = { what, value, unit -> counted += "$what|${value >= 0}|$unit" }
            val transport = OkHttpLucidGrpcTransport(baseUrlOverride = server.url("/").toString())
            fun ok() = MockResponse().addHeader("grpc-status", "0").setHeader("content-type", "application/grpc")
                .setBody(Buffer().write(LucidProtobufCodec.encodeGrpcFrame("x".toByteArray())))
            server.enqueue(ok())
            server.enqueue(ok())
            server.enqueue(ok().setHeader("grpc-status", "14"))

            transport.unaryCall(LucidRegion.US, "/mobilegateway.protos.VehicleStateService/GetVehicleState", ByteArray(3), "t")
            transport.unaryCall(LucidRegion.US, "/mobilegateway.protos.VehicleStateService/DoorLocksControl", ByteArray(3), "t")
            runCatching {
                transport.unaryCall(LucidRegion.US, "/mobilegateway.protos.VehicleStateService/GetVehicleState", ByteArray(3), "t")
            }

            // The read that went well: counted by its short name, with how long it took.
            assertEquals(listOf("← GetVehicleState OK|true|ms"), counted.toList())
            // The command, and the read that failed: written out.
            assertEquals(lines.toString(), 3, lines.size)
            assertTrue(lines[0], lines[0].startsWith("I/LucidGrpc: → /mobilegateway.protos.VehicleStateService/DoorLocksControl request=3B"))
            assertTrue(lines[1], lines[1].startsWith("I/LucidGrpc: ← /mobilegateway.protos.VehicleStateService/DoorLocksControl OK ("))
            assertTrue(lines[2], lines[2].startsWith("W/LucidGrpc: ← /mobilegateway.protos.VehicleStateService/GetVehicleState grpc-status=14 ("))
        } finally {
            AppLog.sink = null
            server.shutdown()
        }
    }

    @Test
    fun readGivenUpByTheApp_isNotLoggedAsAFailureOfTheNetwork() {
        // Seen in a log from a watch: "network failure after 69ms: IOException" each time a
        // command overtook the read that was under way. Nothing had failed.
        val server = MockWebServer()
        server.start()
        val lines = java.util.Collections.synchronizedList(mutableListOf<String>())
        try {
            AppLog.sink = { level, tag, message -> lines += "$level/$tag: $message" }
            server.enqueue(MockResponse().setSocketPolicy(okhttp3.mockwebserver.SocketPolicy.NO_RESPONSE))
            val transport = OkHttpLucidGrpcTransport(baseUrlOverride = server.url("/").toString())
            runBlocking {
                val pending = async(kotlinx.coroutines.Dispatchers.Default) {
                    transport.unaryCall(LucidRegion.US, "/mobilegateway.protos.VehicleStateService/GetVehicleState", ByteArray(0), "t")
                }
                assertTrue(server.takeRequest(10, java.util.concurrent.TimeUnit.SECONDS) != null)
                pending.cancelAndJoin()
            }
            // The line is written from OkHttp's thread a moment after the call was cancelled.
            val deadline = System.currentTimeMillis() + 10_000
            while (lines.none { "✕" in it } && System.currentTimeMillis() < deadline) Thread.sleep(20)

            val ended = lines.filter { "✕" in it }
            assertEquals(lines.toString(), 1, ended.size)
            assertTrue(ended[0], ended[0].startsWith("I/LucidGrpc: ✕ /mobilegateway.protos.VehicleStateService/GetVehicleState given up by the app after "))
            assertTrue(lines.toString(), lines.none { "network failure" in it })
        } finally {
            AppLog.sink = null
            server.shutdown()
        }
    }
}
