package com.droid.lucidgravitywatch.viewmodel

/** Server timestamps establish spacing. Only the watch clock measures silence. */
internal class LiveReportTracker(private val now: () -> Long) {
    private var vehicle: String? = null
    private var advanced = false
    private var latest: Long? = null
    private var previousAdvance: Long? = null
    private var lastAdvanceAt = 0L

    fun reset() {
        vehicle = null
        advanced = false
        latest = null
        previousAdvance = null
        lastAdvanceAt = 0L
    }

    fun observe(id: String, reportMs: Long): Boolean {
        val prior = latest
        if (vehicle != id || prior == null || reportMs < prior) {
            reset()
            vehicle = id
            latest = reportMs
            return false
        }
        if (reportMs > prior) {
            previousAdvance = if (advanced) prior else null
            advanced = true
            latest = reportMs
            lastAdvanceAt = now()
        }
        val earlier = previousAdvance ?: return false
        return reportMs - earlier <= GravityWatchViewModel.LIVE_REPORT_MAX_SPACING_MS &&
            now() - lastAdvanceAt <= GravityWatchViewModel.LIVE_REPORT_STALE_AFTER_MS
    }
}
