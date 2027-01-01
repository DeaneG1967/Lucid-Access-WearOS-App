package com.droid.lucidgravitywatch.util

import java.net.InetAddress
import java.net.URLEncoder
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Where the hand-over of the diagnostic log stands, for the two rows on the Details page. */
sealed interface LogShareState {
    data object Idle : LogShareState

    /** The watch's Wi-Fi was asked for and has not answered yet. */
    data object FindingWifi : LogShareState

    /** The page is open at [address], as "192.168.1.23:8080/k7q2". */
    data class PageOpen(val address: String) : LogShareState

    /** No Wi-Fi to be had, or it went away while the page was open. */
    data object NoWifi : LogShareState

    /** The phone was asked to open an e-mail draft and has not answered yet. */
    data object AskingPhone : LogShareState

    /** The phone took the draft. */
    data object OnPhone : LogShareState

    /** No phone answered, or it has nothing that writes e-mail. */
    data object NoPhone : LogShareState

    /** The log holds nothing to send. */
    data object NothingRecorded : LogShareState
}

/** The watch's own address on Wi-Fi, held for as long as the log page is open. */
interface WifiAddressSource {
    /**
     * Asks for Wi-Fi (a watch on Bluetooth has to bring it up first). [onResult] is called with
     * the watch's address once there is one, with null when there is none to be had, and with
     * null again if the network goes away later. It may be called on any thread.
     */
    fun request(onResult: (InetAddress?) -> Unit)

    /** Lets the Wi-Fi go again. Harmless when nothing was asked for. */
    fun release()
}

/** Opens an address on the phone the watch is paired with; [onDone] says whether the phone took it. */
fun interface PhoneLinkOpener {
    fun open(uri: String, onDone: (Boolean) -> Unit)
}

/**
 * Hands the diagnostic log over without adb, in one of two ways the wearer picks on the Details
 * page:
 * - [openPage]: the whole log as a page for a browser on the same Wi-Fi (see [LogPageServer]).
 * - [sendToPhone]: the most recent lines as an e-mail draft on the paired phone (see [LogMail]).
 *
 * One at a time. Neither asks anything of Lucid Cloud or of the car, and neither sends the log
 * anywhere by itself: the page waits to be read, and the draft waits for the wearer to send it.
 */
class LogShare(
    private val readLog: () -> String,
    private val wifi: WifiAddressSource,
    private val phone: PhoneLinkOpener,
    /** Reading the log and building the draft are kept off the thread that draws the screen. */
    private val background: Executor = Executors.newSingleThreadExecutor { work ->
        Thread(work, "log-share").apply { isDaemon = true }
    },
    private val newPage: (content: () -> String, onClosed: () -> Unit) -> LogPageServer =
        { content, onClosed -> LogPageServer(content, onClosed = onClosed) }
) {
    private val _state = MutableStateFlow<LogShareState>(LogShareState.Idle)
    val state: StateFlow<LogShareState> = _state

    private val lock = Any()
    private var page: LogPageServer? = null

    /** Goes up with every new attempt and every close: an answer to an earlier one is dropped. */
    private var attempt = 0

    /** Opens the log page; [state] says where, or why not. */
    fun openPage() {
        synchronized(lock) {
            val now = _state.value
            if (now is LogShareState.FindingWifi || now is LogShareState.PageOpen) return
            val mine = ++attempt
            _state.value = LogShareState.FindingWifi
            AppLog.i(TAG) { "Log page: asking for Wi-Fi" }
            wifi.request { address -> onWifi(mine, address) }
        }
    }

    private fun onWifi(mine: Int, address: InetAddress?) {
        synchronized(lock) {
            if (mine != attempt) return
            if (address == null) {
                AppLog.i(TAG) { if (page == null) "Log page: no Wi-Fi" else "Log page: Wi-Fi lost" }
                shutDown()
                _state.value = LogShareState.NoWifi
                return
            }
            // A second address while the page is open (the network changed): the page stays
            // where it is until it closes; opening it again takes the new one.
            if (page != null) return
            val opened = newPage(readLog) { onPageClosed(mine) }
            val where = opened.open(address)
            if (where == null) {
                AppLog.i(TAG) { "Log page: no port to be had" }
                shutDown()
                _state.value = LogShareState.NoWifi
                return
            }
            page = opened
            AppLog.i(TAG) { "Log page open" }
            _state.value = LogShareState.PageOpen(where)
        }
    }

    /** The page closed by itself: its time was up, or it was asked for too many wrong addresses. */
    private fun onPageClosed(mine: Int) {
        synchronized(lock) {
            if (mine != attempt) return
            AppLog.i(TAG) { "Log page closed by itself" }
            shutDown()
            _state.value = LogShareState.Idle
        }
    }

    /** Closes the page, or gives up waiting for Wi-Fi. */
    fun close() {
        synchronized(lock) {
            if (page != null) AppLog.i(TAG) { "Log page closed" }
            shutDown()
            _state.value = LogShareState.Idle
        }
    }

    /** Asks the paired phone to open an e-mail draft that holds the log's most recent lines. */
    fun sendToPhone() {
        val mine = synchronized(lock) {
            if (_state.value is LogShareState.AskingPhone) return
            shutDown()
            _state.value = LogShareState.AskingPhone
            attempt
        }
        background.execute {
            val log = readLog()
            if (log.isBlank()) {
                finishPhone(mine, LogShareState.NothingRecorded)
                return@execute
            }
            AppLog.i(TAG) { "Log to phone: asking" }
            phone.open(LogMail.uri(log)) { taken ->
                AppLog.i(TAG) { if (taken) "Log to phone: draft opened" else "Log to phone: not taken" }
                finishPhone(mine, if (taken) LogShareState.OnPhone else LogShareState.NoPhone)
            }
        }
    }

    private fun finishPhone(mine: Int, result: LogShareState) {
        synchronized(lock) {
            if (mine == attempt && _state.value is LogShareState.AskingPhone) _state.value = result
        }
    }

    /** Ends whatever is under way and makes its late answers count for nothing. */
    private fun shutDown() {
        attempt++
        page?.close()
        page = null
        wifi.release()
    }

    private companion object {
        const val TAG = "LucidLog"
    }
}

/** The e-mail draft the phone is asked to open: a "mailto:" address with the log in its body. */
object LogMail {
    const val SUBJECT = "Lucid Access diagnostic log"

    /**
     * How much of the log goes in the draft. The request travels from the watch to the phone as
     * one small message, and mail apps cut a long "mailto:" short: the most recent lines are the
     * ones that are wanted, and the whole log is what the page is for.
     */
    const val MAX_BODY_CHARS = 16_000

    /** The most recent whole lines of [log] that fit, with a first line that says so when some were left out. */
    fun body(log: String): String {
        val text = log.trimEnd('\n')
        if (text.length <= MAX_BODY_CHARS) return text
        val tail = text.takeLast(MAX_BODY_CHARS)
        // From the first whole line on: what comes before it is the end of a line that was cut.
        val recent = tail.substringAfter('\n', tail)
        val left = text.lineSequence().count() - recent.lineSequence().count()
        return "(the $left lines before these are left out; the whole log is on the watch)\n$recent"
    }

    fun uri(log: String): String =
        "mailto:?subject=${encode(SUBJECT)}&body=${encode(body(log).replace("\n", "\r\n"))}"

    /** Percent-encoding as a "mailto:" address wants it: a space is "%20", never "+". */
    private fun encode(text: String): String = URLEncoder.encode(text, "UTF-8").replace("+", "%20")
}
