package com.droid.lucidgravitywatch.network

import kotlin.coroutines.coroutineContext
import java.util.concurrent.atomic.AtomicBoolean
import com.droid.lucidgravitywatch.model.LucidRegion
import com.droid.lucidgravitywatch.protocol.LucidProtobufCodec
import com.droid.lucidgravitywatch.util.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Headers
import okhttp3.Interceptor
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okio.BufferedSink
import java.io.IOException
import java.net.URLDecoder
import java.util.concurrent.TimeUnit

/**
 * Lucid Cloud answered, but not with a result. [grpcStatus] is the gRPC status code; when the
 * answer was a plain HTTP error it is the gRPC code that corresponds to it and [httpStatus] holds
 * the HTTP code.
 */
open class LucidApiException(
    val grpcStatus: Int,
    override val message: String,
    cause: Throwable? = null,
    val httpStatus: Int? = null,
    /**
     * How long Lucid Cloud asks to be left alone before the next request, in milliseconds, when
     * its answer says (HTTP `Retry-After`, gRPC `grpc-retry-pushback-ms`); null when it does not.
     */
    val retryAfterMs: Long? = null
) : IOException(message, cause)

/**
 * The longest wait Lucid Cloud can ask for that is taken at its word. A longer one, or one that
 * is garbled, must not lock the wearer out of the car: after this the app asks again and finds
 * out.
 */
const val MAX_RETRY_AFTER_MS = 5 * 60_000L

/**
 * How long to send nothing after this rate-limit answer: [atLeast], the app's own pause, or what
 * Lucid Cloud asks for when that is longer, up to [MAX_RETRY_AFTER_MS].
 */
fun LucidApiException.pauseMs(atLeast: Long): Long =
    maxOf(atLeast, (retryAfterMs ?: 0L).coerceIn(0L, MAX_RETRY_AFTER_MS))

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

/** The gRPC status codes this app tells apart. */
object GrpcStatus {
    const val UNKNOWN = 2
    const val DEADLINE_EXCEEDED = 4
    const val NOT_FOUND = 5
    const val PERMISSION_DENIED = 7
    const val RESOURCE_EXHAUSTED = 8
    const val UNIMPLEMENTED = 12
    const val INTERNAL = 13
    const val UNAVAILABLE = 14
    const val UNAUTHENTICATED = GRPC_UNAUTHENTICATED

