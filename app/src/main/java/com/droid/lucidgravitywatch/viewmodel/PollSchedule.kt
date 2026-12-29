package com.droid.lucidgravitywatch.viewmodel

internal object PollSchedule {
    fun interval(interactive: Boolean, limited: Boolean, fast: Boolean, failures: Int): Long {
        val normal = when {
            !interactive -> GravityWatchViewModel.AMBIENT_POLL_INTERVAL_MS
            limited -> GravityWatchViewModel.RATE_LIMITED_POLL_INTERVAL_MS
            fast -> GravityWatchViewModel.FAST_POLL_INTERVAL_MS
            else -> GravityWatchViewModel.IDLE_POLL_INTERVAL_MS
        }
        // One failed poll is asked again at once: Lucid Cloud drops a request now and then, and
        // waiting a full idle interval keeps the controls frozen for it.
        if (failures == 1 && interactive && !limited) {
            return minOf(normal, GravityWatchViewModel.FAST_POLL_INTERVAL_MS)
        }
        if (failures < 2) return normal
        val retry = GravityWatchViewModel.IDLE_POLL_INTERVAL_MS shl (failures - 2).coerceAtMost(4)
        return maxOf(normal, retry.coerceAtMost(GravityWatchViewModel.MAX_FAILURE_BACKOFF_MS))
    }
}
