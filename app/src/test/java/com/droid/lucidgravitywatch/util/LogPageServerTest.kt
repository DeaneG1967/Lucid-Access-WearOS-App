package com.droid.lucidgravitywatch.util

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ConnectException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * The log page answers one address with the log and nothing else with anything, and does not
 * stay open: it listens on the network from inside an app that holds a car's key.
 */
class LogPageServerTest {

    private val loopback: InetAddress = InetAddress.getLoopbackAddress()
    private val opened = mutableListOf<LogPageServer>()

    @After
    fun tearDown() {
        opened.forEach { it.close() }
    }

    private class Page(val server: LogPageServer, val where: String, val closed: CountDownLatch) {
        val port: Int get() = where.substringAfter(':').substringBefore('/').toInt()
        val path: String get() = "/" + where.substringAfter('/')
    }

    private fun open(
        content: () -> String = { "line one\nline two\n" },
        openForMs: Long = LogPageServer.OPEN_FOR_MS,
        maxMisses: Int = LogPageServer.MAX_MISSES,
        nowMs: () -> Long = { System.nanoTime() / 1_000_000 }
    ): Page {
        val closed = CountDownLatch(1)
        val server = LogPageServer(
            content, openForMs = openForMs, maxMisses = maxMisses, nowMs = nowMs, onClosed = { closed.countDown() }
        )
        opened += server
        val where = server.open(loopback)
        assertNotNull("no port to be had on this machine", where)
        return Page(server, where!!, closed)
    }