    /**
     * The gRPC status for a response that failed at the HTTP level (a proxy or gateway answered
     * instead of the gRPC service). Follows gRPC's HTTP mapping, except that 429 is reported as
     * RESOURCE_EXHAUSTED so it is handled as rate limiting.
     */
    fun fromHttpStatus(httpStatus: Int): Int = when (httpStatus) {
        400 -> INTERNAL
        401 -> UNAUTHENTICATED
        403 -> PERMISSION_DENIED
        404 -> UNIMPLEMENTED
        429 -> RESOURCE_EXHAUSTED
        502, 503, 504 -> UNAVAILABLE
        else -> UNKNOWN
    }
}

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
    httpClient: OkHttpClient? = null,
    private val baseUrlOverride: String? = null
) : LucidGrpcTransport {

    /**
     * Built at the first request, not with the app: the tile and the complication usually answer
     * from the stored reading and never need it, and building it takes a while on a watch.
     */
    private val lazyClient = lazy {
        val base = httpClient ?: defaultOkHttpClient()
        if (base.networkInterceptors.contains(GRPC_HEADER_SANITIZER)) {
            base
        } else {
            base.newBuilder()
                .addNetworkInterceptor(GRPC_HEADER_SANITIZER)
                .build()
        }
    }

    /** The client, built off the caller's thread (the main thread, for the app) the first time. */
    private suspend fun client(): OkHttpClient =
        if (lazyClient.isInitialized()) lazyClient.value else withContext(Dispatchers.IO) { lazyClient.value }

    override suspend fun unaryCall(
        region: LucidRegion,
        serviceMethod: String,
        requestProtobuf: ByteArray,
        bearerToken: String?,
        extraHeaders: Map<String, String>
    ): ByteArray {
        val normalizedMethod = if (serviceMethod.startsWith("/")) serviceMethod else "/$serviceMethod"
        val url = if (baseUrlOverride != null) {
            "${baseUrlOverride.trimEnd('/')}$normalizedMethod"
        } else {
            "https://${region.apiHost}$normalizedMethod"
        }

        // A command whose time to leave the watch has passed is not started...
        checkSendDeadline()
        val sendDeadline = coroutineContext[SendDeadline]
        val gaveUp = AtomicBoolean(false)

        val framedPayload = LucidProtobufCodec.encodeGrpcFrame(requestProtobuf)
        val sendOnce = !isRepeatableRead(normalizedMethod)
        val requestBody = object : RequestBody() {
            override fun contentType(): MediaType = GRPC_MEDIA_TYPE
            override fun contentLength(): Long = -1L
            // OkHttp sends a request again by itself when the connection fails after the request
            // went out (a pooled connection that died, a network handoff), on HTTP 408, and on
            // HTTP 503 with "Retry-After: 0"; the caller sees one call. For a read that is
            // welcome. A command that Lucid already has would be carried out twice: the horn
            // sounds twice, the windows are lowered further. A one-shot body is sent once, and
            // the failure goes to the caller, which watches the car for the command's effect.
            override fun isOneShot(): Boolean = sendOnce
            override fun writeTo(sink: BufferedSink) {
                // ...and not sent when that time passed while the connection was being made (a
                // slow network, the watch asleep with the call in flight). This is the last
                // point before the command's bytes go out.
                if (sendDeadline?.isOver?.invoke() == true) {
                    gaveUp.set(true)
                    throw CommandNotSentException()
                }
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

        // The state read goes out every second or so: its request and its answer are counted
        // in the diagnostic log, not written one by one. Every other call, and a state read
        // that fails or is given up, is a line of its own.
        val routine = isRoutineRead(normalizedMethod)
        if (routine) {
            AppLog.routine(TAG, what = null) { "→ $normalizedMethod request=${requestProtobuf.size}B" }
        } else {
            AppLog.i(TAG) { "→ $normalizedMethod request=${requestProtobuf.size}B" }
        }
        val startedAtNanos = System.nanoTime()

        // Asynchronous and cancellable: when the caller is cancelled (the app is left, a poll
        // times out) the request is aborted instead of holding a thread and the radio until the
        // network gives up.
        val call = client().newCall(requestBuilder.build())
        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAtNanos)
                    if (call.isCanceled() && !gaveUp.get()) {
                        // The app's own doing (a read overtaken by a command, the app left): not
                        // a failure of the network, and not to be read as one.
                        AppLog.i(TAG) { "✕ $normalizedMethod given up by the app after ${elapsedMs}ms" }
                    } else {
                        AppLog.w(TAG) {
                            "✕ $normalizedMethod network failure after ${elapsedMs}ms: ${e.javaClass.simpleName}"
                        }
                    }
                    // Whatever OkHttp made of it: the command was given up, not sent.
                    continuation.resumeWith(Result.failure(if (gaveUp.get()) CommandNotSentException() else e))
                }

                override fun onResponse(call: Call, response: Response) {
                    val result = runCatching {
                        response.use { readResponse(it, normalizedMethod, startedAtNanos) }
                    }
                    result.exceptionOrNull()?.let { err ->
                        if (err is IOException && err !is LucidApiException) {
                            val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAtNanos)
                            if (call.isCanceled()) {
                                AppLog.i(TAG) { "✕ $normalizedMethod given up by the app after ${elapsedMs}ms" }
                            } else {
                                AppLog.w(TAG) {
                                    "✕ $normalizedMethod network failure after ${elapsedMs}ms: ${err.javaClass.simpleName}"
                                }
                            }
                        }
                    }
                    continuation.resumeWith(result)
                }
            })
        }
    }

    /** The message in [response], or a [LucidApiException] describing why there is none. */
    private fun readResponse(
        response: Response,
        normalizedMethod: String,
        startedAtNanos: Long
    ): ByteArray {
        val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAtNanos)
        if (!response.isSuccessful) {
            AppLog.w(TAG) { "← $normalizedMethod HTTP ${response.code} (${elapsedMs}ms)" }
            // An HTTP status is not a gRPC status (HTTP 401 is not gRPC 401): use the
            // service's own status when it sent one, else the one the HTTP code stands for.
            val status = response.header("grpc-status")?.toIntOrNull()?.takeIf { it != 0 }
                ?: GrpcStatus.fromHttpStatus(response.code)
            throw LucidApiException(
                grpcStatus = status,
                message = "Lucid Cloud HTTP ${response.code}",
                httpStatus = response.code,
                retryAfterMs = retryAfterMs(response.headers, null)
            )
        }
        val contentType = response.header("content-type").orEmpty()
        if (!contentType.startsWith("application/grpc", ignoreCase = true)) {
            // Something other than Lucid's service answered, e.g. a Wi-Fi sign-in page.
            AppLog.w(TAG) { "← $normalizedMethod not a gRPC response (${elapsedMs}ms)" }
            throw LucidApiException(
                grpcStatus = GrpcStatus.UNAVAILABLE,
                message = "Lucid Cloud did not answer (unexpected response type)",
                httpStatus = response.code
            )
        }

        val bodyBytes = readBody(response)

        val trailerStatus = runCatching { response.trailers()["grpc-status"] }.getOrNull()
        val headerStatus = response.header("grpc-status")
        // A message alone does not establish that the RPC completed successfully.
        val statusText = trailerStatus ?: headerStatus
        val grpcStatus = statusText?.takeIf { it.all { digit -> digit in '0'..'9' } }
            ?.toIntOrNull()?.takeIf { it in 0..16 }
            ?: throw LucidApiException(
                grpcStatus = GrpcStatus.INTERNAL,
                message = "Missing or invalid gRPC status"
            )

        if (grpcStatus != 0) {
            val rawMessage = runCatching { response.trailers()["grpc-message"] }.getOrNull()
                ?: response.header("grpc-message")
                ?: "gRPC status code $grpcStatus"
            val decodedMessage = runCatching {
                URLDecoder.decode(rawMessage, "UTF-8")
            }.getOrDefault(rawMessage)
            AppLog.w(TAG) { "← $normalizedMethod grpc-status=$grpcStatus (${elapsedMs}ms)" }
            throw LucidApiException(
                grpcStatus = grpcStatus,
                message = "Lucid Cloud API Error ($grpcStatus): $decodedMessage",
                retryAfterMs = retryAfterMs(response.headers, runCatching { response.trailers() }.getOrNull())
            )
        }

        if (bodyBytes.isEmpty()) {
            // A successful answer always carries one message, even an empty one (five bytes).
            // Nothing at all, with no error status, is not an answer: taking it for one would
            // report commands as accepted and read the account as having no cars.
            AppLog.w(TAG) { "← $normalizedMethod empty response (${elapsedMs}ms)" }
            throw LucidApiException(
                grpcStatus = GrpcStatus.INTERNAL,
                message = "Lucid Cloud sent an empty response"
            )
        }

        val decoded = try {
            LucidProtobufCodec.decodeGrpcFrame(bodyBytes)
        } catch (err: Exception) {
            // Cut short or not what it claims to be: an error, never a partial result.
            AppLog.w(TAG) { "← $normalizedMethod unreadable response (${elapsedMs}ms)" }
            throw LucidApiException(
                grpcStatus = GrpcStatus.INTERNAL,
                message = "Lucid Cloud sent an unreadable response",
                cause = err
            )
        }
        if (isRoutineRead(normalizedMethod)) {
            AppLog.routine(TAG, what = "← ${normalizedMethod.substringAfterLast('/')} OK", value = elapsedMs, unit = "ms") {
                "← $normalizedMethod OK (${elapsedMs}ms) response=${decoded.size}B"
            }
        } else {
            AppLog.i(TAG) {
                "← $normalizedMethod OK (${elapsedMs}ms) response=${decoded.size}B"
            }
        }
        return decoded
    }

    companion object {
        private const val TAG = "LucidGrpc"

        const val CONNECT_TIMEOUT_SECONDS = 10L
        const val READ_TIMEOUT_SECONDS = 15L
        const val CALL_TIMEOUT_SECONDS = 25L

        /** Largest response body accepted. Real responses are a few kilobytes. */
        const val MAX_RESPONSE_BYTES = 1L * 1024 * 1024

        private fun readBody(response: Response): ByteArray {
            val source = response.body.source()
            if (source.request(MAX_RESPONSE_BYTES + 1)) {
                throw LucidApiException(
                    grpcStatus = GrpcStatus.INTERNAL,
                    message = "Lucid Cloud response too large"
                )
            }
            return source.readByteArray()
        }

        private val GRPC_MEDIA_TYPE = "application/grpc".toMediaType()

        /**
         * How long the answer asks the client to wait before it asks again, or null when it does
         * not say. HTTP's `Retry-After` is a number of seconds or a date; gRPC's
         * `grpc-retry-pushback-ms` is milliseconds (a negative one means "do not retry", which
         * says nothing about how long). Either may come in the headers or the trailers; the
         * longest counts. A date is measured against the answer's own `Date`, so that a watch
         * with a wrong clock reads it right. Bounded to a day here, so that no sum made with it
         * overflows; how much of it is believed is the caller's business (see [pauseMs]).
         */
        internal fun retryAfterMs(headers: Headers, trailers: Headers?): Long? {
            val waits = listOfNotNull(headers, trailers).flatMap { source ->
                listOfNotNull(
                    source["grpc-retry-pushback-ms"]?.trim()?.toLongOrNull()?.takeIf { it >= 0L },
                    source["Retry-After"]?.trim()?.let { text ->
                        if (text.isNotEmpty() && text.all { it in '0'..'9' }) {
                            text.toLongOrNull()?.coerceAtMost(DAY_MS / 1000L)?.times(1000L)
                        } else {
                            source.getDate("Retry-After")?.let { until ->
                                until.time - (headers.getDate("Date")?.time ?: System.currentTimeMillis())
                            }
                        }
                    }
                )
            }
            return waits.maxOrNull()?.coerceIn(0L, DAY_MS)
        }

        private const val DAY_MS = 24 * 60 * 60_000L

        /**
         * The two reads change nothing and may be sent again. Everything else acts on the car or
         * on the sign-in (a refresh token may be good for one use) and is sent once.
         */
        internal fun isRepeatableRead(method: String): Boolean =
            method.endsWith("/GetVehicleState") || method.endsWith("/GetUserVehicles")

        /**
         * The read that is repeated every second or so while the app is on the screen. The
         * diagnostic log counts the ones that go well (see [AppLog.routine]).
         */
        internal fun isRoutineRead(method: String): Boolean = method.endsWith("/GetVehicleState")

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
                // Calls normally answer in well under a second. Long waits freeze the watch's
                // controls and keep its radio up, so give up early; callTimeout bounds the whole
                // exchange, whatever stage it hangs in.
                .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .writeTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                // A gRPC call is never redirected. Following one would send the request again,
                // with the password of a sign-in in it, to wherever the answer points.
                .followRedirects(false)
                .followSslRedirects(false)
                .addNetworkInterceptor(GRPC_HEADER_SANITIZER)
                .build()
        }
    }
}
