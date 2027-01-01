package com.droid.lucidgravitywatch.util

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.SecureRandom
import java.util.Random

/**
 * The diagnostic log as one page of plain text, for a browser on the same Wi-Fi: the way to get
 * the log off the watch without a cable, adb or an account anywhere.
 *
 * It is as small as it can be, because it listens on the network from inside an app that holds a
 * car's key:
 * - It is opened by a tap and closes by itself after [openForMs], or when [close] is called.
 * - It answers one address only, "/" and a code made up for this opening, with the log. Every
 *   other request gets "not found", and after [maxMisses] of those it closes.
 * - It reads the first lines of a request and nothing else of it, takes no input, and serves no
 *   file: only the text [content] returns, which by design holds no sign-in, no VIN and no
 *   location (see [DiagnosticLog]).
 * - Requests are answered one at a time. A caller that connects and says nothing, or takes
 *   its time over saying it, is dropped after [CLIENT_WAIT_MS] (browsers open connections ahead
 *   of need): no caller can keep the page open past its time.
 */
class LogPageServer(
    /** The log as it is when the page is asked for. */
    private val content: () -> String,
    private val openForMs: Long = OPEN_FOR_MS,
    private val maxMisses: Int = MAX_MISSES,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 },
    private val random: Random = SecureRandom(),
    /** Called once, on the page's own thread, when it has closed for whatever reason. */
    private val onClosed: () -> Unit = {}
) {
    @Volatile
    private var listening: ServerSocket? = null

    /**
     * Opens the page on [address], the watch's own on Wi-Fi. Returns where it is, as
     * "192.168.1.23:8080/k7q2" (to be typed after "http://"), or null when no port could be had.
     */
    fun open(address: InetAddress): String? {
        val server = PORTS.firstNotNullOfOrNull { port ->
            try {
                ServerSocket(port, BACKLOG, address)
            } catch (_: IOException) {
                null
            } catch (_: SecurityException) {
                null
            }
        } ?: return null
        val code = String(CharArray(CODE_LENGTH) { CODE_ALPHABET[random.nextInt(CODE_ALPHABET.length)] })
        listening = server
        val closeAt = nowMs() + openForMs
        Thread({ serve(server, code, closeAt) }, "log-page").apply { isDaemon = true }.start()
        return "${address.hostAddress}:${server.localPort}/$code"
    }

    /** Closes the page now. Harmless when it is not open. */
    fun close() {
        val server = listening ?: return
        listening = null
        runCatching { server.close() }
    }

    private fun serve(server: ServerSocket, code: String, closeAt: Long) {
        var misses = 0
        try {
            server.soTimeout = ACCEPT_WAIT_MS
            while (nowMs() < closeAt && misses < maxMisses && !server.isClosed) {
                val client = try {
                    server.accept()
                } catch (_: SocketTimeoutException) {
                    continue
                }
                val served = try {
                    client.use { answer(it, code) }
                } catch (_: IOException) {
                    // A caller that said nothing in time, or hung up while it was answered.
                    null
                }
                // Only a request for a wrong address is a miss: a caller that asked for nothing
                // learned nothing.
                if (served == false) misses++
            }
        } catch (_: IOException) {
            // Closed from outside, or the network went away.
        } finally {
            runCatching { server.close() }
            if (listening === server) listening = null
            onClosed()
        }
    }

    /**
     * Answers one request: true when it was for the log, false when it was for anything else,
     * null when the caller asked for nothing that could be read.
     */
    private fun answer(client: Socket, code: String): Boolean? {
        client.soTimeout = CLIENT_WAIT_MS
        val requestLine = readRequestLine(client.getInputStream().buffered(), nowMs() + CLIENT_WAIT_MS) ?: return null
        val parts = requestLine.split(' ')
        val method = parts.getOrNull(0)
        val wanted = (method == "GET" || method == "HEAD") && parts.getOrNull(1) == "/$code"
        val out = client.getOutputStream()
        if (!wanted) {
            respond(out, "404 Not Found", "Not found\n".toByteArray(Charsets.UTF_8), withBody = method != "HEAD")
            return false
        }
        val text = content().ifBlank { "Nothing recorded.\n" }
        respond(out, "200 OK", text.toByteArray(Charsets.UTF_8), withBody = method == "GET")
        return true
    }

    /**
     * The first line of the request ("GET /k7q2 HTTP/1.1"), read together with the header lines
     * that follow it so that the caller is not cut off mid-sentence. Null when the request is
     * too long, ends before its head does, or is not all there by [until]; a caller that stays
     * silent ends in an IOException.
     */
    private fun readRequestLine(input: InputStream, until: Long): String? {
        val head = StringBuilder()
        while (head.length < MAX_REQUEST_CHARS && nowMs() < until) {
            val next = input.read()
            if (next < 0) break
            head.append(next.toChar())
            if (head.endsWith("\r\n\r\n") || head.endsWith("\n\n")) {
                return head.lineSequence().first().trim()
            }
        }
        return null
    }

    private fun respond(out: OutputStream, status: String, body: ByteArray, withBody: Boolean) {
        val head = "HTTP/1.1 $status\r\n" +
            "Content-Type: text/plain; charset=utf-8\r\n" +
            "Content-Disposition: inline; filename=\"$DOWNLOAD_NAME\"\r\n" +
            "Content-Length: ${body.size}\r\n" +
            "Cache-Control: no-store\r\n" +
            "X-Content-Type-Options: nosniff\r\n" +
            "Connection: close\r\n\r\n"
        out.write(head.toByteArray(Charsets.ISO_8859_1))
        if (withBody) out.write(body)
        out.flush()
    }

    companion object {
        /** Long enough to type the address into a phone; short enough to be forgotten safely. */
        const val OPEN_FOR_MS = 2 * 60_000L

        /** Wrong addresses answered before the page closes: room for a typing slip and a browser's icon request. */
        const val MAX_MISSES = 20

        const val CODE_LENGTH = 4

        /** No 0, 1, i, l or o: the code is read off a watch and typed on a phone. */
        const val CODE_ALPHABET = "abcdefghjkmnpqrstuvwxyz23456789"

        /** The name a browser gives the page when it is saved. */
        const val DOWNLOAD_NAME = "lucid-access-log.txt"

        /** Easy to type; the last one lets the system choose when all of them are taken. */
        private val PORTS = listOf(8080, 8081, 8082, 0)
        private const val BACKLOG = 16
        private const val ACCEPT_WAIT_MS = 500
        private const val CLIENT_WAIT_MS = 2_000
        private const val MAX_REQUEST_CHARS = 8 * 1024
    }
}
