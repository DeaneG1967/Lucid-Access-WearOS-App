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

    inline fun w(tag: String, message: () -> String) {
        val text = message()
        Log.w(tag, text)
        sink?.invoke('W', tag, text)
    }
}
