package com.droid.lucidgravitywatch.summary

import com.droid.lucidgravitywatch.model.GravityVehicleSnapshot
import com.droid.lucidgravitywatch.model.LucidSession
import com.droid.lucidgravitywatch.model.PowerState
import com.droid.lucidgravitywatch.network.LucidSessionExpiredException
import com.droid.lucidgravitywatch.repository.LucidVehicleRepository
import com.droid.lucidgravitywatch.repository.VehicleStateObserver
import com.droid.lucidgravitywatch.util.AppLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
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
    initiallyPrivate: Boolean = false,
    /** Asks the system to redraw the tile and the complication. */
    private val requestSurfaceUpdate: () -> Unit = {}
) : VehicleStateObserver {

    private val lock = Any()
    private var cached: VehicleSummary? = null
    private var loaded = false
    private class Refresh(val selection: String?, val work: Deferred<Boolean>, var readers: Int = 0)
    private var refresh: Refresh? = null
    private var failedAt: Long? = null

    /**
     * The mark ([markOf]) of a sign-in that Lucid Cloud has refused for good, or null; guarded
     * by [lock] and kept in the store, because the system may start a new process for every
     * draw. While it matches the saved sign-in, a draw asks Lucid nothing: the answer is known,
     * and every draw would otherwise send one or two requests that fail, for as long as the app
     * is not opened. It does not sign out. That is left to the app, which tells the wearer why.
     */
    private var expiredSignIn: String? = null
    private var expiredSignInLoaded = false

    private fun expiredSignIn(): String? {
        if (!expiredSignInLoaded) {
            expiredSignIn = store.loadExpiredSignIn()
            expiredSignInLoaded = true
        }
        return expiredSignIn
    }

    private fun markExpiredSignIn(mark: String?) {
        if (expiredSignIn() == mark) return
        expiredSignIn = mark
        store.saveExpiredSignIn(mark)
    }

    private var hidden = initiallyPrivate

    /** The last car state seen was a waking car's placeholders and was left out (see [onVehicleState]). */
    @Volatile
    private var lastReportSkipped = false

    init {
        if (initiallyPrivate) store.clear()
    }

    override fun onPrivacyChanged(enabled: Boolean) {
        val previous = synchronized(lock) {
            hidden = enabled
            failedAt = null
            if (enabled) {
                cached = null
                loaded = true
                store.clear()
            }
            refresh.also { refresh = null }
        }
        previous?.work?.cancel()
        requestSurfaceUpdate()
    }

    fun current(): VehicleSummary? = synchronized(lock) {
        if (hidden) return null
        if (!loaded) {
            cached = store.load()
            loaded = true
        }
        cached
    }

    override fun onVehicleState(vehicle: GravityVehicleSnapshot) {
        // A car state got through: whatever was refused before, this sign-in works.
        synchronized(lock) { markExpiredSignIn(null) }
        // A waking car's first reports are partial: no battery reading (stored as it comes, that
        // is 0 % and 0 km, or the last known level stamped with the present time), and on a
        // Gravity the first awake report (power state 12) is wrong about more than that. The app
        // polls on and replaces them within seconds; the tile and the complication read once and
        // would show them until their next read, ten minutes or more away. Keep what is stored,
        // with its own time, and let the next draw ask again.
        lastReportSkipped = !vehicle.hasBatteryReading || vehicle.powerState == PowerState.UNDOCUMENTED_12
        if (lastReportSkipped) {
            AppLog.d(TAG) { "Waking car's placeholder report not stored" }
            return
        }
        val summary = VehicleSummary.from(vehicle, nowMs())
        val changed: Boolean
        synchronized(lock) {
            if (hidden) return
            val previous = current()
            // The repository decides which report is the newest. A second check here against the
            // stored one could only disagree with it, after a restart or when a car's clock was
            // set back, and the tile would then keep its old numbers for good.
            // A car can resume reporting before its rounded range or battery changes. Persist
            // that transition even if the app is closed again within the one-minute write window.
            val resumed = previous != null && refreshAfterMs(previous) > REFRESH_AFTER_MS &&
                refreshAfterMs(summary) == REFRESH_AFTER_MS && summary.reportedAtMs > previous.reportedAtMs
            changed = summary.differsVisiblyFrom(previous) || resumed
            val due = previous == null || summary.updatedAtMs < previous.updatedAtMs ||
                summary.updatedAtMs - previous.updatedAtMs >= RESAVE_INTERVAL_MS
            if (!changed && !due) return
            cached = summary
            store.save(summary)
        }
        if (changed) requestSurfaceUpdate()
    }

    override fun onSelectionCleared() {
        val hadSummary: Boolean
        synchronized(lock) {
            failedAt = null
            refresh = null // Existing readers still own their job until they leave.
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
        if (repository.privateSurfaces()) return null
        val signIn = markOf(repository.getActiveSession() ?: return null)
        val context = currentCoroutineContext()
        val flight = synchronized(lock) {
            if (hidden) return null
            val stored = selected()
            val now = nowMs()
            if (stored != null && now - stored.updatedAtMs in 0 until refreshAfterMs(stored, maxAgeMs)) return stored
            if (failedAt?.let { now - it in 0 until RETRY_DELAY_MS } == true) return stored
            // Refused for good: nothing is asked until the wearer signs in again, or the app
            // gets a car state through with this sign-in after all.
            if (expiredSignIn() == signIn) return stored
            val id = repository.getSelectedVehicleId()
            val shared = refresh?.takeIf { it.selection == id } ?: run {
                // Neither service owns the other one's request. The last reader cancels the work.
                val work = CoroutineScope(context.minusKey(Job)).async(start = CoroutineStart.LAZY) {
                    try {
                        // An empty list has no new reading. Keep the cached car and back off
                        // instead of repeating the same list request on every surface draw.
                        // A report that was left out is no new reading either: ask again after
                        // [RETRY_DELAY_MS], by when the car has woken, not on every draw.
                        withTimeoutOrNull(REFRESH_TIMEOUT_MS) {
                            repository.fetchVehicles().isNotEmpty() && !lastReportSkipped
                        } == true
                    } catch (err: CancellationException) {
                        throw err
                    } catch (err: LucidSessionExpiredException) {
                        AppLog.w(TAG) { "Background refresh: sign-in expired, not asking again" }
                        synchronized(lock) { markExpiredSignIn(signIn) }
                        false
                    } catch (err: Exception) {
                        AppLog.w(TAG) { "Background refresh failed: ${err.javaClass.simpleName}" }
                        false
                    }
                }
                Refresh(id, work).also { refresh = it }
            }
            shared.readers++
            shared
        }
        try {
            val success = try {
                flight.work.await()
            } catch (cancelled: CancellationException) {
                // A privacy switch cancels the shared read. Return an empty surface to
                // surviving readers while respecting cancellation of the reader itself.
                currentCoroutineContext().ensureActive()
                if (synchronized(lock) { hidden }) return null
                throw cancelled
            }
            synchronized(lock) {
                if (flight === refresh) failedAt = if (success) null else nowMs()
            }
        } finally {
            val last = synchronized(lock) {
                flight.readers--
                if (flight.readers == 0 && flight === refresh) refresh = null
                flight.readers == 0
            }
            if (last) flight.work.cancel()
        }
        return selected()
    }

    companion object {
        private const val TAG = "LucidSummary"

        /**
         * Tells one sign-in from the next without keeping anything of it: the start of a SHA-256
         * of its refresh token, which a new sign-in replaces.
         */
        internal fun markOf(session: LucidSession): String =
            java.security.MessageDigest.getInstance("SHA-256")
                .digest(session.refreshToken.ifBlank { session.idToken }.toByteArray())
                .take(8).joinToString("") { "%02x".format(it) }
        /** The stored summary's time is refreshed at least this often while the app is open. */
        const val RESAVE_INTERVAL_MS = 60_000L
        /** A tile or complication draw refreshes a summary older than this. */
        const val REFRESH_AFTER_MS = 10 * 60_000L
        /** The longest a draw waits before it asks again about a car that has been silent. */
        const val MAX_REFRESH_AFTER_MS = 30 * 60_000L

        /**
         * How old [summary] may get before a draw asks Lucid again. A car that had not reported
         * for a while when it was last checked is parked and asleep: its numbers do not change,
         * and each check starts the app and the radio from cold. So the wait grows to half the
         * time the car had been silent, between [base] and [MAX_REFRESH_AFTER_MS].
         *
         * The limit is the time between two draws of a tile, so that a reading is never kept
         * past the next draw: a car that was silent all night can start charging or drive off
         * a minute after it was checked. A car with a cable in is always checked every [base],
         * because a scheduled charge starts without anyone touching the car.
         */
        fun refreshAfterMs(summary: VehicleSummary, base: Long = REFRESH_AFTER_MS): Long {
            if (summary.reportedAtMs <= 0L || summary.isPluggedIn || summary.isCharging) return base
            val silentForMs = summary.updatedAtMs - summary.reportedAtMs
            return (silentForMs / 2).coerceIn(base, maxOf(base, MAX_REFRESH_AFTER_MS))
        }
        /** The system gives a tile or complication only a few seconds to answer. */
        const val REFRESH_TIMEOUT_MS = 6_000L
        const val RETRY_DELAY_MS = 30_000L
    }
}
