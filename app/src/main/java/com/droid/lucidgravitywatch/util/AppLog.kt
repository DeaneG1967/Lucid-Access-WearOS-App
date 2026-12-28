package com.droid.lucidgravitywatch.util

import android.util.Log
import com.droid.lucidgravitywatch.BuildConfig

/**
 * Logging that is safe to ship.
 *
 * Debug and info messages describe the car and the traffic with Lucid Cloud (state, payload
 * dumps), so they are only written in debug builds; a release build never puts vehicle data in
 * the system log. BuildConfig.DEBUG is a compile-time constant, so the release build's shrinker
 * removes these calls and their text altogether.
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
