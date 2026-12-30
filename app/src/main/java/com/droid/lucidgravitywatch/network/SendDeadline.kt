package com.droid.lucidgravitywatch.network

import java.io.IOException
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext

/**
 * The time by which a command must have left the watch, carried in the coroutine context of the
 * call that sends it. A command that could not be sent promptly (a stalled network, a token
 * refresh and a wake-up ahead of it, the watch going to sleep with the call in flight) is given
 * up and reported as not sent. It is never sent late: by then the user has looked away, and the
 * car may be somewhere else.
 *
 * [isOver] is asked each time, on any thread; it must use a clock that keeps counting while the
 * watch sleeps.
 */
class SendDeadline(val isOver: () -> Boolean) : AbstractCoroutineContextElement(SendDeadline) {
    companion object Key : CoroutineContext.Key<SendDeadline>
}

/** The command was given up before it was sent: its [SendDeadline] had passed. Lucid received nothing. */
class CommandNotSentException : IOException("Command not sent in time")

/** Throws [CommandNotSentException] when the calling coroutine's [SendDeadline] is over. */
suspend fun checkSendDeadline() {
    if (coroutineContext[SendDeadline]?.isOver?.invoke() == true) throw CommandNotSentException()
}
