package com.droid.lucidgravitywatch.util

import com.droid.lucidgravitywatch.model.LucidRegion
import com.droid.lucidgravitywatch.network.LucidGrpcTransport
import com.droid.lucidgravitywatch.repository.DiagnosticLogSwitch
import com.droid.lucidgravitywatch.repository.LucidCloudVehicleRepository
import com.droid.lucidgravitywatch.storage.InMemorySessionStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.Executor

/**
 * The diagnostic log is off as the app ships and writes nothing then; switched on it writes what
 * [AppLog] is given to a file that stays small; and it can never bring the app down.
 */
class DiagnosticLogTest {

    @get:Rule
    val folder = TemporaryFolder()

    /** Runs each write at once, so that a test reads what was written without waiting. */
    private val inline = Executor { it.run() }

    private fun log(maxBytes: Long = DiagnosticLog.MAX_FILE_BYTES, directory: () -> File? = { folder.root }) =
        DiagnosticLog(directory = directory, wallClockMs = { 1_800_000_000_000L }, executor = inline, maxBytes = maxBytes)

    private fun file() = File(folder.root, DiagnosticLog.FILE_NAME)
    private fun oldFile() = File(folder.root, DiagnosticLog.OLD_FILE_NAME)

    @After
    fun tearDown() {
        AppLog.sink = null
    }

    @Test
    fun off_nothingIsWritten_andNoSinkIsSet() {
        val log = log()
        assertFalse(log.isOn)
        assertNull(AppLog.sink)

        AppLog.i("LucidVM") { "Command \"Locking doors\" requested" }
        AppLog.w("LucidVM") { "poll failed" }

        assertFalse(file().exists())
    }

    @Test
    fun on_writesWhatTheAppLogs_withTimeLevelAndTag_untilSwitchedOff() {
        val log = log()
        log.start("Lucid Access 2.1.4 (37), Android 14 (SDK 34), Google Pixel Watch 2")
        assertTrue(log.isOn)

        AppLog.i("LucidVM") { "Command \"Locking doors\" requested" }
        AppLog.d("LucidVM") { "Polling suspended" }
        AppLog.w("LucidGrpc") { "← /Service/Method grpc-status=14 (120ms)" }

        val lines = file().readLines()
        assertEquals(4, lines.size)
        assertTrue(lines[0], lines[0].endsWith("I/LucidLog: ---- diagnostic log on: Lucid Access 2.1.4 (37), Android 14 (SDK 34), Google Pixel Watch 2 ----"))
        assertTrue(lines[1], Regex("""\d{4}-\d\d-\d\d \d\d:\d\d:\d\d\.\d{3} I/LucidVM: Command "Locking doors" requested""").matches(lines[1]))
        assertTrue(lines[2], lines[2].endsWith("D/LucidVM: Polling suspended"))
        assertTrue(lines[3], lines[3].endsWith("W/LucidGrpc: ← /Service/Method grpc-status=14 (120ms)"))

        log.stop()
        assertFalse(log.isOn)
        assertNull(AppLog.sink)
        AppLog.i("LucidVM") { "after it was switched off" }

        // What was recorded stays: the problem may be what made the wearer switch it off.
        val after = file().readLines()
        assertEquals(5, after.size)
        assertTrue(after[4], after[4].endsWith("---- diagnostic log off ----"))
    }

    @Test
    fun switchedOnAgain_carriesOnInTheSameFile() {
        val log = log()
        log.start("first")
        AppLog.i("LucidVM") { "one" }
        log.stop()
        log.start("second")
        AppLog.i("LucidVM") { "two" }

        val text = file().readText()
        assertTrue(text.contains("diagnostic log on: first"))
        assertTrue(text.contains("LucidVM: one"))
        assertTrue(text.contains("diagnostic log on: second"))
        assertTrue(text.contains("LucidVM: two"))
    }

    @Test
    fun aLineNeverBecomesTwo() {
        val log = log()
        log.start("header")
        AppLog.i("LucidVM") { "first\nI/Forged: second" }

        assertEquals(2, file().readLines().size)
    }

