package com.droid.lucidgravitywatch.network

import com.droid.lucidgravitywatch.model.LucidRegion
import com.droid.lucidgravitywatch.protocol.LucidProtobufCodec
import com.droid.lucidgravitywatch.util.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Interceptor
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import java.io.IOException
import java.net.URLDecoder
import java.util.concurrent.TimeUnit

open class LucidApiException(
    val grpcStatus: Int,
    override val message: String,
    cause: Throwable? = null
) : IOException(message, cause)

/**
 * The sign-in can't be used any more: Lucid Cloud rejected the session and it could not be
 * refreshed. The user has to sign in again.
 */
class LucidSessionExpiredException(
    message: String = "Sign-in expired. Sign in again.",
    cause: Throwable? = null
) : LucidApiException(GRPC_UNAUTHENTICATED, message, cause)

/** gRPC status UNAUTHENTICATED. */
const val GRPC_UNAUTHENTICATED = 16

interface LucidGrpcTransport {
    suspend fun unaryCall(
        region: LucidRegion,
        serviceMethod: String,
        requestProtobuf: ByteArray,
        bearerToken: String? = null,
        extraHeaders: Map<String, String> = emptyMap()
    ): ByteArray
}

/**
 * Production HTTP/2 TLS gRPC client communicating directly with Lucid Motors Mobile Gateway
 * (`mobile.deneb.prod.infotainment.pdx.atieva.com`, `mobile.do.prod.eu.lcid.io`, etc.).
 *
 * Uses a streaming gRPC [RequestBody] (`contentLength() == -1L`) and a network-level header
 * sanitizer so `Content-Length` and `Accept-Encoding` are never injected onto HTTP/2 `HEADERS`
 * frames. Lucid's Mobile Gateway forwards incoming metadata to its internal authentication
 * service; if an outer `content-length` header is present, the upstream HTTP/2 server rejects
 * the proxied stream with `RST_STREAM` (`PROTOCOL_ERROR`).
 */
