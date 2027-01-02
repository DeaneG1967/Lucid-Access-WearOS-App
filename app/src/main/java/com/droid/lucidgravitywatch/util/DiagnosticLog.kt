package com.droid.lucidgravitywatch.util

import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.io.Writer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

/**
 * The diagnostic log: off as the app ships, switched on under Details when a problem is being
 * tracked down ("the car woke, then the lock button did nothing").
 *
 * While it is on, the lines [AppLog] writes in a debug build are written in every build: to
 * logcat, and to [FILE_NAME] in the app's own folder on the watch's shared storage, where a
 * computer reaches it over adb (see the README). The lines say what the app did and what the car
 * reported: requests by name with their time and status, the car's power, lock and door states,
 * why the controls were held, which wake-up was sent or held back. They carry no token, no
 * password, no e-mail address, no VIN or car id, and no location, so the file can be handed on.
 *
 * It only records. Nothing is asked of Lucid Cloud or of the car because the log is on.
 *
 * The read of the car's state goes out every second or so while the app is on the screen. Three
 * lines for each left room for little else: the e-mail draft of the most recent lines held about
 * a minute, and the tap that had gone wrong was not in it. Those lines ([AppLog.routine]) are
 * counted instead. A run of them is written as one line when something else is logged, when
 * they pause for [ROUTINE_GAP_MS], and after [ROUTINE_RUN_MS] at the latest:
 * "since 16:27:45.142: 9× ← GetVehicleState OK 194–240ms; 9× poll completed, report age 27–35s".
 * A read that fails or is given up is a line of its own, as before.
 *
 * The file is kept small: at [maxBytes] it becomes [OLD_FILE_NAME] (replacing the one before) and
 * a new one is started, so the two together hold the most recent activity and never grow past
 * twice that size. Switching the log off keeps the file, for the problem may be what made the
 * wearer switch it off; signing out removes it.
 *
 * Writing happens on one background thread, in order. A folder that cannot be written (no
 * storage, no room) costs the file and nothing else: logcat still gets the lines, and the app is
 * never held up or brought down by its own log.
 */