    /** One request as a browser would send it; returns the whole answer, head and body. */
    private fun request(port: Int, line: String): String =
        Socket().use { socket ->
            socket.connect(InetSocketAddress(loopback, port), 2_000)
            socket.soTimeout = 5_000
            socket.getOutputStream().apply {
                write("$line\r\nHost: watch\r\nUser-Agent: test\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
                flush()
            }
            socket.getInputStream().readBytes().toString(Charsets.UTF_8)
        }

    private fun get(page: Page, path: String = page.path) = request(page.port, "GET $path HTTP/1.1")

    @Test
    fun theAddressIsTheWatchsOwn_aPort_andAShortCodeThatCanBeReadOffAWatch() {
        val page = open()

        assertTrue(page.where, Regex("""[0-9a-f.:]+:\d+/[a-z0-9]{4}""").matches(page.where))
        assertTrue(page.where.startsWith(loopback.hostAddress!! + ":"))
        val code = page.path.drop(1)
        assertEquals(LogPageServer.CODE_LENGTH, code.length)
        assertTrue(code.all { it in LogPageServer.CODE_ALPHABET })
        // Nothing in it that reads as two things on a small screen.
        assertTrue(LogPageServer.CODE_ALPHABET.none { it in "01ilo" })
    }

    @Test
    fun eachOpeningHasACodeOfItsOwn() {
        val codes = (1..6).map { open().path }.toSet()

        // Six draws from nearly a million: the same one twice means they are not drawn at all.
        assertTrue(codes.toString(), codes.size >= 5)
    }

    @Test
    fun theLogIsServedAtItsAddress_asPlainTextThatIsNotKept() {
        val page = open(content = { "2027-01-01 10:00:00.000 I/LucidVM: Command \"Locking doors\" requested\nänd more\n" })

        val answer = get(page)

        assertTrue(answer, answer.startsWith("HTTP/1.1 200 OK\r\n"))
        assertTrue(answer, "Content-Type: text/plain; charset=utf-8\r\n" in answer)
        assertTrue(answer, "Cache-Control: no-store\r\n" in answer)
        assertTrue(answer, "X-Content-Type-Options: nosniff\r\n" in answer)
        assertTrue(answer, "filename=\"${LogPageServer.DOWNLOAD_NAME}\"" in answer)
        val body = answer.substringAfter("\r\n\r\n")
        assertEquals("2027-01-01 10:00:00.000 I/LucidVM: Command \"Locking doors\" requested\nänd more\n", body)
        val length = Regex("""Content-Length: (\d+)""").find(answer)!!.groupValues[1].toInt()
        assertEquals(body.toByteArray(Charsets.UTF_8).size, length)
    }

    @Test
    fun thePageShowsTheLogAsItIsWhenAskedFor_notAsItWasWhenOpened() {
        var log = "first\n"
        val page = open(content = { log })
        assertTrue(get(page).endsWith("\r\n\r\nfirst\n"))

        log = "first\nsecond\n"

        assertTrue(get(page).endsWith("\r\n\r\nfirst\nsecond\n"))
    }

    @Test
    fun anEmptyLogSaysSo() {
        val page = open(content = { "" })

        assertTrue(get(page).endsWith("\r\n\r\nNothing recorded.\n"))
    }

    @Test
    fun everyOtherAddressIsNotFound_andGetsNothingOfTheLog() {
        val page = open(content = { "SECRET-LOOKING LINE\n" })
        val wrongCode = if (page.path == "/aaaa") "/bbbb" else "/aaaa"

        for (path in listOf("/", wrongCode, page.path + "/", page.path + "x", "/favicon.ico", "/.." + page.path)) {
            val answer = get(page, path)
            assertTrue("$path: $answer", answer.startsWith("HTTP/1.1 404 Not Found\r\n"))
            assertFalse("$path: $answer", "SECRET-LOOKING" in answer)
        }
        // And nothing but reading: a request that would send something in gets the same.
        val post = request(page.port, "POST ${page.path} HTTP/1.1")
        assertTrue(post, post.startsWith("HTTP/1.1 404 Not Found\r\n"))
        assertFalse(post, "SECRET-LOOKING" in post)

        // The right address still works after a few wrong ones.
        assertTrue(get(page).startsWith("HTTP/1.1 200 OK\r\n"))
    }

    @Test
    fun aHeadRequestGetsTheHeadOnly() {
        val page = open(content = { "the log\n" })

        val answer = request(page.port, "HEAD ${page.path} HTTP/1.1")

        assertTrue(answer, answer.startsWith("HTTP/1.1 200 OK\r\n"))
        assertTrue(answer, answer.endsWith("\r\n\r\n"))
        assertFalse(answer, "the log" in answer)
    }

    @Test
    fun tooManyWrongAddresses_closeThePage() {
        val page = open(maxMisses = 3)

        repeat(2) { get(page, "/nope") }
        assertTrue(get(page).startsWith("HTTP/1.1 200 OK\r\n"))
        get(page, "/nope")

        assertTrue("the page did not close", page.closed.await(5, TimeUnit.SECONDS))
        assertRefused(page.port)
        // Room for a typing slip and for the icon a browser asks for by itself, and not much more.
        assertTrue(LogPageServer.MAX_MISSES in 5..50)
    }

    @Test
    fun aCallerThatSaysNothing_isNotAWrongAddress() {
        val page = open(maxMisses = 3)

        // More of them than wrong addresses are put up with: browsers connect ahead of need.
        repeat(8) {
            Socket().use { it.connect(InetSocketAddress(loopback, page.port), 2_000) }
        }

        assertTrue(get(page).startsWith("HTTP/1.1 200 OK\r\n"))
    }

    @Test
    fun aCallerThatNeverFinishesItsRequest_isDropped_andTheNextOneIsServed() {
        val page = open()

        Socket().use { dawdler ->
            dawdler.connect(InetSocketAddress(loopback, page.port), 2_000)
            dawdler.getOutputStream().apply {
                write("GET ${page.path} HTTP/1.1\r\nHost: wat".toByteArray())
                flush()
            }
            // Held open, unfinished, while the next caller asks.
            val started = System.nanoTime()
            val answer = get(page)
            val waitedMs = (System.nanoTime() - started) / 1_000_000

            assertTrue(answer, answer.startsWith("HTTP/1.1 200 OK\r\n"))
            assertTrue("waited ${waitedMs}ms", waitedMs < 4_500)
        }
    }

    @Test
    fun thePageClosesByItselfWhenItsTimeIsUp() {
        val now = AtomicLong(1_000L)
        val page = open(openForMs = 120_000L, nowMs = { now.get() })
        assertTrue(get(page).startsWith("HTTP/1.1 200 OK\r\n"))

        now.set(1_000L + 119_999L)
        assertTrue(get(page).startsWith("HTTP/1.1 200 OK\r\n"))
        assertEquals(1L, page.closed.count)

        now.set(1_000L + 120_000L)

        assertTrue("the page did not close", page.closed.await(5, TimeUnit.SECONDS))
        assertRefused(page.port)
    }

    @Test
    fun close_closesItAtOnce_andMayBeCalledAgain() {
        val page = open()

        page.server.close()

        assertTrue("the page did not close", page.closed.await(5, TimeUnit.SECONDS))
        assertRefused(page.port)
        page.server.close()
    }

    @Test
    fun aPortThatIsTaken_isNotTheEndOfIt() {
        val first = open()
        val second = open()

        assertNotEquals(first.port, second.port)
        assertTrue(get(first).startsWith("HTTP/1.1 200 OK\r\n"))
        assertTrue(get(second).startsWith("HTTP/1.1 200 OK\r\n"))
    }

    private fun assertRefused(port: Int) {
        try {
            Socket().use { it.connect(InetSocketAddress(loopback, port), 2_000) }
            throw AssertionError("port $port still answers")
        } catch (_: ConnectException) {
            // As it should be.
        }
    }
}
