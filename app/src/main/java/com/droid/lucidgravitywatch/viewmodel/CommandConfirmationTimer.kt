package com.droid.lucidgravitywatch.viewmodel

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Main-thread deadline. Only visible time counts against the confirmation budget. */
internal class CommandConfirmationTimer(
    private val scope: CoroutineScope,
    private val now: () -> Long
) {
    private class Pending(val label: String, var left: Long) {
        var started = 0L
        var job: Job? = null
    }

    private var pending: Pending? = null

    /** A wait is open: running, or paused with time left. */
    val isWaiting: Boolean
        get() = pending != null

    fun start(label: String, timeout: Long) {
        clear()
        pending = Pending(label, timeout)
    }

    fun pause() {
        val current = pending ?: return
        current.job?.cancel() ?: return
        current.job = null
        current.left = (current.left - (now() - current.started).coerceAtLeast(0L)).coerceAtLeast(0L)
    }

    fun resume(expired: (String) -> Unit) {
        val current = pending ?: return
        if (current.job != null) return
        current.started = now()
        current.job = scope.launch {
            delay(current.left)
            if (current !== pending) return@launch
            pending = null
            expired(current.label)
        }
    }

    /** A paused wait has nothing left: the next [resume] reports it expired at once. */
    fun expirePaused() {
        val current = pending ?: return
        if (current.job == null) current.left = 0L
    }

    fun clear() {
        pending?.job?.cancel()
        pending = null
    }
}