class DiagnosticLog(
    /** The folder the file goes in, or null when there is none to be had right now. */
    private val directory: () -> File?,
    private val wallClockMs: () -> Long = { System.currentTimeMillis() },
    private val executor: Executor = Executors.newSingleThreadExecutor { work ->
        Thread(work, "diagnostic-log").apply { isDaemon = true }
    },
    private val maxBytes: Long = MAX_FILE_BYTES
) {
    // The three below are touched on the executor's thread only.
    private var writer: Writer? = null
    private var written = 0L
    private var unwritable = false
    private var run: RoutineRun? = null
    private val timeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    private val timeOfDayFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    @Volatile
    var isOn: Boolean = false
        private set

    /** Starts recording; [header] (the app and the watch, never the account) opens the session. */
    fun start(header: String) {
        isOn = true
        AppLog.sink = { level, tag, message -> append(level, tag, message) }
        AppLog.routineSink = { what, value, unit -> count(what, value, unit) }
        append('I', TAG, "---- diagnostic log on: $header ----")
    }

    /** Stops recording. What was recorded stays until [clear]. */
    fun stop() {
        if (!isOn) return
        append('I', TAG, "---- diagnostic log off ----")
        isOn = false
        AppLog.sink = null
        executor.execute { close() }
    }

    /** Removes what was recorded (the wearer signed out). Recording, if on, goes on in a new file. */
    fun clear() {
        executor.execute {
            close()
            run = null
            unwritable = false
            runCatching {
                directory()?.let { folder ->
                    File(folder, FILE_NAME).delete()
                    File(folder, OLD_FILE_NAME).delete()
                }
            }
        }
    }

    /**
     * What was recorded, oldest line first: the file before the current one, then the current
     * one. It takes its turn behind the lines still waiting to be written, so the last thing
     * the app logged is in it. Empty when there is nothing, or when it cannot be read.
     */
    fun read(): String {
        val reading = FutureTask {
            val folder = directory() ?: return@FutureTask ""
            // The reads counted up to now belong in it: they are the most recent thing there is.
            if (!unwritable) runCatching { writeRun() }
            listOf(OLD_FILE_NAME, FILE_NAME).joinToString("") { name ->
                runCatching { File(folder, name).takeIf { it.isFile }?.readText(Charsets.UTF_8) }
                    .getOrNull().orEmpty()
            }
        }
        return runCatching {
            executor.execute(reading)
            reading.get(READ_WAIT_MS, TimeUnit.MILLISECONDS)
        }.getOrDefault("")
    }

    private fun append(level: Char, tag: String, message: String) {
        val at = wallClockMs()
        onLogThread {
            // What was counted before this line happened before it.
            writeRun()
            write(at, level, tag, message)
        }
    }

    /** Counts a routine line (see [AppLog.routine]) into the run that is open, or opens one. */
    private fun count(what: String, value: Long, unit: String) {
        val at = wallClockMs()
        onLogThread {
            val open = run
            if (open != null &&
                (at - open.lastAt > ROUTINE_GAP_MS || at - open.startAt >= ROUTINE_RUN_MS || at < open.lastAt)
            ) {
                writeRun()
            }
            (run ?: RoutineRun(at).also { run = it }).add(at, what, value, unit)
        }
    }

    /** Writes the open run as one line, dated at its last event, and closes it. */
    private fun writeRun() {
        val done = run ?: return
        run = null
        write(done.lastAt, 'I', TAG, "since ${timeOfDayFormat.format(Date(done.startAt))}: ${done.summary()}")
    }

    private fun write(at: Long, level: Char, tag: String, message: String) {
        val line = "${timeFormat.format(Date(at))} $level/$tag: ${message.replace('\n', ' ')}\n"
        val out = writer ?: open() ?: return
        out.write(line)
        // Each line at once: the app may be stopped at any moment, and the last lines
        // before that are the ones that are wanted.
        out.flush()
        written += line.length
        if (written >= maxBytes) rotate()
    }

    /** Runs [work] on the log's own thread, in order. */
    private inline fun onLogThread(crossinline work: () -> Unit) {
        executor.execute {
            if (unwritable) return@execute
            try {
                work()
            } catch (_: Exception) {
                // No room, storage gone: give the file up for this run, keep the app running.
                close()
                unwritable = true
            }
        }
    }

    private fun open(): Writer? {
        val folder = directory() ?: run {
            unwritable = true
            return null
        }
        folder.mkdirs()
        val file = File(folder, FILE_NAME)
        written = file.length()
        return OutputStreamWriter(FileOutputStream(file, true), Charsets.UTF_8).also { writer = it }
    }

    private fun rotate() {
        close()
        val folder = directory() ?: return
        val old = File(folder, OLD_FILE_NAME)
        old.delete()
        File(folder, FILE_NAME).renameTo(old)
    }

    private fun close() {
        runCatching { writer?.close() }
        writer = null
        written = 0L
    }

    companion object {
        const val FILE_NAME = "diagnostic-log.txt"
        const val OLD_FILE_NAME = "diagnostic-log.1.txt"

        /** About an hour of an app that is in use all the while; days of ordinary use. */
        const val MAX_FILE_BYTES = 512L * 1024

        /** Routine lines further apart than this are two runs: the pause between them shows. */
        const val ROUTINE_GAP_MS = 5_000L

        /** A run is written after this long at the latest, so the file is never far behind. */
        const val ROUTINE_RUN_MS = 30_000L
        private const val READ_WAIT_MS = 5_000L
        private const val TAG = "LucidLog"
    }
}

/** Routine lines that followed one another, counted by what they say. Not thread-safe. */
private class RoutineRun(val startAt: Long) {
    var lastAt = startAt
        private set
    private val parts = LinkedHashMap<String, Part>()

    fun add(at: Long, what: String, value: Long, unit: String) {
        lastAt = at
        parts.getOrPut(what) { Part(unit) }.add(value)
    }

    /** "9× ← GetVehicleState OK 194–240ms; 9× poll completed, report age 27–35s" */
    fun summary(): String = parts.entries.joinToString("; ") { (what, part) -> "${part.count}× $what${part.range()}" }

    private class Part(private val unit: String) {
        var count = 0
            private set
        private var min = Long.MAX_VALUE
        private var max = Long.MIN_VALUE

        fun add(value: Long) {
            count++
            if (value == AppLog.NO_VALUE) return
            if (value < min) min = value
            if (value > max) max = value
        }

        fun range(): String = when {
            max < min -> ""
            min == max -> " $min$unit"
            else -> " $min–$max$unit"
        }
    }
}
