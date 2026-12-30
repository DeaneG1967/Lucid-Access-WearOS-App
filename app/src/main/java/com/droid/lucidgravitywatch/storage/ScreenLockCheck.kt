package com.droid.lucidgravitywatch.storage

import com.droid.lucidgravitywatch.util.AppLog

/**
 * Looks for a missing screen lock from the parts of the app that run while its screen is closed:
 * the tile and the complication, which the system redraws about every 30 minutes each.
 *
 * The app's screen notes a missing lock itself, but only while it is open. A lock that was taken
 * off and replaced by somebody else's PIN in between would count as the owner's. What is found
 * here is stored where the app's screen reads it (see [SessionStore.wasSeenWithoutScreenLock]).
 *
 * A lock that was taken off and replaced between two looks is what the [LockCanary] is for: one
 * that is broken counts exactly like a lock seen missing.
 */
class ScreenLockCheck(
    private val sessionStore: SessionStore,
    /** Whether the watch has a screen lock now. */
    private val isDeviceSecure: () -> Boolean,
    private val lockCanary: LockCanary = NoLockCanary
) {
    /**
     * Stores that the watch was seen without a screen lock, if it is signed in and has none now
     * or its [LockCanary] is broken. The canary has then done its work and is removed.
     * Does nothing when signed out or when that is stored already. Reads no network, writes
     * only when the stored value changes, and never throws: the tile and the complication must
     * draw whatever happens here.
     */
    fun noteMissingLock() {
        try {
            if (sessionStore.wasSeenWithoutScreenLock()) return
            if (!isSignedIn()) return
            if (isDeviceSecure() && lockCanary.state() != LockCanary.State.BROKEN) return
            AppLog.i(TAG) { "The watch has no screen lock, or had none since the last sign-in" }
            sessionStore.setSeenWithoutScreenLock(true)
            lockCanary.disarm()
        } catch (err: Exception) {
            AppLog.w(TAG) { "Screen lock check failed: ${err.javaClass.simpleName}" }
        }
    }

    private fun isSignedIn(): Boolean = try {
        sessionStore.restoreSession() != null
    } catch (_: SecretUnavailableException) {
        // A sign-in is stored but cannot be read just now. It may be readable again later, so
        // a missing lock counts.
        true
    }

    private companion object {
        const val TAG = "LucidScreenLock"
    }
}
