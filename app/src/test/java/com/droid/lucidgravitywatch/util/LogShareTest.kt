package com.droid.lucidgravitywatch.util

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

/**
 * Handing the diagnostic log over from the Details page: as a page on the watch's Wi-Fi, or as
 * an e-mail draft on the phone. One at a time, and nothing is left open behind.
 */
class LogShareTest {

    private val loopback: InetAddress = InetAddress.getLoopbackAddress()

    /** The test plays the watch's Wi-Fi: it answers through [answer] when it chooses to. */
    private class FakeWifi : WifiAddressSource {
        var requests = 0
        var releases = 0
        var answer: ((InetAddress?) -> Unit)? = null

        override fun request(onResult: (InetAddress?) -> Unit) {
            requests++
            answer = onResult
        }

        override fun release() {
            releases++
        }
    }

    private class FakePhone(var takes: Boolean = true) : PhoneLinkOpener {
        val opened = mutableListOf<String>()
        var pending: ((Boolean) -> Unit)? = null

        /** False to leave the phone's answer to the test. */
        var answersAtOnce = true

        override fun open(uri: String, onDone: (Boolean) -> Unit) {
            opened += uri
            if (answersAtOnce) onDone(takes) else pending = onDone
        }
    }

    private var log = "2027-01-01 10:00:00.000 I/LucidVM: Command \"Locking doors\" requested\n"
    private val wifi = FakeWifi()
    private val phone = FakePhone()
    private val inline = Executor { it.run() }
    private val pageClosed = CountDownLatch(1)
    private var pageOpenForMs = LogPageServer.OPEN_FOR_MS

    private val share = LogShare(
        readLog = { log },
        wifi = wifi,
        phone = phone,
        background = inline,
        newPage = { content, onClosed ->
            LogPageServer(content, openForMs = pageOpenForMs, onClosed = {
                onClosed()
                pageClosed.countDown()
            })
        }
    )

    @After
    fun tearDown() {
        share.close()
        AppLog.sink = null
    }

    private fun fetch(address: String): String =
        Socket().use { socket ->
            socket.connect(InetSocketAddress(loopback, address.substringAfter(':').substringBefore('/').toInt()), 2_000)
            socket.soTimeout = 5_000
            socket.getOutputStream().apply {
                write("GET /${address.substringAfter('/')} HTTP/1.1\r\nHost: watch\r\n\r\n".toByteArray())
                flush()
            }
            socket.getInputStream().readBytes().toString(Charsets.UTF_8)
        }

    private fun isListening(address: String): Boolean = try {
        Socket().use { it.connect(InetSocketAddress(loopback, address.substringAfter(':').substringBefore('/').toInt()), 2_000) }
        true
    } catch (_: java.io.IOException) {
        false
    }

    @Test
    fun nothingIsAskedForUntilTheWearerAsks() {
        assertEquals(LogShareState.Idle, share.state.value)
        assertEquals(0, wifi.requests)
        assertTrue(phone.opened.isEmpty())
    }

    @Test
    fun page_waitsForWifi_thenServesTheLogAtTheAddressItShows() {
        share.openPage()
        assertEquals(LogShareState.FindingWifi, share.state.value)
        assertEquals(1, wifi.requests)

        wifi.answer!!(loopback)

        val open = share.state.value as LogShareState.PageOpen
        assertTrue(open.address, open.address.startsWith(loopback.hostAddress!! + ":"))
        val answer = fetch(open.address)
        assertTrue(answer, answer.startsWith("HTTP/1.1 200 OK"))
        assertTrue(answer, answer.endsWith("Command \"Locking doors\" requested\n"))
    }

    @Test
    fun page_asksOnlyOnceHoweverOftenItIsTapped() {
        share.openPage()
        share.openPage()
        wifi.answer!!(loopback)
        val first = share.state.value
        share.openPage()

        assertEquals(1, wifi.requests)
        assertEquals(first, share.state.value)
    }

    @Test
    fun page_closedByTheWearer_stopsAnswering_andLetsTheWifiGo() {
        share.openPage()
        wifi.answer!!(loopback)
        val address = (share.state.value as LogShareState.PageOpen).address
        val releasesBefore = wifi.releases

        share.close()

        assertEquals(LogShareState.Idle, share.state.value)
        assertTrue(wifi.releases > releasesBefore)
        assertTrue("the page did not close", pageClosed.await(5, TimeUnit.SECONDS))
        assertFalse(isListening(address))
    }

    @Test
    fun page_closesByItself_andTheRowIsBackAsItWas() {
        pageOpenForMs = 0L
        share.openPage()
        wifi.answer!!(loopback)

        assertTrue("the page did not close", pageClosed.await(5, TimeUnit.SECONDS))

        assertEquals(LogShareState.Idle, share.state.value)
        assertTrue(wifi.releases > 0)
    }

