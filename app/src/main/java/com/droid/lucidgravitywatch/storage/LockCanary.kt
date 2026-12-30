package com.droid.lucidgravitywatch.storage

/**
 * Tells whether the watch's screen lock was taken off since the owner last signed in with the
 * password, even when a new lock was set straight afterwards and nothing of the app ran in
 * between.
 *
 * The app can look at the watch (does it have a lock now?) only at the moments its code runs. A
 * canary is something the system itself destroys at the moment the lock is removed, and that
 * setting a new lock does not bring back. It is set up ([arm]) when the password is entered on a
 * watch that has a lock, and looked at ([state]) wherever the app decides whether the lock can
 * be taken as the owner's.
 *
 * None of the three calls throws.
 */
interface LockCanary {
    enum class State {
        /** The lock that was there when the canary was armed has been there ever since. */
        INTACT,
        /** The lock was taken off since the canary was armed. */
        BROKEN,
        /** No canary, or it cannot be read now. This says nothing either way. */
        UNAVAILABLE
    }

    /**
     * Sets up a new canary, in place of an older one. Called only when the lock the watch has
     * now is known to be the owner's. Where it cannot be set up there is none: [state] says
     * [State.UNAVAILABLE] until this is called again.
     */
    fun arm()

    fun state(): State

    /** Removes the canary. [state] says [State.UNAVAILABLE] from here on. */
    fun disarm()
}

/** No canary at all: [LockCanary.State.UNAVAILABLE] always. */
object NoLockCanary : LockCanary {
    override fun arm() {}
    override fun state(): LockCanary.State = LockCanary.State.UNAVAILABLE
    override fun disarm() {}
}

/**
 * Arms the canary and looks at it once. One that is not intact at the moment it was set up
 * cannot be relied on (the watch's Keystore does not behave as documented), so it is removed
 * again: better no canary than one that locks the owner out.
 */
fun LockCanary.armAndCheck() {
    arm()
    if (state() != LockCanary.State.INTACT) disarm()
}
