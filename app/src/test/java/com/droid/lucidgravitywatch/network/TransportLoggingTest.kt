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
}
