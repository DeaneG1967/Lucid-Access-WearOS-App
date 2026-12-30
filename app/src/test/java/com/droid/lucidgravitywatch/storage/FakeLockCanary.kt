package com.droid.lucidgravitywatch.storage

/**
 * A [LockCanary] for tests: the Android Keystore the real one lives in does not exist off a
 * watch. It keeps the contract (not armed means [LockCanary.State.UNAVAILABLE]) and counts what
 * it is asked.
 */
class FakeLockCanary(
    /** What an armed canary says. Set to BROKEN for "the screen lock was taken off". */
    var stateWhenArmed: LockCanary.State = LockCanary.State.INTACT,
    var armed: Boolean = false
) : LockCanary {
    /** False for a watch whose Keystore cannot make the key. */
    var canBeArmed = true
    var armCalls = 0
    var stateCalls = 0
    var disarmCalls = 0

    override fun arm() {
        armCalls++
        armed = canBeArmed
    }

    override fun state(): LockCanary.State {
        stateCalls++
        return if (armed) stateWhenArmed else LockCanary.State.UNAVAILABLE
    }

    override fun disarm() {
        disarmCalls++
        armed = false
    }
}