    @Test
    fun theFileStaysSmall_theOneBeforeIsKept_andNothingOlder() {
        val log = log(maxBytes = 2_000L)
        log.start("header")
        repeat(400) { AppLog.i("LucidVM") { "line number $it of a log that is left on for days" } }

        assertTrue(file().exists())
        assertTrue(oldFile().exists())
        assertTrue("${file().length()}", file().length() <= 2_200L)
        assertTrue("${oldFile().length()}", oldFile().length() <= 2_200L)
        // The newest lines are the ones that are there.
        val kept = oldFile().readText() + file().readText()
        assertTrue(kept.contains("line number 399 "))
        assertFalse(kept.contains("line number 0 "))
        assertEquals(setOf(DiagnosticLog.FILE_NAME, DiagnosticLog.OLD_FILE_NAME), folder.root.list()!!.toSet())
    }

    @Test
    fun clear_removesWhatWasRecorded() {
        val log = log(maxBytes = 2_000L)
        log.start("header")
        repeat(100) { AppLog.i("LucidVM") { "line number $it of a log that is left on for days" } }
        log.stop()
        assertTrue(file().exists() || oldFile().exists())

        log.clear()

        assertFalse(file().exists())
        assertFalse(oldFile().exists())
    }

    @Test
    fun noFolderToWriteTo_costsTheFileAndNothingElse() {
        // No storage at all.
        val none = log(directory = { null })
        none.start("header")
        AppLog.i("LucidVM") { "still running" }
        none.stop()

        // A folder that is there but cannot be written: its name is taken by a file.
        val blocked = folder.newFile("not-a-folder")
        val broken = log(directory = { blocked })
        broken.start("header")
        AppLog.i("LucidVM") { "still running" }
        AppLog.w("LucidVM") { "and still" }
        broken.stop()
        broken.clear()

        assertFalse(file().exists())
    }

    @Test
    fun theSettingStartsAndStopsTheRecording_andSignOutRemovesIt() {
        val log = log()
        val store = InMemorySessionStore()
        val transport = object : LucidGrpcTransport {
            override suspend fun unaryCall(
                region: LucidRegion,
                serviceMethod: String,
                requestProtobuf: ByteArray,
                bearerToken: String?,
                extraHeaders: Map<String, String>
            ): ByteArray = ByteArray(0)
        }
        val repository = LucidCloudVehicleRepository(
            transport = transport,
            sessionStore = store,
            diagnosticLog = object : DiagnosticLogSwitch {
                override fun set(on: Boolean) {
                    if (on) log.start("header") else log.stop()
                }

                override fun erase() = log.clear()
            }
        )
        // Off as the app ships.
        assertFalse(repository.isDiagnosticLogEnabled())
        assertFalse(log.isOn)

        repository.setDiagnosticLogEnabled(true)
        assertTrue(store.isDiagnosticLogEnabled())
        assertTrue(log.isOn)
        AppLog.i("LucidVM") { "recorded" }
        assertTrue(file().readText().contains("LucidVM: recorded"))

        repository.setDiagnosticLogEnabled(false)
        assertFalse(store.isDiagnosticLogEnabled())
        assertFalse(log.isOn)
        assertTrue(file().exists())

        repository.setDiagnosticLogEnabled(true)
        repository.eraseDiagnosticLog()
        assertFalse(store.isDiagnosticLogEnabled())
        assertFalse(log.isOn)
        assertFalse(file().exists())
    }

    @Test
    fun read_givesWhatWasRecorded_theOlderFileFirst_andTheLastLineWritten() {
        val log = log(maxBytes = 200)
        log.start("header")
        repeat(6) { AppLog.i("LucidVM") { "line number $it of a log that is cut into two files" } }
        assertTrue(oldFile().exists())

        val text = log.read()

        assertEquals(oldFile().readText() + file().readText(), text)
        assertTrue(text, text.trimEnd().endsWith("line number 5 of a log that is cut into two files"))
        // In the order it happened.
        val numbers = Regex("line number (\\d)").findAll(text).map { it.groupValues[1].toInt() }.toList()
        assertEquals(numbers.sorted(), numbers)
    }

    @Test
    fun read_ofALogThatWasNeverOn_orHasNoFolder_isEmpty() {
        assertEquals("", log().read())
        assertEquals("", log(directory = { null }).read())
    }

    @Test
    fun read_afterTheWearersSignOut_isEmpty() {
        val log = log()
        log.start("header")
        AppLog.i("LucidVM") { "something" }
        log.stop()
        assertTrue(log.read().isNotEmpty())

        log.clear()

        assertEquals("", log.read())
    }
}
