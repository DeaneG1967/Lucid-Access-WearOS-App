package com.droid.lucidgravitywatch.util

import android.util.Log
import com.droid.lucidgravitywatch.BuildConfig

/**
 * Logging that is safe to ship.
 *
 * Debug diagnostics may name operations and transitions. Keep identifiers, raw messages
 * and payloads out of logs in every build. Release builds omit debug and info calls, unless the
 * wearer has switched the diagnostic log on (see [DiagnosticLog]): then they are written to
 * logcat and to the log file as well, in every build.
 *
 * Warnings are always written. They must not contain payloads, tokens, the account email or the
 * car's location. The same holds for every line while the diagnostic log is on: it is a file the
 * wearer hands to somebody else.
 */
object AppLog {
    /**
     * Where lines go while the diagnostic log is on; null while it is off, which is how the app
     * ships. Set by [DiagnosticLog] only.
     */
    @Volatile
    @PublishedApi
    internal var sink: ((level: Char, tag: String, message: String) -> Unit)? = null
        set(value) {
            field = value
            // The two belong together: whoever sets one line's way sets the other's after it.
            routineSink = null
        }

    /**
     * Where the lines of [routine] go instead of [sink], counted: see [DiagnosticLog]. Null
     * while nothing counts them; they are then lines like any other. Set after [sink].
     */
    @Volatile
    @PublishedApi
    internal var routineSink: ((what: String, value: Long, unit: String) -> Unit)? = null

    /** For [routine]: the line has no figure to give. */
    const val NO_VALUE = Long.MIN_VALUE

    /** True while debug and info lines are written somewhere: build the costly ones only then. */
    val isVerbose: Boolean
        get() = BuildConfig.DEBUG || sink != null

    inline fun d(tag: String, message: () -> String) {
        val to = sink
        if (!BuildConfig.DEBUG && to == null) return
        val text = message()
        Log.d(tag, text)
        to?.invoke('D', tag, text)
    }

    inline fun i(tag: String, message: () -> String) {
        val to = sink
        if (!BuildConfig.DEBUG && to == null) return
        val text = message()
        Log.i(tag, text)
        to?.invoke('I', tag, text)
    }

    /**
     * An info line that repeats for as long as all is well: the read of the car's state that
     * goes out every second or so while the app is on the screen, its answer, its completion.
     * Logcat gets each of them. The diagnostic log would hold little else, so its file gets
     * them counted: one line for a run of them, with how many there were and the range of
     * [value] (in [unit]: how long the answers took, how old the reports were).
     *
     * [what] names the event without its figures, and is what the count goes by. With [what]
     * null the line is left out of the file altogether (the request of a read whose answer is
     * counted). A line that is not routine after all (the read failed) is written with [w] or
     * [i] as before, and ends the run.
     */
    inline fun routine(
        tag: String,
        what: String?,
        value: Long = NO_VALUE,
        unit: String = "",
        message: () -> String
    ) {
        val to = sink
        if (!BuildConfig.DEBUG && to == null) return
        val text = message()
        Log.i(tag, text)
        if (to == null) return
        val counted = routineSink
        if (counted == null) to.invoke('I', tag, text) else if (what != null) counted.invoke(what, value, unit)
    }

    inline fun w(tag: String, message: () -> String) {
        val text = message()
        Log.w(tag, text)
        sink?.invoke('W', tag, text)
    }
}