    @Test
    fun noWifi_isSaid_andNothingIsLeftAsked() {
        share.openPage()

        wifi.answer!!(null)

        assertEquals(LogShareState.NoWifi, share.state.value)
        assertTrue(wifi.releases > 0)
        // And it can be tried again.
        share.openPage()
        assertEquals(LogShareState.FindingWifi, share.state.value)
        assertEquals(2, wifi.requests)
    }

    @Test
    fun wifiLostWhileThePageIsOpen_closesThePage() {
        share.openPage()
        wifi.answer!!(loopback)
        val address = (share.state.value as LogShareState.PageOpen).address

        wifi.answer!!(null)

        assertEquals(LogShareState.NoWifi, share.state.value)
        assertTrue("the page did not close", pageClosed.await(5, TimeUnit.SECONDS))
        assertFalse(isListening(address))
    }

    @Test
    fun anAnswerThatComesAfterTheWearerGaveUp_opensNothing() {
        share.openPage()
        val late = wifi.answer!!
        share.close()

        late(loopback)

        assertEquals(LogShareState.Idle, share.state.value)
    }

    @Test
    fun phone_getsAMailDraftWithTheLogInIt() {
        share.sendToPhone()

        assertEquals(LogShareState.OnPhone, share.state.value)
        val uri = phone.opened.single()
        assertTrue(uri, uri.startsWith("mailto:?subject=Lucid%20Access%20diagnostic%20log&body="))
        // A "+" would arrive as a "+" in a mail app, not as a space.
        assertFalse(uri, "+" in uri)
        assertFalse(uri, " " in uri)
        val body = URLDecoder.decode(uri.substringAfter("&body="), "UTF-8")
        assertEquals("2027-01-01 10:00:00.000 I/LucidVM: Command \"Locking doors\" requested", body)
        // Nothing of the watch's network was needed for it.
        assertEquals(0, wifi.requests)
    }

    @Test
    fun phone_thatDoesNotTakeIt_isSaid() {
        phone.takes = false

        share.sendToPhone()

        assertEquals(LogShareState.NoPhone, share.state.value)
    }

    @Test
    fun phone_isAskedOnceWhileItHasNotAnswered() {
        phone.answersAtOnce = false
        share.sendToPhone()
        assertEquals(LogShareState.AskingPhone, share.state.value)

        share.sendToPhone()

        assertEquals(1, phone.opened.size)
        phone.pending!!(true)
        assertEquals(LogShareState.OnPhone, share.state.value)
    }

    @Test
    fun phone_withNothingRecorded_isNotAsked() {
        log = ""

        share.sendToPhone()

        assertEquals(LogShareState.NothingRecorded, share.state.value)
        assertTrue(phone.opened.isEmpty())
    }

    @Test
    fun phone_closesAnOpenPageFirst_oneThingAtATime() {
        share.openPage()
        wifi.answer!!(loopback)
        val address = (share.state.value as LogShareState.PageOpen).address

        share.sendToPhone()

        assertEquals(LogShareState.OnPhone, share.state.value)
        assertTrue("the page did not close", pageClosed.await(5, TimeUnit.SECONDS))
        assertFalse(isListening(address))
    }

    @Test
    fun whatIsLoggedAboutTheHandOver_namesNoAddress() {
        val lines = java.util.Collections.synchronizedList(mutableListOf<String>())
        AppLog.sink = { _, tag, message -> lines += "$tag: $message" }

        share.openPage()
        wifi.answer!!(loopback)
        val address = (share.state.value as LogShareState.PageOpen).address
        share.close()
        share.sendToPhone()

        val all = lines.toList()
        assertTrue(all.toString(), all.any { "Log page open" in it })
        assertTrue(all.toString(), all.any { "Log to phone: draft opened" in it })
        val code = address.substringAfter('/')
        assertTrue(all.toString(), all.none { code in it || loopback.hostAddress!! in it || "mailto" in it })
    }

    @Test
    fun mail_aShortLogGoesWhole() {
        assertEquals("one\ntwo", LogMail.body("one\ntwo\n"))
    }

    @Test
    fun mail_aLongLogGivesItsMostRecentWholeLines_andSaysWhatWasLeftOut() {
        val lines = (1..2_000).map { "line $it of the log, long enough to add up" }
        val whole = lines.joinToString("\n", postfix = "\n")
        assertTrue(whole.length > LogMail.MAX_BODY_CHARS * 2)

        val body = LogMail.body(whole)

        val kept = body.lines().drop(1)
        assertTrue(body.length <= LogMail.MAX_BODY_CHARS + 120)
        assertTrue(kept.size > 100)
        // Whole lines, the most recent ones, in order, up to the last.
        assertEquals(lines.takeLast(kept.size), kept)
        assertEquals("(the ${2_000 - kept.size} lines before these are left out; the whole log is on the watch)", body.lines().first())
    }

    @Test
    fun mail_linesAreSeparatedTheWayMailWantsThem() {
        val uri = LogMail.uri("one\ntwo\n")

        assertTrue(uri, uri.endsWith("&body=one%0D%0Atwo"))
    }
}
