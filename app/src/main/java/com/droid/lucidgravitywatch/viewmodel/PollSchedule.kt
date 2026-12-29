package com.droid.lucidgravitywatch.viewmodel

import com.droid.lucidgravitywatch.model.PollProfile

internal object PollSchedule {
    fun interval(interactive: Boolean, limited: Boolean, fast: Boolean, failures: Int, profile: PollProfile): Long {
        val normal = when {
            !interactive -> GravityWatchViewModel.AMBIENT_POLL_INTERVAL_MS
            limited -> GravityWatchViewModel.RATE_LIMITED_POLL_INTERVAL_MS
            fast -> GravityWatchViewModel.FAST_POLL_INTERVAL_MS
            else -> profile.idleMs
        }
        if (failures < 2) return normal
        val retry = GravityWatchViewModel.IDLE_POLL_INTERVAL_MS shl (failures - 2).coerceAtMost(4)
        return maxOf(normal, retry.coerceAtMost(GravityWatchViewModel.MAX_FAILURE_BACKOFF_MS))
    }
}
