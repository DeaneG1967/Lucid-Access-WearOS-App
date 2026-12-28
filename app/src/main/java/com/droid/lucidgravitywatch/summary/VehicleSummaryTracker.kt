package com.droid.lucidgravitywatch.summary

import com.droid.lucidgravitywatch.model.GravityVehicleSnapshot
import com.droid.lucidgravitywatch.repository.LucidVehicleRepository
import com.droid.lucidgravitywatch.repository.VehicleStateObserver
import com.droid.lucidgravitywatch.util.AppLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Keeps the stored [VehicleSummary] in step with what the app learns about the car, and tells the
 * tile and the complication to redraw when it would look different.
 *
 * It sees every car state the repository fetches (the app polls every 1-3 s while open), so it
 * writes to disk and asks for redraws sparingly: on a visible change, and otherwise at most once
 * per [RESAVE_INTERVAL_MS] to keep the "as of" time current.
 */
class VehicleSummaryTracker(
    private val store: VehicleSummaryStore,
    private val nowMs: () -> Long = System::currentTimeMillis,
    /** Asks the system to redraw the tile and the complication. */
    private val requestSurfaceUpdate: () -> Unit = {}
) : VehicleStateObserver {

    private val lock = Any()
    private var cached: VehicleSummary? = null
    private var loaded = false

    fun current(): VehicleSummary? = synchronized(lock) {
        if (!loaded) {
            cached = store.load()
            loaded = true
        }
        cached
    }

    override fun onVehicleState(vehicle: GravityVehicleSnapshot) {
        val summary = VehicleSummary.from(vehicle, nowMs())
        val changed: Boolean
        synchronized(lock) {
            val previous = current()
            if (previous?.vehicleId == summary.vehicleId &&
                summary.reportedAtMs in 1L until previous.reportedAtMs) return
            changed = summary.differsVisiblyFrom(previous)
            val due = previous == null || summary.updatedAtMs - previous.updatedAtMs >= RESAVE_INTERVAL_MS
            if (!changed && !due) return
            cached = summary
            store.save(summary)
        }
        if (changed) requestSurfaceUpdate()
    }

    override fun onSelectionCleared() {
        val hadSummary: Boolean
        synchronized(lock) {
            hadSummary = current() != null
            cached = null
            loaded = true
            store.clear()
        }
        if (hadSummary) requestSurfaceUpdate()
    }

    override fun onDisplayPreferenceChanged() {
        requestSurfaceUpdate()
    }

    /**
     * The summary for a tile or complication that is being drawn while the app may not be open:
     * the stored one, refreshed from Lucid first when it is older than [maxAgeMs]. The refresh
     * reads the car's last report from Lucid Cloud and never wakes the car; if it fails or takes
     * longer than [REFRESH_TIMEOUT_MS] the stored summary is used as it is.
     */
    suspend fun currentOrRefreshed(
        repository: LucidVehicleRepository,
        maxAgeMs: Long = REFRESH_AFTER_MS
    ): VehicleSummary? {
        fun selected() = current()?.takeIf {
            repository.getActiveSession() != null && it.vehicleId == repository.getSelectedVehicleId()
        }
        val stored = selected()
        if (repository.getActiveSession() == null) return null
        val ageMs = stored?.let { nowMs() - it.updatedAtMs }
        if (ageMs != null && ageMs in 0 until maxAgeMs) return stored
        try {
            // fetchVehicles reports the selected car to onVehicleState, which stores it.
            withTimeoutOrNull(REFRESH_TIMEOUT_MS) { repository.fetchVehicles() }
        } catch (err: CancellationException) {
            throw err
        } catch (err: Exception) {
            AppLog.w(TAG) { "Background refresh failed: ${err.javaClass.simpleName}" }
        }
        return selected()
    }

    companion object {
        private const val TAG = "LucidSummary"
        /** The stored summary's time is refreshed at least this often while the app is open. */
        const val RESAVE_INTERVAL_MS = 60_000L
        /** A tile or complication draw refreshes a summary older than this. */
        const val REFRESH_AFTER_MS = 10 * 60_000L
        /** The system gives a tile or complication only a few seconds to answer. */
        const val REFRESH_TIMEOUT_MS = 6_000L
    }
}
