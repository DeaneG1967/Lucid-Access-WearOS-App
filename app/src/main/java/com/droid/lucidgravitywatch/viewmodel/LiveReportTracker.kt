package com.droid.lucidgravitywatch.viewmodel

/**
 * Tells a car that keeps reporting from one that checks in now and then. Server timestamps
 * establish spacing; only the watch clock measures silence.
 *
 * The car is live when its last two new reports are close together: at most
 * [GravityWatchViewModel.LIVE_REPORT_MAX_SPACING_MS] apart in Lucid's clock, or, when the watch
 * itself reads less often than that (the saver profile, the pace after a rate limit), no further
 * apart than the two reads that saw them. Without the second rule a charging car polled every ten
 * seconds showed reports just over ten seconds apart, was taken for asleep, and was sent a wake-up
 * every half minute. A sleeping car's check-ins, minutes apart, pass neither rule.
 */
internal class LiveReportTracker(private val now: () -> Long) {
    private var vehicle: String? = null
    private var advanced = false
    private var latest: Long? = null
    private var previousAdvance: Long? = null
    private var previousAdvanceAt = 0L
    private var lastAdvanceAt = 0L
    private var latestSeenAt = 0L

    /** The read last handed to [observe] showed a newer report than the one before it. */
    var advancedAtLastRead = false
        private set

    fun reset() {
        advancedAtLastRead = false
        vehicle = null
        advanced = false
        latest = null
        previousAdvance = null
        previousAdvanceAt = 0L
        lastAdvanceAt = 0L
        latestSeenAt = 0L
    }

    fun observe(id: String, reportMs: Long): Boolean {
        val prior = latest
        advancedAtLastRead = vehicle == id && prior != null && reportMs > prior
        if (vehicle != id || prior == null || reportMs < prior) {
            reset()
            vehicle = id
            latest = reportMs
            latestSeenAt = now()
            return false
        }
        if (reportMs > prior) {
            previousAdvance = if (advanced) prior else null
            previousAdvanceAt = lastAdvanceAt
            advanced = true
            latest = reportMs
            lastAdvanceAt = now()
            latestSeenAt = lastAdvanceAt
        }
        val earlier = previousAdvance ?: return false
        val reportGap = reportMs - earlier
        val readGap = lastAdvanceAt - previousAdvanceAt
        val inStepWithReads = readGap in 0L..GravityWatchViewModel.LIVE_REPORT_STALE_AFTER_MS &&
            reportGap <= readGap + READ_SLACK_MS
        return (reportGap <= GravityWatchViewModel.LIVE_REPORT_MAX_SPACING_MS || inStepWithReads) &&
            now() - lastAdvanceAt <= GravityWatchViewModel.LIVE_REPORT_STALE_AFTER_MS
    }

    /**
     * For how long (watch time) the newest report has been the newest one read: from the read
     * that first showed it. Zero before any report was read.
     */
    fun unchangedForMs(): Long = if (latest == null) 0L else now() - latestSeenAt

    /** A new report was seen to arrive within the last [ms] of watch time. */
    fun advancedWithin(ms: Long): Boolean = advanced && now() - lastAdvanceAt <= ms

    private companion object {
        /** A car reports every 1-3 s, so two reads see reports this much further apart at most. */
        const val READ_SLACK_MS = 5_000L
    }
}
