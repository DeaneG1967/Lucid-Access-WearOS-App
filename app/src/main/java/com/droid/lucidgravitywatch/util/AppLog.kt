package com.droid.lucidgravitywatch.util

import android.util.Log
import com.droid.lucidgravitywatch.BuildConfig

/**
 * Logging that is safe to ship.
 *
 * Debug diagnostics may name operations and transitions. Keep identifiers, raw messages
 * and payloads out of logs in every build. Release builds omit debug and info calls.
 *
 * Warnings are always written. They must not contain payloads, tokens, the account email or the
 * car's location.
 */
object AppLog {
    inline fun d(tag: String, message: () -> String) {
        if (BuildConfig.DEBUG) Log.d(tag, message())
    }

    inline fun i(tag: String, message: () -> String) {
        if (BuildConfig.DEBUG) Log.i(tag, message())
    }

    inline fun w(tag: String, message: () -> String) {
        Log.w(tag, message())
    }
}