class OkHttpLucidGrpcTransport(
    httpClient: OkHttpClient = defaultOkHttpClient(),
    private val baseUrlOverride: String? = null
) : LucidGrpcTransport {

    private val client: OkHttpClient = if (httpClient.networkInterceptors.contains(GRPC_HEADER_SANITIZER)) {
        httpClient
    } else {
        httpClient.newBuilder()
            .addNetworkInterceptor(GRPC_HEADER_SANITIZER)
            .build()
    }

    override suspend fun unaryCall(
        region: LucidRegion,
        serviceMethod: String,
        requestProtobuf: ByteArray,
        bearerToken: String?,
        extraHeaders: Map<String, String>
    ): ByteArray = withContext(Dispatchers.IO) {
        val normalizedMethod = if (serviceMethod.startsWith("/")) serviceMethod else "/$serviceMethod"
        val url = if (baseUrlOverride != null) {
            "${baseUrlOverride.trimEnd('/')}$normalizedMethod"
        } else {
            "https://${region.apiHost}$normalizedMethod"
        }

        val framedPayload = LucidProtobufCodec.encodeGrpcFrame(requestProtobuf)
        val requestBody = object : RequestBody() {
            override fun contentType(): MediaType = GRPC_MEDIA_TYPE
            override fun contentLength(): Long = -1L
            override fun writeTo(sink: BufferedSink) {
                sink.write(framedPayload)
            }
        }

        val requestBuilder = Request.Builder()
            .url(url)
            .post(requestBody)
            .header("content-type", "application/grpc")
            .header("te", "trailers")
            .header("accept-encoding", "identity")
            .header("grpc-accept-encoding", "identity,gzip")
            .header("user-agent", "grpc-python-asyncio/1.75.1 LucidGravityWatch/1.0.1")

        if (!bearerToken.isNullOrBlank()) {
            requestBuilder.header("authorization", "Bearer $bearerToken")
        }
        for ((k, v) in extraHeaders) {
            requestBuilder.header(k, v)
        }

        val redactPayloads = normalizedMethod in SENSITIVE_METHODS
        AppLog.i(TAG) {
            "→ $normalizedMethod host=${region.apiHost} auth=${!bearerToken.isNullOrBlank()} " +
                "request=${describePayload(requestProtobuf, redactPayloads)}"
        }
        val startedAtMs = System.currentTimeMillis()

        try {
            client.newCall(requestBuilder.build()).execute().use { response ->
                val elapsedMs = System.currentTimeMillis() - startedAtMs
                if (!response.isSuccessful) {
                    AppLog.w(TAG) { "← $normalizedMethod HTTP ${response.code} (${elapsedMs}ms)" }
                    throw LucidApiException(
                        grpcStatus = response.code,
                        message = "Lucid Cloud HTTP ${response.code}: ${response.message}"
                    )
                }

                val bodyBytes = response.body?.bytes() ?: ByteArray(0)

                val trailerStatus = runCatching { response.trailers()["grpc-status"] }.getOrNull()
                val headerStatus = response.header("grpc-status")
                val grpcStatus = (trailerStatus ?: headerStatus)?.toIntOrNull() ?: 0

                if (grpcStatus != 0) {
                    val rawMessage = runCatching { response.trailers()["grpc-message"] }.getOrNull()
                        ?: response.header("grpc-message")
                        ?: "gRPC status code $grpcStatus"
                    val decodedMessage = runCatching {
                        URLDecoder.decode(rawMessage, "UTF-8")
                    }.getOrDefault(rawMessage)
                    AppLog.w(TAG) { "← $normalizedMethod grpc-status=$grpcStatus (${elapsedMs}ms)" }
                    AppLog.i(TAG) { "← $normalizedMethod grpc-message=\"$decodedMessage\"" }
                    throw LucidApiException(
                        grpcStatus = grpcStatus,
                        message = "Lucid Cloud API Error ($grpcStatus): $decodedMessage"
                    )
                }

                val decoded = LucidProtobufCodec.decodeGrpcFrame(bodyBytes)
                AppLog.i(TAG) {
                    "← $normalizedMethod OK (${elapsedMs}ms) response=${describePayload(decoded, redactPayloads)}"
                }
                decoded
            }
        } catch (err: LucidApiException) {
            throw err
        } catch (err: IOException) {
            val elapsedMs = System.currentTimeMillis() - startedAtMs
            AppLog.w(TAG) { "✕ $normalizedMethod network failure after ${elapsedMs}ms: ${err.javaClass.simpleName}" }
            throw err
        }
    }

    companion object {
        private const val TAG = "LucidGrpc"
        private const val MAX_LOGGED_PAYLOAD_BYTES = 1024
        private const val HEX_DIGITS = "0123456789abcdef"

        /** Methods whose payloads carry passwords or tokens and must never be logged. */
        private val SENSITIVE_METHODS = setOf(
            "/mobilegateway.protos.LoginSession/Login",
            "/mobilegateway.protos.LoginSession/GetNewJWTToken",
            "/mobilegateway.protos.LoginSession/Logout"
        )

        /** Hex dump for debug builds only (see [AppLog]); never called in a release build. */
        private fun describePayload(bytes: ByteArray, redact: Boolean): String {
            if (redact) return "${bytes.size}B <redacted>"
            val count = minOf(bytes.size, MAX_LOGGED_PAYLOAD_BYTES)
            val text = StringBuilder(count * 2 + 16).append(bytes.size).append("B ")
            for (i in 0 until count) {
                val b = bytes[i].toInt() and 0xFF
                text.append(HEX_DIGITS[b ushr 4]).append(HEX_DIGITS[b and 0x0F])
            }
            if (bytes.size > MAX_LOGGED_PAYLOAD_BYTES) text.append('…')
            return text.toString()
        }

        private val GRPC_MEDIA_TYPE = "application/grpc".toMediaType()

        private val GRPC_HEADER_SANITIZER = Interceptor { chain ->
            val sanitized = chain.request().newBuilder()
                .removeHeader("Content-Length")
                .removeHeader("Accept-Encoding")
                .build()
            chain.proceed(sanitized)
        }

        fun defaultOkHttpClient(): OkHttpClient {
            return OkHttpClient.Builder()
                .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(25, TimeUnit.SECONDS)
                .writeTimeout(20, TimeUnit.SECONDS)
                .addNetworkInterceptor(GRPC_HEADER_SANITIZER)
                .build()
        }
    }
}
